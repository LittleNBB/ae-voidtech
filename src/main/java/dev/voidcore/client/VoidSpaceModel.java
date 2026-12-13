package dev.voidcore.client;

import dev.voidcore.VoidCore;
import dev.voidcore.block.VoidSpaceBlock;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.IQuadTransformer;
import net.neoforged.neoforge.client.model.QuadTransformers;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;
import org.jetbrains.annotations.Nullable;

/** Projects the opaque mist over four blocks. The surrounding fog is drawn by VoidSpaceRimRenderer. */
final class VoidSpaceModel extends BakedModelWrapper<BakedModel> {
    private static final ModelResourceLocation SPACE_MODEL = new ModelResourceLocation(
            ResourceLocation.fromNamespaceAndPath(VoidCore.MODID, "void_space"), "");
    private static final ModelResourceLocation STANDABLE_MODEL = new ModelResourceLocation(
            VoidCore.id("void_space_standable"), "");
    private static final ModelProperty<Surface> SURFACE = new ModelProperty<>();
    private static final int TILES = 4;

    private final Map<Direction, List<List<BakedQuad>>> mist = new EnumMap<>(Direction.class);

    static void wrap(Map<ModelResourceLocation, BakedModel> models) {
        BakedModel space = models.get(SPACE_MODEL);
        if (space != null) {
            // 2026-12 合并：棱边（rim）已由 VoidSpaceRimRenderer 接管，本类只负责雾面切片。
            // 但可站立变体（void_space_standable）必须共用同一份包装模型，
            // 否则领域地表层会退化成没有雾面的裸方块。
            VoidSpaceModel wrapped = new VoidSpaceModel(space);
            models.put(SPACE_MODEL, wrapped);
            models.replace(STANDABLE_MODEL, wrapped);
        }
    }

    private VoidSpaceModel(BakedModel space) {
        super(space);
        IQuadTransformer brighten = QuadTransformers.applyingLightmap(LightTexture.FULL_BRIGHT);
        for (Direction face : Direction.values()) {
            List<BakedQuad> original = space.getQuads(null, face, RandomSource.create(0), ModelData.EMPTY, null);
            List<List<BakedQuad>> tiles = new ArrayList<>(TILES * TILES);
            for (int v = 0; v < TILES; v++) {
                for (int u = 0; u < TILES; u++) {
                    int column = u;
                    int row = v;
                    // 先切 UV，再统一提亮：顺序无关，但放在一起读更清楚。
                    tiles.add(original.stream()
                            .map(quad -> mistTile(quad, column, row))
                            .map(brighten::process)
                            .toList());
                }
            }
            mist.put(face, List.copyOf(tiles));
        }
    }

    @Override
    public ModelData getModelData(BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData modelData) {
        // 2026-12 合并说明：棱边（rim）系统已由 VoidSpaceRimRenderer 接管，
        // 本方法只负责把位置喂给迷雾切片（Surface 只有坐标，没有 rimMask）。
        return modelData.derive().with(SURFACE,
                new Surface(pos.getX(), pos.getY(), pos.getZ())).build();
    }

    @Override
    public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource random,
                                    ModelData data, @Nullable RenderType layer) {
        Surface surface = data.get(SURFACE);
        if (surface == null || side == null) {
            return super.getQuads(state, side, random, data, layer);
        }
        return layer == null || layer == RenderType.solid() ? mist.get(side).get(surface.tile(side)) : List.of();
    }

    private static BakedQuad mistTile(BakedQuad quad, int column, int row) {
        TextureAtlasSprite sprite = quad.getSprite();
        int[] vertices = quad.getVertices().clone();
        for (int vertex = 0; vertex < 4; vertex++) {
            int uv = vertex * IQuadTransformer.STRIDE + IQuadTransformer.UV0;
            float u = Float.intBitsToFloat(vertices[uv]);
            float v = Float.intBitsToFloat(vertices[uv + 1]);
            vertices[uv] = Float.floatToRawIntBits(
                    sprite.getU0() + (u - sprite.getU0() + column * (sprite.getU1() - sprite.getU0())) / TILES);
            vertices[uv + 1] = Float.floatToRawIntBits(
                    sprite.getV0() + (v - sprite.getV0() + row * (sprite.getV1() - sprite.getV0())) / TILES);
        }
        return new BakedQuad(vertices, quad.getTintIndex(), quad.getDirection(), sprite, quad.isShade(),
                quad.hasAmbientOcclusion());
    }

    private record Surface(int x, int y, int z) {
        int tile(Direction face) {
            int column = switch (face) {
                case DOWN, UP, SOUTH -> x;
                case NORTH -> -x - 1;
                case WEST -> z;
                case EAST -> -z - 1;
            };
            int row = switch (face) {
                case DOWN -> -z - 1;
                case UP -> z;
                default -> -y - 1;
            };
            return Math.floorMod(row, TILES) * TILES + Math.floorMod(column, TILES);
        }
    }
}
