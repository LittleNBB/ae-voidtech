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
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;

public final class VoidErosionService {
    private static final int MAX_ACTIVE = 8;
    private static final List<VoidErosionPulse> ACTIVE = new ArrayList<>();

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
        level.playSound(null, center, SoundEvents.ENDER_DRAGON_GROWL, SoundSource.PLAYERS, 0.6F, 0.5F);
        message(player, "start");
        return true;
    }

    private static void message(ServerPlayer player, String key) {
        player.displayClientMessage(Component.translatable("voidcore.msg.armor.erosion." + key), true);
    }

    public static void tickAll(MinecraftServer server) {
        Iterator<VoidErosionPulse> iterator = ACTIVE.iterator();
        while (iterator.hasNext()) {
            VoidErosionPulse pulse = iterator.next();
            ServerLevel level = server.getLevel(pulse.dimension());
            if (level == null) {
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
                iterator.remove();
                if (pulse.state().abandoned() > 0) {
                    VoidCore.LOGGER.warn("侵蚀领域 {} {} 收回时有 {} 格已变化或快照无效，保留现状",
                            pulse.dimension(), pulse.center(), pulse.state().abandoned());
                }
                level.playSound(null, pulse.center(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 1.0F, 0.5F);
            } else if (before != pulse.stage()) {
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
        ACTIVE.clear();
    }

    public static void shutdown(MinecraftServer server) {
        for (VoidErosionPulse pulse : ACTIVE) {
            ServerLevel level = server.getLevel(pulse.dimension());
            int remaining = level == null ? pulse.state().ownedCount() : pulse.close(level);
            if (remaining > 0) {
                VoidCore.LOGGER.warn("侵蚀领域 {} {} 停服收回后仍有 {} 格未恢复", pulse.dimension(), pulse.center(), remaining);
            }
        }
        clearAll();
    }
}
