package dev.voidcore.registry;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * 内容注册与资源接线的**文本契约测试**（纯 JDK + JUnit，不碰任何 Minecraft 类）。
 *
 * <p>沿用 {@code StructureBlockResourceContractTest} 的做法：test 源集零 Minecraft / NeoForge
 * 依赖，因此这里只做源码文本提取与资源文件存在性检查，锁住「改代码不会报错、只会在游戏里
 * 静默失效」的注册/资源接线错误。</p>
 *
 * <p>清单数量（24 方块 / 37 物品 / 21 BlockItem / 16 纯物品 / 3 技术方块 / 4 BE）只作核对参考；
 * 常规关系一律由集合计算得出，不把总数写死在断言里。</p>
 *
 * <p><b>不证明什么</b>：不证明 DeferredRegister 真的绑定成功、不证明 blockstate/模型被资源加载器
 * 读取或烘焙、不证明掉落表被数据包加载。那些只能实机验证。</p>
 */
@DisplayName("内容注册与资源接线契约")
class ContentRegistrationContractTest {

    /** 从 Gradle 的 test 工作目录（项目根）回推。 */
    private static final Path RESOURCES = Path.of("src", "main", "resources");
    private static final Path ASSETS = RESOURCES.resolve("assets").resolve("voidcore");
    private static final Path DATA = RESOURCES.resolve("data").resolve("voidcore");
    private static final Path REGISTRY =
            Path.of("src", "main", "java", "dev", "voidcore", "registry");

    private static final Path MOD_BLOCKS = REGISTRY.resolve("ModBlocks.java");
    private static final Path MOD_ITEMS = REGISTRY.resolve("ModItems.java");
    private static final Path MOD_CREATIVE_TABS = REGISTRY.resolve("ModCreativeTabs.java");
    private static final Path MOD_BLOCK_ENTITIES = REGISTRY.resolve("ModBlockEntities.java");
    private static final Path MOD_ARMOR_MATERIALS = REGISTRY.resolve("ModArmorMaterials.java");
    private static final Path PICKAXE_TAG =
            RESOURCES.resolve("data/minecraft/tags/block/mineable/pickaxe.json");

    /** 现行 noLootTable 边界：这三个技术方块没有 BlockItem，也不应有掉落表。 */
    private static final Set<String> TECHNICAL_BLOCKS =
            Set.of("void_space", "void_space_standable", "void_slash");

    private static final List<String> LOCALES = List.of("en_us.json", "zh_cn.json");

    /** 稳定提取 `public static final DeferredHolder<...> CONST = REGISTER.register("id",`。 */
    private static final Pattern REGISTRATION = Pattern.compile(
            "public\\s+static\\s+final\\s+DeferredHolder\\s*<\\s*([^;=]+?)\\s*>\\s+"
                    + "([A-Z][A-Z0-9_]*)\\s*=\\s*REGISTER\\s*\\.\\s*register\\s*\\(\\s*\"([a-z0-9_]+)\"\\s*,",
            Pattern.DOTALL);
    private static final Pattern RAW_REGISTER_CALL =
            Pattern.compile("REGISTER\\s*\\.\\s*register\\s*\\(");
    private static final Pattern CREATIVE_ACCEPT = Pattern.compile(
            "output\\s*\\.\\s*accept\\s*\\(\\s*ModItems\\s*\\.\\s*([A-Z][A-Z0-9_]*)\\s*\\.\\s*get\\s*\\(\\s*\\)\\s*\\)");
    private static final Pattern RAW_CREATIVE_ACCEPT =
            Pattern.compile("output\\s*\\.\\s*accept\\s*\\(");
    private static final Pattern BLOCK_ITEM_CTOR = Pattern.compile("\\bnew\\s+BlockItem\\s*\\(");
    private static final Pattern BLOCK_ITEM_TARGET = Pattern.compile(
            "\\bnew\\s+BlockItem\\s*\\(\\s*ModBlocks\\s*\\.\\s*([A-Z][A-Z0-9_]*)\\s*\\.\\s*get\\s*\\(\\s*\\)");
    private static final Pattern MOD_BLOCKS_REF = Pattern.compile(
            "ModBlocks\\s*\\.\\s*([A-Z][A-Z0-9_]*)\\s*\\.\\s*get\\s*\\(\\s*\\)");
    private static final Pattern BLOCKSTATE_MODEL =
            Pattern.compile("\"model\"\\s*:\\s*\"([^\"]+)\"");

    private record Registration(String constant, String id, String type, String initializer) {
    }

    // ---------------------------------------------------------------- 声明提取

    @Test
    @DisplayName("注册声明可稳定提取：非空、id 与常量不重复（忽略注释与空白）")
    void registryDeclarationsAreNonEmptyAndUnique() throws IOException {
        List<Registration> blocks = extractRegistrations(MOD_BLOCKS);
        List<Registration> items = extractRegistrations(MOD_ITEMS);
        List<Registration> blockEntities = extractRegistrations(MOD_BLOCK_ENTITIES);

        assertFalse(blocks.isEmpty(), "ModBlocks 提取结果为空：" + MOD_BLOCKS);
        assertFalse(items.isEmpty(), "ModItems 提取结果为空：" + MOD_ITEMS);
        assertFalse(blockEntities.isEmpty(), "ModBlockEntities 提取结果为空：" + MOD_BLOCK_ENTITIES);
    }

    // ---------------------------------------------------------------- BlockItem 配对

    @Test
    @DisplayName("BlockItem 与方块配对，方块差集恰为三个技术方块")
    void blockItemsPairWithBlocksAndTechnicalBlocksAreExact() throws IOException {
        List<Registration> blocks = extractRegistrations(MOD_BLOCKS);
        List<Registration> items = extractRegistrations(MOD_ITEMS);

        Map<String, String> blockIdToConstant = new HashMap<>();
        Map<String, String> blockConstantToId = new HashMap<>();
        for (Registration block : blocks) {
            blockIdToConstant.put(block.id(), block.constant());
            blockConstantToId.put(block.constant(), block.id());
        }

        Set<String> blockItemIds = blockItemIds(items);
        List<String> problems = new ArrayList<>();
        for (Registration item : items) {
            if (!blockItemIds.contains(item.id())) {
                continue;
            }
            if (!blockIdToConstant.containsKey(item.id())) {
                problems.add("BlockItem id \"" + item.id() + "\"（常量 " + item.constant()
                        + "）在 ModBlocks 中没有同名方块声明：" + MOD_ITEMS + " -> " + MOD_BLOCKS);
                continue;
            }
            Matcher target = BLOCK_ITEM_TARGET.matcher(item.initializer());
            List<String> targets = new ArrayList<>();
            while (target.find()) {
                targets.add(target.group(1));
            }
            if (targets.size() != 1) {
                problems.add("BlockItem id \"" + item.id() + "\"（常量 " + item.constant()
                        + "）应恰好引用一个 ModBlocks 常量，实际=" + targets + "：" + MOD_ITEMS);
                continue;
            }
            String referencedConstant = targets.get(0);
            String referencedBlockId = blockConstantToId.get(referencedConstant);
            if (referencedBlockId == null) {
                problems.add("BlockItem id \"" + item.id() + "\" 引用了不存在的 ModBlocks 常量 "
                        + referencedConstant + "：" + MOD_ITEMS);
            } else if (!item.id().equals(referencedBlockId)) {
                problems.add("BlockItem id \"" + item.id() + "\" 引用的 ModBlocks."
                        + referencedConstant + " 对应方块 id \"" + referencedBlockId
                        + "\"，不配对：" + MOD_ITEMS);
            }
        }
        assertTrue(problems.isEmpty(), "BlockItem 配对问题：" + problems);

        Set<String> blocksWithoutBlockItem = new TreeSet<>(blockIdToConstant.keySet());
        blocksWithoutBlockItem.removeAll(blockItemIds);
        Set<String> expected = new TreeSet<>(TECHNICAL_BLOCKS);
        assertEquals(expected, blocksWithoutBlockItem,
                "方块集合减去 BlockItem 集合后应恰为 " + expected
                        + "（实际无 BlockItem 的方块=" + blocksWithoutBlockItem
                        + "；来源 " + MOD_BLOCKS + " / " + MOD_ITEMS + "）");
    }

    // ---------------------------------------------------------------- 创造页

    @Test
    @DisplayName("创造页 accept 与全部 ModItems 常量一一对应且不重复")
    void creativeTabAcceptsEveryItemConstantExactlyOnce() throws IOException {
        List<Registration> items = extractRegistrations(MOD_ITEMS);
        Map<String, String> constantToId = new LinkedHashMap<>();
        for (Registration item : items) {
            constantToId.put(item.constant(), item.id());
        }

        String source = stripJavaComments(Files.readString(MOD_CREATIVE_TABS));
        List<String> accepted = new ArrayList<>();
        Matcher matcher = CREATIVE_ACCEPT.matcher(source);
        while (matcher.find()) {
            accepted.add(matcher.group(1));
        }
        assertFalse(accepted.isEmpty(),
                "未能从 " + MOD_CREATIVE_TABS + " 提取任何 output.accept(ModItems.X.get())");

        int rawAccepts = countMatches(source, RAW_CREATIVE_ACCEPT);
        assertEquals(rawAccepts, accepted.size(),
                "从 " + MOD_CREATIVE_TABS + " 提取到 " + accepted.size()
                        + " 条 accept，但源码有 " + rawAccepts + " 处 output.accept(...)");

        List<String> duplicates = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String constant : accepted) {
            if (!seen.add(constant)) {
                duplicates.add(constant);
            }
        }
        assertTrue(duplicates.isEmpty(), "ModCreativeTabs 重复 accept 常量 "
                + duplicates + "：" + MOD_CREATIVE_TABS);

        List<String> missing = new ArrayList<>();
        for (String constant : constantToId.keySet()) {
            if (!seen.contains(constant)) {
                missing.add(constant + " (id=\"" + constantToId.get(constant) + "\")");
            }
        }
        List<String> extra = new ArrayList<>();
        for (String constant : seen) {
            if (!constantToId.containsKey(constant)) {
                extra.add(constant);
            }
        }
        assertTrue(missing.isEmpty() && extra.isEmpty(),
                "ModCreativeTabs 与 ModItems 常量必须一一对应：缺少=" + missing
                        + "，多出=" + extra + "；来源 " + MOD_CREATIVE_TABS + " / " + MOD_ITEMS);
    }

    // ---------------------------------------------------------------- blockstate / 物品模型

    @Test
    @DisplayName("方块 blockstate 引用的本模组模型文件都存在")
    void blockstateModelsExist() throws IOException {
        List<Registration> blocks = extractRegistrations(MOD_BLOCKS);
        List<String> problems = new ArrayList<>();
        for (Registration block : blocks) {
            String id = block.id();
            Path blockstate = ASSETS.resolve("blockstates").resolve(id + ".json");
            if (!Files.isRegularFile(blockstate)) {
                problems.add("方块 id \"" + id + "\" 缺少 blockstate：" + blockstate);
                continue;
            }
            Matcher model = BLOCKSTATE_MODEL.matcher(Files.readString(blockstate));
            int count = 0;
            while (model.find()) {
                count++;
                String ref = model.group(1);
                if (!ref.startsWith("voidcore:")) {
                    problems.add("方块 id \"" + id + "\" 的 blockstate 引用了非本模组模型 \""
                            + ref + "\"：" + blockstate);
                    continue;
                }
                String relative = ref.substring("voidcore:".length());
                Path modelPath = ASSETS.resolve("models").resolve(relative + ".json");
                if (!Files.isRegularFile(modelPath)) {
                    problems.add("方块 id \"" + id + "\" 的 blockstate 引用模型 \"" + ref
                            + "\" 不存在：" + blockstate + " -> " + modelPath);
                }
            }
            if (count == 0) {
                problems.add("方块 id \"" + id + "\" 的 blockstate 没有提取到任何 model 引用："
                        + blockstate);
            }
        }
        assertTrue(problems.isEmpty(), "blockstate -> 模型接线问题：" + problems);
    }

    @Test
    @DisplayName("每个 ModItems 物品都有对应 item 模型文件")
    void itemModelsExist() throws IOException {
        List<Registration> items = extractRegistrations(MOD_ITEMS);
        List<String> missing = new ArrayList<>();
        for (Registration item : items) {
            Path model = ASSETS.resolve("models/item").resolve(item.id() + ".json");
            if (!Files.isRegularFile(model)) {
                missing.add("id=\"" + item.id() + "\"（常量 " + item.constant() + "）-> " + model);
            }
        }
        assertTrue(missing.isEmpty(), "缺少 item 模型：" + missing);
    }

    // ---------------------------------------------------------------- lang

    @Test
    @DisplayName("全部方块与物品在中英 lang 都有显示名键")
    void langKeysExistInBothLocales() throws IOException {
        List<Registration> blocks = extractRegistrations(MOD_BLOCKS);
        List<Registration> items = extractRegistrations(MOD_ITEMS);
        Set<String> blockItemIds = blockItemIds(items);

        Map<String, Set<String>> localeKeys = new LinkedHashMap<>();
        for (String locale : LOCALES) {
            Path langPath = ASSETS.resolve("lang").resolve(locale);
            assertTrue(Files.isRegularFile(langPath), "缺少 lang 文件：" + langPath);
            localeKeys.put(locale, jsonKeys(Files.readString(langPath)));
        }

        List<String> missing = new ArrayList<>();
        for (Registration block : blocks) {
            String key = "block.voidcore." + block.id();
            for (String locale : LOCALES) {
                if (!localeKeys.get(locale).contains(key)) {
                    missing.add(locale + " 缺少 key \"" + key + "\"（方块 id=\"" + block.id()
                            + "\"）：" + ASSETS.resolve("lang").resolve(locale));
                }
            }
        }
        for (Registration item : items) {
            if (blockItemIds.contains(item.id())) {
                // BlockItem 的显示名委托 block.voidcore.<id>，已在上面的方块循环中检查。
                continue;
            }
            String key = "item.voidcore." + item.id();
            for (String locale : LOCALES) {
                if (!localeKeys.get(locale).contains(key)) {
                    missing.add(locale + " 缺少 key \"" + key + "\"（物品 id=\"" + item.id()
                            + "\"）：" + ASSETS.resolve("lang").resolve(locale));
                }
            }
        }
        assertTrue(missing.isEmpty(), "缺少语言键：" + missing);
    }

    // ---------------------------------------------------------------- BlockEntity

    @Test
    @DisplayName("BlockEntity id 与 ModBlocks 方块配对")
    void blockEntityIdsPairWithBlocks() throws IOException {
        List<Registration> blocks = extractRegistrations(MOD_BLOCKS);
        List<Registration> blockEntities = extractRegistrations(MOD_BLOCK_ENTITIES);

        Map<String, String> blockIdToConstant = new HashMap<>();
        Map<String, String> blockConstantToId = new HashMap<>();
        for (Registration block : blocks) {
            blockIdToConstant.put(block.id(), block.constant());
            blockConstantToId.put(block.constant(), block.id());
        }

        List<String> problems = new ArrayList<>();
        for (Registration blockEntity : blockEntities) {
            String id = blockEntity.id();
            if (!blockIdToConstant.containsKey(id)) {
                problems.add("BlockEntity id \"" + id + "\"（常量 " + blockEntity.constant()
                        + "）在 ModBlocks 中没有同名方块：" + MOD_BLOCK_ENTITIES + " -> " + MOD_BLOCKS);
            }
            Matcher ref = MOD_BLOCKS_REF.matcher(blockEntity.initializer());
            List<String> refs = new ArrayList<>();
            while (ref.find()) {
                refs.add(ref.group(1));
            }
            if (refs.isEmpty()) {
                problems.add("BlockEntity id \"" + id + "\"（常量 " + blockEntity.constant()
                        + "）未引用任何 ModBlocks 常量：" + MOD_BLOCK_ENTITIES);
            }
            for (String constant : refs) {
                String blockId = blockConstantToId.get(constant);
                if (blockId == null) {
                    problems.add("BlockEntity id \"" + id + "\" 引用了不存在的 ModBlocks 常量 "
                            + constant + "：" + MOD_BLOCK_ENTITIES);
                } else if (!id.equals(blockId)) {
                    problems.add("BlockEntity id \"" + id + "\" 引用的 ModBlocks." + constant
                            + " 对应方块 id \"" + blockId + "\"，不配对：" + MOD_BLOCK_ENTITIES);
                }
            }
        }
        assertTrue(problems.isEmpty(), "BlockEntity 与方块配对问题：" + problems);
    }

    // ---------------------------------------------------------------- 工具标签

    @Test
    @DisplayName("所有需要正确工具的方块（含现有未覆盖的 13 个）都在 mineable/pickaxe")
    void allPickaxeRequiringBlocksAreTagged() throws IOException {
        String source = stripJavaComments(Files.readString(MOD_BLOCKS));
        List<Registration> blocks = extractRegistrations(MOD_BLOCKS);

        Map<String, String> methodBodies = extractMethodBodies(source);
        Set<String> requiringMethods = new HashSet<>();
        boolean changed = true;
        while (changed) {
            changed = false;
            for (Map.Entry<String, String> method : methodBodies.entrySet()) {
                if (requiringMethods.contains(method.getKey())) {
                    continue;
                }
                if (method.getValue().contains("requiresCorrectToolForDrops")
                        || callsAny(method.getValue(), requiringMethods)) {
                    requiringMethods.add(method.getKey());
                    changed = true;
                }
            }
        }

        Set<String> requiredBlocks = new TreeSet<>();
        for (Registration block : blocks) {
            String initializer = block.initializer();
            if (initializer.contains("requiresCorrectToolForDrops")
                    || callsAny(initializer, requiringMethods)) {
                requiredBlocks.add(block.id());
            }
        }
        assertFalse(requiredBlocks.isEmpty(),
                "未能从 " + MOD_BLOCKS + " 识别出任何 requiresCorrectToolForDrops 方块（检查属性/辅助方法解析）");

        assertTrue(Files.isRegularFile(PICKAXE_TAG), "缺少标签文件：" + PICKAXE_TAG);
        Set<String> tagIds = readTagIds(Files.readString(PICKAXE_TAG));
        assertFalse(tagIds.isEmpty(), "未能从标签文件提取任何 voidcore 方块 id：" + PICKAXE_TAG);

        Set<String> missing = new TreeSet<>(requiredBlocks);
        missing.removeAll(tagIds);
        assertTrue(missing.isEmpty(),
                "mineable/pickaxe 缺少需要正确工具的方块 id：" + missing
                        + "；标签文件 " + PICKAXE_TAG + "，方块来源 " + MOD_BLOCKS);
    }

    // ---------------------------------------------------------------- 护甲层

    @Test
    @DisplayName("ModArmorMaterials 声明的护甲层两张 PNG 都存在")
    void armorLayerTexturesExist() throws IOException {
        String source = stripJavaComments(Files.readString(MOD_ARMOR_MATERIALS));
        Pattern layer = Pattern.compile(
                "new\\s+ArmorMaterial\\s*\\.\\s*Layer\\s*\\(\\s*ResourceLocation\\s*\\.\\s*"
                        + "fromNamespaceAndPath\\s*\\(\\s*VoidCore\\s*\\.\\s*(?:MODID|MOD_ID)\\s*,\\s*"
                        + "\"([a-z0-9_]+)\"\\s*\\)\\s*\\)");
        List<String> layerAssets = new ArrayList<>();
        Matcher matcher = layer.matcher(source);
        while (matcher.find()) {
            layerAssets.add(matcher.group(1));
        }
        assertFalse(layerAssets.isEmpty(),
                "未能从 " + MOD_ARMOR_MATERIALS + " 提取 ArmorMaterial.Layer 资源名（检查声明格式）");

        Path armorDir = ASSETS.resolve("textures/models/armor");
        List<String> missing = new ArrayList<>();
        for (String asset : layerAssets) {
            for (String suffix : List.of("_layer_1.png", "_layer_2.png")) {
                Path png = armorDir.resolve(asset + suffix);
                if (!Files.isRegularFile(png)) {
                    missing.add("护甲层资源 \"" + asset + "\" -> " + png);
                }
            }
        }
        assertTrue(missing.isEmpty(),
                "缺少护甲层 PNG（ArmorMaterial.Layer 固定解析 textures/models/armor/<asset>_layer_{1,2}.png）："
                        + missing);
    }

    // ---------------------------------------------------------------- 掉落表

    @Test
    @DisplayName("可掉落方块都有自引用掉落表；技术方块按 noLootTable 边界没有掉落表")
    void lootTablesExistAndSelfReferenceForDroppableBlocks() throws IOException {
        List<Registration> blocks = extractRegistrations(MOD_BLOCKS);
        Set<String> blockIds = new TreeSet<>();
        for (Registration block : blocks) {
            blockIds.add(block.id());
        }
        Set<String> missingTechnical = new TreeSet<>(TECHNICAL_BLOCKS);
        missingTechnical.removeAll(blockIds);
        assertTrue(missingTechnical.isEmpty(),
                "ModBlocks 缺少技术方块声明：" + missingTechnical + "：" + MOD_BLOCKS);

        Set<String> droppable = new TreeSet<>(blockIds);
        droppable.removeAll(TECHNICAL_BLOCKS);
        assertFalse(droppable.isEmpty(),
                "可掉落方块集合为空（方块来源 " + MOD_BLOCKS + "，技术方块 " + TECHNICAL_BLOCKS + "）");

        List<String> problems = new ArrayList<>();
        for (String id : droppable) {
            Path loot = DATA.resolve("loot_table/blocks").resolve(id + ".json");
            if (!Files.isRegularFile(loot)) {
                problems.add("方块 id \"" + id + "\" 缺少掉落表：" + loot);
                continue;
            }
            String json = Files.readString(loot);
            Pattern self = Pattern.compile(
                    "\"name\"\\s*:\\s*\"" + Pattern.quote("voidcore:" + id) + "\"");
            if (!self.matcher(json).find()) {
                problems.add("方块 id \"" + id + "\" 的掉落表未引用自身 voidcore:" + id
                        + "：" + loot);
            }
        }
        // 核心（power_core）的特殊进度搬运策略由既有 PowerCoreLootContractTest 覆盖；
        // 这里只检查可掉落方块的掉落表存在与自引用。
        for (String id : TECHNICAL_BLOCKS) {
            Path loot = DATA.resolve("loot_table/blocks").resolve(id + ".json");
            if (Files.exists(loot)) {
                problems.add("技术方块 id \"" + id + "\" 按 noLootTable 边界不应有掉落表：" + loot);
            }
        }
        assertTrue(problems.isEmpty(), "掉落表契约问题：" + problems);
    }

    // ---------------------------------------------------------------- 提取工具

    /**
     * 从注册表源码提取 DeferredHolder 声明；提取前剥掉注释以忽略注释里的示例/说明，
     * 正则里的 {@code \s} 允许声明跨行、换行与任意缩进。
     */
    private static List<Registration> extractRegistrations(Path source) throws IOException {
        String stripped = stripJavaComments(Files.readString(source));
        List<Registration> result = new ArrayList<>();
        Matcher matcher = REGISTRATION.matcher(stripped);
        while (matcher.find()) {
            int end = statementEnd(stripped, matcher.end());
            String initializer = stripped.substring(matcher.end(), end);
            result.add(new Registration(
                    matcher.group(2), matcher.group(3), matcher.group(1).trim(), initializer));
        }

        assertFalse(result.isEmpty(),
                "未能从 " + source + " 提取任何 DeferredHolder 注册声明（检查声明格式或提取逻辑）");

        Set<String> seenIds = new HashSet<>();
        Set<String> seenConstants = new HashSet<>();
        for (Registration registration : result) {
            if (!seenIds.add(registration.id())) {
                fail("重复的注册 id \"" + registration.id() + "\"（常量 "
                        + registration.constant() + "）：" + source);
            }
            if (!seenConstants.add(registration.constant())) {
                fail("重复的注册常量 " + registration.constant() + "（id \""
                        + registration.id() + "\"）：" + source);
            }
        }

        int rawCalls = countMatches(stripped, RAW_REGISTER_CALL);
        assertEquals(rawCalls, result.size(),
                "从 " + source + " 提取到 " + result.size() + " 条声明，但源码有 " + rawCalls
                        + " 处 REGISTER.register(...) 调用；有注册未按可提取的声明格式书写");
        return result;
    }

    /** 返回 ModItems 中 BlockItem 的 id 集合；类型参数与 new BlockItem 构造必须一致。 */
    private static Set<String> blockItemIds(List<Registration> items) {
        Set<String> ids = new LinkedHashSet<>();
        for (Registration item : items) {
            String itemType = lastTypeArgument(item.type());
            boolean typeIsBlockItem = "BlockItem".equals(itemType);
            boolean ctorIsBlockItem = BLOCK_ITEM_CTOR.matcher(item.initializer()).find();
            if (typeIsBlockItem != ctorIsBlockItem) {
                fail("ModItems 常量 " + item.constant() + "（id \"" + item.id()
                        + "\"）的 BlockItem 类型与构造不一致：type=" + item.type()
                        + "，new BlockItem=" + ctorIsBlockItem + "：" + MOD_ITEMS);
            }
            if (typeIsBlockItem) {
                ids.add(item.id());
            }
        }
        return ids;
    }

    /** 取泛型参数列表的最后一个顶层实参（如 `Item, BlockItem` -> `BlockItem`）。 */
    private static String lastTypeArgument(String type) {
        int depth = 0;
        int start = 0;
        for (int i = 0; i < type.length(); i++) {
            char c = type.charAt(i);
            if (c == '<') {
                depth++;
            } else if (c == '>') {
                depth--;
            } else if (c == ',' && depth == 0) {
                start = i + 1;
            }
        }
        return type.substring(start).trim();
    }

    /** 找注册声明末尾的分号（跳过字符串/字符字面量里的分号）。 */
    private static int statementEnd(String source, int from) {
        boolean inString = false;
        boolean inChar = false;
        for (int i = from; i < source.length(); i++) {
            char c = source.charAt(i);
            if (inString) {
                if (c == '\\') {
                    i++;
                } else if (c == '"') {
                    inString = false;
                }
            } else if (inChar) {
                if (c == '\\') {
                    i++;
                } else if (c == '\'') {
                    inChar = false;
                }
            } else if (c == '"') {
                inString = true;
            } else if (c == '\'') {
                inChar = true;
            } else if (c == ';') {
                return i;
            }
        }
        throw new IllegalStateException("未能定位注册声明结尾的分号：起始偏移 " + from);
    }

    /** 剥离单行与块注释，保留字符串/字符字面量内容，避免注释里的示例干扰提取。 */
    private static String stripJavaComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        int i = 0;
        int n = source.length();
        while (i < n) {
            char c = source.charAt(i);
            if (c == '"' || c == '\'') {
                char quote = c;
                out.append(c);
                i++;
                while (i < n) {
                    char sc = source.charAt(i);
                    out.append(sc);
                    i++;
                    if (sc == '\\' && i < n) {
                        out.append(source.charAt(i));
                        i++;
                    } else if (sc == quote) {
                        break;
                    }
                }
            } else if (c == '/' && i + 1 < n && source.charAt(i + 1) == '/') {
                i += 2;
                while (i < n && source.charAt(i) != '\n') {
                    i++;
                }
                out.append('\n');
                if (i < n) {
                    i++;
                }
            } else if (c == '/' && i + 1 < n && source.charAt(i + 1) == '*') {
                i += 2;
                out.append(' ');
                while (i < n) {
                    if (i + 1 < n && source.charAt(i) == '*' && source.charAt(i + 1) == '/') {
                        i += 2;
                        break;
                    }
                    if (source.charAt(i) == '\n') {
                        out.append('\n');
                    }
                    i++;
                }
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    /** 提取 `static ... name(...) { body }` 形式的方法体（用于追踪属性辅助方法）。 */
    private static Map<String, String> extractMethodBodies(String source) {
        Map<String, String> bodies = new LinkedHashMap<>();
        Pattern method = Pattern.compile(
                "(?:public|private|protected)?\\s*static\\s+(?:final\\s+)?"
                        + "[A-Za-z0-9_.<>]+\\s+([A-Za-z_][A-Za-z0-9_]*)\\s*\\([^)]*\\)\\s*\\{");
        Matcher matcher = method.matcher(source);
        while (matcher.find()) {
            int openBrace = matcher.end() - 1;
            int closeBrace = matchingBrace(source, openBrace);
            bodies.put(matcher.group(1), source.substring(openBrace + 1, closeBrace));
        }
        return bodies;
    }

    private static int matchingBrace(String source, int openBrace) {
        int depth = 0;
        for (int i = openBrace; i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '"' || c == '\'') {
                char quote = c;
                i++;
                while (i < source.length()) {
                    char sc = source.charAt(i);
                    if (sc == '\\') {
                        i++;
                    } else if (sc == quote) {
                        break;
                    }
                    i++;
                }
            } else if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        throw new IllegalStateException("未找到方法体的闭合花括号：起始偏移 " + openBrace);
    }

    private static boolean callsAny(String text, Set<String> methodNames) {
        for (String name : methodNames) {
            if (Pattern.compile("\\b" + Pattern.quote(name) + "\\s*\\(")
                    .matcher(text).find()) {
                return true;
            }
        }
        return false;
    }

    /** 从 mineable/pickaxe 标签 JSON 的 values 数组里取 voidcore 方块 id（忽略 # 标签引用）。 */
    private static Set<String> readTagIds(String tagJson) {
        Matcher values = Pattern.compile("\"values\"\\s*:\\s*\\[(.*?)\\]", Pattern.DOTALL)
                .matcher(tagJson);
        if (!values.find()) {
            return Set.of();
        }
        Set<String> ids = new LinkedHashSet<>();
        Matcher entry = Pattern.compile("\"([^\"]+)\"").matcher(values.group(1));
        while (entry.find()) {
            String value = entry.group(1);
            if (value.startsWith("#")) {
                continue;
            }
            if (value.startsWith("voidcore:")) {
                ids.add(value.substring("voidcore:".length()));
            } else if (!value.contains(":")) {
                ids.add(value);
            }
        }
        return ids;
    }

    /** 轻量 JSON 顶层（及嵌套）键提取：只收集作为对象 key 的字符串。 */
    private static Set<String> jsonKeys(String json) {
        Set<String> keys = new LinkedHashSet<>();
        int i = 0;
        int n = json.length();
        while (i < n) {
            char c = json.charAt(i);
            if (c != '"') {
                i++;
                continue;
            }
            StringBuilder key = new StringBuilder();
            i++;
            while (i < n) {
                char ch = json.charAt(i);
                if (ch == '\\' && i + 1 < n) {
                    key.append(json.charAt(i + 1));
                    i += 2;
                } else if (ch == '"') {
                    i++;
                    break;
                } else {
                    key.append(ch);
                    i++;
                }
            }
            int j = i;
            while (j < n && Character.isWhitespace(json.charAt(j))) {
                j++;
            }
            if (j < n && json.charAt(j) == ':') {
                keys.add(key.toString());
            }
        }
        return keys;
    }

    private static int countMatches(String haystack, Pattern pattern) {
        Matcher matcher = pattern.matcher(haystack);
        int count = 0;
        while (matcher.find()) {
            count++;
        }
        return count;
    }
}
