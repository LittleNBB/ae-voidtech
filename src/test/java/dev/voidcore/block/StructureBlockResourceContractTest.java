package dev.voidcore.block;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 中央球体五种结构方块的**资源契约测试**（纯 JDK + JUnit，不碰任何 Minecraft 类）。
 *
 * <h2>为什么是源码文本级检查</h2>
 * <p>本项目 test 源集<b>零 Minecraft / NeoForge 依赖</b>（{@code build.gradle:34-49} 记录了
 * 两次失败尝试）。实例化 {@code Block} 就要解析 {@code BlockBehaviour.Properties}、
 * {@code MapCodec}……在 test 里是编译期 "cannot find symbol"。
 * 所以这里锁的是「改代码不会报错、只会在游戏里静默失效」的那几类资源接线错误。</p>
 *
 * <h2>锁住的八条（每条都对应一种真实会犯的错）</h2>
 * <ol>
 *   <li>五个 id 在 {@code ModBlocks} 各注册恰好一次（漏注册 → 方块不存在）；</li>
 *   <li>{@code power_core} 仍只注册一次，且 {@code ModBlocks} 里没有 {@code void_core} 方块注册
 *       —— 防「重复注册一个新核心」（任务书明令禁止）；</li>
 *   <li>blockstate / block 模型 / item 模型 / 战利品表 四个文件都在
 *       （少一个 → 游戏里紫黑方块或挖了不掉）；</li>
 *   <li>五个 id 都在 {@code mineable/pickaxe} 标签里。
 *       <b>这条最贵</b>：方块属性要求「必须正确工具」，而「哪种工具算正确」由标签决定，
 *       两者缺一就<b>永远不掉落</b>，而且挖得动、看起来完全正常；</li>
 *   <li>五个 id 在中英 lang 都有 {@code block.voidcore.<id>}
 *       （BlockItem 的显示名直接委托方块，见 {@code BlockItem.java:186-187}）；</li>
 *   <li>五个 id 在 {@code ModItems} 以 {@code BlockItem} 注册恰好一次
 *       （没有 BlockItem → 拿不到手里、也进不了创造页）；</li>
 *   <li>五个 id 在 {@code ModCreativeTabs} 被 {@code output.accept} 一次。
 *       用户裁决「暂时只从创造模式物品栏获得」，所以这是<b>唯一</b>获取入口，
 *       漏了就等于这五个方块完全拿不到；</li>
 *   <li>{@code ModBlockEntities} 不出现这五个 id
 *       （任务书明令「不要为结构方块创建不必要的 BlockEntity」）。</li>
 * </ol>
 *
 * <p><b>不证明什么</b>：不证明注册真的绑定成功、不证明模型真的烘培、不证明
 * {@code render_type: translucent} 在客户端生效。那些只能实机验证。</p>
 */
@DisplayName("中央球体结构方块资源契约")
class StructureBlockResourceContractTest {

    /** 从 Gradle 的 test 工作目录（项目根）回推。 */
    private static final Path RESOURCES = Path.of("src", "main", "resources");
    private static final Path ASSETS = RESOURCES.resolve("assets").resolve("voidcore");
    private static final Path JAVA = Path.of("src", "main", "java", "dev", "voidcore");

    /** 本任务的五个新方块，顺序与 {@code ModBlocks} 里的声明顺序一致。 */
    private static final List<String> NEW_BLOCKS = List.of(
            "void_dome_panel",
            "void_membrane",
            "void_lattice",
            "void_stabilizer",
            "void_convergence_node");

    // ---------------------------------------------------------------- 1 / 2

    @Test
    @DisplayName("五个结构方块在 ModBlocks 各注册一次；核心仍只有一个，未重复注册")
    void blocksRegisteredExactlyOnce() throws IOException {
        String src = Files.readString(JAVA.resolve("registry/ModBlocks.java"));

        for (String id : NEW_BLOCKS) {
            assertEquals(1, countMatches(src, "REGISTER\\.register\\(\\s*\"" + id + "\""),
                    "方块 id \"" + id + "\" 必须在 ModBlocks 里恰好注册一次"
                            + "（0 次 = 方块不存在；>1 = 重复注册会让注册事件抛错）");
        }

        // 任务书第四节明令「不得重复注册一个新的虚空核心」。
        // 核心方块是 power_core；void_core 现在是材料物品，ModBlocks 里不该出现它。
        assertEquals(1, countMatches(src, "REGISTER\\.register\\(\\s*\"power_core\""),
                "power_core 必须仍恰好注册一次（这是既有核心，不得改动或重复注册）");
        assertEquals(0, countMatches(src, "REGISTER\\.register\\(\\s*\"void_core\""),
                "ModBlocks 里不得出现 void_core 的方块注册 —— "
                        + "2026-12-03 用户裁决后它是材料物品，注册在 ModItems 里");
    }

    // ---------------------------------------------------------------- 3

    @Test
    @DisplayName("每个方块的四类资源文件都在（blockstate/block 模型/item 模型/战利品表）")
    void allResourceFilesExist() {
        List<String> missing = new ArrayList<>();
        for (String id : NEW_BLOCKS) {
            checkFile(missing, ASSETS.resolve("blockstates").resolve(id + ".json"), "blockstate");
            checkFile(missing, ASSETS.resolve("models/block").resolve(id + ".json"), "block 模型");
            checkFile(missing, ASSETS.resolve("models/item").resolve(id + ".json"), "item 模型");
            checkFile(missing, RESOURCES.resolve("data/voidcore/loot_table/blocks").resolve(id + ".json"),
                    "战利品表（注意 1.21 是 loot_table 单数，写成 loot_tables 游戏读不到）");
        }
        assertTrue(missing.isEmpty(), "缺少资源文件：" + missing);
    }

    // ---------------------------------------------------------------- 4

    @Test
    @DisplayName("五个方块都在 mineable/pickaxe 里（必须镐 + 缺标签 = 永远不掉落）")
    void allInPickaxeTag() throws IOException {
        String tag = Files.readString(
                RESOURCES.resolve("data/minecraft/tags/block/mineable/pickaxe.json"));

        for (String id : NEW_BLOCKS) {
            assertTrue(tag.contains("\"voidcore:" + id + "\""),
                    "mineable/pickaxe 缺少 voidcore:" + id
                            + "。五个方块都设了 requiresCorrectToolForDrops()，"
                            + "而「哪种工具算正确」完全由这个标签决定 —— 缺了它，方块挖得动但永远不掉落，"
                            + "且游戏里不会有任何报错");
        }
        // 既有核心必须保留在标签里（本轮不得动它）
        assertTrue(tag.contains("\"voidcore:power_core\""),
                "power_core 必须仍在 mineable/pickaxe 里 —— 本轮不得改动既有核心的资源");
    }

    // ---------------------------------------------------------------- 5

    @Test
    @DisplayName("五个方块的中英语言键都齐全")
    void langKeysExistInBothLocales() throws IOException {
        List<String> missing = new ArrayList<>();
        for (String locale : List.of("zh_cn.json", "en_us.json")) {
            String lang = Files.readString(ASSETS.resolve("lang").resolve(locale));
            for (String id : NEW_BLOCKS) {
                String key = "block.voidcore." + id;
                if (!lang.contains("\"" + key + "\"")) {
                    missing.add(locale + " -> " + key);
                }
            }
        }
        assertTrue(missing.isEmpty(),
                "缺少语言键（BlockItem 的显示名直接委托方块的 descriptionId，所以只认 block.* 这一份）："
                        + missing);
    }

    // ---------------------------------------------------------------- 6 / 7

    @Test
    @DisplayName("五个 BlockItem 各注册一次，且都在创造模式物品栏里")
    void blockItemsRegisteredAndInCreativeTab() throws IOException {
        String items = Files.readString(JAVA.resolve("registry/ModItems.java"));
        String tab = Files.readString(JAVA.resolve("registry/ModCreativeTabs.java"));

        List<String> problems = new ArrayList<>();
        for (String id : NEW_BLOCKS) {
            if (countMatches(items, "REGISTER\\.register\\(\\s*\"" + id + "\"") != 1) {
                problems.add("ModItems 未恰好注册一次 " + id);
            }
            if (countMatches(tab, "output\\.accept\\(\\s*ModItems\\." + upper(id) + "\\.get\\(\\)\\)") != 1) {
                problems.add("ModCreativeTabs 未恰好 accept 一次 " + upper(id));
            }
        }
        assertTrue(problems.isEmpty(),
                "问题：" + problems
                        + "。用户裁决「五种结构方块暂时只从创造模式物品栏获得」，"
                        + "创造页是唯一获取入口，漏了就等于玩家完全拿不到；"
                        + "缺 BlockItem 则连拿在手里都不行");
    }

    // ---------------------------------------------------------------- 8

    @Test
    @DisplayName("没给结构方块建 BlockEntity")
    void noBlockEntityCreated() throws IOException {
        String be = Files.readString(JAVA.resolve("registry/ModBlockEntities.java"));

        for (String id : NEW_BLOCKS) {
            assertFalse(be.contains("\"" + id + "\""),
                    "ModBlockEntities 不应出现 " + id
                            + " —— 任务书明令「不要为五种结构方块创建不必要的 BlockEntity」。"
                            + "它们是纯结构组件，没有每 tick 状态");
        }
        // 既有核心的 BE 必须原样保留
        assertTrue(be.contains("\"power_core\""),
                "power_core 的 BlockEntityType 必须保留 —— 本轮不得改动既有核心");
    }

    // ---------------------------------------------------------------- 附：渲染层

    @Test
    @DisplayName("界膜模型声明 translucent 渲染层，其余四个走默认")
    void membraneDeclaresTranslucentRenderType() throws IOException {
        String membrane = Files.readString(ASSETS.resolve("models/block/void_membrane.json"));
        assertTrue(membrane.contains("\"render_type\": \"minecraft:translucent\""),
                "虚空界膜必须在其模型 JSON 里声明 render_type = minecraft:translucent。"
                        + "Java 侧只负责遮挡语义（TransparentBlock），"
                        + "「看起来半透明」完全由这个字段决定（NeoForge 在 "
                        + "ExtendedBlockModelDeserializer 里读它）。缺了这一行，界膜会渲染成不透明实心块");

        // 其余四个不该声明渲染层（走默认 solid），防止误抄模板
        for (String id : NEW_BLOCKS) {
            if (id.equals("void_membrane")) {
                continue;
            }
            String model = Files.readString(ASSETS.resolve("models/block").resolve(id + ".json"));
            assertFalse(model.contains("render_type"),
                    id + " 是普通不透明方块，模型里不应写 render_type");
        }
    }

    @Test
    @DisplayName("五个 block 模型引用的贴图都存在")
    void blockModelTexturesExist() throws IOException {
        List<String> missing = new ArrayList<>();
        for (String id : NEW_BLOCKS) {
            Path model = ASSETS.resolve("models/block").resolve(id + ".json");
            Matcher m = Pattern.compile("\"voidcore:block/([a-z0-9_]+)\"").matcher(Files.readString(model));
            int found = 0;
            while (m.find()) {
                found++;
                String tex = m.group(1);
                Path png = ASSETS.resolve("textures/block").resolve(tex + ".png");
                if (!Files.isRegularFile(png)) {
                    missing.add(id + " -> voidcore:block/" + tex);
                }
            }
            if (found == 0) {
                missing.add(id + " 的模型没有引用任何 voidcore:block 贴图（多写了命名空间？）");
            }
        }
        assertTrue(missing.isEmpty(), "模型引用了不存在的贴图：" + missing);
    }

    // ---------------------------------------------------------------- 工具

    /** {@code void_dome_panel} → {@code VOID_DOME_PANEL}，与 ModItems 的常量名一致。 */
    private static String upper(String id) {
        return id.toUpperCase(java.util.Locale.ROOT);
    }

    private static int countMatches(String haystack, String regex) {
        Matcher m = Pattern.compile(regex).matcher(haystack);
        int n = 0;
        while (m.find()) {
            n++;
        }
        return n;
    }

    private static void checkFile(List<String> missing, Path path, String what) {
        if (!Files.isRegularFile(path)) {
            missing.add(what + ": " + path);
        }
    }

    /** 占位：确保 {@link Stream} 导入被用到（保持与既有测试文件的写法一致）。 */
    @SuppressWarnings("unused")
    private static long countFiles(Path dir) throws IOException {
        try (Stream<Path> s = Files.list(dir)) {
            return s.count();
        }
    }
}
