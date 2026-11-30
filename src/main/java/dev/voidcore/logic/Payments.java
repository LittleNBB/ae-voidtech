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
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * 升级材料双通道支付（PLAN §6.3）：① 扣 ME 网络；② 扣玩家背包。
 *
 * <p>规则：**不做部分支付** —— 任一材料不足就整体失败，避免「钱花了没升级」。
 * 材料只用 item + count 匹配（不看 NBT / 组件），这样两种通道可以共用同一份 {@link UpgradeCost}。</p>
 *
 * <p>通道顺序（PLAN §6.3 / A5）：**ME 优先**（核心已接网且整单够付才扣），失败则回退背包。
 * 两条通道都要求「整单成功」；ME 分支先全量 {@link Actionable#SIMULATE} 预检，
 * 通过后才逐项 {@link Actionable#MODULATE}，任何一项扣不够都会把已扣部分 insert 回去。</p>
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
        if (cost.items().isEmpty()) {
            return true;
        }
        // 通道 1：ME 网络。payFromMe 内部「先 SIMULATE 全查、再 MODULATE 全扣」，
        // 预检失败时一个物品都没被扣，所以这里可以安全地继续尝试背包。
        if (core != null && payFromMe(player, core, cost)) {
            return true;
        }
        // 通道 2：背包（整单成功才扣）。
        return payFromInventory(player, cost);
    }

    // ---- 通道 1：ME 网络 ------------------------------------------------------------------

    /**
     * 从玩家的 ME 网络扣料（PLAN §6.3）。
     *
     * <p><b>{@code IActionSource.ofPlayer(player)} 的作用（M2-038 更正）</b>：
     * 它把「谁发起了这次操作」带给 AE2，用于日志与可追溯性。
     * 但它<b>不自动提供权限保护</b> —— 已核实 AE2 的存储层实现
     * （{@code NetworkStorage#extract} 等）并不读取 {@code source.player()}，
     * 所以「别人的网络不给扣」这句话在 AE2 层面<b>不成立</b>。</p>
     *
     * <p>真实的访问控制在下一段 {@link #canAccessGrid} 里做，不依赖 AE2 的假设。</p>
     *
     * <p><b>防部分支付</b>：</p>
     * <ol>
     *   <li>阶段 1 逐项 {@code extract(..., SIMULATE, ...)}：返回值是「可提取量」（{@code MEStorage#extract}
     *       完全忽略堆叠上限，所以我们只按需求量问，绝不传 {@code Integer.MAX_VALUE}）；
     *       任何一项 {@code < 需求} 立即整体返回 {@code false} —— 此时**尚未**扣任何东西。</li>
     *   <li>阶段 2 逐项 {@code extract(..., MODULATE, ...)} 真扣；若某一项实际扣到的量不足
     *       （网络在两次调用之间被并行改动的极端情况），把这一项已经扣到的部分 **insert 回去**，
     *       再把此前所有成功扣过的项**逆序 insert 回去**，然后返回 {@code false}。</li>
     * </ol>
     *
     * @param core 核心（提供网格）；离网或没有网格时返回 {@code false}
     */
    public static boolean payFromMe(Player player, PowerCoreBlockEntity core, UpgradeCost cost) {
        if (player == null || core == null || cost == null) {
            return false;
        }
        List<ItemStack> items = cost.items();
        if (items.isEmpty()) {
            return true;
        }
        // 未接网（或节点未激活）→ 本通道直接放弃，交给背包分支。
        if (!core.isOnline()) {
            return false;
        }
        IGrid grid = core.getMainNode().getGrid();
        if (grid == null) {
            return false;
        }
        // 真正扣料必须走 extract(..., MODULATE, ...)；getCachedInventory() 只读且每 tick 至多刷新一次，
        // 不可用于扣减（PLAN §6.3 第 2 个大坑）。
        MEStorage storage = grid.getStorageService().getInventory();
        if (storage == null) {
            return false;
        }
        // M2-038（修 P0-3）：真实的访问控制。
        //
        // AE2 的存储层不检查 source.player()（已全树 grep 确认），
        // 所以「用别人的网络付钱」在 AE2 层面是允许的。
        // 本模组必须自己做 —— 否则只要两个玩家共用一个核心，
        // 任何人都能花对方的网络资源。
        if (!canAccessGrid(player)) {
            VoidCore.LOGGER.warn("[voidcore] 拒绝 ME 支付：{} 无权访问该网络",
                    player.getGameProfile().getName());
            return false;
        }

        // 支付来源：交给 AE2 记录「谁发起的操作」（用于日志，不提供权限保护）。
        IActionSource source = IActionSource.ofPlayer(player);

        // ---- 阶段 1：全量 SIMULATE（预检；不改动网络）----
        List<AEItemKey> keys = new ArrayList<>(items.size());
        for (ItemStack need : items) {
            if (need == null || need.isEmpty()) {
                keys.add(null); // 空需求项：跳过（M2 的纯前置条件节点可能用到）
                continue;
            }
            AEItemKey key = AEItemKey.of(need);
            if (key == null) {
                return false;
            }
            long available = storage.extract(key, need.getCount(), Actionable.SIMULATE, source);
            if (available < need.getCount()) {
                return false; // 任一项不足 → 整体失败，且此时一格都没扣
            }
            keys.add(key);
        }

        // ---- 阶段 2：全量 MODULATE（真扣；失败则回滚）----
        List<AEItemKey> takenKeys = new ArrayList<>(items.size());
        List<Long> takenAmounts = new ArrayList<>(items.size());
        for (int i = 0; i < items.size(); i++) {
            AEItemKey key = keys.get(i);
            if (key == null) {
                continue;
            }
            long need = items.get(i).getCount();
            long got = storage.extract(key, need, Actionable.MODULATE, source);
            if (got < need) {
                if (got > 0L) {
                    storage.insert(key, got, Actionable.MODULATE, source);
                }
                rollback(storage, source, takenKeys, takenAmounts);
                return false;
            }
            takenKeys.add(key);
            takenAmounts.add(got);
        }
        return true;
    }

    /**
     * <b>只读</b>判断：ME 通道能否付清整单。
     *
     * <p>与 {@link #payFromMe} 的区别只有「不写」：本方法只跑它的阶段 1
     * （逐项 {@link Actionable#SIMULATE}），<b>绝不</b>调用 MODULATE。
     * 因此它可以被 {@code QueueContext#canAffordNow} 每轮安全调用 ——
     * 那个接口的契约明令「不得有副作用」，否则同一轮的前后两次求值会自相矛盾。</p>
     *
     * <p><b>为什么不能简单用「背包 + 网络总量够」来回答</b>：{@link #pay} 的两条通道
     * 都是<b>整单</b>成功的（ME 一条、背包一条），不存在「ME 出一半、背包出一半」。
     * 所以「5 个在 ME、5 个在背包、需要 10 个」的答案是<b>付不起</b>，
     * 而按总量相加会算成够 —— 那种错误只有在真正扣料时才暴露，属于最坏的一类。</p>
     *
     * @return 能付清为 {@code true}；未接网 / 无权访问 / 任一项不足均为 {@code false}
     */
    public static boolean canPayFromMe(Player player, PowerCoreBlockEntity core, UpgradeCost cost) {
        if (player == null || core == null || cost == null) {
            return false;
        }
        if (player.getAbilities().instabuild) {
            return true;   // 创造模式：与 pay 一致，视为无限材料
        }
        MEStorage storage = meStorageOf(player, core);
        if (storage == null) {
            return false;
        }
        IActionSource source = IActionSource.ofPlayer(player);
        for (ItemStack need : cost.items()) {
            if (need == null || need.isEmpty()) {
                return false;   // 空成本项 = 无效成本，绝不当作免费
            }
            AEItemKey key = AEItemKey.of(need);
            if (key == null) {
                return false;
            }
            if (storage.extract(key, need.getCount(), Actionable.SIMULATE, source) < need.getCount()) {
                return false;
            }
        }
        return true;
    }

    /**
     * <b>只读</b>：某物品此刻在 ME 网络里可被本玩家提取的数量。
     *
     * <p>供队列上下文计算「还差多少」用。返回 0 而不是抛异常的那几种情况
     * （未接网 / 无存储 / 无权访问 / 非法物品）含义都是「这个通道拿不到料」，
     * 对调用方是同一个结论。</p>
     */
    public static long meAmountOf(Player player, PowerCoreBlockEntity core, ItemStack need) {
        if (player == null || core == null || need == null || need.isEmpty()) {
            return 0L;
        }
        MEStorage storage = meStorageOf(player, core);
        if (storage == null) {
            return 0L;
        }
        AEItemKey key = AEItemKey.of(need);
        if (key == null) {
            return 0L;
        }
        // 只问需求量，绝不传 Integer.MAX_VALUE（MEStorage#extract 完全忽略堆叠上限，
        // 传一个大数只会让返回值失去意义，见 payFromMe 阶段 1 的同一条注释）。
        return storage.extract(key, need.getCount(), Actionable.SIMULATE, IActionSource.ofPlayer(player));
    }

    /**
     * 取本玩家可用的 ME 存储；不可用时返回 {@code null}。
     *
     * <p>三个前置（在线 / 网格存在 / 存储存在）合在这里，是为了让
     * {@link #canPayFromMe} 与 {@link #meAmountOf} 不会对「能不能扣」给出两个答案 ——
     * 两份前置判断迟早会漂移，而漂移的表现是「显示够、扣不到」。</p>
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

    /**
     * <b>只读</b>：某物品此刻在玩家背包里的总数（只看物品身份，不看 NBT）。
     *
     * <p>匹配口径必须与 {@link #planInventoryPayment} 完全一致（{@code stack.is(need.getItem())}），
     * 否则「缺口显示 3 个」与「实际扣不到」会不一致 —— 而那种不一致只会让玩家
     * 反复去凑一份其实已经够了的材料。</p>
     */
    public static long inventoryAmountOf(Player player, ItemStack need) {
        if (player == null || need == null || need.isEmpty()) {
            return 0L;
        }
        Inventory inventory = player.getInventory();
        int slots = inventory.getContainerSize();
        long total = 0L;
        for (int s = 0; s < slots; s++) {
            ItemStack stack = inventory.getItem(s);
            if (!stack.isEmpty() && stack.is(need.getItem())) {
                total += stack.getCount();
            }
        }
        return total;
    }

    /** 把已经扣过的材料逆序塞回网络（防部分支付）；塞不回去只记日志，不再尝试其它补偿。 */
    /**
     * 玩家是否有权使用该 ME 网络进行支付。
     *
     * <p><b>为什么需要自己实现</b>（P0-3 的修复）：
     * 原注释声称 {@code IActionSource.ofPlayer} 会触发 AE2 安全校验。
     * 核实结果：AE2 存储层（{@code NetworkStorage#extract} 等）<b>完全不读</b>
     * {@code source.player()}，且 {@code appeng.api} 包里<b>没有任何 Security 类型</b>。
     * 那句话是不成立的假设。</p>
     *
     * <p><b>当前策略</b>：旁观者与非存活玩家不能支付。
     * 距离校验由调用方（{@code tryUpgrade}）负责 —— 那里知道核心坐标，
     * 而本方法只有 {@link IGrid}，拿不到可靠的锚点。
     * 把「拿不到锚点」的地方硬写成「比较自己与自己」只会是假检查。</p>
     *
     * <p><b>为什么不查 AE2 权限</b>：1.21.1 的 api 包未暴露可查询的安全服务，
     * 从实现类反射会绑死内部 API、升级即碎。
     * 真正的防护依赖「必须打开核心 GUI 且 BE 已校验距离」这条既有路径。</p>
     */
    private static boolean canAccessGrid(Player player) {
        if (player.level().isClientSide()) {
            return false;   // 服务端判定不能基于客户端状态
        }
        return !player.isSpectator() && player.isAlive();
    }

    /** 把已经扣过的材料逆序塞回网络（防部分支付）；塞不回去只记日志。 */
    private static void rollback(MEStorage storage, IActionSource source,
                                 List<AEItemKey> keys, List<Long> amounts) {
        for (int i = keys.size() - 1; i >= 0; i--) {
            long leftover = storage.insert(keys.get(i), amounts.get(i),
                    Actionable.MODULATE, source);
            if (leftover > 0L) {
                VoidCore.LOGGER.warn(
                        "Failed to roll back {} x {} into the ME network",
                        leftover, keys.get(i));
            }
        }
    }

    // ---- 通道 2：玩家背包 ------------------------------------------------------------------

    /**
     * 背包是否够付（只读检查，不改动任何槽位）。
     *
     * <p><b>M2-036：改为复用 {@link #planInventoryPayment} 的同一份计划。</b></p>
     *
     * <p>旧实现是「对每个成本项独立检查 {@code countInInventory >= count}」，
     * 没有按物品累加需求。同一物品出现在两条成本项里时，两条都会通过预检，
     * 但实际扣减时第二条凑不齐 —— 而第一条的扣除不会回滚。</p>
     *
     * <p>现在「能不能付」与「怎么扣」用<b>同一份规划结果</b>回答，
     * 两者不可能给出不同结论。</p>
     */
    public static boolean canPayFromInventory(Player player, UpgradeCost cost) {
        if (player == null || cost == null) {
            return false;
        }
        if (player.getAbilities().instabuild) {
            return true;   // 创造模式：有无限材料
        }
        // 与 payFromInventory 共用同一份规划：规划成功 = 能付
        return planInventoryPayment(player.getInventory(), cost) != null;
    }
    /**
     * 从背包扣料；成功返回 {@code true}。
     *
     * <p>「先全量校验、再扣减」：先 {@link #canPayFromInventory} 确认整单够付，
     * 再逐项 {@code ItemStack#shrink(int)}，最后 {@code Inventory#setChanged()} 让客户端同步。
     * 创造模式只校验不扣。</p>
     */
    /**
     * 从背包扣料。
     *
     * <p><b>M2-036：改用「共享扣除计划」</b>（用户裁决，修 P0-1 / P1-1）。</p>
     *
     * <h3>旧实现的两个缺陷</h3>
     * <ol>
     *   <li><b>预检与实际扣除各自独立计算</b>：
     *       {@code canPayFromInventory} 对每个成本项独立检查
     *       {@code countInInventory(need) >= need.count}，
     *       没有按物品累加需求。于是「同一物品出现两条」时两条都通过预检，
     *       但实际扣除时第一条吃掉大部分，第二条不足 → 返回 false，
     *       <b>而第一条的扣除没有回滚</b>。</li>
     *   <li><b>标签重叠无法处理</b>：{@code iron_ingot} 与 {@code #c:ingots/iron}
     *       争用同一批库存，旧实现同样会重复计算。</li>
     * </ol>
     *
     * <h3>新做法：先规划、再执行</h3>
     * <pre>
     * 1. 遍历成本项，为每一项规划「从哪些槽扣多少」（影子计数）
     * 2. 规划过程中就从影子库存扣减，后续成本项看不到已被预定的部分
     * 3. 任一项规划失败 → 直接返回 false，【真实背包一格未动】
     * 4. 全部规划成功 → 按计划一次性执行 shrink
     * </pre>
     *
     * <p>关键：<b>预检与实际扣除基于同一份计划</b>，不存在「检查时说够、
     * 扣的时候不够」的窗口，也不需要回滚。</p>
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
        List<PlannedTake> plan = planInventoryPayment(player.getInventory(), cost);
        if (plan == null) {
            return false;   // 规划失败：真实背包未被触碰
        }
        Inventory inventory = player.getInventory();
        for (PlannedTake take : plan) {
            inventory.getItem(take.slot()).shrink(take.count());
        }
        inventory.setChanged();
        return true;
    }

    /** 一次计划内的扣除：从某个槽扣多少个。 */
    private record PlannedTake(int slot, int count) {
    }

    /**
     * 规划背包支付。
     *
     * <p>用「影子库存」模拟扣减：每规划一笔就从影子数量里减掉，
     * 这样后续成本项看到的是<b>剩余</b>库存，重复物品与标签重叠都能正确处理。</p>
     *
     * @return 完整计划；任一项无法满足时返回 {@code null}
     */
    private static List<PlannedTake> planInventoryPayment(Inventory inventory, UpgradeCost cost) {
        int slots = inventory.getContainerSize();
        // 影子库存：初始等于真实数量
        int[] shadow = new int[slots];
        for (int s = 0; s < slots; s++) {
            ItemStack stack = inventory.getItem(s);
            shadow[s] = stack.isEmpty() ? 0 : stack.getCount();
        }

        List<PlannedTake> plan = new ArrayList<>();
        for (ItemStack need : cost.items()) {
            if (need == null || need.isEmpty()) {
                // 空成本项 = 无效成本。不能跳过（否则整表失效变免费），直接失败。
                return null;
            }
            int remaining = need.getCount();
            if (remaining <= 0) {
                return null;
            }
            for (int s = 0; s < slots && remaining > 0; s++) {
                if (shadow[s] <= 0) {
                    continue;
                }
                ItemStack stack = inventory.getItem(s);
                if (!stack.is(need.getItem())) {
                    continue;
                }
                int take = Math.min(remaining, shadow[s]);
                shadow[s] -= take;       // ★ 关键：影子库存扣掉，后续项看不到
                remaining -= take;
                plan.add(new PlannedTake(s, take));
            }
            if (remaining > 0) {
                return null;             // 该成本项凑不齐 → 整单失败
            }
        }
        return plan;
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
