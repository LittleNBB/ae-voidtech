package dev.voidcore.armor.erosion;

import dev.voidcore.VoidCore;
import dev.voidcore.item.VoidWandItem;
import dev.voidcore.registry.ModAttachments;
import dev.voidcore.world.VoidTerrain;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.EntityMountEvent;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.level.PistonEvent;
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
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel level) {
            VoidErosionService.captureStasisOnJoin(level, event.getEntity());
        }
    }

    @SubscribeEvent
    public static void onEntityLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel level) {
            VoidErosionService.forgetStasis(level, event.getEntity());
        }
    }

    @SubscribeEvent
    public static void onEntityMount(EntityMountEvent event) {
        if (event.isMounting() && VoidErosionService.blocksStasisMount(event.getEntityMounting())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onTeleport(EntityTeleportEvent event) {
        if (VoidErosionService.blocksExit(event.getEntity(), BlockPos.containing(event.getTarget()))
                || VoidErosionService.blocksEntityStasisExit(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onDimensionTravel(EntityTravelToDimensionEvent event) {
        if (VoidErosionService.blocksExit(event.getEntity(), null)
                || VoidErosionService.blocksEntityStasisExit(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    /**
     * 活塞整次取消：任何一个参与移动的位置命中活动领域，整次事件取消。
     *
     * <p>位置集合按最终合同第 8 节：基座、{@code faceOffsetPos}、解析器
     * {@code getToPush} 的源与按 {@code getPushDirection} 偏移的目标、
     * {@code getToDestroy}，收回时额外包含 {@code pos.relative(direction, 2)}
     * （粘性收回会直接对两格外的前序 MOVING_PISTON 调 {@code finalTick()}）。
     * {@code resolve()} 失败时仍检查基座、头和收回固定额外点，避免解析失败
     * 跳过已经可能发生的收回前置清理。</p>
     */
    @SubscribeEvent
    public static void onPistonPre(PistonEvent.Pre event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        BlockPos pistonPos = event.getPos();
        Direction direction = event.getDirection();
        if (VoidErosionService.blocksPlacement(level, pistonPos)
                || VoidErosionService.blocksPlacement(level, event.getFaceOffsetPos())) {
            event.setCanceled(true);
            return;
        }
        boolean retracting = event.getPistonMoveType() == PistonEvent.PistonMoveType.RETRACT;
        if (retracting && VoidErosionService.blocksPlacement(level, pistonPos.relative(direction, 2))) {
            event.setCanceled(true);
            return;
        }
        PistonStructureResolver resolver = event.getStructureHelper();
        if (resolver == null || !resolver.resolve()) return;
        Direction pushDirection = resolver.getPushDirection();
        for (BlockPos source : resolver.getToPush()) {
            if (VoidErosionService.blocksPlacement(level, source)
                    || VoidErosionService.blocksPlacement(level, source.relative(pushDirection))) {
                event.setCanceled(true);
                return;
            }
        }
        for (BlockPos destroyed : resolver.getToDestroy()) {
            if (VoidErosionService.blocksPlacement(level, destroyed)) {
                event.setCanceled(true);
                return;
            }
        }
    }
}
