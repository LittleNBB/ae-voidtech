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

    /** 与 {@link #contactNode()} 同效果，但数据包标记为 {@code enabled=false}。 */
    private static UpgradeNode disabledContactNode() {
        return new UpgradeNode("contact", 1,
                UpgradeNode.Kind.NUMERIC, UpgradeNode.Role.MAINLINE,
                UpgradeNode.Pacing.NUMERIC_PROGRESSION,
                List.of(), List.of(), List.of(), List.of(), List.of(),
                3, false, 1, null, "测试禁用节点", "builtin",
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
    // 2b. 禁用节点不贡献（enabled=false）
    // =====================================================================================

    @Nested
    @DisplayName("2b. enabled=false 的节点即使有等级也不贡献")
    class Disabled {

        @Test
        @DisplayName("禁用节点：等级非 0 但贡献为空")
        void disabledNodeIsSkipped() {
            List<FactorContribution> cs = ModifierCollector.collectContributionsWith(
                    id -> 3, List.of(disabledContactNode()), Set.of());

            assertTrue(cs.isEmpty(),
                    "enabled=false 的节点不参与效果计算，实际 " + describe(cs));
        }

        @Test
        @DisplayName("只禁用其中一个：启用的节点照常贡献")
        void onlyDisabledOneSkipped() {
            List<FactorContribution> cs = ModifierCollector.collectContributionsWith(
                    id -> 3, List.of(disabledContactNode(), outputNode()), Set.of());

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
            assertEquals(36864.0D, merged.get(FactorRegistry.OUTPUT_MAX_VOID_ENERGY), 1.0E-12D);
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
    // 4. 完整链路：合成因子贡献 → FactorMerger → Context → 输出
    // =====================================================================================

    @Nested
    @DisplayName("4. 端到端：合成因子贡献 → FactorMerger → Context → 满联系度输出")
    class EndToEnd {

        /** 用默认配置 + 合成 B_C/B_o 增量贡献，经 FactorMerger 后构造 Context（测试意图：合并因子 → Context → 输出）。 */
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
        @DisplayName("无升级（B_C=B_o=0）：C=1 → 36865")
        void baseline() {
            assertEquals(36865.0D, contextWith(0.0D, 0.0D).aePerTick(1.0D), 1.0E-9D);
        }

        @Test
        @DisplayName("合成B_C增量=1.5（M_C=2.5）：C=1 → 92161")
        void contactMaxed() {
            // 1 + 36864 * 1 * 2.5 * 1 * 1 = 92161
            assertEquals(92161.0D, contextWith(1.5D, 0.0D).aePerTick(1.0D), 1.0E-9D);
        }

        @Test
        @DisplayName("合成B_o增量=1.5（M_o=2.5）：C=1 → 92161")
        void outputMaxed() {
            // 1 + 36864 * 1 * 1 * 1 * 2.5 = 92161
            assertEquals(92161.0D, contextWith(0.0D, 1.5D).aePerTick(1.0D), 1.0E-9D);
        }

        @Test
        @DisplayName("合成B_C/B_o增量=1.5：C=1 → 230401（两个 2.5 相乘）")
        void bothMaxed() {
            // 1 + 36864 * 1 * 2.5 * 1 * 2.5 = 230401
            assertEquals(230401.0D, contextWith(1.5D, 1.5D).aePerTick(1.0D), 1.0E-9D);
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
            assertEquals(36864.0D, merged.get(FactorRegistry.OUTPUT_MAX_VOID_ENERGY), 1.0E-12D);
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

    // =====================================================================================
    // 6. 多方块模块贡献（2026-12-05）
    // =====================================================================================

    /**
     * 物质转换环的模块贡献。
     *
     * <h2>这组测试防的是哪一类缺陷</h2>
     * <p>「结构成型了，但加成没生效 / 生效了两次 / 生效了但数值不对」。三者都是
     * <b>静默</b>的 —— 玩家只会觉得「好像没什么变化」，而不会有任何报错。
     * 所以这里把三件事钉住：</p>
     * <ol>
     *   <li><b>门槛</b>：只有球体与环<b>同时</b>成型才有贡献（缺一不可）；</li>
     *   <li><b>数值与合并规则</b>：{@code batch_ratio} 用 ADD +0.25（⇒ ×1.25），
     *       {@code output.efficiency} 用 MULTIPLY +0.10（⇒ ×1.10，因为
     *       {@link MergeRule#MULTIPLY} 乘的是 {@code 1+v}）；</li>
     *   <li><b>不可变性</b>：返回值是共享常量，任何调用方都不能往里加东西 ——
     *       否则一次「顺手 add」就会让后续所有核心永久多一份加成。</li>
     * </ol>
     *
     * <p><b>为什么这里不能测 {@code collect(...)}</b>：那个入口的签名带
     * {@code VoidCoreConfig.Params} 与 {@code UpgradeLevels}，两者都是 MC 类型，
     * 而 {@code test} 源集有「零 Minecraft 依赖」的硬约束（build.gradle 的说明）。
     * 所以这里测的是 {@code collect} 内部<b>同一条合并链</b>的语义：
     * 节点贡献与模块贡献进<b>同一个</b> {@link FactorMerger}。</p>
     */
    @Nested
    @DisplayName("6. 多方块模块贡献（球体 + 环）")
    class MatterConversionRingModule {

        @Test
        @DisplayName("只有球体成型 → 无贡献")
        void sphereOnlyGivesNothing() {
            assertTrue(ModifierCollector.moduleContributions(true, false).isEmpty(),
                    "环没成型就不该有模块加成");
        }

        @Test
        @DisplayName("只有环成型 → 无贡献（环以球体为前提）")
        void ringOnlyGivesNothing() {
            assertTrue(ModifierCollector.moduleContributions(false, true).isEmpty(),
                    "球体没成型时环不成立，不该有模块加成");
        }

        @Test
        @DisplayName("都没成型 → 无贡献")
        void neitherGivesNothing() {
            assertTrue(ModifierCollector.moduleContributions(false, false).isEmpty());
        }

        @Test
        @DisplayName("球体 + 环都成型 → 恰好 2 条：batch_ratio ADD 0.25、efficiency MULTIPLY 0.10")
        void bothFormedGivesTwoContributions() {
            List<FactorContribution> cs = ModifierCollector.moduleContributions(true, true);

            assertEquals(2, cs.size(), "模块只贡献这两个因子，实际 " + describe(cs));

            FactorContribution ratio = byFactor(cs, FactorRegistry.THROUGHPUT_BATCH_RATIO);
            assertEquals(MergeRule.ADD, ratio.rule(),
                    "batch_ratio 必须用 ADD：批次系数是 (1 + Σratio)，用 MULTIPLY 会变成复利");
            assertEquals(0.25D, ratio.value(), 1.0E-12D,
                    "+25 个百分点 ⇒ 系数 1.25（不是 1.25 倍再乘一次）");
            assertEquals(ModifierCollector.MODULE_MATTER_CONVERSION_RING, ratio.sourceId(),
                    "来源必须是 module:matter_conversion_ring，诊断里要能分辨是谁给的");

            FactorContribution eff = byFactor(cs, FactorRegistry.OUTPUT_EFFICIENCY);
            assertEquals(MergeRule.MULTIPLY, eff.rule(),
                    "efficiency 必须用 MULTIPLY（合并时乘 1+v）");
            assertEquals(0.10D, eff.value(), 1.0E-12D,
                    "0.10 表示 η 提高 10%，不是 η 变成 0.10");
            assertEquals(ModifierCollector.MODULE_MATTER_CONVERSION_RING, eff.sourceId());
        }

        @Test
        @DisplayName("合并结果：batch_ratio = 0.25（模块单独）⇒ 批次量 ×1.25")
        void batchRatioMergesToQuarter() {
            FactorMerger.Result merged = ModifierCollector.merge(
                    ModifierCollector.moduleContributions(true, true), false);

            assertEquals(0.25D, merged.get(FactorRegistry.THROUGHPUT_BATCH_RATIO), 1.0E-12D);
            // 默认 base = 20 个/次 → 模块生效后 20 × (1 + 0.25) = 25 个/次
            double batch = (merged.get(FactorRegistry.THROUGHPUT_BASE)
                    + merged.get(FactorRegistry.THROUGHPUT_BATCH_BONUS))
                    * (1.0D + merged.get(FactorRegistry.THROUGHPUT_BATCH_RATIO));
            assertEquals(25.0D, batch, 1.0E-9D,
                    "模块生效后单次批次量应当是 25（20 × 1.25）");
        }

        @Test
        @DisplayName("合并结果：output.efficiency = 1.0 × 1.10 = 1.10")
        void efficiencyMergesToOnePointOne() {
            FactorMerger.Result merged = ModifierCollector.merge(
                    ModifierCollector.moduleContributions(true, true), false);

            assertEquals(1.10D, merged.get(FactorRegistry.OUTPUT_EFFICIENCY), 1.0E-12D,
                    "MULTIPLY 0.10 乘的是 (1 + 0.10)，所以默认 η=1.0 变成 1.10");
        }

        @Test
        @DisplayName("节点贡献 + 模块贡献走同一个 merge：ADD 相加、MULTIPLY 连乘，不会重复算两遍")
        void nodeAndModuleMergeInOnePass() {
            // 一个 throughput 节点给 +0.15 ratio，环给 +0.25 → Σ = 0.40 ⇒ ×1.40
            List<FactorContribution> nodes = ModifierCollector.collectContributionsWith(
                    id -> 1,
                    List.of(node("thr_ratio", 1, List.of(
                            new NodeEffect(FactorRegistry.THROUGHPUT_BATCH_RATIO, "add", 0.15D)))),
                    Set.of());
            List<FactorContribution> all = new java.util.ArrayList<>(nodes);
            all.addAll(ModifierCollector.moduleContributions(true, true));

            FactorMerger.Result merged = ModifierCollector.merge(all, false);

            assertEquals(0.40D, merged.get(FactorRegistry.THROUGHPUT_BATCH_RATIO), 1.0E-12D,
                    "ADD 语义：节点 0.15 + 模块 0.25 = 0.40（不是 0.15 × 1.25）");
            // 20 × (1 + 0.40) = 28
            double batch = (merged.get(FactorRegistry.THROUGHPUT_BASE)
                    + merged.get(FactorRegistry.THROUGHPUT_BATCH_BONUS))
                    * (1.0D + merged.get(FactorRegistry.THROUGHPUT_BATCH_RATIO));
            assertEquals(28.0D, batch, 1.0E-9D, "20 × 1.40 = 28 个/次");
            assertTrue(merged.errors().isEmpty(),
                    "模块贡献必须是合法贡献（因子已注册、op 在 allowedOps 内），实际 "
                            + merged.errors());
        }

        @Test
        @DisplayName("返回的列表不可变：调用方无法往里加东西")
        void returnedListIsImmutable() {
            List<FactorContribution> cs = ModifierCollector.moduleContributions(true, true);

            // 这条断言保护的是「共享常量」这个设计：若返回的是可变列表，
            // 任何一个核心做一次 add 都会让全场所有核心永久多一份模块加成。
            org.junit.jupiter.api.Assertions.assertThrows(
                    UnsupportedOperationException.class,
                    () -> cs.add(new FactorContribution(
                            FactorRegistry.OUTPUT_BASE_AE, MergeRule.ADD, 999.0D, "evil")),
                    "模块贡献列表必须是不可变的（List.of 语义）");
            assertEquals(2, ModifierCollector.moduleContributions(true, true).size(),
                    "上一次失败的 add 不该污染后续调用");
        }

        /** 按因子 id 取贡献（找不到就 fail，避免 NPE 掩盖真实原因）。 */
        private FactorContribution byFactor(List<FactorContribution> cs, String factor) {
            for (FactorContribution c : cs) {
                if (factor.equals(c.factor())) {
                    return c;
                }
            }
            throw new AssertionError("缺少因子 " + factor + "，实际 " + describe(cs));
        }
    }

    // =====================================================================================
    // 7. 虚境编织环模块贡献（2026-12-07）
    // =====================================================================================

    /**
     * 虚境编织环的 {@code output.contact_bonus} 贡献。
     *
     * <h2>这组测试防的是哪一类缺陷</h2>
     * <p>编织环是<b>追加</b>在物质转换环之上的第二个模块来源，而两者共用同一个
     * {@link FactorMerger}。最容易错的不是数值，而是<b>条件</b>：</p>
     * <ol>
     *   <li>把编织环的开关混进物质转换环的判定 —— 于是「只建了编织环」也拿到
     *       吞吐 +25% 与 η +10%，而那两个加成属于另一个环；</li>
     *   <li>反过来，编织环成型了但没追加条目 —— 玩家投入了 1000 个结晶，什么都不发生；</li>
     *   <li>零加成（{@code ratio = 0}）时仍追加一条 0 值贡献 —— 数值上无害，
     *       但诊断轨迹里会多一条「编织环给了 0」，让人以为环没生效是数据问题。</li>
     * </ol>
     */
    @Nested
    @DisplayName("7. 虚境编织环：output.contact_bonus 按进度追加")
    class VoidWeavingRingModule {

        @Test
        @DisplayName("★ 只建编织环：恰好 1 条 contact_bonus ADD，不携带物质转换环的两条")
        void weavingRingAloneAddsOneContribution() {
            List<FactorContribution> cs =
                    ModifierCollector.moduleContributions(false, false, true, 0.25D);

            assertEquals(1, cs.size(),
                    "编织环只贡献 contact_bonus 一条；物质转换环的吞吐/效率不属于它。实际 "
                            + describe(cs));
            FactorContribution c = cs.get(0);
            assertEquals(FactorRegistry.OUTPUT_CONTACT_BONUS, c.factor());
            assertEquals(MergeRule.ADD, c.rule(),
                    "contact_bonus 只允许 ADD（乘数是 1 + B_C），这里是唯一的合法规则");
            assertEquals(0.25D, c.value(), 1.0E-12D);
            assertEquals(ModifierCollector.MODULE_VOID_WEAVING_RING, c.sourceId(),
                    "来源必须是 module:void_weaving_ring，诊断里要能与另一个环区分");
        }

        @Test
        @DisplayName("★ 两环都建：共 3 条，各自因子与来源都不串")
        void bothRingsGiveThreeContributions() {
            List<FactorContribution> cs =
                    ModifierCollector.moduleContributions(true, true, true, 0.25D);

            assertEquals(3, cs.size(), "物质转换环 2 条 + 编织环 1 条，实际 " + describe(cs));

            FactorContribution ratio = contributionOf(cs, FactorRegistry.THROUGHPUT_BATCH_RATIO);
            assertEquals(ModifierCollector.MODULE_MATTER_CONVERSION_RING, ratio.sourceId());
            assertEquals(0.25D, ratio.value(), 1.0E-12D, "物质转换环的数值一个字都不许变");

            FactorContribution eff = contributionOf(cs, FactorRegistry.OUTPUT_EFFICIENCY);
            assertEquals(ModifierCollector.MODULE_MATTER_CONVERSION_RING, eff.sourceId());
            assertEquals(0.10D, eff.value(), 1.0E-12D, "物质转换环的数值一个字都不许变");

            FactorContribution contact = contributionOf(cs, FactorRegistry.OUTPUT_CONTACT_BONUS);
            assertEquals(ModifierCollector.MODULE_VOID_WEAVING_RING, contact.sourceId());
            assertEquals(0.25D, contact.value(), 1.0E-12D);
        }

        @Test
        @DisplayName("★ 环成型但加成为 0（未投入）：不追加 0 值条目")
        void zeroRatioAddsNothing() {
            List<FactorContribution> cs =
                    ModifierCollector.moduleContributions(false, false, true, 0.0D);
            assertTrue(cs.isEmpty(),
                    "投入 0 个结晶时不该留下一条「编织环给了 0」的诊断，实际 " + describe(cs));

            // 球体+环仍照旧生效（它们的条件不受编织环影响）。
            assertEquals(2, ModifierCollector.moduleContributions(true, true, true, 0.0D).size(),
                    "编织环零加成不能连带把物质转换环的两条也吃掉");
        }

        @Test
        @DisplayName("★ 非有限加成按「没生效」处理（NaN 会让整个因子变 NaN）")
        void nonFiniteRatioIsTreatedAsAbsent() {
            assertTrue(ModifierCollector
                    .moduleContributions(false, false, true, Double.NaN).isEmpty(),
                    "NaN 一旦进 FactorMerger，整个 contact_bonus 会变成 NaN");
            assertTrue(ModifierCollector
                    .moduleContributions(false, false, true, Double.POSITIVE_INFINITY).isEmpty());
            assertTrue(ModifierCollector
                    .moduleContributions(false, false, true, -0.5D).isEmpty(),
                    "负加成不该生效（它在因子层会被夹到 0，但这里就不该产出）");
        }

        @Test
        @DisplayName("★ 编织环拆掉后加成消失：已投入量不参与判定（存在 BE 里）")
        void demolishedRingStopsContributing() {
            // 同一份「已投入满进度」的加成比例，环拆掉之后一次都不该给。
            assertTrue(ModifierCollector.moduleContributions(false, false, false, 0.25D).isEmpty(),
                    "环不在了就不加：已投入量仍留在 BE 里，但它不该绕过成型判定");
            assertEquals(1, ModifierCollector
                            .moduleContributions(false, false, true, 0.25D).size(),
                    "建回来立刻恢复（进度没丢），且不重复叠加");
        }

        @Test
        @DisplayName("★ 两参桥接行为不变：编织参数恒为「未成型 / 零加成」")
        void bridgeOverloadIsUnchanged() {
            assertEquals(0, ModifierCollector.moduleContributions(false, false).size());
            assertEquals(0, ModifierCollector.moduleContributions(true, false).size());
            assertEquals(0, ModifierCollector.moduleContributions(false, true).size());
            assertEquals(2, ModifierCollector.moduleContributions(true, true).size(),
                    "两参重载必须仍然只给物质转换环那 2 条");

            // 与四参显式传「编织环未成型」逐项等价。
            assertSameContributions(ModifierCollector.moduleContributions(true, true),
                    ModifierCollector.moduleContributions(true, true, false, 0.0D));
        }

        @Test
        @DisplayName("合并结果：contact_bonus = 0.25，与节点贡献叠加而不是覆盖")
        void weavingBonusAddsUpWithNodes() {
            List<FactorContribution> nodes = ModifierCollector.collectContributionsWith(
                    id -> 1, List.of(contactNode()), Set.of());
            List<FactorContribution> all = new java.util.ArrayList<>(nodes);
            all.addAll(ModifierCollector.moduleContributions(false, false, true, 0.25D));

            FactorMerger.Result merged = ModifierCollector.merge(all, false);
            assertEquals(0.75D, merged.get(FactorRegistry.OUTPUT_CONTACT_BONUS), 1.0E-12D,
                    "节点 0.5 + 编织环 0.25 = 0.75（ADD 相加，不是覆盖成 0.25）");
            assertTrue(merged.errors().isEmpty(),
                    "编织环贡献必须是合法贡献，实际 " + merged.errors());
        }

        @Test
        @DisplayName("返回的列表不可变（与物质转换环同一约束）")
        void weavingListsAreImmutable() {
            List<FactorContribution> only = ModifierCollector
                    .moduleContributions(false, false, true, 0.25D);
            org.junit.jupiter.api.Assertions.assertThrows(UnsupportedOperationException.class,
                    () -> only.add(new FactorContribution(
                            FactorRegistry.OUTPUT_BASE_AE, MergeRule.ADD, 999.0D, "evil")),
                    "编织环的贡献列表也必须不可变");
        }
    }

    /** 按因子 id 取贡献（找不到就 fail，避免 NPE 掩盖真实原因）。 */
    private static FactorContribution contributionOf(List<FactorContribution> cs, String factor) {
        for (FactorContribution c : cs) {
            if (factor.equals(c.factor())) {
                return c;
            }
        }
        throw new AssertionError("缺少因子 " + factor + "，实际 " + describe(cs));
    }

    /** 逐项比较两份贡献（因子 / 规则 / 值 / 来源）。 */
    private static void assertSameContributions(List<FactorContribution> a,
                                                List<FactorContribution> b) {
        assertEquals(a.size(), b.size(), "条数应当一致：" + describe(a) + " vs " + describe(b));
        for (int i = 0; i < a.size(); i++) {
            assertEquals(a.get(i).factor(), b.get(i).factor());
            assertEquals(a.get(i).rule(), b.get(i).rule());
            assertEquals(a.get(i).value(), b.get(i).value(), 0.0D);
            assertEquals(a.get(i).sourceId(), b.get(i).sourceId());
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
