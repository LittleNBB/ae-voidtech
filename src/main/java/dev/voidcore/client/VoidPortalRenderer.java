package dev.voidcore.client;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;

import dev.voidcore.VoidCore;
import dev.voidcore.armor.net.VoidPortalClientMirror;
import dev.voidcore.logic.PortalPerspective;
import dev.voidcore.mixin.LevelRendererInvoker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/** 绘制可见门的外侧透视、内侧虚空和两侧共用的立体雾边。 */
@EventBusSubscriber(modid = VoidCore.MODID, value = Dist.CLIENT)
public final class VoidPortalRenderer {

    /** 离屏区块绘制也会派发渲染阶段事件。 */
    private static boolean rendering;

    /** A 端门对应的离屏 target（把「从 A 门看 B 门」的画面渲染到这里）。 */
    private static TextureTarget targetA;

    /** B 端门对应的离屏 target（把「从 B 门看 A 门」的画面渲染到这里）。 */
    private static TextureTarget targetB;

    /** 失败日志只打一次的开关：渲染线程上每帧打一条会把日志刷爆，反而盖掉真正有用的那一条。 */
    private static boolean failureLogged;

    /** 两张离屏 target 所属的客户端世界；世界对象变化时先释放，绝不跨世界复用旧资源。 */
    private static ClientLevel targetLevel;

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
            syncClientWorld();
            // 模板缓冲每帧都要清：模板值不会自己失效，上一帧的门洞位置会残留，
            // 表现为「门移开后那块区域仍然是门洞、云依然被裁掉」。
            // 清在门面绘制之前、且只清一次（守卫保证这里每帧进一次）。
            PortalStencil.clear();
            renderPortalScene(event);
        } catch (Throwable throwable) {
            // 渲染线程上任何未捕获异常都会让客户端直接退出，所以这里一律吞掉并降级。
            logFailureOnce(throwable);
        } finally {
            // 硬要求：守卫必须复位，否则门「一帧之后再也不画了」而且没有任何报错。
            rendering = false;
            // 注意：这里<b>不</b>解除模板限制。门面画完到帧末之间正是云与天气的绘制区间，
            // 限制需要一直有效。解除发生在 AFTER_LEVEL 阶段（见 onFrameEnd）。
        }
    }

    /**
     * 帧末解除门洞保护，并顺手清掉本帧的模板标记。
     *
     * <p>为什么必须有一个独立的收尾点：门洞限制从「门面画完」一直持续到本帧所有绘制结束，
     * 中间跨过了云、天气、世界边界等多个 pass。若在 {@code onRenderStage} 的 finally 里
     * 就解除，那些 pass 又会盖回门洞上（云的问题会原样复现）。</p>
     *
     * <p>挂在 {@code AFTER_LEVEL}：它是世界渲染的最后一个阶段，
     * 之后画的是 GUI（在另一条 framebuffer/流程上），此时解除最安全。</p>
     *
     * <p>{@code endMask()} 是幂等的（关一个已关的测试不报错），
     * 所以即使本帧没有门、也照常调用，不留状态。</p>
     */
    @SubscribeEvent
    public static void onFrameEnd(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            return;
        }
        PortalStencil.endMask();
    }

    /**
     * 登出/断线：释放两张离屏 target，并复位失败日志抑制状态。
     *
     * <p>这些回调都在客户端主线程（即渲染线程）触发，满足 {@code destroyBuffers()} 的线程要求。
     * 先摘引用再销毁，所以即使后续 {@link LevelEvent.Unload} 或登录兜底再次进入清理，也不会重复释放。</p>
     */
    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        resetClientState();
    }

    /**
     * 新连接开始：兜底清掉上一个会话可能残留的资源，并复位失败日志开关。
     *
     * <p>通常 {@link #onLogout} 与 {@link LevelEvent.Unload} 已经清过，但异常断开等路径不应把旧会话的
     * 诊断状态带进新会话；此处重复调用是幂等的。</p>
     */
    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        resetClientState();
    }

    /**
     * 客户端切换世界/卸载世界：仅释放属于被卸载客户端世界的资源。
     *
     * <p>{@code LevelEvent.Unload} 在双端都会派发，集成服务器自己的 {@code ServerLevel} 卸载
     * 不能误伤当前客户端的门面资源，所以必须按世界对象身份匹配 {@link #targetLevel}。</p>
     */
    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ClientLevel level && level == targetLevel) {
            resetClientState();
        }
    }

    /**
     * 客户端资源重建（切换资源包、F3+T 或启动期加载）：旧离屏纹理不再属于新的资源代，统一回收。
     *
     * <p>由 {@link ClientSetup} 在 mod 总线上注册为 {@code ResourceManagerReloadListener}；
     * 监听器 apply 阶段由 Minecraft 主线程执行，因此可以安全销毁 GL 资源。</p>
     */
    static void onResourceReload(ResourceManager resources) {
        resetClientState();
    }

    /**
     * 每帧进入模板/门判定前同步当前客户端世界：发现世界对象变化就先释放旧世界资源并复位诊断，
     * 再把归属绑定到新世界。放在阶段入口可保证即使后续提前返回，也不会继续扣着旧世界纹理。
     */
    private static void syncClientWorld() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level != targetLevel) {
            // 首次绑定、换维度或换存档/服务器：旧世界纹理不得复用，新世界的失败诊断也必须重新开放。
            resetClientState();
            targetLevel = minecraft.level;
        }
    }

    /**
     * 真正的工作函数：判定门是否在视锥内 → 离屏渲染 → 门面贴对端场景 → 绘制白雾边缘。
     *
     * <p>拆出来的目的是让 {@link #onRenderStage} 的 try / finally 足够短 —— 守卫的置位与复位
     * 之间只隔一层调用，任何退出路径都不会漏掉复位。</p>
     */
    private static void renderPortalScene(RenderLevelStageEvent event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) {
            // 还没进世界（主菜单、加载中）。没有本地玩家就没有「我的门」这个概念。
            return;
        }

        VoidPortalClientMirror.View view = VoidPortalClientMirror.get();
        if (view == null) {
            // 没有门。view == null 本身就是「没有门」的唯一表示，不再另设布尔。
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
        if (!PortalPerspective.isRenderablePair(doorA, doorB) || VoidPortalSurface.shader == null) {
            return;
        }

        var camera = event.getCamera();
        Vec3 position = camera.getPosition();
        PortalPerspective.Pose eye = new PortalPerspective.Pose(position.x, position.y, position.z,
                camera.getYRot(), camera.getXRot());
        Matrix4f projection = event.getProjectionMatrix();
        Matrix4f viewMatrix = event.getModelViewMatrix();
        VoidPortalSurface a = VoidPortalSurface.visible(doorA, camera, viewMatrix, event.getFrustum());
        VoidPortalSurface b = VoidPortalSurface.visible(doorB, camera, viewMatrix, event.getFrustum());
        if (a == null && b == null) {
            return;
        }

        int width = minecraft.getWindow().getWidth();
        int height = minecraft.getWindow().getHeight();
        boolean readyA = a != null && a.front && width > 0 && height > 0
                && renderCounterpartSafely(minecraft, true, doorA, doorB, eye, projection, width, height);
        boolean readyB = b != null && b.front && width > 0 && height > 0
                && renderCounterpartSafely(minecraft, false, doorB, doorA, eye, projection, width, height);

        int previousTexture = RenderSystem.getShaderTexture(0);
        try {
            RenderSystem.disableCull();
            RenderSystem.disableBlend();
            RenderSystem.depthMask(true);
            PortalStencil.markPortalArea();
            if (a != null) {
                a.drawFace(projection, readyA ? targetA.getColorTextureId() : 0);
            }
            if (b != null) {
                b.drawFace(projection, readyB ? targetB.getColorTextureId() : 0);
            }

            // 仅实心门面写模板。雾层由远到近混色，并接受地形和两扇门面的深度遮挡。
            PortalStencil.endMask();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.depthMask(false);
            if (a != null && b != null && a.distanceSquared < b.distanceSquared) {
                b.drawMist(projection);
                a.drawMist(projection);
            } else {
                if (a != null) a.drawMist(projection);
                if (b != null) b.drawMist(projection);
            }
        } finally {
            VoidPortalSurface.shader.clear();
            RenderSystem.setShaderTexture(0, previousTexture);
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
            RenderSystem.depthMask(true);
            PortalStencil.beginMask();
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
            TextureTarget target = prepareTarget(forA, width, height);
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

            // ---- translucent：水、玻璃、本模组的透镜/界膜等半透明方块 ----
            //
            // 为什么原来不做：原版 renderSectionLayer 在画 translucent 时会
            //   ① 用 xTransparentOld/y/z 判断相机是否移动超过 1 格；
            //   ② 若移动了，对 visibleSections 逐个 resortTransparency() 重排透明顺序。
            // 在没有门的情况下这两个字段只属于「主视角」一套值。
            //
            // 为什么现在补上：不画这一层，门户里的水、玻璃、透镜<b>完全消失</b>，
            // 而这些东西往往是场景主体（实机截图里的机械透镜就是半透明方块）。
            // 缺一整类方块的可见性，比顺序可能不准严重得多。
            //
            // 代价与边界（如实记录，未完全验证）：
            //   - 这里传入的 visible 是<b>临时替换的列表</b>，resortTransparency 重排的是
            //     那张临时表里的 RenderSection，之后会把原列表换回去，因此主视角的
            //     visibleSections 顺序不受影响；
            //   - 但 xTransparentOld/y/z 是 LevelRenderer 上的<b>实例字段</b>，会被写成
            //     对端相机的位置。主视角下一次画 translucent 时会看到「相机挪过 1 格以上」，
            //     于是多做一次重排 —— 这属于多做工，不是错序；
            //   - resortTransparency 内部是否改共享状态<b>无法从源码确认</b>
            //     （SectionRenderDispatcher 在 build/mc-src 下没有源文件），
            //     所以这一层需要实机验证：重点看主视角的水面/玻璃是否有闪烁或错序。
            renderer.voidcore$renderSectionLayer(RenderType.translucent(),
                    counterpart.x(), counterpart.y(), counterpart.z(), modelView, projection);
            target.bindWrite(false);
            VoidSpaceRimRenderer.render(new Vec3(counterpart.x(), counterpart.y(), counterpart.z()),
                    new org.joml.Vector3f(modelView.m02(), modelView.m12(), modelView.m22()),
                    modelView, projection, counterpartFrustum, visible);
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
     *
     * <p>先摘掉字段里的旧引用，再销毁并尝试新建：若销毁或构造抛异常，字段也不会留下一个已销毁的
     * target 被下一帧当成可用资源复用。成功新建后才挂回对应字段。</p>
     */
    private static TextureTarget prepareTarget(boolean forA, int width, int height) {
        TextureTarget current = forA ? targetA : targetB;
        if (current != null && current.width == width && current.height == height) {
            return current;
        }
        if (forA) {
            TextureTarget stale = targetA;
            targetA = null;
            destroyTarget(stale);
        } else {
            TextureTarget stale = targetB;
            targetB = null;
            destroyTarget(stale);
        }
        TextureTarget replacement = new TextureTarget(width, height, true, Minecraft.ON_OSX);
        if (forA) {
            targetA = replacement;
        } else {
            targetB = replacement;
        }
        return replacement;
    }

    /**
     * 统一释放入口：登出、新登录、客户端世界卸载、资源重载，以及渲染时发现世界对象变化都会走到这里。
     *
     * <p>先复位世界归属与诊断开关，再释放资源；所有字段都先置空，重复调用或清理后立即再次渲染
     * 都只会看到「未初始化」，由 {@link #prepareTarget} 按需重建，不会解引用空 target。</p>
     */
    private static void resetClientState() {
        targetLevel = null;
        failureLogged = false;
        releaseTargets();
    }

    /** 先把两个字段一起摘空，再逐个尝试销毁；即使一端销毁抛异常，另一端也会继续释放。 */
    private static void releaseTargets() {
        TextureTarget a = targetA;
        TextureTarget b = targetB;
        targetA = null;
        targetB = null;
        try {
            destroyTarget(a);
        } finally {
            destroyTarget(b);
        }
    }

    /** 唯一调用 {@code destroyBuffers()} 的地方：null 安全，重复清理不会再次销毁同一对象。 */
    private static void destroyTarget(TextureTarget target) {
        if (target != null) {
            target.destroyBuffers();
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

    /** 失败只记一条日志：渲染线程每帧一条会把日志刷爆，反而盖掉真正起决定作用的那一条。 */
    private static void logFailureOnce(Throwable throwable) {
        if (failureLogged) {
            return;
        }
        failureLogged = true;
        VoidCore.LOGGER.warn("[voidcore] 虚空门渲染失败，对端透视不可用时显示虚空雾面", throwable);
    }
}
