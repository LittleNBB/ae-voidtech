package dev.voidcore.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link dev.voidcore.armor.VoidArmorModules} 计数化与<b>旧存档兼容</b>的契约。
 *
 * <h2>★ 为什么这里是「源码契约」而不是普通单测</h2>
 *
 * <p>本项目 test 源集<b>零 Minecraft 依赖</b>（{@code build.gradle} 第 34–49 行的长注释，
 * 试过 {@code unitTest { enable() }} 与挂 run/mods 两条路都失败）。
 * 而 {@code VoidArmorModule} 实现了 {@code net.minecraft.util.StringRepresentable}，
 * 所以<b>任何引用它的测试都会编译失败</b>（实测：{@code 找不到 StringRepresentable 的类文件}）。
 * 这与 {@code VoidSpaceBlockContractTest} 面临的是同一个限制，也用了同一个解法：
 * <b>读源码断言关键语义还在</b>。</p>
 *
 * <p>这不是「退而求其次的空测」。它钉死的恰是最容易在后续改动里被悄悄破坏的三条：</p>
 * <ol>
 *   <li><b>上限夹取</b> —— 不夹取就能装第 5 个侵蚀模块，半径推导越界；</li>
 *   <li><b>双 Codec 的接线方向</b> —— 主 codec 必须是<b>新</b>格式（否则新存档写成旧格式），
 *       回退必须是<b>旧</b>格式（否则旧存档读不出来、模块静默消失）；</li>
 *   <li><b>线格式的计数化</b> —— 漏写计数会让两端解析错位。</li>
 * </ol>
 *
 * <p>⚠ <b>UNVERIFIED（移交实机验证）</b>：{@code Codec#withAlternative} 的
 * 「解码失败即回退」精确边界（例如「部分字段成功」算不算失败）无法在这里验证。
 * 验证方法：用改造前的 jar 造一件带侵蚀模块的头盔存档 → 换新 jar 读 →
 * 确认模块还在且计数 = 1。兜底方案：在 {@code VoidArmorItem#readModules} 里
 * 显式再试一次旧格式。</p>
 */
class VoidArmorModulesCountTest {

    private static String read(String... segments) throws Exception {
        // 测试工作目录是项目根（Gradle test 的默认 cwd），与 VoidSpaceBlockContractTest 一致。
        Path path = Path.of("src", "main", "java", "dev", "voidcore");
        for (String segment : segments) {
            path = path.resolve(segment);
        }
        assertTrue(Files.exists(path), "找不到源码：" + path.toAbsolutePath());
        return Files.readString(path, StandardCharsets.UTF_8);
    }

    /**
     * 去掉注释后的源码。
     *
     * <p>断言只能看<b>代码</b>：类注释里为了解释「为什么用 withAlternative」
     * 而写着方法名，直接对全文做包含判断会把解释性文字误判成实现。</p>
     */
    private static String code(String... segments) throws Exception {
        String source = read(segments);
        String withoutBlocks = source.replaceAll("(?s)/\\*.*?\\*/", "");
        return withoutBlocks.replaceAll("(?m)//.*$", "");
    }

    // =====================================================================
    // 模块上限
    // =====================================================================

    @Test
    @DisplayName("★ 侵蚀模块上限是 5，其余三种是 1（用户裁决 Q5，2026-12 扩档）")
    void moduleMaxCounts() throws Exception {
        String code = code("armor", "VoidArmorModule.java");

        // 四个常量各自的构造参数末位就是 maxCount。
        assertTrue(code.contains("PORTAL(\"void_portal_module\""), "缺少传送模块常量");
        assertTrue(code.contains("EROSION(\"void_erosion_module\""), "缺少侵蚀模块常量");

        // 逐条断言末尾的上限数字：用正则抓出每个常量的 maxCount。
        assertTrue(java.util.regex.Pattern
                        .compile("PORTAL\\([^)]*EquipmentSlot\\.CHEST\\s*,\\s*1\\)")
                        .matcher(code).find(),
                "传送模块的 maxCount 必须是 1");
        assertTrue(java.util.regex.Pattern
                        .compile("PHASE\\([^)]*EquipmentSlot\\.CHEST\\s*,\\s*1\\)")
                        .matcher(code).find(),
                "相位模块的 maxCount 必须是 1");
        // ★ 侵蚀模块的上限<b>引用几何常量</b>而不是写死数字 ——
        //   这正是「一个概念只有一个真相」的落点：扩档时只改 VoidSphereGeometry.MAX_LEVEL，
        //   这里自动跟随，不会出现「枚举是 4、几何是 5」的漂移。
        assertTrue(java.util.regex.Pattern
                        .compile("EROSION\\([^)]*EquipmentSlot\\.HEAD\\s*,\\s*"
                                + "dev\\.voidcore\\.logic\\.VoidSphereGeometry\\.MAX_LEVEL\\)")
                        .matcher(code).find(),
                "★ 侵蚀模块的 maxCount 必须引用 VoidSphereGeometry.MAX_LEVEL（不写死数字）");
        assertTrue(java.util.regex.Pattern
                        .compile("SIPHON\\([^)]*EquipmentSlot\\.HEAD\\s*,\\s*1\\)")
                        .matcher(code).find(),
                "汲取模块的 maxCount 必须是 1");

        assertTrue(code.contains("public int maxCount()"), "必须暴露 maxCount() 供工作台读取");

        // ⚠ 不在测试里直接引用 VoidArmorModule.EROSION.maxCount() 做运行时断言：
        //   该枚举实现 StringRepresentable（net.minecraft），会把 Minecraft 类拉进
        //   零 MC 依赖的 test 源集，编译直接失败。这是本项目 test 源集的硬红线，
        //   所以只能靠上面的源码文本断言（正则 + 常量引用）来钉住这两条契约。
    }

    // =====================================================================
    // 计数化与夹取
    // =====================================================================

    @Test
    @DisplayName("★ 紧凑构造器夹到 [0, maxCount] 并丢掉 0（不夹取就能装第 5 个）")
    void compactConstructorClampsCounts() throws Exception {
        String code = code("armor", "VoidArmorModules.java");

        assertTrue(code.contains("public VoidArmorModules {"), "缺少紧凑构造器");
        assertTrue(code.contains("Math.clamp(amount, 0, module.maxCount())"),
                "★ 计数必须夹到 [0, maxCount]：不夹取会让半径推导越界");
        assertTrue(code.contains("if (clamped > 0)"),
                "0 值必须被丢弃：留着会让 isEmpty 误判、每件装甲都多带无用数据");

        // 计数的四个读写方法都在。
        for (String method : new String[] {
                "public int count(VoidArmorModule module)",
                "public boolean contains(VoidArmorModule module)",
                "public VoidArmorModules with(VoidArmorModule module)",
                "public VoidArmorModules without(VoidArmorModule module)",
                "public VoidArmorModules withoutAll(VoidArmorModule module)",
                "public int totalCount()"}) {
            assertTrue(code.contains(method), "缺少方法：" + method);
        }
    }

    @Test
    @DisplayName("★ 已到上限时 with() 返回 this（不产生多余对象、不越界）")
    void withIsSaturatedGuard() throws Exception {
        String code = code("armor", "VoidArmorModules.java");
        assertTrue(code.contains("if (current >= module.maxCount())"),
                "with() 必须先判上限，满了原样返回 this");
        assertTrue(code.contains("return this;"), "满了必须返回 this（不可变语义）");
    }

    // =====================================================================
    // ★ 旧存档兼容：双 Codec 接线
    // =====================================================================

    @Test
    @DisplayName("★ 双 Codec 接线：主 = 新格式（计数映射），回退 = 旧格式（字符串列表）")
    void codecWiringIsCorrect() throws Exception {
        String code = code("armor", "VoidArmorModules.java");

        // ① 新格式：名 → 数量的 unboundedMap。
        assertTrue(code.contains("Codec.unboundedMap(VoidArmorModule.CODEC, Codec.INT)"),
                "新格式必须是「名 → 数量」的映射");

        // ② 旧格式：字符串列表（只读不写）。
        assertTrue(code.contains("VoidArmorModule.CODEC.listOf()"),
                "旧格式必须是字符串列表（只用于读旧存档）");

        // ③ ★ 接线方向：withAlternative(主=新, 回退=旧)。
        // 写反了就是「新存档写成旧格式 + 旧存档读不出来」，两边同时坏。
        assertTrue(code.contains("Codec.withAlternative(COUNT_CODEC, LEGACY_LIST_CODEC)"),
                "★ 必须是 Codec.withAlternative(COUNT_CODEC, LEGACY_LIST_CODEC)："
                        + "主 codec 决定编码（新格式），回退 codec 决定能否读旧存档");

        // ④ withAlternative 是**静态**方法，不是实例方法（这条踩过一次）。
        assertFalse(code.contains("COUNT_CODEC.withAlternative("),
                "withAlternative 是 Codec 的静态方法，不能写成实例调用");

        // ⑤ CODEC 必须是持久化用的那个（组件注册读它）。
        assertTrue(code.contains("public static final Codec<VoidArmorModules> CODEC"),
                "必须对外暴露 CODEC");
    }

    @Test
    @DisplayName("★ 旧格式→计数映射的纯数据变换存在（fromList），且 null 项被跳过")
    void legacyListFoldExists() throws Exception {
        String code = code("armor", "VoidArmorModules.java");

        assertTrue(code.contains("public static VoidArmorModules fromList(List<VoidArmorModule> modules)"),
                "★ fromList 是旧存档兼容的核心：把「每颗一项」折成计数");
        assertTrue(code.contains("counts.merge(module, 1, Integer::sum)"),
                "重复项必须合并成计数（旧存档的侵蚀模块读成 1）");
        assertTrue(code.contains("if (module != null)"),
                "null 项必须被跳过（解码时可能出现）");

        assertTrue(code.contains("public List<VoidArmorModule> toFlatList()"),
                "toFlatList 让旧格式 codec 自洽、可往返");
    }

    // =====================================================================
    // 线格式
    // =====================================================================

    @Test
    @DisplayName("★ 线格式计数化：每项写 (ordinal, 计数)，解码越界抛错")
    void streamCodecIsCounted() throws Exception {
        String code = code("armor", "VoidArmorModules.java");

        assertTrue(code.contains("VarInt.write(buf, entry.getKey().ordinal())"),
                "线格式必须写序号");
        assertTrue(code.contains("VarInt.write(buf, entry.getValue())"),
                "★ 线格式必须写计数（漏了会让两端解析错位）");
        assertTrue(code.contains("VarInt.read(buf)"),
                "解码必须逐项读回序号与计数");
        assertTrue(code.contains("throw new DecoderException"),
                "损坏的数量必须响亮失败，不能静默错位");
        assertTrue(code.contains("public static final StreamCodec<ByteBuf, VoidArmorModules> STREAM_CODEC"),
                "必须暴露 STREAM_CODEC（组件的 networkSynchronized 用它）");
    }

    @Test
    @DisplayName("协议版本升到 2（线格式不兼容变更必须升号，否则旧客户端模块错位）")
    void protocolVersionBumped() throws Exception {
        String code = code("armor", "net", "VoidPortalActionPayload.java");
        assertTrue(code.contains("PROTOCOL_VERSION = \"2\""),
                "★ 线格式变了：VoidPortalActionPayload.PROTOCOL_VERSION 必须升到 \"2\"，"
                        + "让版本不一致的连接在握手期被断开");
    }

    // =====================================================================
    // 半径推导（唯一真相在 VoidErosionRules）
    // =====================================================================

    @Test
    @DisplayName("★ 半径推导：基础 16、每多 1 个 +4、上限 4，且**不存第二份字面量**")
    void radiusRuleConstants() throws Exception {
        String code = code("logic", "VoidErosionRules.java");
        // ★ 关键：数值只能有一处真相。规则类必须**引用**几何类的常量，
        //   而不是各存一份 16 / 4 / 4 —— 那会在将来调平衡时静默分叉。
        assertTrue(code.contains("BASE_RADIUS = VoidSphereGeometry.BASE_EFFECTIVE_RADIUS"),
                "★ BASE_RADIUS 必须引用 VoidSphereGeometry.BASE_EFFECTIVE_RADIUS，不得另存 16");
        assertTrue(code.contains("RADIUS_PER_EXTRA_MODULE = VoidSphereGeometry.RADIUS_PER_LEVEL"),
                "★ 每级增量必须引用几何类常量，不得另存 4");
        assertTrue(code.contains("MAX_MODULES = VoidSphereGeometry.MAX_LEVEL"),
                "★ 档位上限必须引用几何类常量，不得另存 4");
        assertFalse(code.contains("BASE_RADIUS = 16"),
                "★ 不允许出现独立字面量 16（一个概念只能有一个真相）");

        assertTrue(code.contains("BASE_RADIUS + RADIUS_PER_EXTRA_MODULE * (clamped - 1)"),
                "有效半径公式必须是 16 + 4×(count−1)");
        assertTrue(code.contains("return effectiveRadius + 1"),
                "参数半径 = 有效半径 + 1（多算一层让凸起判据看得到它）");
    }

    @Test
    @DisplayName("★ 几何类的常量与档位一致：16/20/24/28/32，参数半径 17/21/25/29/33")
    void geometryConstantsMatchRule() throws Exception {
        String code = code("logic", "VoidSphereGeometry.java");
        assertTrue(code.contains("BASE_EFFECTIVE_RADIUS = 16"), "基础有效半径必须是 16");
        assertTrue(code.contains("RADIUS_PER_LEVEL = 4"), "每级 +4");
        assertTrue(code.contains("MAX_LEVEL = 5"), "档位上限 5（16/20/24/28/32）");
        assertTrue(code.contains(
                        "private static final int[] LEGAL_EFFECTIVE_RADII = {16, 20, 24, 28, 32}"),
                "合法半径集合必须是 16/20/24/28/32");
        // 参数半径 = 有效半径 + 1 的唯一落点是构造器（r + 1）。
        assertTrue(code.contains("new VoidSphereGeometry(r + 1)"),
                "参数半径 = 有效半径 + 1：唯一入口处 +1");
    }

    @Test
    @DisplayName("isModuleActive 的布尔语义未变：依然是「齐套 + 该槽位带模块」")
    void moduleActiveSemanticsUnchanged() throws Exception {
        String code = code("armor", "VoidArmorItem.java");
        assertTrue(code.contains("public static boolean isModuleActive(Player player, VoidArmorModule module)"),
                "★ 9 处调用方依赖这个签名，不能改");
        assertTrue(code.contains("isFullSet(player)"), "必须仍然要求齐套");
        assertTrue(code.contains("player.getItemBySlot(module.slot())"),
                "读数槽位必须跟着模块走（侵蚀在头盔上）");
        // 布尔语义从 contains 改成了 count>0，真值等价。
        assertTrue(code.contains("readModules(stack).count(module) > 0"),
                "hasModule 改用 count > 0（与 contains 真值完全等价）");
        // 新增读数量的方法。
        assertTrue(code.contains("public static int moduleCount(Player player, VoidArmorModule module)"),
                "必须新增「玩家生效颗数」读取方法");
        assertTrue(code.contains("public static int erosionRadius(Player player)"),
                "必须新增半径推导入口（转发 VoidErosionRules）");
    }

    @Test
    @DisplayName("工作台：「第 5 个装不进去」的判定落在 canInstallOne，且 maxInstallAmount 读枚举")
    void workbenchEnforcesMax() throws Exception {
        String code = code("workbench", "ArmorWorkbenchAdapter.java");
        assertTrue(code.contains("count(module) < module.maxCount()"),
                "★ canInstallOne 必须比 maxCount：第 5 个侵蚀模块要装不进去");
        assertTrue(code.contains("public int maxInstallAmount(ItemStack stack)"),
                "必须覆写 maxInstallAmount（界面据此判断按钮是否可用）");
        assertTrue(code.contains("public ItemStack uninstallAll(ItemStack device, String typeId)"),
                "必须覆写 uninstallAll（一次拆下全部颗数）");
        assertTrue(code.contains("new ItemStack(module.moduleItem(), count)"),
                "listModules/uninstallAll 必须输出带数量的栈");
    }
}
