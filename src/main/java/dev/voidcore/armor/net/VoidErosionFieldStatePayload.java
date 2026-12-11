package dev.voidcore.armor.net;

import dev.voidcore.VoidCore;
import dev.voidcore.armor.erosion.VoidErosionPulse;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 服务端 → 客户端：把「我的侵蚀领域在哪、多大」同步给<b>领域所有者本人</b>。
 *
 * <h2>为什么需要这个下行包（需求②「薄雾看全场」）</h2>
 *
 * <p>旧的雾判定是「相机所在格是 {@code void_space}」。但需求①要求<b>地表那层保留</b>，
 * 于是玩家站在领域里通常踩在保留的地面上、相机所在格是空气 ⇒ 旧判定失效 ⇒ 雾不生效。
 * 客户端必须知道「领域在哪、多大」才能自己算这个判据。</p>
 *
 * <p>而且雾距要按<b>径向渐变</b>算（内部清晰 + 边界模糊，用户口径 Q4）：
 * {@code near = R × 0.60}、{@code far = R × 1.80}。客户端必须知道 <b>R</b>。
 * 只发「有没有雾」的话，客户端要么写死一个半径（在 4 档半径里必然错 3 档），
 * 要么再发一个包 —— 一次发全更简单。</p>
 *
 * <h2>为什么只发给所有者本人</h2>
 *
 * <p>雾是<b>私人视觉</b>：别人不需要知道你的领域在哪。{@code PacketDistributor.sendToPlayer}
 * 天然限定单人。</p>
 *
 * <h2>为什么 active=false 也要发</h2>
 *
 * <p>{@link #cleared()} 是一条<b>正式消息</b>，不是「什么都不发」。领域结束、玩家登录、
 * 换维度都会让它消失；如果只同步「存在」的那些状态，客户端手里的旧领域会一直画到
 * 重连为止 —— 那正是「雾明明还在却已经没领域了」的来源。</p>
 *
 * <h2>为什么维度用 {@code ResourceLocation} 而不是字符串</h2>
 *
 * <p>这个包<b>不携带注册表引用</b>，{@code ResourceLocation.STREAM_CODEC} 走纯 {@code Utf}
 * 编码，两端可加载，<b>不需要 {@code RegistryFriendlyByteBuf}</b>（与
 * {@code VoidPhaseStatePayload} 一样用 {@code StreamCodec<ByteBuf, ...>}）。
 * 长度上限由 {@code FriendlyByteBuf#writeUtf} 的默认值兜住。</p>
 *
 * @param active          是否有激活领域（收回中也算 —— 雾要跟着缩）
 * @param dimension       领域所在维度
 * @param centerX         球心 X
 * @param centerY         球心 Y
 * @param centerZ         球心 Z
 * @param effectiveRadius 有效半径 16/20/24/28；{@code active=false} 时为 0
 * @param parameterRadius 参数半径 17/21/25/29；{@code active=false} 时为 0
 */
public record VoidErosionFieldStatePayload(boolean active,
                                           ResourceLocation dimension,
                                           int centerX, int centerY, int centerZ,
                                           int effectiveRadius, int parameterRadius)
        implements CustomPacketPayload {

    /** Payload 类型：{@code voidcore:void_erosion_field_state}。 */
    public static final CustomPacketPayload.Type<VoidErosionFieldStatePayload> TYPE =
            new CustomPacketPayload.Type<>(
                    ResourceLocation.fromNamespaceAndPath(VoidCore.MODID, "void_erosion_field_state"));

    /** 协议版本（新包从 1 起；加字段必须升号）。 */
    public static final String PROTOCOL_VERSION = "1";

    /**
     * 编解码：<b>手写</b>。
     *
     * <p>不是不想用 {@code StreamCodec.composite} —— 它在 1.21.1 只有 1~6 对参数的重载，
     * 而本包有 <b>7 个</b>字段（active / dimension / 三个坐标 / 两个半径），
     * 用它会直接编译失败（{@code 找不到合适的方法}）。手写循环只有一个风险（读写顺序错位），
     * 所以两个方法的注释里都钉了同一句「必须与另一侧逐字段同序」。</p>
     *
     * <p>编码侧恒写全部字段（{@code active=false} 时填 0），不做条件段：
     * 字段少且定长，保持线性比省那几个字节更重要 —— 条件段是
     * {@code VoidPortalSyncPayload} 的 12 字段场景才需要的手法。</p>
     */
    public static final StreamCodec<ByteBuf, VoidErosionFieldStatePayload> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public VoidErosionFieldStatePayload decode(ByteBuf buf) {
                    // ⚠ 必须与 encode 逐字段同序（改一侧就必须改另一侧）
                    boolean active = ByteBufCodecs.BOOL.decode(buf);
                    ResourceLocation dimension = ResourceLocation.STREAM_CODEC.decode(buf);
                    int centerX = ByteBufCodecs.INT.decode(buf);
                    int centerY = ByteBufCodecs.INT.decode(buf);
                    int centerZ = ByteBufCodecs.INT.decode(buf);
                    int effectiveRadius = ByteBufCodecs.INT.decode(buf);
                    int parameterRadius = ByteBufCodecs.INT.decode(buf);
                    return new VoidErosionFieldStatePayload(active, dimension,
                            centerX, centerY, centerZ, effectiveRadius, parameterRadius);
                }

                @Override
                public void encode(ByteBuf buf, VoidErosionFieldStatePayload payload) {
                    // ⚠ 必须与 decode 逐字段同序（改一侧就必须改另一侧）
                    ByteBufCodecs.BOOL.encode(buf, payload.active());
                    ResourceLocation.STREAM_CODEC.encode(buf, payload.dimension());
                    ByteBufCodecs.INT.encode(buf, payload.centerX());
                    ByteBufCodecs.INT.encode(buf, payload.centerY());
                    ByteBufCodecs.INT.encode(buf, payload.centerZ());
                    ByteBufCodecs.INT.encode(buf, payload.effectiveRadius());
                    ByteBufCodecs.INT.encode(buf, payload.parameterRadius());
                }
            };

    @Override
    public CustomPacketPayload.Type<VoidErosionFieldStatePayload> type() {
        return TYPE;
    }

    /**
     * 由服务端权威的领域构造载荷；{@code pulse == null} 等价于「现在没有领域」。
     */
    public static VoidErosionFieldStatePayload of(VoidErosionPulse pulse) {
        if (pulse == null) {
            return cleared();
        }
        net.minecraft.core.BlockPos center = pulse.center();
        return new VoidErosionFieldStatePayload(
                true,
                pulse.dimension().location(),
                center.getX(), center.getY(), center.getZ(),
                pulse.effectiveRadius(), pulse.parameterRadius());
    }

    /** 「现在没有领域」的载荷：客户端收到后必须<b>立刻停止加雾</b>。 */
    public static VoidErosionFieldStatePayload cleared() {
        return new VoidErosionFieldStatePayload(
                false, ResourceLocation.fromNamespaceAndPath("minecraft", "overworld"),
                0, 0, 0, 0, 0);
    }

    /** 供日志：一行描述。 */
    public String describe() {
        if (!this.active) {
            return "void_erosion_field_state(none)";
        }
        return "void_erosion_field_state(dim=" + this.dimension + " center=("
                + this.centerX + "," + this.centerY + "," + this.centerZ + ") R="
                + this.effectiveRadius + "/" + this.parameterRadius + ")";
    }
}
