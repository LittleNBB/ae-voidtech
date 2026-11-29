package dev.voidcore.upgrade.net;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 购买请求通道的<b>接线契约测试</b>（纯 JDK + JUnit，不碰任何 Minecraft 类）。
 *
 * <h2>这组测试防的是哪一次事故</h2>
 * <p>2026-11-29 的客户端崩溃（{@code run/crash-reports/crash-2026-11-29_15.05.16-client.txt}）：
 * 客户端在 {@code UpgradeTreeScreen#tryBuy} 里发 {@code voidcore:upgrade_buy_request}，
 * 而这个 payload <b>从来没有被注册过</b>。NeoForge 的
 * {@code NetworkRegistry#checkPacket}（{@code NetworkRegistry.java:457-469}）在客户端
 * 发送前硬校验目标 id 是否在「已协商通道」里，不在就抛
 * {@code UnsupportedOperationException: Payload %s may not be sent to the server!}，
 * 直接崩游戏。</p>
 *
 * <p><b>为什么这类错误必须用文本级测试守住</b>：它是纯粹的「接线缺失」——
 * 包类型定义了、客户端在用、编解码也写好了，唯独少了一行
 * {@code modEventBus.addListener(...)}。这种缺陷<b>编译期完全看不出来</b>
 * （{@code UpgradeBuyRequestPayload} 和 handler 都是合法代码），
 * 单测也测不到（构造 payload 要先有 {@code ResourceLocation}，而本项目的
 * test 源集零 MC 依赖 —— 见 {@code build.gradle} 第 34–49 行的记账）。
 * 它只在「玩家真的点了一下」的那一刻爆炸。</p>
 *
 * <p>所以这里检查的是源码文本里的<b>接线形态</b>：注册方法被谁调用、注册到哪条总线、
 * 用的是单向还是双向、协议版本是多少。这些都是「改错了不会报错、只会在实机里炸」的点。</p>
 */
@DisplayName("购买请求通道接线契约")
class UpgradeBuyRequestChannelTest {

    /** 从 Gradle 的 test 工作目录（项目根）回推。 */
    private static final Path JAVA = Path.of("src", "main", "java", "dev", "voidcore");

    private static String read(String relative) throws IOException {
        return Files.readString(JAVA.resolve(relative));
    }

    /**
     * 去掉注释后再断言。
     *
     * <p><b>为什么必须这一步</b>：「不要写 {@code context.enqueueWork}」这类断言若直接扫全文，
     * 会被<b>解释为什么不写它的 javadoc</b>判成违规 —— 文档里当然会提到这个调用的名字。
     * 只扫真正的代码行，断言才在说「代码里没有」，而不是「文件里不许出现这个词」。</p>
     *
     * <p>实现很朴素（<b>不是</b>完整的 Java 词法分析）：整段去掉 {@code /* *}{@code /} 块注释，
     * 再逐行去掉 {@code //} 之后的内容。对本项目足够 —— 这里的源码文本检查只关心
     * 「某个调用/字符串出现在代码里还是出现在注释里」，而字符串字面量里含 {@code //} 的
     * 情形在这几个文件里不存在。</p>
     */
    private static String readCode(String relative) throws IOException {
        String src = read(relative);
        // 块注释：非贪婪，跨行。
        src = src.replaceAll("(?s)/\\*.*?\\*/", "");
        StringBuilder out = new StringBuilder(src.length());
        for (String line : src.split("\n", -1)) {
            int cut = line.indexOf("//");
            out.append(cut >= 0 ? line.substring(0, cut) : line).append('\n');
        }
        return out.toString();
    }

    // ---------------------------------------------------------------- 1

    @Test
    @DisplayName("VoidCore 在 mod 事件总线上注册了购买请求 handler（崩溃的直接修复点）")
    void handlerIsRegisteredOnModBus() throws IOException {
        String src = read("VoidCore.java");

        // 精确到「modEventBus.addListener(UpgradeBuyRequestHandler::registerPayloads)」这个形态。
        // 不能只查类名出现：那可能是别的引用（例如 import 或注释）。
        assertTrue(src.contains("UpgradeBuyRequestHandler::registerPayloads"),
                "VoidCore 必须调用 UpgradeBuyRequestHandler::registerPayloads —— "
                        + "缺这一行就会重现 2026-11-29 的客户端崩溃");

        // 必须是 modEventBus 而不是 NeoForge.EVENT_BUS：
        // RegisterPayloadHandlersEvent 实现 IModBusEvent，挂到游戏总线收不到事件，
        // 于是又回到「从未注册」的状态 —— 而且这次看起来像是「已经注册了」。
        assertFalse(src.contains("EVENT_BUS.addListener(UpgradeBuyRequestHandler::registerPayloads"),
                "payload 注册必须挂 mod 事件总线；NeoForge.EVENT_BUS 收不到 RegisterPayloadHandlersEvent");
        assertFalse(src.contains("EVENT_BUS.addListener(dev.voidcore.upgrade.net.UpgradeBuyRequestHandler::"),
                "payload 注册必须挂 mod 事件总线（RegisterPayloadHandlersEvent 是 IModBusEvent）");
    }

    // ---------------------------------------------------------------- 2

    @Test
    @DisplayName("只注册 playToServer，绝不 playBidirectional")
    void registersServerboundOnly() throws IOException {
        String src = read("upgrade/net/UpgradeBuyRequestHandler.java");

        assertTrue(src.contains("playToServer("),
                "购买请求必须用 playToServer 注册（客户端 → 服务端）");

        // playBidirectional 会把同一个 handler 也注册到 CLIENTBOUND 方向，
        // 等于多开一个「别人能发给你」的入口。方向多一个就是攻击面多一个。
        assertFalse(src.contains("playBidirectional("),
                "购买请求是单向的：多注册一个 CLIENTBOUND 方向只是多一个可被伪造的入口");
        assertFalse(src.contains("playToClient("),
                "服务端永远不会把购买请求发给客户端");
    }

    // ---------------------------------------------------------------- 3

    @Test
    @DisplayName("handler 不再自行 enqueueWork（MainThreadPayloadHandler 已包一层）")
    void handlerDoesNotDoubleEnqueue() throws IOException {
        // 用去注释后的源码：本类 javadoc 恰好会解释「为什么不再包 enqueueWork」，
        // 直接扫全文会把那段解释判成违规。见 readCode 的注释。
        String src = readCode("upgrade/net/UpgradeBuyRequestHandler.java");

        // PayloadRegistrar#register（PayloadRegistrar.java:166-168）在 HandlerThread.MAIN
        // 时会自动把 handler 包进 MainThreadPayloadHandler，而后者的 handle 就是
        // context.enqueueWork(() -> handler.handle(...))。
        // 再包一层是纯重复：多一次排队，还让「这段代码在哪个线程跑」需要读两层才能确认。
        assertFalse(src.contains("enqueueWork"),
                "registerPayloads 用默认 registrar（MAIN 线程）时，handler 已由 "
                        + "MainThreadPayloadHandler 切到主线程；代码里不要再包 context.enqueueWork");
    }

    // ---------------------------------------------------------------- 4

    @Test
    @DisplayName("协议版本升到 2（线格式加了 expectedLevel 字段）")
    void protocolVersionBumpedForNewField() throws IOException {
        String payload = read("upgrade/net/UpgradeBuyRequestPayload.java");

        assertTrue(payload.contains("PROTOCOL_VERSION = \"2\""),
                "线格式从「gen + nodeId」变成「gen + nodeId + level」，必须把协议版本升到 2。"
                        + "NeoForge 只按版本字符串协商，不校验 codec 布局 —— 版本不升，"
                        + "1 代客户端配 2 代服务端会按 3 个字段去解 2 字段的包");

        // 三个字段的读写顺序必须与 composite 声明一致
        assertTrue(payload.contains("UpgradeBuyRequestPayload::expectedGeneration")
                        && payload.contains("UpgradeBuyRequestPayload::nodeId")
                        && payload.contains("UpgradeBuyRequestPayload::expectedLevel"),
                "STREAM_CODEC 必须同时携带 generation / nodeId / expectedLevel 三个字段");
    }

    // ---------------------------------------------------------------- 5

    @Test
    @DisplayName("幂等闸门存在，且结果枚举能区分「版本过期」与「重复提交」")
    void idempotencyGateIsDistinguishable() throws IOException {
        String payload = read("upgrade/net/UpgradeBuyRequestPayload.java");
        // 用去注释后的源码：本阶段的 handler 注释里</b>会解释</b>「为什么不再自己比等级」，
        // 全文扫描会把那段解释里出现的符号判成违规（见 readCode）。
        String handler = readCode("upgrade/net/UpgradeBuyRequestHandler.java");
        String gate = read("upgrade/UpgradePurchaseGate.java");

        assertTrue(payload.contains("STALE_LEVEL"),
                "Result 必须有 STALE_LEVEL：把「重复/连点」与「/reload 导致版本过期」"
                        + "混成一个枚举值，会让排查「点一次扣两次料」时失去唯一线索");

        assertTrue(handler.contains("hasExpectedLevel()"),
                "handler 必须按 hasExpectedLevel() 决定这一条请求是否带了等级："
                        + "旧的二参构造（LEVEL_UNSPECIFIED）不能被当成 0 级去用");

        // 本阶段（M2-052）的结构性要求：**幂等比较只在 UpgradePurchaseGate 一处**。
        //
        // 早期实现把它写在 handler 里，但升级有两条入口（终端升级树走网络包，
        // 核心菜单走 vanilla 按钮包），只写在一处就有第二条入口天然绕过它；
        // 两处各写一遍则是本项目禁止的「两处真相」。所以断言变成：
        //   ① gate 里有精确相等比较（不是 >=，后者退化成「客户端说什么都信」）；
        //   ② handler 里**没有**这个比较，只把等级转发给核心。
        assertTrue(gate.contains("expectedLevel != current"),
                "闸门必须是精确相等判定（!=），用 >= 会退化成信任客户端");
        assertFalse(handler.contains("payload.expectedLevel() != "),
                "handler 不得自行比较等级 —— 幂等判定只允许存在于 UpgradePurchaseGate，"
                        + "否则网络入口与菜单入口就是两套规则");
        assertTrue(handler.contains("expectedLevel)"),
                "handler 必须把 expectedLevel 传给核心（tryUpgrade 的三参形式）——"
                        + "不传的话闸门拿不到输入，等于没有幂等保护");
    }

    // ---------------------------------------------------------------- 6

    @Test
    @DisplayName("resolveCore 同时认升级树菜单与发电核心菜单（否则升级树里永远买不了）")
    void resolveCoreHandlesBothMenus() throws IOException {
        String src = read("upgrade/net/UpgradeBuyRequestHandler.java");

        assertTrue(src.contains("instanceof UpgradeTreeMenu"),
                "必须认 UpgradeTreeMenu：升级树正是从终端打开的，"
                        + "只认 PowerCoreMenu 会让这里恒返回 null，购买一律以 INVALID 丢弃");
        assertTrue(src.contains("instanceof PowerCoreMenu"),
                "必须保留 PowerCoreMenu 分支：空手右键核心的状态页也可能是购买入口之一");

        // 核心必须从菜单反查，绝不能从包里取坐标 —— 后者等于允许远程升级任意方块实体。
        assertTrue(src.contains("getCoreForPurchase()"),
                "核心必须从菜单反查（getCoreForPurchase），不能从客户端可控的数据里取");
    }

    // ---------------------------------------------------------------- 7

    @Test
    @DisplayName("客户端发包时带上了本地等级（幂等闸门的输入）")
    void screenSendsExpectedLevel() throws IOException {
        String src = read("client/UpgradeTreeScreen.java");

        assertTrue(src.contains("levelOf(node)"),
                "UpgradeTreeScreen#tryBuy 必须把 levelOf(node) 作为 expectedLevel 发上去；"
                        + "不带的话服务端无法识别连点/重发，双击会连升两级、扣两份料");
    }
}
