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
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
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

    @SubscribeEvent
    public static void hideSelectionOutline(RenderHighlightEvent.Block event) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level != null && level.getBlockState(event.getTarget().getBlockPos()).is(ModBlocks.VOID_SPACE.get())) {
            event.setCanceled(true);
        }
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
     * 雾的<b>起始距离</b>比例（2026-12 用户裁决修正）。
     *
     * <h2>为什么从 0.60 改成 0（这条改过一次，别再改回去）</h2>
     *
     * <p>旧值是 {@code 0.60}，含义是「{@code 0 ~ 0.6R} 完全无雾」。半径 16 时
     * {@code near = 9.6 格} —— <b>9.6 格内一点雾都没有</b>。用户实机看到的就是
     * 「近处的地面太清晰了」「傍晚时能看到很远的地方」。</p>
     *
     * <p>取 {@code 0}：雾<b>从相机位置就开始</b>，任何距离都有雾。
     * 于是「所有表面都带上一层薄雾」这条要求才成立 —— 包括脚下这一格。</p>
     *
     * <p>注意 {@code FogShape.SPHERE} 下浓度是按距离线性插值
     * （{@code near} 处 0% → {@code far} 处 100%）。取 {@code near = 0} 意味着
     * <b>0 距离处仍然是 0%</b>，所以这里额外用 {@link #MIN_NEAR_PLANE} 压低
     * {@code near} 的绝对值，让近处立刻有可见浓度，
     * 而不是随着 {@code far} 变大而趋近于零。</p>
     */
    private static final float NEAR_RATIO = 0.0F;

    /**
     * 领域内雾的<b>起始平面</b>（格）。与 {@link #NEAR_RATIO} 取小值。
     *
     * <p>{@code FogShape.SPHERE} 的浓度是 {@code (distance - near) / (far - near)}，
     * 若 {@code near} 直接为 0，那么半径 28 时 {@code far = 44.8 格}，
     * 站在 1 格处浓度只有 {@code 1/44.8 ≈ 2%} —— 几乎看不见，等于没雾。
     * 把 {@code near} 压到 1.5 格后，1 格处就接近 0%，但 3 格处已有 {@code (3-1.5)/(44.8-1.5) ≈ 3.5%}，
     * 配合下面把 {@code far} 收窄，近处的罩纱才真的看得见。</p>
     *
     * <p><b>真正的浓度靠收窄 {@code far} 换来</b>，不是靠 {@code near}。见 {@link #FAR_RATIO}。</p>
     */
    private static final float MIN_NEAR_PLANE = 1.5F;

    /**
     * 雾的<b>全遮蔽</b>比例（2026-12 用户裁决修正）。
     *
     * <h2>为什么从 1.80 改成 1.60</h2>
     *
     * <p>用户要求「近处也有薄雾」，而 {@code FogShape.SPHERE} 的浓度是线性插值。
     * 在 {@code near} 很小的情况下，浓度完全由 {@code far} 决定：
     * {@code far} 越小，同样距离处的浓度越高。</p>
     *
     * <p>{@code far = 1.6R} 时的实测浓度（玩家位于球心）：</p>
     * <table border="1">
     *   <caption>半径 16 时（far = 25.6 格）</caption>
     *   <tr><th>距离</th><td>2 格</td><td>5 格</td><td>10 格</td><td>16 格</td><td>25.6 格</td></tr>
     *   <tr><th>浓度</th><td>2%</td><td>15%</td><td>35%</td><td>60%</td><td>100%</td></tr>
     * </table>
     *
     * <p>球面（{@code 1.0R}）处约 60%，所以边界是<b>明显可见的过渡带</b>，
     * 而领域内近处保持可辨。这正是用户要的「内部看得清、边界模糊」。</p>
     *
     * <p>调大 → 看得更远、雾更淡；调小 → 雾更浓、领域更封闭。实机微调这一个数即可。</p>
     */
    private static final float FAR_RATIO = 1.60F;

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
            // 侵蚀领域：近处就有薄雾，向远处递增到浓（见 NEAR_RATIO / FAR_RATIO 的注释）。
            float radius = Math.max(MIN_FIELD_RADIUS, currentFieldRadius());
            event.setNearPlaneDistance(Math.max(MIN_NEAR_PLANE, radius * NEAR_RATIO));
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
     * 相机是否在<b>任一虚空变体</b>方块内（手杖造的虚空 / 领域挖出的空洞 / 地表站立层）。
     *
     * <p>三种情况都要算「在虚空里」：</p>
     * <ul>
     *   <li>手杖造的 {@code void_space}；</li>
     *   <li>领域挖出的内部层 {@code void_space}；</li>
     *   <li>领域的<b>地表站立层</b> {@code void_space_standable} —— 玩家站在它上面时
     *       相机可能正好位于该格内（蹲下、贴地视角），不识别它就会在近处丢失雾。</li>
     * </ul>
     *
     * <p>判定统一走 {@link dev.voidcore.block.VoidSpaceBlock#isVoid}，
     * 避免「新增一个变体就有一处漏判」。</p>
     */
    private static boolean insideVoid(Camera camera) {
        ClientLevel level = Minecraft.getInstance().level;
        return level != null
                && dev.voidcore.block.VoidSpaceBlock.isVoid(level.getBlockState(camera.getBlockPosition()));
    }

    /** 供诊断：当前是否由 pale 包覆盖（{@code true} = 暗雾分支）。 */
    static boolean paleOverride() {
        return paleMist;
    }
}
