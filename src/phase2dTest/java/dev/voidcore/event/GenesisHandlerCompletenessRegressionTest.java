package dev.voidcore.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voidcore.VoidCore;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.WritableRegistry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 创生材料完整性守卫的直接行为回归（phase2dTest，真实 Minecraft 注册表与生产类）。
 *
 * <p>覆盖两层证据：</p>
 * <ol>
 *   <li><b>直接执行生产逻辑</b>：在真实 vanilla {@code Bootstrap} 后通过反射触发生产
 *       {@code GenesisHandler$Materials} 首次解析（标准 phase2d 无 AE2 物品，只解析出
 *       4 种），并调用生产判定 {@link GenesisHandler#hasAllRequiredMaterials} 验证
 *       不足六种时拒绝；随后注册假的 AE2 物品 id 并直接调用生产 {@code Materials.create()}
 *       验证六项齐全时按原顺序解析成功并通过判定。</li>
 *   <li><b>源码接线契约</b>：由于本 source set 无法构造真实 {@code ServerLevel} /
 *       {@code Player} 事件（不启动 FML、不创建世界），{@code onLeftClickBlock} 的
 *       早退顺序用去注释源码断言：入口守卫必须位于 {@code collectDrops}、
 *       {@code removeBlock}、{@code consumeOne}、产出与 {@code event.setCanceled(true)}
 *       之前，且六项齐全时保持原服务端→结构→冷却→材料收集→结算顺序。</li>
 * </ol>
 *
 * <p>不运行真实服务端、不启动 FML、不接触玩家存档；真实游戏内左键事件与 AE2 运行时
 * 交互仍为 Deferred。</p>
 */
class GenesisHandlerCompletenessRegressionTest {

    private static final Path HANDLER_SOURCE = Path.of("src", "main", "java", "dev", "voidcore",
            "event", "GenesisHandler.java");
    private static final String AE2_CHARGED = "ae2:charged_certus_quartz_crystal";
    private static final String AE2_FLUIX = "ae2:fluix_crystal";

    private static List<Item> incompleteAtInit;
    private static List<String> initLogs;

    @BeforeAll
    static void bootstrapAndInitializeIncompleteMaterials() throws Exception {
        ensureEmptyFmlModLists();
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();

        // 先于任何假 AE2 物品注册读取一次生产 Materials.ITEMS，钉住「解析不完整」的
        // 真实初始化路径：标准 phase2d 运行时没有 AE2 物品，create() 只会保留 4 种 vanilla 材料。
        try (LogCapture capture = new LogCapture()) {
            incompleteAtInit = materialItems();
            initLogs = capture.messages();
        }
    }

    @Test
    @DisplayName("材料解析不足六种：生产判定拒绝，一次性清晰日志列出缺失项，重复检查不刷日志")
    void incompleteResolutionIsRejectedWithSingleClearLog() throws Exception {
        assertEquals(4, incompleteAtInit.size(),
                "标准 phase2d 运行时无 AE2 物品，应只解析出 4 种 vanilla 材料");
        assertFalse(GenesisHandler.hasAllRequiredMaterials(incompleteAtInit),
                "解析结果少于六种时生产入口判定必须拒绝");

        String summary = initLogs.stream()
                .filter(message -> message.contains("Genesis ritual disabled"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("缺少一次性清晰日志：" + initLogs));
        assertTrue(summary.contains("4 of 6"), "日志应明确给出可解析数量：" + summary);
        assertTrue(summary.contains(AE2_CHARGED), "日志应列出缺失的 AE2 材料：" + summary);
        assertTrue(summary.contains(AE2_FLUIX), "日志应列出缺失的 AE2 材料：" + summary);
        assertTrue(summary.contains("left-clicking obsidian will be ignored"),
                "日志应说明合成已停用：" + summary);
        assertEquals(1, initLogs.stream()
                        .filter(message -> message.contains("Genesis ritual disabled")).count(),
                "一次性摘要日志只能出现一次：" + initLogs);

        try (LogCapture capture = new LogCapture()) {
            for (int i = 0; i < 32; i++) {
                assertFalse(GenesisHandler.hasAllRequiredMaterials(materialItems()));
            }
            assertTrue(capture.messages().isEmpty(),
                    "入口守卫只读取已解析列表，重复点击/判定不得逐次刷日志：" + capture.messages());
        }
    }

    @Test
    @DisplayName("一个或多个必需项解析失败时生产判定拒绝，六项齐全时通过")
    void productionPredicateRequiresExactlySixResolvedMaterials() throws Exception {
        ensureFakeAe2ItemsRegistered();
        List<Item> complete = createMaterialsFresh();
        assertEquals(6, complete.size(), "注册齐全后生产解析应得到六种材料");
        assertTrue(GenesisHandler.hasAllRequiredMaterials(complete), "六项齐全时判定必须允许继续");
        assertFalse(GenesisHandler.hasAllRequiredMaterials(complete.subList(0, 5)),
                "缺一个必需项必须拒绝");
        assertFalse(GenesisHandler.hasAllRequiredMaterials(complete.subList(0, 4)),
                "缺两个必需项必须拒绝");
        assertFalse(GenesisHandler.hasAllRequiredMaterials(List.of()), "全部缺失必须拒绝");
        assertFalse(GenesisHandler.hasAllRequiredMaterials(incompleteAtInit),
                "初始化时只解析出 4 种也必须拒绝");
    }

    @Test
    @DisplayName("六项齐全：真实 Materials.create 按原顺序解析六种材料且不产生缺料告警")
    void completeResolutionResolvesAllSixInOriginalOrder() throws Exception {
        ensureFakeAe2ItemsRegistered();
        List<Item> complete;
        try (LogCapture capture = new LogCapture()) {
            complete = createMaterialsFresh();
            assertTrue(capture.messages().isEmpty(),
                    "六项齐全时不得产生缺少材料告警：" + capture.messages());
        }
        assertEquals(6, complete.size());
        assertEquals(item(AE2_CHARGED), complete.get(0));
        assertEquals(item(AE2_FLUIX), complete.get(1));
        assertEquals(Items.COPPER_INGOT, complete.get(2));
        assertEquals(Items.IRON_INGOT, complete.get(3));
        assertEquals(Items.FLINT, complete.get(4));
        assertEquals(Items.DIAMOND, complete.get(5));
        assertTrue(GenesisHandler.hasAllRequiredMaterials(complete));
    }

    @Test
    @DisplayName("源码接线：入口守卫早于所有副作用，原服务端/结构/冷却/结算顺序与合同值保持")
    void productionEntryGuardPrecedesAllSideEffects() throws IOException {
        String source = strippedSource();
        String body = normalized(methodBody(source,
                "public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event)"));

        int server = indexOf(body, "if (!(event.getLevel() instanceof ServerLevel level)) { return; }");
        int spectator = indexOf(body, "if (player.isSpectator()) { return; }");
        int materials = indexOf(body, "if (!hasAllRequiredMaterials(Materials.ITEMS)) { return; }");
        int obsidian = indexOf(body, "if (!crusher.is(Blocks.OBSIDIAN)) { return; }");
        int bedrock = indexOf(body, "if (!level.getBlockState(pos.below(2)).is(Blocks.BEDROCK)) { return; }");
        int cooldown = indexOf(body, "if (!LAST_ATTEMPTS.tryBegin(who, now)) { return; }");
        int collect = indexOf(body, "List<ItemEntity> drops = collectDrops(level, pos.below());");
        int removeBlock = indexOf(body, "if (!level.removeBlock(pos, false)) {");
        int consume = indexOf(body, "consumeOne(entity)");
        int outputItem = indexOf(body, "ItemStack result = new ItemStack(ModItems.VOID_CORE.get());");
        int freshOutput = indexOf(body, "level.addFreshEntity(output);");
        int cancel = indexOf(body, "event.setCanceled(true);");

        assertTrue(server < spectator, "原服务端守卫须先于旁观者守卫");
        assertTrue(spectator < materials, "材料完整性守卫须在旁观者早退之后、结构判定之前");
        assertTrue(materials < obsidian && materials < bedrock, "材料守卫须位于结构判定之前");
        assertTrue(obsidian < bedrock, "结构判定顺序保持：黑曜石后基岩");
        assertTrue(bedrock < cooldown, "冷却须在结构成立后");
        assertTrue(cooldown < collect, "材料收集须在冷却通过后");
        assertTrue(collect < removeBlock && removeBlock < consume, "结算顺序保持：先移黑曜石、再扣料");
        assertTrue(consume < outputItem && outputItem < freshOutput, "产出须在扣料后且添加一次");
        assertTrue(freshOutput < cancel, "取消挖掘须在成功结算与产出后");
        for (String sideEffect : List.of(
                "collectDrops(", "removeBlock(pos", "consumeOne(entity)",
                "ModItems.VOID_CORE.get()", "addFreshEntity(output)", "event.setCanceled(true)")) {
            assertTrue(indexOf(body, sideEffect) > materials, "入口守卫必须早于副作用：" + sideEffect);
        }

        String guardSegment = body.substring(spectator, obsidian);
        assertFalse(guardSegment.contains("LOGGER"), "入口守卫分支不得逐次写日志");
        assertFalse(guardSegment.contains("setCanceled"), "入口守卫分支不得改变事件取消状态");
        assertEquals(1, count(body, "event.setCanceled"), "只能存在成功路径的一次取消事件");
        assertEquals(1, count(body, "level.removeBlock(pos, false)"), "只能存在成功路径的一次移除黑曜石");
        assertEquals(1, count(body, "consumeOne(entity)"), "只能存在成功路径的一次扣料调用");
        assertEquals(1, count(body, "new ItemEntity(level,"), "只能生成一个产物实体");
        assertEquals(1, count(body, "ModItems.VOID_CORE.get()"), "产物固定为 voidcore:void_core 且只取一次");
        assertTrue(body.contains("Component.translatable(\"voidcore.msg.genesis.missing\")"),
                "缺料文案键保持");
        assertTrue(body.contains("Component.translatable(\"voidcore.msg.genesis.ok\")"),
                "成功文案键保持");
        assertTrue(body.contains("output.setNoPickUpDelay();"), "产物无拾取延迟保持");
        assertTrue(body.contains("output.setDeltaMovement(0.0D, 0.2D, 0.0D);"), "产物弹跳保持");

        assertEquals("LAST_ATTEMPTS.clear();",
                normalized(methodBody(source, "public static void onServerStopped(ServerStoppedEvent event)")),
                "停服清理沿原实现");
        assertTrue(source.contains("private static final double MESSAGE_RADIUS = 3.0D;"));
        assertTrue(source.contains("private static final long COOLDOWN_TICKS = 5L;"));
        assertTrue(source.contains("private static final int MAX_TRACKED_PLAYERS = 512;"));
        assertTrue(source.contains("new GenesisAttemptCache(COOLDOWN_TICKS, MAX_TRACKED_PLAYERS)"));

        String createBody = normalized(methodBody(source, "private static List<Item> create()"));
        assertTrue(createBody.contains("VoidCore.LOGGER.warn(\"Genesis ritual disabled:"));
        assertEquals(1, count(createBody, "LOGGER.warn"), "材料解析摘要日志只在 create 中记录一次");
    }

    // ---------------------------------------------------------------------------------------
    // 真实注册表与生产 Materials 反射入口（只触发真实生产解析/判定，不复制判断）
    // ---------------------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private static List<Item> materialItems() throws Exception {
        Class<?> materials = Class.forName("dev.voidcore.event.GenesisHandler$Materials");
        Field items = materials.getDeclaredField("ITEMS");
        items.setAccessible(true);
        return (List<Item>) items.get(null);
    }

    @SuppressWarnings("unchecked")
    private static List<Item> createMaterialsFresh() throws Exception {
        Class<?> materials = Class.forName("dev.voidcore.event.GenesisHandler$Materials");
        Method create = materials.getDeclaredMethod("create");
        create.setAccessible(true);
        return (List<Item>) create.invoke(null);
    }

    private static void ensureFakeAe2ItemsRegistered() throws Exception {
        ensureItem(AE2_CHARGED);
        ensureItem(AE2_FLUIX);
    }

    private static void ensureItem(String id) throws Exception {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl == null) {
            throw new IllegalArgumentException("非法物品 id：" + id);
        }
        if (BuiltInRegistries.ITEM.getOptional(rl).isPresent()) {
            return;
        }
        unfreeze(BuiltInRegistries.ITEM);
        @SuppressWarnings({"unchecked", "rawtypes"})
        WritableRegistry<Item> raw = (WritableRegistry) BuiltInRegistries.ITEM;
        raw.register(ResourceKey.create(Registries.ITEM, rl),
                new Item(new Item.Properties()), RegistrationInfo.BUILT_IN);
    }

    private static void unfreeze(Object registry) throws Exception {
        registry.getClass().getMethod("unfreeze").invoke(registry);
    }

    private static Item item(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        return BuiltInRegistries.ITEM.getOptional(rl)
                .orElseThrow(() -> new IllegalStateException("missing fake item " + id));
    }

    /**
     * 与既有 phase2d 夹具一致的静态注册表前置：只补齐空的 LoadingModList/ModList，
     * 不启动 FML 扫描；缺少 FML 类时退回纯 vanilla bootstrap。
     */
    private static void ensureEmptyFmlModLists() {
        try {
            Class<?> loadingModList = Class.forName("net.neoforged.fml.loading.LoadingModList");
            loadingModList.getMethod("of", List.class, List.class, List.class, List.class, Map.class)
                    .invoke(null, List.of(), List.of(), List.of(), List.of(), Map.of());
            Class<?> modListClass = Class.forName("net.neoforged.fml.ModList");
            Object modList = modListClass.getMethod("of", List.class, List.class)
                    .invoke(null, List.of(), List.of());
            Field indexedMods = modListClass.getDeclaredField("indexedMods");
            indexedMods.setAccessible(true);
            indexedMods.set(modList, Map.of());
        } catch (ClassNotFoundException absentFml) {
            // 无 FML 类的运行时：vanilla Bootstrap 仍足够初始化物品注册表。
        } catch (ReflectiveOperationException unexpected) {
            throw new IllegalStateException("phase2d 测试夹具初始化失败", unexpected);
        }
    }

    // ---------------------------------------------------------------------------------------
    // 日志捕获与源码文本辅助（沿用项目既有契约测试写法）
    // ---------------------------------------------------------------------------------------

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

        @Override
        public void close() {
            logger.removeAppender(appender);
            appender.stop();
        }
    }

    private static final class CapturingAppender extends AbstractAppender {
        private final List<String> messages = new CopyOnWriteArrayList<>();

        CapturingAppender() {
            super("voidcore-genesis-guard-capture", null, null, false, Property.EMPTY_ARRAY);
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

    private static String strippedSource() throws IOException {
        assertTrue(Files.exists(HANDLER_SOURCE), "找不到源码：" + HANDLER_SOURCE.toAbsolutePath());
        String source = Files.readString(HANDLER_SOURCE, StandardCharsets.UTF_8).replace("\r\n", "\n");
        String withoutBlocks = source.replaceAll("(?s)/\\*.*?\\*/", "");
        return withoutBlocks.replaceAll("(?m)//.*$", "");
    }

    private static String normalized(String text) {
        return text.replaceAll("\\s+", " ").trim();
    }

    private static String methodBody(String code, String signature) {
        int signatureAt = code.indexOf(signature);
        assertTrue(signatureAt >= 0, "找不到方法：" + signature);
        int open = code.indexOf('{', signatureAt);
        assertTrue(open >= 0, "方法缺少方法体：" + signature);
        int depth = 0;
        for (int i = open; i < code.length(); i++) {
            char c = code.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return code.substring(open + 1, i);
                }
            }
        }
        throw new AssertionError("方法大括号不配对：" + signature);
    }

    private static int indexOf(String text, String needle) {
        int index = text.indexOf(needle);
        assertTrue(index >= 0, "缺少结构片段：" + needle);
        return index;
    }

    private static int count(String text, String needle) {
        int total = 0;
        for (int index = text.indexOf(needle); index >= 0;
                index = text.indexOf(needle, index + needle.length())) {
            total++;
        }
        return total;
    }
}
