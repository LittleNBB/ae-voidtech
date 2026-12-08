package dev.voidcore.compat.ae2;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.storage.MEStorage;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

/**
 * 「结晶返还入库」的<b>唯一出口</b>：它只做写入与夹取，
 * 记账（余数、待入库量、扣减）全在 {@link dev.voidcore.logic.CrystalReturn} /
 * {@link dev.voidcore.logic.CoreProgression} 里。
 *
 * <p>形状照 {@link MeFeRouting} 抄：同一条节点门禁、同一种「问网络要不要、返回实际接受量」
 * 的接口。两处各写一套门禁迟早分叉，而分叉的症状（「电进得去、结晶进不去」）
 * 在游戏里极难定位。</p>
 */
public final class MeItemRouting {

    private MeItemRouting() {
    }

    /**
     * 把 {@code amount} 个 {@code item} 尝试写进 {@code grid} 所在网络的物品库存。
     *
     * <p><b>节点门禁与 {@link MeFeRouting} 完全一致</b>：取<b>核心自己</b>的 actionable 节点
     * （不是 {@code grid.getPivot()}），要求它 {@code isActive()} 且它的网格就是本次要写的网格。
     * 这里刻意不额外判别的运行状态 —— 理由同 MeFeRouting：网络没电时 {@code isActive()}
     * 可能为假，而本核心可能正是网络唯一的电源，多判一层会让「自己发的电自己吃不到」。</p>
     *
     * <p><b>{@code AEItemKey.of(new ItemStack(item))}</b>：无组件的默认栈，与
     * {@code Payments#keyOf} 同口径。结晶物品不带任何组件，这个 key 就是精确的那个。</p>
     *
     * @param grid   核心当前的网格（物理连接或量子链接合并后的同一个网格）
     * @param core   发起方（{@code IActionSource.ofMachine} 的机器身份）
     * @param item   要写入的物品（虚空结晶）
     * @param amount 要约量（{@code <= 0} 直接返回 0）
     * @return 网络<b>实际接受</b>的数量（夹到 {@code [0, amount]}）；
     *         无网格 / 节点不活跃 / 网格不一致 / 无物品库存时返回 0
     */
    public static long insert(@Nullable IGrid grid, @Nullable IActionHost core,
                              @Nullable Item item, long amount) {
        if (grid == null || amount <= 0L || core == null || item == null || item == Items.AIR) {
            return 0L;
        }

        // ① 节点：核心自己的 actionable 节点必须活跃，且它所在的网格就是这个网格。
        IGridNode node = core.getActionableNode();
        if (node == null || !node.isActive() || node.getGrid() != grid) {
            return 0L;
        }

        // ② 网络库存：真正可写的那份视图（getCachedInventory 只读，不能用来写）。
        MEStorage storage = grid.getStorageService() == null
                ? null
                : grid.getStorageService().getInventory();
        if (storage == null) {
            return 0L;
        }

        // ③ 物品 key：用无组件的默认栈构造，与 Payments#keyOf 同一口径。
        AEItemKey key = AEItemKey.of(new ItemStack(item));
        if (key == null) {
            return 0L;
        }

        long accepted = storage.insert(key, amount, Actionable.MODULATE, IActionSource.ofMachine(core));
        // 防御：外部实现返回负数或超过请求量的值都按「最多请求量」处理。
        return Math.max(0L, Math.min(accepted, amount));
    }
}
