package dev.voidcore.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.renderer.LightTexture;
import org.joml.Vector3f;

final class VoidArmorShell {
    enum Finish {
        LINING(0), RIB(1), INK(2), SLATE(3), SILVER(4), IVORY(5), GOLD(6), LIGHT(7),
        VENT(8), CERAMIC(9), RAIL(10), SOCKET(11), INLAY(12), TREAD(13), MIST(0, 0), DEPTH(0, 192);

        final int left, top;

        Finish(int column) {
            this(column * 16, 384);
        }

        Finish(int left, int top) {
            this.left = left;
            this.top = top;
        }

        boolean flowing() {
            return this == MIST || this == DEPTH;
        }
    }

    private enum Plane { FRONT, BACK, SIDE }
    private record Corner(Vector3f position, float texU, float texV) {}
    private record Face(Corner[] corners, Vector3f normal, Finish finish) {}

    private static final int ATLAS = 512, TILE = 32, COLUMNS = 16, FRAMES = 96;
    private final List<Face> faces = new ArrayList<>();
    private final int side;
    private final float centerY;
    private boolean paired;

    VoidArmorShell(int side, float centerY) {
        this.side = side;
        this.centerY = centerY;
    }

    void beginPairs() {
        paired = true;
    }

    void box(Finish finish, float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
        front(finish, finish, -minZ, maxZ - minZ, minX, minY, maxX, minY, maxX, maxY, minX, maxY);
    }

    void front(Finish face, Finish edge, float reach, float thickness, float... outline) {
        plate(Plane.FRONT, face, edge, reach, thickness, outline);
    }

    void back(Finish face, Finish edge, float reach, float thickness, float... outline) {
        plate(Plane.BACK, face, edge, reach, thickness, outline);
    }

    void side(Finish face, Finish edge, float reach, float thickness, float... outline) {
        plate(Plane.SIDE, face, edge, reach, thickness, outline);
    }

    private void plate(Plane plane, Finish face, Finish edge, float reach, float thickness, float[] outline) {
        extrude(plane, face, edge, reach, thickness, outline, side);
        if (paired) {
            extrude(plane, face, edge, reach, thickness, outline, -side);
        }
    }

    private void extrude(Plane plane, Finish face, Finish edge, float reach, float thickness, float[] outline, int sign) {
        int count = outline.length / 2;
        Vector3f[] outer = new Vector3f[count];
        Vector3f[] inner = new Vector3f[count];
        Vector3f center = new Vector3f();
        for (int index = 0; index < count; index++) {
            float across = outline[index * 2], down = outline[index * 2 + 1];
            outer[index] = point(plane, sign, across, down, reach);
            inner[index] = point(plane, sign, across, down, reach - thickness);
            center.add(outer[index]).add(inner[index]);
        }
        center.div(count * 2);
        cap(face, center, outer, outline);
        cap(edge, center, inner, outline);
        float depth = texels(thickness);
        for (int index = 0; index < count; index++) {
            int next = (index + 1) % count;
            float length = texels(outer[index].distance(outer[next]));
            quad(edge, center, corner(edge, outer[index], 0, 0), corner(edge, outer[next], length, 0),
                    corner(edge, inner[next], length, depth), corner(edge, inner[index], 0, depth));
        }
    }

    private static Vector3f point(Plane plane, int sign, float across, float down, float reach) {
        return switch (plane) {
            case FRONT -> new Vector3f(sign * across, down, -reach);
            case BACK -> new Vector3f(sign * across, down, reach);
            case SIDE -> new Vector3f(sign * reach, down, across);
        };
    }

    private void cap(Finish finish, Vector3f center, Vector3f[] points, float[] outline) {
        float left = outline[0], right = left, top = outline[1], bottom = top;
        for (int index = 2; index < outline.length; index += 2) {
            left = Math.min(left, outline[index]);
            right = Math.max(right, outline[index]);
            top = Math.min(top, outline[index + 1]);
            bottom = Math.max(bottom, outline[index + 1]);
        }
        float scaleU = texels(right - left) / (right - left);
        float scaleV = texels(bottom - top) / (bottom - top);
        Corner[] corners = new Corner[points.length];
        for (int index = 0; index < points.length; index++) {
            corners[index] = corner(finish, points[index], (outline[index * 2] - left) * scaleU,
                    (outline[index * 2 + 1] - top) * scaleV);
        }
        for (int index = 1; index < points.length - 1; index += 2) {
            quad(finish, center, corners[0], corners[index], corners[index + 1],
                    corners[Math.min(index + 2, points.length - 1)]);
        }
    }

    private static float texels(float length) {
        return Math.max(1, Math.round(length)) - .02F;
    }

    private Corner corner(Finish finish, Vector3f point, float across, float down) {
        float texU = finish.left + .01F + across;
        float texV = finish.top + .01F + down;
        if (finish.flowing()) {
            texU = 16 + point.x + point.z;
            texV = finish.top + 16 + point.y - centerY;
        }
        return new Corner(new Vector3f(point).div(16), texU / ATLAS, texV / ATLAS);
    }

    private void quad(Finish finish, Vector3f center, Corner first, Corner second, Corner third, Corner fourth) {
        Vector3f normal = new Vector3f(second.position).sub(first.position)
                .cross(new Vector3f(fourth.position).sub(first.position)).normalize();
        if (normal.dot(new Vector3f(first.position).mul(16).sub(center)) < 0) {
            normal.negate();
            Corner swap = second;
            second = fourth;
            fourth = swap;
        }
        faces.add(new Face(new Corner[]{first, second, third, fourth}, normal, finish));
    }

    void render(PoseStack.Pose pose, VertexConsumer out, int light, int overlay, int color, double time) {
        int frame = Math.floorMod((long) Math.floor(time * 6), FRAMES);
        float offsetU = (float) (frame % COLUMNS * TILE) / ATLAS;
        float offsetV = (float) (frame / COLUMNS * TILE) / ATLAS;
        Vector3f point = new Vector3f(), normal = new Vector3f();
        for (Face face : faces) {
            pose.transformNormal(face.normal, normal);
            int brightness = face.finish == Finish.LIGHT ? LightTexture.FULL_BRIGHT : light;
            boolean moving = face.finish.flowing();
            for (Corner corner : face.corners) {
                pose.pose().transformPosition(corner.position, point);
                out.addVertex(point.x, point.y, point.z, color, corner.texU + (moving ? offsetU : 0),
                        corner.texV + (moving ? offsetV : 0), overlay, brightness, normal.x, normal.y, normal.z);
            }
        }
    }
}
