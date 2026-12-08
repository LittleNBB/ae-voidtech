package dev.voidcore.mixin;

import dev.voidcore.armor.phase.VoidPhaseFlags;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 相位（穿方块）的<b>唯一 mixin</b>：在 {@code Player#tick} 里重新施加 {@code noPhysics}。
 *
 * <h2>为什么必须 mixin，事件做不到</h2>
 *
 * <p>{@code Player#tick} 开头就有一句 {@code this.noPhysics = this.isSpectator();} ——
 * 每 tick <b>无条件覆盖</b>。而 {@code PlayerTickEvent.Pre} 就在这个方法的<b>同一方法体内</b>、
 * 就在这句<b>紧接着的下一行</b>之后被触发，所以「服务端在 Pre 里设 true」会被<b>下一行直接
 * 冲掉</b>（见 {@code VoidPhaseService} 的类注释）—— 服务端相位因此从未真正生效过。
 * 客户端则完全没有对应的事件时机。只有把写入放在这句重置<b>之后</b>、移动（{@code super.tick()}）
 * <b>之前</b>，才能让 service 的意图真正落到碰撞判定上。</p>
 *
 * <h2>两端的判定源不同，但只有一个入口</h2>
 *
 * <p>{@link VoidPhaseFlags#forced} 是唯一入口，它内部分叉：</p>
 * <ul>
 *   <li><b>服务端</b>读权威运行期状态 {@code VoidArmorRuntime.peek(uuid).phaseEngaged()}
 *       —— 这正是 {@code VoidPhaseService} 维护的那份事实；</li>
 *   <li><b>客户端</b>读服务端边沿同步下来的 {@code clientActive}
 *       —— 客户端不自行推断，否则本地预测会与服务端判定分叉。</li>
 * </ul>
 *
 * <p>注入点与判定源都保持「每 tick 重新施加」的语义：本 mixin 不负责关闭相位，
 * 关闭由 service 的 release / 原版 {@code isSpectator()} 复制负责。写反（例如这里写
 * {@code = false}）会把手动关掉相位的路径也堵死。</p>
 *
 * <h2>为什么注入点选 {@code updateIsUnderwater} 之前</h2>
 *
 * <p>该方法在 1.21.1 的 {@code Player#tick} 里正好位于「{@code noPhysics} 已被重置」之后、
 * {@code super.tick()}（真正做移动与碰撞）之前 —— <b>这是唯一能真正生效的时机</b>。
 * 用一个稳定的方法调用作为锚点，不需要 {@code ORDINAL} 去数第几次 {@code GETFIELD}，
 * 也不依赖编译器是否内联常量；版本升级时也更不容易错位。</p>
 *
 * <h2>为什么 {@code require = 0}</h2>
 *
 * <p>目标方法名在 1.21.1 之外的分支上可能被重命名或挪走。{@code require = 0} 让注入点
 * <b>找不到时静默跳过而不是崩启动</b> —— 但要说清代价：<b>本 mixin 是服务端相位的唯一生效点</b>
 * （见上），一旦注入失败，{@code VoidPhaseService} 在 Pre 里写的 {@code noPhysics} 会被
 * {@code Player#tick} 紧接的重置冲掉，<b>服务端相位将完全不生效</b>，客户端同理。
 * 也就是说这不是「轻微抖动」而是「整个功能失效」。保留 {@code require = 0} 的理由只剩
 * 「不让版本漂移直接崩服」；升级到 1.21.1 以外的版本时，<b>必须重新核对注入锚点是否命中</b>
 * （开 mixin 日志 / 打一次相位时的 {@code noPhysics} 实测）。</p>
 */
@Mixin(Player.class)
public abstract class PlayerPhaseMixin {

    /**
     * 在 {@code noPhysics} 被重置之后、移动之前，按相位状态重新置 true。
     *
     * <p>{@code self.noPhysics = true} 而不是取反：这里只负责<b>施加</b>，
     * 关闭由服务端 tick / 原版 {@code isSpectator()} 复制负责，写反会让旁观者行为被搅乱。</p>
     */
    @Inject(method = "tick",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/player/Player;updateIsUnderwater()Z",
                    shift = At.Shift.BEFORE),
            require = 0)
    private void voidcore$reapplyPhaseNoPhysics(CallbackInfo ci) {
        // (Object) 中转：mixin 目标类与 Player 在编译期不完全一致，直接强转会报 inconvertible types。
        Player self = (Player) (Object) this;
        if (VoidPhaseFlags.forced(self)) {
            self.noPhysics = true;
        }
    }
}
