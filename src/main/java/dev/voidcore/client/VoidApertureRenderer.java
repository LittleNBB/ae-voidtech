package dev.voidcore.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;

import dev.voidcore.VoidCoreClientConfig;
import dev.voidcore.blockentity.PowerCoreBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class VoidApertureRenderer implements BlockEntityRenderer<PowerCoreBlockEntity> {

    private static final int VIEW_DISTANCE = 128;
    private static final double DETAIL_DISTANCE_SQUARED = 68.0 * 68.0;
    private static final double CLOSE_DISTANCE = VoidApertureGeometry.EFFECT_REACH;
    private static final double CLOSE_DISTANCE_SQUARED = CLOSE_DISTANCE * CLOSE_DISTANCE;

    private static final RenderType SHADOW = RenderType.create(
            "voidcore_aperture_shadow", DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.TRIANGLES, 1536,
            RenderType.CompositeState.builder()
                    .setShaderState(RenderStateShard.POSITION_COLOR_SHADER)
                    .setDepthTestState(RenderStateShard.LEQUAL_DEPTH_TEST)
                    .setWriteMaskState(RenderStateShard.COLOR_DEPTH_WRITE)
                    .createCompositeState(false));

    private static final RenderType RIM = RenderType.create(
            "voidcore_aperture_rim", DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.TRIANGLES, 1536,
            RenderType.CompositeState.builder()
                    .setShaderState(RenderStateShard.RENDERTYPE_LIGHTNING_SHADER)
                    .setTransparencyState(RenderStateShard.LIGHTNING_TRANSPARENCY)
                    .setDepthTestState(RenderStateShard.LEQUAL_DEPTH_TEST)
                    .setCullState(RenderStateShard.NO_CULL)
                    .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                    .createCompositeState(false));

    public VoidApertureRenderer(BlockEntityRendererProvider.Context context) {
    }

    @Override
    public boolean shouldRenderOffScreen(PowerCoreBlockEntity core) {
        // The core's chunk section can be outside the frustum while part of the aperture is in view.
        // NeoForge still tests the renderer's bounding box and the camera distance.
        return true;
    }

    @Override
    public AABB getRenderBoundingBox(PowerCoreBlockEntity core) {
        AABB block = new AABB(core.getBlockPos());
        return core.getVoidApertureOpenedAt() < 0
                ? block : block.inflate(VoidApertureGeometry.EFFECT_REACH - 0.5);
    }

    @Override
    public int getViewDistance() {
        return VIEW_DISTANCE;
    }

    @Override
    public boolean shouldRender(PowerCoreBlockEntity core, Vec3 cameraPosition) {
        if (core.getVoidApertureOpenedAt() < 0 || core.isRemoved()) {
            return false;
        }
        double squared = cameraPosition.distanceToSqr(Vec3.atCenterOf(core.getBlockPos()));
        return squared > CLOSE_DISTANCE_SQUARED && squared < VIEW_DISTANCE * VIEW_DISTANCE;
    }

    @Override
    public void render(PowerCoreBlockEntity core, float partialTick, PoseStack poses,
                       MultiBufferSource buffers, int packedLight, int packedOverlay) {
        long openedAt = core.getVoidApertureOpenedAt();
        var level = core.getLevel();
        if (openedAt < 0 || level == null) {
            return;
        }

        Vec3 camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        Vec3 offset = camera.subtract(Vec3.atCenterOf(core.getBlockPos()));
        double distanceSquared = offset.lengthSqr();
        if (distanceSquared <= CLOSE_DISTANCE_SQUARED || distanceSquared >= VIEW_DISTANCE * VIEW_DISTANCE) {
            return;
        }

        double ticks = (double) (level.getGameTime() - openedAt) + partialTick;
        float phase = (Long.hashCode(core.getBlockPos().asLong() * 0x9e3779b97f4a7c15L) & 1023) / 1024.0F;
        // 逐帧读取本地 CLIENT 开关：设置保存后从后续渲染帧立即生效，无需重建渲染器。
        boolean animation = VoidCoreClientConfig.voidApertureAnimation();
        var frame = VoidApertureGeometry.frameFor(animation, ticks, phase);
        if (frame.ignition() == 0) {
            return;
        }
        boolean near = distanceSquared <= DETAIL_DISTANCE_SQUARED;
        poses.pushPose();
        try {
            poses.translate(0.5, 0.5, 0.5);
            var pose = poses.last();
            if (frame.radius() > 0.01F) {
                VoidApertureGeometry.shadow(vertexWriter(buffers.getBuffer(SHADOW), pose), frame, near);
            }
            VoidApertureGeometry.rim(vertexWriter(buffers.getBuffer(RIM), pose), frame,
                    offset.x(), offset.y(), offset.z(), Math.sqrt(distanceSquared), near, animation);
        } finally {
            poses.popPose();
        }
    }

    private static VoidApertureGeometry.Vertex vertexWriter(VertexConsumer vertices, PoseStack.Pose pose) {
        return (x, y, z, color) -> vertices.addVertex(pose, x, y, z).setColor(color);
    }
}

