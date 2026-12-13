package dev.voidcore.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.voidcore.VoidCore;
import dev.voidcore.armor.erosion.VoidErosionClientState;
import dev.voidcore.armor.erosion.VoidErosionClientState.View;
import dev.voidcore.logic.VoidErosionExposure;
import dev.voidcore.world.VoidTerrain;
import java.util.BitSet;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

@EventBusSubscriber(modid = VoidCore.MODID, value = Dist.CLIENT)
public final class VoidErosionTerrain {
    private static final ResourceLocation MIST = VoidCore.id("block/void_space_mist");
    private static List<View> previous = List.of();

    private VoidErosionTerrain() {}

    static TextureAtlasSprite mist() {
        return Minecraft.getInstance().getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS).getSprite(MIST);
    }

    public static boolean hiddenPlant(BlockGetter level, BlockPos pos, BlockState state) {
        return state.getBlock() instanceof BushBlock && level instanceof ClientLevel client
                && VoidErosionClientState.convertedAt(client.dimension().location(), pos)
                && VoidTerrain.canErode(level, pos, state) && state.getCollisionShape(level, pos).isEmpty();
    }

    public static VertexConsumer project(VertexConsumer output, BlockAndTintGetter region, BlockPos pos, BlockState state) {
        if (VoidErosionClientState.fields().isEmpty()) return output;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || !VoidErosionClientState.convertedAt(level.dimension().location(), pos)
                || !VoidTerrain.canErode(region, pos, state)) return output;
        return new Projection(output, pos, state.getBlock() instanceof BushBlock && state.getCollisionShape(region, pos).isEmpty());
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        VoidErosionClientState.clear();
        previous = List.of();
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        List<View> current = VoidErosionClientState.fields();
        Minecraft minecraft = Minecraft.getInstance();
        if (current == previous || minecraft.level == null) return;
        ResourceLocation dimension = minecraft.level.dimension().location();
        for (View old : previous) {
            if (!old.dimension().equals(dimension)) continue;
            View updated = find(current, old);
            if (old == updated) continue;
            refresh(minecraft.levelRenderer, old.center(), old.layers(), updated == null ? 0 : updated.layers());
            if (updated != null && !old.released().equals(updated.released())) {
                BitSet changed = (BitSet) old.released().clone();
                changed.xor(updated.released());
                int width = old.sphere().boxSide();
                int origin = old.sphere().parameterRadius();
                for (int index = changed.nextSetBit(0); index >= 0; index = changed.nextSetBit(index + 1)) {
                    BlockPos pos = old.center().offset(index / width / width - origin,
                            index / width % width - origin, index % width - origin);
                    if (minecraft.level.isLoaded(pos)) {
                        minecraft.levelRenderer.setSectionDirty(pos.getX() >> 4, pos.getY() >> 4, pos.getZ() >> 4);
                    }
                }
            }
        }
        for (View next : current) {
            if (next.dimension().equals(dimension) && find(previous, next) == null) {
                refresh(minecraft.levelRenderer, next.center(), 0, next.layers());
            }
        }
        previous = current;
    }

    private static View find(List<View> views, View key) {
        for (View view : views) {
            if (view.center().equals(key.center()) && view.dimension().equals(key.dimension())) return view;
        }
        return null;
    }

    private static void refresh(LevelRenderer renderer, BlockPos center, int before, int after) {
        if (before == after) return;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;
        int reach = Math.max(before, after) - 1;
        for (int chunkX = (center.getX() - reach) >> 4; chunkX <= (center.getX() + reach) >> 4; chunkX++) {
            for (int chunkZ = (center.getZ() - reach) >> 4; chunkZ <= (center.getZ() + reach) >> 4; chunkZ++) {
                var chunk = level.getChunkSource().getChunk(chunkX, chunkZ, false);
                if (chunk == null) continue;
                for (int chunkY = (center.getY() - reach) >> 4; chunkY <= (center.getY() + reach) >> 4; chunkY++) {
                    if (level.isOutsideBuildHeight(chunkY * 16) || chunk.isSectionEmpty(chunkY)) continue;
                    if (VoidErosionExposure.sectionChanged(chunkX * 16 - center.getX(), chunkY * 16 - center.getY(),
                            chunkZ * 16 - center.getZ(), before, after)) {
                        renderer.setSectionDirty(chunkX, chunkY, chunkZ);
                    }
                }
            }
        }
    }

    private static final class Projection implements VertexConsumer {
        private final VertexConsumer output;
        private final TextureAtlasSprite sprite = mist();
        private final BlockPos pos;
        private final boolean hidden;
        private final float[] quad = new float[12];
        private int index;

        Projection(VertexConsumer output, BlockPos pos, boolean hidden) {
            this.output = output;
            this.pos = pos;
            this.hidden = hidden;
        }

        @Override
        public VertexConsumer addVertex(float vertexX, float vertexY, float vertexZ) {
            if (hidden) return this;
            quad[index++] = vertexX;
            quad[index++] = vertexY;
            quad[index++] = vertexZ;
            if (index == quad.length) {
                emitQuad();
                index = 0;
            }
            return this;
        }

        private void emitQuad() {
            float firstX = quad[3] - quad[0], firstY = quad[4] - quad[1], firstZ = quad[5] - quad[2];
            float nextX = quad[6] - quad[0], nextY = quad[7] - quad[1], nextZ = quad[8] - quad[2];
            Direction face = Direction.getNearest(firstY * nextZ - firstZ * nextY,
                    firstZ * nextX - firstX * nextZ, firstX * nextY - firstY * nextX);
            int side = face.get3DDataValue();
            for (int offset = 0; offset < quad.length; offset += 3) {
                float localX = Math.clamp(quad[offset] - (pos.getX() & 15), 0.0F, 1.0F);
                float localY = Math.clamp(quad[offset + 1] - (pos.getY() & 15), 0.0F, 1.0F);
                float localZ = Math.clamp(quad[offset + 2] - (pos.getZ() & 15), 0.0F, 1.0F);
                float tileU = VoidErosionExposure.textureU(side, pos.getX(), pos.getZ(), localX, localZ);
                float tileV = VoidErosionExposure.textureV(side, pos.getY(), pos.getZ(), localY, localZ);
                output.addVertex(quad[offset], quad[offset + 1], quad[offset + 2], -1,
                        sprite.getU(tileU), sprite.getV(tileV), 0, LightTexture.FULL_BRIGHT,
                        face.getStepX(), face.getStepY(), face.getStepZ());
            }
        }

        @Override public VertexConsumer setColor(int red, int green, int blue, int alpha) { return this; }
        @Override public VertexConsumer setUv(float horizontal, float vertical) { return this; }
        @Override public VertexConsumer setUv1(int horizontal, int vertical) { return this; }
        @Override public VertexConsumer setUv2(int horizontal, int vertical) { return this; }
        @Override public VertexConsumer setNormal(float normalX, float normalY, float normalZ) { return this; }
    }
}
