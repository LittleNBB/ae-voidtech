package dev.voidcore.armor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 相位退出与装备事件接线的源码契约（纯 JDK + JUnit，不碰 Minecraft）。
 *
 * <p>test 源集零 Minecraft 依赖，无法在测试里启动服务端或触发真实的
 * {@code LivingEquipmentChangeEvent} / {@code PlayerTickEvent}。因此本类只做静态
 * 源码接线断言：先去注释、再按大括号配对提取方法体，并在空白归一化后的方法体内检查
 * 关键语句与顺序，不逐字锁死缩进、换行或注释措辞。</p>
 *
 * <p>覆盖范围：</p>
 * <ul>
 *   <li>{@code VoidArmorCleanup.onEquipmentChange} 不再直接清相位，只保留侵蚀与
 *       PORTAL 清理接线；</li>
 *   <li>{@code VoidArmorEvents.onPlayerTickPreArmorState} 保留服务端守卫、
 *       无齐套早退，且模块状态机先于相位服务；</li>
 *   <li>{@code VoidPhaseService.tickServer} 只在 {@code tryEscape} 成功分支
 *       {@code release} 并 {@code syncIfChanged}；</li>
 *   <li>{@code VoidArmorCleanup} 四生命周期清理顺序与 item75 传送门遍历清理保全；</li>
 *   <li>{@code VoidArmorNetHandler.handlePhaseToggle} 唯一状态回包读
 *       {@code state.phaseEngaged()}，保留意图判定、三条聊天提示与原始日志。</li>
 * </ul>
 *
 * <p>真实装备事件、碰撞/teleport、Mixin 与客户端包时序不在本测试范围内（Deferred）。</p>
 */
class VoidPhaseExitWiringContractTest {

    private static final Path MAIN = Path.of("src", "main", "java", "dev", "voidcore");
    private static final Path CLEANUP = MAIN.resolve("armor/VoidArmorCleanup.java");
    private static final Path EVENTS = MAIN.resolve("armor/VoidArmorEvents.java");
    private static final Path PHASE_SERVICE = MAIN.resolve("armor/phase/VoidPhaseService.java");
    private static final Path NET_HANDLER = MAIN.resolve("armor/net/VoidArmorNetHandler.java");

    private static String code(Path path) throws IOException {
        assertTrue(Files.exists(path), "找不到源码：" + path.toAbsolutePath());
        String source = Files.readString(path, StandardCharsets.UTF_8).replace("\r\n", "\n");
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

    private static String body(Path path, String signature) throws IOException {
        return normalized(methodBody(code(path), signature));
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

    private static void assertOrder(String body, String first, String second, String message) {
        int firstAt = indexOf(body, first);
        int secondAt = indexOf(body, second);
        assertTrue(firstAt < secondAt,
                message + "：期望 [" + first + "] 出现在 [" + second + "] 之前");
    }

    @Test
    @DisplayName("装备变化：无相位直接清理或额外 tick，保留服务端守卫、侵蚀先判、CHEST 早退与 PORTAL 条件同步")
    void equipmentChangeOnlyKeepsErosionAndPortalCleanup() throws IOException {
        String body = body(CLEANUP,
                "public static void onEquipmentChange(LivingEquipmentChangeEvent event)");

        // 相位退出改由正常 tick 的安全脱困负责；装备事件不得直接改碰撞/状态或额外跑相位 tick。
        for (String forbidden : new String[] {
                "VoidPhaseService",
                "onPlayerRemoved",
                "setPhaseEngaged",
                "noPhysics",
                "noGravity",
                "tickServer",
                "tryEscape",
                "isFullSet"}) {
            assertFalse(body.contains(forbidden),
                    "装备事件不得直接处理相位或触发额外 tick：" + forbidden);
        }

        int guard = indexOf(body,
                "if (!(event.getEntity() instanceof ServerPlayer player) || player.level().isClientSide()) { return; }");
        int erosion = indexOf(body,
                "if (!VoidArmorItem.isModuleActive(player, VoidArmorModule.EROSION)) { VoidErosionService.cancelFor(player.getUUID()); }");
        int chestFilter = indexOf(body,
                "if (event.getSlot() != EquipmentSlot.CHEST) { return; }");
        int portal = indexOf(body,
                "if (!VoidArmorItem.isModuleActive(player, VoidArmorModule.PORTAL) && VoidPortalService.removeTransientFor(player.getUUID(), player.getServer()) != null) { VoidArmorNetHandler.sendPortalSync(player); }");

        assertTrue(guard < erosion, "服务端守卫必须在任何清理之前");
        assertTrue(erosion < chestFilter,
                "侵蚀 cancel 必须先于 CHEST 槽过滤（脱其它槽也可能破齐套）");
        assertTrue(chestFilter < portal,
                "非胸甲槽必须在 CHEST 早退处返回，不触碰 PORTAL 清理");
        assertEquals(1, count(body, "sendPortalSync"),
                "只有在 removeTransientFor 返回非 null 时才发送一次 portal 同步");
    }

    @Test
    @DisplayName("玩家 tick 接线：保留服务端守卫且无齐套早退，ArmorService 先于 PhaseService")
    void armorStateTickPrecedesPhaseServiceWithoutFullSetEarlyReturn() throws IOException {
        String body = body(EVENTS,
                "public static void onPlayerTickPreArmorState(PlayerTickEvent.Pre event)");

        int guard = indexOf(body,
                "if (!(event.getEntity() instanceof ServerPlayer serverPlayer) || serverPlayer.level().isClientSide()) { return; }");
        int armor = indexOf(body, "VoidArmorService.tickServer(serverPlayer);");
        int phase = indexOf(body, "VoidPhaseService.tickServer(serverPlayer);");

        assertTrue(guard < armor, "必须先过 ServerPlayer 与服务端守卫");
        assertTrue(armor < phase, "模块状态机必须先于相位服务刷新本 tick 生效集");
        assertFalse(body.contains("isFullSet"),
                "相位维护处理器不得加齐套早退：脱装备的当 tick 仍须由服务接续安全退出");
        assertEquals(1, count(body, "VoidArmorService.tickServer("));
        assertEquals(1, count(body, "VoidPhaseService.tickServer("));
    }

    @Test
    @DisplayName("相位 tickServer：release 与对应 syncIfChanged 同处 tryEscape 成功分支")
    void releaseAndSyncOnlyHappenInsideSuccessfulEscapeBranch() throws IOException {
        String body = body(PHASE_SERVICE, "public static void tickServer(ServerPlayer player)");

        String successBranch = "if (tryEscape(player, state)) { release(player, state); "
                + "syncIfChanged(player, before, state.phaseEngaged()); }";
        assertTrue(body.contains(successBranch),
                "tryEscape 成功分支必须依次 release 并 syncIfChanged，失败时保持 engaged 不发包");
        assertEquals(1, count(body, "tryEscape("), "tickServer 只应调用一次 tryEscape");
        assertEquals(1, count(body, "release("), "tickServer 只在脱困成功分支 release 一次");
        assertEquals(2, count(body, "syncIfChanged("),
                "tickServer 只在进入与退出两个边沿分支各同步一次");
        assertTrue(indexOf(body, successBranch) > indexOf(body, "if (!before) { return; }"),
                "退出流程必须在未 engaged 早退之后");
    }

    @Test
    @DisplayName("Cleanup 四生命周期：onPlayerRemoved 先于 forget/reset，Clone 用 original，item75 清理保全")
    void cleanupLifecycleOrderAndPortalTraversalCleanupPreserved() throws IOException {
        String death = body(CLEANUP, "public static void onLivingDeath(LivingDeathEvent event)");
        assertTrue(death.startsWith(
                        "if (!(event.getEntity() instanceof ServerPlayer player) || player.level().isClientSide()) { return; }"),
                "死亡清理必须保留服务端守卫");
        assertOrder(death, "VoidPhaseService.onPlayerRemoved(player);",
                "VoidArmorRuntime.forget(player.getUUID());",
                "死亡必须先 onPlayerRemoved 再 forget");
        assertOrder(death, "VoidPhaseService.onPlayerRemoved(player);",
                "VoidPortalService.removeTransientFor(player.getUUID(), player.getServer())",
                "死亡必须先还原相位再拆临时门对");
        assertTrue(death.contains(
                        "if (VoidPortalService.removeTransientFor(player.getUUID(), player.getServer()) != null) { VoidArmorNetHandler.sendPortalSync(player); }"),
                "死亡只在确实移除临时门对时发送 portal 同步");
        assertOrder(death, "VoidPortalService.clearTraversalFor(player.getUUID());",
                "VoidErosionService.cancelFor(player.getUUID());",
                "item75 遍历清理需保留且先于侵蚀 cancel");
        assertOrder(death, "VoidErosionService.cancelFor(player.getUUID());",
                "VoidArmorRuntime.forget(player.getUUID());",
                "死亡先侵蚀脱钩再 forget");

        String logout = body(CLEANUP,
                "public static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event)");
        assertTrue(logout.startsWith(
                        "if (!(event.getEntity() instanceof ServerPlayer player) || player.level().isClientSide()) { return; }"),
                "断线清理必须保留服务端守卫");
        assertOrder(logout, "VoidPhaseService.onPlayerRemoved(player);",
                "VoidArmorRuntime.forget(player.getUUID());",
                "断线必须先 onPlayerRemoved 再 forget");
        assertOrder(logout, "VoidPhaseService.onPlayerRemoved(player);",
                "VoidPortalService.clearAnchorsFor(player.getUUID());",
                "断线先还原相位再清临时锚点");
        assertOrder(logout, "VoidPortalService.clearAnchorsFor(player.getUUID());",
                "VoidPortalService.clearTraversalFor(player.getUUID());",
                "item75 断线清理顺序：clearAnchorsFor 后 clearTraversalFor");
        assertOrder(logout, "VoidPortalService.clearTraversalFor(player.getUUID());",
                "VoidPortalService.removeTransientFor(player.getUUID(), player.getServer());",
                "item75 遍历清理保持在 removeTransientFor 之前");
        assertOrder(logout, "VoidPortalService.removeTransientFor(player.getUUID(), player.getServer());",
                "VoidErosionService.cancelFor(player.getUUID());",
                "断线先拆门再侵蚀脱钩");
        assertOrder(logout, "VoidErosionService.cancelFor(player.getUUID());",
                "VoidArmorRuntime.forget(player.getUUID());",
                "断线先侵蚀脱钩再 forget");

        String clone = body(CLEANUP, "public static void onClone(PlayerEvent.Clone event)");
        assertTrue(clone.startsWith(
                        "if (!(event.getOriginal() instanceof ServerPlayer original) || original.level().isClientSide()) { return; }"),
                "Clone 清理必须判旧实体 original 且保留服务端守卫");
        assertOrder(clone, "VoidPhaseService.onPlayerRemoved(original);",
                "VoidPortalService.clearTraversalFor(original.getUUID());",
                "Clone 必须对旧实体 original 还原相位后再清遍历状态");
        assertOrder(clone, "VoidPortalService.clearTraversalFor(original.getUUID());",
                "VoidArmorRuntime.forget(original.getUUID());",
                "Clone 的 item75 遍历清理需保留且先于 forget");
        assertTrue(clone.contains("VoidArmorRuntime.forget(original.getUUID());"),
                "Clone 必须用 original 的 UUID 丢弃旧状态");
        assertFalse(clone.contains("getEntity()"),
                "Clone 不得误用新实体替代旧实体 original");

        String dimension = body(CLEANUP,
                "public static void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event)");
        assertTrue(dimension.startsWith(
                        "if (!(event.getEntity() instanceof ServerPlayer player) || player.level().isClientSide()) { return; }"),
                "换维度清理必须保留服务端守卫");
        assertOrder(dimension, "VoidPhaseService.onPlayerRemoved(player);",
                "VoidArmorRuntime.of(player).reset();",
                "换维度必须先 onPlayerRemoved 再 reset");
        assertOrder(dimension, "VoidPhaseService.onPlayerRemoved(player);",
                "VoidPortalService.removeTransientFor(player.getUUID(), player.getServer());",
                "换维度先还原相位再拆临时门对");
        assertOrder(dimension,
                "VoidPortalService.removeTransientFor(player.getUUID(), player.getServer());",
                "VoidPortalService.clearTraversalFor(player.getUUID());",
                "item75 换维度清理：removeTransientFor 后 clearTraversalFor");
        assertOrder(dimension, "VoidPortalService.clearTraversalFor(player.getUUID());",
                "VoidArmorNetHandler.sendPortalSync(player);",
                "换维度遍历清理需保留且先于 portal 同步");
        assertOrder(dimension, "VoidErosionService.cancelFor(player.getUUID());",
                "VoidErosionService.sync(player);",
                "换维度先侵蚀脱钩再同步雾状态");
        assertOrder(dimension, "VoidErosionService.sync(player);",
                "VoidArmorRuntime.of(player).reset();",
                "换维度最后 reset 运行时状态");
    }

    @Test
    @DisplayName("handlePhaseToggle：唯一状态回包读 state.phaseEngaged，保留意图判定、三条提示与日志")
    void phaseToggleRepliesWithAuthoritativeEngagedState() throws IOException {
        String body = body(NET_HANDLER,
                "public static void handlePhaseToggle(VoidPhaseTogglePayload payload, IPayloadContext context)");

        assertTrue(body.startsWith(
                        "if (!(context.player() instanceof ServerPlayer sp)) { VoidCore.LOGGER.warn("),
                "相位翻转包必须保留 ServerPlayer 守卫与 warn 日志");
        assertEquals(1, count(body, "sendPhaseState("), "handlePhaseToggle 只能有一处状态回包");
        assertTrue(body.contains("sendPhaseState(sp, state.phaseEngaged());"),
                "唯一状态回包必须发送服务端当前权威 phaseEngaged，而非预测值");
        assertFalse(body.replace(" ", "").contains("flipped&&after"),
                "不得再把 flipped && after 当作状态回包值");
        assertTrue(body.contains("boolean before = state.phaseWanted();"));
        assertTrue(body.contains("boolean reported = VoidPhaseService.toggle(sp);"));
        assertTrue(body.contains("boolean after = state.phaseWanted();"));
        assertTrue(body.contains("boolean flipped = before != after;"));
        for (String key : new String[] {
                "voidcore.msg.armor.phase.unavailable",
                "voidcore.msg.armor.phase.on",
                "voidcore.msg.armor.phase.off"}) {
            assertTrue(body.contains(key), "必须保留相位意图聊天提示键：" + key);
        }
        assertTrue(body.contains("sp.displayClientMessage(message, false);"),
                "三条聊天提示仍以聊天栏（非 actionbar）展示");
        assertTrue(body.contains(
                        "VoidCore.LOGGER.debug(\"[voidcore] 相位意图 {} by {}：{} → {}（toggle 返回 {}）\", "
                                + "payload.describe(), sp.getGameProfile().getName(), before, after, reported);"),
                "调试日志必须保留 before/after/reported 原值");
    }
}
