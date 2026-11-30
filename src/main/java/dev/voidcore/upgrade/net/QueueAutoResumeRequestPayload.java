package dev.voidcore.upgrade.net;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 客户端 → 服务端：请求<b>恢复自动研究</b>。
 *
 * <h2>为什么需要这个包</h2>
 * <p>面板已经能显示「已暂停自动研究」，但恢复只能靠
 * {@code /voidcore queue autoresume}。而那条命令需要 OP ——
 * 普通玩家能看见状态却改不回来，这使「暂停」变成一个<b>单向门</b>：
 * 他在 GUI 里点清空之后，就再也无法从 GUI 恢复。</p>
 *
 * <h2>为什么只有一个方向（恢复），没有「暂停」</h2>
 * <p>暂停的入口已经存在且语义明确：{@code queue clear}（清空即暂停）。
 * 面板上的按钮只做「恢复」，因为那才是玩家<b>看不到任何其他出口</b>的那个方向。</p>
 *
 * <p>不提供 {@code paused=true} 参数有一个额外好处：这个包<b>不可能被用来
 * 误伤正在运行的自动研究</b>。它能做的事只有一件，且是玩家明确点按钮触发的。</p>
 *
 * <h2>它不做的事（用户裁决：不顺手清拒绝名单、不改队列、不重排）</h2>
 * <ul>
 *   <li>不调 {@code clear()}、不碰 {@code playerRejected}；</li>
 *   <li>不改任何队列项、不改顺序、不改 {@code sequence}；</li>
 *   <li>不扣材料、不碰合成单。</li>
 * </ul>
 * <p>它唯一的副作用是 {@code setAutoResearchPaused(false)}。</p>
 *
 * <h2>客户端不做乐观更新</h2>
 * <p>点按钮只发包；面板上的 ⏸ 由服务端回包后消失。
 * 若客户端先隐藏 ⏸，而服务端因为权限/核心失效而拒绝，玩家会看到一个
 * 从未发生的状态，下一次同步又跳回去 —— 那比什么都不做更让人困惑。</p>
 *
 * @param expectedGeneration 客户端看到的升级树版本（用于拒绝过期请求）
 */
public record QueueAutoResumeRequestPayload(
        int expectedGeneration) implements CustomPacketPayload {

    /** Payload 类型：{@code voidcore:queue_auto_resume_request}。 */
    public static final CustomPacketPayload.Type<QueueAutoResumeRequestPayload> TYPE =
            new CustomPacketPayload.Type<>(
                    ResourceLocation.fromNamespaceAndPath(
                            dev.voidcore.VoidCore.MODID, "queue_auto_resume_request"));

    /** 协议版本（新包从 1 起；加字段必须升号）。 */
    public static final String PROTOCOL_VERSION = "1";

    /** 编解码：{@code VarInt generation}。 */
    public static final StreamCodec<RegistryFriendlyByteBuf, QueueAutoResumeRequestPayload>
            STREAM_CODEC = StreamCodec.composite(
                    ByteBufCodecs.VAR_INT, QueueAutoResumeRequestPayload::expectedGeneration,
                    QueueAutoResumeRequestPayload::new);

    @Override
    public CustomPacketPayload.Type<QueueAutoResumeRequestPayload> type() {
        return TYPE;
    }

    /** 供日志：一行描述。 */
    public String describe() {
        return "queue_auto_resume(gen=" + expectedGeneration + ")";
    }
}
