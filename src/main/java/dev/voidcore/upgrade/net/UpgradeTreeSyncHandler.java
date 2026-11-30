package dev.voidcore.upgrade.net;

import dev.voidcore.VoidCore;
import dev.voidcore.upgrade.client.ClientTreeState;
import dev.voidcore.upgrade.client.ClientUpgradeTreeSnapshot;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 客户端接收升级树同步包的处理器。
 *
 * <h2>为什么这个类可以用 {@code ClientTreeState}</h2>
 * {@link ClientTreeState} 是**零 Minecraft 依赖**的纯 Java 类
 * （只 import {@code UpgradeNode} 与 JDK 集合），所以服务端加载本类不会连带加载
 * 任何客户端专用类型 —— 满足验收标准「Dedicated Server 不引入客户端类依赖」。
 *
 * <p>真正需要注意的是**不要**在这里 import 任何 {@code net.minecraft.client.*}
 * 或 GUI 类。本类只做「把包写进状态机」，UI 自己去轮询状态。</p>
 *
 * <h2>线程</h2>
 * NeoForge 的 {@code PayloadRegistrar} 默认把 handler 包一层，切到主线程执行
 * （{@code RegisterPayloadHandlersEvent} 的 javadoc 原文：
 * "By default, PayloadRegistrar will wrap handlers so they execute on the main thread
 * instead of the network thread"）。所以我们不需要自己 {@code context.enqueueWork(...)}。
 *
 * <p>即便如此，{@link ClientTreeState} 内部仍用 CAS 写不可变 State，
 * 对「万一某天有人在网络线程调它」也是安全的。</p>
 *
 * <h2>收到包之后的 GUI 刷新（用户裁决 §4.5）</h2>
 * 本类**不做**任何 UI 操作 —— 那会引入客户端类依赖，也会在无界面环境（Dedicated Server）下崩。
 * GUI 侧的约定是：
 * <ol>
 *   <li>界面每帧查 {@link ClientTreeState#snapshot()}；</li>
 *   <li>发现 {@code generation()} 与自己缓存的版本不同 → 重建本地缓存；</li>
 *   <li>缓存的节点一律只存 {@code String id}，用时按 id 查，不长期持有节点对象。</li>
 * </ol>
 * 这样「已打开的界面在 /reload 后显示新数据」是靠**比较版本号**自动达成的，
 * 不需要从网络线程反向去戳 GUI。
 */
public final class UpgradeTreeSyncHandler {

    private UpgradeTreeSyncHandler() {
    }

    /**
     * 处理服务端发来的同步包。
     *
     * <p>三种情况：</p>
     * <ul>
     *   <li>{@code available == false}：服务端明确说「当前没有可用的升级树」。
     *       进 {@link ClientTreeState#markUnavailable}，{@code canOpenTree()} 变 false，
     *       但**核心 GUI 的其它功能不受影响**（用户裁决 §4 末段）。</li>
     *   <li>{@code available == true} 且代数更新：接受，状态进 READY。</li>
     *   <li>{@code available == true} 但代数不新：丢弃（重复包/过期包）。</li>
     * </ul>
     */
    public static void handle(UpgradeTreeSyncPayload payload, IPayloadContext context) {
        // ---- 队列段：无条件接受（与树的代数判定完全独立）----
        //
        // 【为什么必须放在最前面且不看 available】
        // 队列更新与 generation 无关：玩家加入一项、材料到齐、合成进度推进，
        // 都不会改变 generation。若把队列数据塞进下面「只接受更大代数」的判定，
        // 第二次以后的队列更新会全部被当成过期包丢掉 ——
        // 表现是「队列面板只在 reload 后变一次，之后永远不动」。
        //
        // available=false（树不可用）时队列仍然要收：那时玩家可能正看着
        // 「升级树不可用」的提示，而队列里还有他排好的项 —— 清掉它会让计划消失。
        dev.voidcore.upgrade.client.ClientQueueState.accept(
                new dev.voidcore.upgrade.client.ClientQueueState.Snapshot(
                        payload.queue(), payload.queueAction(), payload.pauseReason(),
                        payload.queueLimit(), payload.autoResearchPaused()));

        if (!payload.available()) {
            ClientTreeState.markUnavailable(payload.generation());
            VoidCore.LOGGER.info("[voidcore] 服务端报告升级树不可用（generation {}）",
                    payload.generation());
            return;
        }

        ClientUpgradeTreeSnapshot incoming =
                ClientUpgradeTreeSnapshot.of(payload.generation(), payload.nodes());

        boolean accepted = ClientTreeState.accept(incoming);
        if (accepted) {
            VoidCore.LOGGER.info("[voidcore] 已同步升级树：generation {}，{} 个节点",
                    incoming.generation(), incoming.size());
        } else {
            // 不刷屏：快速连续 reload 时这里会连续触发，用 debug 级
            VoidCore.LOGGER.debug("[voidcore] 丢弃过期/重复的升级树包（generation {}）",
                    incoming.generation());
        }
    }
}
