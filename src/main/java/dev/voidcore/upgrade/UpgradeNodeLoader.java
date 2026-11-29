package dev.voidcore.upgrade;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;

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
 * 实测与源码双重证明（{@code REGISTRY_RELOAD_EXPERIMENT.md}）：原版
 * {@code RegistryDataLoader} 提供的自定义 datapack registry
 * <b>只在世界加载时读取</b>，{@code /reload} 不会重新加载它；而且
 * <b>单个文件解析失败会让整个 registry 抛异常</b>（{@code RegistryDataLoader:152-154}）。
 * 这两条分别违背了「改完 JSON 用 /reload 验证」与「一个坏附属包不该拖垮整棵树」，
 * 所以改由本类直接从 {@link ResourceManager} 读取。
 *
 * <h2>逐文件解析（坏包隔离）</h2>
 * 每个 JSON <b>独立</b> {@code try/catch}：一个文件坏了只记录一条错误，
 * 其余文件照常进候选集。这与 {@code PREREQUISITE_MODEL.md} §7 的分级隔离一致。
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


    /**
     * {@code prepare()} 的产物：候选节点 + 逐文件诊断。
     *
     * @param nodes   解析成功的节点（可能含语义错误，交给 Validator 判定）
     * @param problems 逐文件的解析失败记录（不阻断其它文件）
     */
    public record Prepared(List<UpgradeNode> nodes, List<String> problems) {
    }

    // -----------------------------------------------------------------------
    // prepare：只读、构建候选
    // -----------------------------------------------------------------------

    @Override
    protected Prepared prepare(ResourceManager manager, ProfilerFiller profiler) {
        List<UpgradeNode> nodes = new ArrayList<>();
        List<String> problems = new ArrayList<>();

        // listResources 返回「所有命名空间下、该目录内」的 JSON，且已按数据包优先级合并
        Map<ResourceLocation, Resource> found =
                manager.listResources(DIRECTORY, path -> path.getPath().endsWith(".json"));

        if (found.isEmpty()) {
            problems.add("在 " + DIRECTORY + " 下没找到任何节点 JSON"
                    + "（检查 resource path 或资源是否打包）");
            return new Prepared(List.of(), problems);
        }

        for (Map.Entry<ResourceLocation, Resource> entry : found.entrySet()) {
            ResourceLocation file = entry.getKey();
            String nodeId = idFromPath(file);

            // ★ 逐文件独立 try/catch：一个坏文件不能拖垮其余节点
            try (var reader = entry.getValue().openAsReader()) {
                JsonElement json = JsonParser.parseReader(reader);

                // M2-060：schema_version 是**文件格式元数据**，在进入 model 之前处理。
                // 用户裁决：不进入 UpgradeNode、不参与网络同步、当前不做迁移系统。
                // 缺省按 1 解析（兼容所有既有数据包）；不支持的版本隔离该文件并报告。
                String versionProblem = SchemaVersionCheck.checkText(json.toString());
                if (versionProblem != null) {
                    problems.add(file + "：" + versionProblem);
                    continue;   // 隔离该文件：不进入 nodes，其余节点照常加载
                }

                var result = UpgradeNodeCodec.codecWithId(nodeId).parse(JsonOps.INSTANCE, json);

                if (result.error().isPresent()) {
                    problems.add(file + "：" + result.error().get().message());
                } else {
                    nodes.add(withSource(result.result().orElseThrow(), entry.getValue()));
                }
            } catch (Exception e) {
                problems.add(file + "：" + e.getClass().getSimpleName() + ": " + e.getMessage());
            }
        }

        return new Prepared(List.copyOf(nodes), List.copyOf(problems));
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
        // 1) 逐文件问题：只记日志，不阻断 —— 这些文件压根没进候选集
        if (!prepared.problems().isEmpty()) {
            VoidCore.LOGGER.error("[voidcore] 升级节点加载：{} 个文件解析失败（其余节点照常加载）\n{}",
                    prepared.problems().size(),
                    String.join("\n", prepared.problems().stream().map(s -> "  " + s).toList()));
        }

        if (prepared.nodes().isEmpty()) {
            VoidCore.LOGGER.error("[voidcore] 升级节点加载：没有可用的节点定义，"
                    + "升级树功能将不可用（保留上一份有效快照，若有）");
            return;
        }

        // 2) 语义校验（拓扑/时代/前置/节奏）—— 复用已有 Validator，不重复实现规则
        UpgradeTreeValidator.Result validation = UpgradeTreeValidator.validate(prepared.nodes());

        // 3) 构建候选快照（代数 +1）
        // 注意：这里**不**分配 generation。它表达的是「发布顺序」，必须在
        // UpgradeTreeHolder.publish 的锁内取号，否则并发重载可能乱序（用户裁决 §三.1）。
        // 候选快照先给 0，发布时由 withGeneration 补上真实版本号。
        UpgradeTreeSnapshot candidate =
                UpgradeTreeSnapshot.from(prepared.nodes(), validation, 0);

        if (!candidate.ok()) {
            // 内置内容出错 = 致命（用户裁决 §3）。UpgradeTreeHolder.publish 会拒发并保留旧快照。
            VoidCore.LOGGER.error("[voidcore] 升级节点校验失败：{} 个错误 / {} 个警告 / {} 个隔离",
                    candidate.errors().size(), candidate.warnings().size(),
                    candidate.quarantined().size());
        } else if (!candidate.warnings().isEmpty() || !candidate.quarantined().isEmpty()) {
            VoidCore.LOGGER.warn("[voidcore] 升级节点校验通过，但有 {} 个警告 / {} 个隔离节点",
                    candidate.warnings().size(), candidate.quarantined().size());
            candidate.quarantined().forEach((id, reason) ->
                    VoidCore.LOGGER.warn("[voidcore]   隔离 {}：{}", id, reason));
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
            }
        }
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
     * （{@code PREREQUISITE_MODEL.md} §7.2：内置出错应整体拒载）。
     *
     * <p>结果是：一个第三方脏数据包会让<b>整棵树</b>校验失败、发布被拒 ——
     * 恰恰违背「坏掉一个附属包不该拖垮整棵树」这条已经定下的原则。
     *
     * <p>{@code Resource#sourcePackId()} 告诉我们这个文件来自哪个包：内置资源来自
     * "vanilla"/模组自身，其余来自数据包。据此区分，Validator 的隔离才有对象可隔离。</p>
     */
    private static UpgradeNode withSource(UpgradeNode node, Resource resource) {
        String packId = resource.sourcePackId();
        // 内置 = 模组 jar 内的资源（pack id 为 "mod_resources" 之类）；其余视为数据包
        boolean builtin = packId == null || packId.equals("mod_resources") || packId.startsWith("vanilla");
        String source = builtin ? "builtin" : "datapack:" + packId;
        // ⚠ record 不可变 → 只能逐字段重建；**每加一个字段都必须在这里补一行**。
        // 漏一个的后果是静默丢数据：编译器会静默选中 16 参的兼容重载并补 List.of()，
        // 单测也测不到（project 的 test 源集零 MC 依赖，见 build.gradle:34-49，
        // 没有任何测试真的解析过节点 JSON）。症状只会是「升级买了但没效果」。
        // Step 2 遗留缺陷就在这里：本方法曾漏掉 effects。
        return new UpgradeNode(node.id(), node.layer(), node.kind(), node.role(), node.pacing(),
                node.all(), node.any(), node.groups(), node.notNodes(), node.costs(),
                node.maxLevel(), node.enabled(), node.era(), node.eraEntry(),
                node.note(), source, node.effects(), node.category());
    }


    public static String describeCurrent() {
        UpgradeTreeSnapshot snapshot = UpgradeTreeHolder.current();
        if (snapshot == null) {
            return "升级树：未发布（功能不可用）";
        }
        return String.format("升级树：generation=%d，有效节点=%d，隔离=%d，错误=%d，警告=%d",
                snapshot.generation(),
                snapshot.validNodes().size(),
                snapshot.quarantined().size(),
                snapshot.errors().size(),
                snapshot.warnings().size());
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


