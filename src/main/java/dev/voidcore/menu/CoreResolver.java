package dev.voidcore.menu;

import org.jetbrains.annotations.Nullable;

import dev.voidcore.blockentity.PowerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/**
 * 「终端是否接网、当前网格上有哪台核心」的求值接缝 —— AE2 类型（{@code IGrid} / {@code IPartHost}）
 * 留在 {@code VoidTerminalPart}，菜单只认识本接口与 {@link PowerCoreBlockEntity}。
 *
 * <p>方法都按<b>维度 + 坐标</b>求值而不是持有 BE 实例：区块卸载会重建实例，
 * 同坐标仍是同一台核心，而一个已不属于这个世界的旧实例 {@code isRemoved()} 未必为 true。</p>
 *
 * <p>只在服务端主线程调用（采样发生在 {@code broadcastChanges}）。</p>
 */
public interface CoreResolver {

    /** 终端此刻是否接入 ME 网格（判「有没有接上网络」，不是「网络通不通电」）。 */
    boolean terminalConnected();

    /**
     * 当前网格上第一台可用核心；没有则 {@code null}。只用于建立<b>初始</b>绑定。
     *
     * <p>实现方必须跳过 {@code getLevel() == null} 的核心：没有维度的核心无法构成
     * 「维度 + 坐标」身份，绑定它等于绑定一个永远解析不回来的坐标。</p>
     */
    @Nullable
    PowerCoreBlockEntity firstCore();

    /**
     * 在<b>当前网格</b>上找回「维度 + 坐标」都对得上的那台核心。
     *
     * <p>{@code dimension} <b>不可为 null</b>：调用方必须先建立绑定身份。实现方对
     * {@code null} 维度应直接返回 {@code null}（无法判定维度匹配，不能当作通配）。</p>
     *
     * <p>返回 {@code null} 的语义是确定的「不在了」，调用方据此判定断连，
     * <b>不得</b>退化成随便换一台 —— 那会让玩家对着 A 的界面买到 B 的升级。
     * 实现方不得为查找核心而强制加载区块。</p>
     */
    @Nullable
    PowerCoreBlockEntity resolve(BlockPos corePos, ResourceKey<Level> dimension);
}
