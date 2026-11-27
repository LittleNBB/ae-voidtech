package dev.voidcore.logic;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/**
 * 面板 → 发电核心的绑定指针（PLAN §6.4）：维度 + 坐标。
 *
 * <p>作为 {@code voidcore:core_link} 数据组件挂在物品上：{@code null} = 未绑定。
 * record 自动生成 equals/hashCode，因此 {@code ItemStack#isSameItemSameComponents} 行为正确。</p>
 *
 * <p>[UNVERIFIED per PLAN §10.3 U5] {@code BlockPos.STREAM_CODEC} 与
 * {@code ResourceKey.streamCodec(...)} 的字段名：若编译报找不到符号，改用
 * {@code StreamCodec.composite(ByteBufCodecs.VAR_INT x3, ...)} 手写，语义不变。</p>
 */
public record CoreLink(ResourceKey<Level> dimension, BlockPos pos) {

    public static final Codec<CoreLink> CODEC = RecordCodecBuilder.create(i -> i.group(
            ResourceKey.codec(Registries.DIMENSION).fieldOf("dim").forGetter(CoreLink::dimension),
            BlockPos.CODEC.fieldOf("pos").forGetter(CoreLink::pos)
    ).apply(i, CoreLink::new));

    public static final StreamCodec<RegistryFriendlyByteBuf, CoreLink> STREAM_CODEC = StreamCodec.composite(
            ResourceKey.streamCodec(Registries.DIMENSION), CoreLink::dimension,
            BlockPos.STREAM_CODEC, CoreLink::pos,
            CoreLink::new);
}
