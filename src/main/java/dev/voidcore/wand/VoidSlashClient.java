package dev.voidcore.wand;

import com.mojang.blaze3d.platform.InputConstants;
import dev.voidcore.VoidCore;
import dev.voidcore.item.VoidWandItem;
import dev.voidcore.logic.VoidSlashGesture;
import dev.voidcore.logic.VoidSlashSweep;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid = VoidCore.MODID, value = Dist.CLIENT)
public final class VoidSlashClient {
    private static VoidSlashGesture pending;
    private static VoidSlashGesture gesture;
    private static InteractionHand hand;
    private static ItemStack wand = ItemStack.EMPTY;
    private static int openedAt;

    private VoidSlashClient() {}

    @SubscribeEvent
    public static void mouse(InputEvent.MouseButton.Post event) {
        Minecraft client = Minecraft.getInstance();
        LocalPlayer player = client.player;
        if (player == null || client.screen != null || !client.options.keyUse.matchesMouse(event.getButton())) {
            return;
        }
        if (event.getAction() == InputConstants.PRESS && !player.isUsingItem()
                && player.isHolding(stack -> stack.getItem() instanceof VoidWandItem)) {
            client.mouseHandler.handleAccumulatedMovement();
            pending = new VoidSlashGesture(player.getYRot(), player.getXRot());
        } else if (event.getAction() == InputConstants.RELEASE && (gesture != null || pending != null)) {
            client.mouseHandler.handleAccumulatedMovement();
            var released = gesture != null ? gesture : pending;
            released.finish(player.getYRot(), player.getXRot(), player.getTicksUsingItem());
        }
    }

    @SubscribeEvent
    public static void begin(LivingEntityUseItemEvent.Start event) {
        if (event.getEntity() instanceof LocalPlayer player && event.getItem().getItem() instanceof VoidWandItem) {
            hand = event.getHand();
            wand = event.getItem();
            gesture = pending != null ? pending : new VoidSlashGesture(player.getYRot(), player.getXRot());
            pending = null;
            openedAt = 0;
            sample(player);
        }
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Pre event) {
        Minecraft client = Minecraft.getInstance();
        LocalPlayer player = client.player;
        if (client.level != null && !client.isPaused()) {
            VoidSlashNetwork.CLIENT_WAVES.removeIf(VoidSlashPath::finished);
            for (VoidSlashPath path : VoidSlashNetwork.CLIENT_WAVES) {
                path.advance(client.level);
            }
        }
        if (gesture == null) {
            return;
        }
        if (player == null || !player.isAlive() || player.isSpectator() || client.screen != null
                || client.getOverlay() != null || !client.isWindowActive() || !player.isUsingItem()
                || player.getUsedItemHand() != hand || player.getItemInHand(hand) != wand || player.getUseItem() != wand) {
            cancel();
            return;
        }
        sample(player);
        if (!client.options.keyUse.isDown()) {
            if (gesture.isTap(player.getTicksUsingItem()) || gesture.aim() != null && VoidSlashService.canSlash(wand)) {
                PacketDistributor.sendToServer(new VoidSlashNetwork.Release(gesture.aim()));
            }
            cancel();
        }
    }

    @SubscribeEvent
    public static void afterTick(ClientTickEvent.Post event) {
        pending = null;
    }

    private static void sample(LocalPlayer player) {
        int held = player.getTicksUsingItem();
        if (gesture.aim() == null) {
            openedAt = held;
        }
        gesture.update(player.getYRot(), player.getXRot(), held);
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            return;
        }
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        VoidSlashPath preview = null;
        float opening = 1;
        if (gesture != null && player.isUsingItem() && player.getUseItem() == wand) {
            sample(player);
            if (gesture.aim() != null && VoidSlashService.canSlash(wand)) {
                preview = new VoidSlashPath(player.getEyePosition(partial), gesture.aim(), VoidSlashSweep.REACH);
                preview.clip(player.level(), 0, VoidSlashSweep.REACH);
                opening = Math.clamp((player.getTicksUsingItem() - openedAt + partial) / 2F, 0F, 1F);
            }
        }
        if (preview != null || !VoidSlashNetwork.CLIENT_WAVES.isEmpty()) {
            VoidSlashRenderer.draw(event, partial, preview, opening);
        }
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            cancel();
            VoidSlashNetwork.CLIENT_WAVES.clear();
        }
    }

    private static void cancel() {
        pending = null;
        gesture = null;
        wand = ItemStack.EMPTY;
    }
}
