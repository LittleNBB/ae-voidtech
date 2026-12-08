package dev.voidcore.upgrade.client;

import dev.voidcore.VoidCore;
import dev.voidcore.armor.net.VoidPortalClientMirror;
import dev.voidcore.armor.phase.VoidPhaseFlags;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

/**
 * 客户端连接生命周期：断开时清空当前服务器的客户端状态。
 *
 * <h2>为什么必须清（用户裁决 §3）</h2>
 * 「客户端状态必须绑定当前连接，而不是整个 Minecraft 客户端进程的全局永久状态。」
 *
 * <p>不清的后果是具体的：玩家退出 A 服（假设 generation 已经到 7）再进 B 服，
 * 客户端仍持有 A 服的快照与 7。B 服从 generation 1 起发，而
 * {@link ClientTreeState#accept} 的规则是「只接受更大的代数」——
 * B 服的前 7 个包会被全部丢弃，玩家会看到 A 服的旧升级树，或者干脆一直停在等待状态。</p>
 *
 * <p>{@link ClientTreeState#reset()} 把代数、状态、快照三者一起归零，就是为堵这个洞。</p>
 *
 * <h2>为什么只在客户端</h2>
 * {@code value = Dist.CLIENT} 保证这个类不会被 Dedicated Server 加载 ——
 * 它 import 了 {@code net.neoforged.neoforge.client.event}，服务端没有这些类。
 */
@EventBusSubscriber(modid = VoidCore.MODID, value = Dist.CLIENT)
public final class ClientTreeLifecycle {

    private ClientTreeLifecycle() {
    }

    /**
     * 断开连接：清空客户端快照、代数与状态。
     *
     * <p>用 {@code LoggingOut}（登出开始时触发）而不是 {@code ClientDisconnect}：
     * 后者在连接已断之后才来，中间那段窗口里 GUI 仍可能读到旧快照。
     * 登出时清更早、更安全。</p>
     */
    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        ClientTreeState.reset();
        ClientQueueState.clear();
        VoidPhaseFlags.setClientActive(false);
        VoidPortalClientMirror.clear();
        VoidCore.LOGGER.debug("[voidcore] 客户端已清空连接状态（断开连接）");
    }

    /**
     * 断开连接：清掉<b>客户端相位标志</b>。
     *
     * <p><b>为什么必须清</b>：{@code VoidPhaseFlags.clientActive} 是静态字段，属于「进程」而不是
     * 「当前连接」。不清就会把上一个服务器的「正在穿墙」带进下一个世界，表现为刚进服就能穿方块，
     * 而且没有任何服务端授权 —— 客户端每 tick 把 {@code noPhysics} 置 true，服务端判定却是否，
     * 于是每 tick 被位置纠正拉回去。</p>
     *
     * <p><b>为什么放在本类而不是 ClientSetup</b>：本类注解只有
     * {@code @EventBusSubscriber(modid = ..., value = Dist.CLIENT)}，<b>没有</b>写 {@code bus}，
     * 因此订阅的是<b>游戏总线</b>（{@code NeoForge.EVENT_BUS}）——
     * {@code ClientPlayerNetworkEvent.LoggingOut} 正是游戏总线事件。
     * 而 {@code ClientSetup} 标的是 {@code bus = Bus.MOD}，挂在那里的 LoggingOut 方法
     * 编译通过、运行不报错、却<b>永远不会被派发</b>，是最难查的一类静默失效。
     * 本类已经在游戏总线上收着同一个 {@code LoggingOut}（见 {@link #onLoggingOut}），
     * 再加一个方法监听同一事件是允许的，且「谁清什么」一眼可读。</p>
     *
     * <p>功能上这一条是<b>二重保险</b>：登录时 {@code VoidArmorCleanup#onPlayerLoggedIn} 会无条件
     * 推一次 {@code false}，已能覆盖「带着旧标志进新世界」的表现；此处是断线瞬间的及时清理。</p>
     *
     * @param event 客户端登出事件（游戏总线）
     */
    @SubscribeEvent
    public static void onLoggingOutClearPhase(ClientPlayerNetworkEvent.LoggingOut event) {
        // 断线时清掉客户端相位标志：不清就会把上一个服务器的「正在穿墙」带进下一个世界，
        // 表现为刚进服就能穿方块、而且没有任何服务端授权。
        dev.voidcore.armor.phase.VoidPhaseFlags.setClientActive(false);
    }

    /**
     * 登录到服务器：把状态置回 LOADING。
     *
     * <p>为什么不在这里直接请求数据：数据由服务端主动推（登录事件里发）。
     * 客户端这边只需要保证「在收到第一个包之前，状态是 LOADING 而不是残留的 READY」。
     * {@code LoggingOut} 已经 reset 过，这里是兜底 —— 例如某些异常路径没有走登出事件。</p>
     */
    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        VoidPhaseFlags.setClientActive(false);
        VoidPortalClientMirror.clear();
        // 只在确实残留了旧状态时才重置，避免把刚收到的包又清掉
        if (ClientTreeState.status() != ClientTreeState.Status.LOADING) {
            ClientTreeState.reset();
        }
    }
}
