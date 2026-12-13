package dev.voidcore.armor.erosion;

import dev.voidcore.VoidCore;
import dev.voidcore.item.VoidWandItem;
import dev.voidcore.registry.ModAttachments;
import dev.voidcore.world.VoidTerrain;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@EventBusSubscriber(modid = VoidCore.MODID)
public final class VoidErosionEvents {
    private static final Queue<LevelChunk> recovery = new ConcurrentLinkedQueue<>();

    private VoidErosionEvents() {}

    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel && event.getChunk() instanceof LevelChunk chunk
                && chunk.hasData(ModAttachments.VOID_TERRAIN)) recovery.add(chunk);
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        LevelChunk chunk;
        while ((chunk = recovery.poll()) != null) {
            if (chunk.getLevel() instanceof ServerLevel level && level.getServer() == event.getServer()
                    && level.getChunkSource().getChunkNow(chunk.getPos().x, chunk.getPos().z) == chunk) {
                VoidTerrain.recoverErosion(level, chunk, pos -> VoidErosionService.owns(level, pos));
            }
        }
        VoidErosionService.tickAll(event.getServer());
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        VoidErosionService.shutdown(event.getServer());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        recovery.clear();
        VoidErosionService.clearAll();
    }

    @SubscribeEvent
    public static void onLeftClick(PlayerInteractEvent.LeftClickBlock event) {
        if (VoidErosionService.protectedBlock(event.getLevel(), event.getPos())) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onRightClick(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getItemStack().getItem() instanceof VoidWandItem)
                && VoidErosionService.protectedBlock(event.getLevel(), event.getPos())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof Level level && VoidErosionService.protectedBlock(level, event.getPos())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onExplosion(ExplosionEvent.Detonate event) {
        event.getAffectedBlocks().removeIf(pos -> VoidErosionService.protectedBlock(event.getLevel(), pos));
    }

    @SubscribeEvent
    public static void onTeleport(EntityTeleportEvent event) {
        if (VoidErosionService.blocksExit(event.getEntity(), BlockPos.containing(event.getTarget()))) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onDimensionTravel(EntityTravelToDimensionEvent event) {
        if (VoidErosionService.blocksExit(event.getEntity(), null)) event.setCanceled(true);
    }
}
