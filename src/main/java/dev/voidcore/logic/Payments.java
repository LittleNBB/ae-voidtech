package dev.voidcore.logic;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.storage.MEStorage;
import dev.voidcore.VoidCore;
import dev.voidcore.blockentity.PowerCoreBlockEntity;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

/**
 * 升级材料双通道支付（PLAN §6.3）：① 扣 ME 网络；② 扣玩家背包。
 *
 * <p>规则：**不做部分支付** —— 任一材料不足就整体失败，避免「钱花了没升级」。
 * 材料只用 item + count 匹配（不看 NBT / 组件），这样两种通道可以共用同一份 {@link UpgradeCost}。</p>
 *
 * <p>通道顺序（PLAN §6.3 / A5）：**ME 优先**（核心已接网且整单够付才扣），失败则回退背包。
 * 两条通道都要求「整单成功」。</p>
 *
 * <h2>标签语义（本次修复的核心）</h2>
 * <p>一次购买只有 0 或 1 条 {@link CostEntry}，而它可能是一个<b>标签</b>。
 * 标签的正确语义是「<b>这些候选物品合计</b>凑够一个总数」，例如
 * {@code #c:ingots/copper ×10} 可以由「A 4 个 + B 6 个」支付。</p>
 *
 * <p>旧实现把 {@link UpgradeCost#items()} 的展开结果（每个成员一条、数量都等于
 * 标签需求量）当成「每个成员各要这么多」，于是 10 个铜锭会被读成「A 要 10 且 B 要 10」。</p>
 *
 * <p>现在预检与扣款都走<b>同一份</b> {@link PaymentPlan}：
 * 对 ME 用 {@code SIMULATE} 提供可用量，对背包用只读槽位计数，
 * 得到的计划既用于「够不够」也用于「扣哪些、扣多少」。
 * 候选顺序固定（标签成员的注册顺序），不做最大流 —— 成员彼此等价，
 * 「按序取到总数为止」已足够且可复现。</p>
 *
 * <p>**不要**用 {@code StorageHelper.poweredExtraction}：它会按 {@code PowerMultiplier.CONFIG}
 * 从 {@code IEnergySource} 扣 AE 搬运费（语义是“机器用电搬东西”），而我们是玩家终端代扣材料。</p>
 *
 * <p>AE2 类型在这里是 compileOnly 引用（运行期由 AE2 本体提供）；本类只在服务端调用。</p>
 */
public final class Payments {

    private Payments() {
    }

    // ---- 复合入口（tryUpgrade 只调这一个）---------------------------------------------------

    /**
     * 支付一次升级（PLAN §6.3 / A5）。
     *
     * <ol>
     *   <li>创造模式（{@code abilities.instabuild}）：直接成功，**不扣任何东西**（与 §5.2 投料一致）；</li>
     *   <li>ME 通道：核心已接网且整单够付 → 扣网络，成功即返回；</li>
     *   <li>背包通道：整单够付才扣。</li>
     * </ol>
     *
     * @param core 发电核心（提供 {@code getMainNode().getGrid()}）；{@code null} 表示只走背包
     * @return {@code true} = 全部材料已支付（或创造模式）；{@code false} = 两通道都付不起，**一格都没扣**
     */
    public static boolean pay(Player player, PowerCoreBlockEntity core, UpgradeCost cost) {
        if (player == null || cost == null) {
            return false;
        }
        if (player.getAbilities().instabuild) {
            return true;
        }
        List<PaymentPlan.Need> needs = cost.needs();
        if (needs == null) {
            return false;   // 未知物品 / 空标签：不可支付（绝不是免费）
        }
        if (needs.isEmpty()) {
            return true;    // 真正的免费节点
        }
        // 通道 1：ME 网络（核心缺失 = core 为 null 时直接跳过）。
        if (core != null && payFromMe(player, core, cost)) {
            return true;
        }
        // 通道 2：背包（整单成功才扣）。
        return payFromInventory(player, cost);
    }

    // ---- 只读计划（预检 / 缺口共用）--------------------------------------------------------

    /**
     * ME 通道的<b>只读</b>计划；通道不可用（未接网 / 无权访问 / 成本不可解析）时 {@code null}。
     *
     * <p>只跑 {@code SIMULATE}，<b>绝不</b>调用 {@code MODULATE}，
     * 因此可以被 {@code QueueContext#canAffordNow} 每轮安全调用。</p>
     */
    @Nullable
    public static PaymentPlan.Result planForMe(Player player, PowerCoreBlockEntity core, UpgradeCost cost) {
        if (player == null || core == null || cost == null) {
            return null;
        }
        List<PaymentPlan.Need> needs = cost.needs();
        if (needs == null) {
            return null;
        }
        MEStorage storage = meStorageOf(player, core);
        if (storage == null) {
            return null;
        }
        IActionSource source = IActionSource.ofPlayer(player);
        return PaymentPlan.plan(needs, meAvailability(storage, source));
    }

    /**
     * 背包通道的<b>只读</b>计划；成本不可解析时 {@code null}。
     *
     * <p>只数不移：不调用 {@code shrink}，不改任何槽位。</p>
     */
    @Nullable
    public static PaymentPlan.Result planForInventory(Player player, UpgradeCost cost) {
        if (player == null || cost == null) {
            return null;
        }
        List<PaymentPlan.Need> needs = cost.needs();
        if (needs == null) {
            return null;
        }
        Inventory inventory = player.getInventory();
        return PaymentPlan.plan(needs, inventoryAvailability(inventory));
    }

    // ---- 通道 1：ME 网络 ------------------------------------------------------------------

    /**
     * 从玩家的 ME 网络扣料（PLAN §6.3）。
     *
     * <p><b>{@code IActionSource.ofPlayer(player)} 的作用（M2-038 更正）</b>：
     * 它把「谁发起了这次操作」带给 AE2，用于日志与可追溯性。
     * 但它<b>不自动提供权限保护</b> —— 真实访问控制在 {@link #canAccessGrid} 里做。</p>
     *
     * <p><b>防部分支付</b>：</p>
     * <ol>
     *   <li>先按 {@link PaymentPlan} 规划（{@code SIMULATE}），任一需求凑不齐就整体返回
     *       {@code false} —— 此时**尚未**扣任何东西；</li>
     *   <li>再逐项 {@code MODULATE} 真扣（只扣计划里选中的量）；若某一项实际扣到的量不足
     *       （网络在两次调用之间被并行改动的极端情况），把这一项已扣的部分
     *       以及此前所有成功扣过的项**逆序 insert 回去**；{@code insert} 插不回去的余额
     *       退回玩家背包，背包也塞不下就掉在地上。</li>
     * </ol>
     *
     * @param core 核心（提供网格）；离网或没有网格时返回 {@code false}
     */
    public static boolean payFromMe(Player player, PowerCoreBlockEntity core, UpgradeCost cost) {
        if (player == null || core == null || cost == null) {
            return false;
        }
        List<PaymentPlan.Need> needs = cost.needs();
        if (needs == null) {
            return false;
        }
        if (needs.isEmpty()) {
            return true;
        }
        if (!core.isOnline()) {
            return false;   // 未接网（或节点未激活）→ 交给背包分支
        }
        IGrid grid = core.getMainNode().getGrid();
        if (grid == null) {
            return false;
        }
        // 真正扣料必须走 extract(..., MODULATE, ...)；getCachedInventory() 只读且每 tick 至多刷新一次。
        MEStorage storage = grid.getStorageService().getInventory();
        if (storage == null) {
            return false;
        }
        // M2-038（修 P0-3）：真实的访问控制。AE2 存储层不检查 source.player()。
        if (!canAccessGrid(player)) {
            VoidCore.LOGGER.warn("[voidcore] 拒绝 ME 支付：{} 无权访问该网络",
                    player.getGameProfile().getName());
            return false;
        }

        IActionSource source = IActionSource.ofPlayer(player);

        // ---- 阶段 1：规划（只读 SIMULATE；不改动网络）----
        PaymentPlan.Result plan = PaymentPlan.plan(needs, meAvailability(storage, source));
        if (!plan.complete()) {
            return false;   // 任一条需求凑不齐 → 整体失败，且此时一格都没扣
        }

        // ---- 阶段 2：按计划真扣（失败则回滚 + 退还）----
        List<Taken> taken = new ArrayList<>(plan.takes().size());
        for (PaymentPlan.Take take : plan.takes()) {
            AEItemKey key = keyOf(take.itemId());
            if (key == null) {
                refundAll(player, storage, source, taken);
                return false;
            }
            long got = storage.extract(key, take.amount(), Actionable.MODULATE, source);
            if (got > 0L) {
                taken.add(new Taken(key, take.itemId(), got));
            }
            if (got < take.amount()) {
                refundAll(player, storage, source, taken);
                return false;
            }
        }
        return true;
    }

    /**
     * <b>只读</b>判断：ME 通道能否付清整单。
     *
     * <p>与 {@link #payFromMe} 共用同一份 {@link PaymentPlan}，差别只有「不写」。</p>
     *
     * <p><b>为什么不能简单用「背包 + 网络总量够」来回答</b>：{@link #pay} 的两条通道
     * 都是<b>整单</b>成功的（ME 一条、背包一条），不存在「ME 出一半、背包出一半」。</p>
     */
    public static boolean canPayFromMe(Player player, PowerCoreBlockEntity core, UpgradeCost cost) {
        if (player == null || core == null || cost == null) {
            return false;
        }
        if (player.getAbilities().instabuild) {
            return true;   // 创造模式：与 pay 一致，视为无限材料
        }
        PaymentPlan.Result plan = planForMe(player, core, cost);
        return plan != null && plan.complete();
    }

    /**
     * 取本玩家可用的 ME 存储；不可用时返回 {@code null}。
     *
     * <p>三个前置（在线 / 网格存在 / 有权访问）合在这里，是为了让
     * {@link #canPayFromMe} 与 {@link #planForMe} 不会对「能不能扣」给出两个答案。</p>
     */
    @Nullable
    private static MEStorage meStorageOf(Player player, PowerCoreBlockEntity core) {
        if (!core.isOnline()) {
            return null;
        }
        IGrid grid = core.getMainNode().getGrid();
        if (grid == null) {
            return null;
        }
        if (!canAccessGrid(player)) {
            return null;
        }
        return grid.getStorageService().getInventory();
    }

    /** ME 侧的只读可用量：{@code SIMULATE} 问该物品能取多少。绝不用 {@code MODULATE}。 */
    private static PaymentPlan.Availability meAvailability(MEStorage storage, IActionSource source) {
        return (itemId, atMost) -> {
            // 只问需求量，绝不传 Integer.MAX_VALUE —— MEStorage#extract 忽略堆叠上限，
            // 传一个大数只会让返回值失去意义。
            long ask = Math.max(1L, atMost);
            AEItemKey key = keyOf(itemId);
            if (key == null) {
                return 0L;
            }
            return storage.extract(key, ask, Actionable.SIMULATE, source);
        };
    }

    /**
     * 物品 id → AE2 的 key（按「无组件的默认栈」构造）。
     *
     * <p>成本只声明 item 或 tag、不带组件，所以这里用
     * {@code AEItemKey.of(new ItemStack(item))} 是精确的；
     * 未知物品 / {@code Items.AIR} 返回 {@code null}。</p>
     */
    @Nullable
    private static AEItemKey keyOf(String itemId) {
        Item item = itemOf(itemId);
        if (item == null) {
            return null;
        }
        return AEItemKey.of(new ItemStack(item));
    }

    /** 物品 id → {@link Item}；未知 / {@code AIR} 返回 {@code null}。 */
    @Nullable
    private static Item itemOf(String itemId) {
        if (itemId == null || itemId.isBlank()) {
            return null;
        }
        ResourceLocation rl = ResourceLocation.tryParse(itemId);
        if (rl == null) {
            return null;
        }
        Item item = BuiltInRegistries.ITEM.get(rl);
        if (item == null || item == Items.AIR) {
            return null;
        }
        return item;
    }

    /** 已经真正从网络里扣走的一笔（回滚账）。 */
    private record Taken(AEItemKey key, String itemId, long amount) {
    }

    /**
     * 回滚 + 退还：逆序把已扣的量 {@code insert} 回网络。
     *
     * <p><b>{@code MEStorage#insert} 的返回值是「已接受的量」，不是「插不回去的量」</b>
     * （{@code appeng/api/storage/MEStorage.java} 的契约：{@code return the amount inserted}，
     * 与 {@code extract} 返回「实际取出量」同构）。所以退不回去的余额是
     * {@code 已扣量 - clamp(accepted, 0, 已扣量)}。把它当剩余量会让
     * <b>完整退回的物品被再退一份给玩家</b>（凭空造物），
     * 而 {@code accepted == 0} 时又会算出「一点没退回」而静默吞掉。</p>
     *
     * <p>返回值同样可能超过请求量（坏实现），所以两侧都夹紧。</p>
     */
    private static void refundAll(Player player, MEStorage storage, IActionSource source,
                                  List<Taken> taken) {
        for (int i = taken.size() - 1; i >= 0; i--) {
            Taken entry = taken.get(i);
            long accepted = storage.insert(entry.key(), entry.amount(),
                    Actionable.MODULATE, source);
            long refunded = Math.min(Math.max(accepted, 0L), entry.amount());
            long leftover = entry.amount() - refunded;
            if (leftover > 0L) {
                VoidCore.LOGGER.warn(
                        "Failed to roll back {} x {} into the ME network; returning to player",
                        leftover, entry.itemId());
                giveBack(player, entry.key(), leftover);
            }
        }
    }

    /** 把回滚失败的余额退回玩家背包；背包也塞不下就掉在地上（绝不静默吞掉）。 */
    private static void giveBack(Player player, AEItemKey key, long amount) {
        int maxStackSize = key.getMaxStackSize();
        long remaining = amount;
        while (remaining > 0L) {
            int chunk = (int) Math.min(maxStackSize, remaining);
            ItemStack stack = key.toStack(chunk);
            player.getInventory().add(stack);
            if (!stack.isEmpty()) {
                player.drop(stack, false);
            }
            remaining -= chunk;
        }
        player.getInventory().setChanged();
    }

    /** 玩家是否有权使用该 ME 网络进行支付（旁观者 / 非存活玩家不能支付）。 */
    private static boolean canAccessGrid(Player player) {
        if (player.level().isClientSide()) {
            return false;   // 服务端判定不能基于客户端状态
        }
        return !player.isSpectator() && player.isAlive();
    }

    // ---- 通道 2：玩家背包 ------------------------------------------------------------------

    /** 背包是否够付（只读检查，不改动任何槽位）。 */
    public static boolean canPayFromInventory(Player player, UpgradeCost cost) {
        if (player == null || cost == null) {
            return false;
        }
        if (player.getAbilities().instabuild) {
            return true;   // 创造模式：有无限材料
        }
        PaymentPlan.Result plan = planForInventory(player, cost);
        return plan != null && plan.complete();
    }

    /**
     * 从背包扣料。
     *
     * <h3>两段式：先把整份槽位扣减计划算完，再一次性动手</h3>
     * <p>{@link PaymentPlan} 只给出「每个物品扣多少」，落到槽位上还要挑槽。
     * 这一段<b>必须单独走完</b>再改任何一个 {@code ItemStack}：</p>
     * <pre>
     * 1. 只读遍历槽位，算出 List&lt;SlotTake&gt;（槽号 → 扣多少）
     * 2. 任一条需求在槽位上凑不齐 → 直接 return false，【真实背包一格未动】
     * 3. 全部凑齐 → 按计划一次性 shrink
     * </pre>
     * <p>旧实现是「按物品边算边 shrink」，于是某个物品凑不齐时，<b>前面的物品已经扣掉了</b> ——
     * 那正是「材料不足但库存已被动过」的部分支付。现在不存在这个窗口。</p>
     *
     * @return {@code true} = 整单成功且已扣除；{@code false} = 背包未发生任何变化
     */
    public static boolean payFromInventory(Player player, UpgradeCost cost) {
        if (player == null || cost == null) {
            return false;
        }
        if (player.getAbilities().instabuild) {
            return true;
        }
        List<PaymentPlan.Need> needs = cost.needs();
        if (needs == null) {
            return false;
        }
        if (needs.isEmpty()) {
            return true;
        }
        Inventory inventory = player.getInventory();
        PaymentPlan.Result plan = PaymentPlan.plan(needs, inventoryAvailability(inventory));
        if (!plan.complete()) {
            return false;   // 规划失败：真实背包未被触碰
        }

        // ---- 阶段 1：只读地算出每个槽扣多少 ----
        List<SlotTake> slotPlan = planSlots(inventory, plan.takes());
        if (slotPlan == null) {
            // 规划说够、槽位却凑不齐（同一 tick 内背包被别的代码动过）：
            // 一律失败，绝不部分扣除。
            VoidCore.LOGGER.error("[voidcore] 背包槽位与规划不一致，本次支付取消（未扣任何材料）");
            return false;
        }

        // ---- 阶段 2：一次性执行 ----
        for (SlotTake take : slotPlan) {
            inventory.getItem(take.slot()).shrink(take.count());
        }
        inventory.setChanged();
        return true;
    }

    /** 从某个槽扣多少个。 */
    private record SlotTake(int slot, int count) {
    }

    /**
     * 把「每个物品扣多少」落到「每个槽扣多少」；凑不齐返回 {@code null}。
     *
     * <p><b>只读</b>：本方法不调用 {@code shrink}，也不改影子数组以外的任何东西。
     * 影子数量在方法内部记账，所以同一槽不会被两条账重复扣。</p>
     */
    @Nullable
    private static List<SlotTake> planSlots(Inventory inventory, List<PaymentPlan.Take> takes) {
        int slots = inventory.getContainerSize();
        int[] shadow = new int[slots];
        for (int s = 0; s < slots; s++) {
            ItemStack stack = inventory.getItem(s);
            shadow[s] = stack.isEmpty() ? 0 : stack.getCount();
        }
        List<SlotTake> out = new ArrayList<>(takes.size());
        for (PaymentPlan.Take take : takes) {
            Item item = itemOf(take.itemId());
            if (item == null) {
                return null;
            }
            ItemStack sample = new ItemStack(item);
            long remaining = take.amount();
            for (int s = 0; s < slots && remaining > 0L; s++) {
                if (shadow[s] <= 0) {
                    continue;
                }
                ItemStack stack = inventory.getItem(s);
                if (!stack.is(sample.getItem())) {
                    continue;
                }
                int takeNow = (int) Math.min(remaining, shadow[s]);
                shadow[s] -= takeNow;   // ★ 影子记账：后续账看不到已被预定的量
                remaining -= takeNow;
                out.add(new SlotTake(s, takeNow));
            }
            if (remaining > 0L) {
                return null;   // 该物品在槽位上凑不齐 → 整单失败
            }
        }
        return out;
    }

    /** 背包侧的只读可用量：按物品身份累计所有槽位（与扣款口径 {@code stack.is(item)} 一致）。 */
    private static PaymentPlan.Availability inventoryAvailability(Inventory inventory) {
        return (itemId, atMost) -> {
            Item item = itemOf(itemId);
            if (item == null) {
                return 0L;
            }
            ItemStack sample = new ItemStack(item);
            int slots = inventory.getContainerSize();
            long total = 0L;
            for (int s = 0; s < slots; s++) {
                ItemStack stack = inventory.getItem(s);
                if (!stack.isEmpty() && stack.is(sample.getItem())) {
                    total += stack.getCount();
                    if (total >= atMost) {
                        return atMost;   // 够问的量就停，别为一个大数扫全背包
                    }
                }
            }
            return total;
        };
    }

    // ---- 显示辅助 -------------------------------------------------------------------------

    /** 把材料列表格式化成 tooltip 用的字符串，例如 {@code 8x ae2:fluix_crystal}。 */
    public static String describe(List<ItemStack> items) {
        StringBuilder sb = new StringBuilder();
        for (ItemStack stack : items) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(stack.getCount()).append('x').append(stack.getItem());
        }
        return sb.toString();
    }
}
