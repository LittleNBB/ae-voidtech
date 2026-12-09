package dev.voidcore.client;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;

import dev.voidcore.VoidCore;
import dev.voidcore.armor.net.VoidPortalClientMirror;
import dev.voidcore.logic.PortalPerspective;
import dev.voidcore.logic.VoidPortalRules;
import dev.voidcore.mixin.LevelRendererInvoker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector4f;

/**
 * 虚空门对的<b>可见门体 + 对端透视</b>渲染器。
 *
 * <h2>本次实现的是什么</h2>
 *
 * <p><b>基于已编译 chunk section 的非重入离屏渲染</b>：为本模组的门对各持有一张
 * {@link TextureTarget}（离屏 framebuffer），在 {@code AFTER_TRANSLUCENT_BLOCKS} 阶段把相机
 * 临时搬到「对端门」的位置，通过 Mixin {@link LevelRendererInvoker} 调用
 * {@code LevelRenderer#renderSectionLayer}，把<b>已经编译好的区块顶点缓冲</b>按对端相机的
 * 视角重画一遍，最后把这张贴图<b>只贴在门面四边形内</b>（几何即遮罩，绝不铺满全屏）。</p>
 *
 * <p>只渲染 {@code RenderType.solid()} / {@code cutoutMipped()} / {@code cutout()} 三个方块层
 * —— <b>不含实体、粒子、天空、天气</b>。也<b>绝不</b>调用 {@code LevelRenderer#renderLevel}
 * （那条路会重跑 setupRender、重建 visibleSections、改动 {@code translucentTarget} 等一堆内部
 * 状态，且无法在一帧内安全收尾），更不替换 {@code Minecraft#mainRenderTarget}
 * （它是 {@code private final}，替换它等于把整幅画面交给一次实验）。</p>
 *
 * <h2>首版渲染范围</h2>
 *
 * <ul>
 *   <li><b>画面里没有实体、粒子、天空、天气、云。</b>只重画 chunk section 的三层方块。玩家在
 *       对端贴图里看不到生物、掉落物、雨雪和天空；这些像素是离屏画布清屏时的底色
 *       （取当前雾色），所以远景看起来是一片与地平线同色的空白，而不是「缺一块」。</li>
 *   <li><b>雾沿用主视角参数。</b>雾的起止/颜色来自 {@code RenderSystem} 上当前这套值，
 *       没有按对端相机重算，所以门对两端距离差很大时，对端画面的远景会偏亮或偏暗。</li>
 *   <li><b>对端画面只包含当前客户端已加载的区块。</b>相机视锥按对端位置筛选已加载区块，
 *       不会在透视渲染过程中请求新的区块加载。</li>
 *   <li><b>Fabulous 图形模式下的二次渲染链未接管。</b>该模式下 {@code translucent}/{@code particles}
 *       等 RenderType 会把输出切到各自的 target，本实现只做「主 target ↔ 本门对 target」的绑定切换，
 *       没有跟随那条链，因此 Fabulous 下画面可能与主场景亮度/透明度不一致。</li>
 *   <li><b>离屏渲染会再次派发阶段事件。</b>{@code renderSectionLayer} 内部会重新触发
 *       {@code AFTER_SOLID_BLOCKS} / {@code AFTER_CUTOUT_*} 等阶段，本类用静态 {@code rendering}
 *       守卫<b>只对本类</b>生效；其他模组在这些阶段画的几何会被重复画到离屏贴图上，
 *       而它们自己的离屏渲染（若有）也可能被多吃一次 CPU。</li>
 *   <li><b>没有模板缓冲。</b>遮罩就是门面四边形本身：画面严格限制在四边形内，但四边形以外
 *       不会出现对端内容，四边形内部也不会做深度剔除（对端贴图是「透过玻璃门看到的一幅画」）。</li>
 *   <li><b>性能：</b>每个进入主相机视锥的门面都会额外离屏重画三层区块，不要求准星中心射线命中门洞。</li>
 * </ul>
 *
 * <h2>为什么只画自己的门</h2>
 *
 * <p>{@link VoidPortalClientMirror} 是「谁的门同步给了谁」的结果，服务端只把玩家自己的门对
 * 推给他（{@code sendToPlayer}）。这里再判一次 {@code owner == 本地玩家 UUID} 是<b>防御性</b>的：
 * 将来若有人改成广播，别的玩家的门也不会突然出现在你的世界里 —— 那种「隐形门把人传送走」的
 * 体验是最容易被当成服务端 bug 的。</p>
 *
 * <h2>为什么必须有静态 {@code rendering} 守卫</h2>
 *
 * <p>{@code renderSectionLayer} 在方法末尾会再派发一次 {@code RenderLevelStageEvent}。
 * 本实现只传 solid / cutoutMipped / cutout，它们派发的是 {@code AFTER_SOLID_BLOCKS} /
 * {@code AFTER_CUTOUT_*} —— 本类在那几个阶段本来就会提前返回，所以<b>当前这条路径并不会递归</b>。
 * 守卫真正防的是「将来有人顺手加了 {@code translucent()}」：那个 RenderType 派发的正是
 * {@code AFTER_TRANSLUCENT_BLOCKS}，与我们的入口同一阶段，没有守卫就会「派发 → 再离屏渲染 →
 * 再派发」无限套下去，表现为渲染线程栈溢出、客户端直接退出。</p>
 *
 * <p>把它写成无条件守卫而不是靠注释提醒：这类事故的代价（客户端崩溃）与守卫的成本（一个布尔）
 * 完全不对等。守卫在<b>进入方法的第一刻</b>置位、在 {@code finally} 复位，任何嵌套调用看到
 * true 立刻返回。</p>
 *
 * <h2>为什么必须 try / finally 包住 push-pose 与 framebuffer 绑定</h2>
 *
 * <p>{@code PoseStack} 是<b>整个渲染线程共用的一摞矩阵</b>。本方法若在中途抛出异常而不 pop，
 * 那层平移会一直留在栈上，之后所有依赖它的绘制（方块、实体、其他模组）都会整体偏移 ——
 * 表现为「整个世界向右下角歪了」，而崩溃日志里只有本方法那一行，看不出是它污染的。
 * framebuffer 绑定同理：把主 target 换回来这一步漏掉，主画面会一直往离屏贴图上画，
 * 屏幕上就只剩一张不动的旧图。所以 <b>push 之后的第一件事就是 try，恢复写在 finally 里</b>，
 * 这不是风格问题，是硬要求。</p>
 */
@EventBusSubscriber(modid = VoidCore.MODID, value = Dist.CLIENT)
public final class VoidPortalRenderer {

    /** 门面半宽（格）：比触发盒的 {@code TRIGGER_HALF_WIDTH} 略窄，贴住视觉上的门洞。 */
    private static final double DOOR_HALF_WIDTH = 0.7D;

    /** 门面高度（格）：略高于触发盒，让门看起来比「能进的洞」高一点，视觉上更像通道而非洞。 */
    private static final double DOOR_HEIGHT = 2.2D;

    /** 透视不可用时的暗色兜底，只短暂标记开口，不铺白雾遮住门洞。 */
    private static final float FACE_RED = 0.10F;
    private static final float FACE_GREEN = 0.12F;
    private static final float FACE_BLUE = 0.18F;
    private static final float FACE_ALPHA = 0.16F;

    /** 门洞边缘的雾带颜色：降低亮度和不透明度，避免过于刺眼的发光相框感。 */
    private static final float MIST_RED = 0.65F;
    private static final float MIST_GREEN = 0.78F;
    private static final float MIST_BLUE = 0.95F;
    private static final float MIST_ALPHA = 0.45F;
    private static final double MIST_WIDTH = 0.12D;

    /**
     * 门面 RenderType：无贴图纯色四边形。
     *
     * <p>逐项说明每颗 shard 为什么在那里，删任何一个都会坏掉一种情况：</p>
     * <ul>
     *   <li>{@code POSITION_COLOR_SHADER}：顶点只有位置与颜色，必须配不读贴图、不读光照的着色器。</li>
     *   <li>{@code TRANSLUCENT_TRANSPARENCY}：alpha 0.22 要混色。缺了它，颜色写入时不混合，
     *       门面会变成不透明的雾白板子。</li>
     *   <li>{@code LEQUAL_DEPTH_TEST}：门后的方块要能挡住门（被埋住时不该透出来），
     *       同时门自己不写深度（见下一项），所以前后两扇门不会互相剔除。</li>
     *   <li>{@code NO_CULL}：玩家会走到门背后。背面剔除会让门从某一侧看突然消失。</li>
     *   <li>{@code COLOR_WRITE}：只写颜色、不写深度。若写深度，之后画的半透明物
     *       （水、玻璃、其他模组的效果）经过门面位置时会被深度测试误剔。</li>
     * </ul>
     */
    private static final RenderType FACE = RenderType.create(
            "voidcore_void_portal_face", DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS, 1536,
            RenderType.CompositeState.builder()
                    .setShaderState(RenderStateShard.POSITION_COLOR_SHADER)
                    .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                    .setDepthTestState(RenderStateShard.LEQUAL_DEPTH_TEST)
                    .setCullState(RenderStateShard.NO_CULL)
                    .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                    .createCompositeState(false));

    /**
     * 对端场景贴图层：有贴图、带颜色的四边形。
     *
     * <p>顶点格式必须是 {@code POSITION_TEX_COLOR}（位置 + UV + 颜色），
     * 与之配套的着色器是 {@code position_tex_color}。这层贴在门面多边形<b>之内</b>，
     * 四边形顶点就是门面四角，因此绝不会铺满视口。</p>
     *
     * <p>纹理槽 0 的绑定由 {@code RenderSystem.setShaderTexture(0, int)} 在绘制前临时设为
     * 离屏贴图的颜色纹理 id，绘制后在 {@code finally} 里还原（见 {@link VoidPortalRenderer#onRenderStage}）。</p>
     */
    private static final RenderType REMOTE_SCENE = RenderType.create(
            "voidcore_void_portal_remote_scene", DefaultVertexFormat.POSITION_TEX_COLOR,
            VertexFormat.Mode.QUADS, 1536,
            RenderType.CompositeState.builder()
                    .setShaderState(new RenderStateShard.ShaderStateShard(GameRenderer::getPositionTexColorShader))
                    .setTextureState(RenderStateShard.NO_TEXTURE)
                    .setTransparencyState(RenderStateShard.NO_TRANSPARENCY)
                    .setDepthTestState(RenderStateShard.LEQUAL_DEPTH_TEST)
                    .setCullState(RenderStateShard.NO_CULL)
                    .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                    .createCompositeState(false));

    private static final RenderType MIST = RenderType.create(
            "voidcore_void_portal_mist", DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS, 1536,
            RenderType.CompositeState.builder()
                    .setShaderState(RenderStateShard.POSITION_COLOR_SHADER)
                    .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                    .setDepthTestState(RenderStateShard.LEQUAL_DEPTH_TEST)
                    .setCullState(RenderStateShard.NO_CULL)
                    .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                    .createCompositeState(false));

    /**
     * 重入守卫：见类注释「为什么必须有静态 rendering 守卫」。
     *
     * <p>只在渲染线程读写（客户端主线程 == 渲染线程），因此不需要 volatile。
     * 置位与复位都在 {@code try / finally} 里完成，异常路径也一定会复位。</p>
     */
    private static boolean rendering;

    /** A 端门对应的离屏 target（把「从 A 门看 B 门」的画面渲染到这里）。 */
    private static TextureTarget targetA;

    /** B 端门对应的离屏 target（把「从 B 门看 A 门」的画面渲染到这里）。 */
    private static TextureTarget targetB;

    /** 失败日志只打一次的开关：渲染线程上每帧打一条会把日志刷爆，反而盖掉真正有用的那一条。 */
    private static boolean failureLogged;

    private VoidPortalRenderer() {
    }

    /**
     * 在「半透明方块之后」这一阶段画出自己的门对。
     *
     * <p>为什么是这个阶段而不是 {@code AFTER_SOLID_BLOCKS}：门面本身是半透明的，
     * 它必须画在水、玻璃、树叶这些半透明方块<b>之后</b>，否则那些方块稍后绘制时
     * 会把门面覆盖掉一半，看上去像门被切碎。选 {@code AFTER_TRANSLUCENT_BLOCKS} 时
     * 深度缓冲里已经有完整的世界深度，门面既能被墙挡住，又能盖在它后面的水面上。</p>
     *
     * @param event 世界渲染阶段事件
     */
    @SubscribeEvent
    public static void onRenderStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return;
        }
        if (rendering) {
            // 嵌套调用：本类是离屏渲染发起的那个 (renderSectionLayer 末尾会再派发一次阶段事件)。
            // 这里必须直接返回，否则每层嵌套都会再开一次离屏渲染，最终栈溢出把客户端带走。
            return;
        }

        rendering = true;
        try {
            renderPortalScene(event);
        } catch (Throwable throwable) {
            // 渲染线程上任何未捕获异常都会让客户端直接退出，所以这里一律吞掉并降级。
            logFailureOnce(throwable);
        } finally {
            // 硬要求：守卫必须复位，否则门「一帧之后再也不画了」而且没有任何报错。
            rendering = false;
        }
    }

    /**
     * 真正的工作函数：判定门是否在视锥内 → 离屏渲染 → 门面贴对端场景 → 绘制白雾边缘。
     *
     * <p>拆出来的目的是让 {@link #onRenderStage} 的 try / finally 足够短 —— 守卫的置位与复位
     * 之间只隔一层调用，任何退出路径都不会漏掉复位。</p>
     */
    private static void renderPortalScene(RenderLevelStageEvent event) {
        VoidPortalClientMirror.View view = VoidPortalClientMirror.get();
        if (view == null) {
            // 没有门。view == null 本身就是「没有门」的唯一表示，不再另设布尔。
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) {
            // 还没进世界（主菜单、加载中）。没有本地玩家就没有「我的门」这个概念。
            return;
        }
        if (!minecraft.player.getUUID().equals(view.owner())) {
            // 别人的门不画，理由见类注释。
            // 写成「本地方 equals owner」而不是反过来：owner 若为 null（服务端漏填），
            // 这样调用只会返回 false 并安全退出，而不是抛 NPE 把整个渲染线程带走。
            return;
        }
        if (!minecraft.level.dimension().location().toString().equals(view.dimension())) {
            return;
        }

        // ---- 1. 几何：把门对转成纯几何层认识的 Door，并判断能不能做对端透视 ----
        PortalPerspective.Door doorA = tryDoor(view.ax(), view.ay(), view.az(), view.aYaw());
        PortalPerspective.Door doorB = tryDoor(view.bx(), view.by(), view.bz(), view.bYaw());
        boolean pairRenderable = doorA != null && doorB != null
                && PortalPerspective.isRenderablePair(doorA, doorB);

        // 玩家眼睛位姿：partialTick 取「游戏时间增量」那一版，与相机同步（不是 wall clock 版）。
        PortalPerspective.Pose eye = tryEyePose(minecraft, event);

        // 使用当前主相机视锥裁掉屏幕外的门，不再要求准星中心射线穿过门洞。
        // 这样玩家从门洞边缘看过去时仍能看到对端场景，且画面只在对应门面可见时更新。
        boolean visibleA = pairRenderable && isVisible(event, doorA);
        boolean visibleB = pairRenderable && isVisible(event, doorB);

        // 事件给的矩阵：这是「相机旋转，不含平移」的那一份，与我们写进顶点的
        // 「世界坐标 - 相机位置」正好互补。拷贝一份，避免下游 setDefaultUniforms 之外的地方误改原对象。
        Matrix4f projection = event.getProjectionMatrix() != null
                ? new Matrix4f(event.getProjectionMatrix()) : null;
        Matrix4f cameraModelView = event.getModelViewMatrix() != null
                ? new Matrix4f(event.getModelViewMatrix()) : null;

        // ---- 2. 离屏渲染：门对两端各做一次（A 看 B、B 看 A）----
        // 必须在把任何几何写进主画面之前做完：BatchBuffer 一旦开始收本帧的顶点，
        // 中途切 framebuffer 会让那一批顶点落到错的画布上。
        boolean readyA = false;
        boolean readyB = false;
        if (eye != null && projection != null) {
            int width = minecraft.getWindow().getWidth();
            int height = minecraft.getWindow().getHeight();
            if (width > 0 && height > 0) {
                if (visibleA) {
                    readyA = renderCounterpartSafely(minecraft, true, doorA, doorB, eye, projection, width, height);
                }
                if (visibleB) {
                    readyB = renderCounterpartSafely(minecraft, false, doorB, doorA, eye, projection, width, height);
                }
            }
        }

        // ---- 3. 取矩阵栈：这一阶段<b>拿不到共享栈</b>，必须自己兜底 ----
        // 依据：AFTER_TRANSLUCENT_BLOCKS 是在 LevelRenderer#renderSectionLayer(RenderType, ...)
        // 里派发的，那边调的是 ClientHooks#dispatchRenderStage(RenderType, ...)，
        // 而该重载传入的是 <b>null</b> 的 PoseStack。NeoForge 的构造器目前会把 null 换成
        // 一个新的空栈，所以这里通常拿到的是「可安全使用的空栈」；仍按老风格判空，
        // 以防将来某个版本又回到传 null 的写法。
        PoseStack sharedPoses = event.getPoseStack();
        PoseStack poses = sharedPoses != null ? sharedPoses : new PoseStack();
        if (sharedPoses == null) {
            // modelViewMatrix 同样可能为 null：对 null 矩阵调 mulPose 抛出的 NPE 会带走整个客户端
            // （渲染线程崩 = 客户端退出，不是「这一帧看不见门」那么轻）。
            // 宁可退化成单位矩阵：门不随视角旋转、看起来是歪的，但画面还在。
            Matrix4f modelView = event.getModelViewMatrix();
            if (modelView != null) {
                poses.mulPose(modelView);
            }
        }
        Vec3 camera = event.getCamera().getPosition();

        // 取缓冲源：Minecraft#renderBuffers 是 <b>private 字段</b>，不能直接读，
        // 读它会编译失败。公开入口是同名的访问器 Minecraft#renderBuffers()，
        // 再由 RenderBuffers#bufferSource() 取到 MultiBufferSource.BufferSource。
        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();

        poses.pushPose();
        try {
            // 顶点坐标是「相对相机的世界坐标」：把整栈原点平移到相机（取负号），
            // 于是下面直接用世界坐标写顶点即可。不这么平移，门会随视角一起飞。
            // 偏移量用 double 传入，避免在大坐标（万格外）下 float 精度不足让门抖动。
            poses.translate(-camera.x, -camera.y, -camera.z);

            // 门洞只画对端贴图。渲染不可用时使用低亮度色调兜底，不叠加白雾面。
            // 逐端 try / catch：一端失败不该把另一端一起吞掉。
            // 两端分别按自己的主视锥可见性更新，周边视角不会因为准星偏离而丢失透视。
            boolean drewA = false;
            boolean drewB = false;
            if (readyA && targetA != null && cameraModelView != null && projection != null) {
                try {
                    drewA = drawPerspectiveFace(poses, doorA, targetA, cameraModelView, projection, minecraft);
                } catch (Throwable throwable) {
                    discardTesselator();
                    logFailureOnce(throwable);
                }
            }
            if (readyB && targetB != null && cameraModelView != null && projection != null) {
                try {
                    drewB = drawPerspectiveFace(poses, doorB, targetB, cameraModelView, projection, minecraft);
                } catch (Throwable throwable) {
                    discardTesselator();
                    logFailureOnce(throwable);
                }
            }

            if (!drewA && visibleA) {
                VertexConsumer fallback = buffers.getBuffer(FACE);
                drawFace(poses, fallback, view.ax(), view.ay(), view.az(), view.aYaw());
                buffers.endBatch(FACE);
            }
            if (!drewB && visibleB) {
                VertexConsumer fallback = buffers.getBuffer(FACE);
                drawFace(poses, fallback, view.bx(), view.by(), view.bz(), view.bYaw());
                buffers.endBatch(FACE);
            }

            VertexConsumer mist = buffers.getBuffer(MIST);
            if (visibleA) {
                drawMistFrame(poses, mist, doorA);
            }
            if (visibleB) {
                drawMistFrame(poses, mist, doorB);
            }
            buffers.endBatch(MIST);
        } finally {
            // 硬要求：矩阵不恢复会让整个世界渲染错位，见类注释。
            poses.popPose();
        }
    }

    /**
     * 渲染一端门的对端场景，并把异常挡在这一端之内。
     *
     * @param forA  {@code true} 表示重画「A 端门看到的 B 端场景」，结果存进 {@link #targetA}
     * @return 成功写进离屏 target 返回 {@code true}
     */
    private static boolean renderCounterpartSafely(Minecraft minecraft, boolean forA,
                                                   PortalPerspective.Door from, PortalPerspective.Door to,
                                                   PortalPerspective.Pose eye, Matrix4f projection,
                                                   int width, int height) {
        try {
            TextureTarget target = prepareTarget(forA ? targetA : targetB, width, height);
            if (forA) {
                targetA = target;
            } else {
                targetB = target;
            }
            renderCounterpartScene(minecraft, target, from, to, eye, projection);
            return true;
        } catch (Throwable throwable) {
            logFailureOnce(throwable);
            return false;
        } finally {
            // 兜底再绑一次主 target。必要性不是「洁癖」：{@link #prepareTarget} 里的
            // destroyBuffers() 会把 framebuffer 解绑到 <b>0</b>（那是默认 FBO，不是
            // mainRenderTarget），而它发生在 renderCounterpartScene 的 try 之前 ——
            // 若那之间任何一行抛异常（例如 throughDoor 遇到坏位姿），内层 finally 根本还没开始，
            // 主画面就会一直画到默认 FBO 上，表现为「屏幕冻结在最后一帧」。
            // bindWrite 是幂等的，多绑一次没有代价。
            minecraft.getMainRenderTarget().bindWrite(true);
        }
    }

    /**
     * 把「从 {@code to} 门看出去」的画面渲染到 {@code target}。
     *
     * <p>关键点全部与 vanilla 对齐，任何一处不同都会得到一张莫名其妙的图：</p>
     * <ol>
     *   <li>先 {@code clear(...)} 再<b>重新</b> {@code bindWrite(true)}：{@code RenderTarget#clear}
     *       自己会 bind 一次、清完再 <b>unbind</b>（解绑到默认 FBO 0），所以清完之后必须重新绑回来。</li>
     *   <li>{@code modelView} 必须用<b>对端相机</b>的 yaw / pitch 现算（相机旋转公式照抄
     *       {@code Camera#setRotation} 与 {@code GameRenderer#renderLevel}），不能用事件给的那份，
     *       否则画面还是从玩家眼睛看出去的。</li>
     *   <li>只画 solid / cutoutMipped / cutout 三层。{@code translucent()} 会改动
     *       {@code LevelRenderer} 内部的水下排序状态（{@code xTransparentOld} 等），
     *       在离屏里跑一遍会让主视角的半透明排序错位，画面出现闪烁。</li>
     *   <li>{@code finally} 里一定要把主 target 绑回来（顺带恢复 viewport），
     *       否则后续所有绘制都落在这张离屏贴图上。</li>
     * </ol>
     */
    private static void renderCounterpartScene(Minecraft minecraft, TextureTarget target,
                                               PortalPerspective.Door from, PortalPerspective.Door to,
                                               PortalPerspective.Pose eye, Matrix4f projection) {
        RenderSystem.assertOnRenderThread();

        // 对端相机位姿：把「玩家在 from 处的视角」整体搬到 to 处，yaw 差与位置差都由几何层算好。
        PortalPerspective.Pose counterpart = PortalPerspective.throughDoor(eye, from, to);

        // 相机旋转（只含旋转，不含平移）：顶点坐标本身就是相对对端相机的，平移不需要出现在矩阵里。
        Quaternionf rotation = new Quaternionf().rotationYXZ(
                (float) Math.PI - counterpart.yaw() * (float) (Math.PI / 180.0),
                -counterpart.pitch() * (float) (Math.PI / 180.0),
                0.0F);
        Matrix4f modelView = new Matrix4f().rotation(rotation.conjugate(new Quaternionf()));

        // renderSectionLayer 内部会经 RenderType.setupRenderState() 改掉两个全局状态：
        // 当前着色器（rendertype_solid / cutout）与贴图槽 0（方块图集）。它收尾时只 clear()
        // 程序、并不把这两项换回来，所以这里手工存一份，finally 里原样还原。
        // 不还原的后果不是崩溃，而是「本帧之后任何没自己设 slot0 的绘制都可能采到方块图集」，
        // 表现为某些 GUI 元素或特效贴图莫名其妙变成一块地形。
        ShaderInstance shaderBefore = RenderSystem.getShader();
        int slotZeroBefore = RenderSystem.getShaderTexture(0);

        LevelRendererInvoker renderer = (LevelRendererInvoker) minecraft.levelRenderer;

        // ---- 用<b>对端视锥</b>重建可见集合 ---------------------------------------
        // renderSectionLayer 迭代的是 visibleSections，而它按主视角视锥算出来。
        // 直接沿用会让「从对端看可见、但主视角不可见」的区块不参与绘制 ——
        // 门里就会出现大块空洞（近处有墙、远处地面缺失）。所以这里临时换成
        // 「按对端视锥从全量 ViewArea.sections 筛出的集合」，finally 里原样放回。
        //
        // 为什么不用 setupRender：它会 invalidate / update 共享遮挡图、刷新 prevCam* 缓存，
        // 每帧把相机在两端之间搬一次会让遮挡图持续判定为「在动」而反复全量重建（持续掉帧），
        // 且主视角的可见集合也会跟着漂 —— 没有能真正还原的 finally。
        ObjectArrayList<SectionRenderDispatcher.RenderSection> visible = renderer.voidcore$visibleSections();
        ObjectArrayList<SectionRenderDispatcher.RenderSection> visibleBackup =
                new ObjectArrayList<>(visible);

        // 对端视锥：与上面 modelView / projection 同一套矩阵，位置取对端相机。
        Frustum counterpartFrustum = new Frustum(modelView, projection);
        counterpartFrustum.prepare(counterpart.x(), counterpart.y(), counterpart.z());

        ViewArea viewArea = renderer.voidcore$viewArea();

        target.bindWrite(true);
        try {
            if (viewArea != null && viewArea.sections != null) {
                visible.clear();
                for (SectionRenderDispatcher.RenderSection section : viewArea.sections) {
                    if (section != null && counterpartFrustum.isVisible(section.getBoundingBox())) {
                        visible.add(section);
                    }
                }
            }

            // 清成雾色而不是默认的白+alpha0：没画到的像素（天空、实体）至少和远景同色，
            // 不会在门面里露出一块刺眼的白。
            float[] fog = RenderSystem.getShaderFogColor();
            target.setClearColor(fog[0], fog[1], fog[2], 1.0F);
            // ⚠ 顺序陷阱：RenderTarget#clear 内部是 bindWrite(true) → 清 → <b>unbindWrite()</b>，
            // 也就是说清完之后 framebuffer 被解绑到 <b>0</b>（默认 FBO），<b>不是</b>这张 target。
            // 若「先 bind 再 clear」然后就画，所有几何会落到默认 FBO（屏幕上）而不是离屏贴图，
            // 结果是一片空白的同时把主画面涂花。所以清完之后必须<b>重新绑定</b>一次。
            target.clear(Minecraft.ON_OSX);
            target.bindWrite(true);

            renderer.voidcore$renderSectionLayer(RenderType.solid(),
                    counterpart.x(), counterpart.y(), counterpart.z(), modelView, projection);
            // 与 vanilla 的 LevelRenderer#renderLevel 同款：cutoutMipped 那一层要在
            // 「按 mipmap 设置模糊」的状态下画，画完立刻恢复，否则树叶/草的边缘会出现
            // 与主视角不一致的锐边或糊边。setBlurMipmap 会记住旧状态，restore 撤销它。
            TextureAtlas blockAtlas = minecraft.getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS);
            blockAtlas.setBlurMipmap(false, minecraft.options.mipmapLevels().get() > 0);
            try {
                renderer.voidcore$renderSectionLayer(RenderType.cutoutMipped(),
                        counterpart.x(), counterpart.y(), counterpart.z(), modelView, projection);
            } finally {
                blockAtlas.restoreLastBlurMipmap();
            }
            renderer.voidcore$renderSectionLayer(RenderType.cutout(),
                    counterpart.x(), counterpart.y(), counterpart.z(), modelView, projection);
        } finally {
            visible.clear();
            visible.addAll(visibleBackup);
            // 恢复着色器与贴图槽：见上面的说明。
            if (shaderBefore != null) {
                RenderSystem.setShader(() -> shaderBefore);
            }
            RenderSystem.setShaderTexture(0, slotZeroBefore);
            // 硬要求：不绑回主 target，主画面就再也不更新了（屏幕冻结在最后一帧）。
            minecraft.getMainRenderTarget().bindWrite(true);
        }
    }

    /**
     * 取得（必要时重建）一张与窗口同尺寸的离屏 target。
     *
     * <p>尺寸变化时必须 {@code destroyBuffers()} 再新建：{@code RenderTarget} 的尺寸字段虽然公开，
     * 但直接改它们不会重新分配 GL 纹理，结果是「贴图还是旧大小、画布以为是新大小」，
     * 表现为门面里只有一小块画面或整个发黑。</p>
     */
    private static TextureTarget prepareTarget(TextureTarget current, int width, int height) {
        if (current != null && current.width == width && current.height == height) {
            return current;
        }
        if (current != null) {
            current.destroyBuffers();
        }
        return new TextureTarget(width, height, true, Minecraft.ON_OSX);
    }

    /**
     * 把 {@code target} 的贴图<b>只画在门面四边形内</b>。
     *
     * <p>UV 计算：把门面四角的世界坐标（相对相机）分别变换到 NDC，
     * 再把 NDC 映射成纹理坐标 {@code u = (ndcX+1)/2, v = (ndcY+1)/2}。
     * 这样门面恰好采样到「它自己在屏幕上对应的那一块」离屏纹理，
     * 不再把整张 1920×1080 纹理压缩进门面四边形（"TV 屏幕"效果）。</p>
     *
     * <p>完成透视贴图后，紧接着用 {@code colorMask(false)/depthMask(true)} 重画一遍门面，
     * 把门面深度写进深度缓冲（IP §3.4 "深度写回"）。这样门前的水、玻璃等半透明方块
     * 在深度测试时能正确遮挡门面，不会穿透或不正确地被门面压覆。</p>
     *
     * @return 画成功返回 {@code true}；贴图未就绪 / 着色器未加载返回 {@code false}（调用方绘制暗色兜底）
     */
    private static boolean drawPerspectiveFace(PoseStack poses, PortalPerspective.Door door,
                                               TextureTarget target, Matrix4f cameraModelView,
                                               Matrix4f projection, Minecraft minecraft) {
        int textureId = target.getColorTextureId();
        if (textureId <= 0) {
            // 还没建出纹理（或被重建掉了）。交给暗色门洞兜底。
            return false;
        }
        if (GameRenderer.getPositionTexShader() == null) {
            // 着色器还没加载完（进世界第一帧常见）。同样交给暗色门洞兜底。
            return false;
        }

        // 保存现场：这三项都是全局状态，漏恢复会让后面的 GUI / 世界渲染跟着变（例如整个画面不再写深度）。
        ShaderInstance previousShader = RenderSystem.getShader();
        int previousSlotZero = RenderSystem.getShaderTexture(0);
        ShaderInstance shader = null;
        boolean drew = false;
        try {
            RenderSystem.setShader(GameRenderer::getPositionTexShader);
            shader = RenderSystem.getShader();
            if (shader == null) {
                return false;
            }

            // 先让 slot0 指向离屏贴图，再 setDefaultUniforms —— 后者会把 Sampler0..11 从
            // RenderSystem 的 slot 表里抄一遍，顺序反了我们的贴图就会被它覆盖掉。
            RenderSystem.setShaderTexture(0, textureId);
            shader.setDefaultUniforms(VertexFormat.Mode.QUADS, cameraModelView, projection,
                    minecraft.getWindow());
            // 两个名字都设：position_tex 的采样器在 1.21.1 叫 Sampler0，
            // 而面板/blit 那一系叫 DiffuseSampler，写错名字不会崩、只会画出别的贴图。
            shader.setSampler("Sampler0", textureId);
            shader.setSampler("DiffuseSampler", textureId);
            shader.apply();

            // 只读深度、不写深度：门面贴图本身不参与深度缓冲，
            // 深度写回由下面单独的第二遍 pass 完成（IP §3.4）。
            RenderSystem.enableBlend();
            RenderSystem.depthMask(false);

            double[][] corners = PortalPerspective.frameCorners(door, DOOR_HALF_WIDTH, DOOR_HEIGHT);

            // ---- 计算每个门角的 NDC-based UV -----------------------------------------
            // 把角点从世界坐标（已减去相机位置，由 poses 的平移承担）变换进 NDC：
            //   1. poses.last().pose() 包含平移(-camera)，把角点转为相对相机坐标
            //   2. cameraModelView 是相机旋转矩阵（无平移）
            //   3. projection 是投影矩阵
            // 组合后 ndc = projection × cameraModelView × (corner - camera)
            // framebuffer 原点在左下，y 轴朝上，与 NDC 方向相同，不需要翻转 V。
            // U/V 经透视除法后 ∈ [-1, 1]，映射到 [0, 1]: u=(x+1)/2, v=(y+1)/2。
            Matrix4f mvp = new Matrix4f(projection).mul(cameraModelView);
            // poses 的平移已把世界坐标转为相对相机坐标（see renderPortalScene translate）
            // 我们需要的是 mvp × (corner - camera)，而 poses.last().pose() 包含那个平移
            // 所以先乘 poses 再乘 mvp 等价于 mvp × M_pose × corner
            Matrix4f fullMvp = new Matrix4f(mvp).mul(poses.last().pose());

            float[] uvs = new float[8]; // [u0,v0, u1,v1, u2,v2, u3,v3] 对应 LB/RB/RT/LT
            for (int i = 0; i < 4; i++) {
                Vector4f v = new Vector4f(
                        (float) corners[i][0],
                        (float) corners[i][1],
                        (float) corners[i][2],
                        1.0F);
                v.mul(fullMvp);
                float w = v.w();
                if (Math.abs(w) < 1.0E-6F) {
                    // 角点在相机近平面后或正好在相机上，无法做透视除法，退出
                    return false;
                }
                uvs[i * 2]     = (v.x() / w + 1.0F) * 0.5F;  // u
                uvs[i * 2 + 1] = (v.y() / w + 1.0F) * 0.5F;  // v
            }

            Tesselator tesselator = Tesselator.getInstance();
            BufferBuilder buffer = tesselator.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
            PoseStack.Pose pose = poses.last();
            // 左下 → 右下 → 右上 → 左上，使用 NDC 推算出的 UV 而非硬编码 0/1。
            addTexturedVertex(buffer, pose, corners[PortalPerspective.CORNER_LEFT_BOTTOM],  uvs[0], uvs[1]);
            addTexturedVertex(buffer, pose, corners[PortalPerspective.CORNER_RIGHT_BOTTOM], uvs[2], uvs[3]);
            addTexturedVertex(buffer, pose, corners[PortalPerspective.CORNER_RIGHT_TOP],    uvs[4], uvs[5]);
            addTexturedVertex(buffer, pose, corners[PortalPerspective.CORNER_LEFT_TOP],     uvs[6], uvs[7]);

            MeshData mesh = buffer.buildOrThrow();
            BufferUploader.draw(mesh);
            drew = true;
        } finally {
            // 顺序与进入时相反：先结束着色器 / 还原深度与混合（本阶段后续的 clearRenderState
            // 也期望这两项是「开深度写、关混合」），再还原着色器对象与贴图槽。
            if (shader != null) {
                shader.clear();
            }
            RenderSystem.depthMask(true);
            RenderSystem.disableBlend();
            if (previousShader != null) {
                RenderSystem.setShader(() -> previousShader);
            }
            RenderSystem.setShaderTexture(0, previousSlotZero);
        }

        // ---- 深度写回 pass（IP §3.4）--------------------------------------------
        // 重画门面几何，只写深度、不写颜色。
        // 这样门面在深度缓冲里有了真实深度值，之后绘制的半透明方块（水、玻璃）
        // 能正确在门面上遮挡，不会穿透门或被门面意外压住。
        if (drew) {
            drawDepthWriteBack(poses, door);
        }
        return drew;
    }

    /**
     * 深度写回 pass：用门面几何只写深度缓冲，不改颜色缓冲。
     *
     * <p>对应 Immersive Portals §3.4 {@code restoreDepthOfPortalViewArea}：
     * 画完透视贴图后，把门面轮廓的真实深度写进深度缓冲，
     * 使后续半透明物（水、玻璃）的深度测试按门面实际位置进行。</p>
     */
    private static void drawDepthWriteBack(PoseStack poses, PortalPerspective.Door door) {
        ShaderInstance previousShader = RenderSystem.getShader();
        try {
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            ShaderInstance shader = RenderSystem.getShader();
            if (shader == null) {
                return;
            }

            // 只写深度，不写颜色
            RenderSystem.colorMask(false, false, false, false);
            RenderSystem.depthMask(true);
            // 使用 LEQUAL 深度测试，确保门面深度能被正确写入
            RenderSystem.enableDepthTest();
            shader.apply();

            double[][] corners = PortalPerspective.frameCorners(door, DOOR_HALF_WIDTH, DOOR_HEIGHT);
            Tesselator tesselator = Tesselator.getInstance();
            BufferBuilder buffer = tesselator.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            PoseStack.Pose pose = poses.last();
            // 写入不可见的顶点（alpha=0），仅目的是写深度
            buffer.addVertex(pose, (float) corners[PortalPerspective.CORNER_LEFT_BOTTOM][0],
                    (float) corners[PortalPerspective.CORNER_LEFT_BOTTOM][1],
                    (float) corners[PortalPerspective.CORNER_LEFT_BOTTOM][2]).setColor(0, 0, 0, 0);
            buffer.addVertex(pose, (float) corners[PortalPerspective.CORNER_RIGHT_BOTTOM][0],
                    (float) corners[PortalPerspective.CORNER_RIGHT_BOTTOM][1],
                    (float) corners[PortalPerspective.CORNER_RIGHT_BOTTOM][2]).setColor(0, 0, 0, 0);
            buffer.addVertex(pose, (float) corners[PortalPerspective.CORNER_RIGHT_TOP][0],
                    (float) corners[PortalPerspective.CORNER_RIGHT_TOP][1],
                    (float) corners[PortalPerspective.CORNER_RIGHT_TOP][2]).setColor(0, 0, 0, 0);
            buffer.addVertex(pose, (float) corners[PortalPerspective.CORNER_LEFT_TOP][0],
                    (float) corners[PortalPerspective.CORNER_LEFT_TOP][1],
                    (float) corners[PortalPerspective.CORNER_LEFT_TOP][2]).setColor(0, 0, 0, 0);

            MeshData mesh = buffer.buildOrThrow();
            BufferUploader.draw(mesh);
            shader.clear();
        } finally {
            // 还原颜色写入
            RenderSystem.colorMask(true, true, true, true);
            if (previousShader != null) {
                RenderSystem.setShader(() -> previousShader);
            }
        }
    }

    /** 往 QUADS 里写一个带 UV 的顶点（坐标是相对相机的世界坐标，由 pose 的平移负责）。 */
    private static void addTexturedVertex(BufferBuilder buffer, PoseStack.Pose pose,
                                          double[] corner, float u, float v) {
        buffer.addVertex(pose, (float) corner[0], (float) corner[1], (float) corner[2]).setUv(u, v);
    }

    /**
     * 清空 {@code Tesselator} 的共享缓冲。
     *
     * <p>只在「贴图绘制中途抛异常」之后调用：那时 BufferBuilder 可能停在半写状态，
     * 共享的 {@code ByteBufferBuilder} 里留着半截顶点，下一次 {@code begin} 会接着写，
     * 画出一些无法解释的三角形。清空是唯一安全的重置。</p>
     */
    private static void discardTesselator() {
        try {
            Tesselator.getInstance().clear();
        } catch (Throwable ignored) {
            // 连 Tesselator 都还没初始化时（极早期帧）什么都不做：清不了也没有残留。
        }
    }

    /**
     * 尝试构造一扇门；服务端送来的坐标/朝向只要有非有限值就返回 {@code null}。
     *
     * <p>{@link PortalPerspective.Door} 的构造器会用 {@code IllegalArgumentException} 拒绝 NaN，
     * 而这里需要「拒绝但不中断本帧渲染」—— 一扇坏门不该让另一扇门和边框也消失。</p>
     */
    private static PortalPerspective.Door tryDoor(double x, double y, double z, float yaw) {
        try {
            return new PortalPerspective.Door(x, y, z, yaw);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    /** 取玩家眼睛位姿；partialTick 取游戏时间增量版本，与相机保持同步。 */
    private static PortalPerspective.Pose tryEyePose(Minecraft minecraft, RenderLevelStageEvent event) {
        if (minecraft.player == null) {
            return null;
        }
        try {
            float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
            Vec3 eye = minecraft.player.getEyePosition();
            return new PortalPerspective.Pose(eye.x, eye.y, eye.z,
                    minecraft.player.getViewYRot(partialTick), minecraft.player.getViewXRot(partialTick));
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    /** 失败只记一条日志：渲染线程每帧一条会把日志刷爆，反而盖掉真正起决定作用的那一条。 */
    private static void logFailureOnce(Throwable throwable) {
        if (failureLogged) {
            return;
        }
        failureLogged = true;
        VoidCore.LOGGER.warn("[voidcore] 虚空门对端透视渲染失败，已降级为暗色门洞与白雾边缘（本次运行只报告一次）", throwable);
    }

    /**
     * 画一扇门的<b>门面</b>（一个四边形）。
     *
     * <p>几何：以门底中心为原点，用 {@link VoidPortalRules#forward(double)} 取水平朝向
     * {@code (fx, fz)}，法线取 {@code (-fz, fx)}（朝向在水平面内转 90°）。门的左右两个底角
     * = 底点 ± 法线 × {@link #DOOR_HALF_WIDTH}，各自向上拉 {@link #DOOR_HEIGHT} 得到顶角。</p>
     *
     * <p>法线用「旋转 90°」而不是「再算一次三角函数」：两条轴必须<b>严格正交</b>，
     * 否则门面会随 yaw 出现肉眼可见的斜切，且宽度随朝向变化。</p>
     *
     * <p><b>必须紧跟 {@code buffers.endBatch(FACE)}</b>：{@code MultiBufferSource.BufferSource}
     * 只维护<b>一个</b>「共享缓冲」的 Builder。取 FRAME 的 buffer 时，内部会先把当前这个共享
     * Builder 提交掉（{@code endBatch(lastSharedType)}）—— 也就是说，
     * 先 {@code face = getBuffer(FACE)}、再 {@code mist = getBuffer(MIST)}、最后才写 face 的顶点，
     * 那些顶点会被写进<b>已经提交过的</b> Builder 里，结果是一个门面都不显示。
     * 唯一稳妥的顺序是「取一批 → 写完 → 立刻 endBatch」，本方法因此只画门面、只用一个 consumer。</p>
     *
     * @param poses 已平移到相机的矩阵栈
     * @param face  门面顶点消费者（QUADS）
     * @param x     门底中心 X
     * @param y     门底中心 Y
     * @param z     门底中心 Z
     * @param yaw   门朝向（度，MC 约定：0 面向 +Z）
     */
    private static void drawFace(PoseStack poses, VertexConsumer face,
                                 double x, double y, double z, float yaw) {
        double[] left = leftBase(x, z, yaw);
        double[] right = rightBase(x, z, yaw);
        double topY = y + DOOR_HEIGHT;

        PoseStack.Pose pose = poses.last();

        // 四个角按左下 → 右下 → 右上 → 左上绕一圈。NO_CULL 已开，绕序不影响可见性，
        // 但保持一致的顺序，透视贴图那一份才能复用同一份角点。
        face.addVertex(pose, (float) left[0], (float) y, (float) left[1])
                .setColor(FACE_RED, FACE_GREEN, FACE_BLUE, FACE_ALPHA);
        face.addVertex(pose, (float) right[0], (float) y, (float) right[1])
                .setColor(FACE_RED, FACE_GREEN, FACE_BLUE, FACE_ALPHA);
        face.addVertex(pose, (float) right[0], (float) topY, (float) right[1])
                .setColor(FACE_RED, FACE_GREEN, FACE_BLUE, FACE_ALPHA);
        face.addVertex(pose, (float) left[0], (float) topY, (float) left[1])
                .setColor(FACE_RED, FACE_GREEN, FACE_BLUE, FACE_ALPHA);
    }

    /** 只沿门洞四周绘制白雾带，内部保持透明，显示对端场景。 */
    private static void drawMistFrame(PoseStack poses, VertexConsumer mist, PortalPerspective.Door door) {
        double[][] corners = PortalPerspective.frameCorners(door, DOOR_HALF_WIDTH, DOOR_HEIGHT);
        double horizontalInset = MIST_WIDTH / (2.0D * DOOR_HALF_WIDTH);
        double[] leftBottomInner = interpolate(corners[0], corners[1], horizontalInset);
        double[] rightBottomInner = interpolate(corners[0], corners[1], 1.0D - horizontalInset);
        double[] leftTopInner = interpolate(corners[3], corners[2], horizontalInset);
        double[] rightTopInner = interpolate(corners[3], corners[2], 1.0D - horizontalInset);
        double bottomInnerY = door.y() + MIST_WIDTH;
        double topInnerY = door.y() + DOOR_HEIGHT - MIST_WIDTH;

        PoseStack.Pose pose = poses.last();
        addMistQuad(mist, pose, corners[0], leftBottomInner,
                withY(leftBottomInner, topInnerY), withY(corners[3], topInnerY));
        addMistQuad(mist, pose, rightBottomInner, corners[1], corners[2], withY(rightTopInner, topInnerY));
        addMistQuad(mist, pose, withY(leftBottomInner, door.y()), withY(rightBottomInner, door.y()),
                withY(rightBottomInner, bottomInnerY), withY(leftBottomInner, bottomInnerY));
        addMistQuad(mist, pose, withY(leftTopInner, topInnerY), withY(rightTopInner, topInnerY),
                corners[2], corners[3]);
    }

    private static double[] interpolate(double[] from, double[] to, double amount) {
        return new double[] {
                from[0] + (to[0] - from[0]) * amount,
                from[1] + (to[1] - from[1]) * amount,
                from[2] + (to[2] - from[2]) * amount,
        };
    }

    private static double[] withY(double[] point, double y) {
        return new double[] {point[0], y, point[2]};
    }

    private static void addMistQuad(VertexConsumer mist, PoseStack.Pose pose,
                                    double[] first, double[] second, double[] third, double[] fourth) {
        addMistVertex(mist, pose, first);
        addMistVertex(mist, pose, second);
        addMistVertex(mist, pose, third);
        addMistVertex(mist, pose, fourth);
    }

    private static void addMistVertex(VertexConsumer mist, PoseStack.Pose pose, double[] point) {
        mist.addVertex(pose, (float) point[0], (float) point[1], (float) point[2])
                .setColor(MIST_RED, MIST_GREEN, MIST_BLUE, MIST_ALPHA);
    }

    /**
     * 门面左侧底角（{@code x, z} 两个分量）。
     *
     * <p>法线 = 朝向在水平面内旋转 90°：{@code (-fz, fx)}。
     * 单独抽出来是为了让门面与边框<b>用同一份角点</b>——两处各算一遍迟早会有一处写错符号，
     * 表现为边框与门面错开半个门宽。</p>
     */
    private static double[] leftBase(double x, double z, float yaw) {
        double[] forward = VoidPortalRules.forward(yaw);
        return new double[] {x + forward[1] * DOOR_HALF_WIDTH, z - forward[0] * DOOR_HALF_WIDTH};
    }

    /** 门面右侧底角（{@code x, z} 两个分量），与 {@link #leftBase} 严格对称。 */
    private static double[] rightBase(double x, double z, float yaw) {
        double[] forward = VoidPortalRules.forward(yaw);
        return new double[] {x - forward[1] * DOOR_HALF_WIDTH, z + forward[0] * DOOR_HALF_WIDTH};
    }


    private static boolean isVisible(RenderLevelStageEvent event, PortalPerspective.Door door) {
        Frustum frustum = event.getFrustum();
        if (frustum == null) {
            return true;
        }
        AABB aperture = new AABB(
                door.x() - DOOR_HALF_WIDTH, door.y(), door.z() - DOOR_HALF_WIDTH,
                door.x() + DOOR_HALF_WIDTH, door.y() + DOOR_HEIGHT, door.z() + DOOR_HALF_WIDTH)
                .inflate(MIST_WIDTH);
        return frustum.isVisible(aperture);
    }
}
