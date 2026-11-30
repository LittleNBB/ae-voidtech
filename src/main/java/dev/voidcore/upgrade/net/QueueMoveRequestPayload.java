package dev.voidcore.upgrade.net;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 客户端 → 服务端：把某个队列项<b>沿当前顺序移动一格</b>。
 *
 * <h2>为什么只带方向而不是目标位置</h2>
 * <p>GUI 只有「上移」「下移」两个按钮，语义就是「与相邻项交换」。
 * 若带一个目标下标，就必须先定义「插入到第 N 位」在这一项<b>自身位置变化</b>后的含义
 * （先删后插？还是原地插？两种算法在边界上结果不同），而那种歧义在拖拽排序里才有价值。
 * 第一版没有拖拽（用户裁决明确排除），所以带方向是够的、且无歧义。</p>
 *
 * <h2>{@code delta} 的取值</h2>
 * <p>只接受 {@code -1}（上移）与 {@code +1}（下移）。服务端对其它值按方向归一化处理
 * （见 {@code UpgradeQueue#move}），但仍然在这里收紧，因为一个「-999」的请求
 * 只可能来自改过的客户端 —— 而那时日志里出现一个荒谬的值会干扰排查。</p>
 *
 * <h2>服务端的三条拒绝</h2>
 * <ol>
 *   <li>项不存在 / 已到边界 → 无事可做，回一条提示；</li>
 *   <li>项正在<b>待移除</b> → 拒绝（即将被删除的项不移动，用户裁决）；</li>
 *   <li>项正在<b>合成中</b> → <b>允许</b>移动。合成单靠 {@code nodeId} 与队列项关联，
 *       移动只改排序键、不改 id，所以关联不断；而调度器在活动槽被占时一律 {@code Wait}，
 *       不会因为顺序变化就提交第二单。这与「不可删除」形成对照 ——
 *       删除会切断产物归属，移动不会。</li>
 * </ol>
 *
 * @param expectedGeneration 客户端看到的升级树版本
 * @param nodeId             要移动的节点 id（完整写法）
 * @param delta              {@code -1} 上移 / {@code +1} 下移
 */
public record QueueMoveRequestPayload(
        int expectedGeneration,
        ResourceLocation nodeId,
        int delta) implements CustomPacketPayload {

    /** Payload 类型：{@code voidcore:queue_move_request}。 */
    public static final CustomPacketPayload.Type<QueueMoveRequestPayload> TYPE =
            new CustomPacketPayload.Type<>(
                    ResourceLocation.fromNamespaceAndPath(
                            dev.voidcore.VoidCore.MODID, "queue_move_request"));

    /** 协议版本（新包从 1 起；加字段必须升号）。 */
    public static final String PROTOCOL_VERSION = "1";

    /** 上移方向。 */
    public static final int UP = -1;

    /** 下移方向。 */
    public static final int DOWN = 1;

    /** 编解码：{@code VarInt generation + ResourceLocation nodeId + VarInt delta}。 */
    public static final StreamCodec<RegistryFriendlyByteBuf, QueueMoveRequestPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT, QueueMoveRequestPayload::expectedGeneration,
                    ResourceLocation.STREAM_CODEC, QueueMoveRequestPayload::nodeId,
                    ByteBufCodecs.VAR_INT, QueueMoveRequestPayload::delta,
                    QueueMoveRequestPayload::new);

    public QueueMoveRequestPayload {
        if (nodeId == null) {
            throw new IllegalArgumentException("nodeId 不能为空");
        }
        // 在构造器里收紧而不是在处理器里：一个非法方向是**客户端编程错误**，
        // 让它尽早暴露（抛出会被 NeoForge 的网络层记成一条明确的解码失败），
        // 而不是流进业务逻辑后再用一个 if 静默忽略。
        if (delta != UP && delta != DOWN) {
            throw new IllegalArgumentException(
                    "delta 只能是 " + UP + "（上移）或 " + DOWN + "（下移），实际为 " + delta);
        }
    }

    @Override
    public CustomPacketPayload.Type<QueueMoveRequestPayload> type() {
        return TYPE;
    }

    /** 供日志：一行描述。 */
    public String describe() {
        return "queue_move(gen=" + expectedGeneration + ", " + nodeId
                + ", " + (delta == UP ? "上移" : "下移") + ")";
    }
}
