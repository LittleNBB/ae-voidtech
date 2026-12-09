package dev.voidcore.armor.erosion;

import dev.voidcore.VoidCore;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * 侵蚀领域的<b>服务端 tick 挂点</b>（游戏总线，只在逻辑服务端触发）。
 *
 * <h2>为什么挂在 {@link ServerTickEvent.Post} 而不是每个玩家 tick 里</h2>
 *
 * <p>领域是<b>世界侧的作业</b>，不是玩家侧的状态：它的球心在启动那一刻就定死了。
 * 如果把它挂在 {@code PlayerTickEvent} 上，玩家一退出世界领域就永远推进不了，
 * 半片球会僵在「转化了一半」的状态里。挂在服务器 tick 上，领域由服务器时钟驱动，
 * 无论发起者在不在都能收完。</p>
 *
 * <p>{@link ServerTickEvent.Post} 而不是 {@code Pre}：本 tick 的世界与实体都已更新完毕，
 * 此时改方块不会与同 tick 的实体碰撞检测抢顺序。</p>
 *
 * <h2>为什么停服收回必须挂 {@link ServerStoppingEvent} 而不是 {@code ServerStoppedEvent}</h2>
 *
 * <p>这两个事件的时机差着一个「世界被关掉」的动作。已对
 * neoforge-21.1.249 源码核实（{@code MinecraftServer#runServer}）：</p>
 *
 * <pre>
 * L724  handleServerStopping(this)   → ServerStoppingEvent   ← 世界仍然完整可用
 * L742  stopServer()                 → saveAllChunks() + 每个 ServerLevel#close()
 * L750  handleServerStopped(this)    → ServerStoppedEvent    ← 世界已关闭
 * </pre>
 *
 * <p>也就是说 {@code ServerStoppedEvent} 触发时，{@code stopServer()} 里的
 * {@code saveAllChunks(false, true, false)} 与逐维度的 {@code ServerLevel#close()} 都已执行完，
 * 存档已经落盘。此时再 {@code VoidTerrain.restore}：</p>
 * <ul>
 *   <li>即使写进了方块也<b>不会再被保存</b> —— 白写，球还是留在存档里；</li>
 *   <li>而访问已关闭的 level 的方块/区块数据属于<b>未定义行为</b>，可能直接抛异常
 *       把停服流程搞坏。</li>
 * </ul>
 *
 * <p>所以收回动作放在 {@link ServerStoppingEvent}：世界、区块、附件都还在正常工作，
 * 写进去的还原会被随后的 {@code saveAllChunks} 一并落盘。
 * {@code ServerStoppedEvent} 只保留<b>纯内存清理</b>（不碰任何 world），
 * 避免下一个世界的第一次 tick 去推进一个属于旧世界的领域。</p>
 */
@EventBusSubscriber(modid = VoidCore.MODID)
public final class VoidErosionEvents {

    private VoidErosionEvents() {
    }

    /** 每个服务端 tick 推进所有在跑的领域。 */
    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        VoidErosionService.tickAll(event.getServer());
    }

    /**
     * 停服<b>开始</b>时：尽力收回所有领域。
     *
     * <p>这是唯一能真正改方块的停服时机 —— 世界仍然可用，还原会被随后的存档写入落盘
     * （见类注释里的源码行号）。旧实现直接 {@code clearAll()}，等于把每个半径 8 的球
     * 永久留在世界里；即便快照随区块存档保留，也没有任何代码会去还原它，
     * 那是 silent leak。</p>
     *
     * <p>停服时已经没有「未来 tick」可以推进节奏，所以这里一次性逐层收完（外→内，
     * 再补内外两轮重扫处理「外层依赖内层支撑」的格），收不回来的格数按 WARN 记账，
     * 让运维能在日志里看到具体是哪个领域、还剩几格。</p>
     */
    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        VoidErosionService.retractAllOnShutdown(event.getServer());
    }

    /**
     * 停服<b>完成</b>后：只清内存，<b>绝不碰任何 world</b>。
     *
     * <p>此刻 {@code stopServer()} 已经跑完（存档落盘、各 {@code ServerLevel} 已 close），
     * 任何 {@code getLevel} / 方块读写都是未定义行为且不会被保存。这里只做一件事：
     * 把运行时列表清空，避免下一个世界的第一次 tick 去推进一个属于旧世界的领域。</p>
     *
     * <p>{@link VoidErosionService#retractAllOnShutdown} 已经在 Stopping 阶段把列表清掉了，
     * 所以这一句在正常路径上是幂等的空操作；留着是因为「Stopping 没跑成」
     * （例如异常路径绕过 onServerStopping）时仍需兜底，代价只是清一个空 list。</p>
     */
    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        VoidErosionService.clearAll();
    }
}
