package dev.voidcore.logic;

public final class VoidSlashGesture {
    public static final int HOLD_TICKS = 6;
    private static final int LOCK_TICKS = 2;
    private static final double MIN_SWEEP_COS = Math.cos(Math.toRadians(5));

    private final float startYaw;
    private final float startPitch;
    private float endYaw;
    private float endPitch;
    private int lastMotion;
    private Aim stroke;
    private Aim aim;
    private boolean locked;
    private boolean finished;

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
        finished = true;
    }

    public void update(float yaw, float pitch, int heldTicks) {
        if (finished) {
            return;
        }
        if (locked) {
            aim = new Aim(wrap(stroke.yaw + wrap(yaw - endYaw)),
                    Math.clamp(stroke.pitch + pitch - endPitch, -90F, 90F), stroke.angle);
            return;
        }
        if (stroke != null && Math.hypot(wrap(yaw - endYaw), pitch - endPitch) < 0.35) {
            locked = heldTicks - lastMotion >= LOCK_TICKS;
            return;
        }
        endYaw = yaw;
        endPitch = pitch;
        lastMotion = heldTicks;
        double delta = Math.toRadians(wrap(yaw - startYaw));
        double first = Math.toRadians(startPitch);
        double last = Math.toRadians(pitch);
        double right = Math.cos(last) * Math.sin(delta);
        double down = Math.sin(last);
        double forward = Math.cos(last) * Math.cos(delta);
        double cosine = Math.cos(first) * forward + Math.sin(first) * down;
        if (cosine > MIN_SWEEP_COS) {
            return;
        }
        double horizontal = Math.hypot(right, Math.cos(first) + forward);
        double midYaw = horizontal < 1.0e-8 ? delta / 2 : Math.atan2(right, Math.cos(first) + forward);
        double midPitch = cosine < -0.99999999 ? (first + last) / 2
                : Math.atan2(Math.sin(first) + down, horizontal);
        double across = Math.cos(last) * Math.sin(delta - midYaw);
        double up = Math.sin(midPitch) * Math.cos(last) * Math.cos(delta - midYaw) - Math.cos(midPitch) * down;
        stroke = new Aim(wrap(startYaw + (float) Math.toDegrees(midYaw)), (float) Math.toDegrees(midPitch),
                (float) Math.toDegrees(Math.atan2(up, across)));
        aim = stroke;
    }

    private static float wrap(float angle) {
        return (float) Math.IEEEremainder(angle, 360);
    }
}
