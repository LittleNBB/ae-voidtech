package dev.voidcore.client;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.voidcore.VoidCore;
import dev.voidcore.logic.PortalPerspective;
import dev.voidcore.logic.VoidPortalRules;
import java.io.IOException;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

final class VoidPortalSurface {
    // Bounds include the wisps outside the aperture, in door-local block units.
    private static final float X = (float) VoidPortalRules.TRIGGER_HALF_WIDTH + 0.38F;
    private static final float Y = (float) VoidPortalRules.APERTURE_HEIGHT / 2 + 0.38F;
    private static final float Z = 0.36F;
    private static final int FACE_VOID = 0;
    private static final int FACE_VIEW = 1;
    private static final int MIST = 2;

    static ShaderInstance shader;
    final boolean front;
    final double distanceSquared;
    private final Matrix4f modelView;
    private final Vector3f sightline;

    static void registerShader(RegisterShadersEvent event) throws IOException {
        var id = ResourceLocation.fromNamespaceAndPath(VoidCore.MODID, "void_portal");
        event.registerShader(new ShaderInstance(event.getResourceProvider(), id, DefaultVertexFormat.POSITION),
                loaded -> shader = loaded);
    }

    static VoidPortalSurface visible(PortalPerspective.Door door, Camera camera, Matrix4f view, Frustum frustum) {
        double centerY = door.y() + VoidPortalRules.APERTURE_HEIGHT / 2;
        double[] forward = door.forward();
        double extentX = Math.abs(forward[1]) * X + Math.abs(forward[0]) * Z;
        double extentZ = Math.abs(forward[0]) * X + Math.abs(forward[1]) * Z;
        if (frustum != null && !frustum.isVisible(new AABB(door.x() - extentX, centerY - Y, door.z() - extentZ,
                door.x() + extentX, centerY + Y, door.z() + extentZ))) {
            return null;
        }
        return new VoidPortalSurface(door, camera, view, centerY, forward);
    }

    private VoidPortalSurface(PortalPerspective.Door door, Camera camera, Matrix4f view,
                              double centerY, double[] forward) {
        Vec3 eye = camera.getPosition();
        double dx = door.x() - eye.x;
        double dy = centerY - eye.y;
        double dz = door.z() - eye.z;
        distanceSquared = dx * dx + dy * dy + dz * dz;
        front = VoidPortalRules.isEntranceSide(new VoidPortalRules.Point(door.x(), door.y(), door.z()),
                door.yaw(), eye.x, eye.z);
        modelView = new Matrix4f(view).translate((float) dx, (float) dy, (float) dz)
                .rotateY((float) Math.toRadians(-door.yaw())).scale(-1, 1, 1);
        if (distanceSquared < 0.25) {
            Vector3f look = camera.getLookVector();
            dx = look.x;
            dy = look.y;
            dz = look.z;
        }
        sightline = new Vector3f((float) (-dx * forward[1] + dz * forward[0]), (float) dy,
                (float) (dx * forward[0] + dz * forward[1])).normalize();
    }

    void drawFace(Matrix4f projection, int texture) {
        prepare(projection, texture > 0 ? FACE_VIEW : FACE_VOID, 0);
        if (texture > 0) shader.setSampler("Sampler0", texture);
        shader.apply();
        BufferBuilder vertices = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
        slice(vertices, 2, 0);
        BufferUploader.draw(vertices.buildOrThrow());
    }

    void drawMist(Matrix4f projection) {
        // Slice perpendicular to the strongest viewing component so an edge-on view has the same density.
        int axis = sightline.maxComponent();
        float half = axis == 0 ? X : axis == 1 ? Y : Z;
        int count = (int) Math.ceil(2 * half / 0.05F);
        float step = 2 * half / count;
        float towardFarSide = Math.signum(sightline.get(axis));
        prepare(projection, MIST, step / Math.abs(sightline.get(axis)));
        shader.apply();
        BufferBuilder vertices = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
        for (int i = 0; i < count; i++) {
            slice(vertices, axis, towardFarSide * (half - (i + 0.5F) * step));
        }
        BufferUploader.draw(vertices.buildOrThrow());
    }

    private void prepare(Matrix4f projection, int pass, float step) {
        shader.setDefaultUniforms(VertexFormat.Mode.QUADS, modelView, projection, Minecraft.getInstance().getWindow());
        shader.safeGetUniform("Pass").set(pass);
        shader.safeGetUniform("StepLength").set(step);
        shader.safeGetUniform("Aperture").set((float) VoidPortalRules.TRIGGER_HALF_WIDTH,
                (float) VoidPortalRules.APERTURE_HEIGHT / 2);
    }

    private static void slice(BufferBuilder vertices, int axis, float p) {
        switch (axis) {
            case 0 -> {
                vertices.addVertex(p, -Y, -Z);
                vertices.addVertex(p, Y, -Z);
                vertices.addVertex(p, Y, Z);
                vertices.addVertex(p, -Y, Z);
            }
            case 1 -> {
                vertices.addVertex(-X, p, -Z);
                vertices.addVertex(X, p, -Z);
                vertices.addVertex(X, p, Z);
                vertices.addVertex(-X, p, Z);
            }
            default -> {
                vertices.addVertex(-X, -Y, p);
                vertices.addVertex(X, -Y, p);
                vertices.addVertex(X, Y, p);
                vertices.addVertex(-X, Y, p);
            }
        }
    }
}
