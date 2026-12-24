package dev.voidcore.block;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 发电核心「进度随方块走」的<b>资源 + 源码契约测试</b>（纯 JDK + JUnit，不碰 Minecraft 类）。
 *
 * <h2>为什么只能做文本级检查</h2>
 * <p>本项目的 test 源集<b>零 Minecraft / NeoForge 依赖</b>（见 {@code build.gradle} 的说明）。
 * 摸 {@code LootTable} / {@code BlockEntity} 在 test 里是编译期 "cannot find symbol"。
 * 所以这里锁的是「改代码不会报错、只会在游戏里静默丢进度」的那几类接线错误 ——
 * 与 {@link StructureBlockResourceContractTest} 同一套做法。</p>
 *
 * <h2>锁住的三组</h2>
 * <ol>
 *   <li><b>掉落表真的在搬 progression</b>：{@code copy_custom_data} + {@code block_entity}
 *       来源 + 三条 op（{@code progression} / {@code upg2} / {@code upg}）。
 *       少一条的症状是「拆了重放，等级/进度没了」，而游戏里不会有任何报错。</li>
 *   <li><b>没有多搬</b>：{@code card} / {@code quantumSingularity} / {@code "input"} / {@code queue}
 *       都不许出现在 ops 里 —— 那些是玩家资产，由 {@code addAdditionalDrops} 掉成物品，
 *       跟着方块复制等于凭空印货。</li>
 *   <li><b>「不被自吞」的三道闸真的在</b>：{@code consumeFromInputSlot} / {@code feed} /
 *       {@code extractFromAe} 三处都必须提到 {@code VOID_CORE}。</li>
 * </ol>
 *
 * <p><b>不证明什么</b>：不证明 loot table 真的被数据包加载成功、不证明 op 语义在运行期正确。
 * 那些只能实机验证。</p>
 */
@DisplayName("发电核心掉落恢复契约")
class PowerCoreLootContractTest {

    /** 从 Gradle 的 test 工作目录（项目根）回推。 */
    private static final Path LOOT = Path.of("src", "main", "resources",
            "data", "voidcore", "loot_table", "blocks", "power_core.json");

    private static final Path CORE_BE = Path.of("src", "main", "java", "dev", "voidcore",
            "blockentity", "PowerCoreBlockEntity.java");

    // ---------------------------------------------------------------- 1. 搬运函数

    @Test
    @DisplayName("掉落表用 copy_custom_data，source 是 block_entity")
    void lootCopiesCustomDataFromBlockEntity() throws IOException {
        String json = Files.readString(LOOT);

        assertTrue(json.contains("minecraft:copy_custom_data"),
                "掉落表必须含 copy_custom_data —— 它是 1.21 里唯一能把 BE 的 NBT "
                        + "按路径挑着搬到物品组件上的函数。缺了它，拆方块就等于重置进度");
        assertTrue(json.contains("\"source\": \"block_entity\""),
                "copy_custom_data 的 source 必须是 block_entity。"
                        + "1.21.1 的 CopyCustomDataFunction 用 ContextNbtProvider.BLOCK_ENTITY 取 "
                        + "saveWithFullMetadata 的完整 tag，所以路径字符串可以直接对着 BE 的键写");
    }

    // ---------------------------------------------------------------- 2. 三条 op

    @Test
    @DisplayName("ops 覆盖 progression / upg2 / upg 三样")
    void lootCarriesProgressionAndLevels() throws IOException {
        String json = Files.readString(LOOT);

        // progression 用 merge：它是复合键，逐子键并入才不会把物品上已有的值整块冲掉。
        assertTrue(json.contains("\"source\": \"progression\""),
                "ops 必须搬 progression —— 结晶账本（解锁/余数/待领/编织投入）全在那一个复合键里");
        assertTrue(json.contains("\"source\": \"upg2\""),
                "ops 必须搬 upg2 —— 升级等级是玩家花钱买的进度，丢了没有任何补发途径");
        assertTrue(json.contains("\"source\": \"upg\""),
                "ops 必须搬 upg —— 旧格式等级要字节级保留，玩家降级回旧版本时仍能读到");
    }

    // ---------------------------------------------------------------- 3. 不多搬

    @Test
    @DisplayName("不搬卡槽 / 奇点 / 输入槽 / 队列")
    void lootDoesNotCarryPlayerAssets() throws IOException {
        String json = Files.readString(LOOT);

        // 用带引号的字面量判，避免 "op" 里也有 op 字样这类误命中。
        assertFalse(json.contains("\"card\""),
                "掉落表不得搬 card —— 兼容卡由 addAdditionalDrops 掉成物品，"
                        + "再复制一份到物品 NBT 里等于拆一次核心白拿一张卡");
        assertFalse(json.contains("\"quantumSingularity\""),
                "掉落表不得搬 quantumSingularity —— 配对奇点带唯一频率，"
                        + "它必须作为实体物品掉出来（否则玩家会得到两枚同频奇点）");
        assertFalse(json.contains("\"input\""),
                "掉落表不得搬 input —— 输入槽里未吞的燃料同样走 addAdditionalDrops");
        assertFalse(json.contains("\"queue\""),
                "掉落表不得搬队列相关键 —— 队列属于这颗核心的运行期意图，"
                        + "随方块复制会让「拆了重放」变成一次免费的队列复制");
    }

    @Test
    @DisplayName("核心身份随核心物品保存并在放置时恢复")
    void lootCarriesMaterialResonanceIdentity() throws IOException {
        String json = Files.readString(LOOT);
        String block = Files.readString(Path.of("src", "main", "java", "dev", "voidcore", "block",
                "PowerCoreBlock.java"));
        String core = Files.readString(CORE_BE);

        assertTrue(json.contains("\"source\": \"materialResonanceCoreId\""));
        assertTrue(json.contains("\"target\": \"materialResonanceCoreId\""));
        assertTrue(json.contains("\"source\": \"materialResonanceCoreIdStatus\""));
        assertTrue(block.contains("core.restoreFromItem(tag,"));
        assertTrue(core.contains("restoreMaterialResonanceIdentity(itemData)"));
        assertTrue(core.contains("NBT_CORE_ID_STATUS"));
    }

    @Test
    @DisplayName("升级等级存档与物品恢复共用同一解码入口")
    void upgradeLevelsUseSharedPersistenceCodec() throws IOException {
        String levels = Files.readString(Path.of("src", "main", "java", "dev", "voidcore",
                "logic", "UpgradeLevels.java"));
        String core = Files.readString(CORE_BE);
        String block = Files.readString(Path.of("src", "main", "java", "dev", "voidcore", "block",
                "PowerCoreBlock.java"));

        assertTrue(levels.contains("root.put(UpgradeLevelData.NBT_NEW, inner)"));
        assertTrue(levels.contains("return load(wrapper)"),
                "物品字段必须复用 BE 存档解码，以保持 upg2 优先和旧 int[] 迁移");
        assertTrue(core.contains("this.levels = UpgradeLevels.load(tag)"));
        assertTrue(core.contains("this.levels = UpgradeLevels.loadFromItem(levelsNew, legacyLevels)"));
        assertTrue(core.contains("this.legacyLevels = legacyLevels.clone()"),
                "恢复物品等级时仍需复制旧数组，避免共享可变数组");
        assertTrue(block.contains("stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)"));
        assertTrue(block.contains("CompoundTag tag = data.copyTag()"));
        assertTrue(block.contains("tag.getCompound(" + "\"upg2\""));
        assertTrue(block.contains("tag.getIntArray(" + "\"upg\""));
    }

    // ---------------------------------------------------------------- 4. 原有契约没被破坏

    @Test
    @DisplayName("原有掉落契约保留：仍掉 voidcore:power_core 且仍做爆炸判定")
    void originalContractIntact() throws IOException {
        String json = Files.readString(LOOT);

        assertTrue(json.contains("\"voidcore:power_core\""),
                "方块本体仍需掉落 voidcore:power_core（PLAN §10.3 U10：本体只由掉落表负责）");
        assertTrue(json.contains("\"minecraft:survives_explosion\""),
                "survives_explosion 条件不能丢 —— 丢了会让「爆炸拆核心」变成稳定产出手段，"
                        + "而这条原本就是防这个的。断言写**带 namespace 的明文**："
                        + "只写 \"survives_explosion\" 时连缺 namespace 的写法也会通过，"
                        + "而 1.21.1 的条件 id 必须带 minecraft: 前缀才会被解析到");
    }

    // ---------------------------------------------------------------- 5. 三道防自吞的闸

    @Test
    @DisplayName("consumeFromInputSlot / feed / extractFromAe 三处都排除 VOID_CORE")
    void threeGatesAgainstSelfEatingCrystals() throws IOException {
        String src = Files.readString(CORE_BE);
        String code = withoutComments(src);

        assertTrue(src.contains("consumeFromInputSlot"),
                "源码里必须还有 consumeFromInputSlot（契约检查的前提）");
        // 三闸都按真实方法体范围检查，不再用固定字符窗口：窗口会随注释增减漂移，
        // 也可能把相邻方法里的字面量误算进来。目的仍是防「改代码时删掉其中一条闸」这类回归。
        assertTrue(methodBody(code, "private int consumeFromInputSlot(int budget, int eraRank)")
                        .contains("VOID_CORE"),
                "consumeFromInputSlot 必须把输入槽里的 VOID_CORE 转进 pending，"
                        + "而不是当燃料烧掉 —— 否则玩家攒的返还凭空消失且无日志");
        assertTrue(methodBody(code, "public boolean feed(ItemStack stack, @Nullable Player player)")
                        .contains("VOID_CORE"),
                "feed 必须拒收 VOID_CORE（潜行投料/管道推入都不该把返还货币当燃料）");

        // 第三闸的真实链路：snapshotAeInput 用 ModItems.VOID_CORE 的默认注册栈构造 crystalKey，
        // extractFromAe 在真实抽取之前用 key.equals(snapshot.crystalKey()) 命中后 continue。
        String snapshot = methodBody(code, "private AeInputSnapshot snapshotAeInput(int eraRank)");
        assertTrue(snapshot.contains("AEItemKey.of(new ItemStack(ModItems.VOID_CORE.get()))"),
                "extractFromAe 的排除 key 必须来自 ModItems.VOID_CORE 构造的 snapshot.crystalKey");
        String extract = normalized(methodBody(code,
                "private int extractFromAe(int remainingBudget, int eraRank, AeInputSnapshot snapshot)"));
        String crystalGuard = "if (key.equals(snapshot.crystalKey())) { continue; }";
        assertTrue(extract.contains(crystalGuard),
                "extractFromAe 必须用 key 相等命中 snapshot.crystalKey 后 continue 跳过 VOID_CORE 的 key —— "
                        + "否则核心会把自己刚返还进 ME 的结晶重新抽出来吞掉，形成永不落袋的循环");
        int guardAt = extract.indexOf(crystalGuard);
        int simulateAt = extract.indexOf("storage.extract(");
        int realExtractAt = extract.indexOf("Actionable.MODULATE");
        assertTrue(guardAt >= 0 && simulateAt >= 0 && realExtractAt >= 0
                        && guardAt < simulateAt && guardAt < realExtractAt,
                "extractFromAe 的 crystalKey continue 守卫必须位于 storage.extract 探测与真实抽取（Actionable.MODULATE）之前");
    }

    // ---------------------------------------------------------------- 6. 键名两边一致

    @Test
    @DisplayName("BE 的 progression 键名与掉落表 json 逐字一致")
    void progressionKeyMatchesOnBothSides() throws IOException {
        String src = Files.readString(CORE_BE);
        String json = Files.readString(LOOT);

        // 两边都出现 "progression" 才说明「掉落表复制的路径」与「BE 写档的键」是同一个字符串。
        // 这条最容易静默失败：任何一边改个字符，游戏里都只会表现为「拆了之后进度没了」。
        assertTrue(src.contains("\"progression\""),
                "PowerCoreBlockEntity 里必须有字面量 \"progression\"（NBT 复合键名）");
        assertTrue(json.contains("\"progression\""),
                "掉落表 json 里必须有字面量 \"progression\"（copy_custom_data 的路径）");
    }

    // ---------------------------------------------------------------- 工具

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
}
