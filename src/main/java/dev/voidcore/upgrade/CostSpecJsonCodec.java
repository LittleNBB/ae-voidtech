package dev.voidcore.upgrade;

import java.util.Optional;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import dev.voidcore.logic.CostSpec;
import net.minecraft.resources.ResourceLocation;

/** Data-pack JSON adapter for the Minecraft-free cost value. */
public final class CostSpecJsonCodec {
    private CostSpecJsonCodec() {
    }

    private record RawCost(Optional<ResourceLocation> item, Optional<ResourceLocation> tag, int count) {
        private DataResult<CostSpec> toSpec() {
            if (item.isPresent() == tag.isPresent()) {
                return DataResult.error(() -> "成本项必须且只能给 item 或 tag 之一");
            }
            if (count <= 0 || count > CostSpec.MAX_COUNT) {
                return DataResult.error(() -> "成本项数量必须在 1 到 " + CostSpec.MAX_COUNT + " 之间，实际 " + count);
            }
            return DataResult.success(item.isPresent()
                    ? CostSpec.ofItem(item.get().toString(), count)
                    : CostSpec.ofTag(tag.get().toString(), count));
        }
    }

    private static final Codec<RawCost> RAW_CODEC = RecordCodecBuilder.create(instance -> instance.group(
            ResourceLocation.CODEC.optionalFieldOf("item").forGetter(RawCost::item),
            ResourceLocation.CODEC.optionalFieldOf("tag").forGetter(RawCost::tag),
            Codec.INT.fieldOf("count").forGetter(RawCost::count)
    ).apply(instance, RawCost::new));

    public static final Codec<CostSpec> CODEC = RAW_CODEC.flatXmap(
            RawCost::toSpec,
            spec -> DataResult.success(new RawCost(
                    Optional.ofNullable(spec.item()).map(ResourceLocation::parse),
                    Optional.ofNullable(spec.tag()).map(ResourceLocation::parse),
                    spec.count())));
}
