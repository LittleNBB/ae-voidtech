package dev.voidcore.wand;

import dev.voidcore.VoidCore;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * 斩波的 tick 挂点。
 *
 * <p>挂在服务器 tick 而不是玩家 tick：波是世界侧的作业，玩家走开或掉线时
 * 它照样飞完、方块照样消散。</p>
 */
@EventBusSubscriber(modid = VoidCore.MODID)
public final class VoidSlashEvents {

    private VoidSlashEvents() {
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        VoidSlashService.tickAll(event.getServer());
    }
}
