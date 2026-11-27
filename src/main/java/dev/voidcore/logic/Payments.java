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
     * <p>{@code IActionSource.ofPlayer(player)} 是**必须**的：它触发 AE2 的安全终端/权限校验
     * （别人的网络不给扣）。不能用 {@code IActionSource.empty()}（会被当作机器，可能绕过权限）。</p>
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

    /** 把已经扣过的材料逆序塞回网络（防部分支付）；塞不回去只记日志，不再尝试其它补偿。 */
    private static void rollback(MEStorage storage, IActionSource source,
                                 List<AEItemKey> keys, List<Long> amounts) {
        for (int i = keys.size() - 1; i >= 0; i--) {
            long leftover = storage.insert(keys.get(i), amounts.get(i), Actionable.MODULATE, source);
            if (leftover > 0L) {
                VoidCore.LOGGER.warn("Failed to roll back {} x {} into the ME network",
                        leftover, keys.get(i));
            }
        }
    }

    // ---- 通道 2：玩家背包 ------------------------------------------------------------------

    /**
     * 背包是否够付（只读检查，不改动任何槽位）。
     *
     * <p>逐项统计 {@code item + count}（忽略 NBT / 数据组件），任一项不足即 {@code false}。
     * 创造模式恒 {@code true}（有无限材料）。</p>
     */
    public static boolean canPayFromInventory(Player player, UpgradeCost cost) {
        if (player == null || cost == null) {
            return false;
        }
        if (player.getAbilities().instabuild) {
            return true;
        }
        Inventory inventory = player.getInventory();
        for (ItemStack need : cost.items()) {
            if (need == null || need.isEmpty()) {
                continue;
            }
            if (countInInventory(inventory, need) < need.getCount()) {
                return false;
            }
        }
        return true;
    }

    /**
     * 从背包扣料；成功返回 {@code true}。
     *
     * <p>「先全量校验、再扣减」：先 {@link #canPayFromInventory} 确认整单够付，
     * 再逐项 {@code ItemStack#shrink(int)}，最后 {@code Inventory#setChanged()} 让客户端同步。
     * 创造模式只校验不扣。</p>
     */
    public static boolean payFromInventory(Player player, UpgradeCost cost) {
        if (!canPayFromInventory(player, cost)) {
            return false;
        }
        if (player.getAbilities().instabuild) {
            return true;
        }
        Inventory inventory = player.getInventory();
        for (ItemStack need : cost.items()) {
            if (need == null || need.isEmpty()) {
                continue;
            }
            int remaining = need.getCount();
            for (int slot = 0; slot < inventory.getContainerSize() && remaining > 0; slot++) {
                ItemStack stack = inventory.getItem(slot);
                if (stack.isEmpty() || !stack.is(need.getItem())) {
                    continue;
                }
                int take = Math.min(remaining, stack.getCount());
                stack.shrink(take);
                remaining -= take;
            }
            if (remaining > 0) {
                // 理论上不可达（canPay 已确认整单够付）。保守返回失败，不冒险“扣一半”。
                return false;
            }
        }
        inventory.setChanged();
        return true;
    }

    /** 背包里匹配该材料的物品总数（只比 item，不比 NBT/组件）。 */
    private static int countInInventory(Inventory inventory, ItemStack need) {
        int total = 0;
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (!stack.isEmpty() && stack.is(need.getItem())) {
                total += stack.getCount();
                if (total >= need.getCount()) {
                    return total; // 够了一项，提前停
                }
            }
        }
        return total;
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
