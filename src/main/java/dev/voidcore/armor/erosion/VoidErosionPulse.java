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
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Entity;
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
        return true;
    }

    public boolean covers(BlockPos pos) {
        return VoidErosionExposure.covers(state.activeLayers(), pos.getX() - center.getX(),
                pos.getY() - center.getY(), pos.getZ() - center.getZ());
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
            case RESTORE_FIELD -> VoidTerrain.restoreErosion(level, pos) == RestoreDecision.DONE;
            case RESTORE_EXISTING -> VoidTerrain.restore(level, pos, false);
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
        return state.recordRestore(dx, dy, dz, VoidTerrain.restoreErosion(level, pos));
    }

    public int close(ServerLevel level) {
        state.beginRetract(level.getGameTime());
        while (!state.allRetractStepsDone()) retract(level);
        pending.removeIf(pos -> restore(level, pos));
        releaseChunks(level);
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
            if (entity == null || !entity.isAlive() || immune(entity)) return true;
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
            contained.putIfAbsent(entity.getId(), entity.position());
            VoidSpaceBlock.applyErosion(level, entity, VoidErosionRules.FIELD_DAMAGE);
        }
    }
}
