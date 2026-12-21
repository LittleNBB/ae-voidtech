package dev.voidcore.upgrade.net;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 升级树发布广播与目标核心解析的接线契约测试（纯 JDK + JUnit，不碰 Minecraft 类）。
 *
 * <p>行为级回归在 {@code phase2dTest} 的
 * {@code dev.voidcore.upgrade.net.UpgradeTreeSyncSenderBroadcastTest} 中，用真实
 * {@link UpgradeTreeSyncPayload} 验证旧广播默认空队列问题与逐玩家队列。本类只守住
 * 纯 JDK 测试源集能静态核对的接线：广播不得再走会丢队列的全局发送，单玩家与广播共用
 * 队列填充，以及核心解析保持菜单优先、无效菜单失败关闭和 CoreAccessService 回退。</p>
 */
@DisplayName("升级树发布广播接线契约")
class UpgradeTreeSyncBroadcastContractTest {

    private static final Path JAVA = Path.of("src", "main", "java", "dev", "voidcore");

    private static String code(String relative) throws IOException {
        String src = Files.readString(JAVA.resolve(relative))
                .replace("\r\n", "\n");
        src = src.replaceAll("(?s)/\\*.*?\\*/", "");
        StringBuilder out = new StringBuilder(src.length());
        for (String line : src.split("\n", -1)) {
            int cut = line.indexOf("//");
            out.append(cut >= 0 ? line.substring(0, cut) : line).append('\n');
        }
        return out.toString();
    }

    private static String methodBody(String source, String signatureStart) {
        int start = source.indexOf(signatureStart);
        assertTrue(start >= 0, "缺少方法：" + signatureStart);
        int brace = source.indexOf('{', start);
        assertTrue(brace >= 0, "方法没有方法体：" + signatureStart);
        int depth = 0;
        for (int i = brace; i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return source.substring(brace + 1, i);
                }
            }
        }
        throw new AssertionError("方法体未闭合：" + signatureStart);
    }

    @Test
    @DisplayName("发布广播不再调用 sendToAllPlayers，而是逐玩家复用 buildPayloadFor")
    void publishBroadcastSendsPerPlayerPayload() throws IOException {
        String sender = code("upgrade/net/UpgradeTreeSyncSender.java");
        String broadcast = methodBody(sender, "public static void broadcastAfterPublish()");

        assertFalse(broadcast.contains("sendToAllPlayers"),
                "旧广播直接发送 buildCurrentPayload() 的默认空队列载荷，会清空在线玩家队列视图");
        assertTrue(broadcast.contains("broadcastPayloads("),
                "广播必须走逐玩家发包单元");
        assertTrue(broadcast.contains("UpgradeTreeSyncSender::buildPayloadFor"),
                "广播必须复用单玩家路径的 buildPayloadFor 以携带各自核心队列");
        assertTrue(broadcast.contains("PacketDistributor.sendToPlayer"),
                "逐玩家发送必须仍使用 sendToPlayer 目标玩家通道");

        // 基础载荷只构建一次：所有在线玩家拿到同一已发布 generation 的树。
        String baseLine = "UpgradeTreeSyncPayload base = buildCurrentPayload();";
        int firstBase = broadcast.indexOf(baseLine);
        int firstBroadcast = broadcast.indexOf("broadcastPayloads(");
        assertTrue(firstBase >= 0 && firstBase < firstBroadcast,
                "同一发布代的基础载荷必须在逐玩家广播前构建一次");
        assertTrue(broadcast.indexOf("buildCurrentPayload()", firstBase + baseLine.length()) < 0,
                "广播路径不得为每个玩家重建树快照，避免跨代混发");
    }

    @Test
    @DisplayName("单玩家 sendTo 与广播共用 buildPayloadFor 队列填充语义")
    void singlePlayerAndBroadcastShareQueueFilling() throws IOException {
        String sender = code("upgrade/net/UpgradeTreeSyncSender.java");
        String sendTo = methodBody(sender, "public static void sendTo(ServerPlayer player)");
        assertTrue(sendTo.contains("buildPayloadFor(player)"),
                "单玩家发送必须继续走带队列的 buildPayloadFor");
        assertTrue(sender.contains("static UpgradeTreeSyncPayload buildPayloadFor("),
                "广播与单玩家共用的基础载荷重载必须存在");
        String fill = methodBody(sender, "static UpgradeTreeSyncPayload fillQueue(");
        assertTrue(fill.contains("!base.available()"),
                "不可用树必须直接返回基础载荷，不调用核心队列构造");
        assertTrue(fill.contains("queuePayload == null"),
                "无授权核心时必须直接返回基础载荷");
        assertTrue(fill.contains("queuePayload.build(base)"),
                "授权核心的队列必须通过核心填充入口写入基础载荷");
        assertTrue(fill.contains("catch (RuntimeException"),
                "队列构造异常时仍降级为只发升级树");
    }

    @Test
    @DisplayName("目标核心解析保持菜单优先与无效菜单失败关闭，并保留 CoreAccessService 回退")
    void coreResolutionKeepsMenuFirstAndFailClosed() throws IOException {
        String sender = code("upgrade/net/UpgradeTreeSyncSender.java");
        String resolve = methodBody(sender, "private static dev.voidcore.blockentity.PowerCoreBlockEntity resolveCoreOf(");

        int menuBranch = resolve.indexOf("instanceof");
        int menuCall = resolve.indexOf("getCoreForPurchase()");
        int serviceCall = resolve.indexOf("CoreAccessService.get().resolve(player)");
        assertTrue(menuBranch >= 0 && menuCall > menuBranch,
                "存在 UpgradeTreeMenu 时必须优先读取菜单核心");
        assertTrue(serviceCall > menuCall,
                "CoreAccessService 会话绑定只能作为非菜单路径的回退");
        assertTrue(resolve.contains("return treeMenu.getCoreForPurchase();"),
                "菜单路径必须直接返回 getCoreForPurchase()，返回 null 是结论");
        assertFalse(resolve.contains("treeMenu.getCoreForPurchase() == null")
                        || resolve.contains("treeMenu.getCoreForPurchase() != null"),
                "无效菜单返回 null 时必须失败关闭，不得退回 CoreAccessService 旧绑定");
    }

    @Test
    @DisplayName("VoidCore 仍将发布 hook 指向广播入口，登录仍走单玩家发送")
    void publishHookAndJoinWiringUnchanged() throws IOException {
        String core = code("VoidCore.java");
        assertTrue(core.contains("UpgradeTreeHolder.setPostPublishBroadcastHook(UpgradeTreeSyncSender::broadcastAfterPublish)"),
                "发布后广播必须仍由窄 hook 注入");
        assertTrue(core.contains("NeoForge.EVENT_BUS.addListener(UpgradeTreeSyncSender::onPlayerJoin)"),
                "玩家登录补发必须仍挂在游戏总线");
        String holder = code("upgrade/UpgradeTreeHolder.java");
        assertTrue(holder.contains("broadcastHook.run()"),
                "publish 成功换引用后必须调用广播 hook");
    }
}
