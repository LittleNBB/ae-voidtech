package dev.voidcore.upgrade.server;

import java.util.function.Supplier;

import dev.voidcore.upgrade.UpgradeNode;
import dev.voidcore.upgrade.UpgradeTreeSnapshot;

/**
 * 升级购买请求的服务端应用用例。
 *
 * <p>网络层只负责载荷输入校验、线程约定和菜单绑定授权；本类用同一份服务端快照完成
 * 版本、节点存在性与可购买性准入，再沿既有 {@code PowerCoreBlockEntity#tryUpgrade}
 * 执行购买。幂等闸门、时代/前置、计价、扣料、写等级与同步仍全部由既有用例负责。</p>
 */
public final class UpgradePurchaseUseCase {

    private UpgradePurchaseUseCase() {
    }

    /** 已通过菜单绑定校验的购买目标；网络适配层把玩家与核心绑定到这个窄入口。 */
    @FunctionalInterface
    public interface PurchaseTarget {
        boolean tryUpgrade(String nodeId, int expectedLevel);
    }

    /** 准入或购买结果。反馈文案由网络层按结果发送，核心拒绝时沿用核心自己的提示。 */
    public enum Outcome {
        PURCHASED,
        UNAVAILABLE,
        STALE_GENERATION,
        NODE_NOT_FOUND,
        NODE_DISABLED,
        NO_AUTHORIZED_CORE,
        REFUSED
    }

    /**
     * 对一条已通过输入校验的购买请求执行服务端准入与购买。
     *
     * @param snapshot          本次请求校验使用的服务端快照
     * @param expectedGeneration 客户端请求携带的快照版本
     * @param nodeId            请求携带的节点 id（裸名或本模组完整写法）
     * @param expectedLevel     已由网络层校验为非负的期望等级，原样交给既有购买用例
     * @param authorizedTarget  只有准入通过后才调用，返回菜单绑定授权的购买目标；null 表示授权失败
     */
    public static Outcome execute(UpgradeTreeSnapshot snapshot,
                                  int expectedGeneration,
                                  String nodeId,
                                  int expectedLevel,
                                  Supplier<PurchaseTarget> authorizedTarget) {
        if (snapshot == null) {
            return Outcome.UNAVAILABLE;
        }
        if (snapshot.generation() != expectedGeneration) {
            return Outcome.STALE_GENERATION;
        }
        UpgradeNode node = snapshot.getNode(ServerUpgradeAccess.normalize(nodeId)).orElse(null);
        if (node == null) {
            return Outcome.NODE_NOT_FOUND;
        }
        if (!node.enabled()) {
            return Outcome.NODE_DISABLED;
        }
        PurchaseTarget target = authorizedTarget.get();
        if (target == null) {
            return Outcome.NO_AUTHORIZED_CORE;
        }
        return target.tryUpgrade(node.id(), expectedLevel)
                ? Outcome.PURCHASED
                : Outcome.REFUSED;
    }
}
