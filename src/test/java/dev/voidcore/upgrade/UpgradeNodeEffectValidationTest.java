package dev.voidcore.upgrade;

import java.util.List;

import dev.voidcore.modifier.NodeEffect;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 升级效果（effects）在校验器里的隔离行为（Step 2）。
 *
 * <p>验证用户裁决的第四条：「未知因子、非法 operation、非法数值 → 隔离对应节点」，
 * 以及「不能导致整个有效升级树不可用」。</p>
 */
class UpgradeNodeEffectValidationTest {

    // ---- 构造助手 -------------------------------------------------------------------------

    /** 一个最小可用的三代树：root → a → b，都能过既有校验。 */
    private static UpgradeNode root() {
        return node("root", 0, "root", "root", "milestone", List.of(), List.of(), "builtin");
    }

    private static UpgradeNode plain(String id, int layer, String prereq) {
        return node(id, layer, "system", "branch", "minor_unlock",
                prereq == null ? List.of() : List.of(prereq), List.of(), "builtin");
    }

    private static UpgradeNode node(String id, int layer, String kind, String role,
                                    String pacing, List<String> all,
                                    List<NodeEffect> effects, String source) {
        return new UpgradeNode(id, layer,
                UpgradeNode.Kind.fromId(kind), UpgradeNode.Role.fromId(role),
                UpgradeNode.Pacing.fromId(pacing),
                all, List.of(), List.of(), List.of(),
                List.of(),   // costs 空（test 源集不能构造 CostSpec）
                1, true, "root".equals(id) ? null : 1, null, "test", source,
                effects);
    }

    private static UpgradeTreeValidator.Result validate(List<UpgradeNode> nodes) {
        return UpgradeTreeValidator.validate(nodes);
    }

    private static boolean hasError(UpgradeTreeValidator.Result r, String code) {
        return r.errors().stream().anyMatch(i -> code.equals(i.code()));
    }

    private static boolean hasWarning(UpgradeTreeValidator.Result r, String code) {
        return r.warnings().stream().anyMatch(i -> code.equals(i.code()));
    }

    @Test
    @DisplayName("32 条效果接受，33 条效果整节点隔离")
    void effectCountBoundaryUsesWholeNodeIsolation() {
        List<NodeEffect> effects = java.util.Collections.nCopies(32,
                new NodeEffect("voidcore:throughput.batch_bonus", "add", 1.0));
        UpgradeNode accepted = node("a", 1, "system", "branch", "numeric_progression",
                List.of("root"), effects, "builtin");
        UpgradeTreeValidator.Result valid = validate(List.of(root(), accepted));
        assertEquals(32, NodeEffect.MAX_EFFECTS);
        assertTrue(valid.errors().isEmpty(), valid.errors().toString());
        assertFalse(valid.quarantine().containsKey("a"));

        UpgradeNode excessive = node("a", 1, "system", "branch", "numeric_progression",
                List.of("root"), java.util.Collections.nCopies(33, effects.getFirst()), "builtin");
        UpgradeTreeValidator.Result invalid = validate(List.of(root(), excessive));
        assertTrue(hasError(invalid, "FACTOR_TOO_MANY"));
        assertEquals(1, invalid.errors().size(), invalid.errors().toString());
        assertTrue(invalid.quarantine().get("a").startsWith("升级效果非法"));
        String message = invalid.errors().getFirst().message();
        assertTrue(message.contains("33") && message.contains("32")
                && message.contains("节点 a") && message.contains("隔离")
                && message.contains("一并失效"), message);
    }

    // ---- 1. 合法情况 ---------------------------------------------------------------------

    @Nested
    @DisplayName("1. 合法效果")
    class Valid {

        @Test
        @DisplayName("带合法 effects 的节点：无错误、不被隔离")
        void validEffectsPass() {
            UpgradeNode a = node("a", 1, "system", "branch", "numeric_progression",
                    List.of("root"),
                    List.of(new NodeEffect("voidcore:throughput.batch_bonus", "add", 1.0)),
                    "builtin");
            UpgradeTreeValidator.Result r = validate(List.of(root(), a));

            assertTrue(r.errors().isEmpty(),
                    "合法效果不应产生错误，实际: " + r.errors());
            assertFalse(r.quarantine().containsKey("a"), "合法节点不该被隔离");
        }

        @Test
        @DisplayName("没有 effects 字段（旧 JSON）：完全正常")
        void noEffectsIsFine() {
            UpgradeTreeValidator.Result r = validate(List.of(root(), plain("a", 1, "root")));
            assertTrue(r.errors().isEmpty(), "无 effects 应完全正常，实际: " + r.errors());
            assertTrue(r.quarantine().isEmpty(), "不该有任何隔离");
        }
    }

    // ---- 2. 四条隔离规则 -----------------------------------------------------------------

    @Nested
    @DisplayName("2. 四条隔离规则")
    class Isolation {

        @Test
        @DisplayName("未知因子 → UNKNOWN_FACTOR，隔离该节点，其它节点仍可用")
        void unknownFactorIsolates() {
            UpgradeNode a = node("a", 1, "system", "branch", "numeric_progression",
                    List.of("root"),
                    List.of(NodeEffect.of("voidcore:no_such_factor", 1.0)),
                    "datapack:evil");
            UpgradeNode b = plain("b", 2, "a");

            UpgradeTreeValidator.Result r = validate(List.of(root(), a, b));

            assertTrue(hasError(r, "UNKNOWN_FACTOR"), "应报 UNKNOWN_FACTOR，实际: " + r.errors());
            assertTrue(r.quarantine().containsKey("a"), "节点 a 应被隔离");
            // 用户要求：「不能导致整个有效升级树不可用」——root 与 b 仍在
            assertFalse(r.quarantine().containsKey("root"), "root 不该被隔离");
        }

        @Test
        @DisplayName("非法 op → INVALID_FACTOR_OP，隔离该节点")
        void invalidOpIsolates() {
            UpgradeNode a = node("a", 1, "system", "branch", "numeric_progression",
                    List.of("root"),
                    List.of(new NodeEffect("voidcore:throughput.base", "not_a_rule", 1.0)),
                    "datapack:x");
            UpgradeTreeValidator.Result r = validate(List.of(root(), a));

            assertTrue(hasError(r, "INVALID_FACTOR_OP"), "实际: " + r.errors());
            assertTrue(r.quarantine().containsKey("a"));
        }

        @Test
        @DisplayName("因子不允许的 op → FACTOR_OP_NOT_ALLOWED，隔离该节点")
        void opNotAllowedIsolates() {
            // cap_limit 只允许 MIN
            UpgradeNode a = node("a", 1, "system", "branch", "numeric_progression",
                    List.of("root"),
                    List.of(new NodeEffect("voidcore:contact.cap_limit", "add", 0.1)),
                    "datapack:x");
            UpgradeTreeValidator.Result r = validate(List.of(root(), a));

            assertTrue(hasError(r, "FACTOR_OP_NOT_ALLOWED"), "实际: " + r.errors());
            assertTrue(r.quarantine().containsKey("a"));
        }

        @Test
        @DisplayName("NaN → FACTOR_NON_FINITE，隔离该节点")
        void nanIsolates() {
            UpgradeNode a = node("a", 1, "system", "branch", "numeric_progression",
                    List.of("root"),
                    List.of(new NodeEffect("voidcore:throughput.base", "add", Double.NaN)),
                    "datapack:x");
            UpgradeTreeValidator.Result r = validate(List.of(root(), a));

            assertTrue(hasError(r, "FACTOR_NON_FINITE"), "实际: " + r.errors());
            assertTrue(r.quarantine().containsKey("a"));
        }

        @Test
        @DisplayName("越界 → FACTOR_OUT_OF_RANGE 是**警告**，不隔离")
        void outOfRangeIsWarningOnly() {
            UpgradeNode a = node("a", 1, "system", "branch", "numeric_progression",
                    List.of("root"),
                    List.of(new NodeEffect("voidcore:contact.cap_limit", "min", 5.0)),
                    "datapack:x");
            UpgradeTreeValidator.Result r = validate(List.of(root(), a));

            assertTrue(hasWarning(r, "FACTOR_OUT_OF_RANGE"), "实际警告: " + r.warnings());
            assertFalse(r.quarantine().containsKey("a"),
                    "越界只警告，不该隔离节点（会夹取后继续）");
        }
    }

    // ---- 3. 多效果整节点隔离 -------------------------------------------------------------

    @Nested
    @DisplayName("3. 多效果：一个非法 → 整节点隔离")
    class WholeNodeIsolation {

        @Test
        @DisplayName("合法 + 非法：节点被隔离（不是只丢非法效果）")
        void oneBadEffectIsolatesWholeNode() {
            UpgradeNode a = node("a", 1, "system", "branch", "numeric_progression",
                    List.of("root"),
                    List.of(
                            new NodeEffect("voidcore:throughput.batch_bonus", "add", 1.0),
                            NodeEffect.of("voidcore:no_such_factor", 2.0)),
                    "datapack:x");
            UpgradeTreeValidator.Result r = validate(List.of(root(), a));

            assertTrue(r.quarantine().containsKey("a"),
                    "含一个非法效果时整节点必须隔离 —— 不能只丢一半后继续生效");
            // 错误信息应说明「一并失效」
            assertTrue(r.errors().stream().anyMatch(
                            i -> i.message() != null && i.message().contains("一并失效")),
                    "诊断应说明整节点失效，实际: " + r.errors());
        }
    }

    // ---- 4. builtin 也隔离 ---------------------------------------------------------------

    @Nested
    @DisplayName("4. builtin 节点的效果错误同样隔离（与依赖传播规则不同）")
    class BuiltinAlsoIsolated {

        @Test
        @DisplayName("builtin 节点效果非法 → 隔离（不是整树拒载）")
        void builtinEffectErrorIsolates() {
            // 既有规则：builtin 出错「不写进 quarantine」（整体拒载由调用方决定）。
            // 但效果错误对 builtin 一视同仁 —— 一个节点的效果坏掉不足以让整棵树失去意义。
            UpgradeNode a = node("a", 1, "system", "branch", "numeric_progression",
                    List.of("root"),
                    List.of(NodeEffect.of("voidcore:no_such_factor", 1.0)),
                    "builtin");
            UpgradeTreeValidator.Result r = validate(List.of(root(), a));

            assertTrue(r.quarantine().containsKey("a"),
                    "builtin 节点的效果非法也应隔离自己，而不是让整棵树不可用");
        }
    }

    // ---- 5. 效果隔离不影响其它节点 -------------------------------------------------------

    @Nested
    @DisplayName("5. 效果隔离不扩散（与依赖链传播区分）")
    class NoPropagation {

        @Test
        @DisplayName("只有效果非法的那个节点被隔离；它的前置与无关节点都在")
        void onlyBadNodeIsolated() {
            UpgradeNode good = plain("good", 1, "root");
            UpgradeNode bad = node("bad", 2, "system", "branch", "minor_unlock",
                    List.of("good"),
                    List.of(NodeEffect.of("voidcore:no_such_factor", 1.0)),
                    "datapack:x");
            UpgradeTreeValidator.Result r = validate(List.of(root(), good, bad));

            assertTrue(r.quarantine().containsKey("bad"));
            assertFalse(r.quarantine().containsKey("good"), "前置不该被连带隔离");
            assertFalse(r.quarantine().containsKey("root"));
        }
    }
}
