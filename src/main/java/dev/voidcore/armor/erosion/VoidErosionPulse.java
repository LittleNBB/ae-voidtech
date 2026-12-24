package dev.voidcore.armor.erosion;

import dev.voidcore.armor.VoidArmorItem;
import dev.voidcore.block.VoidSpaceBlock;
import dev.voidcore.compat.ae2.VoidArmorWirelessLink;
import dev.voidcore.logic.VoidErosionExposure;
import dev.voidcore.logic.VoidErosionFieldState;
import dev.voidcore.logic.VoidErosionRules;
import dev.voidcore.logic.VoidSphereGeometry;
import dev.voidcore.logic.VoidErosionRules.RestoreDecision;
import dev.voidcore.world.VoidTerrain;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class VoidErosionPulse {
    private static final TicketType<UUID> TERRAIN = TicketType.create("voidcore:erosion", UUID::compareTo);
    private final UUID owner;
    private final ResourceKey<Level> dimension;
    private final BlockPos center;
    private final VoidErosionFieldState state;
    private final Map<Integer, Vec3> contained = new HashMap<>();
    private final Map<Mob, Vec3> stasisAnchors = new IdentityHashMap<>();
    private final Set<ChunkPos> heldChunks = new HashSet<>();
    private final Set<BlockPos> pending = new HashSet<>();
    private boolean ownerDetached;
    private RetractCause retractCause = RetractCause.PLAYER;

    public enum RetractCause { PLAYER, OUT_OF_CRYSTAL, OWNER_GONE }

    public VoidErosionPulse(UUID owner, ResourceKey<Level> dimension, BlockPos center,
                            VoidSphereGeometry geometry, long gameTime) {
        this.owner = owner;
        this.dimension = dimension;
        this.center = center.immutable();
        this.state = new VoidErosionFieldState(geometry, gameTime);
    }

    public UUID owner() { return owner; }
    public ResourceKey<Level> dimension() { return dimension; }
    public BlockPos center() { return center; }
    public VoidErosionFieldState state() { return state; }
    public VoidErosionFieldState.Stage stage() { return state.stage(); }
    public int effectiveRadius() { return state.geometry().radius(); }
    public RetractCause retractCause() { return retractCause; }
    public boolean belongsTo(@Nullable UUID playerId) { return owner.equals(playerId); }
    public void detachOwner() { ownerDetached = true; }

    public boolean requestRetract(long gameTime, RetractCause cause) {
        if (!state.beginRetract(gameTime)) return false;
        retractCause = cause;
        contained.clear();
        // stasisAnchors intentionally remain until the field finishes (including RETRACTING).
        return true;
    }

    public void captureStasis(Mob mob) {
        if (state.finished() || mob == null || !mob.isAlive() || mob.isRemoved()) return;
        if (!withinRange(mob.blockPosition())) return;
        stasisAnchors.putIfAbsent(mob, mob.position());
    }

    public void captureLoaded(ServerLevel level) {
        Objects.requireNonNull(level, "level");
        AABB bounds = new AABB(center).inflate(state.geometry().parameterRadius());
        for (Entity entity : level.getEntities((Entity) null, bounds,
                e -> e instanceof Mob && e.isAlive() && !e.isRemoved())) {
            if (entity instanceof Mob mob) captureStasis(mob);
        }
    }

    public boolean holdsStasis(Mob mob) {
        return !state.finished() && mob != null && stasisAnchors.containsKey(mob);
    }

    /**
     * Checks the live passenger tree rooted at {@code entity} for an anchored live Mob in
     * {@code level}. This includes the entity itself and all carriers/ancestors queried as roots;
     * it reads the current passenger relation so dismounting the last anchored passenger
     * releases the vehicle naturally.
     */
    boolean holdsStasisInPassengerTree(@Nullable Entity entity, ServerLevel level) {
        if (state.finished() || entity == null) return false;
        Set<Entity> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        ArrayDeque<Entity> pending = new ArrayDeque<>();
        pending.add(entity);
        while (!pending.isEmpty()) {
            Entity current = pending.removeFirst();
            if (!visited.add(current)) continue;
            if (current instanceof Mob mob && mob.isAlive() && !mob.isRemoved()
                    && mob.level() == level && stasisAnchors.containsKey(mob)) {
                return true;
            }
            for (Entity passenger : current.getPassengers()) pending.addLast(passenger);
        }
        return false;
    }

    public void holdStasis(ServerLevel level) {
        if (state.finished() || stasisAnchors.isEmpty()) return;
        Iterator<Map.Entry<Mob, Vec3>> iterator = stasisAnchors.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Mob, Vec3> entry = iterator.next();
            Mob mob = entry.getKey();
            if (mob == null || !mob.isAlive() || mob.isRemoved()
                    || mob.level() != level || !mob.isAddedToLevel()) {
                iterator.remove();
                continue;
            }
            mob.setDeltaMovement(Vec3.ZERO);
            mob.hurtMarked = true;
            Set<Entity> visited = Collections.newSetFromMap(new IdentityHashMap<>());
            visited.add(mob);
            for (Entity vehicle = mob.getVehicle(); vehicle != null && visited.add(vehicle);
                    vehicle = vehicle.getVehicle()) {
                vehicle.setDeltaMovement(Vec3.ZERO);
                vehicle.hurtMarked = true;
            }
        }
    }

    public void clearStasis() {
        stasisAnchors.clear();
    }

    public void forgetStasis(Mob mob) {
        if (mob != null) stasisAnchors.remove(mob);
    }

    public boolean covers(BlockPos pos) {
        return VoidErosionExposure.covers(state.activeLayers(), pos.getX() - center.getX(),
                pos.getY() - center.getY(), pos.getZ() - center.getZ());
    }

    /** 完整保留球体的点范围：先 long 差与轴向排除，再复用几何严格边界。 */
    public boolean withinRange(BlockPos pos) {
        Objects.requireNonNull(pos, "pos");
        long dx = (long) pos.getX() - center.getX();
        long dy = (long) pos.getY() - center.getY();
        long dz = (long) pos.getZ() - center.getZ();
        return insideRange(dx, dy, dz);
    }

    /** 闭区间盒范围：取盒内距 center 最近的整数坐标，等价于盒内存在受保护格。 */
    public boolean withinRange(BlockPos minInclusive, BlockPos maxInclusive) {
        Objects.requireNonNull(minInclusive, "minInclusive");
        Objects.requireNonNull(maxInclusive, "maxInclusive");
        if (minInclusive.getX() > maxInclusive.getX()
                || minInclusive.getY() > maxInclusive.getY()
                || minInclusive.getZ() > maxInclusive.getZ()) {
            return false;
        }
        long dx = nearestOffset(center.getX(), minInclusive.getX(), maxInclusive.getX());
        long dy = nearestOffset(center.getY(), minInclusive.getY(), maxInclusive.getY());
        long dz = nearestOffset(center.getZ(), minInclusive.getZ(), maxInclusive.getZ());
        return insideRange(dx, dy, dz);
    }

    private boolean insideRange(long dx, long dy, long dz) {
        int parameterRadius = state.geometry().parameterRadius();
        if (Math.abs(dx) >= parameterRadius || Math.abs(dy) >= parameterRadius
                || Math.abs(dz) >= parameterRadius) {
            return false;
        }
        return state.geometry().inside((int) dx, (int) dy, (int) dz);
    }

    private static long nearestOffset(int center, int minInclusive, int maxInclusive) {
        long c = center;
        long min = minInclusive;
        long max = maxInclusive;
        if (c < min) return min - c;
        if (c > max) return c - max;
        return 0L;
    }

    public boolean convertedAt(BlockPos pos) {
        return state.convertedAt(pos.getX() - center.getX(), pos.getY() - center.getY(), pos.getZ() - center.getZ());
    }

    public boolean release(ServerLevel level, BlockPos pos) {
        int dx = pos.getX() - center.getX();
        int dy = pos.getY() - center.getY();
        int dz = pos.getZ() - center.getZ();
        if (!state.convertedAt(dx, dy, dz)) return false;
        boolean restored = switch (VoidErosionRules.wandAction(state.owns(dx, dy, dz), VoidSpaceBlock.isVoid(level.getBlockState(pos)))) {
            case RESTORE_FIELD -> VoidTerrain.restoreErosionForWand(level, pos) == RestoreDecision.DONE;
            case RESTORE_EXISTING -> VoidTerrain.restoreForWand(level, pos, false);
            case RELEASE_SURFACE -> true;
        };
        if (!restored) return false;
        return state.release(dx, dy, dz);
    }

    public boolean tick(ServerLevel level, long gameTime, @Nullable ServerPlayer player) {
        if (state.paying() && ownerDetached) {
            requestRetract(gameTime, RetractCause.OWNER_GONE);
        }
        if (state.needsPayment(gameTime)) {
            if (player != null && VoidArmorWirelessLink.consumeVoidCrystal(player)) state.markPaid(gameTime);
            else requestRetract(gameTime, RetractCause.OUT_OF_CRYSTAL);
        }
        if (state.retracting()) {
            retract(level);
            if (!state.tryFinishRetract()) return false;
            releaseChunks(level);
            return true;
        }
        if (state.stage() == VoidErosionFieldState.Stage.EXPANDING) {
            expand(level);
        }
        applyEffects(level);
        return state.finished();
    }

    private void expand(ServerLevel level) {
        VoidSphereGeometry sphere = state.geometry();
        int layer = state.currentExpandLayer();
        int start = state.expandStartIndex();
        int budget = state.expandBudget();
        state.advanceExpand(budget);
        for (int index = start; index < start + budget; index++) {
            int dx = sphere.offsetX(layer, index);
            int dy = sphere.offsetY(layer, index);
            int dz = sphere.offsetZ(layer, index);
            if (!state.convertedAt(dx, dy, dz)) continue;
            BlockPos pos = center.offset(dx, dy, dz);
            if (!VoidTerrain.erodeSolid(level, pos)) continue;
            state.markOwned(dx, dy, dz);
            ChunkPos chunk = new ChunkPos(pos);
            if (heldChunks.add(chunk)) level.getChunkSource().addRegionTicket(TERRAIN, chunk, 2, owner);
        }
    }

    private void retract(ServerLevel level) {
        VoidSphereGeometry sphere = state.geometry();
        int layer = state.currentRetractLayer();
        int start = state.retractStartIndex();
        int budget = state.retractBudget();
        for (int index = start; index > start - budget; index--) {
            int dx = sphere.offsetX(layer, index);
            int dy = sphere.offsetY(layer, index);
            int dz = sphere.offsetZ(layer, index);
            if (!state.owns(dx, dy, dz)) continue;
            BlockPos pos = center.offset(dx, dy, dz);
            if (!restore(level, pos)) pending.add(pos);
        }
        state.advanceRetract(budget);
        if (state.allRetractStepsDone() && !pending.isEmpty()) pending.removeIf(pos -> restore(level, pos));
    }

    private boolean restore(ServerLevel level, BlockPos pos) {
        int dx = pos.getX() - center.getX();
        int dy = pos.getY() - center.getY();
        int dz = pos.getZ() - center.getZ();
        if (!state.owns(dx, dy, dz)) return true;
        return state.recordRestore(dx, dy, dz, VoidTerrain.restoreErosionForRetract(level, pos));
    }

    public int close(ServerLevel level) {
        state.beginRetract(level.getGameTime());
        while (!state.allRetractStepsDone()) retract(level);
        pending.removeIf(pos -> restore(level, pos));
        releaseChunks(level);
        clearStasis();
        return state.ownedCount() + state.abandoned();
    }

    private void releaseChunks(ServerLevel level) {
        for (ChunkPos chunk : heldChunks) level.getChunkSource().removeRegionTicket(TERRAIN, chunk, 2, owner);
        heldChunks.clear();
    }

    private static boolean immune(Entity entity) {
        return entity instanceof Player player && VoidArmorItem.isFullSet(player);
    }

    public boolean blocksExit(Entity entity, @Nullable BlockPos target) {
        return VoidErosionRules.blocksExit(state.paying(), immune(entity), covers(entity.blockPosition()),
                target != null && covers(target));
    }

    private void applyEffects(ServerLevel level) {
        contained.entrySet().removeIf(entry -> {
            Entity entity = level.getEntity(entry.getKey());
            if (entity == null || !entity.isAlive() || immune(entity) || entity instanceof Mob
                    || holdsStasisInPassengerTree(entity, level)) return true;
            Vec3 previous = entry.getValue();
            if (entity.position().distanceToSqr(previous) > 0.0001D || !covers(entity.blockPosition())) {
                entity.teleportTo(previous.x, previous.y, previous.z);
            }
            return false;
        });
        int extent = state.activeLayers();
        if (extent == 0) return;
        AABB bounds = new AABB(center).inflate(extent - 1);
        for (Entity entity : level.getEntities((Entity) null, bounds, Entity::isAlive)) {
            if (!covers(entity.blockPosition()) || immune(entity)) continue;
            if (!(entity instanceof Mob) && !holdsStasisInPassengerTree(entity, level)) {
                contained.putIfAbsent(entity.getId(), entity.position());
            }
            VoidSpaceBlock.applyErosion(level, entity, VoidErosionRules.FIELD_DAMAGE);
        }
    }
}
