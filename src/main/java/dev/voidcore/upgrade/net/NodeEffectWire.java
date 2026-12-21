package dev.voidcore.upgrade.net;

import java.util.ArrayList;
import java.util.List;

import dev.voidcore.modifier.NodeEffect;
import net.minecraft.network.FriendlyByteBuf;

/**
 * {@link NodeEffect} 的网络读写。
 *
 * <h2>为什么单独成类</h2>
 * <p>{@link NodeEffect} 在 {@code dev.voidcore.modifier} 包里，那个包必须
 * <b>零 MC 依赖</b>（{@code test} 源集没有 MC classpath，这是项目铁律，
 * 已实测撞过 {@code NoClassDefFoundError}）。{@code FriendlyByteBuf} 是 MC 类型，
 * 所以读写挪到这里 —— 与 {@code NodeEffectCodec}（DFU）是同一套切分理由。</p>
 *
 * <h2>⚠ 两处线格式必须都调用本类</h2>
 * <p>项目里有<b>两个</b>手写的节点线格式：</p>
 * <ol>
 *   <li>{@code UpgradeNodeCodec.STREAM_CODEC}（{@code RegistryFriendlyByteBuf}）</li>
 *   <li>{@code UpgradeTreeSyncPayload.NODE_CODEC}（裸 {@code ByteBuf}，经
 *       {@code asFriendly()} 转换）</li>
 * </ol>
 * <p>两者的字段顺序<b>必须逐字节一致</b>，且 effects 的位置都必须在
 * {@code costs} 之后。项目已经踩过一次这个坑（M2-045：{@code notNodes} 与
 * {@code groups} 顺序不一致，客户端进世界时 {@code VarInt too big} 崩溃）——
 * 那次是真实的线上崩溃，不是理论风险。</p>
 */
public final class NodeEffectWire {

    private NodeEffectWire() {
    }

    /**
     * 单个节点最多接受的效果条数。超限直接解码失败（视为恶意/损坏包）。
     *
     * <h2>为什么是 32（2026-11-29 从 1024 收紧）</h2>
     * <p>一条 effect 的线字节数：{@code writeUtf(factorId)} 最长 31 字符 →
     * 1 字节长度前缀 + 31 = 32；{@code writeBoolean} 存在位 1；{@code writeUtf(op)}
     * 最长 <b>12</b> 字符（{@code multiply_raw}）→ 1 + 12 = 13；{@code writeDouble} 8。
     * 合计约 <b>54 字节/条</b>，32 条 ≈ <b>1.7 KB/节点</b>。</p>
     *
     * <p><b>为什么 op 长度从 9 改成 12（Phase 1）</b>：引入 {@code MULTIPLY_RAW} 后，
     * 最长的 op 字符串从 {@code multiply}/{@code override}（9）变成
     * {@code multiply_raw}（12）。预算按「最长 9」算是<b>错的</b>，会让
     * 「32 条 effect 的最坏节点」实际比估算大 32×3 = 96 字节。
     * 这本身不足以撞破上限，但预算文档必须与代码一致 ——
     * 否则将来据此上调 MAX_EFFECTS 或 MAX_NODES 时会算错。</p>
     *
     * <p>若沿用 1024：单节点就能到 ~50 KB，与 {@code UpgradeTreeSyncPayload.MAX_NODES}
     * 相乘直接撞破 Minecraft 的 2 MiB 包上限 —— 而且撞破的是<b>编码侧</b>，
     * 症状是包根本发不出去、客户端永远收不到树，而不是一条清晰的校验错误。</p>
     *
     * <p>32 对真实内容来说也远超需要：一个节点声明几十条 effect 通常意味着
     * 作者本该拆成多个节点（每个节点一条「升级动机」更容易读）。
     * 真需要更多时应改协议（分包/按因子分组），而不是抬高这个上限。</p>
     */
    private static final int MAX_EFFECTS = NodeEffect.MAX_EFFECTS;

    /** 写一个效果。 */
    public static void write(FriendlyByteBuf buf, NodeEffect effect) {
        buf.writeUtf(effect.factorId());
        // null 或空白 op 由 NodeEffect.validate 按默认规则处理。
        // 线格式以存在位保留原字符串。
        buf.writeBoolean(effect.op() != null);
        if (effect.op() != null) {
            buf.writeUtf(effect.op());
        }
        buf.writeDouble(effect.value());
    }

    /** 读一个效果。顺序必须与 {@link #write} 严格一致。 */
    public static NodeEffect read(FriendlyByteBuf buf) {
        String factor = buf.readUtf();
        String op = buf.readBoolean() ? buf.readUtf() : null;
        double value = buf.readDouble();
        return new NodeEffect(factor, op, value);
    }

    /** 写一组（带 VarInt 长度前缀）。 */
    public static void writeList(FriendlyByteBuf buf, List<NodeEffect> effects) {
        List<NodeEffect> safe = effects == null ? List.of() : effects;
        buf.writeVarInt(safe.size());
        for (NodeEffect e : safe) {
            write(buf, e);
        }
    }

    /** 读一组。 */
    public static List<NodeEffect> readList(FriendlyByteBuf buf) {
        int size = buf.readVarInt();
        if (size < 0 || size > MAX_EFFECTS) {
            throw new IllegalArgumentException("voidcore: 非法的 effects 数量 " + size);
        }
        List<NodeEffect> out = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            out.add(read(buf));
        }
        return out;
    }
}
