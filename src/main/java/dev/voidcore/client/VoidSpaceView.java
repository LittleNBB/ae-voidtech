package dev.voidcore.client;

import com.mojang.blaze3d.shaders.FogShape;
import dev.voidcore.VoidCore;
import dev.voidcore.armor.erosion.VoidErosionClientState;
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
     * 雾的<b>清晰区</b>比例（用户口径 Q4「内部清晰 + 边界模糊」）。
     *
     * <p>{@code near = R × NEAR_RATIO}：{@code 0 ~ 0.6R} 完全清晰，领域内的东西看得清。</p>
     *
     * <p>这个常量<b>就是要给人调</b>的：调大 → 清晰区更大、雾更晚开始；
     * 调小 → 雾更早包上来。实机微调一次即可，不需要动任何公式。</p>
     */
    private static final float NEAR_RATIO = 0.60F;

    /**
     * 雾的<b>全遮蔽</b>比例。
     *
     * <p>{@code far = R × FAR_RATIO}：{@code 1.8R} 之外被雾完全吞掉，
     * 于是球面（{@code 1.0R}，雾浓度约 33%）是一个<b>柔和的过渡带</b>而不是硬边 ——
     * 这正是「领域的边界是模糊的」这个观感。</p>
     *
     * <p>调大 → 过渡带更宽、边界更柔但更远；调小 → 边界更硬、能看得更远。
     * 只改变过渡带宽度，不改变清晰区半径（那是 {@link #NEAR_RATIO} 的事）。</p>
     */
    private static final float FAR_RATIO = 1.80F;

    /** 手杖造的虚空（不属于任何领域）的固定短雾，<b>维持原值不动</b>。 */
    private static final float WAND_NEAR = 0.20F;

    /** 默认外观（白面）的手杖虚空雾距。 */
    private static final float WAND_FAR_DEFAULT = 3.6F;

    /** pale 包覆盖时的手杖虚空雾距。 */
    private static final float WAND_FAR_PALE = 4.5F;

    /** 雾距计算的最小半径下限（防止 {@code R=0} 时 near/far 都变成 0）。 */
    private static final float MIN_FIELD_RADIUS = 1.0F;

    /**
     * 雾距。
     *
     * <h2>两路并联的触发条件（需求①带来的必然结果）</h2>
     *
     * <p>旧判定是「相机所在格是 {@code void_space}」。但需求①要求<b>地表那层保留</b>，
     * 于是玩家站在领域里通常踩在<b>保留的地面上</b>、相机所在格是空气 ⇒
     * 旧判定返回 {@code false} ⇒ <b>雾根本不会生效</b>。</p>
     *
     * <p>所以改成：</p>
     * <pre>
     * 应加雾 ⟺ (相机所在格是 void_space)              // 手杖造的虚空，沿用旧判定
     *        ∨ (相机坐标落在某个已激活领域的球内)      // 侵蚀领域，走 VoidErosionClientState
     * </pre>
     *
     * <h2>为什么是「径向渐变」而不是均匀薄雾</h2>
     *
     * <p>用户原话：「能看清领域内的东西，但是领域的边界是模糊的」。
     * {@code ViewportEvent.RenderFog} 只能表达 {@code near/far/FogShape} 三者，
     * 所以用「<b>留出清晰区 + 拉开 far</b>」逼近该观感：</p>
     *
     * <table border="1">
     *   <caption>玩家位于球心时的雾浓度</caption>
     *   <tr><th>相机到目标距离</th><th>雾浓度</th><th>观感</th></tr>
     *   <tr><td>0 ~ 0.6R</td><td>0%</td><td>领域内近处，<b>完全清晰</b></td></tr>
     *   <tr><td>1.0R（球面/边界）</td><td>33%</td><td><b>边界模糊</b>，可辨地形但不锋利</td></tr>
     *   <tr><td>1.8R 及以外</td><td>100%</td><td>领域外被雾吞掉，无硬边</td></tr>
     * </table>
     *
     * <p>手杖造的虚空（不属于任何领域）<b>仍用原固定短雾</b>（near 0.20 / far 3.6/4.5），
     * 语义完全不变。</p>
     */
    @SubscribeEvent
    public static void shortenFog(ViewportEvent.RenderFog event) {
        Camera camera = event.getCamera();
        int cameraX = camera.getBlockPosition().getX();
        int cameraY = camera.getBlockPosition().getY();
        int cameraZ = camera.getBlockPosition().getZ();

        boolean inErosionField = fieldCoversCamera(cameraX, cameraY, cameraZ);
        boolean insideVoid = insideVoid(camera);
        if (!inErosionField && !insideVoid) {
            return;
        }

        if (inErosionField) {
            // 侵蚀领域：内部清晰 + 边界模糊。
            float radius = Math.max(MIN_FIELD_RADIUS, currentFieldRadius());
            event.setNearPlaneDistance(radius * NEAR_RATIO);
            event.setFarPlaneDistance(radius * FAR_RATIO);
        } else {
            // 手杖造的虚空：维持原短雾（语义不变）。
            event.setNearPlaneDistance(WAND_NEAR);
            event.setFarPlaneDistance(paleMist ? WAND_FAR_PALE : WAND_FAR_DEFAULT);
        }
        event.setFogShape(FogShape.SPHERE);
        event.setCanceled(true);
    }

    /**
     * 相机是否落在某个已激活的侵蚀领域球内（走同步包，不读方块）。
     *
     * <p>这是需求①之后<b>新增</b>的那一路触发条件：玩家站在领域里踩的是保留的地面，
     * 相机所在格是空气，旧的 {@link #insideVoid} 判不出来。</p>
     */
    private static boolean fieldCoversCamera(int x, int y, int z) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || level.dimension() == null) {
            return false;
        }
        // 维度必须一致：方块坐标每维度独立，跨维度同坐标是两个毫不相干的位置。
        return VoidErosionClientState.covers(level.dimension().location(), x, y, z);
    }

    /** 当前领域的有效半径（没有领域时返回 0，由调用方兜底成 MIN_FIELD_RADIUS）。 */
    private static float currentFieldRadius() {
        VoidErosionClientState.View view = VoidErosionClientState.get();
        return view == null ? 0.0F : view.effectiveRadius();
    }

    /**
     * 相机是否在 {@code void_space} 方块内（<b>手杖造的虚空</b>那一路）。
     *
     * <p>领域内的格也是 {@code void_space}，所以这个判定对领域也成立 ——
     * 但领域玩家通常不站在虚空块里，所以领域主要靠 {@link #fieldCoversCamera} 触发。</p>
     */
    private static boolean insideVoid(Camera camera) {
        ClientLevel level = Minecraft.getInstance().level;
        return level != null && level.getBlockState(camera.getBlockPosition()).is(ModBlocks.VOID_SPACE.get());
    }

    /** 供诊断：当前是否由 pale 包覆盖（{@code true} = 暗雾分支）。 */
    static boolean paleOverride() {
        return paleMist;
    }
}
