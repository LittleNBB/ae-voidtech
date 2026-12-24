package dev.voidcore.wand;

import dev.voidcore.compat.ae2.VoidArmorWirelessLink;
import dev.voidcore.logic.VoidSlashGesture.Aim;
import dev.voidcore.logic.VoidSlashSweep;
import dev.voidcore.world.VoidSlashEffect;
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

/**
 * 服务端斩击波运行态与发射流程。
 *
 * <p>发射路径不再直接向玩家发提示，而是返回 {@link VoidWandInteraction.Sessions.LaunchOutcome}：
 * 交互层据此区分成功、缺料（唯一需要提示的分支）和原有静默终止条件。
 * 插件计数统一经 {@link VoidWandComponents} 读取；波扫描的伤害/冻结统一交给
 * {@link VoidSlashEffect}。</p>
 */
public final class VoidSlashService {
    private static final List<Wave> WAVES = new ArrayList<>();

    private VoidSlashService() {}

    public static boolean canSlash(ItemStack wand) {
        return VoidWandComponents.hasRangePlugin(wand);
    }

    /**
     * 尝试发射一次斩击波。
     *
     * @return 成功发射、缺料、或原有静默终止（无射程/路径被挡）
     */
    public static VoidWandInteraction.Sessions.LaunchOutcome launch(ServerPlayer player, ItemStack wand, Aim aim) {
        VoidWandPlugins plugins = VoidWandComponents.readPlugins(wand);
        int range = VoidSlashSweep.RANGE_PER_PLUGIN * plugins.count(VoidWandPlugin.RANGE);
        if (range == 0) {
            return VoidWandInteraction.Sessions.LaunchOutcome.SILENT;
        }
        ServerLevel level = player.serverLevel();
        Vec3 origin = player.getEyePosition();
        var path = new VoidSlashPath(origin, aim, VoidSlashSweep.REACH + range);
        path.clip(level, 0, VoidSlashSweep.REACH);
        if (path.stop <= 0) {
            return VoidWandInteraction.Sessions.LaunchOutcome.SILENT;
        }
        if (!VoidArmorWirelessLink.consumeVoidCrystal(player)) {
            return VoidWandInteraction.Sessions.LaunchOutcome.MISSING_CRYSTAL;
        }
        WAVES.add(new Wave(level.dimension(), player.getUUID(), path,
                plugins.count(VoidWandPlugin.DAMAGE), plugins.count(VoidWandPlugin.FREEZE) > 0));
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player,
                new VoidSlashNetwork.Flight(level.dimension(), origin, aim, path.stop));
        return VoidWandInteraction.Sessions.LaunchOutcome.LAUNCHED;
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
                    VoidSlashEffect.affect(level, entity, damage, freeze);
                }
            }
            path.advance(level);
            return path.finished();
        }
    }
}
