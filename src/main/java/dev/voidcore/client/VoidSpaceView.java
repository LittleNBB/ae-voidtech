package dev.voidcore.client;

import com.mojang.blaze3d.shaders.FogShape;
import dev.voidcore.VoidCore;
import dev.voidcore.registry.ModBlocks;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ViewportEvent;

@EventBusSubscriber(modid = VoidCore.MODID, value = Dist.CLIENT)
public final class VoidSpaceView {
    static final ResourceLocation PALE_PACK = ResourceLocation.fromNamespaceAndPath(
            VoidCore.MODID, "resourcepacks/pale_void");
    private static final ResourceLocation MIST_TEXTURE = ResourceLocation.fromNamespaceAndPath(
            VoidCore.MODID, "textures/block/void_space_mist.png");
    private static boolean paleMist;

    private VoidSpaceView() {}

    static void reloadPalette(ResourceManager resources) {
        paleMist = resources.getResource(MIST_TEXTURE)
                .filter(resource -> resource.sourcePackId().equals("mod/" + PALE_PACK))
                .isPresent();
    }

    @SubscribeEvent
    public static void tintFog(ViewportEvent.ComputeFogColor event) {
        if (insideVoid(event.getCamera())) {
            event.setRed(paleMist ? 0.66F : 0.030F);
            event.setGreen(paleMist ? 0.70F : 0.038F);
            event.setBlue(paleMist ? 0.73F : 0.060F);
        }
    }

    @SubscribeEvent
    public static void shortenFog(ViewportEvent.RenderFog event) {
        if (insideVoid(event.getCamera())) {
            event.setNearPlaneDistance(0.20F);
            event.setFarPlaneDistance(4.5F);
            event.setFogShape(FogShape.SPHERE);
            event.setCanceled(true);
        }
    }

    private static boolean insideVoid(Camera camera) {
        ClientLevel level = Minecraft.getInstance().level;
        return level != null && level.getBlockState(camera.getBlockPosition()).is(ModBlocks.VOID_SPACE.get());
    }
}
