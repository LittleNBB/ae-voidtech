package dev.voidcore.compat.ae2;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.storage.MEStorage;
import dev.voidcore.logic.FeRouting;
import net.minecraft.core.HolderLookup;
import org.jetbrains.annotations.Nullable;

/**
 * 插卡时把 FE 直接写进核心当前所在 ME 网络的唯一出口。
 *
 * <h2>它只做一件事</h2>
 * <p>拿「本 tick 要约量」去问网络库存要不要，返回<b>实际接受的整数</b>。
 * 至于「要约多少」「接受后怎么记账」，全在纯 JDK 的 {@link FeRouting} 里。</p>
 *
 * <h2>为什么用 {@code IActionSource.ofMachine(core)}</h2>
 * <p>网络库存可能按来源做安全判定。以「机器」身份发起的写入，与核心在别处
 * （抽料、合成产物入网）使用的是同一个身份，也不会触发 AE2 的递归保护。</p>
 *
 * <h2>节点与网格</h2>
 * <p>取<b>核心自己</b>的 actionable 节点（不是 {@code grid.getPivot()} —— pivot 可能是网络里
 * 任意一台别的设备），同时要求 {@code node.isActive()} 为真且它的网格就是本次要写的网格。
 * {@code isActive()} 覆盖了「已供电 + 频道满足 + 网格启动完成」三件事：
 * Applied Flux 的 FE 存储元件与 AE2 Drive 一样，只在通道在线时挂载库存，
 * 所以未通电的网络本来就无处可写，不必也不能只靠 {@code hasGridBooted} 单独判定。</p>
 */
public final class MeFeRouting {

    private MeFeRouting() {
    }

    /**
     * 把 {@code amount} FE 尝试写进 {@code grid} 所在网络的 FE 存储。
     *
     * @param grid       核心当前的网格（物理连接或量子链接合并后的同一个网格）
     * @param core       发起方（{@code IActionSource.ofMachine} 的机器身份）
     * @param registries 注册表访问器，供 {@link MeFeKey} 解码 key
     * @param amount     要约量（整数 FE，{@code <= 0} 直接返回 0）
     * @return 网络<b>实际接受</b>的数量；无网格 / 节点不活跃 / 网格不一致 / 无 FE 存储元件时返回 0
     */
    public static long insert(@Nullable IGrid grid, @Nullable IActionHost core,
                              @Nullable HolderLookup.Provider registries, long amount) {
        if (grid == null || amount <= 0L || core == null) {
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

        // ③ FE 频道：没装 Applied Flux 时返回 null → 本 tick 不直存（退化为纯本地缓冲）。
        AEKey key = MeFeKey.resolve(registries);
        if (key == null) {
            return 0L;
        }

        long accepted = storage.insert(key, amount, Actionable.MODULATE, IActionSource.ofMachine(core));
        // 防御：外部实现返回负数或超过请求量的值都按「最多请求量」处理。
        return Math.max(0L, Math.min(accepted, amount));
    }
}
