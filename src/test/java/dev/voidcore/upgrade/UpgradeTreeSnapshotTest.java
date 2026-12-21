package dev.voidcore.upgrade;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link UpgradeTreeSnapshot} 的「致命错误」筛选契约。
 *
 * <p><b>为什么筛选必须由快照负责并且有独立测试</b>：{@code UpgradeTreeHolder} 的
 * {@code publish} 与 {@code isAvailable} 共用同一条规则 —— 错误归属的节点在隔离表里就豁免，
 * 否则阻断；{@code nodeId == null} 的全局错误永远阻断，警告不参与。两处各写一份时，
 * 「发布成功但 GUI 仍不可用」或「隔离节点拖垮整树」只会在运行期出现，编译期毫无提示。</p>
 *
 * <p><b>零 Minecraft classpath</b>：本文件只构造纯 JDK 的快照、校验结果与节点定义
 * （{@code costs} 恒为空），可直接在当前 JUnit test 源集运行；
 * 不加载 {@code UpgradeTreeHolder}（它会经 {@code VoidCore.LOGGER} 牵入 MC/NeoForge 类）。</p>
 */
class UpgradeTreeSnapshotTest {

    // ---- 构造助手 ---------------------------------------------------------------------------

    private static UpgradeTreeValidator.Issue issue(String code, String nodeId) {
        return new UpgradeTreeValidator.Issue(code, code + "（nodeId=" + nodeId + "）", nodeId);
    }

    private static UpgradeTreeValidator.Result validation(
            List<UpgradeTreeValidator.Issue> errors,
            List<UpgradeTreeValidator.Issue> warnings,
            Map<String, String> quarantine) {
        return new UpgradeTreeValidator.Result(errors, warnings, quarantine, Set.of());
    }

    private static UpgradeNode plainNode(String id) {
        return new NodeBuilder(id, 1).build();
    }

    // ---- 1. 致命错误筛选 ---------------------------------------------------------------------

    @Nested
    @DisplayName("1. 只有非隔离节点的错误才算致命")
    class FatalFiltering {

        @Test
        @DisplayName("混合错误：隔离错误豁免，其余错误按原诊断顺序保留")
        void mixedErrors() {
            UpgradeTreeValidator.Issue quarantinedFirst = issue("QUARANTINED_FIRST", "bad");
            UpgradeTreeValidator.Issue clean = issue("CLEAN", "clean");
            UpgradeTreeValidator.Issue global = issue("GLOBAL", null);
            UpgradeTreeValidator.Issue quarantinedSecond = issue("QUARANTINED_SECOND", "bad");
            UpgradeTreeValidator.Issue warning = issue("WARN_ONLY", "clean");

            UpgradeTreeSnapshot snapshot = UpgradeTreeSnapshot.from(List.of(),
                    validation(List.of(quarantinedFirst, clean, global, quarantinedSecond),
                            List.of(warning),
                            Map.of("bad", "节点已被隔离")));

            assertEquals(List.of(clean, global), snapshot.fatalErrors(),
                    "只保留 clean 与全局错误，且不重排");
            assertTrue(snapshot.hasFatalErrors());
            assertFalse(snapshot.ok(),
                    "ok() 的原义仍是「校验器报过任何硬错误」，不能改成「无致命错误」");
            assertEquals(List.of(quarantinedFirst, clean, global, quarantinedSecond),
                    snapshot.errors(), "快照保留校验器的完整诊断顺序");
        }

        @Test
        @DisplayName("同一隔离节点上的多条错误全部豁免（按 nodeId 而非按条数）")
        void multipleErrorsOnSameQuarantinedNode() {
            UpgradeTreeValidator.Issue first = issue("FIRST", "bad");
            UpgradeTreeValidator.Issue second = issue("SECOND", "bad");
            UpgradeTreeValidator.Issue third = issue("THIRD", "bad");

            UpgradeTreeSnapshot snapshot = UpgradeTreeSnapshot.from(List.of(),
                    validation(List.of(first, second, third), List.of(),
                            Map.of("bad", "节点已被隔离")));

            assertEquals(List.of(), snapshot.fatalErrors(), "同一 id 的错误不逐条判断，整组豁免");
            assertFalse(snapshot.hasFatalErrors());
            assertFalse(snapshot.ok(), "错误仍然存在，只是不阻断发布");
        }

        @Test
        @DisplayName("nodeId == null 的全局错误始终阻断")
        void globalErrorBlocks() {
            UpgradeTreeValidator.Issue global = issue("ROOT_COUNT", null);

            UpgradeTreeSnapshot snapshot = UpgradeTreeSnapshot.from(List.of(),
                    validation(List.of(global), List.of(), Map.of("bad", "节点已被隔离")));

            assertEquals(List.of(global), snapshot.fatalErrors());
            assertTrue(snapshot.hasFatalErrors());
            assertFalse(snapshot.ok());
        }

        @Test
        @DisplayName("缺少校验结果：VALIDATION_MISSING 作为全局致命错误保留")
        void missingValidationIsGlobalFatal() {
            UpgradeTreeSnapshot snapshot = UpgradeTreeSnapshot.from(List.of(), null);

            assertEquals(1, snapshot.errors().size());
            UpgradeTreeValidator.Issue missing = snapshot.errors().get(0);
            assertEquals("VALIDATION_MISSING", missing.code());
            assertEquals(null, missing.nodeId());
            assertEquals(List.of(missing), snapshot.fatalErrors());
            assertTrue(snapshot.hasFatalErrors());
            assertFalse(snapshot.ok());
        }

        @Test
        @DisplayName("只有隔离错误：没有致命错误，但 ok() 仍为 false")
        void onlyQuarantinedErrors() {
            UpgradeTreeValidator.Issue first = issue("FIRST", "bad");
            UpgradeTreeValidator.Issue second = issue("SECOND", "bad");

            UpgradeTreeSnapshot snapshot = UpgradeTreeSnapshot.from(
                    List.of(plainNode("root"), plainNode("bad")),
                    validation(List.of(first, second), List.of(),
                            Map.of("bad", "节点已被隔离")));

            assertEquals(List.of(), snapshot.fatalErrors());
            assertFalse(snapshot.hasFatalErrors());
            assertFalse(snapshot.ok());
            assertEquals(List.of("root"), snapshot.validNodes().stream().map(UpgradeNode::id).toList(),
                    "隔离节点不进有效树，其余节点照常保留");
            assertTrue(snapshot.getNode("bad").isEmpty());
            assertTrue(snapshot.quarantined().containsKey("bad"));
        }

        @Test
        @DisplayName("warning-only：警告不参与致命错误判断")
        void warningsDoNotParticipate() {
            UpgradeTreeValidator.Issue globalWarning = issue("GLOBAL_WARNING", null);
            UpgradeTreeValidator.Issue nodeWarning = issue("NODE_WARNING", "root");

            UpgradeTreeSnapshot snapshot = UpgradeTreeSnapshot.from(
                    List.of(plainNode("root")),
                    validation(List.of(), List.of(globalWarning, nodeWarning), Map.of()));

            assertTrue(snapshot.ok());
            assertEquals(List.of(), snapshot.fatalErrors());
            assertFalse(snapshot.hasFatalErrors());
            assertEquals(List.of(globalWarning, nodeWarning), snapshot.warnings());
        }
    }

    // ---- 2. 空有效树 -------------------------------------------------------------------------

    @Nested
    @DisplayName("2. 空有效树是合法快照状态")
    class EmptyValidTree {

        @Test
        @DisplayName("原始定义为空且无错误：快照为空、ok、无致命错误")
        void emptyTreeWithoutErrors() {
            UpgradeTreeSnapshot snapshot = UpgradeTreeSnapshot.from(List.of(),
                    validation(List.of(), List.of(), Map.of()));

            assertTrue(snapshot.isEmpty());
            assertTrue(snapshot.validNodes().isEmpty());
            assertTrue(snapshot.roots().isEmpty());
            assertEquals(0, snapshot.maxEra());
            assertTrue(snapshot.ok());
            assertEquals(List.of(), snapshot.fatalErrors());
            assertFalse(snapshot.hasFatalErrors());
        }

        @Test
        @DisplayName("全部节点被隔离：有效树为空，但隔离错误不产生致命错误")
        void allNodesQuarantined() {
            UpgradeTreeSnapshot snapshot = UpgradeTreeSnapshot.from(
                    List.of(plainNode("bad")),
                    validation(List.of(issue("BAD", "bad")), List.of(),
                            Map.of("bad", "节点已被隔离")));

            assertTrue(snapshot.isEmpty());
            assertTrue(snapshot.validNodes().isEmpty());
            assertFalse(snapshot.ok(), "隔离错误仍记在校验诊断里");
            assertEquals(List.of(), snapshot.fatalErrors(),
                    "空有效树本身不是致命错误，发布与否由调用方的空树策略决定");
            assertFalse(snapshot.hasFatalErrors());
        }
    }

    @Nested
    @DisplayName("换代仅改变 generation")
    class GenerationCopy {

        @Test
        void preservesValidatorDiagnosticsAndQuarantine() {
            UpgradeNode root = new NodeBuilder("root", 0)
                    .kind(UpgradeNode.Kind.ROOT).role(UpgradeNode.Role.ROOT)
                    .era(null).category(null).build();
            UpgradeNode entry = new NodeBuilder("entry", 1).all("root")
                    .era(2).eraEntry("entry").source("datapack:example").build();
            UpgradeNode bad = new UpgradeNode("bad", 2, UpgradeNode.Kind.SYSTEM,
                    UpgradeNode.Role.BRANCH, UpgradeNode.Pacing.MINOR_UNLOCK,
                    List.of("entry"), List.of(), List.of(), List.of(), List.of(),
                    true, 2, null, "invalid category", "datapack:example",
                    List.of(), "outpt");
            List<UpgradeNode> nodes = List.of(root, entry, bad);
            UpgradeTreeSnapshot snapshot = UpgradeTreeSnapshot.from(nodes,
                    UpgradeTreeValidator.validate(nodes), 4);
            assertTrue(snapshot.errors().stream().anyMatch(i -> i.code().equals("CATEGORY_INVALID")));
            assertTrue(snapshot.warnings().stream().anyMatch(i -> i.code().equals("CATEGORY_MISSING")));
            assertTrue(snapshot.quarantined().containsKey("bad"));
            assertTrue(snapshot.getNode("bad").isEmpty());
            assertEquals(entry, snapshot.entryOf(2).orElseThrow());

            assertCopyPreserved(snapshot, snapshot.withGeneration(9), 9);
            assertEquals(4, snapshot.generation());
        }

        @Test
        void preservesFatalAndQuarantinedErrorsTogether() {
            UpgradeTreeSnapshot snapshot = UpgradeTreeSnapshot.from(
                    List.of(plainNode("clean"), plainNode("bad")),
                    validation(List.of(issue("BAD", "bad"), issue("FATAL", "clean"),
                                    issue("GLOBAL", null)),
                            List.of(issue("WARN", "clean")), Map.of("bad", "隔离原因")), 3);
            assertTrue(snapshot.hasFatalErrors());

            assertCopyPreserved(snapshot, snapshot.withGeneration(8), 8);
        }

        @Test
        void preservesMissingValidationError() {
            UpgradeTreeSnapshot snapshot = UpgradeTreeSnapshot.from(List.of(), null, 2);

            assertCopyPreserved(snapshot, snapshot.withGeneration(5), 5);
        }

        @Test
        void preservesMetadataWhenAllNodesAreQuarantined() {
            UpgradeTreeSnapshot snapshot = UpgradeTreeSnapshot.from(List.of(plainNode("bad")),
                    validation(List.of(issue("BAD", "bad")), List.of(issue("WARN", "bad")),
                            Map.of("bad", "隔离原因")), 2);
            assertTrue(snapshot.isEmpty());
            assertFalse(snapshot.hasFatalErrors());

            assertCopyPreserved(snapshot, snapshot.withGeneration(6), 6);
        }

        @Test
        void unchangedGenerationReturnsSameSnapshot() {
            UpgradeTreeSnapshot snapshot = UpgradeTreeSnapshot.from(List.of(), null, 3);

            assertSame(snapshot, snapshot.withGeneration(3));
        }

        @Test
        void nonPositiveGenerationStillNormalizesToOne() {
            UpgradeTreeSnapshot snapshot = UpgradeTreeSnapshot.from(List.of(), null, 3);

            assertCopyPreserved(snapshot, snapshot.withGeneration(0), 1);
            assertCopyPreserved(snapshot, snapshot.withGeneration(-2), 1);
        }

        private void assertCopyPreserved(UpgradeTreeSnapshot original, UpgradeTreeSnapshot copy,
                                         int generation) {
            assertEquals(generation, copy.generation());
            assertEquals(original.errors(), copy.errors());
            assertEquals(original.warnings(), copy.warnings());
            assertEquals(original.quarantined(), copy.quarantined());
            assertEquals(original.fatalErrors(), copy.fatalErrors());
            assertEquals(original.hasFatalErrors(), copy.hasFatalErrors());
            assertEquals(original.ok(), copy.ok());
            assertEquals(original.isEmpty(), copy.isEmpty());
            assertEquals(original.validNodes(), copy.validNodes());
            assertEquals(original.allNodes(), copy.allNodes());
            assertEquals(original.roots(), copy.roots());
            assertEquals(original.maxEra(), copy.maxEra());
            assertEquals(original.toString(), copy.toString());
            for (UpgradeNode node : original.validNodes()) {
                assertSame(node, copy.getNode(node.id()).orElseThrow());
                assertEquals(original.entryOf(node.eraRank()), copy.entryOf(node.eraRank()));
            }
            for (String id : original.quarantined().keySet()) {
                assertTrue(copy.getNode(id).isEmpty());
            }
            assertThrows(UnsupportedOperationException.class, () -> copy.errors().clear());
            assertThrows(UnsupportedOperationException.class, () -> copy.warnings().clear());
            assertThrows(UnsupportedOperationException.class,
                    () -> copy.quarantined().put("extra", "reason"));
        }
    }

    // ---- 3. 顺序与不可变性 -------------------------------------------------------------------

    @Nested
    @DisplayName("3. 公开契约：顺序与不可变性")
    class Contract {

        @Test
        @DisplayName("fatalErrors 按 errors 的原顺序返回且不可修改")
        void fatalErrorsPreserveOrderAndAreImmutable() {
            UpgradeTreeValidator.Issue firstClean = issue("FIRST_CLEAN", "clean-a");
            UpgradeTreeValidator.Issue quarantined = issue("QUARANTINED", "bad");
            UpgradeTreeValidator.Issue secondClean = issue("SECOND_CLEAN", "clean-b");

            UpgradeTreeSnapshot snapshot = UpgradeTreeSnapshot.from(List.of(),
                    validation(List.of(firstClean, quarantined, secondClean), List.of(),
                            Map.of("bad", "节点已被隔离")));

            List<UpgradeTreeValidator.Issue> fatal = snapshot.fatalErrors();
            assertEquals(List.of(firstClean, secondClean), fatal);
            assertThrows(UnsupportedOperationException.class,
                    () -> fatal.add(issue("EXTRA", "clean-c")),
                    "fatalErrors() 的返回值必须不可变");

            assertEquals(List.of(firstClean, secondClean), snapshot.fatalErrors(),
                    "重复调用保持同一契约结果");
            assertEquals(List.of(firstClean, quarantined, secondClean), snapshot.errors(),
                    "errors() 的完整诊断顺序不受筛选影响");
        }
    }
}
