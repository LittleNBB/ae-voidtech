package dev.voidcore.upgrade;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 跨语言交叉验证：Java 规则引擎 vs Python 规则引擎。
 *
 * <p><b>为什么需要这个文件</b>：{@code tools/dag_rules.py} 是行为基准，
 * {@link UpgradeTreeValidator} 是它的 Java 移植。两份实现在某条规则上意见不同时，
 * <b>只有交叉验证能发现</b> —— 单侧测试只能证明「自己和自己一致」。</p>
 *
 * <p><b>怎么做到</b>：本文件内置与 {@code tools/crosscheck_validators.py}
 * <b>完全相同</b>的样例数据集（good + 5 个坏数据），断言两侧产出相同。
 * 修改任何一侧的样例时，必须同步改另一侧，否则本测试会失败。</p>
 *
 * <p>基准值来自 Python 侧的实际输出（2026-11-28 实测）：
 * <pre>
 *   good                 → errors=[] warnings=[] reachable=16 quarantine=[]
 *   downward             → 含 NOT_UPWARD
 *   cycle                → 含 CYCLE
 *   nofm_too_many        → 含 PREREQ_TOO_MANY
 *   era_below            → 含 ERA_BELOW_ENTRY
 *   enabled_dep_disabled → 含 ENABLED_DEPENDS_DISABLED
 * </pre>
 * </p>
 */
class CrosscheckParityTest {

    // ---- 与 tools/crosscheck_validators.py 的 build_sample() 逐条对应 ----------------

    private static UpgradeNode n(String id, int layer, String kind, String role, String pacing,
                                 List<String> all, List<String> any,
                                 List<UpgradeNode.PrereqGroup> groups,
                                 int maxLevel, boolean enabled, Integer era,
                                 String eraEntry, String note, String source) {
        return new UpgradeNode(id, layer,
                UpgradeNode.Kind.fromId(kind), UpgradeNode.Role.fromId(role),
                UpgradeNode.Pacing.fromId(pacing),
                all, any, groups, List.of(), List.of(), maxLevel, enabled, era, eraEntry, note, source);
    }

    private static UpgradeNode simple(String id, int layer, String... all) {
        return n(id, layer, "system", "branch", "minor_unlock",
                List.of(all), List.of(), List.of(), 1, true, 1, null, "x", "builtin");
    }

    private static UpgradeNode rootNode() {
        return n("root", 0, "root", "root", "milestone",
                List.of(), List.of(), List.of(), 1, true, null, null, "x", "builtin");
    }

    /** good 样例：与 Python build_sample() 一致，必须 0 错误 0 警告、可达 16。 */
    private static List<UpgradeNode> goodSample() {
        List<UpgradeNode> g = new ArrayList<>();
        g.add(rootNode());
        g.add(n("bandwidth", 1, "numeric", "mainline", "numeric_progression",
                List.of("root"), List.of(), List.of(), 3, true, 1, null, "x", "builtin"));
        g.add(n("contact", 1, "numeric", "mainline", "numeric_progression",
                List.of("root"), List.of(), List.of(), 3, true, 1, null, "x", "builtin"));
        g.add(n("ae_extract", 1, "system", "mainline", "major_mechanism",
                List.of("root"), List.of(), List.of(), 1, true, 1, null, "x", "builtin"));
        g.add(n("output", 2, "numeric", "mainline", "numeric_progression",
                List.of("bandwidth"), List.of(), List.of(), 3, true, 1, null, "x", "builtin"));
        g.add(n("fluid_input", 2, "system", "mainline", "minor_unlock",
                List.of("ae_extract"), List.of(), List.of(), 1, true, 1, null, "x", "builtin"));
        g.add(n("chemical_input", 4, "system", "mainline", "minor_unlock",
                List.of("fluid_input"), List.of(), List.of(), 1, true, 1, null, "x", "builtin"));
        g.add(n("nuclear_input", 5, "system", "leaf_reward", "minor_unlock",
                List.of("chemical_input"), List.of(), List.of(), 1, true, 1, null, "x", "builtin"));
        g.add(n("era2_entry", 7, "system", "junction", "milestone",
                List.of("bandwidth", "contact"), List.of("ae_extract", "output"),
                List.of(), 1, true, 2, "era2_entry", "x", "builtin"));
        g.add(n("idle", 2, "numeric", "branch", "numeric_progression",
                List.of("contact"), List.of(), List.of(), 2, false, 1, null, "样例", "builtin"));
        g.add(n("module", 8, "system", "branch", "minor_unlock",
                List.of("era2_entry"), List.of(), List.of(), 1, false, 2, null, "样例", "builtin"));
        g.add(n("ph_a", 3, "system", "branch", "minor_unlock",
                List.of("output"), List.of(), List.of(), 1, false, 1, null, "样例", "builtin"));
        g.add(n("ph_c", 4, "system", "sub_branch", "minor_unlock",
                List.of("ph_a"), List.of(), List.of(), 1, false, 1, null, "样例", "builtin"));
        g.add(n("ph_b", 4, "system", "branch", "minor_unlock",
                List.of("fluid_input"), List.of(), List.of(), 1, false, 1, null, "样例", "builtin"));
        g.add(n("ph_merge", 5, "system", "junction", "milestone",
                List.of("ph_b", "ph_c"), List.of(), List.of(), 1, false, 1, null, "样例", "builtin"));
        g.add(n("ph_d", 6, "system", "leaf_reward", "minor_unlock",
                List.of("ph_merge"), List.of(), List.of(), 1, false, 1, null, "样例", "builtin"));
        return g;
    }

    private static Set<String> allCodes(List<UpgradeNode> nodes) {
        UpgradeTreeValidator.Result r = UpgradeTreeValidator.validate(nodes);
        Set<String> out = new LinkedHashSet<>();
        r.errors().forEach(i -> out.add(i.code()));
        r.warnings().forEach(i -> out.add(i.code()));
        return out;
    }

    // ---- 断言 ------------------------------------------------------------------------------

    @Test
    @DisplayName("good 样例：两侧都应为 0 错误 0 警告、可达 16")
    void goodSampleParity() {
        UpgradeTreeValidator.Result r = UpgradeTreeValidator.validate(goodSample());
        assertEquals(List.of(), r.errors().stream().map(i -> i.code()).toList(),
                "good 样例不该有错误");
        // M2-060：category 是 **Java 侧独有的规则**（Python 基准 dag_rules.py 没有），
        // 所以这里只过滤掉 CATEGORY_MISSING 再断言其余为零 —— 而不是给样例补 category。
        //
        // 为什么不过滤「排掉所有警告」：那会让这条测试对**任何**新增警告都失去
        // 检测力。指定码过滤保留了「其它警告仍然为零」这个原有的守卫。
        //
        // 为什么不在样例里补 category：这个文件的样例必须与
        // tools/crosscheck_validators.py 的 build_sample() **逐条对应**，
        // 只加 Java 侧字段会让两侧数据不再同构。category 的行为由
        // CategoryAndSchemaVersionTest 专门覆盖。
        assertEquals(List.of(),
                r.warnings().stream().map(i -> i.code())
                        .filter(code -> !"CATEGORY_MISSING".equals(code))
                        .toList(),
                "good 样例不该有除 CATEGORY_MISSING 之外的警告");
        assertEquals(16, r.reachable().size(), "可达数应为 16（含禁用样例）");
        assertTrue(r.quarantine().isEmpty(), "good 样例不该有隔离");
    }

    @Test
    @DisplayName("downward：无环但向下，两侧都必须报 NOT_UPWARD")
    void downwardParity() {
        Set<String> c = allCodes(List.of(
                rootNode(),
                simple("a", 3, "root"),
                simple("b", 1, "a")));
        assertTrue(c.contains("NOT_UPWARD"), "实际 " + c);
        assertFalse(c.contains("CYCLE"), "无环不该报 CYCLE：实际 " + c);
    }

    @Test
    @DisplayName("cycle：两侧都必须报 CYCLE")
    void cycleParity() {
        Set<String> c = allCodes(List.of(
                rootNode(),
                simple("a", 1, "root", "c"),
                simple("b", 2, "a"),
                simple("c", 3, "b")));
        assertTrue(c.contains("CYCLE"), "实际 " + c);
    }

    @Test
    @DisplayName("nofm_too_many：两侧都必须报 PREREQ_TOO_MANY")
    void nofmParity() {
        Set<String> c = allCodes(List.of(
                rootNode(),
                simple("a", 1, "root"),
                simple("b", 1, "root"),
                n("target", 2, "system", "branch", "minor_unlock",
                        List.of(), List.of(),
                        List.of(new UpgradeNode.PrereqGroup(List.of("a", "b"), 3)),
                        1, true, 1, null, "x", "builtin")));
        assertTrue(c.contains("PREREQ_TOO_MANY"), "实际 " + c);
    }

    @Test
    @DisplayName("era_below：两侧都必须报 ERA_BELOW_ENTRY")
    void eraBelowParity() {
        Set<String> c = allCodes(List.of(
                rootNode(),
                simple("e1", 5, "root"),
                n("entry", 3, "system", "junction", "milestone",
                        List.of("e1"), List.of(), List.of(), 1, true, 2, "entry", "x", "builtin"),
                n("e2", 4, "system", "branch", "minor_unlock",
                        List.of("entry"), List.of(), List.of(), 1, true, 2, null, "x", "builtin")));
        assertTrue(c.contains("ERA_BELOW_ENTRY"), "实际 " + c);
    }

    @Test
    @DisplayName("enabled_dep_disabled：两侧都必须报 ENABLED_DEPENDS_DISABLED")
    void enabledDepDisabledParity() {
        Set<String> c = allCodes(List.of(
                rootNode(),
                n("ph", 1, "system", "branch", "minor_unlock",
                        List.of("root"), List.of(), List.of(), 1, false, 1, null, "样例", "builtin"),
                simple("real", 2, "ph")));
        assertTrue(c.contains("ENABLED_DEPENDS_DISABLED"), "实际 " + c);
    }

    @Test
    @DisplayName("拓扑统计与 Python 一致：6 分叉 / 1 纯 AND / 1 复合")
    void topologyStatsParity() {
        UpgradeTreeValidator.TopologyStats s =
                UpgradeTreeValidator.topologyStats(goodSample());
        assertEquals(6, s.forks().size(), "分岔点数：实际 " + s.forks().keySet());
        assertEquals(List.of("ph_merge"), s.pureAndMerges(), "纯 AND 汇合");
        assertEquals(List.of("era2_entry"), s.compositeMerges(), "复合汇合");
    }
}
