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

/**
 * 虚空内部的雾与色调（客户端）。
 *
 * <h2>2026-12 材质切换：主资源已经是白面黑边</h2>
 *
 * <p>主资源 {@code assets/voidcore/textures/block/void_space_mist.png} 与
 * {@code void_space_rim.png} 现在是<b>白面黑边</b>（从 {@code resourcepacks/pale_void}
 * 复制而来，动画 {@code .mcmeta} 保持原样）。也就是说
 * <b>默认外观 = 白色雾面 + 黑色棱边</b>，而 {@code pale_void} 资源包不再是「唯一提供白色」的那一个。</p>
 *
 * <h2>pale 检测的语义因此<b>反转</b>了</h2>
 *
 * <p>旧逻辑：主资源是<b>黑</b>雾，装了 {@code pale_void} 包才是白雾，所以
 * 「检测到 pale 包 → 用亮色调」。那套检测现在会让<b>默认</b>状态（白雾）配上<b>暗</b>雾色 ——
 * 白雾被黑雾遮掉，正好是本规格要避免的效果。</p>
 *
 * <p>所以这里把语义交换：<b>默认（白面）用亮色调</b>，
 * <b>检测到 pale 包覆盖时用暗色调</b>。判定依据仍然是「mist 贴图是否来自
 * {@code mod/voidcore:resourcepacks/pale_void} 这个内置包」，只是两个分支的取值对调。
 * 这样两种外观都各自有一致的雾色，而<b>默认外观</b>（白面黑边）在任何情况下都不会被暗雾压掉。</p>
 *
 * <h2>为什么雾距也要跟着调</h2>
 *
 * <p>雾的 far 只有 4.5 格，意味着超过 4.5 格的方块几乎完全被雾色覆盖。
 * 白面纹理在近距离靠自身亮度可见，但<b>黑色棱边</b>在亮雾里对比度足够；
 * 反之若用暗雾，白面会被压成灰，棱边也糊掉。所以雾色与雾距是一组，
 * 不能只改一个。</p>
 */
@EventBusSubscriber(modid = VoidCore.MODID, value = Dist.CLIENT)
public final class VoidSpaceView {

    static final ResourceLocation PALE_PACK = ResourceLocation.fromNamespaceAndPath(
            VoidCore.MODID, "resourcepacks/pale_void");

    private static final ResourceLocation MIST_TEXTURE = ResourceLocation.fromNamespaceAndPath(
            VoidCore.MODID, "textures/block/void_space_mist.png");

    /**
     * 是否检测到 {@code pale_void} 内置资源包覆盖了主资源。
     *
     * <p><b>语义（2026-12 起）</b>：{@code true} = 当前外观来自 pale 包，
     * 雾色取<b>暗</b>分支；{@code false} = 默认外观（白面黑边），雾色取<b>亮</b>分支。
     * 字段名保持 {@code paleMist} 不变，但请按这条读 —— 见类注释「语义反转」。</p>
     */
    private static boolean paleMist;

    private VoidSpaceView() {
    }

    /**
     * 资源重载时重新判定。
     *
     * <p>{@code sourcePackId()} 返回的是「这份资源实际来自哪个包」，
     * 内置包的前缀是 {@code mod/}（{@code ClientSetup} 里 {@code addPackFinders} 注册时用的 id）。
     * 比「检查包里有没有这个文件」可靠：后者在资源包叠加时无法判断<b>最终生效</b>的是哪一份。</p>
     */
    static void reloadPalette(ResourceManager resources) {
        paleMist = resources.getResource(MIST_TEXTURE)
                .filter(resource -> resource.sourcePackId().equals("mod/" + PALE_PACK))
                .isPresent();
        VoidCore.LOGGER.debug("[voidcore] 虚空外观：{}（{}）",
                paleMist ? "pale_void 包覆盖（暗雾）" : "默认白面黑边（亮雾）",
                MIST_TEXTURE);
    }

    /**
     * 雾色。
     *
     * <p>默认（白面黑边）用<b>亮</b>色调，让白色雾面被照亮、黑色棱边保持黑；
     * pale 包覆盖时用<b>暗</b>色调（保留旧行为，此时主资源被包内贴图替换）。</p>
     */
    @SubscribeEvent
    public static void tintFog(ViewportEvent.ComputeFogColor event) {
        if (!insideVoid(event.getCamera())) {
            return;
        }
        if (paleMist) {
            // pale 包覆盖：暗雾（与切换前的「黑雾」行为一致）。
            event.setRed(0.030F);
            event.setGreen(0.038F);
            event.setBlue(0.060F);
        } else {
            // 默认白面黑边：亮雾。数值略高于纹理基色，避免白面在雾里发灰、
            // 同时不给黑色棱边「加亮」（棱边是贴图里的纯黑，雾只影响它背后的背景）。
            event.setRed(0.86F);
            event.setGreen(0.88F);
            event.setBlue(0.91F);
        }
    }

    /**
     * 雾距。
     *
     * <p>默认外观（白面）给更近的 far：白面在近距离就足够亮，雾早一点收掉远处的方块，
     * 避免「远处还能看见方块轮廓」破坏虚空感；同时保证黑色棱边在 4 格内清晰可辨。
     * pale 包覆盖时沿用旧的 4.5 格。</p>
     */
    @SubscribeEvent
    public static void shortenFog(ViewportEvent.RenderFog event) {
        if (!insideVoid(event.getCamera())) {
            return;
        }
        event.setNearPlaneDistance(0.20F);
        event.setFarPlaneDistance(paleMist ? 4.5F : 3.6F);
        event.setFogShape(FogShape.SPHERE);
        event.setCanceled(true);
    }

    private static boolean insideVoid(Camera camera) {
        ClientLevel level = Minecraft.getInstance().level;
        return level != null && level.getBlockState(camera.getBlockPosition()).is(ModBlocks.VOID_SPACE.get());
    }

    /** 供诊断：当前是否由 pale 包覆盖（{@code true} = 暗雾分支）。 */
    static boolean paleOverride() {
        return paleMist;
    }
}
