package dev.voidcore.upgrade;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link UpgradePurchaseGate} 的行为测试。
 *
 * <p><b>为什么闸门必须有自己的测试</b>：它是「两条入口（网络包 / 菜单按钮）共用的唯一幂等判定」，
 * 一旦它判错，症状是「界面显示可买、点了没反应」或「连点扣两份料」—— 两者都不会在编译期
 * 暴露，也不会让别的测试变红。</p>
 *
 * <p><b>⚠ test 源集零 Minecraft classpath</b>（见 {@code build.gradle:34} 的硬约束）。
 * 所以构造节点时 {@code costs} <b>一律传 {@code List.of()}</b>：
 * {@code CostEntry} 持有 {@code ResourceLocation} / {@code TagKey} / {@code ItemStack}，
 * 真正构造它会在编译期报「找不到符号」。本文件不出现任何 {@code CostEntry} 调用，
 * 也不让含成本项的节点参与 {@code equals} / {@code hashCode} 比较。</p>
 */
class UpgradePurchaseGateTest {

    // ---- 构造助手（与 UpgradePipelineTest 同款：定义 → 校验 → 快照）--------------------------

    /**
     * 普通节点：{@code all} 前置、{@code era=1}、单级、enabled。
     *
     * <p>直接 new 而不是用 {@code NodeBuilder} 的链式写法，是为了让每个用例一眼看出
     * 「这个节点的关键属性是什么」（前置 / era / 入口 / 满级）。{@code costs} 恒为空表，
     * 理由见类注释。</p>
     */
    private static UpgradeNode node(String id, int layer, Integer era, String eraEntry,
                                    int maxLevel, boolean enabled, List<String> all) {
        return new UpgradeNode(id, layer,
                UpgradeNode.Kind.SYSTEM, UpgradeNode.Role.BRANCH,
                UpgradeNode.Pacing.MINOR_UNLOCK,
                all, List.of(), List.of(), List.of(),
                List.of(),           // ← costs：绝不构造 CostEntry（test 源集没有 MC classpath）
                maxLevel, enabled, era, eraEntry, "test", "builtin");
    }

    private static UpgradeNode plain(String id, int layer, Integer era, List<String> all) {
        return node(id, layer, era, null, 1, true, all);
    }

    private static UpgradeNode root() {
        return new UpgradeNode("root", 0,
                UpgradeNode.Kind.ROOT, UpgradeNode.Role.ROOT,
                UpgradeNode.Pacing.MILESTONE,
                List.of(), List.of(), List.of(), List.of(),
                List.of(),
                1, true, null, null, "test", "builtin");
    }

    /** 走完整链路：定义 → 校验 → 快照（与生产路径同一入口）。 */
    private static UpgradeTreeSnapshot snapshotOf(List<UpgradeNode> nodes) {
        UpgradeTreeValidator.Result result = UpgradeTreeValidator.validate(nodes);
        return UpgradeTreeSnapshot.from(nodes, result);
    }

    /** 新玩家：era=1，什么都没买。 */
    private static UpgradePlayerState fresh() {
        return UpgradePlayerState.fresh();
    }

    // ---- 1. 硬门禁 -------------------------------------------------------------------------

    @Nested
    @DisplayName("1. 输入与节点存在性（fail-closed）")
    class HardGates {

        @Test
        @DisplayName("snapshot == null → NO_SNAPSHOT（绝不因为数据缺失就放行）")
        void nullSnapshot() {
            UpgradePurchaseGate.Decision d = UpgradePurchaseGate.check(
                    null, fresh(), "root", UpgradePurchaseGate.LEVEL_UNSPECIFIED);
            assertEquals(UpgradePurchaseGate.Reject.NO_SNAPSHOT, d.reject());
            assertFalse(d.ok());
            assertNull(d.reason(), "输入缺失不属于任何规则原因，不该伪造一个");
        }

        @Test
        @DisplayName("节点不存在 → NO_NODE，且原因可定位")
        void unknownNode() {
            UpgradeTreeSnapshot snap = snapshotOf(List.of(root()));
            UpgradePurchaseGate.Decision d = UpgradePurchaseGate.check(
                    snap, fresh(), "ghost", UpgradePurchaseGate.LEVEL_UNSPECIFIED);
            assertEquals(UpgradePurchaseGate.Reject.NO_NODE, d.reject());
            assertInstanceOf(UpgradeUnlockEvaluator.BlockReason.NodeNotFound.class, d.reason());
        }

        @Test
        @DisplayName("节点 disabled → DISABLED（不参与购买，也不能被当成已完成）")
        void disabledNode() {
            UpgradeTreeSnapshot snap = snapshotOf(List.of(
                    root(),
                    node("ph", 1, 1, null, 1, false, List.of("root"))));
            UpgradePurchaseGate.Decision d = UpgradePurchaseGate.check(
                    snap, fresh(), "ph", UpgradePurchaseGate.LEVEL_UNSPECIFIED);
            assertEquals(UpgradePurchaseGate.Reject.DISABLED, d.reject());
            assertInstanceOf(UpgradeUnlockEvaluator.BlockReason.NodeDisabled.class, d.reason());
        }
    }

    // ---- 2. 幂等闸门 -----------------------------------------------------------------------

    @Nested
    @DisplayName("2. 幂等闸门（STALE_LEVEL）")
    class IdempotencyGate {

        private UpgradeTreeSnapshot tree() {
            // maxLevel=2 的节点：用来区分「落后一级」与「满级」两种拒绝
            return snapshotOf(List.of(
                    root(),
                    node("a", 1, 1, null, 2, true, List.of("root"))));
        }

        @Test
        @DisplayName("expectedLevel 落后（模拟重放包）→ STALE_LEVEL")
        void staleLevel() {
            // 核心已是 1 级，但重放的那条包说「我以为还是 0 级」
            UpgradePlayerState state = UpgradePlayerState.of(Map.of("root", 1, "a", 1), 1);
            UpgradePurchaseGate.Decision d = UpgradePurchaseGate.check(tree(), state, "a", 0);
            assertEquals(UpgradePurchaseGate.Reject.STALE_LEVEL, d.reject());
            assertNull(d.reason(), "幂等闸门与规则层无关，不该编造 BlockReason");
        }

        @Test
        @DisplayName("LEVEL_UNSPECIFIED → 跳过闸门（不返回 STALE_LEVEL）")
        void unspecifiedSkipsGate() {
            // 与上一条同样的状态，只是不声明等级：服务端内部路径的语义
            UpgradePlayerState state = UpgradePlayerState.of(Map.of("root", 1, "a", 1), 1);
            UpgradePurchaseGate.Decision d = UpgradePurchaseGate.check(
                    tree(), state, "a", UpgradePurchaseGate.LEVEL_UNSPECIFIED);
            assertTrue(d.ok(), "未指定等级时不该被幂等闸门拦下，实际 " + d.reject());
        }

        @Test
        @DisplayName("expectedLevel 相等且条件满足 → OK")
        void matchingLevelOk() {
            UpgradePlayerState state = UpgradePlayerState.of(Map.of("root", 1), 1);
            UpgradePurchaseGate.Decision d = UpgradePurchaseGate.check(tree(), state, "a", 0);
            assertTrue(d.ok(), "等级一致 + 前置满足应放行，实际 " + d.reject());
            assertNull(d.reason());
        }

        @Test
        @DisplayName("已满级 → MAXED（且不再是 STALE_LEVEL 已拦的情形）")
        void maxed() {
            // maxLevel=2，玩家已在 2 级；expectedLevel 也报 2 → 通过闸门后撞满级
            UpgradePlayerState state = UpgradePlayerState.of(Map.of("root", 1, "a", 2), 1);
            UpgradePurchaseGate.Decision d = UpgradePurchaseGate.check(tree(), state, "a", 2);
            assertEquals(UpgradePurchaseGate.Reject.MAXED, d.reject());
            assertInstanceOf(UpgradeUnlockEvaluator.BlockReason.LevelMaxed.class, d.reason());
        }
    }

    // ---- 3. 条件与时代（委托 evaluator，不复制逻辑）------------------------------------------

    @Nested
    @DisplayName("3. 条件 / 时代（委托 UpgradeUnlockEvaluator）")
    class Delegated {

        @Test
        @DisplayName("普通节点 era 不足 → ERA_LOCKED")
        void eraLocked() {
            UpgradeTreeSnapshot snap = snapshotOf(List.of(
                    root(),
                    plain("a", 1, 1, List.of("root")),
                    // era=2 的非入口节点（eraEntry 为 null）
                    plain("era2_node", 2, 2, List.of("a"))));
            // 玩家 era=1，前置都满足 —— 仍必须被时代门禁拦住
            UpgradePlayerState state = UpgradePlayerState.of(Map.of("root", 1, "a", 1), 1);
            UpgradePurchaseGate.Decision d = UpgradePurchaseGate.check(snap, state, "era2_node", 0);
            assertEquals(UpgradePurchaseGate.Reject.ERA_LOCKED, d.reject());
            assertInstanceOf(UpgradeUnlockEvaluator.BlockReason.EraLocked.class, d.reason());
        }

        @Test
        @DisplayName("前置不满足 → PREREQ（不把条件问题说成时代问题）")
        void prereqMissing() {
            UpgradeTreeSnapshot snap = snapshotOf(List.of(
                    root(),
                    plain("a", 1, 1, List.of("root"))));
            // a 需要 root，但玩家还没有
            UpgradePurchaseGate.Decision d = UpgradePurchaseGate.check(snap, fresh(), "a", 0);
            assertEquals(UpgradePurchaseGate.Reject.PREREQ, d.reject());
            assertInstanceOf(UpgradeUnlockEvaluator.BlockReason.GroupNotSatisfied.class,
                    d.reason());
        }

        @Test
        @DisplayName("根节点无前置 → OK（可购买 ≠ 已拥有）")
        void rootBuyable() {
            UpgradeTreeSnapshot snap = snapshotOf(List.of(root()));
            UpgradePurchaseGate.Decision d = UpgradePurchaseGate.check(snap, fresh(), "root", 0);
            assertTrue(d.ok(), "root 无前置应可购买，实际 " + d.reject());
        }

        @Test
        @DisplayName("时代入口在时代不足时仍可购买（豁免与判定器同源）")
        void eraEntryExempt() {
            UpgradeTreeSnapshot snap = snapshotOf(List.of(
                    root(),
                    plain("a", 1, 1, List.of("root")),
                    // 入口：era=2，eraEntry 指向自己
                    node("entry", 2, 2, "entry", 1, true, List.of("a"))));
            UpgradePlayerState state = UpgradePlayerState.of(Map.of("root", 1, "a", 1), 1);
            UpgradePurchaseGate.Decision d = UpgradePurchaseGate.check(snap, state, "entry", 0);
            assertTrue(d.ok(), "时代入口不该被自己要打开的门挡住，实际 " + d.reject());
        }

        @Test
        @DisplayName("入口的前置未满足 → PREREQ（豁免不外溢到前置）")
        void eraEntryStillNeedsPrereqs() {
            UpgradeTreeSnapshot snap = snapshotOf(List.of(
                    root(),
                    plain("a", 1, 1, List.of("root")),
                    node("entry", 2, 2, "entry", 1, true, List.of("a"))));
            // a 没买：入口的时代被豁免，但前置照旧要满足
            UpgradePurchaseGate.Decision d = UpgradePurchaseGate.check(snap, fresh(), "entry", 0);
            assertEquals(UpgradePurchaseGate.Reject.PREREQ, d.reject(),
                    "时代入口不是免费通行证");
        }
    }

    // ---- 4. 多级升级：1 级之后必须还能继续买 ------------------------------------------------

    /**
     * 回归锁：{@code max_level > 1} 的节点，买过 1 级之后必须<b>仍可购买</b>。
     *
     * <h2>这个 bug 是真机上被玩家撞出来的</h2>
     * <p>用户实测原话：「我身上带着铜锭和钻石，点击节点再升级无反应，始终是 1 级。」</p>
     *
     * <p><b>根因在客户端，不在服务端</b>：{@code UpgradeTreeScreen.stateOf} 里
     * {@code level >= 1} 会先返回 {@code NodeState.UNLOCKED}，而 {@code tryBuy} 当时
     * 只认 {@code PURCHASABLE} → 请求在发包<b>之前</b>就 return 了。服务端连一条
     * 「购买被拒」的日志都不会有（因为根本没收到包），所以这是最难查的一类静默失败。</p>
     *
     * <p><b>为什么测试当初没抓住</b>：所有测试都只测服务端
     * {@link UpgradePurchaseGate}，而服务端的判定从头到尾都是对的 ——
     * 它确实允许「1 级 → 2 级」。缺的是「客户端会不会把这条请求发出去」。
     * {@code NodeState} 是 {@code UpgradeTreeScreen} 的私有枚举（客户端类，
     * 依赖 MC classpath），无法在零 MC 的 test 源集里直接构造，所以这里在
     * <b>闸门这一侧</b>锁住「多级可继续买」这条服务端契约，客户端那一半由
     * {@code isBuyable()} 的单一实现保证（见该枚举的注释）。</p>
     */
    @Nested
    @DisplayName("4. 多级升级：1 级之后仍可继续购买")
    class MultiLevel {

        /** maxLevel=3 的节点，前置 root。 */
        private UpgradeTreeSnapshot tree() {
            return snapshotOf(List.of(
                    root(),
                    node("bw", 1, 1, null, 3, true, List.of("root"))));
        }

        @Test
        @DisplayName("0 级 → 可买（第一级）")
        void fromZero() {
            UpgradePlayerState state = UpgradePlayerState.of(Map.of("root", 1), 1);
            UpgradePurchaseGate.Decision d = UpgradePurchaseGate.check(tree(), state, "bw", 0);
            assertTrue(d.ok(), "0 级应可买第一级，实际 " + d.reject());
        }

        @Test
        @DisplayName("1 级 → 仍可买第二级（这就是「卡在 1 级」那个 bug 的服务端侧）")
        void fromOne() {
            UpgradePlayerState state = UpgradePlayerState.of(Map.of("root", 1, "bw", 1), 1);
            UpgradePurchaseGate.Decision d = UpgradePurchaseGate.check(tree(), state, "bw", 1);
            assertTrue(d.ok(),
                    "1 级且未满级(3) 必须还能继续升级 —— 否则玩家会永久卡在 1 级，"
                            + "实际 " + d.reject());
        }

        @Test
        @DisplayName("2 级 → 仍可买第三级")
        void fromTwo() {
            UpgradePlayerState state = UpgradePlayerState.of(Map.of("root", 1, "bw", 2), 1);
            UpgradePurchaseGate.Decision d = UpgradePurchaseGate.check(tree(), state, "bw", 2);
            assertTrue(d.ok(), "2 级且未满级(3) 必须还能继续升级，实际 " + d.reject());
        }

        @Test
        @DisplayName("3 级（= 满级）→ MAXED，到此为止")
        void atMax() {
            UpgradePlayerState state = UpgradePlayerState.of(Map.of("root", 1, "bw", 3), 1);
            UpgradePurchaseGate.Decision d = UpgradePurchaseGate.check(tree(), state, "bw", 3);
            assertEquals(UpgradePurchaseGate.Reject.MAXED, d.reject());
        }

        @Test
        @DisplayName("逐级走完 0→1→2→3，每一步都必须放行")
        void everyStepAllowed() {
            // 这条用例的意义是「顺序走一遍」，而不是只看单点：
            // 实战里玩家就是一级一级点上去的，任何一步被误拒都会表现为「卡住」。
            for (int level = 0; level < 3; level++) {
                UpgradePlayerState state = level == 0
                        ? UpgradePlayerState.of(Map.of("root", 1), 1)
                        : UpgradePlayerState.of(Map.of("root", 1, "bw", level), 1);
                UpgradePurchaseGate.Decision d =
                        UpgradePurchaseGate.check(tree(), state, "bw", level);
                assertTrue(d.ok(), "从 " + level + " 级升下一级应放行，实际 " + d.reject());
            }
        }
    }
}
