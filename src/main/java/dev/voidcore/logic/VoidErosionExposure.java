package dev.voidcore.logic;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class VoidErosionExposure {
    public enum Kind { SKIP, STANDABLE, PROJECT }

    private VoidErosionExposure() {
    }

    public static boolean covers(int layers, int dx, int dy, int dz) {
        return dx > -layers && dx < layers && dy > -layers && dy < layers && dz > -layers && dz < layers
                && dx * dx + dy * dy + dz * dz < layers * layers;
    }

    public static float progress(float layers, int radius) {
        float fraction = Math.clamp(layers / (radius + 1), 0.0F, 1.0F);
        return fraction * fraction * (3.0F - 2.0F * fraction);
    }

    public static float fogEnd(float strength, int radius) {
        return 1.5F + (radius * 1.6F - 1.5F) / Math.max(strength, 0.001F);
    }

    public static float textureU(int side, int blockX, int blockZ, float localX, float localZ) {
        return switch (side) {
            case 2 -> ((-blockX - 1 & 3) + 1 - localX) / 4;
            case 4 -> ((blockZ & 3) + localZ) / 4;
            case 5 -> ((-blockZ - 1 & 3) + 1 - localZ) / 4;
            default -> ((blockX & 3) + localX) / 4;
        };
    }

    public static float textureV(int side, int blockY, int blockZ, float localY, float localZ) {
        return switch (side) {
            case 0 -> ((-blockZ - 1 & 3) + 1 - localZ) / 4;
            case 1 -> ((blockZ & 3) + localZ) / 4;
            default -> ((-blockY - 1 & 3) + 1 - localY) / 4;
        };
    }

    public static boolean sectionChanged(int dx, int dy, int dz, int before, int after) {
        if (before == after) return false;
        int nearX = Math.clamp(0, dx, dx + 15);
        int nearY = Math.clamp(0, dy, dy + 15);
        int nearZ = Math.clamp(0, dz, dz + 15);
        int farX = Math.max(Math.abs(dx), Math.abs(dx + 15));
        int farY = Math.max(Math.abs(dy), Math.abs(dy + 15));
        int farZ = Math.max(Math.abs(dz), Math.abs(dz + 15));
        return covers(Math.max(before, after), nearX, nearY, nearZ)
                && !covers(Math.min(before, after), farX, farY, farZ);
    }

    public record Face(int dx, int dy, int dz, int side) {}

    public static int shellFloor(int layers, int radius) {
        return layers == 0 ? radius + 1 : radius - 2 * (layers - 1);
    }

    public static List<Face> shell(VoidSphereGeometry sphere) {
        List<Face> faces = new ArrayList<>();
        int layer = sphere.radius();
        for (int index = 0; index < sphere.layerSize(layer); index++) {
            int dx = sphere.offsetX(layer, index);
            int dy = sphere.offsetY(layer, index);
            int dz = sphere.offsetZ(layer, index);
            if (!sphere.inside(dx, dy - 1, dz)) faces.add(new Face(dx, dy, dz, 0));
            if (!sphere.inside(dx, dy + 1, dz)) faces.add(new Face(dx, dy, dz, 1));
            if (!sphere.inside(dx, dy, dz - 1)) faces.add(new Face(dx, dy, dz, 2));
            if (!sphere.inside(dx, dy, dz + 1)) faces.add(new Face(dx, dy, dz, 3));
            if (!sphere.inside(dx - 1, dy, dz)) faces.add(new Face(dx, dy, dz, 4));
            if (!sphere.inside(dx + 1, dy, dz)) faces.add(new Face(dx, dy, dz, 5));
        }
        faces.sort(Comparator.comparingInt(Face::dy).reversed());
        return faces;
    }

    public static Kind classify(boolean eligible, boolean fullCube, boolean preserveState) {
        if (!eligible) return Kind.SKIP;
        return fullCube && !preserveState ? Kind.STANDABLE : Kind.PROJECT;
    }
}
