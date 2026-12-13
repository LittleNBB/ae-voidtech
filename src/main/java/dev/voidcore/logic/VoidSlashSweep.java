package dev.voidcore.logic;

public final class VoidSlashSweep {
    public static final double HALF_LENGTH = 1;
    public static final double REACH = 2;
    public static final int TRAIL_TICKS = 3;
    public static final int RANGE_PER_PLUGIN = 4;
    private static final double EPSILON = 1.0e-9;

    private final Vector forward;
    private final Vector axis;
    private final Vector[] normals;

    public record Vector(double x, double y, double z) {
        double dot(Vector other) {
            return x * other.x + y * other.y + z * other.z;
        }
    }

    public VoidSlashSweep(VoidSlashGesture.Aim aim) {
        double yaw = Math.toRadians(aim.yaw());
        double pitch = Math.toRadians(aim.pitch());
        double angle = Math.toRadians(aim.angle());
        double right = Math.cos(angle);
        double up = Math.sin(angle);
        forward = new Vector(-Math.sin(yaw) * Math.cos(pitch), -Math.sin(pitch), Math.cos(yaw) * Math.cos(pitch));
        axis = new Vector(-Math.cos(yaw) * right - Math.sin(yaw) * Math.sin(pitch) * up,
                Math.cos(pitch) * up, -Math.sin(yaw) * right + Math.cos(yaw) * Math.sin(pitch) * up);
        normals = new Vector[]{new Vector(1, 0, 0), new Vector(0, 1, 0), new Vector(0, 0, 1),
                new Vector(0, axis.z, -axis.y), new Vector(-axis.z, 0, axis.x), new Vector(axis.y, -axis.x, 0)};
    }

    public Vector forward() {
        return forward;
    }

    public Vector axis() {
        return axis;
    }

    public static double front(double age, double stop) {
        return Math.min(stop, REACH + age);
    }

    public static double rear(double age, double stop) {
        return front(Math.max(0, age - TRAIL_TICKS), stop);
    }

    public static double duration(double stop) {
        return Math.max(0, stop - REACH) + TRAIL_TICKS;
    }

    public double contact(double from, double to, double minX, double minY, double minZ,
                          double maxX, double maxY, double maxZ) {
        Vector center = new Vector((minX + maxX) * .5, (minY + maxY) * .5, (minZ + maxZ) * .5);
        for (Vector normal : normals) {
            double offset = center.dot(normal);
            double radius = HALF_LENGTH * Math.abs(axis.dot(normal)) + .5 * (
                    Math.abs(normal.x) * (maxX - minX) + Math.abs(normal.y) * (maxY - minY)
                            + Math.abs(normal.z) * (maxZ - minZ));
            double velocity = forward.dot(normal);
            if (Math.abs(velocity) < EPSILON) {
                if (Math.abs(offset) > radius + EPSILON) {
                    return Double.POSITIVE_INFINITY;
                }
                continue;
            }
            double entry = (offset - radius) / velocity;
            double exit = (offset + radius) / velocity;
            from = Math.max(from, Math.min(entry, exit));
            to = Math.min(to, Math.max(entry, exit));
            if (from > to + EPSILON) {
                return Double.POSITIVE_INFINITY;
            }
        }
        return from;
    }
}
