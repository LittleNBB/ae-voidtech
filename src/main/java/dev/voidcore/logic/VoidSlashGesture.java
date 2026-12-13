package dev.voidcore.logic;

public final class VoidSlashGesture {
    public static final int HOLD_TICKS = 6;
    private static final int LOCK_TICKS = 2;
    private static final double STILL_DEGREES = 0.35;
    private static final double MIN_SWEEP_COS = Math.cos(Math.toRadians(5));

    private enum Phase { DRAWING, LOCKED, RETURNING, CENTERED, FINISHED }

    private final float startYaw;
    private final float startPitch;
    private float endYaw;
    private float endPitch;
    private double strokeDegrees;
    private int lastMotion;
    private Aim stroke;
    private Aim aim;
    private Phase phase = Phase.DRAWING;

    public VoidSlashGesture(float yaw, float pitch) {
        startYaw = endYaw = yaw;
        startPitch = endPitch = pitch;
    }

    public record Aim(float yaw, float pitch, float angle) {
        public boolean valid() {
            return Math.abs(yaw) <= 180 && Math.abs(pitch) <= 90 && Math.abs(angle) <= 180;
        }
    }

    public boolean isTap(int heldTicks) {
        return stroke == null && heldTicks < HOLD_TICKS;
    }

    public Aim aim() {
        return aim;
    }

    public void finish(float yaw, float pitch, int heldTicks) {
        update(yaw, pitch, heldTicks);
        phase = Phase.FINISHED;
    }

    public void update(float yaw, float pitch, int heldTicks) {
        if (phase == Phase.FINISHED) {
            return;
        }
        double sweepCosine = viewCosine(startYaw, startPitch, yaw, pitch);
        double sweep = degrees(sweepCosine);
        if (stroke != null) {
            double fromEnd = degrees(viewCosine(endYaw, endPitch, yaw, pitch));
            double remainingToCenter = (sweep - fromEnd) / 2;
            if (phase == Phase.CENTERED || remainingToCenter <= STILL_DEGREES) {
                phase = Phase.CENTERED;
                aim = new Aim(wrap(yaw), pitch, stroke.angle);
                return;
            }
            if (fromEnd < STILL_DEGREES) {
                if (heldTicks - lastMotion >= LOCK_TICKS) {
                    phase = Phase.LOCKED;
                }
                aim = stroke;
                return;
            }
            if (phase == Phase.DRAWING && sweep < strokeDegrees - STILL_DEGREES) {
                phase = Phase.RETURNING;
            }
            if (phase == Phase.RETURNING) {
                aim = stroke;
                return;
            }
            if (phase == Phase.LOCKED) {
                aim = sweep < strokeDegrees ? stroke : new Aim(wrap(stroke.yaw + wrap(yaw - endYaw)),
                        Math.clamp(stroke.pitch + pitch - endPitch, -90F, 90F), stroke.angle);
                return;
            }
        }
        if (sweepCosine > MIN_SWEEP_COS) {
            return;
        }
        endYaw = yaw;
        endPitch = pitch;
        lastMotion = heldTicks;
        strokeDegrees = sweep;
        double delta = Math.toRadians(wrap(yaw - startYaw));
        double first = Math.toRadians(startPitch);
        double last = Math.toRadians(pitch);
        double right = Math.cos(last) * Math.sin(delta);
        double down = Math.sin(last);
        double forward = Math.cos(last) * Math.cos(delta);
        double horizontal = Math.hypot(right, Math.cos(first) + forward);
        double midYaw = horizontal < 1.0e-8 ? delta / 2 : Math.atan2(right, Math.cos(first) + forward);
        double midPitch = sweepCosine < -0.99999999 ? (first + last) / 2
                : Math.atan2(Math.sin(first) + down, horizontal);
        double across = Math.cos(last) * Math.sin(delta - midYaw);
        double up = Math.sin(midPitch) * Math.cos(last) * Math.cos(delta - midYaw) - Math.cos(midPitch) * down;
        stroke = new Aim(wrap(startYaw + (float) Math.toDegrees(midYaw)), (float) Math.toDegrees(midPitch),
                (float) Math.toDegrees(Math.atan2(up, across)));
        aim = stroke;
    }

    private static double viewCosine(float firstYaw, float firstPitch, float secondYaw, float secondPitch) {
        double first = Math.toRadians(firstPitch);
        double second = Math.toRadians(secondPitch);
        return Math.sin(first) * Math.sin(second)
                + Math.cos(first) * Math.cos(second) * Math.cos(Math.toRadians(wrap(secondYaw - firstYaw)));
    }

    private static double degrees(double cosine) {
        return Math.toDegrees(Math.acos(Math.clamp(cosine, -1, 1)));
    }

    private static float wrap(float angle) {
        return (float) Math.IEEEremainder(angle, 360);
    }
}
