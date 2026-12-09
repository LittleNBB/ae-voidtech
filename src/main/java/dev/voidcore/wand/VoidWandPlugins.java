package dev.voidcore.wand;

import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import net.minecraft.network.VarInt;
import net.minecraft.network.codec.StreamCodec;

/**
 * 手杖上已装的插件（不可变快照，数据组件载体）。
 *
 * <p>与装甲的 {@code VoidArmorModules} 不同：装甲是「每种最多 1 个」的<b>集合</b>，
 * 手杖是「每种有上限的<b>计数</b>」。所以这里存的是数量而不是成员列表。</p>
 *
 * <p>内部用 {@link EnumMap} 存 —— 迭代顺序按枚举序号固定，编码结果可复现。</p>
 */
public record VoidWandPlugins(Map<VoidWandPlugin, Integer> counts) {

    /** 什么都没装（不可变、可共享）。 */
    public static final VoidWandPlugins EMPTY = new VoidWandPlugins(Map.of());

    public static final Codec<VoidWandPlugins> CODEC =
            Codec.unboundedMap(VoidWandPlugin.CODEC, Codec.INT).xmap(VoidWandPlugins::new, VoidWandPlugins::counts);

    /**
     * 网络编码：{@code VarInt 数量 + 每项 (VarInt 序号, VarInt 个数)}。
     *
     * <p>解码时数量超出枚举长度就直接失败 —— 宁可报错也不要静默错位。</p>
     */
    public static final StreamCodec<ByteBuf, VoidWandPlugins> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public VoidWandPlugins decode(ByteBuf buf) {
            int size = VarInt.read(buf);
            if (size < 0 || size > VoidWandPlugin.values().length) {
                throw new DecoderException("void_wand_plugins: illegal entry count " + size);
            }
            EnumMap<VoidWandPlugin, Integer> read = new EnumMap<>(VoidWandPlugin.class);
            for (int i = 0; i < size; i++) {
                VoidWandPlugin plugin = VoidWandPlugin.byOrdinal(VarInt.read(buf));
                read.put(plugin, VarInt.read(buf));
            }
            return new VoidWandPlugins(read);
        }

        @Override
        public void encode(ByteBuf buf, VoidWandPlugins value) {
            Map<VoidWandPlugin, Integer> counts = value == null ? Map.of() : value.counts();
            VarInt.write(buf, counts.size());
            for (Map.Entry<VoidWandPlugin, Integer> entry : counts.entrySet()) {
                VarInt.write(buf, entry.getKey().ordinal());
                VarInt.write(buf, entry.getValue());
            }
        }
    };

    /** 规范化：丢弃 null、把数量夹到 [0, 上限]、丢掉 0。 */
    public VoidWandPlugins {
        EnumMap<VoidWandPlugin, Integer> normalized = new EnumMap<>(VoidWandPlugin.class);
        if (counts != null) {
            for (Map.Entry<VoidWandPlugin, Integer> entry : counts.entrySet()) {
                VoidWandPlugin plugin = entry.getKey();
                Integer amount = entry.getValue();
                if (plugin == null || amount == null) {
                    continue;
                }
                int clamped = Math.clamp(amount, 0, plugin.maxCount);
                if (clamped > 0) {
                    normalized.put(plugin, clamped);
                }
            }
        }
        counts = Collections.unmodifiableMap(normalized);
    }

    /** 这种插件装了几颗。 */
    public int count(VoidWandPlugin plugin) {
        return plugin == null ? 0 : this.counts.getOrDefault(plugin, 0);
    }

    public boolean isEmpty() {
        return this.counts.isEmpty();
    }

    /** 把某种插件的数量改成 {@code amount}（仍会被夹到上限）。 */
    public VoidWandPlugins with(VoidWandPlugin plugin, int amount) {
        if (plugin == null) {
            return this;
        }
        EnumMap<VoidWandPlugin, Integer> next = new EnumMap<>(VoidWandPlugin.class);
        next.putAll(this.counts);
        if (amount <= 0) {
            next.remove(plugin);
        } else {
            next.put(plugin, amount);
        }
        return new VoidWandPlugins(next);
    }
}
