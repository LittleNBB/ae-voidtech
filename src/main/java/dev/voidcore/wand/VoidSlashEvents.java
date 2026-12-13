package dev.voidcore.wand;

import dev.voidcore.VoidCore;
import dev.voidcore.item.VoidWandItem;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@EventBusSubscriber(modid = VoidCore.MODID)
public final class VoidSlashEvents {

    private VoidSlashEvents() {
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        VoidWandItem.discardInvalidPresses();
        VoidSlashService.tickAll(event.getServer());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        VoidWandItem.clearPresses();
        VoidSlashService.clear();
    }
}
