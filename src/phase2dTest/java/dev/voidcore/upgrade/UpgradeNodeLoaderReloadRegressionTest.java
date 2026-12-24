package dev.voidcore.upgrade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import dev.voidcore.VoidCore;
import dev.voidcore.upgrade.net.UpgradeTreeSyncSender;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.util.profiling.InactiveProfiler;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * item65：真实 {@link MultiPackResourceManager} → {@link UpgradeNodeLoader#prepare}/{@link
 * UpgradeNodeLoader#apply} → {@link UpgradeTreeHolder} 的整次拒发与诊断传播回归。
 *
 * <p>覆盖：</p>
 * <ul>
 *   <li>目标 NeoForge 21.1.249 的 {@code mod/voidcore} 子包来源分类（真实 {@link PathPackResources}）；</li>
 *   <li>混合解析错误时保留旧快照实例与 generation，且不广播；</li>
 *   <li>含隔离节点的候选（含全部节点被隔离）整次拒发，不发布空快照；</li>
 *   <li>被拒候选的解析/校验/隔离明细真实写入日志并可查询；</li>
 *   <li>修复资源后重新 reload 成功、generation 只递增一次并触发发布广播。</li>
 * </ul>
 *
 * <p>不启动 FML、不创建世界、不访问存档；只使用真实目标版本类与内存/临时目录资源。</p>
 */
@DisplayName("升级树 reload 整次拒发与诊断传播")
class UpgradeNodeLoaderReloadRegressionTest {

    private static final String ROOT_JSON = """
            {
              "schema_version": 1,
              "layer": 0,
              "kind": "root",
              "role": "root",
              "pacing": "milestone",
              "category": "convenience",
              "enabled": true,
              "note": "%s"
            }
            """;

    @TempDir
    Path tempDir;

    @BeforeEach
    void resetGlobalState() {
        UpgradeTreeHolder.clear();
        UpgradeTreeHolder.setPostPublishBroadcastHook(null);
        UpgradeNodeLoader.clearLastAttempt();
    }

    @AfterEach
    void cleanupGlobalState() {
        UpgradeTreeHolder.clear();
        UpgradeTreeHolder.setPostPublishBroadcastHook(null);
        UpgradeNodeLoader.clearLastAttempt();
    }

    // ---------------------------------------------------------------------------------------
    // 1. 目标版本来源分类 + 真实 ResourceManager 基础发布
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("真实 ResourceManager 下 mod/voidcore 来源为 builtin，外部 file 包为 datapack")
    void realResourceManagerClassifiesTargetVersionPackIds() throws Exception {
        Path builtinRoot = tempDir.resolve("builtin");
        Path datapackRoot = tempDir.resolve("datapack");
        writeNode(builtinRoot, "voidcore", "root.json", rootJson("builtin root"));
        writeNode(datapackRoot, "testpack", "extra.json", childJson("root", "throughput", "extra"));

        runReload(pack("mod/voidcore", builtinRoot), pack("file/testpack", datapackRoot));

        UpgradeTreeSnapshot snapshot = UpgradeTreeHolder.current();
        assertNotNull(snapshot);
        assertTrue(UpgradeTreeHolder.isAvailable());
        UpgradeNode root = snapshot.getNode("root").orElseThrow();
        UpgradeNode extra = snapshot.getNode("testpack:extra").orElseThrow();
        assertEquals("builtin", root.source(), "服务端 mod/voidcore 子包必须归为 builtin");
        assertEquals("datapack:file/testpack", extra.source(), "外部数据包必须归为 datapack");

        UpgradeNodeLoader.Prepared prepared = prepareOnly(
                pack("mod/voidcore", builtinRoot), pack("file/testpack", datapackRoot));
        assertEquals("mod/voidcore", prepared.nodeOrigins().get("root").packId());
        assertEquals("builtin", prepared.nodeOrigins().get("root").source());
        assertEquals("file/testpack", prepared.nodeOrigins().get("testpack:extra").packId());
        assertEquals("datapack:file/testpack", prepared.nodeOrigins().get("testpack:extra").source());
    }

    // ---------------------------------------------------------------------------------------
    // 2. 混合解析错误 + 旧快照/generation 保留 + 诊断可见 + 修复后成功广播
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("混合解析错误拒绝整次 reload，保留旧快照/generation，修复后成功发布并广播")
    void mixedParseErrorRejectsReloadThenRepairPublishesAndBroadcasts() throws Exception {
        Path initialRoot = tempDir.resolve("initial");
        writeNode(initialRoot, "voidcore", "root.json", rootJson("before"));
        runReload(pack("mod/voidcore", initialRoot));
        UpgradeTreeSnapshot old = UpgradeTreeHolder.current();
        assertNotNull(old);
        int oldGeneration = old.generation();
        assertEquals("before", old.getNode("root").orElseThrow().note());

        AtomicInteger broadcasts = new AtomicInteger();
        List<Integer> broadcastGenerations = new CopyOnWriteArrayList<>();
        UpgradeTreeHolder.setPostPublishBroadcastHook(() -> {
            broadcasts.incrementAndGet();
            UpgradeTreeSnapshot live = UpgradeTreeHolder.current();
            if (live != null) {
                broadcastGenerations.add(live.generation());
            }
        });

        Path brokenRoot = tempDir.resolve("broken");
        writeNode(brokenRoot, "voidcore", "root.json", rootJson("changed but must not publish"));
        writeNode(brokenRoot, "voidcore", "broken.json", "{ \"layer\": ");

        try (LogCapture logs = new LogCapture()) {
            PackResources brokenPack = pack("mod/voidcore", brokenRoot);
            try (MultiPackResourceManager manager = manager(brokenPack)) {
                UpgradeNodeLoader loader = new UpgradeNodeLoader();
                UpgradeNodeLoader.Prepared prepared =
                        loader.prepare(manager, InactiveProfiler.INSTANCE);
                // prepare 阶段不得触碰当前快照（双缓冲）
                assertSame(old, UpgradeTreeHolder.current(), "prepare 不应替换当前快照");
                loader.apply(prepared, manager, InactiveProfiler.INSTANCE);
            }

            assertSame(old, UpgradeTreeHolder.current(), "失败 reload 必须保留同一旧快照实例");
            assertEquals(oldGeneration, UpgradeTreeHolder.current().generation(),
                    "失败 reload 不得递增 generation");
            assertTrue(UpgradeTreeHolder.isAvailable());
            assertEquals("before", UpgradeTreeHolder.current().getNode("root").orElseThrow().note());
            assertEquals(0, broadcasts.get(), "被拒候选不得触发广播");

            UpgradeLoadReport report = UpgradeNodeLoader.lastAttempt().orElseThrow();
            assertTrue(report.rejected());
            assertEquals(oldGeneration, report.previousGeneration());
            assertTrue(report.previousAvailable());
            assertEquals(0, report.publishedGeneration());

            UpgradeDiagnostic parse = report.diagnostics().stream()
                    .filter(d -> d.phase() == UpgradeDiagnostic.Phase.PARSE)
                    .filter(d -> "broken".equals(d.nodeId()))
                    .findFirst().orElseThrow();
            assertEquals("voidcore:voidcore/upgrade_node/broken.json", parse.resource());
            assertEquals("mod/voidcore", parse.packId());
            assertEquals("builtin", parse.source());
            assertFalse(parse.message().isBlank(), "解析诊断必须包含失败原因");
            assertTrue(parse.describe().contains("node=broken"));

            String logText = logs.joined();
            assertTrue(logText.contains("phase=parse"), logText);
            assertTrue(logText.contains("resource=voidcore:voidcore/upgrade_node/broken.json"), logText);
            assertTrue(logText.contains("node=broken"), logText);
            assertTrue(logText.contains("source=builtin"), logText);
            assertTrue(logText.contains("cause="), logText);
            assertTrue(logText.contains("generation=" + oldGeneration)
                            || logText.contains("generation " + oldGeneration),
                    "日志必须说明保留的旧 generation：" + logText);

            String queried = UpgradeNodeLoader.describeCurrent();
            assertTrue(queried.contains("voidcore:voidcore/upgrade_node/broken.json"), queried);
            assertTrue(queried.contains("node=broken"), queried);
            assertTrue(UpgradeNodeLoader.describeDiagnostics().contains("node=broken"));
        }

        // 修复同一资源后重新 reload：应只递增一次 generation 并广播新树
        Path repairedRoot = tempDir.resolve("repaired");
        writeNode(repairedRoot, "voidcore", "root.json", rootJson("after"));
        writeNode(repairedRoot, "voidcore", "child.json", childJson("root", "throughput", "after child"));
        runReload(pack("mod/voidcore", repairedRoot));

        UpgradeTreeSnapshot published = UpgradeTreeHolder.current();
        assertNotNull(published);
        assertNotSame(old, published, "修复后应替换旧快照");
        assertEquals(oldGeneration + 1, published.generation(),
                "被拒尝试不得消耗 generation，修复后只递增一次");
        assertTrue(UpgradeTreeHolder.isAvailable());
        assertEquals("after", published.getNode("root").orElseThrow().note());
        assertTrue(published.getNode("child").isPresent());
        assertEquals(1, broadcasts.get(), "成功发布必须触发广播");
        assertEquals(List.of(published.generation()), broadcastGenerations);
        assertEquals(published.generation(),
                UpgradeTreeSyncSender.buildCurrentPayloadPublic().generation());
        assertTrue(UpgradeTreeSyncSender.buildCurrentPayloadPublic().available());

        UpgradeLoadReport repaired = UpgradeNodeLoader.lastAttempt().orElseThrow();
        assertTrue(repaired.published());
        assertEquals(oldGeneration, repaired.previousGeneration());
        assertEquals(oldGeneration + 1, repaired.publishedGeneration());
        assertTrue(repaired.diagnostics().isEmpty(), "干净重载不应携带错误诊断");
    }

    // ---------------------------------------------------------------------------------------
    // 3. 隔离错误（校验隔离）整次拒发 + 隔离明细可见
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("隔离节点错误拒绝整次 reload，并记录校验错误与隔离原因")
    void isolatedCandidateRejectsWholeReloadAndLogsIsolatedDetails() throws Exception {
        Path initialRoot = tempDir.resolve("initial");
        writeNode(initialRoot, "voidcore", "root.json", rootJson("before"));
        runReload(pack("mod/voidcore", initialRoot));
        UpgradeTreeSnapshot old = UpgradeTreeHolder.current();
        assertNotNull(old);
        int oldGeneration = old.generation();

        AtomicInteger broadcasts = new AtomicInteger();
        UpgradeTreeHolder.setPostPublishBroadcastHook(broadcasts::incrementAndGet);

        Path candidateRoot = tempDir.resolve("candidate");
        writeNode(candidateRoot, "voidcore", "root.json", rootJson("changed"));
        Path datapackRoot = tempDir.resolve("datapack");
        writeNode(datapackRoot, "testpack", "bad_effect.json", """
                {
                  "schema_version": 1,
                  "layer": 1,
                  "kind": "system",
                  "role": "branch",
                  "pacing": "minor_unlock",
                  "category": "throughput",
                  "prerequisites": { "all": ["root"] },
                  "effects": [
                    { "factor": "voidcore:missing_factor", "op": "add", "value": 1.0 }
                  ],
                  "note": "bad effect"
                }
                """);
        writeNode(datapackRoot, "testpack", "bad_category.json", """
                {
                  "schema_version": 1,
                  "layer": 1,
                  "kind": "system",
                  "role": "branch",
                  "pacing": "minor_unlock",
                  "category": "throutput",
                  "prerequisites": { "all": ["root"] },
                  "note": "bad category"
                }
                """);

        try (LogCapture logs = new LogCapture()) {
            runReload(pack("mod/voidcore", candidateRoot), pack("file/testpack", datapackRoot));

            assertSame(old, UpgradeTreeHolder.current(), "隔离错误也必须保留旧快照实例");
            assertEquals(oldGeneration, UpgradeTreeHolder.current().generation());
            assertTrue(UpgradeTreeHolder.isAvailable());
            assertEquals("before", UpgradeTreeHolder.current().getNode("root").orElseThrow().note());
            assertEquals(0, broadcasts.get());

            UpgradeLoadReport report = UpgradeNodeLoader.lastAttempt().orElseThrow();
            assertTrue(report.rejected());
            assertEquals(oldGeneration, report.previousGeneration());

            UpgradeDiagnostic effectError = report.diagnostics().stream()
                    .filter(d -> d.phase() == UpgradeDiagnostic.Phase.VALIDATION)
                    .filter(d -> d.nodeId().equals("testpack:bad_effect"))
                    .findFirst().orElseThrow();
            assertEquals("UNKNOWN_FACTOR", effectError.code());
            assertEquals("testpack:voidcore/upgrade_node/bad_effect.json", effectError.resource());
            assertEquals("datapack:file/testpack", effectError.source());
            assertEquals("file/testpack", effectError.packId());
            assertEquals("effects", effectError.field());
            assertTrue(effectError.quarantinedNode());

            UpgradeDiagnostic categoryError = report.diagnostics().stream()
                    .filter(d -> d.phase() == UpgradeDiagnostic.Phase.VALIDATION)
                    .filter(d -> d.nodeId().equals("testpack:bad_category"))
                    .findFirst().orElseThrow();
            assertEquals("CATEGORY_INVALID", categoryError.code());
            assertEquals("category", categoryError.field());
            assertTrue(categoryError.quarantinedNode());

            List<UpgradeDiagnostic> isolated = report.diagnostics().stream()
                    .filter(d -> d.phase() == UpgradeDiagnostic.Phase.ISOLATION)
                    .toList();
            assertTrue(isolated.stream().anyMatch(d -> d.nodeId().equals("testpack:bad_effect")
                    && "effects".equals(d.field())
                    && d.message().contains("升级效果非法")));
            assertTrue(isolated.stream().anyMatch(d -> d.nodeId().equals("testpack:bad_category")
                    && "category".equals(d.field())
                    && d.message().contains("category 非法：throutput")));
            assertTrue(isolated.stream().allMatch(UpgradeDiagnostic::quarantinedNode));
            assertTrue(isolated.stream().allMatch(d -> "datapack:file/testpack".equals(d.source())));

            String logText = logs.joined();
            assertTrue(logText.contains("phase=validation"), logText);
            assertTrue(logText.contains("phase=isolation"), logText);
            assertTrue(logText.contains("node=testpack:bad_effect"), logText);
            assertTrue(logText.contains("node=testpack:bad_category"), logText);
            assertTrue(logText.contains("resource=testpack:voidcore/upgrade_node/bad_effect.json"), logText);
            assertTrue(logText.contains("source=datapack:file/testpack"), logText);
            assertTrue(logText.contains("field=effects"), logText);
            assertTrue(logText.contains("field=category"), logText);
            assertTrue(logText.contains("升级效果非法"), logText);
            assertTrue(logText.contains("category 非法：throutput"), logText);
            assertTrue(logText.contains("generation=" + oldGeneration)
                            || logText.contains("generation " + oldGeneration),
                    logText);
            assertTrue(UpgradeNodeLoader.describeCurrent().contains("node=testpack:bad_effect"));
        }
    }

    // ---------------------------------------------------------------------------------------
    // 4. 全部节点被隔离：保留旧有效树，而不是发布空快照
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("全部节点校验后被隔离仍拒绝整次 reload，旧有效快照与 generation 保持不变")
    void fullyIsolatedCandidateKeepsOldTreeInsteadOfPublishingEmptySnapshot() throws Exception {
        Path initialRoot = tempDir.resolve("initial");
        writeNode(initialRoot, "voidcore", "root.json", rootJson("before"));
        runReload(pack("mod/voidcore", initialRoot));
        UpgradeTreeSnapshot old = UpgradeTreeHolder.current();
        assertNotNull(old);
        int oldGeneration = old.generation();

        AtomicInteger broadcasts = new AtomicInteger();
        UpgradeTreeHolder.setPostPublishBroadcastHook(broadcasts::incrementAndGet);

        Path isolatedRoot = tempDir.resolve("all-isolated");
        writeNode(isolatedRoot, "voidcore", "root.json", """
                {
                  "schema_version": 1,
                  "layer": 0,
                  "kind": "root",
                  "role": "root",
                  "pacing": "milestone",
                  "category": "not_a_category",
                  "note": "bad root"
                }
                """);
        writeNode(isolatedRoot, "voidcore", "other.json", """
                {
                  "schema_version": 1,
                  "layer": 1,
                  "kind": "system",
                  "role": "branch",
                  "pacing": "minor_unlock",
                  "category": "also_invalid",
                  "prerequisites": { "all": ["root"] },
                  "note": "bad other"
                }
                """);

        try (LogCapture logs = new LogCapture()) {
            runReload(pack("mod/voidcore", isolatedRoot));

            assertSame(old, UpgradeTreeHolder.current());
            assertEquals(oldGeneration, UpgradeTreeHolder.current().generation(),
                    "全部隔离的候选不得发布空快照或递增 generation");
            assertTrue(UpgradeTreeHolder.isAvailable(), "旧有效树必须持续可用");
            assertEquals("before", UpgradeTreeHolder.current().getNode("root").orElseThrow().note());
            assertEquals(0, broadcasts.get());

            UpgradeLoadReport report = UpgradeNodeLoader.lastAttempt().orElseThrow();
            assertTrue(report.rejected());
            assertEquals(2, report.diagnostics().stream()
                    .filter(d -> d.phase() == UpgradeDiagnostic.Phase.VALIDATION).count());
            List<String> isolatedNodes = report.diagnostics().stream()
                    .filter(d -> d.phase() == UpgradeDiagnostic.Phase.ISOLATION)
                    .map(UpgradeDiagnostic::nodeId)
                    .toList();
            assertEquals(List.of("other", "root"), isolatedNodes);
            assertTrue(report.diagnostics().stream()
                    .filter(d -> d.phase() == UpgradeDiagnostic.Phase.VALIDATION)
                    .allMatch(UpgradeDiagnostic::quarantinedNode));

            String logText = logs.joined();
            assertTrue(logText.contains("node=root"), logText);
            assertTrue(logText.contains("node=other"), logText);
            assertTrue(logText.contains("phase=isolation"), logText);
            assertTrue(logText.contains("cause=category 非法：not_a_category"), logText);
            assertTrue(logText.contains("cause=category 非法：also_invalid"), logText);
            assertTrue(logText.contains("generation=" + oldGeneration)
                            || logText.contains("generation " + oldGeneration),
                    logText);
        }
    }

    // ---------------------------------------------------------------------------------------
    // 5. 首次加载失败保持既有行为（无旧快照 → 不可用）
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("首次加载全部失败仍不发布快照（首次加载语义保持不变）")
    void firstLoadFailureKeepsNullSnapshot() throws Exception {
        Path root = tempDir.resolve("broken-first");
        writeNode(root, "voidcore", "root.json", "{ not-json");

        AtomicInteger broadcasts = new AtomicInteger();
        UpgradeTreeHolder.setPostPublishBroadcastHook(broadcasts::incrementAndGet);
        runReload(pack("mod/voidcore", root));

        assertTrue(UpgradeNodeLoader.lastAttempt().isPresent());
        UpgradeLoadReport report = UpgradeNodeLoader.lastAttempt().orElseThrow();
        assertTrue(report.rejected());
        assertEquals(0, report.previousGeneration());
        assertFalse(report.previousAvailable());
        assertFalse(UpgradeTreeHolder.isAvailable());
        assertEquals(0, broadcasts.get());
        assertTrue(report.diagnostics().stream()
                .anyMatch(d -> d.phase() == UpgradeDiagnostic.Phase.PARSE));
    }

    // ---------------------------------------------------------------------------------------
    // 6. 高优先级同 ID 覆盖缺必需字段：诊断指向获胜资源、来源与字段
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("高优先级同 ID 覆盖缺 layer：报告获胜来源与字段 layer，保留旧快照")
    void winningOverrideMissingRequiredFieldReportsResourceSourceField() throws Exception {
        Path initialRoot = tempDir.resolve("initial");
        writeNode(initialRoot, "voidcore", "root.json", rootJson("before"));
        runReload(pack("mod/voidcore", initialRoot));
        UpgradeTreeSnapshot old = UpgradeTreeHolder.current();
        assertNotNull(old);
        int oldGeneration = old.generation();

        Path lowRoot = tempDir.resolve("low");
        writeNode(lowRoot, "voidcore", "root.json", rootJson("low priority"));
        Path highRoot = tempDir.resolve("high");
        writeNode(highRoot, "voidcore", "root.json", """
                {
                  "schema_version": 1,
                  "kind": "root",
                  "role": "root",
                  "pacing": "milestone",
                  "category": "convenience",
                  "note": "high priority missing layer"
                }
                """);

        try (LogCapture logs = new LogCapture()) {
            // 列表中后者优先级更高（FallbackResourceManager 从末尾向前找）
            runReload(pack("mod/voidcore", lowRoot), pack("file/high", highRoot));

            assertSame(old, UpgradeTreeHolder.current());
            assertEquals(oldGeneration, UpgradeTreeHolder.current().generation());
            UpgradeLoadReport report = UpgradeNodeLoader.lastAttempt().orElseThrow();
            assertTrue(report.rejected());
            UpgradeDiagnostic diagnostic = report.diagnostics().stream()
                    .filter(d -> d.phase() == UpgradeDiagnostic.Phase.PARSE)
                    .findFirst().orElseThrow();
            assertEquals("voidcore:voidcore/upgrade_node/root.json", diagnostic.resource());
            assertEquals("datapack:file/high", diagnostic.source());
            assertEquals("file/high", diagnostic.packId());
            assertEquals("root", diagnostic.nodeId());
            assertEquals("layer", diagnostic.field());
            assertTrue(diagnostic.message().contains("layer"), diagnostic.message());

            String logText = logs.joined();
            assertTrue(logText.contains("resource=voidcore:voidcore/upgrade_node/root.json"), logText);
            assertTrue(logText.contains("source=datapack:file/high"), logText);
            assertTrue(logText.contains("field=layer"), logText);
            assertTrue(logText.contains("node=root"), logText);
        }
    }

    @Test
    @DisplayName("高优先级同 ID 覆盖非法成本：报告 costs 字段并整次拒发")
    void winningOverrideInvalidCostReportsCostsField() throws Exception {
        Path initialRoot = tempDir.resolve("initial");
        writeNode(initialRoot, "voidcore", "root.json", rootJson("before"));
        runReload(pack("mod/voidcore", initialRoot));
        UpgradeTreeSnapshot old = UpgradeTreeHolder.current();
        assertNotNull(old);
        int oldGeneration = old.generation();

        Path highRoot = tempDir.resolve("high-cost");
        writeNode(highRoot, "voidcore", "root.json", """
                {
                  "schema_version": 1,
                  "layer": 0,
                  "kind": "root",
                  "role": "root",
                  "pacing": "milestone",
                  "category": "convenience",
                  "costs": [ { "item": "minecraft:flint", "count": 0 } ],
                  "note": "invalid cost"
                }
                """);

        try (LogCapture logs = new LogCapture()) {
            runReload(pack("mod/voidcore", highRoot));

            assertSame(old, UpgradeTreeHolder.current());
            assertEquals(oldGeneration, UpgradeTreeHolder.current().generation());
            UpgradeLoadReport report = UpgradeNodeLoader.lastAttempt().orElseThrow();
            assertTrue(report.rejected());
            UpgradeDiagnostic diagnostic = report.diagnostics().stream()
                    .filter(d -> d.phase() == UpgradeDiagnostic.Phase.PARSE)
                    .findFirst().orElseThrow();
            assertEquals("builtin", diagnostic.source());
            assertEquals("root", diagnostic.nodeId());
            assertEquals("costs", diagnostic.field());
            assertTrue(diagnostic.message().contains("成本项"), diagnostic.message());
            assertTrue(logs.joined().contains("field=costs"), logs.joined());
        }
    }

    // ---------------------------------------------------------------------------------------
    // Fixtures
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("依赖诊断精确定位字段，并保留错误码消息顺序")
    void dependencyIssueDiagnosticsLocateFieldsAndPreserveIssueDetails() throws Exception {
        var issues = List.of(
                new UpgradeTreeValidator.Issue("UNREACHABLE_ENABLED", "启用节点不可达：orphan", "orphan"),
                new UpgradeTreeValidator.Issue("UNREACHABLE_SAMPLE", "禁用/样例节点不可达：sample", "sample"),
                new UpgradeTreeValidator.Issue("ERA_CROSS_WITHOUT_ENTRY",
                        "时代2 节点 e2 直接依赖时代1 节点 e1，绕过入口 entry", "e2"),
                new UpgradeTreeValidator.Issue("ERA_OR_DEAD", "entry 的 OR 分支没有可用节点", "entry"),
                new UpgradeTreeValidator.Issue("ERA_ABOVE_ENTRY", "时代层级错误", "e2"),
                new UpgradeTreeValidator.Issue("ERA_ENTRY_MISSING", "缺少时代入口", null));
        var method = UpgradeNodeLoader.class.getDeclaredMethod(
                "diagnosticsForIssues", List.class, java.util.Map.class, java.util.Map.class);
        method.setAccessible(true);
        @SuppressWarnings("unchecked")
        var diagnostics = (List<UpgradeDiagnostic>) method.invoke(
                null, issues, java.util.Map.of(), java.util.Map.of());

        assertEquals(List.of("prerequisites", "prerequisites", "prerequisites",
                "prerequisites.any", "era", "era_entry"),
                diagnostics.stream().map(UpgradeDiagnostic::field).toList());
        assertEquals(issues.stream().map(UpgradeTreeValidator.Issue::code).toList(),
                diagnostics.stream().map(UpgradeDiagnostic::code).toList());
        assertEquals(issues.stream().map(UpgradeTreeValidator.Issue::message).toList(),
                diagnostics.stream().map(UpgradeDiagnostic::message).toList());
        assertEquals(issues.stream().map(UpgradeTreeValidator.Issue::nodeId).toList(),
                diagnostics.stream().map(UpgradeDiagnostic::nodeId).toList());
        assertTrue(diagnostics.stream().allMatch(d -> d.phase() == UpgradeDiagnostic.Phase.VALIDATION));
    }

    @Test
    @DisplayName("依赖链传播隔离定位前置字段并保留隔离原因")
    void propagatedIsolationDiagnosticLocatesPrerequisites() throws Exception {
        var method = UpgradeNodeLoader.class.getDeclaredMethod(
                "isolationDiagnostics", java.util.Map.class, java.util.Map.class);
        method.setAccessible(true);
        @SuppressWarnings("unchecked")
        var diagnostics = (List<UpgradeDiagnostic>) method.invoke(null,
                java.util.Map.of("downstream", "依赖链含错误节点，已隔离"), java.util.Map.of());

        assertEquals(1, diagnostics.size());
        UpgradeDiagnostic diagnostic = diagnostics.getFirst();
        assertEquals("prerequisites", diagnostic.field());
        assertEquals("ISOLATED", diagnostic.code());
        assertEquals("downstream", diagnostic.nodeId());
        assertEquals("依赖链含错误节点，已隔离", diagnostic.message());
        assertEquals(UpgradeDiagnostic.Phase.ISOLATION, diagnostic.phase());
        assertTrue(diagnostic.quarantinedNode());
    }

    @Test
    @DisplayName("33 条效果拒绝重载并保留旧树，修复为32条后发布一次")
    void excessiveEffectsRejectReloadThenBoundaryPublishes() throws Exception {
        Path builtin = tempDir.resolve("builtin");
        Path external = tempDir.resolve("external");
        writeNode(builtin, "voidcore", "root.json", rootJson("before"));
        runReload(pack("mod/voidcore", builtin));
        UpgradeTreeSnapshot old = UpgradeTreeHolder.current();
        assertNotNull(old);
        int generation = old.generation();
        AtomicInteger broadcasts = new AtomicInteger();
        UpgradeTreeHolder.setPostPublishBroadcastHook(broadcasts::incrementAndGet);
        writeNode(external, "testpack", "effects.json", effectsJson(33));

        try (LogCapture logs = new LogCapture()) {
            runReload(pack("mod/voidcore", builtin), pack("file/testpack", external));
            assertSame(old, UpgradeTreeHolder.current());
            assertEquals(generation, UpgradeTreeHolder.current().generation());
            assertEquals(0, broadcasts.get());
            UpgradeLoadReport report = UpgradeNodeLoader.lastAttempt().orElseThrow();
            assertTrue(report.rejected());
            UpgradeDiagnostic diagnostic = report.diagnostics().stream()
                    .filter(d -> d.phase() == UpgradeDiagnostic.Phase.VALIDATION)
                    .filter(d -> "FACTOR_TOO_MANY".equals(d.code()))
                    .findFirst().orElseThrow();
            assertEquals("testpack:effects", diagnostic.nodeId());
            assertEquals("effects", diagnostic.field());
            assertEquals("testpack:voidcore/upgrade_node/effects.json", diagnostic.resource());
            assertEquals("datapack:file/testpack", diagnostic.source());
            assertEquals("file/testpack", diagnostic.packId());
            assertTrue(diagnostic.quarantinedNode());
            assertTrue(report.diagnostics().stream().anyMatch(d ->
                    d.phase() == UpgradeDiagnostic.Phase.ISOLATION
                            && "testpack:effects".equals(d.nodeId())
                            && "effects".equals(d.field()) && d.quarantinedNode()
                            && d.message().startsWith("升级效果非法")));
            String text = logs.joined();
            assertTrue(text.contains("field=effects"), text);
            assertTrue(text.contains("node=testpack:effects"), text);
            assertTrue(text.contains("generation=" + generation)
                    || text.contains("generation " + generation), text);
        }

        writeNode(external, "testpack", "effects.json", effectsJson(32));
        runReload(pack("mod/voidcore", builtin), pack("file/testpack", external));
        UpgradeTreeSnapshot published = UpgradeTreeHolder.current();
        assertNotNull(published);
        assertNotSame(old, published);
        assertEquals(generation + 1, published.generation());
        assertEquals(32, published.getNode("testpack:effects").orElseThrow().effects().size());
        assertEquals(1, broadcasts.get());
        assertTrue(UpgradeNodeLoader.lastAttempt().orElseThrow().published());
    }

    @Test
    @DisplayName("首次加载隔离33条效果节点并发布有效root")
    void firstLoadQuarantinesExcessiveEffectsAndPublishesRoot() throws Exception {
        Path builtin = tempDir.resolve("builtin");
        Path external = tempDir.resolve("external");
        writeNode(builtin, "voidcore", "root.json", rootJson("initial"));
        writeNode(external, "testpack", "effects.json", effectsJson(33));
        runReload(pack("mod/voidcore", builtin), pack("file/testpack", external));
        UpgradeTreeSnapshot snapshot = UpgradeTreeHolder.current();
        assertNotNull(snapshot);
        assertTrue(UpgradeTreeHolder.isAvailable());
        assertTrue(snapshot.getNode("root").isPresent());
        assertTrue(snapshot.getNode("testpack:effects").isEmpty());
        assertTrue(snapshot.validNodes().stream().noneMatch(n -> "testpack:effects".equals(n.id())));
        assertTrue(snapshot.quarantined().get("testpack:effects").startsWith("升级效果非法"));
        UpgradeLoadReport report = UpgradeNodeLoader.lastAttempt().orElseThrow();
        assertTrue(report.published());
        assertTrue(report.diagnostics().stream().anyMatch(d ->
                "FACTOR_TOO_MANY".equals(d.code()) && "effects".equals(d.field())
                        && "testpack:effects".equals(d.nodeId()) && d.quarantinedNode()));
    }

    private static String effectsJson(int count) {
        String effect = "{\"factor\":\"voidcore:throughput.batch_bonus\",\"op\":\"add\",\"value\":1.0}";
        String effects = String.join(",", java.util.Collections.nCopies(count, effect));
        return childJson("root", "throughput", "effect boundary")
                .replace("\"note\":", "\"effects\":[" + effects + "],\"note\":");
    }

    private static String rootJson(String note) {
        return ROOT_JSON.formatted(note);
    }

    private static String childJson(String prereq, String category, String note) {
        return """
                {
                  "schema_version": 1,
                  "layer": 1,
                  "kind": "system",
                  "role": "branch",
                  "pacing": "minor_unlock",
                  "category": "%s",
                  "prerequisites": { "all": ["%s"] },
                  "note": "%s"
                }
                """.formatted(category, prereq, note);
    }

    private static Path writeNode(Path packRoot, String namespace, String path, String json)
            throws IOException {
        Path file = packRoot.resolve("data")
                .resolve(namespace)
                .resolve("voidcore")
                .resolve("upgrade_node")
                .resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, json, StandardCharsets.UTF_8);
        return file;
    }

    private static PackResources pack(String packId, Path root) {
        PackLocationInfo location = new PackLocationInfo(
                packId, Component.literal(packId), PackSource.BUILT_IN, Optional.empty());
        return new PathPackResources(location, root);
    }

    private static MultiPackResourceManager manager(PackResources... packs) {
        return new MultiPackResourceManager(PackType.SERVER_DATA, List.of(packs));
    }

    private static UpgradeNodeLoader.Prepared prepareOnly(PackResources... packs) {
        try (MultiPackResourceManager manager = manager(packs)) {
            return new UpgradeNodeLoader().prepare(manager, InactiveProfiler.INSTANCE);
        }
    }

    private static void runReload(PackResources... packs) {
        try (MultiPackResourceManager manager = manager(packs)) {
            UpgradeNodeLoader loader = new UpgradeNodeLoader();
            UpgradeNodeLoader.Prepared prepared = loader.prepare(manager, InactiveProfiler.INSTANCE);
            loader.apply(prepared, manager, InactiveProfiler.INSTANCE);
        }
    }

    /** 捕获 dev.voidcore.VoidCore 日志的真实 Log4j2 appender（仅测试生命周期内挂载）。 */
    private static final class LogCapture implements AutoCloseable {
        private final Logger logger;
        private final CapturingAppender appender;

        LogCapture() {
            this.logger = (Logger) LogManager.getLogger(VoidCore.class);
            this.appender = new CapturingAppender();
            this.appender.start();
            this.logger.addAppender(this.appender);
        }

        List<String> messages() {
            return new ArrayList<>(appender.messages);
        }

        String joined() {
            return String.join("\n", messages());
        }

        @Override
        public void close() {
            logger.removeAppender(appender);
            appender.stop();
        }
    }

    private static final class CapturingAppender extends AbstractAppender {
        private final List<String> messages = new CopyOnWriteArrayList<>();

        CapturingAppender() {
            super("voidcore-test-capture", null, null, false, Property.EMPTY_ARRAY);
        }

        @Override
        public void append(LogEvent event) {
            String message = event.getMessage().getFormattedMessage();
            if (event.getThrown() != null) {
                message = message + " " + event.getThrown();
            }
            messages.add(message);
        }
    }
}
