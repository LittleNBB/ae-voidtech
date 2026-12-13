package dev.voidcore.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import dev.voidcore.VoidCore;
import dev.voidcore.block.VoidSpaceBlock;
import dev.voidcore.mixin.LevelRendererInvoker;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Samples a cloud volume around the exposed edge network, including concave junctions. */
@EventBusSubscriber(modid = VoidCore.MODID, value = Dist.CLIENT)
public final class VoidSpaceRimRenderer {
    private static final float RADIUS = 0.12F;
    private static final float SLICE_STEP = 0.01F;
    private static final Direction[] AXES = {Direction.EAST, Direction.UP, Direction.SOUTH};
    private static final Map<Long, SectionEdges> sections = new HashMap<>();
    private static ClientLevel cachedLevel;
    private static ShaderInstance shader;

    private VoidSpaceRimRenderer() {
    }

    static void registerShader(RegisterShadersEvent event) throws IOException {
        var id = ResourceLocation.fromNamespaceAndPath(VoidCore.MODID, "void_space_rim");
        event.registerShader(new ShaderInstance(event.getResourceProvider(), id, DefaultVertexFormat.NEW_ENTITY),
                loaded -> shader = loaded);
        sections.clear();
    }

    @SubscribeEvent
    public static void onRenderStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            return;
        }
        var renderer = (LevelRendererInvoker) event.getLevelRenderer();
        render(event.getCamera().getPosition(), event.getCamera().getLookVector(), event.getModelViewMatrix(),
                event.getProjectionMatrix(), event.getFrustum(), renderer.voidcore$visibleSections());
    }

    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() == cachedLevel) {
            sections.clear();
            cachedLevel = null;
        }
    }

    static void render(Vec3 eye, Vector3f look, Matrix4f view, Matrix4f projection, Frustum frustum,
                       List<SectionRenderDispatcher.RenderSection> visible) {
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (cachedLevel != level) {
            sections.clear();
            cachedLevel = level;
        }
        if (level == null || shader == null) {
            return;
        }
        sections.keySet().removeIf(key -> level.getChunkSource()
                .getChunk(SectionPos.x(key), SectionPos.z(key), false) == null);
        List<Edge> edges = new ArrayList<>();
        for (var section : visible) {
            BlockPos origin = section.getOrigin();
            if (level.isOutsideBuildHeight(origin)) {
                continue;
            }
            LevelChunk chunk = level.getChunkSource().getChunk(origin.getX() >> 4, origin.getZ() >> 4, false);
            if (chunk == null) {
                continue;
            }
            LevelChunkSection blocks = chunk.getSection(level.getSectionIndex(origin.getY()));
            if (!blocks.maybeHas(VoidSpaceBlock::isVoid)) {
                sections.remove(SectionPos.asLong(origin));
                continue;
            }
            long key = SectionPos.asLong(origin);
            // Edge junctions read across chunk boundaries, including currently unloaded neighbors.
            LevelChunk[] neighbors = new LevelChunk[9];
            for (int x = -1; x <= 1; x++) {
                for (int z = -1; z <= 1; z++) {
                    neighbors[(x + 1) * 3 + z + 1] = level.getChunkSource()
                            .getChunk((origin.getX() >> 4) + x, (origin.getZ() >> 4) + z, false);
                }
            }
            SectionEdges cached = sections.get(key);
            if (cached == null || cached.compiled() != section.getCompiled()
                    || !sameChunks(cached.neighbors(), neighbors)) {
                List<Edge> found = new ArrayList<>();
                for (BlockPos pos : BlockPos.betweenClosed(origin, origin.offset(15, 15, 15))) {
                    if (VoidSpaceBlock.isVoid(level.getBlockState(pos))) {
                        collectEdges(level, pos, found);
                    }
                }
                cached = new SectionEdges(section.getCompiled(), neighbors, List.copyOf(found));
                sections.put(key, cached);
            }
            for (Edge edge : cached.edges()) {
                if (frustum == null || frustum.isVisible(edge.bounds())) {
                    edges.add(edge);
                }
            }
        }
        if (edges.isEmpty()) {
            return;
        }

        // All capsules use the same slice planes. The shader assigns junction samples to their nearest edge.
        int sliceAxis = look.maxComponent();
        float stepLength = SLICE_STEP / Math.abs(look.get(sliceAxis));
        BlockPos eyeBlock = BlockPos.containing(eye);
        shader.setDefaultUniforms(VertexFormat.Mode.QUADS, view, projection, minecraft.getWindow());
        shader.safeGetUniform("EyeFraction").set((float) (eye.x - eyeBlock.getX()),
                (float) (eye.y - eyeBlock.getY()), (float) (eye.z - eyeBlock.getZ()));
        shader.safeGetUniform("NoiseOrigin").set((float) Math.floorMod(eyeBlock.getX(), 16),
                (float) Math.floorMod(eyeBlock.getY(), 16), (float) Math.floorMod(eyeBlock.getZ(), 16));
        shader.safeGetUniform("Radius").set(RADIUS);
        shader.safeGetUniform("StepLength").set(stepLength);
        ShaderInstance previous = RenderSystem.getShader();
        try {
            RenderSystem.enableDepthTest();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            shader.apply();
            BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.NEW_ENTITY);
            for (Edge edge : edges) {
                addSlices(buffer, edge, eye, eyeBlock, sliceAxis);
            }
            try (MeshData mesh = buffer.build(); ByteBufferBuilder indices = new ByteBufferBuilder(4096)) {
                if (mesh != null) {
                    mesh.sortQuads(indices, VertexSorting.byDistance(0, 0, 0));
                    BufferUploader.draw(mesh);
                }
            }
        } finally {
            shader.clear();
            if (previous != null) {
                RenderSystem.setShader(() -> previous);
                previous.apply();
            }
            RenderSystem.enableCull();
            RenderSystem.depthMask(true);
            RenderSystem.disableBlend();
        }
    }

    private static boolean isEdge(int mask) {
        int count = Integer.bitCount(mask);
        return count == 1 || count == 3 || mask == 6 || mask == 9;
    }

    private static boolean sameChunks(LevelChunk[] cached, LevelChunk[] current) {
        for (int index = 0; index < cached.length; index++) {
            if (cached[index] != current[index]) {
                return false;
            }
        }
        return true;
    }

    /** The four cells around a grid edge distinguish a crease from a flat or internal face. */
    private static int edgeMask(BlockAndTintGetter level, BlockPos start, int axis) {
        int mask = 0;
        for (int a = 0; a < 2; a++) {
            for (int b = 0; b < 2; b++) {
                BlockPos cell = start.relative(AXES[(axis + 1) % 3], a - 1)
                        .relative(AXES[(axis + 2) % 3], b - 1);
                if (VoidSpaceBlock.isVoid(level.getBlockState(cell))) {
                    mask |= 1 << (2 * a + b);
                }
            }
        }
        return mask;
    }

    private static int connections(BlockAndTintGetter level, BlockPos vertex) {
        int mask = 0;
        for (int axis = 0; axis < AXES.length; axis++) {
            for (int sign = 0; sign < 2; sign++) {
                BlockPos start = sign == 0 ? vertex.relative(AXES[axis], -1) : vertex;
                if (isEdge(edgeMask(level, start, axis))) {
                    mask |= 1 << (2 * axis + sign);
                }
            }
        }
        return mask;
    }

    private static void collectEdges(BlockAndTintGetter level, BlockPos pos, List<Edge> output) {
        for (int axis = 0; axis < AXES.length; axis++) {
            Direction a = AXES[(axis + 1) % 3];
            Direction b = AXES[(axis + 2) % 3];
            for (int u = 0; u < 2; u++) {
                for (int v = 0; v < 2; v++) {
                    BlockPos start = pos.relative(a, u).relative(b, v).immutable();
                    int mask = edgeMask(level, start, axis);
                    if (!isEdge(mask)) {
                        continue;
                    }
                    int owner = Integer.numberOfTrailingZeros(mask);
                    if (!start.relative(a, owner / 2 - 1).relative(b, owner % 2 - 1).equals(pos)) {
                        continue;
                    }
                    int flags = axis | connections(level, start) << 2
                            | connections(level, start.relative(AXES[axis])) << 8;
                    output.add(new Edge(start, axis, flags));
                }
            }
        }
    }

    private static void addSlices(BufferBuilder buffer, Edge edge, Vec3 eye, BlockPos eyeBlock, int axis) {
        BlockPos start = edge.start();
        float[] low = {(float) (start.getX() - eye.x) - RADIUS,
                (float) (start.getY() - eye.y) - RADIUS, (float) (start.getZ() - eye.z) - RADIUS};
        float[] high = {low[0] + 2 * RADIUS, low[1] + 2 * RADIUS, low[2] + 2 * RADIUS};
        high[edge.axis()] += 1;
        int a = (axis + 1) % 3;
        int b = (axis + 2) % 3;
        int first = (int) Math.ceil(-RADIUS / SLICE_STEP - 0.5F);
        int last = (int) Math.floor(((axis == edge.axis() ? 1 : 0) + RADIUS) / SLICE_STEP - 0.5F);
        float[] vertex = new float[3];
        for (int slice = first; slice <= last; slice++) {
            vertex[axis] = low[axis] + RADIUS + (slice + 0.5F) * SLICE_STEP;
            for (int corner = 0; corner < 4; corner++) {
                vertex[a] = corner == 1 || corner == 2 ? high[a] : low[a];
                vertex[b] = corner >= 2 ? high[b] : low[b];
                buffer.addVertex(vertex[0], vertex[1], vertex[2]).setColor(255, 255, 255, 255).setUv(0, 0)
                        .setUv1(start.getX() - eyeBlock.getX(), start.getY() - eyeBlock.getY())
                        .setUv2(start.getZ() - eyeBlock.getZ(), edge.flags()).setNormal(0, 1, 0);
            }
        }
    }

    private record Edge(BlockPos start, int axis, int flags) {
        AABB bounds() {
            return new AABB(Vec3.atLowerCornerOf(start), Vec3.atLowerCornerOf(start.relative(AXES[axis])))
                    .inflate(RADIUS);
        }
    }

    private record SectionEdges(SectionRenderDispatcher.CompiledSection compiled, LevelChunk[] neighbors,
                                List<Edge> edges) {
    }
}
