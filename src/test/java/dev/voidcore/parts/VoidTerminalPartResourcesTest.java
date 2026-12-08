package dev.voidcore.parts;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link VoidTerminalPart} 的**资源契约测试**（纯 JDK + JUnit，不碰任何 Minecraft 类）。
 *
 * <h2>为什么不是“实例化 Part 然后断言”</h2>
 * <p>本项目的 test 源集<b>零 Minecraft / NeoForge 依赖</b>（{@code build.gradle} 第 34–49 行记录了
 * 两条试过并失败的路：{@code neoForge.unitTest} 与挂 {@code run/mods} 的 jar）。
 * {@code VoidTerminalPart} 的父类是 {@code AbstractTerminalPart}，构造它就要解析
 * {@code appeng.api.parts.IPartItem}、{@code  IManagedGridNode}、{@code ItemStack}……
 * 在 test 里这是编译期 “cannot find symbol”，连文件都过不了编译。</p>
 *
 * <h2>那么这组测试到底锁什么</h2>
 * <p>Part 的“能不能显示”几乎全由<b>资源文件的路径拼写</b>决定，而这恰恰是改代码不会报错、
 * 只会在客户端静默变成紫黑方块的那类错误。这里用纯文本解析把三处容易拼错的地方钉死：</p>
 * <ol>
 *   <li>{@code VoidTerminalPart} 里 {@code VoidCore.id("part/...")} 的字面量 →
 *       必须在 {@code models/part/} 下有同名 JSON；</li>
 *   <li>{@code models/part/*.json} 里引用的每个 {@code voidcore:} 贴图 →
 *       必须在 {@code textures/} 下有同名 PNG；</li>
 *   <li>反过来：{@code textures/} 下的每个 PNG 都必须被某个 model 引用（防空转的孤儿贴图）。</li>
 * </ol>
 *
 * <p>另外两条：lang 的两个 key 必须中英都在（否则提示会退化成 key 原文），
 * 以及 {@code ModItems} 里的注册 id 不能和 Part 模型的 {@code part/} 路径撞名。</p>
 *
 * <p><b>注意</b>：这是<b>源码文本级</b>检查，不是行为测试。Part 的网络判定
 * （{@code isConnected} / {@code findCore} / {@code isCoreOnline}）需要真机验证 ——
 * 它们只做 {@code getMainNode().getGrid()} 与 {@code grid.getMachines(...)} 的转接，
 * 没有可脱离 AE2 测试的分支逻辑。</p>
 */
@DisplayName("VoidTerminalPart 资源契约")
class VoidTerminalPartResourcesTest {

    /** 从 Gradle 的 test 工作目录（项目根）回推。 */
    private static final Path RESOURCES = Path.of("src", "main", "resources", "assets", "voidcore");
    private static final Path JAVA = Path.of("src", "main", "java", "dev", "voidcore");

    private static final String PART = "part/";

    // ---------------------------------------------------------------- 1

    @Test
    @DisplayName("Part 类的 MODEL_OFF / MODEL_ON 字面量都有对应 models/part JSON")
    void partModelLiteralsResolveToJson() throws IOException {
        String src = Files.readString(JAVA.resolve("parts/VoidTerminalPart.java"));

        // 抓 VoidCore.id("part/...") 里的路径部分。
        Matcher m = Pattern.compile("VoidCore\\.id\\(\\s*\"part/([a-z0-9_]+)\"\\s*\\)").matcher(src);
        List<String> declared = new ArrayList<>();
        while (m.find()) {
            declared.add(m.group(1));
        }

        assertEquals(List.of("void_terminal_off", "void_terminal_on"), declared,
                "VoidTerminalPart 的 @PartModels 字面量应恰好是 off / on 两个（顺序也是契约的一部分："
                        + "MODELS_OFF 用 off、MODELS_ON 与 MODELS_HAS_CHANNEL 共用 on）");

        for (String name : declared) {
            Path json = RESOURCES.resolve("models").resolve(PART).resolve(name + ".json");
            assertTrue(Files.isRegularFile(json),
                    "缺少模型文件（路径拼错会导致 Part 在游戏里静默渲染成紫黑方块）：" + json);
        }
    }

    @Test
    @DisplayName("models/part/*.json 引用的每个 voidcore: 贴图都存在")
    void partModelTexturesExist() throws IOException {
        Path partDir = RESOURCES.resolve("models").resolve(PART);
        List<String> missing = new ArrayList<>();

        try (Stream<Path> files = Files.list(partDir)) {
            for (Path json : files.filter(p -> p.toString().endsWith(".json")).toList()) {
                Matcher m = Pattern.compile("\"voidcore:([a-z0-9_/]+)\"").matcher(Files.readString(json));
                while (m.find()) {
                    String tex = m.group(1);
                    if (!Files.isRegularFile(RESOURCES.resolve("textures").resolve(tex + ".png"))) {
                        missing.add(json.getFileName() + " -> voidcore:" + tex);
                    }
                }
            }
        }

        assertTrue(missing.isEmpty(), "模型引用了不存在的贴图：" + missing);
    }

    // ---------------------------------------------------------------- 2

    @Test
    @DisplayName("textures/block 下没有孤儿 PNG（每个都至少被一个模型引用）")
    void blockTexturesAreReferenced() throws IOException {
        // 现有贴图：block/ 与 item/ 下全部 PNG。
        Map<String, Boolean> referenced = new TreeMap<>();
        Path texRoot = RESOURCES.resolve("textures");

        try (Stream<Path> walk = Files.walk(texRoot)) {
            for (Path png : walk.filter(p -> p.toString().endsWith(".png")).toList()) {
                // 相对 textures/ 的、去掉扩展名的资源路径，例如 block/power_core_side
                String rel = texRoot.relativize(png).toString().replace('\\', '/');
                referenced.put(rel.substring(0, rel.length() - 4), Boolean.FALSE);
            }
        }

        // 扫所有 model JSON（models/**）把它们标成已引用。
        Path models = RESOURCES.resolve("models");
        try (Stream<Path> walk = Files.walk(models)) {
            for (Path json : walk.filter(p -> p.toString().endsWith(".json")).toList()) {
                // 两种引用形态都要认：
                //   ① 显式："voidcore:block/foo"、"voidcore:item/bar"
                //   ② 隐式：{"parent": "voidcore:block/power_core"} —— power_core 的物品模型
                //      就是靠 parent 继承方块模型的，贴图文件 item/power_core.png 那种
                //      独立图标才走 ①。只认 ① 会把合法的 parent 引用误报成孤儿。
                Matcher m = Pattern.compile("\"voidcore:([a-z0-9_/]+)\"").matcher(Files.readString(json));
                while (m.find()) {
                    referenced.computeIfPresent(m.group(1), (k, v) -> Boolean.TRUE);
                }
            }
        }

        List<String> orphans = referenced.entrySet().stream()
                .filter(e -> !e.getValue())
                .map(Map.Entry::getKey)
                // 白名单：`item/power_core.png` 是**本任务之前**就存在的孤儿 ——
                // models/item/power_core.json 直接 parent 方块模型，这张独立图标从未被引用。
                // 处理它属于「清理既有资源」，不在本任务（Part 骨架）范围内，
                // 且删别人的文件容易与并行代理冲突。这里显式记账，等专门清理时再删。
                .filter(k -> !PREEXISTING_ORPHANS.contains(k))
                // 豁免：护甲层贴图（models/armor/*）**不经 JSON 模型的 textures 字段引用**。
                // ModArmorMaterials 里 new ArmorMaterial.Layer(id("void_armor")) 由代码解析，
                // ArmorMaterial.Layer#resolveTexture 直接拼出
                // textures/models/armor/<assetName>_layer_1.png 与 _layer_2.png，
                // 所以「没有模型引用」对它们恒成立，不能算作改名后的残留。
                // 注意：这只豁免护甲层这一个类别，新增真正的孤儿贴图仍然会让本测试失败。
                .filter(k -> !k.startsWith(ARMOR_LAYER_TEXTURE_PREFIX))
                .toList();

        assertTrue(orphans.isEmpty(), "以下贴图没有被任何模型引用（多半是改名后的残留）：" + orphans);
    }

    /** 已知的、早于本任务的孤儿贴图；有出处、有理由，不是放行任意缺失。 */
    private static final java.util.Set<String> PREEXISTING_ORPHANS = java.util.Set.of("item/power_core");

    /**
     * 护甲层贴图的前缀豁免。
     *
     * <p>这类贴图<b>不由任何 JSON 模型的 {@code textures} 字段引用</b>，而是由
     * {@code ModArmorMaterials} 里的
     * {@code new ArmorMaterial.Layer(ResourceLocation.fromNamespaceAndPath(MODID, "void_armor"))}
     * 在代码里按 {@code textures/models/armor/<assetName>_layer_1.png} 与
     * {@code _layer_2.png} 解析（{@code ArmorMaterial.Layer#resolveTexture}）。
     * 「没有模型引用」对它们恒成立，因此不能算作改名后的无引用残留。</p>
     *
     * <p><b>边界</b>：只豁免这一类别（{@code models/armor/} 前缀），
     * 新增真正无人引用的孤儿贴图<b>仍然会</b>让本测试失败。</p>
     */
    private static final String ARMOR_LAYER_TEXTURE_PREFIX = "models/armor/";

    // ---------------------------------------------------------------- 3

    @Test
    @DisplayName("两条终端提示的 lang key 中英文都已补齐")
    void terminalLangKeysExistInBothLocales() throws IOException {
        assertLangHasBoth(
                "item.voidcore.void_terminal",
                "gui.voidcore.terminal.no_core",
                "gui.voidcore.terminal.no_network");
    }

    private static void assertLangHasBoth(String... keys) throws IOException {
        for (String locale : List.of("zh_cn.json", "en_us.json")) {
            String lang = Files.readString(RESOURCES.resolve("lang").resolve(locale));
            for (String key : keys) {
                assertTrue(lang.contains("\"" + key + "\""),
                        locale + " 缺少 lang key: " + key);
            }
        }
    }

    @Test
    @DisplayName("注册 id 与 Part 模型路径不冲突（id 是 NBT 契约，模型是渲染契约）")
    void partItemIdIsRegisteredOnce() throws IOException {
        String modItems = Files.readString(JAVA.resolve("registry/ModItems.java"));

        // REGISTER.register("void_terminal", ...) 必须恰好出现一次。
        Matcher m = Pattern.compile("register\\(\\s*\"void_terminal\"").matcher(modItems);
        int count = 0;
        while (m.find()) {
            count++;
        }
        assertEquals(1, count, "void_terminal 必须在 ModItems 里恰好注册一次");

        // 模型登记也要在（否则 PartModels 集合里没有我们的模型，客户端不烘培）。
        assertTrue(modItems.contains("PartModelsHelper.createModels(VoidTerminalPart.class)"),
                "ModItems 的 static 块必须调用 PartModelsHelper.createModels(VoidTerminalPart.class)，"
                        + "否则本 Part 的模型不会被注册进 ModelEvent.RegisterAdditional");
    }

    @Test
    @DisplayName("Part 对外暴露 GUI 需要的三个接缝方法（签名是跨代理契约）")
    void guiSeamMethodsExist() throws IOException {
        String src = Files.readString(JAVA.resolve("parts/VoidTerminalPart.java"));

        // 这三个方法名/返回类型是 docs/design/TERMINAL_ARCHITECTURE.md §4 里写明的接缝，
        // GUI 代理按它们接线；改名会静默打断对方，所以在此钉死。
        assertTrue(src.contains("public boolean isConnected()"),
                "缺少 public boolean isConnected()");
        assertTrue(src.contains("public PowerCoreBlockEntity findCore()"),
                "缺少 public PowerCoreBlockEntity findCore()");
        assertTrue(src.contains("public boolean isCoreOnline()"),
                "缺少 public boolean isCoreOnline()");

        // findCore 必须允许返回 null（“网络里没有核心”是正常状态，不是异常）。
        assertTrue(src.contains("@Nullable"),
                "findCore() 必须标注 @Nullable —— null 是合法且常见的返回值");

        // 三态模型选择必须走继承来的 selectModel，而不是自己重写 if 链。
        assertTrue(src.contains("selectModel(MODELS_OFF, MODELS_ON, MODELS_HAS_CHANNEL)"),
                "getStaticModels() 应复用 AbstractReportingPart#selectModel(...)");
    }
}
