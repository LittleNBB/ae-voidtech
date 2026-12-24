package dev.voidcore.logic;

import appeng.api.networking.IGrid;
import org.jetbrains.annotations.Nullable;

/**
 * 支付流程读取核心状态的**最小端口**。
 *
 * <p>{@link Payments} 只需要「核心是否在线（已接网）」与「当前 ME 网格」两项只读能力。
 * 由 {@code PowerCoreBlockEntity} 直接实现并传入，避免 {@code logic} 包依赖
 * {@code blockentity} 类型；支付逻辑本身仍全部留在 {@link Payments}。</p>
 */
public interface PaymentCorePort {

    /** 核心当前是否在线（已接入 ME 网格）。 */
    boolean isOnline();

    /**
     * 核心当前的主 ME 网格；未接网 / 节点尚未创建时返回 {@code null}。
     */
    @Nullable
    IGrid getGrid();
}
