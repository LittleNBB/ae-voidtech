package dev.voidcore.client;

import dev.voidcore.VoidCore;
import dev.voidcore.registry.ModBlockEntities;
import dev.voidcore.registry.ModMenus;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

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

    /**
     * 断开连接时清空客户端队列视图。
     *
     * <p><b>为什么必须清</b>：{@code ClientQueueState} 是静态的，
     * 不清它就会把上一个服务器的队列显示到下一个服务器 —— 玩家会看到
     * 一堆自己的队列里根本没有的项，点删除也没反应（因为服务端确实没有它们）。</p>
     *
     * <p><b>为什么挂在客户端类上</b>：{@code ClientPlayerNetworkEvent} 是
     * 客户端专用类型。放在 {@code VoidCore}（两端都加载）里会让专用服务器
     * 在类加载阶段就 {@code NoClassDefFoundError}。</p>
     *
     * <p>用 {@code LoggingOut} 而不是 {@code LoggedOut}：后者在断开<b>之后</b>才发，
     * 那时界面可能已经拆了；LoggingOut 在断开前，清状态不会打断任何进行中的绘制。</p>
     */
    @SubscribeEvent
    public static void onLoggingOut(
            net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) {
        dev.voidcore.upgrade.client.ClientQueueState.clear();
    }
}
