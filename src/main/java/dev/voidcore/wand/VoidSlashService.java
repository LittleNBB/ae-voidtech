package dev.voidcore.wand;

import dev.voidcore.block.VoidSlashBlock;
import dev.voidcore.compat.ae2.VoidArmorWirelessLink;
import dev.voidcore.item.VoidWandItem;
import dev.voidcore.logic.VoidSlashGesture.Aim;
import dev.voidcore.logic.VoidSlashSweep;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

public final class VoidSlashService {
    private static final List<Wave> WAVES = new ArrayList<>();

    private VoidSlashService() {}

    public static boolean canSlash(ItemStack wand) {
        return VoidWandItem.readPlugins(wand).count(VoidWandPlugin.RANGE) > 0;
    }

    public static void launch(ServerPlayer player, ItemStack wand, Aim aim) {
        VoidWandPlugins plugins = VoidWandItem.readPlugins(wand);
        int range = VoidSlashSweep.RANGE_PER_PLUGIN * plugins.count(VoidWandPlugin.RANGE);
        if (range == 0) {
            return;
        }
        ServerLevel level = player.serverLevel();
        Vec3 origin = player.getEyePosition();
        var path = new VoidSlashPath(origin, aim, VoidSlashSweep.REACH + range);
        path.clip(level, 0, VoidSlashSweep.REACH);
        if (path.stop <= 0) {
            return;
        }
        if (!VoidArmorWirelessLink.consumeVoidCrystal(player)) {
            VoidWandItem.needCrystal(player);
            return;
        }
        WAVES.add(new Wave(level.dimension(), player.getUUID(), path,
                plugins.count(VoidWandPlugin.DAMAGE), plugins.count(VoidWandPlugin.FREEZE) > 0));
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player,
                new VoidSlashNetwork.Flight(level.dimension(), origin, aim, path.stop));
    }

    static void tickAll(MinecraftServer server) {
        WAVES.removeIf(wave -> wave.tick(server));
    }

    static void clear() {
        WAVES.clear();
    }

    private record Wave(ResourceKey<Level> dimension, UUID owner, VoidSlashPath path, int damage, boolean freeze) {
        boolean tick(MinecraftServer server) {
            ServerLevel level = server.getLevel(dimension);
            if (level == null) {
                return true;
            }
            double from = VoidSlashSweep.rear(path.age, path.stop);
            double to = VoidSlashSweep.front(path.age, path.stop);
            for (Entity entity : level.getEntities(null, path.bounds(from, to))) {
                if (!owner.equals(entity.getUUID()) && Double.isFinite(path.contact(entity.getBoundingBox(), from, to))) {
                    VoidSlashBlock.affect(level, entity, damage, freeze);
                }
            }
            path.advance(level);
            return path.finished();
        }
    }
}
