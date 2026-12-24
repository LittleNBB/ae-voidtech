package dev.voidcore.upgrade.net;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** 显式取消此项及不可完成的依赖任务。 */
public record QueueCascadeRemoveRequestPayload(
        int expectedGeneration,
        ResourceLocation nodeId) implements CustomPacketPayload {

    /** Payload 类型：{@code voidcore:queue_cascade_remove_request}。 */
    public static final CustomPacketPayload.Type<QueueCascadeRemoveRequestPayload> TYPE =
            new CustomPacketPayload.Type<>(
                    ResourceLocation.fromNamespaceAndPath(
                            dev.voidcore.VoidCore.MODID, "queue_cascade_remove_request"));

    /** 协议版本（新包从 1 起；加字段必须升号）。 */
    public static final String PROTOCOL_VERSION = "1";

    /** 编解码：{@code VarInt generation + ResourceLocation nodeId}。 */
    public static final StreamCodec<RegistryFriendlyByteBuf, QueueCascadeRemoveRequestPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT, QueueCascadeRemoveRequestPayload::expectedGeneration,
                    ResourceLocation.STREAM_CODEC, QueueCascadeRemoveRequestPayload::nodeId,
                    QueueCascadeRemoveRequestPayload::new);

    public QueueCascadeRemoveRequestPayload {
        if (nodeId == null) {
            throw new IllegalArgumentException("nodeId 不能为空");
        }
    }

    @Override
    public CustomPacketPayload.Type<QueueCascadeRemoveRequestPayload> type() {
        return TYPE;
    }

    /** 供日志：一行描述。 */
    public String describe() {
        return "queue_cascade_remove(gen=" + expectedGeneration + ", " + nodeId + ")";
    }
}
