package dev.voidcore.block;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 物质转化端口的资源 / 研究条件 / 旧路保持契约测试（纯 JDK + JUnit，不碰 Minecraft 类）。
 *
 * <p>与 {@link StructureBlockResourceContractTest} 同一套做法：test 源集零 MC 依赖，
 * 这里只锁「改代码不报错、只在游戏里静默失效」的接线错误，以及本次改动的关键不变量。</p>
 */
@DisplayName("物质转化端口资源与研究契约")
class MatterPortResourceContractTest {

    private static final Path RESOURCES = Path.of("src", "main", "resources");
    private static final Path ASSETS = RESOURCES.resolve("assets").resolve("voidcore");
    private static final Path DATA = RESOURCES.resolve("data").resolve("voidcore");
    private static final Path JAVA = Path.of("src", "main", "java", "dev", "voidcore");

    @Test
    @DisplayName("端口五类资源文件齐全")
    void resourceFilesExist() {
        List<String> missing = new ArrayList<>();
        check(missing, ASSETS.resolve("blockstates/matter_conversion_port.json"));
        check(missing, ASSETS.resolve("models/block/matter_conversion_port.json"));
        check(missing, ASSETS.resolve("models/item/matter_conversion_port.json"));
        check(missing, DATA.resolve("recipe/matter_conversion_port.json"));
        check(missing, DATA.resolve("loot_table/blocks/matter_conversion_port.json"));
        assertTrue(missing.isEmpty(), "缺少端口资源文件：" + missing);
    }

    @Test
    @DisplayName("方块状态与模型接线：cube_bottom_top，顶底汇流节点、侧面衬板")
    void blockstateAndModelWiring() throws IOException {
        String blockstate = Files.readString(ASSETS.resolve("blockstates/matter_conversion_port.json"));
        assertTrue(blockstate.contains("\"model\": \"voidcore:block/matter_conversion_port\""),
                "blockstate 必须指向 voidcore:block/matter_conversion_port");

        String model = Files.readString(ASSETS.resolve("models/block/matter_conversion_port.json"));
        assertTrue(model.contains("\"parent\": \"minecraft:block/cube_bottom_top\""),
                "端口模型必须走 cube_bottom_top");
        assertTrue(model.contains("\"top\": \"voidcore:block/matter_conversion_junction\""),
                "顶面必须用物质转换汇流节点纹理");
        assertTrue(model.contains("\"bottom\": \"voidcore:block/matter_conversion_junction\""),
                "底面必须用物质转换汇流节点纹理");
        assertTrue(model.contains("\"side\": \"voidcore:block/matter_conversion_infill\""),
                "侧面必须用衬板纹理");

        assertTrue(Files.isRegularFile(ASSETS.resolve("textures/block/matter_conversion_junction.png")),
                "必须复用既有汇流节点贴图，不得新增美术");
        assertTrue(Files.isRegularFile(ASSETS.resolve("textures/block/matter_conversion_infill.png")),
                "必须复用既有衬板贴图，不得新增美术");

        String item = Files.readString(ASSETS.resolve("models/item/matter_conversion_port.json"));
        assertTrue(item.contains("\"parent\": \"voidcore:block/matter_conversion_port\""),
                "物品模型必须继承方块模型");
    }

    @Test
    @DisplayName("无序配方：衬板 + 汇流节点 + fluix_crystal 合成 1 端口")
    void shapelessRecipe() throws IOException {
        String recipe = Files.readString(DATA.resolve("recipe/matter_conversion_port.json"));
        assertTrue(recipe.contains("\"type\": \"minecraft:crafting_shapeless\""),
                "配方必须是无序合成");
        assertTrue(recipe.contains("\"item\": \"voidcore:matter_conversion_infill\""),
                "配方必须含一块衬板");
        assertTrue(recipe.contains("\"item\": \"voidcore:matter_conversion_junction\""),
                "配方必须含一块转换汇流节点");
        assertTrue(recipe.contains("\"item\": \"ae2:fluix_crystal\""),
                "配方必须含一个 ae2:fluix_crystal");
        assertTrue(recipe.contains("\"id\": \"voidcore:matter_conversion_port\""),
                "产物必须是物质转化端口");
        assertTrue(recipe.contains("\"count\": 1"), "产物数量必须是 1");
    }

    @Test
    @DisplayName("掉落表：掉自身且保留爆炸判定；镐标签包含端口")
    void lootAndPickaxeTag() throws IOException {
        String loot = Files.readString(DATA.resolve("loot_table/blocks/matter_conversion_port.json"));
        assertTrue(loot.contains("\"name\": \"voidcore:matter_conversion_port\""),
                "端口必须掉落自身");
        assertTrue(loot.contains("\"minecraft:survives_explosion\""),
                "掉落表必须保留爆炸判定");

        String tag = Files.readString(RESOURCES.resolve("data/minecraft/tags/block/mineable/pickaxe.json"));
        assertTrue(tag.contains("\"voidcore:matter_conversion_port\""),
                "端口必须进 mineable/pickaxe，否则设了 requiresCorrectToolForDrops 却永不掉落");
    }

    @Test
    @DisplayName("注册恰好一次、进创造页、且不建 BlockEntity")
    void registrationAndCreativeTab() throws IOException {
        String blocks = Files.readString(JAVA.resolve("registry/ModBlocks.java"));
        String items = Files.readString(JAVA.resolve("registry/ModItems.java"));
        String tab = Files.readString(JAVA.resolve("registry/ModCreativeTabs.java"));
        String be = Files.readString(JAVA.resolve("registry/ModBlockEntities.java"));

        assertTrue(blocks.contains("REGISTER.register(\"matter_conversion_port\""),
                "ModBlocks 必须注册物质转化端口");
        assertTrue(items.contains("REGISTER.register(\"matter_conversion_port\""),
                "ModItems 必须注册端口的 BlockItem");
        assertTrue(tab.contains("output.accept(ModItems.MATTER_CONVERSION_PORT.get())"),
                "创造页必须包含端口");
        assertFalse(be.contains("matter_conversion_port"),
                "端口不得注册 BlockEntity（无独立 BE）");
    }

    @Test
    @DisplayName("中英语言键齐全（方块名 + 三节点 name/effect）")
    void langKeys() throws IOException {
        List<String> missing = new ArrayList<>();
        List<String> keys = List.of(
                "block.voidcore.matter_conversion_port",
                "voidcore.upgrade.matter_port_item.name",
                "voidcore.upgrade.matter_port_item.effect",
                "voidcore.upgrade.matter_port_fluid.name",
                "voidcore.upgrade.matter_port_fluid.effect",
                "voidcore.upgrade.matter_port_chemical.name",
                "voidcore.upgrade.matter_port_chemical.effect",
                "voidcore.msg.upgrade.matter_port_required");
        for (String locale : List.of("zh_cn.json", "en_us.json")) {
            String lang = Files.readString(ASSETS.resolve("lang").resolve(locale));
            for (String key : keys) {
                if (!lang.contains("\"" + key + "\"")) {
                    missing.add(locale + " -> " + key);
                }
            }
        }
        assertTrue(missing.isEmpty(), "缺少语言键：" + missing);
    }

    @Test
    @DisplayName("三个研究节点：layer 29 / system / branch / era 2 / 32 钻石 / 正确前置")
    void researchNodeSchema() throws IOException {
        Path dir = DATA.resolve("voidcore/upgrade_node");
        record Spec(String id, String oldNode) {
        }
        List<Spec> specs = List.of(
                new Spec("matter_port_item", "ae_extract"),
                new Spec("matter_port_fluid", "fluid_input"),
                new Spec("matter_port_chemical", "chemical_input"));
        List<String> problems = new ArrayList<>();
        for (Spec spec : specs) {
            String json = Files.readString(dir.resolve(spec.id() + ".json"));
            requireContains(problems, spec.id(), json, "\"layer\": 29");
            requireContains(problems, spec.id(), json, "\"kind\": \"system\"");
            requireContains(problems, spec.id(), json, "\"role\": \"branch\"");
            requireContains(problems, spec.id(), json, "\"era\": 2");
            requireContains(problems, spec.id(), json, "\"tag\": \"c:gems/diamond\"");
            requireContains(problems, spec.id(), json, "\"count\": 32");
            requireContains(problems, spec.id(), json, "\"era2_entry\"");
            requireContains(problems, spec.id(), json, "\"" + spec.oldNode() + "\"");
        }
        assertTrue(problems.isEmpty(), "研究节点定义问题：" + problems);
    }

    @Test
    @DisplayName("旧蓝图保持不变：端口不进必需格位，衬板仍是可选装饰")
    void blueprintUnchanged() throws IOException {
        String source = Files.readString(JAVA.resolve("structure/StructureBlueprint.java"));

        int requiredCase = source.indexOf("case MATTER_CONVERSION_RING -> List.of(");
        assertTrue(requiredCase >= 0, "必须仍存在 MATTER_CONVERSION_RING 的必需方块表");
        String requiredWindow = source.substring(requiredCase, requiredCase + 700);
        for (String id : List.of("MATTER_CONVERSION_CONTROLLER", "MATTER_CONVERSION_RAIL",
                "MATTER_CONVERSION_COIL", "MATTER_CONVERSION_LENS",
                "MATTER_CONVERSION_JUNCTION", "MATTER_CONVERSION_ANCHOR")) {
            assertTrue(requiredWindow.contains(id), "环的必需方块表必须仍含 " + id);
        }
        assertFalse(requiredWindow.contains("MATTER_CONVERSION_PORT"),
                "端口绝不能进必需格位，否则旧档/未装端口的环会不成立");

        int optionalCase = source.indexOf("case MATTER_CONVERSION_RING -> List.of(ModBlocks.MATTER_CONVERSION_INFILL::get)");
        assertTrue(optionalCase >= 0, "衬板必须仍是可选装饰格位");
    }

    @Test
    @DisplayName("旧 ME 抽取路线保留，并跳过端口物品")
    void oldAeExtractionIntact() throws IOException {
        String source = Files.readString(JAVA.resolve("blockentity/PowerCoreBlockEntity.java"));
        assertTrue(source.contains("NodeIds.AE_EXTRACT"),
                "旧 AE 抽取路线必须保留（仍按 ae_extract 解锁）");
        String code = withoutComments(source);
        // 快照 key 必须由 ModItems 默认注册栈构造，与 MeItemRouting 返还入库的口径一致。
        String snapshot = methodBody(code, "private AeInputSnapshot snapshotAeInput(int eraRank)");
        assertTrue(snapshot.contains("AEItemKey.of(new ItemStack(ModItems.VOID_CORE.get()))"),
                "extractFromAe 的排除 key 必须由 ModItems.VOID_CORE 默认栈构造（旧防自吞闸来源不变）");
        assertTrue(snapshot.contains("AEItemKey.of(new ItemStack(ModItems.MATTER_CONVERSION_PORT.get()))"),
                "extractFromAe 的排除 key 必须由 ModItems.MATTER_CONVERSION_PORT 默认栈构造（防止自动吃掉新端口）");

        // 命中 key.equals 后必须 continue，且两个守卫都要早于真实抽取，不能只留下字段名。
        String extract = normalized(methodBody(code,
                "private int extractFromAe(int remainingBudget, int eraRank, AeInputSnapshot snapshot)"));
        String crystalGuard = "if (key.equals(snapshot.crystalKey())) { continue; }";
        String portGuard = "if (key.equals(snapshot.matterPortKey())) { continue; }";
        assertTrue(extract.contains(crystalGuard),
                "extractFromAe 必须用 key.equals(snapshot.crystalKey()) 命中后 continue 跳过 VOID_CORE（旧防自吞闸不变）");
        assertTrue(extract.contains(portGuard),
                "extractFromAe 必须用 key.equals(snapshot.matterPortKey()) 命中后 continue 跳过端口物品，防止自动吃掉新端口");
        int crystalGuardAt = extract.indexOf(crystalGuard);
        int portGuardAt = extract.indexOf(portGuard);
        int simulateAt = extract.indexOf("storage.extract(");
        int realExtractAt = extract.indexOf("Actionable.MODULATE");
        assertTrue(crystalGuardAt >= 0 && portGuardAt >= 0 && simulateAt >= 0 && realExtractAt >= 0
                        && crystalGuardAt < simulateAt && portGuardAt < simulateAt
                        && crystalGuardAt < realExtractAt && portGuardAt < realExtractAt,
                "crystalKey/matterPortKey 的 continue 守卫必须位于 storage.extract 探测与 Actionable.MODULATE 真实抽取之前");
        assertTrue(source.contains("matterPortResearchAllowed"),
                "手动购买 tryUpgrade 与自动研究必须共用同一端口门槛");
        String queue = Files.readString(JAVA.resolve("upgrade/queue/CoreQueueContext.java"));
        assertTrue(queue.contains("MatterPortGate.isResearchNode"),
                "队列规划 firstUnmetPrerequisite 必须复用端口门槛，避免无端口时发合成/付款");
    }

    private static void requireContains(List<String> problems, String id, String json, String needle) {
        if (!json.contains(needle)) {
            problems.add(id + " 缺少 " + needle);
        }
    }

    /** 去掉源码注释（保留字符串与字符字面量），避免注释中的字面量造成假通过。 */
    private static String withoutComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        int i = 0;
        while (i < source.length()) {
            char c = source.charAt(i);
            char next = i + 1 < source.length() ? source.charAt(i + 1) : '\0';
            if (c == '/' && next == '/') {
                i += 2;
                while (i < source.length() && source.charAt(i) != '\n') {
                    i++;
                }
            } else if (c == '/' && next == '*') {
                i += 2;
                while (i < source.length()
                        && !(source.charAt(i) == '*' && i + 1 < source.length()
                        && source.charAt(i + 1) == '/')) {
                    if (source.charAt(i) == '\n') {
                        out.append('\n');
                    }
                    i++;
                }
                i = Math.min(source.length(), i + 2);
            } else if (c == '"' || c == '\'') {
                char quote = c;
                out.append(c);
                i++;
                while (i < source.length()) {
                    char d = source.charAt(i);
                    out.append(d);
                    i++;
                    if (d == '\\' && i < source.length()) {
                        out.append(source.charAt(i));
                        i++;
                    } else if (d == quote) {
                        break;
                    }
                }
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    /** 按花括号配平截取真实方法体（不含两端花括号），避免固定字符窗口漏检。 */
    private static String methodBody(String code, String signature) {
        int at = code.indexOf(signature);
        assertTrue(at >= 0, "找不到方法定义：" + signature);
        int open = code.indexOf('{', at + signature.length());
        assertTrue(open >= 0, "方法缺少方法体：" + signature);
        int depth = 0;
        for (int i = open; i < code.length(); i++) {
            char c = code.charAt(i);
            if (c == '"' || c == '\'') {
                char quote = c;
                for (i++; i < code.length(); i++) {
                    char d = code.charAt(i);
                    if (d == '\\') {
                        i++;
                    } else if (d == quote) {
                        break;
                    }
                }
                continue;
            }
            if (c == '{') {
                depth++;
            } else if (c == '}' && --depth == 0) {
                return code.substring(open + 1, i);
            }
        }
        throw new AssertionError("方法体大括号未闭合：" + signature);
    }

    /** 折叠空白，便于对多行调用做拒绝分支与先后顺序断言。 */
    private static String normalized(String text) {
        return text.replaceAll("\\s+", " ").trim();
    }

    private static void check(List<String> missing, Path path) {
        if (!Files.isRegularFile(path)) {
            missing.add(path.toString());
        }
    }
}
