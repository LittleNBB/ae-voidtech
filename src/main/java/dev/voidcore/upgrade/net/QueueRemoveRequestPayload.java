package dev.voidcore.upgrade.net;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 客户端 → 服务端：把某个节点<b>移出自动升级队列</b>。
 *
 * <h2>它不是「取消合成」</h2>
 * <p>本包只表达「我不要这一项了」。若这一项正在合成，服务端<b>不会立刻删</b>，
 * 而是标记「待移除」并回一条提示 —— 因为那时产物可能还在 CPU 里、
 * 退款可能还在路上（两段式，见 {@code UpgradeQueue#markPendingRemoval}）。
 * 真正的删除要等 AE2 给出权威结论。</p>
 *
 * <p>要取消在途合成另有路径（{@code /voidcore queue retry-recovery} /
 * {@code acknowledge-orphan}），本包不碰合成单。</p>
 *
 * <h2>它同时表达「别再自动加回来」</h2>
 * <p>服务端会调 {@code removeByPlayer} 而不是纯 {@code remove}：前者把节点记进
 * 「玩家拒绝名单」，于是自动研究不会在 20 tick 后又把它加回来。
 * 若只调 {@code remove}，玩家会看到自己删掉的项自己冒出来。</p>
 *
 * @param expectedGeneration 客户端看到的升级树版本
 * @param nodeId             要移除的节点 id（完整写法）
 */
public record QueueRemoveRequestPayload(
        int expectedGeneration,
        ResourceLocation nodeId) implements CustomPacketPayload {

    /** Payload 类型：{@code voidcore:queue_remove_request}。 */
    public static final CustomPacketPayload.Type<QueueRemoveRequestPayload> TYPE =
            new CustomPacketPayload.Type<>(
                    ResourceLocation.fromNamespaceAndPath(
                            dev.voidcore.VoidCore.MODID, "queue_remove_request"));

    /** 协议版本（新包从 1 起；加字段必须升号）。 */
    public static final String PROTOCOL_VERSION = "1";

    /** 编解码：{@code VarInt generation + ResourceLocation nodeId}。 */
    public static final StreamCodec<RegistryFriendlyByteBuf, QueueRemoveRequestPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT, QueueRemoveRequestPayload::expectedGeneration,
                    ResourceLocation.STREAM_CODEC, QueueRemoveRequestPayload::nodeId,
                    QueueRemoveRequestPayload::new);

    public QueueRemoveRequestPayload {
        if (nodeId == null) {
            throw new IllegalArgumentException("nodeId 不能为空");
        }
    }

    @Override
    public CustomPacketPayload.Type<QueueRemoveRequestPayload> type() {
        return TYPE;
    }

    /** 供日志：一行描述。 */
    public String describe() {
        return "queue_remove(gen=" + expectedGeneration + ", " + nodeId + ")";
    }
}
