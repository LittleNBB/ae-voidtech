package dev.voidcore.logic;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 手杖机制迁移的源码接线契约（纯 JDK，不加载 Minecraft）。
 *
 * <p>行为回归在 {@link VoidWandInteractionTest}、{@link VoidWandComponentsTest}、
 * {@link VoidSlashClientStateTest} 与 {@link VoidSlashEffectTest}；本类只钉住
 * 生产入口确实切到新 owner、旧静态状态/直接组件访问确实消失。</p>
 */
class VoidWandMigrationContractTest {

    @Test
    @DisplayName("VoidWandItem 只保留平台回调并委托交互 owner")
    void itemDelegatesToInteraction() throws IOException {
        String code = code("src/main/java/dev/voidcore/item/VoidWandItem.java");
        assertTrue(code.contains("VoidWandInteraction.begin"));
        assertTrue(code.contains("VoidWandInteraction.use"));
        assertTrue(code.contains("VoidWandInteraction.stopUsing"));
        assertTrue(code.contains("VoidWandInteraction.releaseUsing"));
        assertFalse(code.contains("PRESSES"));
        assertFalse(code.contains("editBlock"));
        assertFalse(code.contains("readPlugins"));
        assertFalse(code.contains("writePlugins"));
    }

    @Test
    @DisplayName("网络释放入口转换为 nullable Aim，飞行接收交给客户端状态 owner")
    void networkConvertsAtEntryAndRoutesClientState() throws IOException {
        String code = code("src/main/java/dev/voidcore/wand/VoidSlashNetwork.java");
        assertTrue(code.contains("VoidWandInteraction.submit"));
        assertTrue(code.contains("message.aim()"));
        assertTrue(code.contains("VoidSlashClientState.acceptFlight"));
        assertFalse(code.contains("CLIENT_WAVES"));
        assertFalse(code.contains("VoidWandItem"));
    }

    @Test
    @DisplayName("斩击服务经组件适配器读插件并把结果返回交互层")
    void serviceUsesComponentsAndReturnsOutcome() throws IOException {
        String code = code("src/main/java/dev/voidcore/wand/VoidSlashService.java");
        assertTrue(code.contains("VoidWandComponents.readPlugins"));
        assertTrue(code.contains("Sessions.LaunchOutcome"));
        assertTrue(code.contains("VoidSlashEffect.affect"));
        assertFalse(code.contains("VoidWandItem"));
        assertFalse(code.contains("VoidSlashBlock.affect"));
    }

    @Test
    @DisplayName("工作台适配器经组件适配器读写，不再直接访问物品类")
    void workbenchUsesComponents() throws IOException {
        String code = code("src/main/java/dev/voidcore/workbench/WandWorkbenchAdapter.java");
        assertTrue(code.contains("VoidWandComponents.readPlugins"));
        assertTrue(code.contains("VoidWandComponents.writePlugins"));
        assertFalse(code.contains("VoidWandItem"));
    }

    @Test
    @DisplayName("客户端 tick/清理与渲染读取均经过 VoidSlashClientState")
    void clientAndRendererUseClientState() throws IOException {
        String client = code("src/main/java/dev/voidcore/wand/VoidSlashClient.java");
        String renderer = code("src/main/java/dev/voidcore/wand/VoidSlashRenderer.java");
        assertTrue(client.contains("VoidSlashClientState.tick"));
        assertTrue(client.contains("VoidSlashClientState.clear"));
        assertTrue(client.contains("VoidSlashClientState.isEmpty"));
        assertTrue(renderer.contains("VoidSlashClientState.waves"));
        assertFalse(client.contains("CLIENT_WAVES"));
        assertFalse(renderer.contains("CLIENT_WAVES"));
    }

    @Test
    @DisplayName("斩击方块碰撞入口与斩击波共用 VoidSlashEffect")
    void blockAndWaveShareEffect() throws IOException {
        String block = code("src/main/java/dev/voidcore/block/VoidSlashBlock.java");
        String effect = code("src/main/java/dev/voidcore/world/VoidSlashEffect.java");
        assertTrue(block.contains("VoidSlashEffect.affect"));
        assertFalse(block.contains("LAST_HURT_TICK_KEY"));
        assertFalse(block.contains("living.hurt"));
        assertTrue(effect.contains("voidcore.void_slash_last_hurt_tick"));
        assertTrue(effect.contains("Policy.apply"));
    }

    @Test
    @DisplayName("服务器 tick/stop 驱动新会话清理 owner")
    void eventsDriveInteractionCleanup() throws IOException {
        String code = code("src/main/java/dev/voidcore/wand/VoidSlashEvents.java");
        assertTrue(code.contains("VoidWandInteraction.discardInvalidPresses"));
        assertTrue(code.contains("VoidWandInteraction.clearPresses"));
    }

    private static String code(String path) throws IOException {
        String source = Files.readString(Path.of(path), StandardCharsets.UTF_8);
        String withoutBlocks = source.replaceAll("(?s)/\\*.*?\\*/", "");
        return withoutBlocks.replaceAll("(?m)//.*$", "");
    }
}
