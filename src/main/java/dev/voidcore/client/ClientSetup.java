package dev.voidcore.client;

import dev.voidcore.VoidCore;
import dev.voidcore.registry.ModBlockEntities;
import dev.voidcore.registry.ModMenus;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.event.AddPackFindersEvent;

/**
 * 客户端注册（PLAN §8 client/ClientSetup）：把 {@code voidcore:power_core} 菜单绑到 GUI。
 *
 * <p>{@code RegisterMenuScreensEvent} 走 mod 事件总线，所以 {@code bus = MOD}；
 * 本类只在客户端加载，专用服务器不会碰到客户端类。</p>
 *
 * <p>TODO(C) M2：GUI 若改成分层贴图或自定义字体渲染，额外注册也放这里。</p>
 */
@EventBusSubscriber(modid = VoidCore.MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ClientSetup {

    private ClientSetup() {
    }

    @SubscribeEvent
    public static void onRegisterMenuScreens(RegisterMenuScreensEvent event) {
        event.register(ModMenus.POWER_CORE.get(), PowerCoreScreen::new);
        // 虚空升级终端（M2-046）：升级树 GUI
        event.register(ModMenus.UPGRADE_TREE.get(), UpgradeTreeScreen::new);
    }

    @SubscribeEvent
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(
                ModBlockEntities.POWER_CORE.get(), VoidApertureRenderer::new);
    }

    @SubscribeEvent
    public static void onRegisterAdditionalModels(ModelEvent.RegisterAdditional event) {
        event.register(VoidSpaceModel.RIM_MODEL);
    }

    @SubscribeEvent
    public static void onModifyBakedModels(ModelEvent.ModifyBakingResult event) {
        VoidSpaceModel.wrap(event.getModels());
    }

    @SubscribeEvent
    public static void onAddResourcePacks(AddPackFindersEvent event) {
        event.addPackFinders(VoidSpaceView.PALE_PACK, PackType.CLIENT_RESOURCES,
                Component.translatable("resourcepack.voidcore.pale_void.title"),
                PackSource.BUILT_IN, false, Pack.Position.TOP);
    }

    @SubscribeEvent
    public static void onRegisterReloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) VoidSpaceView::reloadPalette);
    }

}
