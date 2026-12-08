package dev.voidcore.armor.net;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 客户端 → 服务端：翻转相位（穿方块）意图。
 *
 * <h2>为什么是<b>空包</b>，而不是带一个 {@code boolean}</h2>
 *
 * <p>空包在协议上只有一种可能的消息：「玩家按了一下键」。它<b>无法表达</b>「请把状态设成
 * true」，所以一个拿着改过客户端的玩家，最多只能做到<b>和正常玩家按同样的键</b>——
 * 反复发包固然能把意图来回翻，但那与连按开关键的结果完全一致，最终状态仍然由服务端
 * {@code VoidPhaseService#toggle} 与能力的真实判定决定（能力不足时压根不翻转）。</p>
 *
 * <p>如果改成 {@code PhaseSetPayload(boolean active)}，同一个人就能把「翻」升级成
 * 「命令」：把 {@code active=true} 直接顶进服务端状态机，反复刷写造成相位反复开合，
 * 而每一次开合都是一次嵌进方块后的脱困搜索 —— 那是实打实的服务端开销与卡顿来源。
 * 少一个字段，就少一条这样的滥用路径。</p>
 *
 * <h2>线程</h2>
 *
 * <p>{@code PayloadRegistrar} 默认把 handler 包成主线程执行
 * （见 {@code VoidArmorNetHandler} 的类注释），所以服务端处理时可以直接读世界与装备。</p>
 */
public record VoidPhaseTogglePayload() implements CustomPacketPayload {

    /** Payload 类型：{@code voidcore:void_phase_toggle}。 */
    public static final CustomPacketPayload.Type<VoidPhaseTogglePayload> TYPE =
            new CustomPacketPayload.Type<>(
                    ResourceLocation.fromNamespaceAndPath(
                            dev.voidcore.VoidCore.MODID, "void_phase_toggle"));

    /** 协议版本（新包从 1 起；加字段必须升号）。 */
    public static final String PROTOCOL_VERSION = "1";

    /** 编解码：<b>不写任何字节</b>（{@link StreamCodec#unit}）。 */
    public static final StreamCodec<RegistryFriendlyByteBuf, VoidPhaseTogglePayload>
            STREAM_CODEC = StreamCodec.unit(new VoidPhaseTogglePayload());

    @Override
    public CustomPacketPayload.Type<VoidPhaseTogglePayload> type() {
        return TYPE;
    }

    /** 供日志：一行描述。 */
    public String describe() {
        return "void_phase_toggle";
    }
}
