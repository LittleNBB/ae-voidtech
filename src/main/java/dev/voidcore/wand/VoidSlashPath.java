package dev.voidcore.wand;

import dev.voidcore.logic.VoidSlashGesture.Aim;
import dev.voidcore.logic.VoidSlashSweep;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

final class VoidSlashPath {
    final Vec3 origin;
    final Vec3 forward;
    final Vec3 axis;
    private final VoidSlashSweep sweep;
    double stop;
    int age;

    VoidSlashPath(Vec3 origin, Aim aim, double stop) {
        this.origin = origin;
        this.stop = stop;
        sweep = new VoidSlashSweep(aim);
        forward = vector(sweep.forward());
        axis = vector(sweep.axis()).scale(VoidSlashSweep.HALF_LENGTH);
    }

    private static Vec3 vector(VoidSlashSweep.Vector vector) {
        return new Vec3(vector.x(), vector.y(), vector.z());
    }

    Vec3 at(double distance) {
        return origin.add(forward.scale(distance));
    }

    AABB bounds(double from, double to) {
        return new AABB(at(from), at(to)).inflate(Math.abs(axis.x), Math.abs(axis.y), Math.abs(axis.z)).inflate(1e-6);
    }

    double contact(AABB box, double from, double to) {
        return sweep.contact(from, to, box.minX - origin.x, box.minY - origin.y, box.minZ - origin.z,
                box.maxX - origin.x, box.maxY - origin.y, box.maxZ - origin.z);
    }

    void clip(Level level, double from, double to) {
        if (from >= to) {
            return;
        }
        AABB area = bounds(from, to);
        BlockPos first = BlockPos.containing(area.minX, area.minY, area.minZ);
        BlockPos last = BlockPos.containing(area.maxX, area.maxY, area.maxZ);
        if (!level.isInWorldBounds(first) || !level.isInWorldBounds(last)
                || !level.getWorldBorder().isWithinBounds(area) || !level.hasChunksAt(first, last)) {
            stop = from;
            return;
        }
        for (var shape : level.getBlockCollisions(null, area)) {
            for (AABB box : shape.toAabbs()) {
                stop = Math.min(stop, contact(box, from, to));
            }
        }
    }

    boolean finished() {
        return age >= VoidSlashSweep.duration(stop);
    }

    void advance(Level level) {
        double front = VoidSlashSweep.front(age, stop);
        age++;
        clip(level, front, VoidSlashSweep.front(age, stop));
    }
}
