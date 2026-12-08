package dev.voidcore.armor.net;

import dev.voidcore.VoidCore;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 服务端 → 客户端：告知<b>某个玩家</b>此刻自己的相位是否激活。
 *
 * <h2>为什么需要这个下行包</h2>
 *
 * <p>相位（穿方块）在服务端是权威（{@code VoidPhaseService}），但<b>客户端也要有同一个
 * 标志</b>：客户端按原版碰撞盒做本地预测，若只有服务端知道「可以穿」，玩家往前推墙时
 * 客户端算出「被挡住」、服务端算出「已穿过去」，每 tick 被位置纠正拉一次 ——
 * 表现为贴墙抖动、视野抽搐。两端同真同假后本地预测才和服务端对得上
 * （详见 {@code VoidPhaseFlags} 的类注释）。</p>
 *
 * <h2>为什么不复用上行的 {@link VoidPhaseTogglePayload}</h2>
 *
 * <p>那个包是「意图」且是空的（无字段），方向也相反。方向不同的两个语义共用一条线格式，
 * 会让「谁说了算」变得暧昧：上行是请求，下行是**结论**。分开建包之后，
 * 篡改下行包的无非是让自己的客户端以为自己能穿墙 —— 服务端照样拦着，
 * 但玩家会看到自己贴着墙抖，那正是「作弊反而更难受」的形态。</p>
 *
 * <h2>协议版本</h2>
 *
 * <p>与另外三个虚空装甲包同批上线（见 {@code VoidArmorNet}）；线格式各自独立。</p>
 *
 * @param active 服务端权威的「此刻是否处于相位状态」
 */
public record VoidPhaseStatePayload(boolean active) implements CustomPacketPayload {

    /** Payload 类型：{@code voidcore:void_phase_state}。 */
    public static final CustomPacketPayload.Type<VoidPhaseStatePayload> TYPE =
            new CustomPacketPayload.Type<>(
                    ResourceLocation.fromNamespaceAndPath(VoidCore.MODID, "void_phase_state"));

    /** 协议版本（新包从 1 起；加字段必须升号）。 */
    public static final String PROTOCOL_VERSION = "1";

    /** 编解码：单个 bool。 */
    public static final StreamCodec<ByteBuf, VoidPhaseStatePayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.BOOL, VoidPhaseStatePayload::active,
                    VoidPhaseStatePayload::new);

    @Override
    public CustomPacketPayload.Type<VoidPhaseStatePayload> type() {
        return TYPE;
    }

    /** 供日志：一行描述。 */
    public String describe() {
        return "void_phase_state(active=" + this.active + ")";
    }
}
