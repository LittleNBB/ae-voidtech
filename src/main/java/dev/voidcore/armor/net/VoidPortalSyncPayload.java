package dev.voidcore.armor.net;

import java.util.Objects;
import java.util.UUID;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 服务端 → 客户端：把「我这对门长什么样、在哪」同步给<b>门的所有者本人</b>。
 *
 * <h2>为什么这个包可以由服务端发坐标</h2>
 *
 * <p>方向是<b>反的</b>：{@code VoidPortalActionPayload} 里不带坐标，是因为客户端说的坐标
 * 不可信；这里服务端说的坐标是它自己算出来的权威值，客户端只是拿去画。
 * <b>决定能不能信的是「谁说的」，不是「有没有坐标」</b>。</p>
 *
 * <h2>为什么同步「不存在」也要发</h2>
 *
 * <p>{@link #cleared()} 是一条正式消息，不是「什么都不发」。门到期、被拆、玩家脱装、
 * 换维度都会让它消失；如果只同步「存在」的那些状态，客户端手里的旧门会一直画到
 * 玩家重连为止 —— 那正是「门明明没了却还看得见，走进去没反应」的来源。</p>
 *
 * <h2>为什么手写 {@link StreamCodec} 而不用 {@code StreamCodec.composite}</h2>
 *
 * <p>载荷有 12 个字段，且<b>后 9 个只在 {@code present} 时才存在</b>。{@code composite}
 * 只能线性拼接全部字段（每个字段都要有自己的 getter），无法表达「条件段」；
 * 拼出一份「present=false 时填默认值再写出去」的 codec 会让线包多出 9 个无意义字段，
 * 也会让「不清空」变成一条和「清空」长得几乎一样的包。手写循环只有一个风险 ——
 * 读写顺序错位，所以两个方法的注释里都钉了同一句「必须与另一侧逐字段同序」。</p>
 *
 * <h2>为什么维度用字符串</h2>
 *
 * <p>不用 {@code ResourceLocation.STREAM_CODEC} 的原因：这个包不携带注册表引用，
 * 用纯 {@code Utf} 能把解码侧对注册表同步状态的依赖降到零。长度上限由
 * {@link #MAX_DIMENSION_LENGTH} 兜住，避免坏包把字符串长度字段开成天文数字。</p>
 *
 * @param present   是否存在一对门（{@code false} 时其余字段无意义）
 * @param owner     所有者 UUID（客户端用它过滤「只画自己的门」）
 * @param ax        入口底点 X
 * @param ay        入口底点 Y
 * @param az        入口底点 Z
 * @param aYaw      入口朝向（度）
 * @param bx        出口底点 X
 * @param by        出口底点 Y
 * @param bz        出口底点 Z
 * @param bYaw      出口朝向（度）
 * @param fixed     是否已固定（决定客户端要不要画「已固定」的视觉区分）
 * @param dimension 两端所在维度 id
 */
public record VoidPortalSyncPayload(
        boolean present,
        UUID owner,
        double ax,
        double ay,
        double az,
        float aYaw,
        double bx,
        double by,
        double bz,
        float bYaw,
        boolean fixed,
        String dimension) implements CustomPacketPayload {

    /** Payload 类型：{@code voidcore:void_portal_sync}。 */
    public static final CustomPacketPayload.Type<VoidPortalSyncPayload> TYPE =
            new CustomPacketPayload.Type<>(
                    ResourceLocation.fromNamespaceAndPath(
                            dev.voidcore.VoidCore.MODID, "void_portal_sync"));

    /** 协议版本（新包从 1 起；加字段必须升号）。 */
    public static final String PROTOCOL_VERSION = "1";

    /**
     * 维度 id 的长度上限。
     *
     * <p>取 {@code FriendlyByteBuf#writeUtf} 的默认上限（32767）之下的一个保守值：
     * 真实维度 id（{@code minecraft:the_nether}、{@code yourpack:some_dimension}）
     * 都在 64 字符以内，256 已经足够宽松。解码侧仍然按这个值读，
     * 否则一个伪造的长度字段会让对端尝试分配一块巨大的字符串。</p>
     */
    public static final int MAX_DIMENSION_LENGTH = 256;

    /** 编解码：<b>手写</b>，因为字段有「仅 present 时存在」的条件段。 */
    public static final StreamCodec<RegistryFriendlyByteBuf, VoidPortalSyncPayload> STREAM_CODEC =
            new StreamCodec<>() {

                @Override
                public VoidPortalSyncPayload decode(RegistryFriendlyByteBuf buf) {
                    // ⚠ 必须与 encode 逐字段同序（改一侧就必须改另一侧）
                    boolean present = buf.readBoolean();
                    if (!present) {
                        // 清空包到此为止：后面的 9 个字段根本没有写出去。
                        return cleared();
                    }
                    UUID owner = buf.readUUID();
                    double ax = buf.readDouble();
                    double ay = buf.readDouble();
                    double az = buf.readDouble();
                    float aYaw = buf.readFloat();
                    double bx = buf.readDouble();
                    double by = buf.readDouble();
                    double bz = buf.readDouble();
                    float bYaw = buf.readFloat();
                    boolean fixed = buf.readBoolean();
                    String dimension = buf.readUtf(MAX_DIMENSION_LENGTH);
                    return new VoidPortalSyncPayload(true, owner, ax, ay, az, aYaw,
                            bx, by, bz, bYaw, fixed, dimension);
                }

                @Override
                public void encode(RegistryFriendlyByteBuf buf, VoidPortalSyncPayload payload) {
                    // ⚠ 必须与 decode 逐字段同序（改一侧就必须改另一侧）
                    buf.writeBoolean(payload.present());
                    if (!payload.present()) {
                        return;
                    }
                    buf.writeUUID(payload.owner());
                    buf.writeDouble(payload.ax());
                    buf.writeDouble(payload.ay());
                    buf.writeDouble(payload.az());
                    buf.writeFloat(payload.aYaw());
                    buf.writeDouble(payload.bx());
                    buf.writeDouble(payload.by());
                    buf.writeDouble(payload.bz());
                    buf.writeFloat(payload.bYaw());
                    buf.writeBoolean(payload.fixed());
                    String dimension = payload.dimension() == null ? "" : payload.dimension();
                    if (dimension.length() > MAX_DIMENSION_LENGTH) {
                        // 编码侧也拦一次：宁可日志里报错，也不要发出对端一定解不开的包。
                        throw new IllegalArgumentException(
                                "voidcore: 传送门同步包维度 id 超长：" + dimension.length()
                                        + "（上限 " + MAX_DIMENSION_LENGTH + "）");
                    }
                    buf.writeUtf(dimension, MAX_DIMENSION_LENGTH);
                }
            };

    public VoidPortalSyncPayload {
        // present=false 时其余字段一律视为无效，不做非空校验 —— cleared() 就是这条路。
        if (present) {
            Objects.requireNonNull(owner, "owner");
            Objects.requireNonNull(dimension, "dimension");
        }
    }

    /**
     * 由服务端权威的门对构造载荷；{@code pair == null} 等价于「现在没有门」。
     *
     * <p>{@code VoidPortalPair.Side} 的访问器是 {@code x() / y() / z() / yaw()}
     * （record 组件，<b>不是</b> {@code getX()} 那套 JavaBean 命名），
     * 维度取 {@code pair.dimension().toString()}（{@code namespace:path} 形式）。</p>
     */
    public static VoidPortalSyncPayload of(dev.voidcore.armor.portal.VoidPortalPair pair) {
        if (pair == null) {
            return cleared();
        }
        dev.voidcore.armor.portal.VoidPortalPair.Side a = pair.a();
        dev.voidcore.armor.portal.VoidPortalPair.Side b = pair.b();
        return new VoidPortalSyncPayload(
                true,
                pair.owner(),
                a.x(), a.y(), a.z(), a.yaw(),
                b.x(), b.y(), b.z(), b.yaw(),
                pair.fixed(),
                pair.dimension().toString());
    }

    /** 「现在没有门」的载荷：客户端收到后必须<b>立刻停止绘制</b>。 */
    public static VoidPortalSyncPayload cleared() {
        return new VoidPortalSyncPayload(false, null, 0.0D, 0.0D, 0.0D, 0.0F,
                0.0D, 0.0D, 0.0D, 0.0F, false, "");
    }

    @Override
    public CustomPacketPayload.Type<VoidPortalSyncPayload> type() {
        return TYPE;
    }

    /** 供日志：一行描述（坐标只到两位小数，日志不需要 17 位精度）。 */
    public String describe() {
        if (!present) {
            return "void_portal_sync(none)";
        }
        return String.format(java.util.Locale.ROOT,
                "void_portal_sync(%s a=(%.2f,%.2f,%.2f) b=(%.2f,%.2f,%.2f) fixed=%s dim=%s)",
                owner, ax, ay, az, bx, by, bz, fixed, dimension);
    }
}
