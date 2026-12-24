package dev.voidcore.upgrade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voidcore.logic.CoreMath;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * 时代三运行时准入规则与入口接线测试（纯 JDK + JUnit，零 Minecraft 依赖）。
 *
 * <p>本测试直接构造经 {@link UpgradeTreeValidator} 校验、由
 * {@link UpgradeTreeSnapshot#from(List, UpgradeTreeValidator.Result)} 产出的合成时代三入口，
 * 并调用生产 {@link UpgradePlayerState}、{@link UpgradeUnlockEvaluator} 与
 * {@link UpgradePurchaseGate}，钉住以下行为：</p>
 * <ul>
 *   <li>实际联系度是 {@link UpgradePlayerState#actualContact()} 的默认缺失事实（NaN）与
 *       {@code of(levels, era, actualContact)} 显式事实，非有限值统一规范化为 NaN；</li>
 *   <li>只有 {@code isEraEntry() && eraRank() == 3} 需要有限实际联系度 {@code >= 1.0D}；</li>
 *   <li>空前置入口也经过同一门槛；既有节点/时代/not/前置/已购错误优先级保持不变；</li>
 *   <li>0.9996 即使 {@link CoreMath#toContactPermille(double)} 展示为 1000 仍不达标；</li>
 *   <li>手动购买闸门把 ActualContactTooLow 归入既有 PREREQ 归类并携带详情。</li>
 * </ul>
 *
 * <p>真实支付、自动填充、计算完成与玩家界面时序不在本测试范围内（Deferred）。</p>
 */
class EraThreeActualContactTest {

    @Test
    void sharedPredicateAndNextDownBoundary() {
        for (double contact : new double[] {Math.nextDown(1.0D), 0.9996D, 0.0D,
                Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            assertFalse(UpgradeUnlockEvaluator.eraThreeContactAdmitted(contact));
        }
        assertTrue(UpgradeUnlockEvaluator.eraThreeContactAdmitted(1.0D));
        assertTrue(UpgradeUnlockEvaluator.eraThreeContactAdmitted(1.2D));
        assertFalse(UpgradeUnlockEvaluator.requiresEraThreeContact(null));
        double below = Math.nextDown(1.0D);
        assertEquals(1000, CoreMath.toContactPermille(below));
        var reason = assertContactBlocked(UpgradeUnlockEvaluator.evaluate(eraThreeSnapshot(),
                UpgradePlayerState.of(eraThreePrereqs(), 2, below), "era3_entry"), "nextDown");
        assertEquals(below, reason.actual(), 0.0D);
    }

    // =====================================================================================
    // 合法合成树与状态构造
    // =====================================================================================

    private static UpgradeNode root() {
        return new NodeBuilder("root", 0)
                .kind(UpgradeNode.Kind.ROOT)
                .role(UpgradeNode.Role.ROOT)
                .pacing(UpgradeNode.Pacing.MILESTONE)
                .era(null)
                .build();
    }

    private static UpgradeNode node(String id, int layer, int era, String... all) {
        NodeBuilder builder = new NodeBuilder(id, layer).era(era);
        for (String prereq : all) {
            builder.all(prereq);
        }
        return builder.build();
    }

    private static NodeBuilder entryBuilder(String id, int layer, int era, boolean enabled) {
        return new NodeBuilder(id, layer)
                .kind(UpgradeNode.Kind.SYSTEM)
                .role(UpgradeNode.Role.JUNCTION)
                .pacing(UpgradeNode.Pacing.MILESTONE)
                .era(era)
                .eraEntry(id)
                .enabled(enabled);
    }

    private static UpgradeTreeSnapshot snapshotOf(List<UpgradeNode> nodes) {
        UpgradeTreeValidator.Result validation = UpgradeTreeValidator.validate(nodes);
        UpgradeTreeSnapshot snapshot = UpgradeTreeSnapshot.from(nodes, validation);
        assertTrue(snapshot.ok(), "合成树应通过校验（无硬错误），errors=" + snapshot.errors());
        return snapshot;
    }

    /**
     * root → e1 → era2_entry(L3) → era2_branch(L4) → era3_entry(L6) → era3_node(L7)
     * 的合法时代三链；附带 forbidden 节点供 not 条件使用。
     */
    private static List<UpgradeNode> eraThreeNodes(boolean entryEnabled, String notNode) {
        List<UpgradeNode> nodes = new ArrayList<>();
        nodes.add(root());
        nodes.add(node("e1", 1, 1, "root"));
        nodes.add(node("forbidden", 1, 1, "root"));
        nodes.add(entryBuilder("era2_entry", 3, 2, true).all("e1").build());
        nodes.add(node("era2_branch", 4, 2, "era2_entry"));
        NodeBuilder era3Entry = entryBuilder("era3_entry", 6, 3, entryEnabled)
                .all("era2_branch");
        if (notNode != null) {
            era3Entry.not(notNode);
        }
        nodes.add(era3Entry.build());
        if (entryEnabled) {
            nodes.add(node("era3_node", 7, 3, "era3_entry"));
        }
        return nodes;
    }

    private static UpgradeTreeSnapshot eraThreeSnapshot() {
        return snapshotOf(eraThreeNodes(true, null));
    }

    private static Map<String, Integer> eraThreePrereqs() {
        return Map.of("root", 1, "e1", 1, "era2_entry", 1, "era2_branch", 1);
    }

    private static UpgradeUnlockEvaluator.BlockReason.ActualContactTooLow assertContactBlocked(
            UpgradeUnlockEvaluator.UnlockResult result, String label) {
        assertFalse(result.canPurchase(), label + "：不应可购买");
        UpgradeUnlockEvaluator.BlockReason.ActualContactTooLow reason = assertInstanceOf(
                UpgradeUnlockEvaluator.BlockReason.ActualContactTooLow.class,
                result.blockedBy(),
                label + "：应报告 ActualContactTooLow，实际 " + result.blockedBy());
        assertEquals(1.0D, reason.required(), 0.0D, label + "：required 必须为 1.0D");
        return reason;
    }

    // =====================================================================================
    // 合成数据合法性
    // =====================================================================================

    @Test
    @DisplayName("经 Validator/Snapshot 产生的合成时代三入口合法且可定位")
    void syntheticEraThreeEntryIsValidSnapshot() {
        UpgradeTreeSnapshot snapshot = eraThreeSnapshot();

        assertTrue(snapshot.ok(), "合成树不应有硬错误：" + snapshot.errors());
        assertFalse(snapshot.isEmpty());
        assertEquals("era3_entry", snapshot.entryOf(3).orElseThrow().id());
        UpgradeNode entry = snapshot.getNode("era3_entry").orElseThrow();
        assertTrue(entry.isEraEntry(), "era3_entry 必须声明为入口");
        assertEquals(3, entry.eraRank(), "入口 eraRank 必须为 3");
        assertTrue(snapshot.getNode("era3_node").isPresent(), "时代三普通节点也应在快照中");
    }

    // =====================================================================================
    // UpgradePlayerState 实际联系度事实
    // =====================================================================================

    @Nested
    @DisplayName("UpgradePlayerState 实际联系度事实")
    class PlayerStateFact {

        @Test
        @DisplayName("默认方法返回 NaN；旧两参工厂与显式 NaN 等价；fresh/empty 保持缺事实")
        void missingFactSemantics() {
            UpgradePlayerState legacy = new UpgradePlayerState() {
                @Override
                public int levelOf(String nodeId) {
                    return 0;
                }

                @Override
                public int era() {
                    return 0;
                }
            };
            assertTrue(Double.isNaN(legacy.actualContact()),
                    "既有实现通过默认方法表达缺少实际联系度事实");
            assertTrue(Double.isNaN(UpgradePlayerState.empty().actualContact()));
            assertTrue(Double.isNaN(UpgradePlayerState.fresh().actualContact()));

            Map<String, Integer> levels = Map.of("root", 1, "a", 1);
            UpgradePlayerState oldFactory = UpgradePlayerState.of(levels, 2);
            UpgradePlayerState explicitNaN = UpgradePlayerState.of(levels, 2, Double.NaN);
            assertTrue(Double.isNaN(oldFactory.actualContact()));
            assertEquals(oldFactory, explicitNaN, "旧工厂与缺事实 NaN 状态必须等价");
            assertEquals(oldFactory.hashCode(), explicitNaN.hashCode(),
                    "NaN 相等口径必须与哈希一致");
        }

        @Test
        @DisplayName("非有限值统一规范化为 NaN：NaN / +Inf / -Inf / 缺事实彼此相等且哈希一致")
        void nonFiniteNormalizedToNaN() {
            Map<String, Integer> levels = Map.of("a", 1);
            UpgradePlayerState missing = UpgradePlayerState.of(levels, 2);
            double[] nonFinite = {Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY};
            for (double value : nonFinite) {
                UpgradePlayerState state = UpgradePlayerState.of(levels, 2, value);
                assertTrue(Double.isNaN(state.actualContact()),
                        "非有限值应规范化为 NaN：" + value);
                assertEquals(missing, state, "非有限值应与缺事实等价：" + value);
                assertEquals(missing.hashCode(), state.hashCode(),
                        "哈希口径必须与 equals 一致：" + value);
            }
        }

        @Test
        @DisplayName("有限联系度原样保存并参与 equals/hashCode/toString")
        void finiteContactsAffectEqualityAndHash() {
            Map<String, Integer> levels = Map.of("a", 1);
            UpgradePlayerState zero = UpgradePlayerState.of(levels, 2, 0.0D);
            UpgradePlayerState justBelow = UpgradePlayerState.of(levels, 2, 0.9996D);
            UpgradePlayerState one = UpgradePlayerState.of(levels, 2, 1.0D);
            UpgradePlayerState oneAgain = UpgradePlayerState.of(levels, 2, 1.0D);
            UpgradePlayerState above = UpgradePlayerState.of(levels, 2, 1.2D);

            assertEquals(0.0D, zero.actualContact(), 0.0D);
            assertEquals(0.9996D, justBelow.actualContact(), 0.0D);
            assertEquals(1.0D, one.actualContact(), 0.0D);
            assertEquals(1.2D, above.actualContact(), 0.0D);
            assertEquals(one, oneAgain);
            assertEquals(one.hashCode(), oneAgain.hashCode());
            assertNotEquals(zero, justBelow);
            assertNotEquals(justBelow, one);
            assertNotEquals(one, above);
            assertFalse(zero.hashCode() == one.hashCode(),
                    "不同有限联系度应反映到哈希");
            assertTrue(one.toString().contains("actualContact=1.0"),
                    "toString 应包含实际联系度：" + one);
            assertTrue(UpgradePlayerState.of(levels, 2).toString().contains("actualContact=NaN"),
                    "缺事实 toString 应体现 NaN");
        }
    }

    // =====================================================================================
    // UpgradeUnlockEvaluator 时代三入口门槛
    // =====================================================================================

    @Nested
    @DisplayName("UpgradeUnlockEvaluator 时代三入口实际联系度门禁")
    class EvaluatorGate {

        @Test
        @DisplayName("缺失事实、NaN、±Infinity 均按 NaN 阻断时代三入口")
        void missingAndNonFiniteContactsBlockEntry() {
            UpgradeTreeSnapshot snapshot = eraThreeSnapshot();
            Map<String, Integer> levels = eraThreePrereqs();

            UpgradeUnlockEvaluator.BlockReason.ActualContactTooLow missing = assertContactBlocked(
                    UpgradeUnlockEvaluator.evaluate(
                            snapshot, UpgradePlayerState.of(levels, 2), "era3_entry"),
                    "缺失实际联系度事实");
            assertTrue(Double.isNaN(missing.actual()), "缺失事实的 actual 应为 NaN");

            for (double value : new double[] {
                    Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
                UpgradeUnlockEvaluator.BlockReason.ActualContactTooLow reason = assertContactBlocked(
                        UpgradeUnlockEvaluator.evaluate(snapshot,
                                UpgradePlayerState.of(levels, 2, value), "era3_entry"),
                        "非有限值 " + value);
                assertTrue(Double.isNaN(reason.actual()),
                        "非有限值 " + value + " 的 actual 应规范化为 NaN");
            }
        }

        @Test
        @DisplayName("门槛按实际 double：0/0.9996 阻断（千分比展示 1000 仍阻断），1.0/1.2 放行")
        void thresholdUsesActualDoubleNotPermilleDisplay() {
            UpgradeTreeSnapshot snapshot = eraThreeSnapshot();
            Map<String, Integer> levels = eraThreePrereqs();

            assertEquals(1000, CoreMath.toContactPermille(0.9996D),
                    "0.9996 的展示千分比四舍五入为 1000");

            UpgradeUnlockEvaluator.BlockReason.ActualContactTooLow zero = assertContactBlocked(
                    UpgradeUnlockEvaluator.evaluate(snapshot,
                            UpgradePlayerState.of(levels, 2, 0.0D), "era3_entry"),
                    "contact=0");
            assertEquals(0.0D, zero.actual(), 0.0D);
            assertEquals(1.0D, zero.required(), 0.0D);

            UpgradeUnlockEvaluator.BlockReason.ActualContactTooLow justBelow = assertContactBlocked(
                    UpgradeUnlockEvaluator.evaluate(snapshot,
                            UpgradePlayerState.of(levels, 2, 0.9996D), "era3_entry"),
                    "contact=0.9996");
            assertEquals(0.9996D, justBelow.actual(), 0.0D);
            assertEquals(1.0D, justBelow.required(), 0.0D);
            String description = UpgradeUnlockEvaluator.describe(justBelow);
            assertTrue(description.contains("联系度"), "服务端报告应说明联系度不足：" + description);
            assertTrue(description.contains("100%"), "服务端报告应给出 100% 门槛：" + description);

            for (double enough : new double[] {1.0D, 1.2D}) {
                UpgradeUnlockEvaluator.UnlockResult result = UpgradeUnlockEvaluator.evaluate(
                        snapshot, UpgradePlayerState.of(levels, 2, enough), "era3_entry");
                assertTrue(result.canPurchase(),
                        "contact=" + enough + " 应具有时代三入口资格，实际 " + result.blockedBy());
                assertNull(result.blockedBy());
            }
        }

        @Test
        @DisplayName("旧时代入口/普通节点与时代三普通节点不受联系度门槛约束")
        void onlyEraThreeEntryIsGated() {
            UpgradeTreeSnapshot snapshot = eraThreeSnapshot();

            UpgradeUnlockEvaluator.UnlockResult eraOne = UpgradeUnlockEvaluator.evaluate(
                    snapshot, UpgradePlayerState.of(Map.of("root", 1), 1), "e1");
            assertTrue(eraOne.canPurchase(), "时代一节点不受联系度门槛约束：" + eraOne.blockedBy());

            UpgradeUnlockEvaluator.UnlockResult eraTwoEntry = UpgradeUnlockEvaluator.evaluate(
                    snapshot, UpgradePlayerState.of(Map.of("root", 1, "e1", 1), 1), "era2_entry");
            assertTrue(eraTwoEntry.canPurchase(), "旧时代二入口不受联系度门槛约束："
                    + eraTwoEntry.blockedBy());

            UpgradeUnlockEvaluator.UnlockResult eraTwoNode = UpgradeUnlockEvaluator.evaluate(
                    snapshot, UpgradePlayerState.of(Map.of("root", 1, "e1", 1, "era2_entry", 1), 2),
                    "era2_branch");
            assertTrue(eraTwoNode.canPurchase(), "时代二普通节点不受联系度门槛约束："
                    + eraTwoNode.blockedBy());

            // 已购时代三入口决定时代=3；时代三普通节点即使联系度缺失/为 0 仍可购买。
            Map<String, Integer> purchasedLevels = Map.of(
                    "root", 1, "e1", 1, "era2_entry", 1, "era2_branch", 1, "era3_entry", 1);
            UpgradeUnlockEvaluator.UnlockResult eraThreeNode = UpgradeUnlockEvaluator.evaluate(
                    snapshot, UpgradePlayerState.of(purchasedLevels, 3), "era3_node");
            assertTrue(eraThreeNode.canPurchase(), "时代三普通节点不受入口联系度门槛约束："
                    + eraThreeNode.blockedBy());

            UpgradeUnlockEvaluator.UnlockResult eraThreeNodeZero = UpgradeUnlockEvaluator.evaluate(
                    snapshot, UpgradePlayerState.of(purchasedLevels, 3, 0.0D), "era3_node");
            assertTrue(eraThreeNodeZero.canPurchase(), "已购入口后联系度门槛作用于准入时，不阻断普通节点："
                    + eraThreeNodeZero.blockedBy());
        }

        @Test
        @DisplayName("错误优先级：enabled / not / 前置 / 已购先于联系度门槛；contact=1.0 仍须满足它们")
        void existingErrorsKeepPriorityAndStillApplyAtThreshold() {
            for (double contact : new double[] {0.0D, 1.0D}) {
                UpgradePlayerState base = UpgradePlayerState.of(eraThreePrereqs(), 2, contact);

                UpgradeUnlockEvaluator.UnlockResult disabled = UpgradeUnlockEvaluator.evaluate(
                        snapshotOf(eraThreeNodes(false, null)), base, "era3_entry");
                assertInstanceOf(UpgradeUnlockEvaluator.BlockReason.NodeDisabled.class,
                        disabled.blockedBy(), "contact=" + contact + " 时 enabled 仍先于联系度");

                UpgradePlayerState notActive = UpgradePlayerState.of(
                        Map.of("root", 1, "e1", 1, "forbidden", 1,
                                "era2_entry", 1, "era2_branch", 1),
                        2, contact);
                UpgradeUnlockEvaluator.UnlockResult excluded = UpgradeUnlockEvaluator.evaluate(
                        snapshotOf(eraThreeNodes(true, "forbidden")), notActive, "era3_entry");
                assertInstanceOf(UpgradeUnlockEvaluator.BlockReason.NotConditionActive.class,
                        excluded.blockedBy(), "contact=" + contact + " 时 not 仍先于联系度");

                UpgradePlayerState missingPrereq = UpgradePlayerState.of(
                        Map.of("root", 1, "e1", 1, "era2_entry", 1), 2, contact);
                UpgradeUnlockEvaluator.UnlockResult prereq = UpgradeUnlockEvaluator.evaluate(
                        eraThreeSnapshot(), missingPrereq, "era3_entry");
                assertInstanceOf(UpgradeUnlockEvaluator.BlockReason.GroupNotSatisfied.class,
                        prereq.blockedBy(), "contact=" + contact + " 时前置仍先于联系度");

                UpgradePlayerState purchased = UpgradePlayerState.of(
                        Map.of("root", 1, "e1", 1, "era2_entry", 1, "era2_branch", 1, "era3_entry", 1),
                        3, contact);
                UpgradeUnlockEvaluator.UnlockResult bought = UpgradeUnlockEvaluator.evaluate(
                        eraThreeSnapshot(), purchased, "era3_entry");
                assertInstanceOf(UpgradeUnlockEvaluator.BlockReason.LevelMaxed.class,
                        bought.blockedBy(), "contact=" + contact + " 时已购仍先于联系度");
            }
        }

        @Test
        @DisplayName("空前置时代三入口不再提前成功：低联系度阻断，达到 1.0 才可购买")
        void emptyPrereqEraThreeEntryStillPassesThroughGate() {
            // 合法快照中只有 root 能在无前置时仍从 root 可达；让 root 本身作为时代三入口，
            // 即可在不触发 UNREACHABLE_ENABLED 的前提下覆盖「空前置入口」这一分支。
            UpgradeNode emptyPrereqEntry = new NodeBuilder("era3_empty_entry", 0)
                    .kind(UpgradeNode.Kind.ROOT)
                    .role(UpgradeNode.Role.ROOT)
                    .pacing(UpgradeNode.Pacing.MILESTONE)
                    .era(3)
                    .eraEntry("era3_empty_entry")
                    .build();
            UpgradeTreeSnapshot snapshot = snapshotOf(List.of(emptyPrereqEntry));
            UpgradeNode entry = snapshot.getNode("era3_empty_entry").orElseThrow();
            assertTrue(entry.isEraEntry(), "合成根入口必须声明为时代入口");
            assertEquals(3, entry.eraRank(), "合成根入口的 eraRank 必须为 3");
            assertTrue(entry.effectiveGroups().isEmpty(), "合成入口应确实没有前置组");

            UpgradeUnlockEvaluator.BlockReason.ActualContactTooLow blocked = assertContactBlocked(
                    UpgradeUnlockEvaluator.evaluate(snapshot,
                            UpgradePlayerState.of(Map.of(), 2, 0.0D), "era3_empty_entry"),
                    "空前置低联系度");
            assertEquals(0.0D, blocked.actual(), 0.0D);
            assertEquals(1.0D, blocked.required(), 0.0D);

            UpgradeUnlockEvaluator.UnlockResult allowed = UpgradeUnlockEvaluator.evaluate(
                    snapshot, UpgradePlayerState.of(Map.of(), 2, 1.0D), "era3_empty_entry");
            assertTrue(allowed.canPurchase(), "空前置入口达到联系度门槛后应可购买："
                    + allowed.blockedBy());
            assertTrue(allowed.satisfiedGroups().isEmpty(), "空前置的进度组应为空");
        }
    }

    // =====================================================================================
    // 手动购买闸门归类
    // =====================================================================================

    @Nested
    @DisplayName("UpgradePurchaseGate 归类：ActualContactTooLow → PREREQ 并携带详情")
    class PurchaseGate {

        @Test
        @DisplayName("0.9996 低联系度时代三入口 → PREREQ + ActualContactTooLow；1.0 → OK")
        void gateMapsContactGateToPrereqWithDetail() {
            UpgradeTreeSnapshot snapshot = eraThreeSnapshot();

            UpgradePurchaseGate.Decision low = UpgradePurchaseGate.check(
                    snapshot,
                    UpgradePlayerState.of(eraThreePrereqs(), 2, 0.9996D),
                    "era3_entry", 0);
            assertFalse(low.ok());
            assertEquals(UpgradePurchaseGate.Reject.PREREQ, low.reject(),
                    "ActualContactTooLow 经既有 PREREQ 归类");
            UpgradeUnlockEvaluator.BlockReason.ActualContactTooLow reason = assertInstanceOf(
                    UpgradeUnlockEvaluator.BlockReason.ActualContactTooLow.class,
                    low.reason(), "详情必须原样携带供服务端报告");
            assertEquals(0.9996D, reason.actual(), 0.0D);
            assertEquals(1.0D, reason.required(), 0.0D);
            assertTrue(UpgradeUnlockEvaluator.describe(low.reason()).contains("联系度"));

            UpgradePurchaseGate.Decision missing = UpgradePurchaseGate.check(
                    snapshot, UpgradePlayerState.of(eraThreePrereqs(), 2), "era3_entry", 0);
            assertEquals(UpgradePurchaseGate.Reject.PREREQ, missing.reject(),
                    "缺失实际联系度事实同样走 PREREQ 并携带详情");

            UpgradePurchaseGate.Decision ok = UpgradePurchaseGate.check(
                    snapshot, UpgradePlayerState.of(eraThreePrereqs(), 2, 1.0D),
                    "era3_entry", 0);
            assertTrue(ok.ok(), "contact=1.0 且前置满足应放行，实际 " + ok.reject());
            assertNull(ok.reason());
        }
    }
}
