package dev.voidcore.upgrade.queue;

import dev.voidcore.logic.MatterPortGate;
import dev.voidcore.upgrade.UpgradePlayerState;
import dev.voidcore.upgrade.UpgradeTreeSnapshot;
import dev.voidcore.upgrade.UpgradeUnlockEvaluator;

/**
 * 「缺物质转化端口」这一队列阻塞的<b>纯决策</b>。
 *
 * <p>把 {@link QueueContext#missingMatterPort(String)} 的判定从 MC 实现
 * （{@code CoreQueueContext}）里抽成一个零 Minecraft 依赖的纯函数，好让 JUnit 直接覆盖
 * —— 尤其是「{@code EraLocked} 等真实阻塞不得被误报成缺端口」这条最容易写错的边界。</p>
 *
 * <h2>为什么缺端口不能复用「前置」通道</h2>
 * <p>{@code matter_conversion_port} 是<b>方块</b>的注册路径，不是升级节点：它不在升级树快照里，
 * 玩家也永远买不到它。把它塞进 {@link QueueContext#firstUnmetPrerequisite(String)} 会让队列
 * 对玩家说「等前置 matter_conversion_port（买下它就能推进）」—— 一条不存在的购买路径。
 * 所以缺端口必须走独立的 {@link QueueBlockReason.MissingMatterPort}。</p>
 *
 * <h2>判定顺序（本类存在的核心理由）</h2>
 * <p>只有当<b>升级 evaluator 本身允许购买</b>、且端口研究门槛单独阻挡时才判定缺端口。
 * {@code EraLocked} / {@code NodeDisabled} / {@code GroupNotSatisfied} / {@code not} 条件 /
 * 已购 / 隔离 都会让 {@link UpgradeUnlockEvaluator#evaluate} 返回 {@code canPurchase=false}，
 * 这些原因各自沿用原有流程，绝不在这里被改报成「缺端口」。</p>
 */
public final class MatterPortQueueGate {

    private MatterPortQueueGate() {
        // 纯静态工具类：无状态、不读时钟、不碰世界。
    }

    /**
     * 该节点此刻是否「<b>只因</b>缺物质转化端口而不可研究」。
     *
     * @param snapshot        升级树快照；{@code null} → {@code false}
     * @param state           玩家状态；{@code null} → {@code false}
     * @param nodeId          目标节点 id；{@code null} → {@code false}
     * @param researchAllowed 端口研究门槛此刻是否放行（来自核心的 world 查询）
     * @return 仅当「本可购买」且「端口门槛阻挡」时返回 {@code true}
     */
    public static boolean missingMatterPort(UpgradeTreeSnapshot snapshot,
                                            UpgradePlayerState state,
                                            String nodeId,
                                            boolean researchAllowed) {
        if (snapshot == null || state == null || nodeId == null) {
            return false;
        }
        // 只有三个端口研究节点受端口门槛影响；其它节点永远不走这条原因。
        if (!MatterPortGate.isResearchNode(nodeId)) {
            return false;
        }
        // 关键：evaluator 说不能买时（EraLocked / NodeDisabled / GroupNotSatisfied / not / 已购 / 隔离），
        // 缺端口就不是原因，交给那些既有流程处理 —— 绝不把真实阻塞改报成缺端口。
        if (!UpgradeUnlockEvaluator.evaluate(snapshot, state, nodeId).canPurchase()) {
            return false;
        }
        // evaluator 放行后，端口研究门槛就是唯一的额外条件。
        return !researchAllowed;
    }
}
