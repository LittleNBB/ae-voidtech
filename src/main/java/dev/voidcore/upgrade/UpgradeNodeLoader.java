package dev.voidcore.upgrade;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;

import org.jetbrains.annotations.Nullable;

import dev.voidcore.VoidCore;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;

/**
 * 升级节点的数据加载器 —— 架构里的 **Loader** 层。
 *
 * <h2>为什么不用 Datapack Registry</h2>
 * 实测与源码双重证明（{@code docs/research/REGISTRY_RELOAD_EXPERIMENT.md}）：原版
 * {@code RegistryDataLoader} 提供的自定义 datapack registry
 * <b>只在世界加载时读取</b>，{@code /reload} 不会重新加载它；而且
 * <b>单个文件解析失败会让整个 registry 抛异常</b>（{@code RegistryDataLoader:152-154}）。
 * 这两条分别违背了「改完 JSON 用 /reload 验证」与「一个坏附属包不该拖垮整棵树」，
 * 所以改由本类直接从 {@link ResourceManager} 读取。
 *
 * <h2>逐文件解析（坏包隔离）</h2>
 * 每个 JSON <b>独立</b> {@code try/catch}：一个文件坏了只记录一条诊断，其余文件照常进入候选集。
 * 但根据所有者裁决：<b>一旦当前已有有效升级树，候选的任何解析、校验、依赖或隔离错误都会让
 * 整次 reload 被拒绝</b>，保留旧快照与 generation；首次加载（尚无有效树）仍沿用原有的
 * 逐文件容错与发布规则。所有被拒候选的诊断（含被隔离节点）都会写入日志并可通过
 * {@link #lastAttempt()}/{@link #describeCurrent()} 查询。
 *
 * <p><b>仍为 OPEN、本实现刻意不改的边界</b>：首次加载失败时的产品表现、无错误的空资源集/
 * 作者有意清空内容、以及未知 JSON 字段的严重度，继续按既有行为处理，不在本项擅自裁决。</p>
 *
 * <h2>双缓冲（用户裁决 §3）</h2>
 * <ul>
 *   <li>{@link #prepare} —— 后台线程，只读资源、构建<b>候选</b>快照，不碰当前快照</li>
 *   <li>{@link #apply}  —— 主线程，校验通过才原子发布；失败则旧快照继续服务</li>
 * </ul>
 *
 * <h2>数据包优先级</h2>
 * {@link ResourceManager#listResources} 返回的是<b>合并后</b>的结果：
 * 高优先级包覆盖低优先级包的同名文件，所以「谁生效」由 MC 自己决定，
 * 我们不需要重实现覆盖规则。同 id 只会出现一次。
 *
 * <h2>id 由路径推导</h2>
 * JSON 里不写 {@code id}，由
 * {@code data/<ns>/voidcore/upgrade_node/<path>.json} 的路径推导成
 * {@code <ns>:<path>}。这与原来 registry 的行为一致（{@code fileToId}）。
 */
public final class UpgradeNodeLoader
        extends SimplePreparableReloadListener<UpgradeNodeLoader.Prepared> {

    /** 节点 JSON 的数据目录（相对于 {@code data/<ns>/}）。 */
    public static final String DIRECTORY = "voidcore/upgrade_node";


    /** 最近一次重载尝试的诊断报告；由 {@link #apply} 更新。 */
    private static final AtomicReference<UpgradeLoadReport> LAST_ATTEMPT =
            new AtomicReference<>(null);

    /**
     * 一个已解析节点或解析失败资源的来源元数据（节点 ID 作为映射键）。
     *
     * @param resource 资源 ID（{@code namespace:path}）
     * @param packId   原始资源包 ID（{@code Resource#sourcePackId()}，可为 {@code null}）
     * @param source   分类后的来源（{@code builtin} / {@code datapack:<packId>}）
     */
    public record NodeOrigin(String resource, @Nullable String packId, String source) {
    }

    /**
     * {@code prepare()} 的产物：候选节点 + 逐文件诊断。
     *
     * @param nodes            解析成功的节点（可能含语义错误，交给 Validator 判定）
     * @param problems         逐文件的解析失败摘要字符串（兼容旧调用；详细字段见 parseDiagnostics）
     * @param parseDiagnostics 结构化的解析诊断（资源/来源/节点/字段/原因）
     * @param nodeOrigins      节点 ID → 来源元数据（供校验/隔离诊断定位资源与来源）
     */
    public record Prepared(List<UpgradeNode> nodes, List<String> problems,
                           List<UpgradeDiagnostic> parseDiagnostics,
                           Map<String, NodeOrigin> nodeOrigins) {

        public Prepared {
            nodes = List.copyOf(nodes == null ? List.of() : nodes);
            problems = List.copyOf(problems == null ? List.of() : problems);
            parseDiagnostics = List.copyOf(
                    parseDiagnostics == null ? List.of() : parseDiagnostics);
            nodeOrigins = Collections.unmodifiableMap(new LinkedHashMap<>(
                    nodeOrigins == null ? Map.of() : nodeOrigins));
        }

        /** 兼容旧调用/测试的两参构造。 */
        public Prepared(List<UpgradeNode> nodes, List<String> problems) {
            this(nodes, problems, List.of(), Map.of());
        }
    }

    // -----------------------------------------------------------------------
    // prepare：只读、构建候选
    // -----------------------------------------------------------------------

    @Override
    protected Prepared prepare(ResourceManager manager, ProfilerFiller profiler) {
        List<UpgradeNode> nodes = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        List<UpgradeDiagnostic> parseDiagnostics = new ArrayList<>();
        Map<String, NodeOrigin> nodeOrigins = new LinkedHashMap<>();

        // listResources 返回「所有命名空间下、该目录内」的 JSON，且已按数据包优先级合并
        Map<ResourceLocation, Resource> found =
                manager.listResources(DIRECTORY, path -> path.getPath().endsWith(".json"));

        if (found.isEmpty()) {
            String cause = "在 " + DIRECTORY + " 下没找到任何节点 JSON"
                    + "（检查 resource path 或资源是否打包）";
            problems.add(cause);
            parseDiagnostics.add(new UpgradeDiagnostic(
                    UpgradeDiagnostic.Phase.PARSE, "NO_NODE_RESOURCES",
                    null, null, null, null, null, cause, false));
            return new Prepared(List.of(), problems, parseDiagnostics, nodeOrigins);
        }

        for (Map.Entry<ResourceLocation, Resource> entry : found.entrySet()) {
            ResourceLocation file = entry.getKey();
            String nodeId = idFromPath(file);
            Resource resource = entry.getValue();

            String packId = null;
            String source = "builtin";
            try {
                packId = resource.sourcePackId();
                source = sourceForPackId(packId);
            } catch (RuntimeException ignored) {
                // 来源读取失败不阻断解析；诊断仍保留资源与节点定位。
            }
            NodeOrigin origin = new NodeOrigin(file.toString(), packId, source);

            // ★ 逐文件独立 try/catch：一个坏文件不能拖垮其余节点的解析；
            // 是否整次拒绝由 apply 按「是否已有有效快照」统一决定。
            try (var reader = resource.openAsReader()) {
                JsonElement json = JsonParser.parseReader(reader);

                // M2-060：schema_version 是**文件格式元数据**，在进入 model 之前处理。
                // 用户裁决：不进入 UpgradeNode、不参与网络同步、当前不做迁移系统。
                // 缺省按 1 解析（兼容所有既有数据包）；不支持的版本隔离该文件并报告。
                //
                // M2-060 追加修正：这里的 Gson 解析是**唯一真的解析 JSON 的地方**。
                // 绝不再用正则扫原文 —— 那会被 note 等字符串**内容**里的同样文本
                // 误命中（例如 note 写着 `"schema_version":2 表示新格式` 时，
                // 一个合法的 v1 文件会被错误隔离）。
                String versionProblem = checkSchemaVersion(json);
                if (versionProblem != null) {
                    addParseFailure(problems, parseDiagnostics, "SCHEMA_VERSION",
                            origin, nodeId, SchemaVersionCheck.FIELD, versionProblem);
                    continue;   // 隔离该文件：不进入 nodes，其余节点照常解析
                }

                // 用户裁决 2026-12-02：max_level > 1 明确报错，不静默截断。
                // 为什么必须在 Codec 之前查：DFU 的 Codec 对多余字段是**静默忽略**的，
                // "max_level": 3 会照常加载成一个普通（一次可买）节点 —— 作者以为
                // 自己写了个 3 级节点，实际只能买 1 次，且没有任何提示。
                String maxLevelProblem = checkMaxLevel(json, nodeId);
                if (maxLevelProblem != null) {
                    addParseFailure(problems, parseDiagnostics, "MAX_LEVEL",
                            origin, nodeId, "max_level", maxLevelProblem);
                    continue;   // 隔离该文件，与 schema_version 失败同等处理
                }

                var result = UpgradeNodeCodec.codecWithId(nodeId).parse(JsonOps.INSTANCE, json);

                if (result.error().isPresent()) {
                    String cause = result.error().get().message();
                    addParseFailure(problems, parseDiagnostics, "CODEC_PARSE",
                            origin, nodeId, fieldForCodecError(cause), cause);
                } else {
                    UpgradeNode parsed = result.result().orElseThrow();
                    nodes.add(withSource(parsed, resource));
                    nodeOrigins.put(parsed.id(), origin);
                }
            } catch (Exception e) {
                String cause = e.getClass().getSimpleName() + ": " + e.getMessage();
                String code = e instanceof JsonParseException ? "JSON_PARSE" : "READ_ERROR";
                addParseFailure(problems, parseDiagnostics, code,
                        origin, nodeId, null, cause);
            }
        }

        return new Prepared(List.copyOf(nodes), List.copyOf(problems),
                List.copyOf(parseDiagnostics), nodeOrigins);
    }

    private static void addParseFailure(List<String> problems,
                                        List<UpgradeDiagnostic> diagnostics,
                                        String code,
                                        NodeOrigin origin,
                                        String nodeId,
                                        @Nullable String field,
                                        String cause) {
        StringBuilder problem = new StringBuilder(origin.resource())
                .append("（").append(origin.source()).append("）");
        if (field != null) {
            problem.append(" [").append(field).append("]");
        }
        problem.append("：").append(cause);
        problems.add(problem.toString());
        diagnostics.add(new UpgradeDiagnostic(
                UpgradeDiagnostic.Phase.PARSE, code,
                origin.resource(), origin.packId(), origin.source(),
                nodeId, field, cause, false));
    }

    /**
     * 从 Codec 错误文本中提取可得的字段/JSON 路径。
     *
     * <p>DFU 的 {@code FieldDecoder} 在缺键时给出 {@code "No key <field> in ..."}；
     * 枚举字段给出 {@code "upgrade node 的 <field> 取值非法"}；成本项错误给出中文前缀。
     * 嵌套列表的代码本身不携带完整路径，这里补上常见字段名/数组路径
     * （例如 {@code costs[].count}、{@code effects[].factor}）。</p>
     */
    @Nullable
    private static String fieldForCodecError(String message) {
        if (message == null || message.isBlank()) {
            return null;
        }
        Matcher noKey = Pattern.compile("No key ([A-Za-z0-9_]+) in\\b").matcher(message);
        if (noKey.find()) {
            return fieldPathForName(noKey.group(1));
        }
        Matcher enumField = Pattern.compile("upgrade node 的 ([A-Za-z0-9_]+) 取值非法")
                .matcher(message);
        if (enumField.find()) {
            return enumField.group(1);
        }
        if (message.contains("成本项") || message.contains("Not a valid resource location")) {
            return "costs";
        }
        return null;
    }

    private static String fieldPathForName(String name) {
        return switch (name) {
            case "item", "tag", "count" -> "costs[]." + name;
            case "factor", "op", "value" -> "effects[]." + name;
            case "nodes", "min_required" -> "prerequisites.groups[]." + name;
            case "all", "any", "groups", "not" -> "prerequisites." + name;
            default -> name;
        };
    }

    /**
     * 从**已解析**的 JSON 里读顶层 {@code schema_version}，交给纯 JDK 判定器。
     *
     * <h2>为什么需要这一层</h2>
     * <p>{@link SchemaVersionCheck} 必须是纯 JDK（{@code test} 源集零 Gson），
     * 所以它不能接收 {@code JsonElement}。但「是不是数字」「原始文本是什么」
     * 只有真正的 JSON 解析器才知道。于是职责这样切：</p>
     * <ul>
     *   <li><b>本方法（Loader 侧，可用 Gson）</b>：只看顶层对象的那一个键，
     *       读出「存在性 / 是否数字 / 原始文本」三个标量；</li>
     *   <li><b>{@link SchemaVersionCheck#check}</b>：只做判定，不解析。</li>
     * </ul>
     *
     * <h2>为什么不用正则扫原文（上一版的缺陷）</h2>
     * <p>旧实现 {@code checkText(json.toString())} 在整份文本里找
     * {@code "schema_version"\s*:\s*<标量>}。若某个节点的 {@code note} 内容写着
     * {@code 说明："schema_version":2 表示新格式}，正则就会命中那一段，
     * 把一个合法的 v1 文件当成 v2 隔离掉。**解析必须交给 JSON 解析器**，
     * 正则做不到「这是键还是字符串内容」的区分。</p>
     *
     * <p><b>只读顶层</b>：{@code json.getAsJsonObject().get(FIELD)} 只看当前对象，
     * 不会下钻到 {@code prerequisites} / {@code effects} 等嵌套结构里。</p>
     *
     * @return {@code null} = 通过；非 null = 诊断（调用方隔离该文件）
     */
    @Nullable
    private static String checkSchemaVersion(JsonElement json) {
        if (json == null || !json.isJsonObject()) {
            // 顶层不是对象：不抢答，交给 Codec 报它自己的结构性错误。
            return null;
        }
        JsonElement raw = json.getAsJsonObject().get(SchemaVersionCheck.FIELD);
        if (raw == null || raw.isJsonNull()) {
            // 键不存在，或显式 null → 都等同「缺省」，走 present=false
            return SchemaVersionCheck.check(false, false, null);
        }
        boolean isNumber = raw.isJsonPrimitive() && raw.getAsJsonPrimitive().isNumber();
        // getAsString() 对数字返回它的 JSON 原文（1.5 → "1.5"，1 → "1"），
        // 正是判定「整数还是小数」所需。非数字类型不需要文本。
        String rawText = isNumber ? raw.getAsString() : null;
        return SchemaVersionCheck.check(true, isNumber, rawText);
    }

    /**
     * 从**已解析**的 JSON 里读顶层 {@code max_level}，交给纯 JDK 判定器。
     *
     * <p>与 {@link #checkSchemaVersion(JsonElement)} 完全同构：只读顶层对象的一个键，
     * 不下钻到 {@code prerequisites} / {@code effects} 等嵌套结构。
     * 分工理由见 {@link MaxLevelCheck} 的类注释。</p>
     *
     * @param nodeId 仅用于错误信息定位，可为 {@code null}
     * @return {@code null} = 通过；非 null = 诊断（调用方隔离该文件）
     */
    @Nullable
    private static String checkMaxLevel(JsonElement json, @Nullable String nodeId) {
        if (json == null || !json.isJsonObject()) {
            // 顶层不是对象：不抢答，交给 Codec 报它自己的结构性错误。
            return null;
        }
        JsonElement raw = json.getAsJsonObject().get("max_level");
        if (raw == null || raw.isJsonNull()) {
            // 键不存在，或显式 null → 都等同「缺省」，走 present=false。
            // 这是当前 143 个节点的实际状态，必须合法。
            return MaxLevelCheck.check(false, false, null, nodeId);
        }
        boolean isNumber = raw.isJsonPrimitive() && raw.getAsJsonPrimitive().isNumber();
        String rawText = isNumber ? raw.getAsString() : null;
        return MaxLevelCheck.check(true, isNumber, rawText, nodeId);
    }

    /**
     * 由资源路径推导节点 id。
     *
     * <p>{@code voidcore:voidcore/upgrade_node/bandwidth.json}
     * → {@code voidcore:bandwidth}；子目录保留为路径分隔，例如
     * {@code .../throughput/batch_1.json} → {@code voidcore:throughput/batch_1}。</p>
     *
     * <p><b>为什么本命名空间的节点用裸名</b>：JSON 里前置写的是 {@code "bandwidth"} 而不是
     * {@code "voidcore:bandwidth"}。同模组内的引用写全名太啰嗦，而且一旦有人把整个数据包
     * 换命名空间就要全文替换。所以本命名空间（{@code voidcore}）下的节点 id 用<b>路径本身</b>，
     * 不带命名空间前缀；只有来自其它命名空间的数据包才需要
     * {@code modid:} 前缀来消歧义。</p>
     *
     * <p>这也与 {@code UpgradeTree} 里的常量（{@code BANDWIDTH = "bandwidth"}）一致 ——
     * 那些常量就是裸名，id 推导必须对得上，否则每个前置引用都会变成悬空。</p>
     */
    static String idFromPath(ResourceLocation file) {
        String path = file.getPath();
        String prefix = DIRECTORY + "/";
        String nodePath = path.startsWith(prefix) ? path.substring(prefix.length()) : path;
        if (nodePath.endsWith(".json")) {
            nodePath = nodePath.substring(0, nodePath.length() - ".json".length());
        }
        // 本模组的节点用裸名（与 UpgradeTree 常量、JSON 里的前置写法一致）；
        // 其它命名空间才带 modid: 前缀。
        return VoidCore.MODID.equals(file.getNamespace())
                ? nodePath
                : file.getNamespace() + ":" + nodePath;
    }

    // -----------------------------------------------------------------------
    // apply：校验 + 原子发布
    // -----------------------------------------------------------------------

    @Override
    protected void apply(Prepared prepared, ResourceManager manager, ProfilerFiller profiler) {
        UpgradeTreeSnapshot previous = UpgradeTreeHolder.current();
        int previousGeneration = previous == null ? 0 : previous.generation();
        boolean previousAvailable = UpgradeTreeHolder.isValidTree(previous);

        if (prepared.nodes().isEmpty()) {
            if (!prepared.problems().isEmpty() || !prepared.parseDiagnostics().isEmpty()) {
                VoidCore.LOGGER.error("[voidcore] 升级节点加载：{} 个文件解析失败（其余节点照常加载）",
                        prepared.problems().size());
                logErrorDiagnostics(prepared.parseDiagnostics());
            }
            VoidCore.LOGGER.error("[voidcore] 升级节点加载：没有可用的节点定义，"
                    + "升级树功能将不可用（保留上一份有效快照，若有）");
            if (previousAvailable) {
                VoidCore.LOGGER.error("[voidcore] 升级树重载被拒绝：保留现有快照 generation {}（不递增）",
                        previousGeneration);
            }
            String summary = "没有可用的节点定义（解析错误 "
                    + prepared.parseDiagnostics().size() + "）"
                    + (previousAvailable
                            ? "，保留现有快照 generation=" + previousGeneration
                            : "，当前没有有效快照");
            LAST_ATTEMPT.set(new UpgradeLoadReport(
                    UpgradeLoadReport.Outcome.REJECTED,
                    previousGeneration, previousAvailable, 0,
                    prepared.parseDiagnostics(), List.of(), summary));
            return;
        }

        // 2) 语义校验（拓扑/时代/前置/节奏）—— 复用已有 Validator，不重复实现规则
        UpgradeTreeValidator.Result validation = UpgradeTreeValidator.validate(prepared.nodes());

        // 3) 构建候选快照（generation 先给 0 占位）
        // 注意：这里**不**分配 generation。它表达的是「发布顺序」，必须在
        // UpgradeTreeHolder.publish 的锁内取号，否则并发重载可能乱序（用户裁决 §三.1）。
        UpgradeTreeSnapshot candidate =
                UpgradeTreeSnapshot.from(prepared.nodes(), validation, 0);

        List<UpgradeDiagnostic> validationDiagnostics =
                diagnosticsForIssues(candidate.errors(), candidate.quarantined(),
                        prepared.nodeOrigins());
        List<UpgradeDiagnostic> isolationDiagnostics =
                isolationDiagnostics(candidate.quarantined(), prepared.nodeOrigins());
        List<UpgradeDiagnostic> warningDiagnostics =
                diagnosticsForIssues(candidate.warnings(), candidate.quarantined(),
                        prepared.nodeOrigins());

        List<UpgradeDiagnostic> allErrorDiagnostics = new ArrayList<>();
        allErrorDiagnostics.addAll(prepared.parseDiagnostics());
        allErrorDiagnostics.addAll(validationDiagnostics);
        allErrorDiagnostics.addAll(isolationDiagnostics);

        boolean candidateHasErrors = !prepared.problems().isEmpty()
                || !prepared.parseDiagnostics().isEmpty()
                || !candidate.errors().isEmpty()
                || !candidate.quarantined().isEmpty();

        // 所有者裁决：一旦已有有效升级树，候选的任何解析、校验、依赖或隔离错误
        // 都拒绝整次 reload，保留旧快照实例与 generation（不调用 publish，不取号、不广播）。
        if (previousAvailable && candidateHasErrors) {
            String summary = String.format(Locale.ROOT,
                    "候选存在解析/校验/隔离错误（解析=%d，校验=%d，隔离=%d），拒绝整次重载，"
                            + "保留现有快照 generation=%d（可用=true）",
                    prepared.parseDiagnostics().size(), candidate.errors().size(),
                    candidate.quarantined().size(), previousGeneration);
            VoidCore.LOGGER.error("[voidcore] 升级树重载被拒绝：{}", summary);
            logErrorDiagnostics(allErrorDiagnostics);
            logWarningDiagnostics(warningDiagnostics);
            LAST_ATTEMPT.set(new UpgradeLoadReport(
                    UpgradeLoadReport.Outcome.REJECTED,
                    previousGeneration, previousAvailable, 0,
                    allErrorDiagnostics, warningDiagnostics, summary));
            return;
        }

        // 以下为首次加载（尚无有效旧树）路径：保持既有解析隔离与发布语义。
        if (!prepared.problems().isEmpty()) {
            VoidCore.LOGGER.error("[voidcore] 升级节点加载：{} 个文件解析失败（其余节点照常加载）",
                    prepared.problems().size());
            logErrorDiagnostics(prepared.parseDiagnostics());
        }

        if (!candidate.ok()) {
            // 首次加载出现错误：是否发布由 Holder 的 fatalErrors 规则决定；
            // 无论结果如何，先把本轮所有错误与隔离明细完整记入日志。
            VoidCore.LOGGER.error("[voidcore] 升级节点校验失败：{} 个错误 / {} 个警告 / {} 个隔离",
                    candidate.errors().size(), candidate.warnings().size(),
                    candidate.quarantined().size());
            logErrorDiagnostics(validationDiagnostics);
            logErrorDiagnostics(isolationDiagnostics);
            logWarningDiagnostics(warningDiagnostics);
        } else if (!candidate.warnings().isEmpty() || !candidate.quarantined().isEmpty()) {
            VoidCore.LOGGER.warn("[voidcore] 升级节点校验通过，但有 {} 个警告 / {} 个隔离节点",
                    candidate.warnings().size(), candidate.quarantined().size());
            logWarningDiagnostics(warningDiagnostics);
            logIsolationWarnings(isolationDiagnostics);
        } else if (!warningDiagnostics.isEmpty()) {
            logWarningDiagnostics(warningDiagnostics);
        }

        // 4) 原子发布：只有成功才推进代数与当前快照
        if (UpgradeTreeHolder.publish(candidate)) {
            // 发布后回读一次「当前快照里的实际内容」，用于确认**数据真的换新了**，
            // 而不只是 loader 又跑了一遍。整合包作者改完 JSON 用 /reload 验证时，
            // 这条日志是他能直接看到的最短反馈。
            UpgradeTreeSnapshot live = UpgradeTreeHolder.current();
            if (live != null) {
                VoidCore.LOGGER.info("[voidcore] 当前升级树：gen={} 节点={} 抽样={}",
                        live.generation(),
                        live.validNodes().size(),
                        sampleNotes(live));
                String summary = String.format(Locale.ROOT,
                        "发布成功 generation=%d（原 generation=%d），节点=%d，隔离=%d",
                        live.generation(), previousGeneration, live.validNodes().size(),
                        live.quarantined().size());
                LAST_ATTEMPT.set(new UpgradeLoadReport(
                        UpgradeLoadReport.Outcome.PUBLISHED,
                        previousGeneration, previousAvailable, live.generation(),
                        allErrorDiagnostics, warningDiagnostics, summary));
            }
        } else {
            String summary = String.format(Locale.ROOT,
                    "发布被拒绝，保留现有快照 generation=%d（可用=%s）",
                    previousGeneration, previousAvailable);
            VoidCore.LOGGER.error("[voidcore] 升级树重载被拒绝：{}", summary);
            logErrorDiagnostics(allErrorDiagnostics);
            logWarningDiagnostics(warningDiagnostics);
            LAST_ATTEMPT.set(new UpgradeLoadReport(
                    UpgradeLoadReport.Outcome.REJECTED,
                    previousGeneration, previousAvailable, 0,
                    allErrorDiagnostics, warningDiagnostics, summary));
        }
    }

    private static void logErrorDiagnostics(List<UpgradeDiagnostic> diagnostics) {
        for (UpgradeDiagnostic diagnostic : diagnostics) {
            VoidCore.LOGGER.error("[voidcore]   {}", diagnostic.describe());
        }
    }

    private static void logWarningDiagnostics(List<UpgradeDiagnostic> diagnostics) {
        for (UpgradeDiagnostic diagnostic : diagnostics) {
            VoidCore.LOGGER.warn("[voidcore]   {}", diagnostic.describe());
        }
    }

    private static void logIsolationWarnings(List<UpgradeDiagnostic> diagnostics) {
        for (UpgradeDiagnostic diagnostic : diagnostics) {
            VoidCore.LOGGER.warn("[voidcore]   {}", diagnostic.describe());
        }
    }

    private static List<UpgradeDiagnostic> diagnosticsForIssues(
            List<UpgradeTreeValidator.Issue> issues,
            Map<String, String> quarantined,
            Map<String, NodeOrigin> origins) {
        List<UpgradeDiagnostic> out = new ArrayList<>();
        for (UpgradeTreeValidator.Issue issue : issues) {
            String nodeId = issue.nodeId();
            NodeOrigin origin = nodeId == null ? null : origins.get(nodeId);
            out.add(new UpgradeDiagnostic(
                    UpgradeDiagnostic.Phase.VALIDATION,
                    issue.code(),
                    origin == null ? null : origin.resource(),
                    origin == null ? null : origin.packId(),
                    origin == null ? null : origin.source(),
                    nodeId,
                    fieldForIssue(issue),
                    issue.message(),
                    nodeId != null && quarantined.containsKey(nodeId)));
        }
        return List.copyOf(out);
    }

    private static List<UpgradeDiagnostic> isolationDiagnostics(
            Map<String, String> quarantined,
            Map<String, NodeOrigin> origins) {
        List<UpgradeDiagnostic> out = new ArrayList<>();
        for (Map.Entry<String, String> entry : quarantined.entrySet()) {
            NodeOrigin origin = origins.get(entry.getKey());
            out.add(new UpgradeDiagnostic(
                    UpgradeDiagnostic.Phase.ISOLATION,
                    "ISOLATED",
                    origin == null ? null : origin.resource(),
                    origin == null ? null : origin.packId(),
                    origin == null ? null : origin.source(),
                    entry.getKey(),
                    fieldForIsolationReason(entry.getValue()),
                    entry.getValue(),
                    true));
        }
        return List.copyOf(out);
    }

    @Nullable
    private static String fieldForIsolationReason(@Nullable String reason) {
        if (reason == null) {
            return null;
        }
        if (reason.startsWith("升级效果非法")) {
            return "effects";
        }
        if (reason.startsWith("category 非法")) {
            return "category";
        }
        if (reason.startsWith("依赖链含错误节点")) {
            return "prerequisites";
        }
        return null;
    }

    @Nullable
    private static String fieldForIssue(UpgradeTreeValidator.Issue issue) {
        String code = issue.code();
        String message = issue.message();
        if (code.startsWith("COST_")) {
            Matcher costAt = Pattern.compile("第 (\\d+) 项成本").matcher(message);
            if (costAt.find()) {
                try {
                    int index = Integer.parseInt(costAt.group(1)) - 1;
                    return "costs[" + Math.max(0, index) + "]";
                } catch (NumberFormatException ignored) {
                    // 回退到 costs 字段
                }
            }
            return "costs";
        }
        if (code.startsWith("FACTOR_") || code.equals("UNKNOWN_FACTOR")
                || code.equals("INVALID_FACTOR_OP")) {
            return "effects";
        }
        if (code.startsWith("CATEGORY_")) {
            return "category";
        }
        if (code.startsWith("ERA_ENTRY_")) {
            return "era_entry";
        }
        if (code.equals("ERA_CROSS_WITHOUT_ENTRY")) {
            return "prerequisites";
        }
        if (code.equals("ERA_OR_DEAD")) {
            return "prerequisites.any";
        }
        if (code.startsWith("ERA_")) {
            return "era";
        }
        if (code.startsWith("PREREQ_") || code.equals("DANGLING")
                || code.equals("ENABLED_DEPENDS_DISABLED")
                || code.equals("UNREACHABLE_ENABLED") || code.equals("UNREACHABLE_SAMPLE")
                || code.equals("NOT_UPWARD") || code.equals("CYCLE")
                || code.startsWith("NOT_")) {
            return "prerequisites";
        }
        if (code.startsWith("SOURCE_")) {
            return "source";
        }
        if (code.startsWith("PACING_") || code.equals("NO_BUFFER")) {
            return "pacing";
        }
        if (code.equals("DISABLED_NO_NOTE")) {
            return "note";
        }
        if (code.equals("ROOT_HAS_PRE") || code.equals("NO_PREREQ")
                || code.equals("ORPHAN")) {
            return "prerequisites";
        }
        if (code.equals("ROOT_COUNT")) {
            return "role";
        }
        if (code.equals("LEAF_HAS_CHILD")) {
            return "role";
        }
        return null;
    }

    /**
     * 抽样几个节点的 note 拼成一行，用于「数据确实换了」的肉眼核对。
     *
     * <p>只取前 3 个（按 id 排序，保证每次输出稳定可比），太长会淹没日志。</p>
     */
    private static String sampleNotes(UpgradeTreeSnapshot snapshot) {
        return snapshot.validNodes().stream()
                .sorted(java.util.Comparator.comparing(UpgradeNode::id))
                .limit(3)
                .map(n -> n.id() + "=" + n.note())
                .collect(java.util.stream.Collectors.joining(", "));
    }

    // -----------------------------------------------------------------------
    // 诊断辅助
    // -----------------------------------------------------------------------

    /**
     * 给节点打上正确的 {@code source} —— 这是**隔离机制能否生效的前提**。
     *
     * <p><b>为什么必须在这里做</b>：{@link UpgradeNodeCodec} 反序列化时给 {@code source}
     * 传 {@code null}，{@link UpgradeNode} 的紧凑构造器把它兜底成 {@code "builtin"}。
     * 于是<b>所有</b>节点（包括第三方数据包提供的）都会被
     * {@link UpgradeTreeValidator} 当成内置节点，而隔离逻辑明确「内置节点不隔离」
     * （{@code docs/design/PREREQUISITE_MODEL.md} §7.2：内置出错应整体拒载）。
     *
     * <p>结果是：一个第三方脏数据包会让<b>整棵树</b>校验失败、发布被拒 ——
     * 恰恰违背「坏掉一个附属包不该拖垮整棵树」这条已经定下的原则。
     *
     * <p>{@code Resource#sourcePackId()} 告诉我们这个文件来自哪个包：内置资源来自
     * "vanilla"/模组自身，其余来自数据包。据此区分，Validator 的隔离才有对象可隔离。</p>
     */
    private static UpgradeNode withSource(UpgradeNode node, Resource resource) {
        String packId = resource.sourcePackId();
        String source = sourceForPackId(packId);
        // ⚠ record 不可变 → 只能逐字段重建；**每加一个字段都必须在这里补一行**。
        // 漏一个的后果是静默丢数据：编译器会静默选中 16 参的兼容重载并补 List.of()，
        // 单测也测不到（project 的 test 源集零 MC 依赖，见 build.gradle:34-49，
        // 没有任何测试真的解析过节点 JSON）。症状只会是「升级买了但没效果」。
        // Step 2 遗留缺陷就在这里：本方法曾漏掉 effects。
        return new UpgradeNode(node.id(), node.layer(), node.kind(), node.role(), node.pacing(),
                node.all(), node.any(), node.groups(), node.notNodes(), node.costs(),
                node.enabled(), node.era(), node.eraEntry(),
                node.note(), source, node.effects(), node.categoryRaw());
    }

    /**
     * 判断资源包 ID 是否属于 VoidCore 自身的内置资源。
     *
     * <p><b>目标版本证据（NeoForge 21.1.249 一手源码）</b>：</p>
     * <ul>
     *   <li>{@code Resource#sourcePackId()} 返回 {@code Resource#source().packId()}，
     *       而 {@code PackResources#packId()} 默认返回 {@code location().id()}；</li>
     *   <li>{@code ResourcePackLoader.packFinder} 为每个模组构造
     *       {@code PackLocationInfo("mod/" + modIds)}，因此本模组的服务端数据资源
     *       实际 pack ID 是 {@code mod/voidcore}（子包），而 {@code mod_data} /
     *       {@code mod_resources} 只是无资源的聚合父包；</li>
     *   <li>{@code ServerPacksSource} 的 {@code VANILLA_PACK_INFO} 使用 {@code "vanilla"}；</li>
     *   <li>{@code FolderRepositorySource} 的外部数据包为 {@code file/<name>}。</li>
     * </ul>
     *
     * <p>因此不能只匹配 {@code mod_data}：必须识别目标版本实际携带资源的
     * {@code mod/voidcore} 子包。其它模组的 {@code mod/<other>} 与外部 {@code file/*}
     * 仍归为 {@code datapack:}，第三方隔离语义保持。</p>
     */
    static boolean isBuiltinPack(@Nullable String packId) {
        if (packId == null) {
            return true;
        }
        if (packId.startsWith("vanilla")) {
            return true;
        }
        if (packId.equals("mod_resources") || packId.equals("mod_data")) {
            return true;
        }
        if (packId.startsWith("mod/")) {
            // 同一 jar 可包含多个 modId，ResourcePackLoader 用逗号拼接。
            String rest = packId.substring("mod/".length());
            for (String modId : rest.split(",")) {
                if (VoidCore.MODID.equals(modId.trim())) {
                    return true;
                }
            }
        }
        return false;
    }

    static String sourceForPackId(@Nullable String packId) {
        return isBuiltinPack(packId) ? "builtin" : "datapack:" + packId;
    }

    /** 最近一次重载尝试的结构化报告；尚未执行过时为 {@link Optional#empty()}。 */
    public static Optional<UpgradeLoadReport> lastAttempt() {
        return Optional.ofNullable(LAST_ATTEMPT.get());
    }

    /** 最近一次重载尝试的诊断列表（含解析、校验与被隔离节点明细）。 */
    public static List<UpgradeDiagnostic> lastDiagnostics() {
        UpgradeLoadReport report = LAST_ATTEMPT.get();
        return report == null ? List.of() : report.diagnostics();
    }

    /** 清除最近一次尝试记录（测试与重载生命周期辅助使用）。 */
    public static void clearLastAttempt() {
        LAST_ATTEMPT.set(null);
    }

    /** 最近一次重载尝试的可查询多行文本。 */
    public static String describeDiagnostics() {
        UpgradeLoadReport report = LAST_ATTEMPT.get();
        return report == null ? "升级树：尚无加载尝试记录" : report.describe();
    }

    public static String describeCurrent() {
        UpgradeTreeSnapshot snapshot = UpgradeTreeHolder.current();
        String base;
        if (snapshot == null) {
            base = "升级树：未发布（功能不可用）";
        } else {
            base = String.format("升级树：generation=%d，有效节点=%d，隔离=%d，错误=%d，警告=%d",
                    snapshot.generation(),
                    snapshot.validNodes().size(),
                    snapshot.quarantined().size(),
                    snapshot.errors().size(),
                    snapshot.warnings().size());
        }
        UpgradeLoadReport report = LAST_ATTEMPT.get();
        return report == null ? base : base + "\n最近一次重载：" + report.describe();
    }

    /** 供测试与命令使用：把节点列表按 id 建表（同 id 后者覆盖前者，与 Validator 口径一致）。 */
    static Map<String, UpgradeNode> byId(List<UpgradeNode> nodes) {
        Map<String, UpgradeNode> map = new LinkedHashMap<>();
        for (UpgradeNode n : nodes) {
            if (n != null) {
                map.put(n.id(), n);
            }
        }
        return map;
    }
}


