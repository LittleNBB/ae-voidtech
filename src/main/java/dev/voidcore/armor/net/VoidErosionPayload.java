package dev.voidcore.armor.net;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 客户端 → 服务端：启动虚空侵蚀脉冲的<b>意图</b>。
 *
 * <h2>空包，不带任何坐标</h2>
 *
 * <p>与 {@link VoidPhaseTogglePayload} 同一个理由，而且这里更关键：脉冲的作用范围是
 * 半径 8 格的球（约 2000 个方块）。只要包里出现一个坐标字段，改过的客户端就能把
 * 「在我脚下侵蚀一个球」升级成「在任意坐标侵蚀一个球」—— 包括别人的基地中心、要塞房间、
 * 甚至出生点。服务端从结构上<b>无法分辨</b>坐标是玩家自己站的位置还是伪造的，
 * 所以唯一可靠的做法是<b>包里没有坐标</b>：球心只能由服务端读玩家此刻的真实位置。</p>
 *
 * <p>改过的客户端能做的极限因此与正常玩家完全一致：反复发包 = 反复按键，
 * 而服务端侧「同一玩家同时只允许一个脉冲」会把这些重复请求挡掉
 * （见 {@code VoidErosionService#requestPulse}）。</p>
 *
 * <h2>线程</h2>
 *
 * <p>{@code PayloadRegistrar} 默认把 handler 包成主线程执行，服务端处理时可直接读世界与装备。</p>
 */
public record VoidErosionPayload() implements CustomPacketPayload {

    /** Payload 类型：{@code voidcore:void_erosion_pulse}。 */
    public static final CustomPacketPayload.Type<VoidErosionPayload> TYPE =
            new CustomPacketPayload.Type<>(
                    ResourceLocation.fromNamespaceAndPath(
                            dev.voidcore.VoidCore.MODID, "void_erosion_pulse"));

    /** 协议版本（新包从 1 起；加字段必须升号）。 */
    public static final String PROTOCOL_VERSION = "1";

    /** 编解码：<b>不写任何字节</b>（{@link StreamCodec#unit}）。 */
    public static final StreamCodec<RegistryFriendlyByteBuf, VoidErosionPayload>
            STREAM_CODEC = StreamCodec.unit(new VoidErosionPayload());

    @Override
    public CustomPacketPayload.Type<VoidErosionPayload> type() {
        return TYPE;
    }

    /** 供日志：一行描述（故意不含坐标，因为包里本来就没有）。 */
    public String describe() {
        return "void_erosion_pulse";
    }
}
