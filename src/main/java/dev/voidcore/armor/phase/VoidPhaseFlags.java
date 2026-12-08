package dev.voidcore.armor.phase;

import dev.voidcore.armor.state.VoidArmorRuntime;
import net.minecraft.world.entity.player.Player;

/**
 * 相位（穿方块）的<b>跨端碰撞标志</b> —— 服务端与客户端各持一侧，互不读取对方的值。
 *
 * <h2>为什么必须有这个类，而不是「服务端设一次 noPhysics 就完事」</h2>
 *
 * <p>{@code Player#tick} 开头先发 {@code PlayerTickEvent.Pre}，<b>紧接着第二行</b>就是
 * {@code this.noPhysics = this.isSpectator();} —— 每 tick 无条件重算一次。所以在 Pre 里写的
 * {@code true} 会在<b>同一 tick 的下一行</b>被覆盖回 false（注意不是"下一 tick"，
 * 是同一 tick 里立刻失效）。因此「无碰撞」不是一次状态设置，而是一个
 * <b>每 tick 都必须重新施加</b>的条件，只能靠 mixin 在那句重置之后、{@code super.tick()}
 * 之前重新写回去（见 {@code PlayerPhaseMixin}）。</p>
 *
 * <h2>为什么客户端也需要同一个标志</h2>
 *
 * <p>服务端把 {@code noPhysics} 改掉只影响服务端的碰撞与移动判定，<b>客户端仍按原版碰撞盒
 * 做本地预测</b>：玩家往前推墙，客户端算出「被挡住、位置没变」，服务端却算出「已经穿过去」，
 * 于是每 tick 都被位置纠正拉回去一次 —— 表现就是贴墙时来回抖动、视野抽搐。两端同真同假，
 * 本地预测与服务端结果才一致。</p>
 *
 * <h2>线程与所有权</h2>
 *
 * <p>字段 {@code clientActive} <b>只在客户端由网络包写入</b>（服务端侧它恒为 false，也没人读）；
 * 服务端的判定走另一条路：{@code VoidArmorRuntime.peek(uuid).phaseEngaged()}。
 * 这正是 {@link #forced(Player)} 里两个分支的分工 —— 两个判定源，一个对外入口。</p>
 *
 * <p>字段声明成 {@code volatile}：写入发生在网络处理线程、读取发生在客户端主线程 tick，
 * 不加就会漏掉可见性（典型表现是「刚开相位时偶尔要卡半秒才生效」）。</p>
 */
public final class VoidPhaseFlags {

    private VoidPhaseFlags() {
    }

    /** 客户端是否收到了「相位激活」的服务端同步。服务端侧恒为 false。 */
    private static volatile boolean clientActive;

    public static boolean isClientActive() {
        return clientActive;
    }

    public static void setClientActive(boolean active) {
        clientActive = active;
    }

    /**
     * mixin 用：<b>当前这一侧</b>是否应强制无碰撞。
     *
     * <p>判断依据是 {@code level().isClientSide()} 而不是 {@code DistExecutor}：
     * 前者是运行时事实，专用服务器上的 {@code Player} 实体天然走 {@code false} 分支，
     * 不需要拆类加载。但<b>两端取值的来源刻意不同</b>，见下。</p>
     *
     * <p><b>客户端只认服务端下发的那一位</b>（{@code clientActive}），绝不自行推断
     * 「我应该能穿墙」。客户端若自己按装备/按键算一遍，就出现了第二套真相：装备刚变、
     * 包还没到的那个窗口里，两端会短暂不同步 —— 客户端以为能穿，服务端判定不许，
     * 于是每 tick 被位置纠正拉回去（贴墙抖动）；反过来则是客户端撞墙、服务端已经穿过去。
     * 本地预测要与服务端一致，就只能听服务端的。</p>
     *
     * <p><b>服务端读运行期状态机，而不是「我打算进入相位」的意图</b>：
     * {@code phaseWanted}（意图）与 {@code phaseEngaged}（实际已生效）是两件事 ——
     * 玩家刚按下按键的那一 tick，意图可能已经是 true，但脱困判定还在进行、{@code noPhysics}
     * 尚未真正交出去（见 {@code VoidPhaseService} 的退出流程）。此时若用意图当碰撞判定，
     * 会出现「状态机认为没开启、碰撞却已经关了」的撕裂，退出时的脱困逻辑也就失去意义了。
     * 这里读 {@code phaseEngaged} 才是与 {@code VoidPhaseService} 同一份事实。</p>
     *
     * <p>用 {@code peek} 而不是 {@code of}：这是<b>只读</b>路径，每 tick 每个实体都会走一次，
     * 在这里顺手创建状态条目会让「没穿虚空装甲的玩家」也一人一条 Map 记录，
     * 与 {@code VoidArmorRuntime} 刻意不在只读路径上分配的设计相悖。</p>
     */
    public static boolean forced(Player player) {
        if (player == null) {
            return false;
        }
        if (player.level().isClientSide()) {
            // 客户端只认服务端下发的那一位，绝不自行推断（否则会出现客户端穿墙、服务端拦人）。
            return clientActive;
        }
        // 服务端权威：读运行期状态机，而不是"我打算进入相位"的意图。
        VoidArmorRuntime.PlayerState state = VoidArmorRuntime.peek(player.getUUID());
        return state != null && state.phaseEngaged();
    }
}
