package dev.voidcore.modifier;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import dev.voidcore.upgrade.UpgradeNode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link ModifierCollector} 的收集逻辑测试（M2-059 Step 3a）。
 *
 * <h2>这组测试防的是哪一类缺陷</h2>
 * <p>「节点有 effects、等级也买了，但贡献没被收集」——这是本项目已经踩过的形状：
 * Step 2 的 {@code effects} 在加载链上被两次静默丢弃，
 * 250 个测试全绿也没发现（因为没有任何测试真的走完「JSON → 校验 → 收集」这条链）。
 *
 * <p>本文件的 {@link Collect} 组用<b>纯 JDK</b> 走完「节点 + 等级 → 贡献」这一段，
 * 锁住三件事：</p>
 * <ol>
 *   <li>买了等级的节点必须产生贡献（否则就是空升级）；</li>
 *   <li>隔离节点即使有等级也不贡献（fail-closed）；</li>
 *   <li>等级语义正确：{@code contact_bonus} 的 ADD 按 {@code value × level} 展开。</li>
 * </ol>
 *
 * <p><b>纯度</b>：只碰 {@code modifier} 与 {@code upgrade} 包的纯逻辑类，
 * 零 MC / 零 DFU（{@code test} 源集硬约束）。</p>
 */
class ModifierCollectorTest {

    // =====================================================================================
    // 构造助手：纯 JDK 的 UpgradeNode
    // =====================================================================================

    private static UpgradeNode node(String id, int maxLevel, List<NodeEffect> effects) {
        return new UpgradeNode(id, 1,
                UpgradeNode.Kind.NUMERIC, UpgradeNode.Role.MAINLINE,
                UpgradeNode.Pacing.NUMERIC_PROGRESSION,
                List.of(), List.of(), List.of(), List.of(), List.of(),
                maxLevel, true, 1, null, "", "builtin", effects);
    }

    /** 一个实现了 contact 节点效果的节点（与 contact.json 同构）。 */
    private static UpgradeNode contactNode() {
        return node("contact", 3,
                List.of(new NodeEffect(FactorRegistry.OUTPUT_CONTACT_BONUS, "add", 0.5D)));
    }

    /** 一个实现了 output 节点效果的节点（与 output.json 同构）。 */
    private static UpgradeNode outputNode() {
        return node("output", 3,
                List.of(new NodeEffect(FactorRegistry.OUTPUT_MULTIPLIER_BONUS, "add", 0.5D)));
    }

    // =====================================================================================
    // 1. 收集：买了等级才贡献
    // =====================================================================================

    @Nested
    @DisplayName("1. 等级 → 贡献")
    class Collect {

        @Test
        @DisplayName("0 级不产生贡献")
        void zeroLevelProducesNothing() {
            List<FactorContribution> cs = ModifierCollector.collectContributionsWith(
                    id -> 0, List.of(contactNode()), Set.of());
            assertTrue(cs.isEmpty(), "0 级不该产生任何贡献，实际 " + describe(cs));
        }

        @Test
        @DisplayName("1 级 contact 节点产生 1 条 output.contact_bonus ADD +0.5")
        void contactLevelOne() {
            List<FactorContribution> cs = ModifierCollector.collectContributionsWith(
                    id -> "contact".equals(id) ? 1 : 0, List.of(contactNode()), Set.of());

            assertEquals(1, cs.size(), "应恰好 1 条贡献，实际 " + describe(cs));
            FactorContribution c = cs.get(0);
            assertEquals(FactorRegistry.OUTPUT_CONTACT_BONUS, c.factor());
            assertEquals(MergeRule.ADD, c.rule());
            assertEquals(0.5D, c.value(), 1.0E-12D, "1 级 × 0.5 = 0.5");
            assertEquals("upgrade:contact", c.sourceId(), "sourceId 应可追溯到节点");
        }

        @Test
        @DisplayName("contact 节点已购买：ADD 只贡献一份 → 0.5（Phase 3 一次性购买）")
        void contactLevelThree() {
            List<FactorContribution> cs = ModifierCollector.collectContributionsWith(
                    id -> "contact".equals(id) ? 3 : 0, List.of(contactNode()), Set.of());

            assertEquals(1, cs.size());
            assertEquals(0.5D, cs.get(0).value(), 1.0E-12D,
                    "一次性购买只贡献一份；残留的 3 级不得变成 1.5");
        }

        @Test
        @DisplayName("contact 与 output 同时有等级：各自产生一条，互不干扰")
        void bothNodesContribute() {
            List<FactorContribution> cs = ModifierCollector.collectContributionsWith(
                    id -> "contact".equals(id) || "output".equals(id) ? 3 : 0,
                    List.of(contactNode(), outputNode()), Set.of());

            assertEquals(2, cs.size(), "两个节点应各贡献一条，实际 " + describe(cs));
            assertTrue(cs.stream().anyMatch(c ->
                            FactorRegistry.OUTPUT_CONTACT_BONUS.equals(c.factor())),
                    "应有 contact_bonus 贡献");
            assertTrue(cs.stream().anyMatch(c ->
                            FactorRegistry.OUTPUT_MULTIPLIER_BONUS.equals(c.factor())),
                    "应有 multiplier_bonus 贡献");
        }

        @Test
        @DisplayName("没有 effects 的节点（如 root）不产生贡献")
        void nodeWithoutEffectsContributesNothing() {
            UpgradeNode plain = node("root", 1, List.of());
            List<FactorContribution> cs = ModifierCollector.collectContributionsWith(
                    id -> 1, List.of(plain), Set.of());
            assertTrue(cs.isEmpty(), "空 effects 不该产生贡献，实际 " + describe(cs));
        }
    }

    // =====================================================================================
    // 2. 隔离节点不贡献（fail-closed）
    // =====================================================================================

    @Nested
    @DisplayName("2. 隔离节点即使有等级也不贡献")
    class Quarantine {

        @Test
        @DisplayName("被隔离的节点：等级非 0 但贡献为空")
        void quarantinedNodeIsSkipped() {
            Set<String> quarantined = new LinkedHashSet<>(List.of("contact"));
            List<FactorContribution> cs = ModifierCollector.collectContributionsWith(
                    id -> 3, List.of(contactNode()), quarantined);

            assertTrue(cs.isEmpty(),
                    "隔离节点的效果在加载期已被判非法，让它生效等于绕过校验。实际 " + describe(cs));
        }

        @Test
        @DisplayName("只隔离其中一个：另一个照常贡献")
        void onlyQuarantinedOneSkipped() {
            Set<String> quarantined = new LinkedHashSet<>(List.of("contact"));
            List<FactorContribution> cs = ModifierCollector.collectContributionsWith(
                    id -> 3, List.of(contactNode(), outputNode()), quarantined);

            assertEquals(1, cs.size(), "只剩 output 一条，实际 " + describe(cs));
            assertEquals(FactorRegistry.OUTPUT_MULTIPLIER_BONUS, cs.get(0).factor());
        }
    }

    // =====================================================================================
    // 3. 合并成因子值
    // =====================================================================================

    @Nested
    @DisplayName("3. 合并：contributions → FactorMerger → 最终值")
    class Merging {

        @Test
        @DisplayName("contact 已购买：B_C = 0.5，M_C = 1 + 0.5 = 1.5（Phase 3）")
        void contactBonusMergesToTwoPointFive() {
            List<FactorContribution> cs = ModifierCollector.collectContributionsWith(
                    id -> 3, List.of(contactNode()), Set.of());
            FactorMerger.Result merged = ModifierCollector.merge(cs, false);

            double bC = merged.get(FactorRegistry.OUTPUT_CONTACT_BONUS);
            assertEquals(0.5D, bC, 1.0E-12D,
                    "一次性购买只贡献一份 0.5（残留的 3 级不再线性放大）");
            assertEquals(1.5D, 1.0D + bC, 1.0E-12D,
                    "M_C = 1 + B_C = 1.5");
        }

        @Test
        @DisplayName("contact + output 都 3 级：B_C = B_o = 1.5（两个独立因子）")
        void bothMergeIndependently() {
            List<FactorContribution> cs = ModifierCollector.collectContributionsWith(
                    id -> 3, List.of(contactNode(), outputNode()), Set.of());
            FactorMerger.Result merged = ModifierCollector.merge(cs, false);

            assertEquals(0.5D, merged.get(FactorRegistry.OUTPUT_CONTACT_BONUS), 1.0E-12D,
                    "Phase 3：各贡献一份 0.5");
            assertEquals(0.5D, merged.get(FactorRegistry.OUTPUT_MULTIPLIER_BONUS), 1.0E-12D,
                    "两个独立因子各拿一份，互不干扰");
        }

        @Test
        @DisplayName("无任何贡献时，六个输出因子取默认值")
        void emptyContributionsFallBackToDefaults() {
            FactorMerger.Result merged = ModifierCollector.merge(List.of(), false);

            assertEquals(1.0D, merged.get(FactorRegistry.OUTPUT_BASE_AE), 1.0E-12D);
            assertEquals(256.0D, merged.get(FactorRegistry.OUTPUT_MAX_VOID_ENERGY), 1.0E-12D);
            assertEquals(0.0D, merged.get(FactorRegistry.OUTPUT_CONTACT_BONUS), 1.0E-12D);
            assertEquals(0.0D, merged.get(FactorRegistry.OUTPUT_MULTIPLIER_BONUS), 1.0E-12D);
            assertEquals(1.0D, merged.get(FactorRegistry.OUTPUT_EFFICIENCY), 1.0E-12D);
            assertEquals(2.0D, merged.get(FactorRegistry.OUTPUT_CONTACT_CURVE_K), 1.0E-12D);
        }

        @Test
        @DisplayName("合并无错误（合法贡献不产生诊断）")
        void noErrorsForValidContributions() {
            List<FactorContribution> cs = ModifierCollector.collectContributionsWith(
                    id -> 3, List.of(contactNode(), outputNode()), Set.of());
            FactorMerger.Result merged = ModifierCollector.merge(cs, false);
            assertTrue(merged.errors().isEmpty(),
                    "合法数据不该有合并错误，实际 " + merged.errors());
        }
    }

    // =====================================================================================
    // 4. 完整链路：等级 → 贡献 → Context → 输出
    // =====================================================================================

    @Nested
    @DisplayName("4. 端到端：买了 contact 3 级，满联系度输出从 257 变成 641")
    class EndToEnd {

        /** 用默认配置 + 指定 B_C 构造 Context（模拟「收集层已算好」的结果）。 */
        private CalculationContext contextWith(double bC, double bO) {
            List<FactorContribution> cs = new java.util.ArrayList<>();
            if (bC != 0.0D) {
                cs.add(new FactorContribution(
                        FactorRegistry.OUTPUT_CONTACT_BONUS, MergeRule.ADD, bC, "upgrade:contact"));
            }
            if (bO != 0.0D) {
                cs.add(new FactorContribution(
                        FactorRegistry.OUTPUT_MULTIPLIER_BONUS, MergeRule.ADD, bO, "upgrade:output"));
            }
            FactorMerger.Result merged = FactorMerger.merge(cs, false);
            return new CalculationContext(
                    64.0D, 10.0D, 0.0D, 1.0D, 1.0D,
                    0.005D, 200, 20000,
                    1.0D, 20.0D,
                    merged.get(FactorRegistry.OUTPUT_BASE_AE),
                    merged.get(FactorRegistry.OUTPUT_MAX_VOID_ENERGY),
                    merged.get(FactorRegistry.OUTPUT_CONTACT_BONUS),
                    merged.get(FactorRegistry.OUTPUT_MULTIPLIER_BONUS),
                    merged.get(FactorRegistry.OUTPUT_EFFICIENCY),
                    merged.get(FactorRegistry.OUTPUT_CONTACT_CURVE_K),
                    100,
                    0.0D, 0.0D, -1L, 0.0D,
                    null);
        }

        @Test
        @DisplayName("无升级：C=1 → 257")
        void baseline() {
            assertEquals(257.0D, contextWith(0.0D, 0.0D).aePerTick(1.0D), 1.0E-9D);
        }

        @Test
        @DisplayName("contact 3 级（B_C=1.5）：C=1 → 641")
        void contactMaxed() {
            // 1 + 256 * 1 * 2.5 * 1 * 1 = 641
            assertEquals(641.0D, contextWith(1.5D, 0.0D).aePerTick(1.0D), 1.0E-9D);
        }

        @Test
        @DisplayName("output 3 级（B_o=1.5）：C=1 → 641")
        void outputMaxed() {
            // 1 + 256 * 1 * 1 * 1 * 2.5 = 641
            assertEquals(641.0D, contextWith(0.0D, 1.5D).aePerTick(1.0D), 1.0E-9D);
        }

        @Test
        @DisplayName("两者都 3 级：C=1 → 1601（两个 2.5 相乘）")
        void bothMaxed() {
            // 1 + 256 * 1 * 2.5 * 1 * 2.5 = 1601
            assertEquals(1601.0D, contextWith(1.5D, 1.5D).aePerTick(1.0D), 1.0E-9D);
        }

        @Test
        @DisplayName("C=0 时无论升级多少，输出恒为 P_base = 1.0")
        void zeroContactIgnoresUpgrades() {
            // ADR-F4 的核心断言：P_base 不受 M_C / M_o 影响
            assertEquals(1.0D, contextWith(0.0D, 0.0D).aePerTick(0.0D), 1.0E-12D);
            assertEquals(1.0D, contextWith(1.5D, 0.0D).aePerTick(0.0D), 1.0E-12D);
            assertEquals(1.0D, contextWith(0.0D, 1.5D).aePerTick(0.0D), 1.0E-12D);
            assertEquals(1.0D, contextWith(1.5D, 1.5D).aePerTick(0.0D), 1.0E-12D);
        }

        @Test
        @DisplayName("contact 升级在任意非零联系度下都有收益（不只是满值）")
        void contactUpgradeHasGainAtEveryContact() {
            CalculationContext base = contextWith(0.0D, 0.0D);
            CalculationContext up = contextWith(1.5D, 0.0D);
            for (double c : new double[]{0.1D, 0.25D, 0.5D, 0.75D, 0.9D, 1.0D}) {
                assertTrue(up.aePerTick(c) > base.aePerTick(c),
                        "C=" + c + " 时升级必须有收益：base=" + base.aePerTick(c)
                                + " up=" + up.aePerTick(c));
            }
        }
    }

    // =====================================================================================
    // 5. 边界
    // =====================================================================================

    @Nested
    @DisplayName("5. 边界与空输入")
    class Boundaries {

        @Test
        @DisplayName("null 等级源 / null 节点列表 → 空贡献，不抛")
        void nullInputsAreSafe() {
            assertTrue(ModifierCollector.collectContributionsWith(null, List.of(), Set.of())
                    .isEmpty());
            assertTrue(ModifierCollector.collectContributionsWith(id -> 1, null, Set.of())
                    .isEmpty());
            assertTrue(ModifierCollector.collectContributions(null, null).isEmpty());
        }

        @Test
        @DisplayName("null 隔离集合 → 视为无隔离，正常贡献")
        void nullQuarantineMeansNone() {
            List<FactorContribution> cs = ModifierCollector.collectContributionsWith(
                    id -> 1, List.of(contactNode()), null);
            assertEquals(1, cs.size(), "null 隔离集合应视为空，实际 " + describe(cs));
        }

        @Test
        @DisplayName("merge(null) → 全默认值，不抛")
        void mergeNullIsSafe() {
            FactorMerger.Result merged = ModifierCollector.merge(null, false);
            assertNotNull(merged);
            assertEquals(256.0D, merged.get(FactorRegistry.OUTPUT_MAX_VOID_ENERGY), 1.0E-12D);
        }

        @Test
        @DisplayName("负等级视为未购买")
        void negativeLevelMeansUnpurchased() {
            List<FactorContribution> cs = ModifierCollector.collectContributionsWith(
                    id -> -2, List.of(contactNode()), Set.of());
            assertTrue(cs.isEmpty(), "负等级不该产生贡献，实际 " + describe(cs));
            assertFalse(cs.size() > 0);
        }
    }

    /** 便于失败时定位：把贡献列表拼成可读字符串。 */
    private static String describe(List<FactorContribution> cs) {
        if (cs.isEmpty()) {
            return "[]";
        }
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < cs.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(cs.get(i).describe());
        }
        return sb.append(']').toString();
    }
}
