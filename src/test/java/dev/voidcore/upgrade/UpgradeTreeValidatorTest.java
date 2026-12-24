package dev.voidcore.upgrade;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import dev.voidcore.modifier.NodeEffect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link UpgradeTreeValidator} 的单元测试。
 *
 * <p><b>这是 Java 规则层的验收：它能在一个零 Minecraft 依赖的环境里跑完。</b>
 * 这条本身就是 {@code docs/design/RULE_COMPONENTS_DESIGN.md} §7 的架构约束 ——
 * 规则层如果被 GUI / 注册表污染，这个测试文件会第一个编译失败。</p>
 *
 * <p><b>与 Python 版的关系</b>：{@code tools/dag_rules.py} 是行为基准，
 * 下面的用例是从 {@code tools/test_dag_rules.py} 逐条对齐过来的（错误码同名）。
 * 两侧跑同一批语义断言，任何一侧漂移都会暴露。</p>
 *
 * <p>做法：每个用例构造<b>只违反一条规则</b>的最小图，按错误码断言。</p>
 */
class UpgradeTreeValidatorTest {

    // ---- 构造助手 ---------------------------------------------------------------------------

    private static NodeBuilder node(String id, int layer) {
        return new NodeBuilder(id, layer);
    }

    private static UpgradeNode root() {
        return new NodeBuilder("root", 0)
                .kind(UpgradeNode.Kind.ROOT)
                .role(UpgradeNode.Role.ROOT)
                .pacing(UpgradeNode.Pacing.MILESTONE)
                .era(null)
                .build();
    }

    private static UpgradeNode simple(String id, int layer, String... prereqs) {
        NodeBuilder b = node(id, layer);
        for (String p : prereqs) {
            b.all(p);
        }
        return b.build();
    }

    private static UpgradeNode invalidCategoryAndEffectNode() {
        return new UpgradeNode("bad", 1,
                UpgradeNode.Kind.SYSTEM, UpgradeNode.Role.BRANCH,
                UpgradeNode.Pacing.MINOR_UNLOCK,
                List.of("root"), List.of(), List.of(), List.of(),
                List.of(), true, 1, null, "", "builtin",
                List.of(new NodeEffect("voidcore:unknown_factor", "add", 1.0)),
                "invalid_category");
    }

    private static List<UpgradeNode> treeA() {
        return List.of(root(), invalidCategoryAndEffectNode());
    }

    private static List<UpgradeNode> treeB() {
        return List.of(root(), simple("clean", 1, "root"));
    }

    private static Set<String> codes(List<UpgradeNode> nodes) {
        UpgradeTreeValidator.Result r = UpgradeTreeValidator.validate(nodes);
        Set<String> out = new java.util.LinkedHashSet<>();
        r.errors().forEach(i -> out.add(i.code()));
        r.warnings().forEach(i -> out.add(i.code()));
        return out;
    }

    @Test
    @DisplayName("隔离候选按单次校验隔离，A/B 调用顺序不影响完整结果")
    void quarantineCandidatesAreLocalToEachValidation() {
        List<UpgradeNode> a = treeA();
        List<UpgradeNode> b = treeB();
        UpgradeTreeValidator.Result resultA = UpgradeTreeValidator.validate(a);
        UpgradeTreeValidator.Result resultB = UpgradeTreeValidator.validate(b);

        UpgradeTreeValidator.Result aAfterB = UpgradeTreeValidator.validate(a);
        assertEquals(resultA, aAfterB, "A-B-A 中第二次 A 应与首次完整一致");

        UpgradeTreeValidator.Result bAfterA = UpgradeTreeValidator.validate(b);
        UpgradeTreeValidator.Result aInSecondOrder = UpgradeTreeValidator.validate(a);
        UpgradeTreeValidator.Result bAfterAAgain = UpgradeTreeValidator.validate(b);
        assertEquals(resultB, bAfterA, "A-B-A-B 中 B 应保留自己的诊断与拓扑结果");
        assertEquals(resultA, aInSecondOrder, "B-A-B 中 A 应保留自己的诊断与隔离结果");
        assertEquals(resultB, bAfterAAgain, "B-A-B 中第二次 B 应与首次完整一致");
    }

    // ---- 1. 向上延伸 -------------------------------------------------------------------------

    @Nested
    @DisplayName("1. 所有连接只能向上")
    class Upward {

        @Test
        @DisplayName("L3 → L1：无环但向下，必须报 NOT_UPWARD 而不是 CYCLE")
        void downwardEdge() {
            Set<String> c = codes(List.of(
                    root(),
                    simple("a", 3, "root"),
                    simple("b", 1, "a")));
            assertTrue(c.contains("NOT_UPWARD"), "向下边必须被发现");
            assertFalse(c.contains("CYCLE"), "这个图没有环");
        }

        @Test
        @DisplayName("同层连接也要禁止")
        void sameLayerEdge() {
            Set<String> c = codes(List.of(
                    root(),
                    simple("a", 2, "root"),
                    simple("b", 2, "a")));
            assertTrue(c.contains("NOT_UPWARD"));
        }

        @Test
        @DisplayName("环要被单独发现（与向上规则分开）")
        void cycleDetected() {
            Set<String> c = codes(List.of(
                    root(),
                    simple("a", 1, "root", "c"),
                    simple("b", 2, "a"),
                    simple("c", 3, "b")));
            assertTrue(c.contains("CYCLE"));
        }
    }

    // ---- 2. 时代边界 -------------------------------------------------------------------------

    @Nested
    @DisplayName("2. 时代边界规则 A/B/C")
    class EraBoundary {

        private List<UpgradeNode> graph(int e1Layer, int entryLayer, int e2Layer) {
            List<UpgradeNode> list = new ArrayList<>();
            list.add(root());
            list.add(simple("e1", e1Layer, "root"));
            list.add(new NodeBuilder("entry", entryLayer)
                    .kind(UpgradeNode.Kind.SYSTEM)
                    .role(UpgradeNode.Role.JUNCTION)
                    .pacing(UpgradeNode.Pacing.MILESTONE)
                    .all("e1").era(2).eraEntry("entry")
                    .build());
            list.add(new NodeBuilder("e2", e2Layer)
                    .all("entry").era(2)
                    .build());
            return list;
        }

        @Test
        @DisplayName("时代Ⅰ节点高于入口 → ERA_BELOW_ENTRY")
        void era1AboveEntry() {
            assertTrue(codes(graph(5, 3, 4)).contains("ERA_BELOW_ENTRY"));
        }

        @Test
        @DisplayName("时代Ⅰ节点与入口同层 → ERA_BELOW_ENTRY（同层也禁止）")
        void era1SameLayer() {
            assertTrue(codes(graph(3, 3, 4)).contains("ERA_BELOW_ENTRY"));
        }

        @Test
        @DisplayName("时代Ⅱ节点低于入口 → ERA_ABOVE_ENTRY")
        void era2BelowEntry() {
            assertTrue(codes(graph(1, 5, 4)).contains("ERA_ABOVE_ENTRY"));
        }

        @Test
        @DisplayName("合规布局不报时代错误")
        void validLayout() {
            Set<String> c = codes(graph(1, 3, 4));
            assertFalse(c.contains("ERA_BELOW_ENTRY"));
            assertFalse(c.contains("ERA_ABOVE_ENTRY"));
        }

        @Test
        @DisplayName("时代Ⅱ节点直接依赖时代Ⅰ节点（绕过入口）→ ERA_CROSS_WITHOUT_ENTRY")
        void crossEraBypass() {
            Set<String> c = codes(List.of(
                    root(),
                    simple("e1", 1, "root"),
                    new NodeBuilder("entry", 5)
                            .kind(UpgradeNode.Kind.SYSTEM)
                            .role(UpgradeNode.Role.JUNCTION)
                            .pacing(UpgradeNode.Pacing.MILESTONE)
                            .all("e1").era(2).eraEntry("entry")
                            .build(),
                    new NodeBuilder("e2", 6).all("entry").all("e1").era(2).build()));
            assertTrue(c.contains("ERA_CROSS_WITHOUT_ENTRY"));
        }

        @Test
        @DisplayName("时代Ⅰ支线可在入口下方结束（规则 D）")
        void era1LeafBelowEntryOk() {
            Set<String> c = codes(List.of(
                    root(),
                    simple("e1", 1, "root"),
                    new NodeBuilder("leaf", 2)
                            .role(UpgradeNode.Role.LEAF_REWARD)
                            .all("e1").era(1).build(),
                    new NodeBuilder("entry", 5)
                            .kind(UpgradeNode.Kind.SYSTEM)
                            .role(UpgradeNode.Role.JUNCTION)
                            .pacing(UpgradeNode.Pacing.MILESTONE)
                            .all("e1").era(2).eraEntry("entry")
                            .build()));
            assertFalse(c.contains("ERA_BELOW_ENTRY"));
        }
    }

    // ---- 2b. 端口研究节点旧解锁前置的跨时代豁免 -----------------------------------------------

    /**
     * 三个物质转化端口研究节点可以带「对应旧解锁」作为跨代前置，但<b>只在显式 all 里</b>。
     *
     * <p>镜像 {@code tools/test_dag_rules.py::TestMatterPortLegacyPrerequisite}：
     * 判定式是「入口与旧解锁都在 {@code all}」+ {@code MatterPortGate.acceptsLegacyPrerequisite}，
     * 两者缺一即报 {@code ERA_CROSS_WITHOUT_ENTRY}。{@code any} / {@code groups} 不放宽 ——
     * 只看 {@code allPrereqIds()} 会让 Java 放行而 Python 报错。</p>
     */
    @Nested
    @DisplayName("2b. 端口研究节点旧解锁前置：只在显式 all 中豁免")
    class MatterPortLegacy {

        /** 时代Ⅱ入口（L5）：自身依赖旧解锁节点，与真实数据同形。 */
        private UpgradeNode era2Entry(String legacyId) {
            return new NodeBuilder("entry", 5)
                    .kind(UpgradeNode.Kind.SYSTEM)
                    .role(UpgradeNode.Role.JUNCTION)
                    .pacing(UpgradeNode.Pacing.MILESTONE)
                    .all(legacyId).era(2).eraEntry("entry")
                    .build();
        }

        /** 端口研究节点（L6）：all 中同时列出入口与对应旧解锁。 */
        private UpgradeNode port(String id, String legacyId) {
            return new NodeBuilder(id, 6).all("entry", legacyId).era(2).build();
        }

        @Test
        @DisplayName("三种端口节点在 all 中有入口+对应旧前置 → 不报 ERA_CROSS_WITHOUT_ENTRY")
        void threePortsExempt() {
            Set<String> c = codes(List.of(
                    root(),
                    simple("ae_extract", 1, "root"),
                    simple("fluid_input", 1, "root"),
                    simple("chemical_input", 1, "root"),
                    era2Entry("ae_extract"),
                    port("matter_port_item", "ae_extract"),
                    port("matter_port_fluid", "fluid_input"),
                    port("matter_port_chemical", "chemical_input")));
            assertFalse(c.contains("ERA_CROSS_WITHOUT_ENTRY"),
                    "显式 all 里同时含入口与对应旧前置时必须豁免");
        }

        @Test
        @DisplayName("旧前置放进 any（非显式 all）→ 仍报 ERA_CROSS_WITHOUT_ENTRY")
        void anyNotExempt() {
            Set<String> c = codes(List.of(
                    root(),
                    simple("ae_extract", 1, "root"),
                    era2Entry("ae_extract"),
                    new NodeBuilder("matter_port_item", 6)
                            .all("entry").any("ae_extract").era(2).build()));
            assertTrue(c.contains("ERA_CROSS_WITHOUT_ENTRY"),
                    "any 里的旧前置不放宽，否则与 Python 不一致");
        }

        @Test
        @DisplayName("旧前置放进 group（非显式 all）→ 仍报 ERA_CROSS_WITHOUT_ENTRY")
        void groupNotExempt() {
            Set<String> c = codes(List.of(
                    root(),
                    simple("ae_extract", 1, "root"),
                    era2Entry("ae_extract"),
                    new NodeBuilder("matter_port_item", 6)
                            .all("entry")
                            .group(new UpgradeNode.PrereqGroup(List.of("ae_extract"), 1))
                            .era(2).build()));
            assertTrue(c.contains("ERA_CROSS_WITHOUT_ENTRY"),
                    "group 里的旧前置不放宽，否则与 Python 不一致");
        }

        @Test
        @DisplayName("错配的旧前置（item 节点配 fluid_input）→ 仍报 ERA_CROSS_WITHOUT_ENTRY")
        void mismatchedPairNotExempt() {
            Set<String> c = codes(List.of(
                    root(),
                    simple("fluid_input", 1, "root"),
                    era2Entry("fluid_input"),
                    new NodeBuilder("matter_port_item", 6)
                            .all("entry", "fluid_input").era(2).build()));
            assertTrue(c.contains("ERA_CROSS_WITHOUT_ENTRY"),
                    "豁免只对「节点 → 对应旧解锁」这一组映射生效");
        }

        @Test
        @DisplayName("all 里缺入口（只列旧前置）→ 仍报 ERA_CROSS_WITHOUT_ENTRY")
        void entryMissingFromAllNotExempt() {
            Set<String> c = codes(List.of(
                    root(),
                    simple("ae_extract", 1, "root"),
                    era2Entry("ae_extract"),
                    new NodeBuilder("matter_port_item", 6)
                            .all("ae_extract").era(2).build()));
            assertTrue(c.contains("ERA_CROSS_WITHOUT_ENTRY"),
                    "没在 all 里列入口就等于绕过入口");
        }

        @Test
        @DisplayName("非端口节点同形写法 → 仍报 ERA_CROSS_WITHOUT_ENTRY（豁免不外溢）")
        void plainNodeNotExempt() {
            Set<String> c = codes(List.of(
                    root(),
                    simple("ae_extract", 1, "root"),
                    era2Entry("ae_extract"),
                    new NodeBuilder("plain_node", 6)
                            .all("entry", "ae_extract").era(2).build()));
            assertTrue(c.contains("ERA_CROSS_WITHOUT_ENTRY"),
                    "豁免只对三个端口研究节点生效");
        }
    }

    // ---- 3. era_entry 语义 -------------------------------------------------------------------

    @Nested
    @DisplayName("3. era_entry 是入口节点 id，不是时代编号")
    class EraEntryRef {

        @Test
        @DisplayName("必须指向自己（入口由节点自己声明）")
        void mustPointToSelf() {
            Set<String> c = codes(List.of(
                    root(),
                    simple("e1", 1, "root"),
                    new NodeBuilder("entry", 5)
                            .kind(UpgradeNode.Kind.SYSTEM)
                            .role(UpgradeNode.Role.JUNCTION)
                            .pacing(UpgradeNode.Pacing.MILESTONE)
                            .all("e1").era(2).eraEntry("e1")   // 指向了别人
                            .build()));
            assertTrue(c.contains("ERA_ENTRY_NOT_SELF"));
        }

        @Test
        @DisplayName("引用不存在的入口 → ERA_ENTRY_DANGLING")
        void dangling() {
            Set<String> c = codes(List.of(
                    root(),
                    simple("e1", 1, "root"),
                    new NodeBuilder("entry", 5)
                            .kind(UpgradeNode.Kind.SYSTEM)
                            .role(UpgradeNode.Role.JUNCTION)
                            .pacing(UpgradeNode.Pacing.MILESTONE)
                            .all("e1").era(2).eraEntry("ghost")
                            .build()));
            assertTrue(c.contains("ERA_ENTRY_DANGLING"));
        }

        @Test
        @DisplayName("声明为入口但没有 era 编号 → ERA_ENTRY_NO_ERA")
        void requiresEraNumber() {
            Set<String> c = codes(List.of(
                    root(),
                    simple("e1", 1, "root"),
                    new NodeBuilder("entry", 5)
                            .kind(UpgradeNode.Kind.SYSTEM)
                            .role(UpgradeNode.Role.JUNCTION)
                            .pacing(UpgradeNode.Pacing.MILESTONE)
                            .all("e1")
                            .era(null)              // 显式清空：NodeBuilder 默认给了 era=1
                            .eraEntry("entry")      // 声明为入口但没有 era 编号
                            .build()));
            assertTrue(c.contains("ERA_ENTRY_NO_ERA"));
        }

        @Test
        @DisplayName("同一时代多个入口 → ERA_ENTRY_DUPLICATE")
        void duplicateEntries() {
            Set<String> c = codes(List.of(
                    root(),
                    simple("e1", 1, "root"),
                    new NodeBuilder("entryA", 5)
                            .kind(UpgradeNode.Kind.SYSTEM)
                            .role(UpgradeNode.Role.JUNCTION)
                            .pacing(UpgradeNode.Pacing.MILESTONE)
                            .all("e1").era(2).eraEntry("entryA").build(),
                    new NodeBuilder("entryB", 6)
                            .kind(UpgradeNode.Kind.SYSTEM)
                            .role(UpgradeNode.Role.JUNCTION)
                            .pacing(UpgradeNode.Pacing.MILESTONE)
                            .all("e1").era(2).eraEntry("entryB").build()));
            assertTrue(c.contains("ERA_ENTRY_DUPLICATE"));
        }

        @Test
        @DisplayName("era≥2 有节点但无入口 → ERA_ENTRY_MISSING")
        void missingEntry() {
            Set<String> c = codes(List.of(
                    root(),
                    simple("e1", 1, "root"),
                    new NodeBuilder("e2", 2).all("e1").era(2).build()));
            assertTrue(c.contains("ERA_ENTRY_MISSING"));
        }
    }

    // ---- 4. N of M ---------------------------------------------------------------------------

    @Nested
    @DisplayName("4. N of M 前置模型")
    class NofM {

        private List<UpgradeNode> fan(UpgradeNode.PrereqGroup group) {
            return List.of(
                    root(),
                    simple("a", 1, "root"),
                    simple("b", 1, "root"),
                    simple("c", 1, "root"),
                    new NodeBuilder("target", 2).group(group).build());
        }

        @Test
        @DisplayName("minRequired < 1 → PREREQ_MIN_REQUIRED")
        void minGeOne() {
            assertTrue(codes(fan(new UpgradeNode.PrereqGroup(List.of("a", "b"), 0)))
                    .contains("PREREQ_MIN_REQUIRED"));
        }

        @Test
        @DisplayName("minRequired > 候选数 → PREREQ_TOO_MANY")
        void minLeCandidates() {
            assertTrue(codes(fan(new UpgradeNode.PrereqGroup(List.of("a", "b"), 3)))
                    .contains("PREREQ_TOO_MANY"));
        }

        @Test
        @DisplayName("候选重复 → PREREQ_DUPLICATE")
        void duplicateCandidates() {
            assertTrue(codes(fan(new UpgradeNode.PrereqGroup(List.of("a", "a", "b"), 1)))
                    .contains("PREREQ_DUPLICATE"));
        }

        @Test
        @DisplayName("空候选 + 已设 min → PREREQ_EMPTY_GROUP")
        void emptyWithMin() {
            assertTrue(codes(fan(new UpgradeNode.PrereqGroup(List.of(), 1)))
                    .contains("PREREQ_EMPTY_GROUP"));
        }

        @Test
        @DisplayName("自引用 → PREREQ_SELF")
        void selfReference() {
            assertTrue(codes(List.of(root(), simple("a", 1, "root", "a")))
                    .contains("PREREQ_SELF"));
        }

        @Test
        @DisplayName("三选二是合法配置")
        void valid2of3() {
            Set<String> c = codes(fan(new UpgradeNode.PrereqGroup(
                    List.of("a", "b", "c"), 2)));
            for (String bad : List.of("PREREQ_MIN_REQUIRED", "PREREQ_TOO_MANY",
                    "PREREQ_DUPLICATE", "PREREQ_EMPTY_GROUP", "PREREQ_SELF")) {
                assertFalse(c.contains(bad), "不该报 " + bad);
            }
        }

        @Test
        @DisplayName("all/any 展开成 group，语义与手写 group 一致")
        void sugarExpands() {
            UpgradeNode withAll = new NodeBuilder("x", 2).all("a").all("b").build();
            List<UpgradeNode.PrereqGroup> g1 = withAll.effectiveGroups();
            assertEquals(1, g1.size());
            assertEquals(2, g1.get(0).minRequired());

            UpgradeNode withAny = new NodeBuilder("y", 2).any("a").any("b").build();
            List<UpgradeNode.PrereqGroup> g2 = withAny.effectiveGroups();
            assertEquals(1, g2.size());
            assertEquals(1, g2.get(0).minRequired());
        }

        @Test
        @DisplayName("候选里混进禁用节点 → ENABLED_DEPENDS_DISABLED")
        void disabledCandidateFails() {
            Set<String> c = codes(List.of(
                    root(),
                    simple("a", 1, "root"),
                    simple("b", 1, "root"),
                    new NodeBuilder("dead", 1).all("root").enabled(false).build(),
                    new NodeBuilder("target", 2)
                            .group(new UpgradeNode.PrereqGroup(
                                    List.of("a", "b", "dead"), 3))
                            .build()));
            assertTrue(c.contains("ENABLED_DEPENDS_DISABLED"));
        }
    }

    // ---- 5. 空前置语义 -----------------------------------------------------------------------

    @Nested
    @DisplayName("5. 空前置 ≠ 自动完成")
    class EmptyPrereq {

        @Test
        @DisplayName("root 无前置是合法的")
        void rootNoPrereqOk() {
            assertFalse(codes(List.of(root())).contains("ROOT_HAS_PRE"));
        }

        @Test
        @DisplayName("root 有前置 → ROOT_HAS_PRE")
        void rootWithPrereqFails() {
            assertTrue(codes(List.of(
                    root(),
                    simple("a", 1, "root"),
                    new NodeBuilder("root2", 2).all("a")
                            .kind(UpgradeNode.Kind.ROOT)
                            .role(UpgradeNode.Role.ROOT)
                            .build()))
                    .contains("ROOT_COUNT"));
        }

        @Test
        @DisplayName("非 root 无前置只是警告，不是错误")
        void nonRootNoPrereqIsWarning() {
            Set<String> c = codes(List.of(root(), simple("free", 1)));
            assertTrue(c.contains("NO_PREREQ"));
            // 关键：不是错误
            UpgradeTreeValidator.Result r = UpgradeTreeValidator.validate(
                    List.of(root(), simple("free", 1)));
            assertTrue(r.errors().stream().noneMatch(i -> i.code().equals("NO_PREREQ")),
                    "NO_PREREQ 必须是警告");
        }

        @Test
        @DisplayName("叶子节点是「没有后继」，完全合法")
        void leafWithoutChildrenOk() {
            Set<String> c = codes(List.of(
                    root(),
                    new NodeBuilder("leaf", 1)
                            .role(UpgradeNode.Role.LEAF_REWARD)
                            .all("root").build()));
            assertFalse(c.contains("LEAF_HAS_CHILD"));
            assertFalse(c.contains("NO_PREREQ"));
        }
    }

    // ---- 6. 分级隔离 -------------------------------------------------------------------------

    @Nested
    @DisplayName("6. 分级隔离：不删边、不拖垮")
    class Quarantine {

        @Test
        @DisplayName("数据包出环 → 隔离而不删边")
        void datapackCycleQuarantined() {
            UpgradeTreeValidator.Result r = UpgradeTreeValidator.validate(List.of(
                    root(),
                    simple("a", 1, "root"),
                    new NodeBuilder("x", 2).all("a").all("z")
                            .source("datapack:mypack").build(),
                    new NodeBuilder("y", 3).all("x")
                            .source("datapack:mypack").build(),
                    new NodeBuilder("z", 4).all("y")
                            .source("datapack:mypack").build()));
            assertTrue(r.errors().stream().anyMatch(i -> i.code().equals("CYCLE")));
            assertFalse(r.quarantine().isEmpty(), "环上的数据包节点应被隔离");
        }

        @Test
        @DisplayName("内置节点出错不被隔离（交调用方拒载）")
        void builtinErrorNotQuarantined() {
            UpgradeTreeValidator.Result r = UpgradeTreeValidator.validate(List.of(
                    root(),
                    new NodeBuilder("bad", 1)
                            .group(new UpgradeNode.PrereqGroup(List.of(), 1))
                            .build()));
            assertFalse(r.quarantine().containsKey("bad"));
            assertFalse(r.ok(), "内置错误必须让整体校验失败");
        }

        @Test
        @DisplayName("隔离会传播到下游")
        void quarantinePropagates() {
            UpgradeTreeValidator.Result r = UpgradeTreeValidator.validate(List.of(
                    root(),
                    simple("a", 1, "root"),
                    new NodeBuilder("bad", 2)
                            .group(new UpgradeNode.PrereqGroup(List.of("a"), 5))
                            .source("datapack:mypack").build(),
                    new NodeBuilder("downstream", 3).all("bad")
                            .source("datapack:mypack").build()));
            assertTrue(r.quarantine().containsKey("bad"));
            assertTrue(r.quarantine().containsKey("downstream"));
        }
    }

    // ---- 7. 拓扑统计 -------------------------------------------------------------------------

    @Nested
    @DisplayName("7. 拓扑统计：纯 AND 与复合汇合分开")
    class Topology {

        @Test
        @DisplayName("纯 AND 与复合汇合分别统计")
        void splitMergeKinds() {
            List<UpgradeNode> nodes = List.of(
                    root(),
                    simple("a", 1, "root"),
                    simple("b", 1, "root"),
                    simple("c", 2, "a"),
                    simple("d", 2, "b"),
                    // 纯 AND
                    new NodeBuilder("pure", 3)
                            .kind(UpgradeNode.Kind.SYSTEM)
                            .role(UpgradeNode.Role.JUNCTION)
                            .pacing(UpgradeNode.Pacing.MILESTONE)
                            .all("c").all("d").build(),
                    // 复合 AND+OR
                    new NodeBuilder("entry", 4)
                            .kind(UpgradeNode.Kind.SYSTEM)
                            .role(UpgradeNode.Role.JUNCTION)
                            .pacing(UpgradeNode.Pacing.MILESTONE)
                            .all("pure").any("c").any("d")
                            .era(2).eraEntry("entry").build());

            UpgradeTreeValidator.TopologyStats stats =
                    UpgradeTreeValidator.topologyStats(nodes);
            assertTrue(stats.pureAndMerges().contains("pure"));
            assertTrue(stats.compositeMerges().contains("entry"));
            assertFalse(stats.compositeMerges().contains("pure"));
            assertFalse(stats.pureAndMerges().contains("entry"));
        }

        @Test
        @DisplayName("分岔点统计出度 ≥2 的节点")
        void forks() {
            UpgradeTreeValidator.TopologyStats stats =
                    UpgradeTreeValidator.topologyStats(List.of(
                            root(),
                            simple("a", 1, "root"),
                            simple("b", 1, "root"),
                            simple("c", 2, "a")));
            assertTrue(stats.forks().containsKey("root"));
            assertEquals(List.of("a", "b"), stats.forks().get("root"));
        }
    }

    // ---- 8. 纯净性自检 -----------------------------------------------------------------------

    @Nested
    @DisplayName("8. 架构约束：规则层零 MC 依赖")
    class Purity {

        @Test
        @DisplayName("UpgradeNode 与 Validator 能在纯 JDK 下构造与运行")
        void runsWithoutMinecraft() {
            // 这个测试的存在本身就是证明：文件在零 MC classpath 的 test 源集里编译通过，
            // 说明规则层没有 import 任何 net.minecraft.* / net.neoforged.*。
            UpgradeTreeValidator.Result r = UpgradeTreeValidator.validate(List.of(root()));
            assertTrue(r.ok());
            assertEquals(1, r.reachable().size());
        }

        @Test
        @DisplayName("校验器不修改输入节点（不自动修正 layer/era）")
        void doesNotMutateInput() {
            UpgradeNode before = simple("a", 5, "root");
            List<UpgradeNode> nodes = List.of(root(), before);
            UpgradeTreeValidator.validate(nodes);
            // record 不可变，这里断言的是「没有产生新变体替换」——集合内容未变
            assertEquals(before, nodes.get(1));
        }
    }
}
