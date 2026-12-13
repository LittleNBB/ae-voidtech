package dev.voidcore.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.voidcore.VoidCore;
import dev.voidcore.armor.erosion.VoidErosionClientState;
import dev.voidcore.armor.erosion.VoidErosionClientState.View;
import dev.voidcore.logic.VoidErosionExposure;
import dev.voidcore.logic.VoidErosionExposure.Face;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.FaceInfo;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

@EventBusSubscriber(modid = VoidCore.MODID, value = Dist.CLIENT)
public final class VoidErosionShell {
    private static final Map<BlockPos, Mesh> meshes = new HashMap<>();

    private VoidErosionShell() {}

    private record Mesh(VertexBuffer buffer, TextureAtlasSprite sprite, int radius, int[] counts) {}

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        meshes.values().forEach(mesh -> mesh.buffer.close());
        meshes.clear();
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        List<View> fields = VoidErosionClientState.fields();
        if (fields.isEmpty() && meshes.isEmpty()) return;
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        TextureAtlasSprite sprite = VoidErosionTerrain.mist();
        meshes.entrySet().removeIf(entry -> {
            Mesh mesh = entry.getValue();
            if (mesh.sprite == sprite) {
                for (View view : fields) {
                    if (view.center().equals(entry.getKey()) && view.sphere().radius() == mesh.radius
                            && view.dimension().equals(level.dimension().location())) return false;
                }
            }
            mesh.buffer.close();
            return true;
        });
        for (View view : fields) {
            if (!view.dimension().equals(level.dimension().location())) continue;
            if (!event.getFrustum().isVisible(new AABB(view.center()).inflate(view.sphere().radius()))) continue;
            Mesh mesh = meshes.computeIfAbsent(view.center(), center -> build(view, sprite));
            draw(event, view, mesh);
        }
    }

    private static Mesh build(View view, TextureAtlasSprite sprite) {
        int radius = view.sphere().radius();
        List<Face> faces = VoidErosionExposure.shell(view.sphere());
        int[] counts = new int[2 * radius + 1];
        int bytes = faces.size() * 4 * DefaultVertexFormat.BLOCK.getVertexSize();
        try (ByteBufferBuilder storage = new ByteBufferBuilder(bytes)) {
            BufferBuilder output = new BufferBuilder(storage, VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
            for (Face face : faces) {
                emit(output, view.center(), sprite, face);
                counts[radius - face.dy()] += 6;
            }
            for (int row = 1; row < counts.length; row++) counts[row] += counts[row - 1];
            VertexBuffer buffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
            buffer.bind();
            try {
                buffer.upload(output.buildOrThrow());
                return new Mesh(buffer, sprite, radius, counts);
            } catch (RuntimeException failure) {
                buffer.close();
                throw failure;
            } finally {
                VertexBuffer.unbind();
            }
        }
    }

    private static void emit(BufferBuilder output, BlockPos center, TextureAtlasSprite sprite, Face face) {
        Direction normal = Direction.from3DDataValue(face.side());
        FaceInfo corners = FaceInfo.fromFacing(normal);
        for (int vertex = 0; vertex < 4; vertex++) {
            FaceInfo.VertexInfo corner = corners.getVertexInfo(vertex);
            int localX = corner.xFace == FaceInfo.Constants.MAX_X ? 1 : 0;
            int localY = corner.yFace == FaceInfo.Constants.MAX_Y ? 1 : 0;
            int localZ = corner.zFace == FaceInfo.Constants.MAX_Z ? 1 : 0;
            float tileU = VoidErosionExposure.textureU(face.side(), center.getX() + face.dx(),
                    center.getZ() + face.dz(), localX, localZ);
            float tileV = VoidErosionExposure.textureV(face.side(), center.getY() + face.dy(),
                    center.getZ() + face.dz(), localY, localZ);
            output.addVertex(face.dx() + localX, face.dy() + localY, face.dz() + localZ,
                    -1, sprite.getU(tileU), sprite.getV(tileV), 0, LightTexture.FULL_BRIGHT,
                    normal.getStepX(), normal.getStepY(), normal.getStepZ());
        }
    }

    private static void draw(RenderLevelStageEvent event, View view, Mesh mesh) {
        int floor = VoidErosionExposure.shellFloor(view.layers(), mesh.radius);
        Vec3 eye = event.getCamera().getPosition();
        BlockPos center = view.center();
        float offsetX = (float) (center.getX() - eye.x);
        float offsetY = (float) (center.getY() - eye.y);
        float offsetZ = (float) (center.getZ() - eye.z);
        RenderType solid = RenderType.solid();
        ShaderInstance previous = RenderSystem.getShader();
        solid.setupRenderState();
        RenderSystem.disableCull();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        try {
            ShaderInstance shader = RenderSystem.getShader();
            if (shader == null) return;
            Matrix4f matrix = event.getModelViewMatrix();
            if (shader.CHUNK_OFFSET == null) matrix = new Matrix4f(matrix).translate(offsetX, offsetY, offsetZ);
            else shader.CHUNK_OFFSET.set(offsetX, offsetY, offsetZ);
            shader.setDefaultUniforms(VertexFormat.Mode.QUADS, matrix, event.getProjectionMatrix(), Minecraft.getInstance().getWindow());
            shader.apply();
            try {
                mesh.buffer.bind();
                RenderSystem.drawElements(VertexFormat.Mode.QUADS.asGLMode, mesh.counts[mesh.radius - floor],
                        RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS).type().asGLType);
            } finally {
                VertexBuffer.unbind();
                if (shader.CHUNK_OFFSET != null) shader.CHUNK_OFFSET.set(0.0F, 0.0F, 0.0F);
                shader.clear();
            }
        } finally {
            RenderSystem.enableCull();
            solid.clearRenderState();
            RenderSystem.setShader(() -> previous);
        }
    }
}
