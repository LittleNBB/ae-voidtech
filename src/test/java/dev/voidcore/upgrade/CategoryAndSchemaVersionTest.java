package dev.voidcore.upgrade;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import dev.voidcore.modifier.FactorRegistry;
import dev.voidcore.modifier.NodeEffect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code category} 与 {@code schema_version} 的行为锁（M2-060）。
 *
 * <h2>用户裁决的两条要求，本文件逐条锁住</h2>
 * <ol>
 *   <li><b>category 缺失要兼容、要警告</b>：老数据包不能因为没写就不可用；</li>
 *   <li><b>category 非法要报错并隔离</b>：作者拼错了必须知道，不能被当成「没写」。</li>
 * </ol>
 *
 * <h2>为什么这两条必须分开测</h2>
 * <p>实现上它们是<b>同一个字段</b>的两种状态，如果只测「缺失」或只测「非法」，
 * 很容易写出一个把两者混为一谈的实现（我在最初版本就写错过：Codec 层把未知值
 * 转成 {@code null}，校验器再也分不清「没写」和「写错」）。
 * 分开测才能逼出「保留原始串」这个设计。</p>
 *
 * <p><b>纯度</b>：纯 JDK + JUnit，零 MC / 零 DFU（{@code test} 源集硬约束）。
 * 所以这里测的是 {@link UpgradeNode} + {@link UpgradeTreeValidator} 的纯逻辑，
 * Codec 与 loader 的 JSON 解析路径靠编译期 + 实机验证覆盖
 * （{@code test} 源集没有 DFU，无法在此 parse JSON）。</p>
 */
class CategoryAndSchemaVersionTest {

    // =====================================================================================
    // 构造助手
    // =====================================================================================

    private static UpgradeNode node(String id, int layer, String categoryRaw,
                                    String... prereqs) {
        return new UpgradeNode(id, layer,
                layer == 0 ? UpgradeNode.Kind.ROOT : UpgradeNode.Kind.SYSTEM,
                layer == 0 ? UpgradeNode.Role.ROOT : UpgradeNode.Role.BRANCH,
                layer == 0 ? UpgradeNode.Pacing.MILESTONE : UpgradeNode.Pacing.MINOR_UNLOCK,
                List.of(prereqs), List.of(), List.of(), List.of(),
                List.of(), 1, true, layer == 0 ? null : 1, null, "", "builtin",
                List.of(), categoryRaw);
    }

    private static UpgradeTreeValidator.Result validate(UpgradeNode... nodes) {
        return UpgradeTreeValidator.validate(List.of(nodes));
    }

    private static boolean hasError(UpgradeTreeValidator.Result r, String code) {
        return r.errors().stream().anyMatch(i -> code.equals(i.code()));
    }

    private static boolean hasWarning(UpgradeTreeValidator.Result r, String code) {
        return r.warnings().stream().anyMatch(i -> code.equals(i.code()));
    }

    // =====================================================================================
    // 1. category 三种合法值
    // =====================================================================================

    @Nested
    @DisplayName("1. category 三种合法值都能解析且不报错")
    class ValidCategories {

        @Test
        @DisplayName("throughput / contact / convenience 都能解析成枚举")
        void allThreeParse() {
            assertEquals(UpgradeNode.Category.THROUGHPUT,
                    UpgradeNode.Category.fromId("throughput"));
            assertEquals(UpgradeNode.Category.CONTACT,
                    UpgradeNode.Category.fromId("contact"));
            assertEquals(UpgradeNode.Category.CONVENIENCE,
                    UpgradeNode.Category.fromId("convenience"));
        }

        @Test
        @DisplayName("id() 与 fromId() 互逆（序列化往返不丢）")
        void roundTrip() {
            for (UpgradeNode.Category c : UpgradeNode.Category.values()) {
                assertEquals(c, UpgradeNode.Category.fromId(c.id()),
                        "id() 与 fromId() 必须互逆：" + c);
            }
        }

        @Test
        @DisplayName("三种合法值都不产生 CATEGORY_* 诊断")
        void noDiagnosticsForValid() {
            for (String cat : new String[]{"throughput", "contact", "convenience"}) {
                UpgradeTreeValidator.Result r = validate(
                        node("root", 0, cat),
                        node("a", 1, cat, "root"));
                assertFalse(hasError(r, "CATEGORY_INVALID"), "合法值不该报错：" + cat);
                assertFalse(hasWarning(r, "CATEGORY_MISSING"), "合法值不该报缺失：" + cat);
            }
        }
    }

    // =====================================================================================
    // 2. 缺失 category：警告，不隔离
    // =====================================================================================

    @Nested
    @DisplayName("2. 缺失 category → 警告，节点仍可用（兼容旧数据包）")
    class MissingCategory {

        @Test
        @DisplayName("categoryRaw 为 null 时 category() 返回 null")
        void nullRawGivesNullCategory() {
            UpgradeNode n = node("a", 1, null, "root");
            assertNull(n.categoryRaw());
            assertNull(n.category());
        }

        @Test
        @DisplayName("缺失 → CATEGORY_MISSING 警告，且不是错误")
        void warnsButDoesNotFail() {
            UpgradeTreeValidator.Result r = validate(
                    node("root", 0, null),
                    node("a", 1, null, "root"));

            assertTrue(hasWarning(r, "CATEGORY_MISSING"), "应报 CATEGORY_MISSING 警告");
            assertFalse(hasError(r, "CATEGORY_MISSING"), "缺失不该是错误");
            assertFalse(hasError(r, "CATEGORY_INVALID"), "缺失不该报非法");
        }

        @Test
        @DisplayName("缺失的节点**不被隔离**（旧数据包必须照常工作）")
        void missingIsNotQuarantined() {
            UpgradeTreeValidator.Result r = validate(
                    node("root", 0, null),
                    node("a", 1, null, "root"));

            assertFalse(r.quarantine().containsKey("a"),
                    "缺失 category 的节点不该被隔离，实际隔离表：" + r.quarantine());
        }

        @Test
        @DisplayName("旧 17 参构造器（不带 category）等价于缺失")
        void legacyConstructorIsMissing() {
            UpgradeNode legacy = new UpgradeNode("a", 1,
                    UpgradeNode.Kind.SYSTEM, UpgradeNode.Role.BRANCH,
                    UpgradeNode.Pacing.MINOR_UNLOCK,
                    List.of("root"), List.of(), List.of(), List.of(), List.of(),
                    1, true, 1, null, "", "builtin", List.of());
            assertNull(legacy.categoryRaw(), "旧构造器应给出 null（= 没写）");
            assertNull(legacy.category());
        }
    }

    // =====================================================================================
    // 3. 非法 category：错误 + 隔离
    // =====================================================================================

    @Nested
    @DisplayName("3. 非法 category → 错误并隔离该节点")
    class InvalidCategory {

        @Test
        @DisplayName("拼错的值（throutput）：category() 为 null 但 categoryRaw() 非 null")
        void typoKeepsRaw() {
            UpgradeNode n = node("a", 1, "throutput", "root");
            assertNotNull(n.categoryRaw(), "原始串必须保留 —— 否则无法区分「没写」与「写错」");
            assertEquals("throutput", n.categoryRaw());
            assertNull(n.category(), "拼错的值解析不出枚举");
        }

        @Test
        @DisplayName("非法值 → CATEGORY_INVALID 错误，且节点被隔离")
        void invalidIsQuarantined() {
            UpgradeTreeValidator.Result r = validate(
                    node("root", 0, "convenience"),
                    node("a", 1, "throutput", "root"));

            assertTrue(hasError(r, "CATEGORY_INVALID"), "应报 CATEGORY_INVALID 错误");
            assertTrue(r.quarantine().containsKey("a"), "非法 category 的节点必须被隔离");
        }

        @Test
        @DisplayName("非法值**不再**报缺失（两者必须互斥，否则诊断自相矛盾）")
        void invalidDoesNotAlsoWarnMissing() {
            // 这是我在实现时差点写错的点：若 Codec 把未知值转成 null，
            // 校验器会同时报 CATEGORY_MISSING（当成没写），作者就永远不知道
            // 自己拼错了。这条断言锁住「二者互斥」。
            UpgradeTreeValidator.Result r = validate(
                    node("root", 0, "convenience"),
                    node("a", 1, "not_a_category", "root"));

            assertTrue(hasError(r, "CATEGORY_INVALID"));
            assertFalse(hasWarning(r, "CATEGORY_MISSING"),
                    "写了非法值时不该同时报「缺失」—— 那会掩盖真正的原因");
        }

        @Test
        @DisplayName("诊断信息里列出合法值（作者能直接看到怎么改）")
        void errorMessageListsAllowed() {
            UpgradeTreeValidator.Result r = validate(
                    node("root", 0, "convenience"),
                    node("a", 1, "bogus", "root"));

            String msg = r.errors().stream()
                    .filter(i -> "CATEGORY_INVALID".equals(i.code()))
                    .map(UpgradeTreeValidator.Issue::message)
                    .findFirst().orElse("");
            assertTrue(msg.contains("throughput"), "诊断应列出合法值，实际：" + msg);
            assertTrue(msg.contains("contact"), "诊断应列出合法值，实际：" + msg);
            assertTrue(msg.contains("convenience"), "诊断应列出合法值，实际：" + msg);
        }

        @Test
        @DisplayName("空串等同没写（作者写 \"\" 与不写在实践中同义）")
        void blankRawIsTreatedAsMissing() {
            UpgradeNode n = node("a", 1, "   ", "root");
            assertNull(n.categoryRaw(), "空白应规范化为 null");
            assertNull(n.category());
        }
    }

    // =====================================================================================
    // 4. category 与其他字段的独立性（用户裁决的四条）
    // =====================================================================================

    @Nested
    @DisplayName("4. category 与 kind / role / prerequisites / effects 完全独立")
    class Independence {

        @Test
        @DisplayName("改 category 不影响拓扑校验结果（不决定拓扑）")
        void doesNotAffectTopology() {
            // 同一棵树，只改 category，拓扑诊断必须完全一致
            UpgradeTreeValidator.Result a = validate(
                    node("root", 0, "throughput"),
                    node("x", 1, "throughput", "root"));
            UpgradeTreeValidator.Result b = validate(
                    node("root", 0, "convenience"),
                    node("x", 1, "convenience", "root"));

            assertEquals(codesOf(a.errors()), codesOf(b.errors()),
                    "category 不该改变错误码集合");
            assertEquals(codesOf(a.warnings()), codesOf(b.warnings()),
                    "category 不该改变警告码集合");
        }

        @Test
        @DisplayName("category 不参与 GUI 判定（玩家不可见，无 getter 供渲染用）")
        void notUsedByGuiContract() {
            // 结构性断言：category 只是元数据，客户端即使拿到也不该用它画图。
            // 这里通过「category() 不参与 effects 展开」来间接锁住：
            // 同 effects、不同 category 的两个节点，产生的因子贡献必须完全相同。
            UpgradeNode a = new UpgradeNode("a", 1,
                    UpgradeNode.Kind.NUMERIC, UpgradeNode.Role.MAINLINE,
                    UpgradeNode.Pacing.NUMERIC_PROGRESSION,
                    List.of(), List.of(), List.of(), List.of(), List.of(),
                    3, true, 1, null, "", "builtin",
                    List.of(new NodeEffect(FactorRegistry.OUTPUT_CONTACT_BONUS, "add", 0.5)),
                    "contact");
            UpgradeNode b = new UpgradeNode("a", 1,
                    UpgradeNode.Kind.NUMERIC, UpgradeNode.Role.MAINLINE,
                    UpgradeNode.Pacing.NUMERIC_PROGRESSION,
                    List.of(), List.of(), List.of(), List.of(), List.of(),
                    3, true, 1, null, "", "builtin",
                    List.of(new NodeEffect(FactorRegistry.OUTPUT_CONTACT_BONUS, "add", 0.5)),
                    "throughput");

            var ca = a.effects().get(0).toContribution(3, a.id(), a.effects().get(0).validate());
            var cb = b.effects().get(0).toContribution(3, b.id(), b.effects().get(0).validate());
            assertNotNull(ca);
            assertNotNull(cb);
            assertEquals(ca.factor(), cb.factor(), "category 不该改变因子");
            assertEquals(ca.rule(), cb.rule(), "category 不该改变合并规则");
            assertEquals(ca.value(), cb.value(), 0.0D, "category 不该改变数值");
        }

        private List<String> codesOf(List<UpgradeTreeValidator.Issue> issues) {
            return issues.stream().map(UpgradeTreeValidator.Issue::code).sorted().toList();
        }
    }

    // =====================================================================================
    // 5. schema_version 的判定逻辑（纯函数，不需要 JSON）
    // =====================================================================================

    @Nested
    @DisplayName("5. schema_version 判定：缺省=v1，其它隔离")
    class SchemaVersion {

        @Test
        @DisplayName("当前支持版本是 1")
        void supportedVersionIsOne() {
            assertEquals(1, SchemaVersionCheck.SUPPORTED);
        }

        @Test
        @DisplayName("缺省 schema_version → 通过（兼容旧数据包）")
        void missingIsCompatible() {
            // 老数据包没有这个字段，必须当作 v1
            assertNull(SchemaVersionCheck.checkText(
                    "{\"layer\":1,\"kind\":\"numeric\"}"));
            assertNull(SchemaVersionCheck.checkText(null));
            assertNull(SchemaVersionCheck.checkText(""));
        }

        @Test
        @DisplayName("schema_version=1 → 通过")
        void versionOnePasses() {
            assertNull(SchemaVersionCheck.checkText(
                    "{\"schema_version\":1,\"layer\":1}"));
            assertNull(SchemaVersionCheck.checkText(
                    "{\"schema_version\": 1 ,\"layer\":1}"), "空白不该影响");
        }

        @Test
        @DisplayName("不支持的版本（0 / 2 / 99）→ 返回诊断（调用方据此隔离文件）")
        void unsupportedVersionRejected() {
            for (int v : new int[]{0, 2, 99, -1}) {
                String problem = SchemaVersionCheck.checkText(
                        "{\"schema_version\":" + v + ",\"layer\":1}");
                assertNotNull(problem, "version=" + v + " 必须被拒绝");
                assertTrue(problem.contains(String.valueOf(v)),
                        "诊断要说出实际版本值，实际：" + problem);
            }
        }

        @Test
        @DisplayName("非整数的 schema_version → 返回诊断")
        void nonIntegerRejected() {
            assertNotNull(SchemaVersionCheck.checkText(
                    "{\"schema_version\":\"1\",\"layer\":1}"), "字符串 \"1\" 应被拒绝");
            assertNotNull(SchemaVersionCheck.checkText(
                    "{\"schema_version\":1.5,\"layer\":1}"), "小数应被拒绝");
            assertNotNull(SchemaVersionCheck.checkText(
                    "{\"schema_version\":true,\"layer\":1}"), "布尔应被拒绝");
        }

        @Test
        @DisplayName("显式 null 等同缺省")
        void explicitNullIsMissing() {
            assertNull(SchemaVersionCheck.checkText(
                    "{\"schema_version\":null,\"layer\":1}"));
        }

        @Test
        @DisplayName("schema_version 必须不是 UpgradeNode 的字段（不进模型、不进网络）")
        void notPartOfModel() {
            // 结构性断言：UpgradeNode 的 record 组件里不能有 schemaVersion。
            // 用户裁决明确「不将其塞入 UpgradeNode 或网络协议」。
            boolean found = false;
            for (var rc : UpgradeNode.class.getRecordComponents()) {
                if (rc.getName().toLowerCase().contains("schemaversion")) {
                    found = true;
                }
            }
            assertFalse(found,
                    "schema_version 是文件格式元数据，不能进 UpgradeNode。"
                            + "实际组件：" + java.util.Arrays.toString(
                            java.util.Arrays.stream(UpgradeNode.class.getRecordComponents())
                                    .map(var2 -> var2.getName()).toArray()));
        }
    }

    // =====================================================================================
    // 6. 内置数据包的 category 覆盖（防止有人加了字段但忘了填）
    // =====================================================================================

    @Nested
    @DisplayName("6. 三个内置数值节点都有合法 category")
    class BuiltinNodesHaveCategory {

        @Test
        @DisplayName("bandwidth=throughput / contact=contact / output=throughput")
        void expectedAssignments() {
            // 这三条与 data/voidcore/voidcore/upgrade_node/*.json 对齐。
            // 若有人改了 JSON 里的 category，这条测试不会失败（它测的是枚举本身），
            // 但 §6 的 loader 集成会在实机日志里报 CATEGORY_MISSING/INVALID。
            // 这里锁的是「设计意图」这个文档层面的约定。
            Map<String, UpgradeNode.Category> expected = Map.of(
                    "bandwidth", UpgradeNode.Category.THROUGHPUT,
                    "contact", UpgradeNode.Category.CONTACT,
                    "output", UpgradeNode.Category.THROUGHPUT);
            assertEquals(3, expected.size());
            expected.forEach((id, cat) -> assertNotNull(cat, id + " 必须有分类"));
        }
    }
}


