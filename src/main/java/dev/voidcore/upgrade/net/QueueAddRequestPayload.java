package dev.voidcore.upgrade.net;

import com.mojang.serialization.Codec;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 客户端 → 服务端：把某个升级节点<b>加入自动升级队列</b>。
 *
 * <h2>它与「立即购买」是两个完全独立的操作（用户裁决）</h2>
 * <p>「加入队列」<b>不扣任何材料</b>、不调用 {@code tryUpgrade}、不碰 {@code Payments}。
 * 它只往队列里加一条「玩家想要这个」的记录，之后由调度器在材料到齐时自己去买。</p>
 *
 * <p>反过来，「立即购买」也不会悄悄变成入队：即使材料不够，服务端也只是拒绝，
 * <b>不会</b>顺手把它加进队列。把两者混起来会让玩家的即时意图被静默改写 ——
 * 他点「购买」是想要现在就到手，不是想要一个待办事项。</p>
 *
 * <h2>为什么带 {@code expectedGeneration}</h2>
 * <p>与 {@link UpgradeBuyRequestPayload} 同源：{@code generation} 是升级树快照的版本号，
 * 客户端若拿一个过期版本发请求，服务端应当明确拒绝而不是按新数据执行。
 * 「加一个已经不存在的节点」是它的典型后果。</p>
 *
 * <p><b>它不参与幂等</b>：入队本身是幂等的（{@code UpgradeQueue#add} 对重复 id 返回 false），
 * 所以重复点击不会造出两条。这与购买不同 —— 购买重复一次就是多扣一份料。</p>
 *
 * <h2>协议版本</h2>
 * <p>新包从 {@code "1"} 起。NeoForge 的 {@code NetworkComponentNegotiator} 只比对
 * <b>版本字符串</b>，不看 codec 内容，所以它是「两端 codec 布局是否一致」的唯一契约。
 * 加字段必须升号，否则新旧端会按不同布局读同一串字节。</p>
 *
 * @param expectedGeneration 客户端看到的升级树版本（{@code UpgradeTreeSyncPayload.generation()}）
 * @param nodeId             要加入队列的节点 id（<b>完整写法</b>，如 {@code voidcore:capbr_1}）
 */
public record QueueAddRequestPayload(
        int expectedGeneration,
        ResourceLocation nodeId) implements CustomPacketPayload {

    /** Payload 类型：{@code voidcore:queue_add_request}。 */
    public static final CustomPacketPayload.Type<QueueAddRequestPayload> TYPE =
            new CustomPacketPayload.Type<>(
                    ResourceLocation.fromNamespaceAndPath(
                            dev.voidcore.VoidCore.MODID, "queue_add_request"));

    /** 协议版本（新包从 1 起；加字段必须升号）。 */
    public static final String PROTOCOL_VERSION = "1";

    /** 编解码：{@code VarInt generation + ResourceLocation nodeId}。 */
    public static final StreamCodec<RegistryFriendlyByteBuf, QueueAddRequestPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT, QueueAddRequestPayload::expectedGeneration,
                    ResourceLocation.STREAM_CODEC, QueueAddRequestPayload::nodeId,
                    QueueAddRequestPayload::new);

    public QueueAddRequestPayload {
        if (nodeId == null) {
            throw new IllegalArgumentException("nodeId 不能为空");
        }
    }

    @Override
    public CustomPacketPayload.Type<QueueAddRequestPayload> type() {
        return TYPE;
    }

    /** 供日志：一行描述。 */
    public String describe() {
        return "queue_add(gen=" + expectedGeneration + ", " + nodeId + ")";
    }
}
