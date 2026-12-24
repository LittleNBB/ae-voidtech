package dev.voidcore.client;

import dev.voidcore.VoidCore;
import dev.voidcore.registry.ModBlockEntities;
import dev.voidcore.registry.ModItems;
import dev.voidcore.registry.ModMenus;
import dev.voidcore.wand.VoidSlashRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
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
    public static void onRegisterShaders(RegisterShadersEvent event) throws java.io.IOException {
        VoidPortalSurface.registerShader(event);
        VoidSpaceRimRenderer.registerShader(event);
        VoidSlashRenderer.register(event);
    }

    @SubscribeEvent
    public static void onRegisterMenuScreens(RegisterMenuScreensEvent event) {
        event.register(ModMenus.POWER_CORE.get(), PowerCoreScreen::new);
        // 虚空升级终端（M2-046）：升级树 GUI
        event.register(ModMenus.UPGRADE_TREE.get(), UpgradeTreeScreen::new);
        event.register(ModMenus.VOID_COMPONENT_WORKBENCH.get(), VoidComponentWorkbenchScreen::new);
    }

    @SubscribeEvent
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(
                ModBlockEntities.POWER_CORE.get(), VoidApertureRenderer::new);
    }

    @SubscribeEvent
    public static void onRegisterArmorModelLayers(EntityRenderersEvent.RegisterLayerDefinitions event) {
        event.registerLayerDefinition(VoidArmorModel.OUTER_LAYER, VoidArmorModel::createOuterLayer);
        event.registerLayerDefinition(VoidArmorModel.LEGGINGS_LAYER, VoidArmorModel::createLeggingsLayer);
    }

    @SubscribeEvent
    public static void onRegisterArmorExtensions(RegisterClientExtensionsEvent event) {
        VoidArmorClientExtensions extensions = new VoidArmorClientExtensions();
        event.registerItem(extensions,
                ModItems.VOID_ARMOR_HELMET.get(),
                ModItems.VOID_ARMOR_CHESTPLATE.get(),
                ModItems.VOID_ARMOR_LEGGINGS.get(),
                ModItems.VOID_ARMOR_BOOTS.get());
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
        event.registerReloadListener((ResourceManagerReloadListener) VoidPortalRenderer::onResourceReload);
    }

    /**
     * 给主帧缓冲开 8 位模板缓冲，供虚空门「门洞裁剪」使用。
     *
     * <h2>为什么需要</h2>
     *
     * <p>门洞内的像素应该<b>只有</b>门面贴图（对端视角的画面）。但原版在门面之后还会画云、
     * 雨雪、世界边界等，它们不参与门面那套深度判断，会直接盖在门洞上——
     * 实机表现就是「门里出现的是主视角的云，而不是对端位置的云」。</p>
     *
     * <p>唯一可靠的解法是模板缓冲：门面绘制时把门洞写进模板位，之后那些 pass 加上
     * 「只在模板不等于该值处绘制」的测试，就能被精确裁在门洞外。</p>
     *
     * <h2>为什么放在 ClientSetup 而不是渲染器里</h2>
     *
     * <p>{@code enableStencil()} 会 <b>resize 主渲染目标</b>（内部重建 FBO 与附件），
     * 这是一次性的初始化动作，不应该在渲染线程的每帧路径里发生。放在客户端初始化阶段
     * 只执行一次，且此时还没有任何绘制依赖旧的 FBO 内容。</p>
     *
     * <p>用 {@code FMLClientSetupEvent} 而不是更早的 mod 构造：那时 Minecraft 实例与
     * 主渲染目标可能还没创建完成。{@code enqueueWork} 把实际操作推到主线程队列，
     * 避开 FML 并行加载期的线程问题。</p>
     *
     * <h2>代价</h2>
     *
     * <p>深度附件从 {@code GL_DEPTH_COMPONENT}（32F）换成 {@code GL_DEPTH32F_STENCIL8}，
     * 显存每像素多 1 字节。1920×1080 约 +2MB，可忽略。</p>
     */
    @SubscribeEvent
    public static void onClientSetup(net.neoforged.fml.event.lifecycle.FMLClientSetupEvent event) {
        ModList.get().getModContainerById(VoidCore.MODID).orElseThrow()
                .registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);
        event.enqueueWork(() -> {
            net.minecraft.client.Minecraft minecraft = net.minecraft.client.Minecraft.getInstance();
            com.mojang.blaze3d.pipeline.RenderTarget mainTarget = minecraft.getMainRenderTarget();
            if (mainTarget != null && !mainTarget.isStencilEnabled()) {
                mainTarget.enableStencil();
                VoidCore.LOGGER.info("[voidcore] 已为主动画帧缓冲启用 8 位模板缓冲（虚空门门洞裁剪用）");
            }
        });
    }

}
