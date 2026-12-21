package dev.voidcore.modifier;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link FactorMerger} / {@link FactorDef} / {@link MergeRule} 的行为测试。
 *
 * <p>覆盖用户要求的 8 项中的 6 项（另外两项在 {@code CalculationContextGoldenTest}
 * 与 {@code UpgradeTreeValidatorTest} 里）：</p>
 * <ul>
 *   <li>多个相同因子的叠加</li>
 *   <li>不同合并规则</li>
 *   <li>多来源效果叠加</li>
 *   <li>因子缺省值</li>
 *   <li>非法值 / 边界值</li>
 *   <li>计算结果确定性</li>
 * </ul>
 */
class FactorMergerTest {

    private static FactorContribution c(String factor, MergeRule rule, double value) {
        return new FactorContribution(factor, rule, value, "test:source");
    }

    private static FactorContribution c(String factor, MergeRule rule, double value, String src) {
        return new FactorContribution(factor, rule, value, src);
    }

    // =====================================================================================
    // 1. 缺省值
    // =====================================================================================

    @Nested
    @DisplayName("1. 因子缺省值")
    class Defaults {

        @Test
        @DisplayName("无任何贡献时，每个因子都取 FactorDef.defaultValue")
        void emptyContributionsYieldDefaults() {
            FactorMerger.Result r = FactorMerger.merge(List.of());
            for (FactorDef def : FactorRegistry.all().values()) {
                assertEquals(def.defaultValue(), r.get(def), 1.0E-12D,
                        "因子 " + def.id() + " 无贡献时应取默认值");
            }
            assertTrue(r.errors().isEmpty(), "空输入不应产生错误");
        }

        @Test
        @DisplayName("没有任何来源的因子也要出现在结果里（Context 不能缺字段）")
        void everyRegisteredFactorAppearsInResult() {
            FactorMerger.Result r = FactorMerger.merge(List.of());
            assertEquals(FactorRegistry.count(), r.values().size(),
                    "结果应包含全部已注册因子");
        }
    }

    // =====================================================================================
    // 2. 各种合并规则
    // =====================================================================================

    @Nested
    @DisplayName("2. 合并规则")
    class Rules {

        @Test
        @DisplayName("ADD：多来源累加")
        void addAccumulates() {
            // 期望值用默认值现算（见 addRunsBeforeMultiply 的说明），不写死 1.0。
            double base = FactorRegistry.get(FactorRegistry.THROUGHPUT_BASE).defaultValue();
            FactorMerger.Result r = FactorMerger.merge(List.of(
                    c(FactorRegistry.THROUGHPUT_BASE, MergeRule.ADD, 2.0, "a"),
                    c(FactorRegistry.THROUGHPUT_BASE, MergeRule.ADD, 3.0, "b")));
            assertEquals(base + 2.0D + 3.0D, r.get(FactorRegistry.THROUGHPUT_BASE), 1.0E-12D);
            assertTrue(r.errors().isEmpty());
        }

        @Test
        @DisplayName("MULTIPLY：多来源连乘（每项按 1+v 放大）")
        void multiplyCompounds() {
            // output.max_void_energy 允许 MULTIPLY；期望从注册默认值派生，
            // 当前首轮默认 36864（由 FactorRegistrySpecTest 显式锁定）：
            // 36864 × (1 + 0.5) × (1 + 0.5) = 82944。
            double base = FactorRegistry.get(FactorRegistry.OUTPUT_MAX_VOID_ENERGY).defaultValue();
            FactorMerger.Result r = FactorMerger.merge(List.of(
                    c(FactorRegistry.OUTPUT_MAX_VOID_ENERGY, MergeRule.MULTIPLY, 0.5, "a"),
                    c(FactorRegistry.OUTPUT_MAX_VOID_ENERGY, MergeRule.MULTIPLY, 0.5, "b")));
            assertEquals(base * 1.5D * 1.5D, r.get(FactorRegistry.OUTPUT_MAX_VOID_ENERGY), 1.0E-9D,
                    "MULTIPLY 应按 base × (1+v1) × (1+v2) 连乘");
            assertTrue(r.errors().isEmpty(), "合法 MULTIPLY 贡献不应产生错误：" + r.errors());
        }

        @Test
        @DisplayName("MIN：多来源取最严（不是相加）")
        void minTakesStrictest() {
            // contact.cap_limit 默认 1.0，只允许 MIN
            FactorMerger.Result r = FactorMerger.merge(List.of(
                    c(FactorRegistry.CONTACT_CAP_LIMIT, MergeRule.MIN, 0.8, "env"),
                    c(FactorRegistry.CONTACT_CAP_LIMIT, MergeRule.MIN, 0.6, "state")));
            assertEquals(0.6D, r.get(FactorRegistry.CONTACT_CAP_LIMIT), 1.0E-12D,
                    "两个限制取最严的 0.6，绝不能相加成 1.4");
        }

        @Test
        @DisplayName("OVERRIDE：最后写入者胜")
        void overrideTakesLast() {
            // contact.cap_base 只允许 OVERRIDE
            FactorMerger.Result r = FactorMerger.merge(List.of(
                    c(FactorRegistry.CONTACT_CAP_BASE, MergeRule.OVERRIDE, 0.7, "first"),
                    c(FactorRegistry.CONTACT_CAP_BASE, MergeRule.OVERRIDE, 0.9, "second")));
            assertEquals(0.9D, r.get(FactorRegistry.CONTACT_CAP_BASE), 1.0E-12D);
        }

        @Test
        @DisplayName("MAX：规则本身取两者最大；contact.decay_ticks 拒绝 MAX 贡献")
        void maxTakesLargest() {
            // 直接验证 MergeRule.MAX 的算法本身（Math.max(current, value)），两侧都取到。
            assertEquals(30000.0D, MergeRule.MAX.apply(0.0D, 30000.0D), 1.0E-9D,
                    "贡献值更大时，MAX 应取贡献值 30000");
            assertEquals(40000.0D, MergeRule.MAX.apply(40000.0D, 30000.0D), 1.0E-9D,
                    "当前值更大时，MAX 应保留当前值 40000");

            // 当前因子合同（23904cb）：contact.decay_ticks 默认 0、仅允许 ADD；
            // 下降时长基线 20000 由配置提供，节点贡献只做累加。
            // 因此 CONTACT_DECAY_TICKS + MAX 必须被 FactorMerger 拒收并记录错误，
            // 结果保持默认值 0（不是旧断言的 30000）。
            FactorDef decay = FactorRegistry.get(FactorRegistry.CONTACT_DECAY_TICKS);
            assertNotNull(decay);
            assertFalse(decay.allows(MergeRule.MAX),
                    "contact.decay_ticks 只允许 ADD，不得接受 MAX");
            FactorMerger.Result r = FactorMerger.merge(List.of(
                    c(FactorRegistry.CONTACT_DECAY_TICKS, MergeRule.MAX, 30000.0, "a")));
            assertEquals(decay.defaultValue(), r.get(FactorRegistry.CONTACT_DECAY_TICKS), 1.0E-12D,
                    "被拒收的 MAX 贡献不得改变因子值，应保持默认值");
            assertEquals(0.0D, r.get(FactorRegistry.CONTACT_DECAY_TICKS), 1.0E-12D,
                    "contact.decay_ticks 当前默认值必须为 0");
            assertFalse(r.errors().isEmpty(),
                    "非法 MAX 贡献必须记录错误，不能静默忽略");
            assertTrue(r.errors().get(0).contains("不允许操作"),
                    "错误信息应说明「不允许操作」，实际: " + r.errors());
            assertTrue(r.errors().get(0).contains("max"),
                    "错误信息应指出非法操作 max，实际: " + r.errors());
        }

        @Test
        @DisplayName("执行顺序固定：ADD 先于 MULTIPLY（先加基数再乘倍率）")
        void addRunsBeforeMultiply() {
            // 贡献顺序故意反过来写（先 multiply 后 add），结果必须与顺序无关
            FactorMerger.Result a = FactorMerger.merge(List.of(
                    c(FactorRegistry.THROUGHPUT_BASE, MergeRule.MULTIPLY, 1.0, "x"),
                    c(FactorRegistry.THROUGHPUT_BASE, MergeRule.ADD, 4.0, "y")));
            FactorMerger.Result b = FactorMerger.merge(List.of(
                    c(FactorRegistry.THROUGHPUT_BASE, MergeRule.ADD, 4.0, "y"),
                    c(FactorRegistry.THROUGHPUT_BASE, MergeRule.MULTIPLY, 1.0, "x")));
            // ⚠ 期望值不能用字面量 10：THROUGHPUT_BASE 的默认值是因子规格的一部分，
            // 会随设计演进（Phase 2 从 1.0 改成 20.0）。用默认值现算才对，
            // 否则「改默认值」这种合法变更会误伤这条**关于顺序**的测试。
            double base = FactorRegistry.get(FactorRegistry.THROUGHPUT_BASE).defaultValue();
            double expected = (base + 4.0) * 2.0;   // 先 ADD(+4)，再 MULTIPLY(×2)
            assertEquals(expected, a.get(FactorRegistry.THROUGHPUT_BASE), 1.0E-12D);
            assertEquals(expected, b.get(FactorRegistry.THROUGHPUT_BASE), 1.0E-12D,
                    "贡献顺序不得影响结果（执行顺序由 MergeRule.executionOrder 固定）");
        }
    }

    // =====================================================================================
    // 3. 非法操作必须被拒（用户裁决：加载期隔离，不能静默忽略）
    // =====================================================================================

    @Nested
    @DisplayName("3. 非法操作 / 非法值")
    class Invalid {

        @Test
        @DisplayName("cap_limit 用 ADD → 被丢弃并记错误（不能静默忽略）")
        void capLimitRejectsAdd() {
            FactorMerger.Result r = FactorMerger.merge(List.of(
                    c(FactorRegistry.CONTACT_CAP_LIMIT, MergeRule.ADD, 0.5)));
            // 丢弃后回到默认值 1.0
            assertEquals(1.0D, r.get(FactorRegistry.CONTACT_CAP_LIMIT), 1.0E-12D);
            assertFalse(r.errors().isEmpty(), "必须产生错误，不能静默");
            assertTrue(r.errors().get(0).contains("不允许操作"),
                    "错误信息应说明「不允许操作」，实际: " + r.errors());
        }

        @Test
        @DisplayName("multiplier_bonus 用 MULTIPLY → 被拒（只允许 ADD，用户裁决不复利）")
        void multiplierBonusRejectsMultiply() {
            FactorMerger.Result r = FactorMerger.merge(List.of(
                    c(FactorRegistry.OUTPUT_MULTIPLIER_BONUS, MergeRule.MULTIPLY, 0.5)));
            assertEquals(0.0D, r.get(FactorRegistry.OUTPUT_MULTIPLIER_BONUS), 1.0E-12D);
            assertFalse(r.errors().isEmpty());
        }

        @Test
        @DisplayName("unknown 因子 → 被丢弃并记错误")
        void unknownFactorRejected() {
            FactorMerger.Result r = FactorMerger.merge(List.of(
                    new FactorContribution("voidcore:not_a_factor", MergeRule.ADD, 1.0, "x")));
            assertFalse(r.errors().isEmpty());
            assertTrue(r.errors().get(0).contains("未知因子"));
        }

        @Test
        @DisplayName("越界值被夹取，并标记 clamped")
        void outOfRangeIsClamped() {
            // contact.cap_limit 范围 [0,1]，给 5.0 会被夹到 1.0
            FactorMerger.Result r = FactorMerger.merge(
                    List.of(c(FactorRegistry.CONTACT_CAP_LIMIT, MergeRule.MIN, 5.0)), true);
            // MIN(1.0, 5.0) = 1.0，然后夹到 max=1.0
            assertEquals(1.0D, r.get(FactorRegistry.CONTACT_CAP_LIMIT), 1.0E-12D);
            FactorMerger.FactorTrace trace = r.traces().get(FactorRegistry.CONTACT_CAP_LIMIT);
            assertNotNull(trace, "要求轨迹时应返回轨迹");
        }

        @Test
        @DisplayName("NaN 贡献被拦截，不污染结果")
        void nanContributionBlocked() {
            FactorMerger.Result r = FactorMerger.merge(List.of(
                    c(FactorRegistry.THROUGHPUT_BASE, MergeRule.ADD, Double.NaN)));
            double v = r.get(FactorRegistry.THROUGHPUT_BASE);
            assertFalse(Double.isNaN(v), "NaN 不得进入最终值，实际=" + v);
            assertFalse(r.errors().isEmpty(), "应记录 NaN 错误");
        }

        @Test
        @DisplayName("INT 型因子合并后四舍五入")
        void intFactorRounds() {
            // contact.rise_ticks 是 INT，范围 [1,20000]
            FactorMerger.Result r = FactorMerger.merge(List.of(
                    c(FactorRegistry.CONTACT_RISE_TICKS, MergeRule.MIN, 199.6)));
            double v = r.get(FactorRegistry.CONTACT_RISE_TICKS);
            assertEquals(v, Math.rint(v), 1.0E-12D, "INT 因子必须是整数值，实际=" + v);
        }
    }

    // =====================================================================================
    // 4. 等级语义（用户裁决：不能对所有操作统一乘等级）
    // =====================================================================================

    @Nested
    @DisplayName("4. 等级的按操作语义")
    class LevelSemantics {

        @Test
        @DisplayName("ADD：Phase 3 起不随等级放大（一次性购买，level 恒为 1）")
        void addScalesLinearly() {
            var c1 = FactorContribution.forLevel(FactorRegistry.OUTPUT_MULTIPLIER_BONUS,
                    MergeRule.ADD, 0.5, 1, "node");
            assertNotNull(c1);
            assertEquals(0.5D, c1.value(), 1.0E-12D,
                    "一次性购买：买 1 次就贡献 1 份");

            // 旧存档里可能残留 level > 1。语义已变，但**不能因此多给**：
            // 一次购买只贡献一次，多余等级被忽略（与「>=1 → purchased」一致）。
            var c3 = FactorContribution.forLevel(FactorRegistry.OUTPUT_MULTIPLIER_BONUS,
                    MergeRule.ADD, 0.5, 3, "node");
            assertNotNull(c3);
            assertEquals(0.5D, c3.value(), 1.0E-12D,
                    "残留的 3 级不得变成 1.5 —— 否则旧存档玩家凭空多拿 3 倍收益");
        }

        @Test
        @DisplayName("MULTIPLY：Phase 3 起不随等级放大（幂次语义已退役）")
        void multiplyScalesExponentially() {
            var c1 = FactorContribution.forLevel(FactorRegistry.OUTPUT_MAX_VOID_ENERGY,
                    MergeRule.MULTIPLY, 1.5, 1, "node");
            assertNotNull(c1);
            assertEquals(1.5D, c1.value(), 1.0E-12D);

            var c3 = FactorContribution.forLevel(FactorRegistry.OUTPUT_MAX_VOID_ENERGY,
                    MergeRule.MULTIPLY, 1.5, 3, "node");
            assertNotNull(c3);
            assertEquals(1.5D, c3.value(), 1.0E-12D,
                    "旧语义是 1.5^3 = 3.375；Phase 3 一次性购买后不再复利");
        }

        @Test
        @DisplayName("MIN：不乘等级（约束不随等级放松）")
        void minIgnoresLevel() {
            var c1 = FactorContribution.forLevel(FactorRegistry.CONTACT_CAP_LIMIT,
                    MergeRule.MIN, 0.8, 1, "node");
            var c3 = FactorContribution.forLevel(FactorRegistry.CONTACT_CAP_LIMIT,
                    MergeRule.MIN, 0.8, 3, "node");
            assertNotNull(c1);
            assertNotNull(c3);
            assertEquals(0.8D, c1.value(), 1.0E-12D);
            assertEquals(0.8D, c3.value(), 1.0E-12D,
                    "MIN 乘等级会让 3 级变成 2.4，等于「买得越多限制越松」，语义反了");
        }

        @Test
        @DisplayName("MAX / OVERRIDE 同样不乘等级")
        void maxAndOverrideIgnoreLevel() {
            var mx = FactorContribution.forLevel(FactorRegistry.CONTACT_DECAY_TICKS,
                    MergeRule.MAX, 30000.0, 3, "node");
            var ov = FactorContribution.forLevel(FactorRegistry.CONTACT_CAP_BASE,
                    MergeRule.OVERRIDE, 0.7, 3, "node");
            assertNotNull(mx);
            assertNotNull(ov);
            assertEquals(30000.0D, mx.value(), 1.0E-9D);
            assertEquals(0.7D, ov.value(), 1.0E-12D);
        }

        @Test
        @DisplayName("level <= 0 → 不产生贡献（没买的节点不该有影响）")
        void zeroLevelContributesNothing() {
            assertNull(FactorContribution.forLevel(FactorRegistry.OUTPUT_MAX_VOID_ENERGY,
                    MergeRule.MULTIPLY, 1.5, 0, "node"));
            assertNull(FactorContribution.forLevel(FactorRegistry.OUTPUT_MAX_VOID_ENERGY,
                    MergeRule.MULTIPLY, 1.5, -1, "node"));
        }
    }

    // =====================================================================================
    // 5. 多来源与确定性
    // =====================================================================================

    @Nested
    @DisplayName("5. 多来源与确定性")
    class MultiSourceAndDeterminism {

        @Test
        @DisplayName("节点 + 未来模块两个来源叠加")
        void twoSourcesStack() {
            FactorMerger.Result r = FactorMerger.merge(List.of(
                    c(FactorRegistry.OUTPUT_MULTIPLIER_BONUS, MergeRule.ADD, 0.5,
                            "upgrade:voidcore/output"),
                    c(FactorRegistry.OUTPUT_MULTIPLIER_BONUS, MergeRule.ADD, 0.25,
                            "module:future")));
            assertEquals(0.75D, r.get(FactorRegistry.OUTPUT_MULTIPLIER_BONUS), 1.0E-12D);
        }

        @Test
        @DisplayName("同样输入两次 → 完全相同结果")
        void deterministic() {
            List<FactorContribution> input = List.of(
                    c(FactorRegistry.THROUGHPUT_BASE, MergeRule.ADD, 2.0),
                    c(FactorRegistry.THROUGHPUT_BASE, MergeRule.MULTIPLY, 0.5),
                    c(FactorRegistry.OUTPUT_MAX_VOID_ENERGY, MergeRule.MULTIPLY, 0.1));
            FactorMerger.Result a = FactorMerger.merge(input);
            FactorMerger.Result b = FactorMerger.merge(input);
            assertEquals(a.values(), b.values(), "同样输入必须给出同样结果");
        }

        @Test
        @DisplayName("贡献列表顺序不影响结果（按规则分组执行）")
        void orderIndependent() {
            List<FactorContribution> forward = List.of(
                    c(FactorRegistry.THROUGHPUT_BASE, MergeRule.ADD, 1.0),
                    c(FactorRegistry.THROUGHPUT_BASE, MergeRule.ADD, 2.0),
                    c(FactorRegistry.THROUGHPUT_BASE, MergeRule.MULTIPLY, 0.5));
            List<FactorContribution> reversed = new ArrayList<>(forward);
            java.util.Collections.reverse(reversed);

            assertEquals(FactorMerger.merge(forward).values(),
                    FactorMerger.merge(reversed).values(),
                    "顺序不得影响结果");
        }
    }

    // =====================================================================================
    // 6. FactorDef 自身的不变式
    // =====================================================================================

    @Nested
    @DisplayName("6. FactorDef 构造期断言")
    class DefInvariants {

        @Test
        @DisplayName("defaultRule 必须在 allowedOps 里")
        void defaultRuleMustBeAllowed() {
            assertThrowsIllegal(() -> new FactorDef("x:y", FactorDef.FactorType.DOUBLE,
                    1.0, MergeRule.ADD, Set.of(MergeRule.MIN),
                    0.0, 10.0, Stage.MISC, "u", "d"));
        }

        @Test
        @DisplayName("defaultValue 必须在 [min,max] 内")
        void defaultMustBeInRange() {
            assertThrowsIllegal(() -> new FactorDef("x:y", FactorDef.FactorType.DOUBLE,
                    50.0, MergeRule.ADD, Set.of(MergeRule.ADD),
                    0.0, 10.0, Stage.MISC, "u", "d"));
        }

        @Test
        @DisplayName("allowedOps 不能为空")
        void allowedOpsNotEmpty() {
            assertThrowsIllegal(() -> new FactorDef("x:y", FactorDef.FactorType.DOUBLE,
                    1.0, MergeRule.ADD, Set.of(),
                    0.0, 10.0, Stage.MISC, "u", "d"));
        }

        @Test
        @DisplayName("FactorRegistry 里每个因子都满足不变式（构造已经断言过，这里再确认一遍）")
        void registryFactorsAreValid() {
            for (FactorDef def : FactorRegistry.all().values()) {
                assertNotNull(def.stage(), def.id() + " 必须有阶段");
                assertFalse(def.allowedOps().isEmpty(), def.id() + " 必须有允许操作");
                assertTrue(def.allows(def.defaultRule()),
                        def.id() + " 的默认规则必须被允许");
                assertTrue(def.defaultValue() >= def.min() && def.defaultValue() <= def.max(),
                        def.id() + " 的默认值必须在范围内");
            }
        }

        @Test
        @DisplayName("上限三因子与输出两因子的 op 限制符合裁决")
        void capAndOutputOpRestrictions() {
            assertEquals(Set.of(MergeRule.ADD),
                    FactorRegistry.get(FactorRegistry.CONTACT_CAP_BONUS).allowedOps(),
                    "cap_bonus 只允许 ADD —— 它是「升级提升」，用 MIN 会静默失效");
            assertEquals(Set.of(MergeRule.MIN),
                    FactorRegistry.get(FactorRegistry.CONTACT_CAP_LIMIT).allowedOps(),
                    "cap_limit 只允许 MIN —— 它是「外部限制」");
            assertEquals(Set.of(MergeRule.ADD),
                    FactorRegistry.get(FactorRegistry.OUTPUT_MULTIPLIER_BONUS).allowedOps(),
                    "multiplier_bonus 只允许 ADD —— 用户裁决不复利");
        }

        private static void assertThrowsIllegal(Runnable r) {
            try {
                r.run();
                throw new AssertionError("应抛出 IllegalArgumentException");
            } catch (IllegalArgumentException expected) {
                // 通过
            }
        }
    }
}
