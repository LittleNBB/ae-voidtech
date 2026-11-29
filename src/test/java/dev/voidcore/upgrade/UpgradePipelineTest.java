package dev.voidcore.upgrade;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 三组件集成测试：Validator → Snapshot → Evaluator。
 *
 * <p><b>为什么需要集成测试而不是各自的单测</b>：三个组件单独正确，
 * 串起来仍可能错 —— 最典型的是「快照排除了隔离节点，但判定器先查存在性，
 * 于是隔离原因永远显示成『节点不存在』」。这类接缝问题只有串起来才暴露。</p>
 *
 * <p><b>零 MC 依赖</b>：三个组件都是纯 Java，本文件同样跑在无 MC 的 test 源集里。</p>
 */
class UpgradePipelineTest {

    // ---- 构造助手 ---------------------------------------------------------------------------

    private static UpgradeNode n(String id, int layer, String kind, String role, String pacing,
                                 List<String> all, List<String> any,
                                 List<UpgradeNode.PrereqGroup> groups,
                                 List<String> notNodes,
                                 int maxLevel, boolean enabled, Integer era,
                                 String eraEntry, String note) {
        return new UpgradeNode(id, layer,
                UpgradeNode.Kind.fromId(kind), UpgradeNode.Role.fromId(role),
                UpgradeNode.Pacing.fromId(pacing),
                all, any, groups, notNodes, List.of(), maxLevel, enabled, era, eraEntry, note, "builtin");
    }

    private static UpgradeNode simple(String id, int layer, String... all) {
        return n(id, layer, "system", "branch", "minor_unlock",
                List.of(all), List.of(), List.of(), List.of(), 1, true, 1, null, "x");
    }

    private static UpgradeNode rootNode() {
        return n("root", 0, "root", "root", "milestone",
                List.of(), List.of(), List.of(), List.of(), 1, true, null, null, "x");
    }

    /** 走完整链路：定义 → 校验 → 快照。 */
    private static UpgradeTreeSnapshot snapshotOf(List<UpgradeNode> nodes) {
        UpgradeTreeValidator.Result r = UpgradeTreeValidator.validate(nodes);
        return UpgradeTreeSnapshot.from(nodes, r);
    }

    // ---- 1. 完整链路 -------------------------------------------------------------------------

    @Nested
    @DisplayName("1. 定义 → 校验 → 快照 → 判定")
    class Pipeline {

        @Test
        @DisplayName("合法树：快照非空、根可取、时代入口可定位")
        void validTreeFlows() {
            UpgradeTreeSnapshot snap = snapshotOf(List.of(
                    rootNode(),
                    simple("a", 1, "root"),
                    n("entry", 5, "system", "junction", "milestone",
                            List.of("a"), List.of(), List.of(), List.of(),
                            1, true, 2, "entry", "x")));

            assertTrue(snap.ok(), "合法树应通过校验");
            assertFalse(snap.isEmpty());
            assertTrue(snap.getNode("a").isPresent());
            assertTrue(snap.entryOf(2).isPresent());
            assertEquals("entry", snap.entryOf(2).orElseThrow().id());
            assertEquals(2, snap.maxEra());
        }

        @Test
        @DisplayName("新玩家：root 可购买，a 不可购买")
        void newPlayer() {
            UpgradeTreeSnapshot snap = snapshotOf(List.of(
                    rootNode(),
                    simple("a", 1, "root")));
            // 新玩家是 era=1，不是 era=0（empty() 是「未初始化」，见其 javadoc）
            UpgradePlayerState fresh = UpgradePlayerState.fresh();

            // root 无前置 → 可购买（不是「已完成」）
            var rootR = UpgradeUnlockEvaluator.evaluate(snap, fresh, "root");
            assertTrue(rootR.canPurchase(), "root 无前置应可购买");

            // a 依赖 root，但玩家还没有 root
            var aR = UpgradeUnlockEvaluator.evaluate(snap, fresh, "a");
            assertFalse(aR.canPurchase());
            assertInstanceOf(UpgradeUnlockEvaluator.BlockReason.GroupNotSatisfied.class,
                    aR.blockedBy());
        }

        @Test
        @DisplayName("买了 root 之后 a 变为可购买")
        void afterBuyingRoot() {
            UpgradeTreeSnapshot snap = snapshotOf(List.of(
                    rootNode(),
                    simple("a", 1, "root")));
            UpgradePlayerState state = UpgradePlayerState.of(Map.of("root", 1), 1);

            var r = UpgradeUnlockEvaluator.evaluate(snap, state, "a");
            assertTrue(r.canPurchase(), "root 已解锁，a 应可购买");
            assertEquals(1, r.satisfiedGroups().size());
            assertEquals(1, r.satisfiedGroups().get(0).satisfied());
        }
    }

    // ---- 2. 接缝问题 -------------------------------------------------------------------------

    @Nested
    @DisplayName("2. 接缝：隔离节点的原因不能被显示成「不存在」")
    class Seams {

        @Test
        @DisplayName("被隔离的节点 → Quarantined，不是 NodeNotFound")
        void quarantinedNotMissing() {
            // 构造一个会被隔离的 datapack 节点：形状非法
            List<UpgradeNode> nodes = new ArrayList<>();
            nodes.add(rootNode());
            nodes.add(simple("a", 1, "root"));
            nodes.add(new UpgradeNode("bad", 2,
                    UpgradeNode.Kind.SYSTEM, UpgradeNode.Role.BRANCH,
                    UpgradeNode.Pacing.MINOR_UNLOCK,
                    List.of(), List.of(),
                    List.of(new UpgradeNode.PrereqGroup(List.of(), 1)),
                    List.of(), List.of(), 1, true, 1, null, "样例", "datapack:mypack"));

            UpgradeTreeValidator.Result validation = UpgradeTreeValidator.validate(nodes);
            assertTrue(validation.quarantine().containsKey("bad"), "bad 应被隔离");

            UpgradeTreeSnapshot snap = UpgradeTreeSnapshot.from(nodes, validation);
            // 快照的有效树里不再有它
            assertTrue(snap.getNode("bad").isEmpty(), "被隔离节点不进有效树");
            // 但隔离表里查得到
            assertTrue(snap.quarantined().containsKey("bad"));

            // 判定器必须先报 Quarantined 而不是 NodeNotFound
            var r = UpgradeUnlockEvaluator.evaluate(snap, UpgradePlayerState.empty(), "bad");
            assertFalse(r.canPurchase());
            assertInstanceOf(UpgradeUnlockEvaluator.BlockReason.Quarantined.class, r.blockedBy(),
                    "必须报 Quarantined，实际 " + r.blockedBy());
        }

        @Test
        @DisplayName("真正不存在的节点才是 NodeNotFound")
        void trulyMissing() {
            UpgradeTreeSnapshot snap = snapshotOf(List.of(rootNode()));
            var r = UpgradeUnlockEvaluator.evaluate(snap, UpgradePlayerState.empty(), "ghost");
            assertInstanceOf(UpgradeUnlockEvaluator.BlockReason.NodeNotFound.class, r.blockedBy());
        }
    }

    // ---- 3. 四层顺序 -------------------------------------------------------------------------

    @Nested
    @DisplayName("3. 四层顺序不可调换")
    class LayerOrder {

        @Test
        @DisplayName("时代未到 + 前置全满足 → 必须是 EraLocked（不能被条件满足掩盖）")
        void eraGateBeforePrereq() {
            UpgradeTreeSnapshot snap = snapshotOf(List.of(
                    rootNode(),
                    simple("a", 1, "root"),
                    n("entry", 5, "system", "junction", "milestone",
                            List.of("a"), List.of(), List.of(), List.of(),
                            1, true, 2, "entry", "x"),
                    // 时代 2 的节点，玩家在时代 1
                    n("era2_node", 6, "system", "branch", "minor_unlock",
                            List.of("entry"), List.of(), List.of(), List.of(),
                            1, true, 2, null, "x")));

            // 玩家已解锁 entry，前置满足，但 era 仍是 1
            UpgradePlayerState state = UpgradePlayerState.of(
                    Map.of("root", 1, "a", 1, "entry", 1), 1);

            var r = UpgradeUnlockEvaluator.evaluate(snap, state, "era2_node");
            assertFalse(r.canPurchase());
            assertInstanceOf(UpgradeUnlockEvaluator.BlockReason.EraLocked.class, r.blockedBy(),
                    "时代门禁必须在条件判定之前，实际 " + r.blockedBy());
        }

        @Test
        @DisplayName("时代到了但前置没满足 → GroupNotSatisfied")
        void prereqAfterEra() {
            UpgradeTreeSnapshot snap = snapshotOf(List.of(
                    rootNode(),
                    simple("a", 1, "root"),
                    n("era2_node", 2, "system", "branch", "minor_unlock",
                            List.of("a"), List.of(), List.of(), List.of(),
                            1, true, 2, null, "x")));

            UpgradePlayerState state = UpgradePlayerState.of(Map.of("root", 1), 2);
            var r = UpgradeUnlockEvaluator.evaluate(snap, state, "era2_node");
            assertInstanceOf(UpgradeUnlockEvaluator.BlockReason.GroupNotSatisfied.class,
                    r.blockedBy());
        }

        @Test
        @DisplayName("满级优先于条件判定")
        void levelMaxedFirst() {
            UpgradeTreeSnapshot snap = snapshotOf(List.of(
                    rootNode(),
                    n("a", 1, "system", "branch", "minor_unlock",
                            List.of("root"), List.of(), List.of(), List.of(),
                            2, true, 1, null, "x")));

            UpgradePlayerState state = UpgradePlayerState.of(Map.of("root", 1, "a", 2), 1);
            var r = UpgradeUnlockEvaluator.evaluate(snap, state, "a");
            assertInstanceOf(UpgradeUnlockEvaluator.BlockReason.LevelMaxed.class, r.blockedBy());
        }

        @Test
        @DisplayName("禁用节点不能被购买，且不能被当成已完成")
        void disabledNotPurchasable() {
            UpgradeTreeSnapshot snap = snapshotOf(List.of(
                    rootNode(),
                    n("ph", 1, "system", "branch", "minor_unlock",
                            List.of("root"), List.of(), List.of(), List.of(),
                            1, false, 1, null, "样例")));

            UpgradePlayerState state = UpgradePlayerState.of(Map.of("root", 1), 1);
            var r = UpgradeUnlockEvaluator.evaluate(snap, state, "ph");
            assertInstanceOf(UpgradeUnlockEvaluator.BlockReason.NodeDisabled.class, r.blockedBy());
        }
    }

    // ---- 4. N of M 端到端 --------------------------------------------------------------------

    @Nested
    @DisplayName("4. N of M 端到端")
    class NofMEndToEnd {

        private UpgradeTreeSnapshot buildTwoOfThree() {
            return snapshotOf(List.of(
                    rootNode(),
                    simple("a", 1, "root"),
                    simple("b", 1, "root"),
                    simple("c", 1, "root"),
                    n("target", 2, "system", "branch", "minor_unlock",
                            List.of(), List.of(),
                            List.of(new UpgradeNode.PrereqGroup(
                                    List.of("a", "b", "c"), 2)),
                            List.of(), 1, true, 1, null, "x")));
        }

        @Test
        @DisplayName("只解锁 1 个 → 不可购买，进度显示 1/2")
        void oneOfThree() {
            UpgradeTreeSnapshot snap = buildTwoOfThree();
            var r = UpgradeUnlockEvaluator.evaluate(snap,
                    UpgradePlayerState.of(Map.of("root", 1, "a", 1), 1), "target");
            assertFalse(r.canPurchase());
            assertEquals(1, r.satisfiedGroups().get(0).satisfied());
            assertEquals(2, r.satisfiedGroups().get(0).required());
        }

        @Test
        @DisplayName("解锁 2 个 → 可购买（三选二达成）")
        void twoOfThree() {
            UpgradeTreeSnapshot snap = buildTwoOfThree();
            var r = UpgradeUnlockEvaluator.evaluate(snap,
                    UpgradePlayerState.of(Map.of("root", 1, "a", 1, "b", 1), 1), "target");
            assertTrue(r.canPurchase(), "三选二应满足：" + r.blockedBy());
        }

        @Test
        @DisplayName("all + any 同时存在时都要满足（组之间 AND）")
        void allAndAnyBothRequired() {
            UpgradeTreeSnapshot snap = snapshotOf(List.of(
                    rootNode(),
                    simple("a", 1, "root"),
                    simple("b", 1, "root"),
                    simple("c", 1, "root"),
                    n("target", 2, "system", "branch", "minor_unlock",
                            List.of("a"),                          // 必须满足
                            List.of("b", "c"),                     // 至少一个
                            List.of(), List.of(), 1, true, 1, null, "x")));

            // 只有 any 满足、all 不满足 → 不可购买
            var r1 = UpgradeUnlockEvaluator.evaluate(snap,
                    UpgradePlayerState.of(Map.of("root", 1, "b", 1), 1), "target");
            assertFalse(r1.canPurchase(), "all 不满足时不该通过");

            // 两者都满足 → 可购买
            var r2 = UpgradeUnlockEvaluator.evaluate(snap,
                    UpgradePlayerState.of(Map.of("root", 1, "a", 1, "b", 1), 1), "target");
            assertTrue(r2.canPurchase(), "all+any 都满足应通过：" + r2.blockedBy());
        }
    }

    // ---- 5. not 条件 -------------------------------------------------------------------------

    @Nested
    @DisplayName("5. not 条件（永久不可满足）")
    class NotCondition {

        private UpgradeTreeSnapshot withNot() {
            return snapshotOf(List.of(
                    rootNode(),
                    simple("a", 1, "root"),
                    simple("forbidden", 1, "root"),
                    n("target", 2, "system", "branch", "minor_unlock",
                            List.of("a"), List.of(), List.of(),
                            List.of("forbidden"), 1, true, 1, null, "x")));
        }

        @Test
        @DisplayName("not 节点已拥有 → NotConditionActive")
        void notActive() {
            var r = UpgradeUnlockEvaluator.evaluate(withNot(),
                    UpgradePlayerState.of(Map.of("root", 1, "a", 1, "forbidden", 1), 1),
                    "target");
            assertFalse(r.canPurchase());
            assertInstanceOf(UpgradeUnlockEvaluator.BlockReason.NotConditionActive.class,
                    r.blockedBy());
        }

        @Test
        @DisplayName("not 节点未拥有 + 前置满足 → 可购买")
        void notInactiveCanBuy() {
            var r = UpgradeUnlockEvaluator.evaluate(withNot(),
                    UpgradePlayerState.of(Map.of("root", 1, "a", 1), 1), "target");
            assertTrue(r.canPurchase(), "not 未触发时应可通过：" + r.blockedBy());
        }

        @Test
        @DisplayName("not 检查先于 N of M：不能报「差几个前置」误导玩家")
        void notBeforeGroups() {
            // target 同时有：一个满足的 all、一个不满足的 group、一个已触发的 not
            UpgradeTreeSnapshot snap = snapshotOf(List.of(
                    rootNode(),
                    simple("a", 1, "root"),
                    simple("b", 1, "root"),
                    simple("forbidden", 1, "root"),
                    n("target", 2, "system", "branch", "minor_unlock",
                            List.of("a"),
                            List.of(),
                            List.of(new UpgradeNode.PrereqGroup(List.of("b"), 1)),
                            List.of("forbidden"), 1, true, 1, null, "x")));

            var r = UpgradeUnlockEvaluator.evaluate(snap,
                    UpgradePlayerState.of(Map.of("root", 1, "a", 1, "forbidden", 1), 1),
                    "target");
            // b 没解锁，但必须报 NotConditionActive 而不是 GroupNotSatisfied
            assertInstanceOf(UpgradeUnlockEvaluator.BlockReason.NotConditionActive.class,
                    r.blockedBy(), "not 应优先于组判定，实际 " + r.blockedBy());
        }
    }

    // ---- 5b. 时代入口豁免（只豁免时代门禁，不外溢）-----------------------------------------------

    @Nested
    @DisplayName("5b. 时代入口豁免：只豁免时代，不豁免前置")
    class EraEntryExemption {

        /** 一棵「root → a → entry(era=2, 自指入口)」的树。 */
        private UpgradeTreeSnapshot withEntry() {
            return snapshotOf(List.of(
                    rootNode(),
                    simple("a", 1, "root"),
                    n("entry", 5, "system", "junction", "milestone",
                            List.of("a"), List.of(), List.of(), List.of(),
                            1, true, 2, "entry", "x")));
        }

        @Test
        @DisplayName("era=2 的入口 + 玩家 era=1 + 前置齐 → 可购买（豁免生效）")
        void eraEntryBuyableAtLowerEra() {
            // 玩家仍在时代Ⅰ，但入口的 era 是 2。没有豁免时这里恒为 EraLocked，
            // 而玩家 era 由「已解锁的最高入口」推出 → 时代Ⅱ永远进不去（死锁）。
            UpgradePlayerState state = UpgradePlayerState.of(
                    Map.of("root", 1, "a", 1), 1);
            var r = UpgradeUnlockEvaluator.evaluate(withEntry(), state, "entry");
            assertTrue(r.canPurchase(), "时代入口不该被自己要打开的门挡住，实际 " + r.blockedBy());
        }

        @Test
        @DisplayName("入口的前置未满足 → 仍 GroupNotSatisfied（豁免不外溢）")
        void eraEntryStillNeedsPrereqs() {
            // 时代入口不是免费通行证：前置 a 没买时照旧拦。
            UpgradePlayerState state = UpgradePlayerState.of(Map.of("root", 1), 1);
            var r = UpgradeUnlockEvaluator.evaluate(withEntry(), state, "entry");
            assertFalse(r.canPurchase(), "入口仍必须满足前置");
            assertInstanceOf(UpgradeUnlockEvaluator.BlockReason.GroupNotSatisfied.class,
                    r.blockedBy(), "应报前置未满足而不是时代锁，实际 " + r.blockedBy());
        }

        @Test
        @DisplayName("普遍 era=2 非入口节点 → 仍 EraLocked（豁免不外溢到普通节点）")
        void nonEntryStillEraLocked() {
            UpgradeTreeSnapshot snap = snapshotOf(List.of(
                    rootNode(),
                    simple("a", 1, "root"),
                    n("entry", 5, "system", "junction", "milestone",
                            List.of("a"), List.of(), List.of(), List.of(),
                            1, true, 2, "entry", "x"),
                    // eraEntry 为 null：不是入口。前置挂在入口上，满足「跨代必须经入口」。
                    n("era2_node", 6, "system", "branch", "minor_unlock",
                            List.of("entry"), List.of(), List.of(), List.of(),
                            1, true, 2, null, "x")));

            // 状态刻意写成「entry 已买但 era 仍是 1」：这正好把「非入口节点在时代不足时
            // 必须被拦」与「前置是否满足」解耦（与上面 eraGateBeforePrereq 同一手法）。
            UpgradePlayerState state = UpgradePlayerState.of(
                    Map.of("root", 1, "a", 1, "entry", 1), 1);
            var r = UpgradeUnlockEvaluator.evaluate(snap, state, "era2_node");
            assertFalse(r.canPurchase());
            assertInstanceOf(UpgradeUnlockEvaluator.BlockReason.EraLocked.class, r.blockedBy(),
                    "非入口节点不受豁免，实际 " + r.blockedBy());
        }
    }

    // ---- 6. 空前置语义 -----------------------------------------------------------------------

    @Nested
    @DisplayName("6. 空前置 = 可购买，不是已完成")
    class EmptyPrereq {

        @Test
        @DisplayName("无前置节点：可购买，且玩家状态里它仍是 0 级")
        void emptyPrereqMeansBuyable() {
            UpgradeTreeSnapshot snap = snapshotOf(List.of(rootNode()));
            // 新玩家是 era=1，不是 era=0（empty() 是「未初始化」，见其 javadoc）
            UpgradePlayerState fresh = UpgradePlayerState.fresh();

            var r = UpgradeUnlockEvaluator.evaluate(snap, fresh, "root");
            assertTrue(r.canPurchase(), "无前置应可购买");

            // 关键：可购买 ≠ 已拥有
            assertEquals(0, fresh.levelOf("root"), "判定不该写玩家状态");
            assertFalse(fresh.isUnlocked("root"), "可购买不代表已解锁");
        }

        @Test
        @DisplayName("陷阱锁定：era=0 是「未初始化」，会让所有非 root 节点变 EraLocked")
        void eraZeroLocksEverything() {
            // 这条测试是**反向断言**：证明 empty() 的 era=0 不能当新玩家用。
            // 如果哪天有人把 empty() 改成 era=1，这条会失败并提醒他去看 javadoc ——
            // 因为「未初始化」这个可断言的状态就消失了。
            UpgradeTreeSnapshot snap = snapshotOf(List.of(
                    rootNode(),
                    simple("a", 1, "root")));

            var withZero = UpgradeUnlockEvaluator.evaluate(
                    snap, UpgradePlayerState.empty(), "a");
            assertInstanceOf(UpgradeUnlockEvaluator.BlockReason.EraLocked.class,
                    withZero.blockedBy(),
                    "era=0 时应被时代门禁拦住（这是 empty() 的正确语义，不是 bug）");

            var withFresh = UpgradeUnlockEvaluator.evaluate(
                    snap, UpgradePlayerState.fresh(), "a");
            assertInstanceOf(UpgradeUnlockEvaluator.BlockReason.GroupNotSatisfied.class,
                    withFresh.blockedBy(),
                    "era=1（新玩家）时该报前置未满足，而不是时代锁");
        }

        @Test
        @DisplayName("FIRST_ERA 常量是 1，与 era 从 1 起的约定一致")
        void firstEraIsOne() {
            assertEquals(1, UpgradePlayerState.FIRST_ERA);
            assertEquals(1, UpgradePlayerState.fresh().era());
            assertEquals(0, UpgradePlayerState.empty().era());
        }
    }

    // ---- 7. 判定器不写状态 -------------------------------------------------------------------

    @Nested
    @DisplayName("7. 硬约束：判定器只读")
    class ReadOnly {

        @Test
        @DisplayName("反复判定不改变玩家状态")
        void doesNotMutateState() {
            UpgradeTreeSnapshot snap = snapshotOf(List.of(
                    rootNode(),
                    simple("a", 1, "root")));
            UpgradePlayerState state = UpgradePlayerState.of(Map.of("root", 1), 1);

            for (int i = 0; i < 5; i++) {
                UpgradeUnlockEvaluator.evaluate(snap, state, "a");
            }
            assertEquals(1, state.levelOf("root"), "状态不该被判定器改动");
            assertEquals(1, state.era());
        }

        @Test
        @DisplayName("判定器没有资源检查（这是刻意的）")
        void noResourceCheck() {
            // 这个测试是「反向断言」：证明 UnlockResult 里没有材料字段，
            // 判定只看前置与时代。资源与支付由核心独占（PREREQUISITE_MODEL §5.2）。
            UpgradeTreeSnapshot snap = snapshotOf(List.of(rootNode()));
            var r = UpgradeUnlockEvaluator.evaluate(snap, UpgradePlayerState.empty(), "root");
            assertTrue(r.canPurchase());
            assertNotNull(r.satisfiedGroups());
            // UnlockResult 的字段只有 canPurchase / blockedBy / satisfiedGroups
            assertEquals(3, UpgradeUnlockEvaluator.UnlockResult.class.getRecordComponents().length,
                    "UnlockResult 不该有资源相关字段");
        }
    }
}
