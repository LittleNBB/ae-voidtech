package dev.voidcore.upgrade;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;

import dev.voidcore.VoidCore;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;

/**
 * **启动自检**：把 {@code data/voidcore/voidcore/upgrade_node/**\/*.json} 逐个解析成
 * {@link UpgradeNode}，失败就大声报错。
 *
 * <p><b>为什么需要它</b>：{@link UpgradeNodeCodec} 依赖 Minecraft 的 {@code Codec} / GSON，
 * 而项目的 test 源集是**纯 JDK + JUnit**（这条约束踩过两次坑，见 {@code build.gradle} 的注释）。
 * 也就是说，JSON 写得对不对<b>没法用单测验证</b>。于是改成运行时自检：
 * 服务器启动 / {@code /reload} 时真的读一遍文件、真的走一遍 Codec。</p>
 *
 * <p><b>为什么不直接靠数据包注册表</b>：注册表的解析失败日志混在 MC 自己的加载流程里，
 * 而且一旦某个文件坏了，定位要靠翻日志。这里额外做一遍，能给出「哪个文件、哪一行、什么字段」
 * 这类可直接行动的信息 —— 特别是整合包作者改错 JSON 时最需要。</p>
 *
 * <p><b>它不是注册表的替代品</b>：本类只做「能不能解析」的检查，不把结果交给游戏用。
 * 真正的节点数据由 {@code ModUpgradeNodes} 的 datapack registry 提供。</p>
 */
public final class UpgradeNodeSelfCheck extends SimplePreparableReloadListener<List<UpgradeNodeSelfCheck.Parsed>> {

    /** 注册表的数据目录：{@code data/<ns>/<registryPath>/}。 */
    public static final String DIRECTORY = "voidcore/upgrade_node";

    /**
     * 单个文件的解析结果。
     *
     * @param file  相对路径（用于报错定位）
     * @param node  解析成功的节点（失败时 {@code null}）
     * @param error 失败原因（成功时 {@code null}）
     */
    public record Parsed(String file, UpgradeNode node, String error) {
        public boolean ok() {
            return node != null;
        }
    }

    @Override
    protected List<Parsed> prepare(ResourceManager manager, ProfilerFiller profiler) {
        List<Parsed> out = new ArrayList<>();

        // listResources 给出「所有命名空间下、该目录内」的 json 文件
        var resources = manager.listResources(DIRECTORY,
                path -> path.getPath().endsWith(".json"));

        for (var entry : resources.entrySet()) {
            ResourceLocation file = entry.getKey();
            Resource resource = entry.getValue();
            // 由文件路径推导节点 id：去掉目录前缀与 .json 后缀
            String path = file.getPath();
            String prefix = DIRECTORY + "/";
            String nodePath = path.startsWith(prefix) ? path.substring(prefix.length()) : path;
            String nodeId = file.getNamespace() + ":" + nodePath.replaceAll("\\.json$", "");

            try (var reader = resource.openAsReader()) {
                JsonElement json = com.google.gson.JsonParser.parseReader(reader);
                // 用 codecWithId 注入由路径推导的 id —— JSON 里本来就不写 id
                var result = UpgradeNodeCodec.codecWithId(nodeId)
                        .parse(JsonOps.INSTANCE, json);

                if (result.error().isPresent()) {
                    out.add(new Parsed(file.toString(), null,
                            "解析失败：" + result.error().get().message()));
                } else {
                    out.add(new Parsed(file.toString(), result.result().orElseThrow(), null));
                }
            } catch (Exception e) {
                out.add(new Parsed(file.toString(), null,
                        "读取/解析异常：" + e.getClass().getSimpleName() + ": " + e.getMessage()));
            }
        }

        // 一条都没找到 = 数据目录写错或资源没打包，这比「某个文件坏了」更严重
        if (out.isEmpty()) {
            out.add(new Parsed("(none)", null,
                    "在 " + DIRECTORY + " 下没找到任何节点 JSON —— 检查 resource path 是否正确"));
        }
        return out;
    }

    @Override
    protected void apply(List<Parsed> parsed, ResourceManager manager, ProfilerFiller profiler) {
        int ok = 0;
        List<String> failures = new ArrayList<>();
        for (Parsed p : parsed) {
            if (p.ok()) {
                ok++;
            } else {
                failures.add("  [" + p.file() + "] " + p.error());
            }
        }

        if (failures.isEmpty()) {
            VoidCore.LOGGER.info("[voidcore] 升级节点自检通过：{} 个节点全部可解析", ok);
        } else {
            // 用 error 而不是 warn：数据包坏了不该被忽略
            VoidCore.LOGGER.error("[voidcore] 升级节点自检：{} 个成功，{} 个失败\n{}",
                    ok, failures.size(), String.join("\n", failures));
        }
    }
}
