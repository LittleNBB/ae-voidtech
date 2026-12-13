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
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.ChunkRenderTypeSet;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.IQuadTransformer;
import net.neoforged.neoforge.client.model.QuadTransformers;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;
import org.jetbrains.annotations.Nullable;

/** Projects the mist over four blocks at a time and draws cracks only along exposed edges. */
final class VoidSpaceModel extends BakedModelWrapper<BakedModel> {
    static final ModelResourceLocation RIM_MODEL = ModelResourceLocation.standalone(
            ResourceLocation.fromNamespaceAndPath(VoidCore.MODID, "block/void_space_rims"));
    private static final ModelResourceLocation SPACE_MODEL = new ModelResourceLocation(
            ResourceLocation.fromNamespaceAndPath(VoidCore.MODID, "void_space"), "");
    private static final ModelResourceLocation STANDABLE_MODEL = new ModelResourceLocation(
            VoidCore.id("void_space_standable"), "");
    private static final ModelProperty<Surface> SURFACE = new ModelProperty<>();
    private static final ChunkRenderTypeSet WITH_RIM = ChunkRenderTypeSet.of(
            RenderType.solid(), RenderType.translucent());
    private static final int TILES = 4;
    private static final int RIMS_PER_FACE = 4;
    private static final Direction[] FACES = Direction.values();

    // The per-face order matches the four elements baked by void_space_rims.json.
    private static final Direction[] X_EDGES = {Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH};
    private static final Direction[] Y_EDGES = {Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};
    private static final Direction[] Z_EDGES = {Direction.DOWN, Direction.UP, Direction.WEST, Direction.EAST};

    private final Map<Direction, List<List<BakedQuad>>> mist = new EnumMap<>(Direction.class);
    private final Map<Direction, List<BakedQuad>> rims = new EnumMap<>(Direction.class);

    static void wrap(Map<ModelResourceLocation, BakedModel> models) {
        BakedModel space = models.get(SPACE_MODEL);
        BakedModel rim = models.get(RIM_MODEL);
        if (space != null && rim != null) {
            VoidSpaceModel wrapped = new VoidSpaceModel(space, rim);
            models.put(SPACE_MODEL, wrapped);
            models.replace(STANDABLE_MODEL, wrapped);
        }
    }

    /**
     * 材质切换（2026-12）：主资源现在是<b>白面黑边</b>，所以两边的光照策略必须分开处理。
     *
     * <h2>面（mist）不能发黑</h2>
     *
     * <p>白面靠贴图本身的亮度，但方块光照会把它<b>乘暗</b>。若沿用模型 JSON 里的
     * {@code block_light: 6 / sky_light: 6}，在暗处白面会被压成灰 —— 玩家看到的是
     * 「雾面发黑」，正是规格要避免的。所以这里给 mist 的每个四边形强制写
     * {@link LightTexture#FULL_BRIGHT}：白面永远按满亮度渲染，与所处光照无关。</p>
     *
     * <h2>棱边（rim）要保持黑</h2>
     *
     * <p>rim 贴图本身是纯黑 + 少量渐隐，任何提亮都会让它变灰、失去「黑边」的识别度。
     * 所以 rim <b>保持模型 JSON 里给的 12/12</b>（不拉满），并且<b>不</b>做任何颜色乘算 ——
     * 黑色乘以亮度仍然是黑，但若把亮度拉到 15 再叠上雾色，边缘会泛出雾的亮色。
     * 这里用「rim 走原样、mist 走满亮」这一组非对称处理，让黑边在任何雾色下都是黑的。</p>
     *
     * <p>为什么不用 {@code QuadTransformers.applyingColor} 把 rim 涂黑：
     * 那会把渐隐部分也一起涂成不透明黑，边缘从「雾化消失」变成「硬黑块」。
     * 贴图已经承载了正确的明暗，这里只控制光照强度。</p>
     */
    private VoidSpaceModel(BakedModel space, BakedModel rim) {
        super(space);
        IQuadTransformer brighten = QuadTransformers.applyingLightmap(LightTexture.FULL_BRIGHT);
        for (Direction face : FACES) {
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
            // rim 不做任何光照变换：保持模型 JSON 里的 12/12，让黑色棱边维持黑。
            rims.put(face, List.copyOf(rim.getQuads(null, face, RandomSource.create(0), ModelData.EMPTY, null)));
        }
    }

    @Override
    public ModelData getModelData(BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData modelData) {
        // ★ 两个虚空变体（普通 / 可站立）必须<b>互相视为同一个体</b>。
        //
        // 旧写法用 `state.getBlock()` 精确比对方块实例。2026-12 加出可站立变体后，
        // 球内「地表站立层 ↔ 内部空洞」的交界面上每一格都会被判成「有邻格暴露」，
        // 于是那一条交界线上会画满多余的雾面与黑棱 —— 视觉上球里凭空多出一层壳。
        // 判定统一走 VoidSpaceBlock.isVoid，两种变体天然同体。
        int mask = 0;
        for (Direction face : FACES) {
            BlockPos beyondFace = pos.relative(face);
            if (VoidSpaceBlock.isVoid(level.getBlockState(beyondFace))) {
                continue;
            }
            Direction[] planeEdges = switch (face.getAxis()) {
                case X -> X_EDGES;
                case Y -> Y_EDGES;
                case Z -> Z_EDGES;
            };
            for (int edge = 0; edge < planeEdges.length; edge++) {
                Direction alongFace = planeEdges[edge];
                if (!VoidSpaceBlock.isVoid(level.getBlockState(pos.relative(alongFace)))
                        || VoidSpaceBlock.isVoid(level.getBlockState(beyondFace.relative(alongFace)))) {
                    mask |= 1 << (face.ordinal() * RIMS_PER_FACE + edge);
                }
            }
        }
        return modelData.derive().with(SURFACE, new Surface(pos.getX(), pos.getY(), pos.getZ(), mask)).build();
    }

    @Override
    public ChunkRenderTypeSet getRenderTypes(BlockState state, RandomSource random, ModelData data) {
        Surface surface = data.get(SURFACE);
        return surface != null && surface.rimMask() != 0 ? WITH_RIM : super.getRenderTypes(state, random, data);
    }

    @Override
    public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource random,
                                    ModelData data, @Nullable RenderType layer) {
        Surface surface = data.get(SURFACE);
        if (surface == null || side == null) {
            return super.getQuads(state, side, random, data, layer);
        }
        if (layer != RenderType.translucent()) {
            return mist.get(side).get(surface.tile(side));
        }
        int mask = surface.rimMask() >>> (side.ordinal() * RIMS_PER_FACE) & 15;
        List<BakedQuad> quads = rims.get(side);
        if (mask == 0 || quads.size() != RIMS_PER_FACE) {
            return List.of();
        }
        List<BakedQuad> visible = new ArrayList<>(Integer.bitCount(mask));
        for (int edge = 0; edge < RIMS_PER_FACE; edge++) {
            if ((mask & (1 << edge)) != 0) {
                visible.add(quads.get(edge));
            }
        }
        return visible;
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

    private record Surface(int x, int y, int z, int rimMask) {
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
