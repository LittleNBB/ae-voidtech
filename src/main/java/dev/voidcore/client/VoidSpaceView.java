package dev.voidcore.client;

import com.mojang.blaze3d.shaders.FogShape;
import dev.voidcore.VoidCore;
import dev.voidcore.armor.erosion.VoidErosionClientState;
import dev.voidcore.armor.erosion.VoidErosionClientState.View;
import dev.voidcore.armor.erosion.VoidErosionService;
import dev.voidcore.block.VoidSpaceBlock;
import dev.voidcore.logic.VoidErosionExposure;
import javax.annotation.Nullable;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;

@EventBusSubscriber(modid = VoidCore.MODID, value = Dist.CLIENT)
public final class VoidSpaceView {
    static final ResourceLocation PALE_PACK = VoidCore.id("resourcepacks/pale_void");
    private static final ResourceLocation MIST_TEXTURE = VoidCore.id("textures/block/void_space_mist.png");
    private static boolean paleMist;

    private VoidSpaceView() {}

    /**
     * 资源重载时重新判定。
     *
     * <p>{@code sourcePackId()} 返回的是「这份资源实际来自哪个包」，
     * 内置包的前缀是 {@code mod/}（{@code ClientSetup} 里 {@code addPackFinders} 注册时用的 id）。
     * 比「检查包里有没有这个文件」可靠：后者在资源包叠加时无法判断<b>最终生效</b>的是哪一份。</p>
     */
    static void reloadPalette(ResourceManager resources) {
        paleMist = resources.getResource(MIST_TEXTURE)
                .filter(resource -> resource.sourcePackId().equals("mod/" + PALE_PACK)).isPresent();
    }

    @SubscribeEvent
    public static void hideSelectionOutline(RenderHighlightEvent.Block event) {
        ClientLevel level = Minecraft.getInstance().level;
        BlockPos pos = event.getTarget().getBlockPos();
        if (level != null && (VoidSpaceBlock.isVoid(level.getBlockState(pos))
                || VoidErosionService.protectedBlock(level, pos))) event.setCanceled(true);
    }

    @Nullable
    private static View field(Camera camera) {
        ClientLevel level = Minecraft.getInstance().level;
        return level == null ? null : VoidErosionClientState.covering(level.dimension().location(), camera.getBlockPosition());
    }

    private static boolean insideVoid(Camera camera) {
        ClientLevel level = Minecraft.getInstance().level;
        return level != null && VoidSpaceBlock.isVoid(level.getBlockState(camera.getBlockPosition()));
    }

    @SubscribeEvent
    public static void tintFog(ViewportEvent.ComputeFogColor event) {
        View view = field(event.getCamera());
        if (view == null && !insideVoid(event.getCamera())) return;
        boolean dark = view == null && paleMist;
        float strength = view == null ? 1.0F : VoidErosionExposure.progress(view.layers(), view.sphere().radius());
        event.setRed(Mth.lerp(strength, event.getRed(), dark ? 0.030F : 0.86F));
        event.setGreen(Mth.lerp(strength, event.getGreen(), dark ? 0.038F : 0.88F));
        event.setBlue(Mth.lerp(strength, event.getBlue(), dark ? 0.060F : 0.91F));
    }

    @SubscribeEvent
    public static void shortenFog(ViewportEvent.RenderFog event) {
        View view = field(event.getCamera());
        if (view != null) {
            int radius = view.sphere().radius();
            float strength = VoidErosionExposure.progress(view.layers(), radius);
            event.setNearPlaneDistance(1.5F);
            event.setFarPlaneDistance(VoidErosionExposure.fogEnd(strength, radius));
        } else if (insideVoid(event.getCamera())) {
            event.setNearPlaneDistance(0.20F);
            event.setFarPlaneDistance(paleMist ? 4.5F : 3.6F);
        } else {
            return;
        }
        event.setFogShape(FogShape.SPHERE);
        event.setCanceled(true);
    }
}
