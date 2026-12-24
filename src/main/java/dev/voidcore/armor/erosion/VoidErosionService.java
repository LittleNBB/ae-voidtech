package dev.voidcore.armor.erosion;

import dev.voidcore.VoidCore;
import dev.voidcore.armor.VoidArmorItem;
import dev.voidcore.armor.VoidArmorModule;
import dev.voidcore.armor.net.VoidErosionFieldStatePayload;
import dev.voidcore.block.VoidSpaceBlock;
import dev.voidcore.compat.ae2.VoidArmorWirelessLink;
import dev.voidcore.logic.VoidErosionFieldState;
import dev.voidcore.logic.VoidErosionRules;
import dev.voidcore.logic.VoidSphereGeometry;
import dev.voidcore.world.VoidTerrain;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.SnowyDirtBlock;
import net.minecraft.world.level.block.SoulFireBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.fluids.FluidInteractionRegistry;
import net.neoforged.neoforge.network.PacketDistributor;

public final class VoidErosionService {
    private static final int MAX_ACTIVE = 8;
    private static final List<VoidErosionPulse> ACTIVE = new ArrayList<>();
    private static final Set<NaturalRecheckKey> PENDING_NATURAL_RECHECKS = new LinkedHashSet<>();
    private static final Map<Entity, ServerLevel> STASIS_JOIN_CANDIDATES = new IdentityHashMap<>();
    private static final Map<Entity, EntityPositionTrial> ENTITY_POSITION_TRIALS = new IdentityHashMap<>();

    private enum NaturalRecheckReason { SHAPE, FLUID_REACTION }

    private record NaturalRecheckKey(ResourceKey<Level> dimension, BlockPos pos, NaturalRecheckReason reason) {
        private NaturalRecheckKey {
            pos = pos.immutable();
        }
    }

    private static final class EntityPositionTrial {
        final ServerLevel level;
        int depth;

        EntityPositionTrial(ServerLevel level) {
            this.level = level;
            this.depth = 1;
        }
    }

    private VoidErosionService() {}

    public static boolean requestPulse(ServerPlayer player) {
        if (player == null || !player.isAlive() || player.isSpectator()) return false;
        ServerLevel level = player.serverLevel();
        VoidErosionPulse existing = findFor(player.getUUID());
        if (existing != null) {
            if (existing.requestRetract(level.getGameTime(), VoidErosionPulse.RetractCause.PLAYER)) {
                level.playSound(null, existing.center(), SoundEvents.BEACON_DEACTIVATE, SoundSource.PLAYERS, 0.7F, 0.8F);
                message(player, "retracting");
            } else {
                message(player, "retract_ignored");
            }
            return false;
        }
        if (!VoidArmorItem.isModuleActive(player, VoidArmorModule.EROSION)) {
            message(player, "unavailable");
            return false;
        }
        if (ACTIVE.stream().filter(pulse -> pulse.state().paying()).count() >= MAX_ACTIVE) {
            message(player, "busy");
            return false;
        }
        BlockPos center = player.blockPosition();
        VoidSphereGeometry geometry = VoidSphereGeometry.ofLevel(VoidArmorItem.moduleCount(player, VoidArmorModule.EROSION));
        for (VoidErosionPulse other : ACTIVE) {
            if (!other.dimension().equals(level.dimension())) continue;
            BlockPos offset = center.subtract(other.center());
            if (VoidErosionRules.spheresOverlap(offset.getX(), offset.getY(), offset.getZ(),
                    geometry.radius(), other.effectiveRadius())) {
                message(player, "overlap");
                return false;
            }
        }
        if (!VoidArmorWirelessLink.consumeVoidCrystal(player)) {
            message(player, "need_crystal");
            return false;
        }
        VoidErosionPulse pulse = new VoidErosionPulse(player.getUUID(), level.dimension(), center, geometry, level.getGameTime());
        pulse.state().markPaid(level.getGameTime());
        ACTIVE.add(pulse);
        pulse.captureLoaded(level);
        level.playSound(null, center, SoundEvents.ENDER_DRAGON_GROWL, SoundSource.PLAYERS, 0.6F, 0.5F);
        message(player, "start");
        return true;
    }

    private static void message(ServerPlayer player, String key) {
        player.displayClientMessage(Component.translatable("voidcore.msg.armor.erosion." + key), true);
    }

    public static void tickAll(MinecraftServer server) {
        processStasisJoinCandidates(server);
        Iterator<VoidErosionPulse> iterator = ACTIVE.iterator();
        while (iterator.hasNext()) {
            VoidErosionPulse pulse = iterator.next();
            ServerLevel level = server.getLevel(pulse.dimension());
            if (level == null) {
                pulse.clearStasis();
                iterator.remove();
                continue;
            }
            ServerPlayer owner = server.getPlayerList().getPlayer(pulse.owner());
            if (owner == null || !owner.isAlive() || owner.serverLevel() != level
                    || !VoidArmorItem.isModuleActive(owner, VoidArmorModule.EROSION)) {
                pulse.detachOwner();
            }
            VoidErosionFieldState.Stage before = pulse.stage();
            int layers = pulse.state().activeLayers();
            boolean done = pulse.tick(level, level.getGameTime(), owner);
            if (done || layers != pulse.state().activeLayers() || before != pulse.stage()) {
                broadcast(level, pulse);
            }
            if (done) {
                pulse.clearStasis();
                iterator.remove();
                if (pulse.state().abandoned() > 0) {
                    VoidCore.LOGGER.warn("侵蚀领域 {} {} 收回时有 {} 格已变化或快照无效，保留现状",
                            pulse.dimension(), pulse.center(), pulse.state().abandoned());
                }
                level.playSound(null, pulse.center(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 1.0F, 0.5F);
            } else {
                pulse.holdStasis(level);
                if (before != pulse.stage()) {
                    if (pulse.stage() == VoidErosionFieldState.Stage.MAINTAINING) {
                        level.playSound(null, pulse.center(), SoundEvents.END_PORTAL_SPAWN, SoundSource.PLAYERS, 0.5F, 1.4F);
                        if (owner != null) message(owner, "maintaining");
                    } else if (owner != null && pulse.state().retracting()) {
                        message(owner, pulse.retractCause() == VoidErosionPulse.RetractCause.OUT_OF_CRYSTAL
                                ? "out_of_crystal" : "owner_gone");
                    }
                }
            }
        }
        processNaturalRechecks(server);
    }

    private static void broadcast(ServerLevel level, VoidErosionPulse pulse) {
        PacketDistributor.sendToPlayersInDimension(level, VoidErosionFieldStatePayload.of(pulse));
    }

    public static void sync(ServerPlayer player) {
        PacketDistributor.sendToPlayer(player, VoidErosionFieldStatePayload.clear(player.serverLevel()));
        for (VoidErosionPulse pulse : ACTIVE) {
            if (pulse.dimension().equals(player.level().dimension()) && pulse.state().activeLayers() > 0) {
                PacketDistributor.sendToPlayer(player, VoidErosionFieldStatePayload.of(pulse));
            }
        }
    }

    @Nullable
    private static VoidErosionPulse findFor(UUID playerId) {
        for (VoidErosionPulse pulse : ACTIVE) {
            if (pulse.belongsTo(playerId)) return pulse;
        }
        return null;
    }

    public static void cancelFor(UUID playerId) {
        VoidErosionPulse pulse = findFor(playerId);
        if (pulse != null) pulse.detachOwner();
    }

    /**
     * 完整球放置限制点查询：同维度且未结束的活动领域命中即阻止。
     * 读取内存领域状态，零区块加载；覆盖尚未侵蚀、已释放及收回外层。
     */
    public static boolean blocksPlacement(ServerLevel level, BlockPos pos) {
        return blocksPlacement(level.dimension(), pos);
    }

    /** 闭区间盒查询：任一活动球包含盒内最近整数点即命中。 */
    public static boolean blocksPlacement(ServerLevel level, BlockPos minInclusive, BlockPos maxInclusive) {
        return blocksPlacement(level.dimension(), minInclusive, maxInclusive);
    }

    static boolean blocksPlacement(ResourceKey<Level> dimension, BlockPos pos) {
        for (VoidErosionPulse pulse : ACTIVE) {
            if (!pulse.dimension().equals(dimension) || pulse.state().finished()) continue;
            if (pulse.withinRange(pos)) return true;
        }
        return false;
    }

    static boolean blocksPlacement(ResourceKey<Level> dimension, BlockPos minInclusive, BlockPos maxInclusive) {
        if (minInclusive.getX() > maxInclusive.getX()
                || minInclusive.getY() > maxInclusive.getY()
                || minInclusive.getZ() > maxInclusive.getZ()) {
            return false;
        }
        for (VoidErosionPulse pulse : ACTIVE) {
            if (!pulse.dimension().equals(dimension) || pulse.state().finished()) continue;
            if (pulse.withinRange(minInclusive, maxInclusive)) return true;
        }
        return false;
    }

    public static void noteShapeRecheck(ServerLevel level, BlockPos pos) {
        enqueueNaturalRecheck(level, pos, NaturalRecheckReason.SHAPE);
    }

    public static void noteFluidReactionRecheck(ServerLevel level, BlockPos pos) {
        enqueueNaturalRecheck(level, pos, NaturalRecheckReason.FLUID_REACTION);
    }

    private static void enqueueNaturalRecheck(ServerLevel level, BlockPos pos, NaturalRecheckReason reason) {
        if (level == null || pos == null) return;
        PENDING_NATURAL_RECHECKS.add(new NaturalRecheckKey(level.dimension(), pos, reason));
    }

    private static void processNaturalRechecks(MinecraftServer server) {
        if (PENDING_NATURAL_RECHECKS.isEmpty()) return;
        List<NaturalRecheckKey> snapshot = new ArrayList<>(PENDING_NATURAL_RECHECKS);
        for (NaturalRecheckKey key : snapshot) {
            ServerLevel level = server.getLevel(key.dimension());
            if (level == null) {
                PENDING_NATURAL_RECHECKS.remove(key);
                VoidCore.LOGGER.debug("自然复核丢弃缺失维度 {} {} {}", key.reason(),
                        key.dimension().location(), key.pos());
                continue;
            }
            if (blocksPlacement(level, key.pos())) continue;
            if (!PENDING_NATURAL_RECHECKS.remove(key)) continue;
            processNaturalRecheck(level, key.pos(), key.reason());
        }
    }

    private static void processNaturalRecheck(ServerLevel level, BlockPos pos, NaturalRecheckReason reason) {
        var chunkSource = level.getChunkSource();
        LevelChunk chunk = chunkSource.getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) {
            VoidCore.LOGGER.debug("自然复核丢弃未加载位置 {} {} {}", reason,
                    level.dimension().location(), pos);
            return;
        }
        for (Direction direction : Direction.values()) {
            BlockPos neighbor = pos.relative(direction);
            if (chunkSource.getChunkNow(neighbor.getX() >> 4, neighbor.getZ() >> 4) == null) {
                VoidCore.LOGGER.debug("自然复核丢弃未加载邻块位置 {} {} {}", reason,
                        level.dimension().location(), pos);
                return;
            }
        }
        BlockState current = chunk.getBlockState(pos);
        if (reason == NaturalRecheckReason.SHAPE) {
            if (!isShapeRecheckBlock(current.getBlock())) return;
            BlockState updated = Block.updateFromNeighbourShapes(current, level, pos);
            if (!updated.equals(current)) {
                Block.updateOrDestroy(current, updated, level, pos, 3);
            }
            return;
        }
        if (!(current.getBlock() instanceof LiquidBlock) || current.getFluidState().isEmpty()) return;
        FluidInteractionRegistry.canInteract(level, pos);
    }

    private static boolean isShapeRecheckBlock(Block block) {
        return block instanceof SnowLayerBlock || block instanceof VineBlock
                || block instanceof SoulFireBlock || block instanceof SnowyDirtBlock;
    }

    public static boolean affects(ServerLevel level, BlockPos pos) {
        for (VoidErosionPulse pulse : ACTIVE) {
            if (pulse.dimension().equals(level.dimension()) && pulse.state().paying() && pulse.covers(pos)) return true;
        }
        return false;
    }

    public static boolean suppressesEffect(ServerLevel level, BlockPos pos) {
        for (VoidErosionPulse pulse : ACTIVE) {
            boolean sameDimension = pulse.dimension().equals(level.dimension());
            if (!pulse.covers(pos)) continue;
            BlockPos relative = pos.subtract(pulse.center());
            boolean owned = pulse.state().owns(relative.getX(), relative.getY(), relative.getZ());
            if (VoidErosionRules.suppressEffect(pulse.state().retracting(), sameDimension, owned)) return true;
        }
        return false;
    }

    static boolean owns(ServerLevel level, BlockPos pos) {
        for (VoidErosionPulse pulse : ACTIVE) {
            if (!pulse.dimension().equals(level.dimension())) continue;
            BlockPos relative = pos.subtract(pulse.center());
            if (pulse.state().owns(relative.getX(), relative.getY(), relative.getZ())) return true;
        }
        return false;
    }

    public static boolean blocksExit(Entity entity, @Nullable BlockPos target) {
        if (!(entity.level() instanceof ServerLevel level) || !entity.isAlive()) return false;
        for (VoidErosionPulse pulse : ACTIVE) {
            if (pulse.dimension().equals(level.dimension()) && pulse.blocksExit(entity, target)) return true;
        }
        return false;
    }

    public static boolean guardEntityPosition(Entity entity, double x, double y, double z) {
        if (entity == null || entity instanceof Player) return true;
        if (!(entity.level() instanceof ServerLevel level)) return true;
        if (ACTIVE.isEmpty() || !hasActiveField(level.dimension())) return true;
        if (!isEligibleForStasisCarrier(entity, level)) return true;
        if (isLockedByAnchors(entity, level)) return false;
        if (isTrialActive(entity, level)) return true;
        return !isLockedOrInside(entity, level);
    }

    public static boolean guardEntityTeleport(Entity entity, ServerLevel targetLevel, double x, double y, double z) {
        if (entity == null || entity instanceof Player || targetLevel == null) return true;
        if (!(entity.level() instanceof ServerLevel source)) return true;
        if (ACTIVE.isEmpty() || (!hasActiveField(source.dimension())
                && !hasActiveField(targetLevel.dimension()))) {
            return true;
        }
        if (!isEligibleForStasisCarrier(entity, source)) return true;
        if (isLockedByAnchors(entity, source)) return false;
        if (source.dimension().equals(targetLevel.dimension()) && isTrialActive(entity, source)) {
            return true;
        }
        return !isLockedOrInside(entity, source);
    }

    public static void captureStasisOnJoin(ServerLevel level, Entity entity) {
        if (level == null || !(entity instanceof Mob mob) || !mob.isAlive() || mob.isRemoved()) return;
        if (!hasActiveField(level.dimension())) return;
        STASIS_JOIN_CANDIDATES.put(mob, level);
    }

    private static void processStasisJoinCandidates(MinecraftServer server) {
        if (STASIS_JOIN_CANDIDATES.isEmpty()) return;
        List<Entity> candidates = new ArrayList<>(STASIS_JOIN_CANDIDATES.keySet());
        for (Entity entity : candidates) {
            ServerLevel expected = STASIS_JOIN_CANDIDATES.remove(entity);
            if (expected == null || !(entity instanceof Mob mob)) continue;
            ServerLevel current = server.getLevel(expected.dimension());
            if (current != expected || mob.level() != expected) continue;
            if (!mob.isAddedToLevel() || !mob.isAlive() || mob.isRemoved()) continue;
            if (expected.getEntity(mob.getUUID()) != mob) continue;
            captureStasisInActiveFields(expected, mob);
        }
    }

    public static void forgetStasis(ServerLevel level, Entity entity) {
        if (entity == null) return;
        STASIS_JOIN_CANDIDATES.remove(entity);
        ENTITY_POSITION_TRIALS.remove(entity);
        if (level == null || !(entity instanceof Mob mob)) return;
        for (VoidErosionPulse pulse : ACTIVE) {
            if (pulse.dimension().equals(level.dimension())) pulse.forgetStasis(mob);
        }
    }

    public static void captureCommittedStasis(Entity entity) {
        if (entity == null || entity instanceof Player) return;
        if (!(entity.level() instanceof ServerLevel level)) return;
        if (ACTIVE.isEmpty() || !hasActiveField(level.dimension())) return;
        if (!entity.isAddedToLevel() || !entity.isAlive() || entity.isRemoved()) return;
        if (isTrialActive(entity, level)) return;
        for (Entity node : passengerTree(entity)) {
            if (node instanceof Mob mob && isLiveAddedMob(mob, level)) {
                captureStasisInActiveFields(level, mob);
            }
        }
    }

    public static boolean blocksEntityStasisExit(Entity entity) {
        if (entity == null || entity instanceof Player) return false;
        if (!(entity.level() instanceof ServerLevel level)) return false;
        if (ACTIVE.isEmpty() || !hasActiveField(level.dimension())) return false;
        if (!isEligibleForStasisCarrier(entity, level)) return false;
        return isLockedOrInside(entity, level);
    }

    public static boolean blocksStasisMount(Entity entity) {
        if (!(entity instanceof Mob mob)) return false;
        if (!(mob.level() instanceof ServerLevel level)) return false;
        if (ACTIVE.isEmpty() || !hasActiveField(level.dimension())) return false;
        if (!isEligibleForStasisCarrier(mob, level)) return false;
        return isLockedOrInside(mob, level);
    }

    public static boolean beginEntityPositionTrial(Entity entity) {
        if (entity == null || entity instanceof Player) return false;
        if (!(entity.level() instanceof ServerLevel level)) return false;
        if (ACTIVE.isEmpty() || !hasActiveField(level.dimension())) return false;
        if (!isEligibleForStasisCarrier(entity, level)) return false;
        EntityPositionTrial existing = ENTITY_POSITION_TRIALS.get(entity);
        if (existing != null) {
            if (existing.level != level) return false;
            existing.depth++;
            return true;
        }
        if (isLockedOrInside(entity, level)) return false;
        ENTITY_POSITION_TRIALS.put(entity, new EntityPositionTrial(level));
        return true;
    }

    public static void endEntityPositionTrial(Entity entity, boolean captureAtEnd) {
        if (entity == null) return;
        EntityPositionTrial trial = ENTITY_POSITION_TRIALS.get(entity);
        if (trial == null) return;
        if (trial.depth > 1) {
            trial.depth--;
            return;
        }
        ENTITY_POSITION_TRIALS.remove(entity);
        if (!captureAtEnd) return;
        if (!(entity.level() instanceof ServerLevel level) || level != trial.level) return;
        if (!entity.isAddedToLevel() || !entity.isAlive() || entity.isRemoved()) return;
        for (Entity node : passengerTree(entity)) {
            if (node instanceof Mob mob && isLiveAddedMob(mob, level)) {
                captureStasisInActiveFields(level, mob);
            }
        }
    }

    private static boolean hasActiveField(ResourceKey<Level> dimension) {
        for (VoidErosionPulse pulse : ACTIVE) {
            if (pulse.dimension().equals(dimension) && !pulse.state().finished()) return true;
        }
        return false;
    }

    private static boolean isTrialActive(Entity entity, ServerLevel level) {
        EntityPositionTrial trial = ENTITY_POSITION_TRIALS.get(entity);
        return trial != null && trial.level == level;
    }

    private static boolean isEligibleForStasisCarrier(Entity entity, ServerLevel level) {
        if (entity == null || entity instanceof Player) return false;
        if (entity.level() != level) return false;
        if (!entity.isAddedToLevel() || !entity.isAlive() || entity.isRemoved()) return false;
        return entity instanceof Mob || !entity.getPassengers().isEmpty();
    }

    private static boolean isLiveAddedMob(Mob mob, ServerLevel level) {
        return mob.isAddedToLevel() && mob.isAlive() && !mob.isRemoved() && mob.level() == level;
    }

    private static List<Entity> passengerTree(Entity root) {
        List<Entity> result = new ArrayList<>();
        Set<Entity> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        ArrayDeque<Entity> pending = new ArrayDeque<>();
        pending.add(root);
        while (!pending.isEmpty()) {
            Entity current = pending.removeFirst();
            if (!visited.add(current)) continue;
            result.add(current);
            for (Entity passenger : current.getPassengers()) pending.addLast(passenger);
        }
        return result;
    }

    private static boolean isLockedByAnchors(Entity entity, ServerLevel level) {
        for (VoidErosionPulse pulse : ACTIVE) {
            if (pulse.dimension().equals(level.dimension()) && !pulse.state().finished()
                    && pulse.holdsStasisInPassengerTree(entity, level)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isLockedOrInside(Entity entity, ServerLevel level) {
        boolean restricted = false;
        for (Entity node : passengerTree(entity)) {
            if (!(node instanceof Mob mob) || !isLiveAddedMob(mob, level)) continue;
            if (isAnchoredInActiveFields(level, mob)) {
                restricted = true;
            } else if (blocksPlacement(level, mob.blockPosition())) {
                captureStasisInActiveFields(level, mob);
                restricted = true;
            }
        }
        return restricted;
    }

    private static boolean isAnchoredInActiveFields(ServerLevel level, Mob mob) {
        for (VoidErosionPulse pulse : ACTIVE) {
            if (pulse.dimension().equals(level.dimension()) && !pulse.state().finished()
                    && pulse.holdsStasis(mob)) {
                return true;
            }
        }
        return false;
    }

    private static void captureStasisInActiveFields(ServerLevel level, Mob mob) {
        for (VoidErosionPulse pulse : ACTIVE) {
            if (pulse.dimension().equals(level.dimension()) && !pulse.state().finished()) {
                pulse.captureStasis(mob);
            }
        }
    }

    public static boolean converted(Level level, BlockPos pos) {
        if (level.isClientSide()) {
            return VoidErosionClientState.convertedAt(level.dimension().location(), pos);
        }
        for (VoidErosionPulse pulse : ACTIVE) {
            if (pulse.dimension().equals(level.dimension()) && pulse.convertedAt(pos)) return true;
        }
        return false;
    }

    public static boolean protectedBlock(Level level, BlockPos pos) {
        if (!converted(level, pos)) return false;
        var block = level.getBlockState(pos);
        return VoidSpaceBlock.isVoid(block) || VoidTerrain.canErode(level, pos, block);
    }

    public static boolean release(ServerLevel level, BlockPos pos) {
        for (VoidErosionPulse pulse : ACTIVE) {
            if (pulse.dimension().equals(level.dimension()) && pulse.release(level, pos)) {
                broadcast(level, pulse);
                return true;
            }
        }
        return false;
    }

    public static void clearAll() {
        for (VoidErosionPulse pulse : ACTIVE) pulse.clearStasis();
        ACTIVE.clear();
        PENDING_NATURAL_RECHECKS.clear();
        STASIS_JOIN_CANDIDATES.clear();
        ENTITY_POSITION_TRIALS.clear();
    }

    public static void shutdown(MinecraftServer server) {
        for (VoidErosionPulse pulse : ACTIVE) {
            ServerLevel level = server.getLevel(pulse.dimension());
            int remaining;
            if (level == null) {
                pulse.clearStasis();
                remaining = pulse.state().ownedCount();
            } else {
                remaining = pulse.close(level);
            }
            if (remaining > 0) {
                VoidCore.LOGGER.warn("侵蚀领域 {} {} 停服收回后仍有 {} 格未恢复", pulse.dimension(), pulse.center(), remaining);
            }
        }
        clearAll();
    }
}
