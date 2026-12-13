package dev.voidcore.modifier;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link NodeEffect} 的校验与等级展开测试（Step 2）。
 *
 * <p>覆盖用户要求的四类隔离规则与等级语义。注意本类<b>不</b>测试 JSON/网络
 * 往返 —— 那需要 MC 类型，落在 {@code UpgradeNodeCodecEffectTest}（如果有）
 * 或用集成方式验证；这里只测纯逻辑部分。</p>
 */
class NodeEffectTest {

    private static final String THROUGHPUT = "voidcore:throughput.base";
    private static final String MULT_BONUS = "voidcore:output.multiplier_bonus";
    private static final String CAP_LIMIT = "voidcore:contact.cap_limit";

    // =====================================================================================
    // 1. 校验：四条规则
    // =====================================================================================

    @Nested
    @DisplayName("1. 校验规则")
    class Validation {

        @Test
        @DisplayName("合法效果：ok() = true，解析出 def 与 rule")
        void validEffect() {
            NodeEffect e = new NodeEffect(THROUGHPUT, "add", 1.0);
            var v = e.validate();
            assertTrue(v.ok(), "合法效果应通过，实际: " + v.message());
            assertNotNull(v.def());
            assertEquals(MergeRule.ADD, v.rule());
            assertFalse(v.fatal());
        }

        @Test
        @DisplayName("省略 op → 用该因子的默认规则")
        void omittedOpUsesDefault() {
            NodeEffect e = NodeEffect.of(MULT_BONUS, 0.5);
            var v = e.validate();
            assertTrue(v.ok(), "省略 op 应合法，实际: " + v.message());
            assertEquals(MergeRule.ADD, v.rule(), "multiplier_bonus 的默认规则是 ADD");
        }

        @Test
        @DisplayName("未知因子 → UNKNOWN_FACTOR，fatal（隔离节点）")
        void unknownFactor() {
            NodeEffect e = NodeEffect.of("voidcore:no_such_factor", 1.0);
            var v = e.validate();
            assertFalse(v.ok());
            assertEquals(NodeEffect.Issue.UNKNOWN_FACTOR, v.issue());
            assertTrue(v.fatal(), "未知因子必须隔离节点");
            assertNull(v.def());
            assertTrue(v.message().contains("voidcore:no_such_factor"),
                    "错误信息应包含写错的那个 id");
        }

        @Test
        @DisplayName("无法识别的 op → INVALID_OP，fatal")
        void invalidOp() {
            NodeEffect e = new NodeEffect(THROUGHPUT, "multiply_extra", 1.0);
            var v = e.validate();
            assertEquals(NodeEffect.Issue.INVALID_OP, v.issue());
            assertTrue(v.fatal());
            assertTrue(v.message().contains("multiply_extra"));
        }

        @Test
        @DisplayName("因子不允许的 op → OP_NOT_ALLOWED，fatal（含「允许哪些」）")
        void opNotAllowed() {
            // cap_limit 只允许 MIN
            NodeEffect e = new NodeEffect(CAP_LIMIT, "add", 0.5);
            var v = e.validate();
            assertEquals(NodeEffect.Issue.OP_NOT_ALLOWED, v.issue());
            assertTrue(v.fatal());
            assertTrue(v.message().contains("min"), "应说明允许 min，实际: " + v.message());
        }

        @Test
        @DisplayName("NaN / Infinity → NON_FINITE_VALUE，fatal")
        void nonFinite() {
            assertEquals(NodeEffect.Issue.NON_FINITE_VALUE,
                    new NodeEffect(THROUGHPUT, "add", Double.NaN).validate().issue());
            assertEquals(NodeEffect.Issue.NON_FINITE_VALUE,
                    new NodeEffect(THROUGHPUT, "add", Double.POSITIVE_INFINITY).validate().issue());
        }

        @Test
        @DisplayName("超范围 → OUT_OF_RANGE，warning（不隔离，夹取后继续）")
        void outOfRange() {
            // cap_limit 范围 [0,1]，给 5.0
            NodeEffect e = new NodeEffect(CAP_LIMIT, "min", 5.0);
            var v = e.validate();
            assertEquals(NodeEffect.Issue.OUT_OF_RANGE, v.issue());
            assertFalse(v.fatal(), "越界只警告，不隔离");
            assertTrue(v.message().contains("夹取"), "应说明会被夹取");

            FactorContribution c = e.toContribution(1, "n", v);
            assertNotNull(c, "warning 级越界必须夹取后继续，不能静默丢弃");
            assertEquals(1.0D, c.value(), 1.0E-12D,
                    "cap_limit 的范围是 [0,1]，5.0 应被夹到 1.0 后继续参与合并");
        }

        @Test
        @DisplayName("回归：0.005 MULTIPLY 贡献不被最终下限 0.01 拒绝")
        void multiplyContributionBelowFinalMinimumIsLegal() {
            // output.efficiency 的 [0.01, 4.0] 是**合并后最终值**的范围；
            // 0.005 是 MULTIPLY 的增量（×1.005），不是候选最终值，不能按该范围拒绝。
            NodeEffect e = new NodeEffect(FactorRegistry.OUTPUT_EFFICIENCY,
                    "multiply", 0.005);
            var v = e.validate();
            assertTrue(v.ok(),
                    "0.005 是倍率增量，不是最终值，不能按最终范围 [0.01,4.0] 拒绝；实际: "
                            + v.message());
            assertEquals(MergeRule.MULTIPLY, v.rule());

            FactorContribution c = e.toContribution(1, "e2m_b_02", v);
            assertNotNull(c, "合法贡献不能被静默丢弃");
            assertEquals(0.005, c.value(), 1.0E-12D,
                    "贡献必须保留原始倍率 0.005，不能被夹成最终下限 0.01");

            FactorMerger.Result merged = FactorMerger.merge(List.of(c), false);
            assertEquals(1.005D, merged.get(FactorRegistry.OUTPUT_EFFICIENCY), 1.0E-12D,
                    "默认 η=1.0 × (1 + 0.005) = 1.005；最终范围夹取不应改变该值");
        }
    }

    // =====================================================================================
    // 2. 等级展开
    // =====================================================================================

    @Nested
    @DisplayName("2. 按等级的展开语义")
    class Expansion {

        @Test
        @DisplayName("ADD 已购买：只贡献一份（Phase 3 起不按等级放大）")
        void addScales() {
            NodeEffect e = new NodeEffect(MULT_BONUS, "add", 0.5);
            var v = e.validate();
            FactorContribution c = e.toContribution(2, "voidcore:output", v);
            assertNotNull(c);
            assertEquals(0.5, c.value(), 1.0E-12D,
                    "一次性购买只贡献 0.5。旧语义 0.5 × 2 = 1.0 已退役");
            assertEquals("upgrade:voidcore:output", c.sourceId(),
                    "sourceId 应带节点头，诊断时能追溯来源");
        }

        @Test
        @DisplayName("MULTIPLY 已购买：只贡献一份（幂次语义已退役）")
        void multiplyPowers() {
            // ⚠ 用常量而不是硬编码字符串：2026-11-29 把 voidcore:output.base
            // 改名为 voidcore:output.max_void_energy 时，这里原本写死的旧 id
            // 会让 validate() 返回 UNKNOWN_FACTOR，测试静默变成在测「未知因子」这条路径
            // 而不是「MULTIPLY 按等级取幂」。用常量后改名自动跟随。
            NodeEffect e = new NodeEffect(
                    dev.voidcore.modifier.FactorRegistry.OUTPUT_MAX_VOID_ENERGY, "multiply", 1.5);
            var v = e.validate();
            FactorContribution c = e.toContribution(2, "voidcore:output", v);
            assertNotNull(c);
            assertEquals(1.5, c.value(), 1.0E-12D,
                    "一次性购买只贡献 1.5。旧语义 1.5^2 = 2.25 已退役");
        }

        @Test
        @DisplayName("MIN 多级：不乘等级")
        void minIgnoresLevel() {
            NodeEffect e = new NodeEffect(CAP_LIMIT, "min", 0.8);
            var v = e.validate();
            FactorContribution c1 = e.toContribution(1, "n", v);
            FactorContribution c3 = e.toContribution(3, "n", v);
            assertNotNull(c1);
            assertNotNull(c3);
            assertEquals(0.8, c1.value(), 1.0E-12D);
            assertEquals(0.8, c3.value(), 1.0E-12D, "约束不随等级放松");
        }

        @Test
        @DisplayName("0 级不产生贡献")
        void zeroLevelNoContribution() {
            NodeEffect e = new NodeEffect(THROUGHPUT, "add", 1.0);
            var v = e.validate();
            assertNull(e.toContribution(0, "n", v));
        }

        @Test
        @DisplayName("校验失败时不产生贡献（非法效果绝不允许生效）")
        void invalidEffectNoContribution() {
            NodeEffect e = NodeEffect.of("voidcore:no_such_factor", 1.0);
            var v = e.validate();
            assertNull(e.toContribution(2, "n", v));
        }
    }

    // =====================================================================================
    // 3. 多效果整节点隔离
    // =====================================================================================

    @Nested
    @DisplayName("3. 多效果：一个非法则整节点隔离")
    class MultipleEffects {

        @Test
        @DisplayName("一个合法 + 一个非法 → 至少一条 fatal，调用方应隔离整个节点")
        void oneBadMakesNodeIsolated() {
            List<NodeEffect> effects = List.of(
                    new NodeEffect(THROUGHPUT, "add", 1.0),          // 合法
                    NodeEffect.of("voidcore:no_such_factor", 2.0));  // 非法

            boolean anyFatal = effects.stream()
                    .map(NodeEffect::validate)
                    .anyMatch(v -> !v.ok() && v.fatal());
            assertTrue(anyFatal, "含一个非法效果时，整节点应被判定为隔离");
        }

        @Test
        @DisplayName("全合法 → 没有 fatal")
        void allGoodNoFatal() {
            List<NodeEffect> effects = List.of(
                    new NodeEffect(THROUGHPUT, "add", 1.0),
                    new NodeEffect(MULT_BONUS, "add", 0.5));
            boolean anyFatal = effects.stream()
                    .map(NodeEffect::validate)
                    .anyMatch(v -> !v.ok() && v.fatal());
            assertFalse(anyFatal);
        }

        @Test
        @DisplayName("只有越界（非 fatal）→ 不应隔离，只警告")
        void onlyWarningsDoNotIsolate() {
            List<NodeEffect> effects = List.of(
                    new NodeEffect(CAP_LIMIT, "min", 5.0));  // 越界但非 fatal
            boolean anyFatal = effects.stream()
                    .map(NodeEffect::validate)
                    .anyMatch(v -> !v.ok() && v.fatal());
            assertFalse(anyFatal, "越界只是警告，不该隔离节点");
        }
    }

    // =====================================================================================
    // 4. 向后兼容
    // =====================================================================================

    @Nested
    @DisplayName("4. 向后兼容")
    class BackwardCompat {

        @Test
        @DisplayName("空效果列表是合法的（旧 JSON / 纯拓扑节点）")
        void emptyEffectsValid() {
            // root 这类节点本来就没有效果
            List<NodeEffect> effects = List.of();
            assertTrue(effects.isEmpty());
            // 没有任何校验失败
            boolean anyIssue = effects.stream()
                    .map(NodeEffect::validate)
                    .anyMatch(v -> !v.ok());
            assertFalse(anyIssue);
        }

        @Test
        @DisplayName("升级节点的 16 参构造器给出空 effects（旧调用点无需改动）")
        void legacyConstructorGivesEmptyEffects() {
            dev.voidcore.upgrade.UpgradeNode node = new dev.voidcore.upgrade.UpgradeNode(
                    "test", 1,
                    dev.voidcore.upgrade.UpgradeNode.Kind.SYSTEM,
                    dev.voidcore.upgrade.UpgradeNode.Role.BRANCH,
                    dev.voidcore.upgrade.UpgradeNode.Pacing.MINOR_UNLOCK,
                    List.of(), List.of(), List.of(), List.of(),
                    List.of(), 1, true, 1, null, "note", "builtin");
            assertNotNull(node.effects());
            assertTrue(node.effects().isEmpty(),
                    "旧构造器必须给出空列表，等价于「旧 JSON 没有 effects 字段」");
        }
    }
}
