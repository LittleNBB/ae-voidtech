package dev.voidcore.armor.net;

import java.util.Objects;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 客户端 → 服务端：虚空传送门的<b>三种意图</b>——开一对（{@link Action#CREATE}）、
 * 固定当前这对（{@link Action#FIX}）、拆掉（{@link Action#CLEAR}）。
 *
 * <h2>这个包里<b>没有任何坐标</b>，这是安全约束而不是偷懒</h2>
 *
 * <p>落点完全由服务端按<b>此刻的真实位置、真实视线、真实世界方块</b>重新算出来
 * （入口 = 身前固定距离、出口 = 服务端射线命中的面的外侧，见
 * {@code VoidPortalService#requestCreate}）。客户端只说「我要开一对」，不说「开在哪」。</p>
 *
 * <p>反之，只要包里带一个坐标参数，就等于给所有改过的客户端开放了
 * <b>任意坐标传送</b>：他能把自己瞬移进别人基地、跨维度、甚至要塞内部，
 * 而服务端无从分辨这个坐标是玩家瞄准得来的还是伪造的。
 * 「少一个字段」是唯一能从结构上堵住这条路的做法 —— 加字段之前请先想清楚这一点。</p>
 *
 * <h2>为什么用枚举而不是三个独立的包</h2>
 *
 * <p>三种意图的<b>服务端前置校验完全相同</b>（都只认 {@code ServerPlayer}、都由
 * {@code VoidPortalService} 自己再判模块是否生效）。分成三个包会让注册表里多两条
 * 一模一样的处理链，而它们的差别只有一个 {@code switch} 分支 —— 那不是设计，那是复制。</p>
 *
 * @param action 意图；编码时只写 {@link Action#ordinal()}
 */
public record VoidPortalActionPayload(Action action) implements CustomPacketPayload {

    /** 传送门意图。顺序即线格式（{@link #ordinal()}），<b>只允许在末尾追加</b>。 */
    public enum Action {

        /** 在身前与准星所指处开一对新门（旧的会被替换）。 */
        CREATE,

        /** 把当前这对固定到世界（固定后不再到期）。 */
        FIX,

        /** 拆掉当前这对（未固定的也一并清）。 */
        CLEAR;

        /**
         * 由序号还原意图，越界回落 {@link #CREATE}。
         *
         * <p>回落而不是抛错：编码侧只会写入合法值，越界只可能来自<b>对端版本不同</b>
         * （例如对端多了我们还不认识的意图）。在这种情形下抛
         * {@code DecoderException} 会让连接断开，而断线报告会指向
         * {@code StreamCodec} 与 {@code PacketDecoder} 那一层 <b>与真正原因无关的代码</b>，
         * 排查的人会去读网络栈，而不是去比对两端的包定义。回落成 CREATE 至少是一个
         * 「玩家说了句话但没生效」的温和结果。</p>
         */
        public static Action fromOrdinal(int ordinal) {
            Action[] values = values();
            return ordinal < 0 || ordinal >= values.length ? CREATE : values[ordinal];
        }
    }

    /** Payload 类型：{@code voidcore:void_portal_action}。 */
    public static final CustomPacketPayload.Type<VoidPortalActionPayload> TYPE =
            new CustomPacketPayload.Type<>(
                    ResourceLocation.fromNamespaceAndPath(
                            dev.voidcore.VoidCore.MODID, "void_portal_action"));

    /** 协议版本（新包从 1 起；加字段必须升号）。 */
    public static final String PROTOCOL_VERSION = "1";

    /** 编解码：{@code VarInt actionOrdinal}。 */
    public static final StreamCodec<RegistryFriendlyByteBuf, VoidPortalActionPayload>
            STREAM_CODEC = StreamCodec.composite(
                    ByteBufCodecs.VAR_INT, p -> p.action().ordinal(),
                    i -> new VoidPortalActionPayload(Action.fromOrdinal(i)));

    public VoidPortalActionPayload {
        Objects.requireNonNull(action, "action");
    }

    @Override
    public CustomPacketPayload.Type<VoidPortalActionPayload> type() {
        return TYPE;
    }

    /** 供日志：一行描述（<b>故意不含任何坐标</b>，因为包里本来就没有）。 */
    public String describe() {
        return "void_portal_action(" + action + ")";
    }
}
