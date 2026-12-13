package dev.voidcore.wand;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.voidcore.VoidCore;
import dev.voidcore.logic.VoidSlashSweep;
import java.io.IOException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;

@EventBusSubscriber(modid = VoidCore.MODID, value = Dist.CLIENT)
public final class VoidSlashRenderer {
    private static ShaderInstance shader;

    private VoidSlashRenderer() {}

    @SubscribeEvent
    public static void register(RegisterShadersEvent event) throws IOException {
        event.registerShader(new ShaderInstance(event.getResourceProvider(), VoidCore.id("void_slash"),
                DefaultVertexFormat.POSITION_TEX_COLOR), loaded -> shader = loaded);
    }

    static void draw(RenderLevelStageEvent event, float partial, @Nullable VoidSlashPath preview, float opening) {
        if (shader == null) {
            return;
        }
        Vec3 camera = event.getCamera().getPosition();
        var vertices = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (VoidSlashPath wave : VoidSlashNetwork.CLIENT_WAVES) {
            emit(vertices, camera, wave, Math.max(0, wave.age - 1 + partial), 1);
        }
        if (preview != null) {
            emit(vertices, camera, preview, 0, opening);
        }
        var mesh = vertices.build();
        if (mesh == null) {
            return;
        }
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.depthMask(false);
        try {
            shader.setDefaultUniforms(VertexFormat.Mode.QUADS, event.getModelViewMatrix(),
                    event.getProjectionMatrix(), Minecraft.getInstance().getWindow());
            shader.safeGetUniform("Clock").set(((event.getRenderTick() & 65535) + partial) * .05F);
            shader.apply();
            BufferUploader.draw(mesh);
        } finally {
            shader.clear();
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
        }
    }

    private static void emit(BufferBuilder vertices, Vec3 camera, VoidSlashPath path, float age, float opening) {
        double front = VoidSlashSweep.front(age, path.stop);
        double remaining = VoidSlashSweep.duration(path.stop) - age;
        if (front <= .02 || remaining <= 0) {
            return;
        }
        Vec3 head = path.at(front - .012).subtract(camera);
        Vec3 normal = path.axis.cross(path.forward).normalize();
        float closing = (float) Math.max(0, 1 - remaining / VoidSlashSweep.TRAIL_TICKS);
        float strength = opening * (1 - closing);
        double rear = VoidSlashSweep.rear(age, path.stop);
        if (front > rear) {
            Vec3 tail = path.at(rear).subtract(camera);
            float oldest = (float) Math.min(1, age / VoidSlashSweep.TRAIL_TICKS);
            for (int side = -1; side <= 1; side += 2) {
                Vec3 nearEdge = head.add(normal.scale(side * (.03 + .18 * closing)));
                Vec3 farEdge = tail.add(normal.scale(side * (.03 + .18 * oldest)));
                edge(vertices, farEdge, path.axis, oldest, true, side, 1);
                edge(vertices, nearEdge, path.axis, closing, false, side, 1);
            }
        }
        Vec3 axis = path.axis.scale(.65 + .35 * strength);
        float opacity = strength * Mth.clamp((float) (head.length() - .12) * 2, 0F, 1F);
        edge(vertices, head.subtract(normal.scale(.34)), axis, -1, true, 0, opacity);
        edge(vertices, head.add(normal.scale(.34)), axis, 1, false, 0, opacity);
    }

    private static void edge(BufferBuilder vertices, Vec3 center, Vec3 axis, float across,
                             boolean reverse, int side, float opacity) {
        for (int index = 0; index < 2; index++) {
            int along = (index == 0) == reverse ? -1 : 1;
            Vec3 point = center.add(axis.scale(along));
            vertices.addVertex((float) point.x, (float) point.y, (float) point.z)
                    .setUv(along, across).setColor(side == 0 ? 0F : 1F, side > 0 ? 1F : 0F, 0F, opacity);
        }
    }
}
