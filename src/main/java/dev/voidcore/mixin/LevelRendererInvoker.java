package dev.voidcore.mixin;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * 让模组能调用 {@code LevelRenderer#renderSectionLayer(...)} 的<b>访问器 mixin</b>。
 *
 * <h2>为什么需要它</h2>
 *
 * <p>「透过门看到对端」必须把<b>已经编译好的区块几何</b>按另一台相机的视角重画一遍，
 * 而这件工作 vanilla 只在一个方法里做：</p>
 *
 * <pre>
 * private void renderSectionLayer(RenderType type, double camX, double camY, double camZ,
 *                                 Matrix4f modelView, Matrix4f projection)
 * </pre>
 *
 * <p>它做得恰到好处：{@code type.setupRenderState()} → 设 uniform → 遍历 {@code visibleSections}
 * 用<b>已有的</b> VertexBuffer 直接 draw → 收尾。它<b>不会</b>重建可见区块集合、<b>不会</b>碰
 * {@code mainRenderTarget}、<b>不会</b>动 {@code translucentTarget} 那条二次渲染链，
 * 所以在一帧内被额外调用时，副作用是可控的。</p>
 *
 * <p>它是 {@code private}，事件 API 拿不到，只能靠 mixin 开一个入口。</p>
 *
 * <h2>为什么用 {@code @Invoker} 而不是 {@code @Redirect} / {@code @Inject}</h2>
 *
 * <p>{@code @Invoker} 只生成一个转发方法，<b>不改变</b>目标方法的任何字节码 —— 也就是说
 * 不调这个入口时，vanilla 的行为与没装本 mixin 完全一致。相比之下 {@code @Inject} 要在渲染
 * 热路径上插钩子、还要处理取消与返回值，风险和复杂度都不对等。</p>
 *
 * <h2>为什么写在 {@code "client"} 数组里</h2>
 *
 * <p>{@link LevelRenderer} 是<b>客户端类</b>。放进 {@code voidcore.mixins.json} 的 {@code "mixins"}
 * （两端通用）数组时，专用服务器在启动阶段会尝试解析这个目标类，直接报
 * {@code NoClassDefFoundError: net/minecraft/client/renderer/LevelRenderer} —— 一个纯客户端
 * 渲染功能把服务器带崩，是这类 mixin 最常见的翻车方式。所以它必须挂在 {@code "client"} 下。</p>
 *
 * <h2>版本敏感点</h2>
 *
 * <p>方法名与参数表都取自 1.21.1（official mappings）。换版本时若 {@code renderSectionLayer}
 * 被改名或改签名，{@code @Invoker} 找不到目标会在<b>启动期</b>报错（不是静默失效），
 * 这是刻意的：静默失效会让「门里永远是紫色」这种问题看起来像逻辑 bug，反而更难查。</p>
 */
@Mixin(LevelRenderer.class)
public interface LevelRendererInvoker {

    /**
     * 按给定相机参数，把 {@code type} 这一层的可见区块重画一遍。
     *
     * <p>调用方必须保证：调用前后自己管好 framebuffer 绑定与投影矩阵，并且<b>不要</b>在
     * 上一层的 {@code RenderLevelStageEvent} 里无守卫地调它 —— 它在方法末尾会再次派发
     * {@code RenderLevelStageEvent}，没有重入守卫就会无限递归。</p>
     *
     * @param type       要渲染的方块层（solid / cutoutMipped / cutout；不要用 translucent，
     *                   它会改动 LevelRenderer 内部的水下排序状态）
     * @param camX       相机 X（区块顶点相对相机平移）
     * @param camY       相机 Y
     * @param camZ       相机 Z
     * @param modelView  只含旋转的 model view 矩阵（不含平移）
     * @param projection 投影矩阵
     */
    @Invoker("renderSectionLayer")
    void voidcore$renderSectionLayer(RenderType type, double camX, double camY, double camZ,
                                     Matrix4f modelView, Matrix4f projection);

    /**
     * 当前「可见区块」列表的<b>直接句柄</b>（不是拷贝）。
     *
     * <h2>为什么必须能拿到它</h2>
     *
     * <p>{@code renderSectionLayer} 迭代的就是这个列表，而它是按<b>主视角</b>的视锥算出来的。
     * 若离屏渲染时直接沿用它，那么「从对端看应该在视野内、但主视角看不到」的区块
     * <b>根本不会被绘制</b> —— 门里会出现大块空洞（近处的墙有、远处的地面没有）。</p>
     *
     * <p>正确做法：渲染前把它换成「按对端视锥筛出来的集合」，渲染后在 {@code finally}
     * 里原样放回。调用方**必须**先拷贝内容（{@code new ObjectArrayList<>(list)}），
     * 因为这里返回的是活引用，{@code clear()} 会直接清空主视角的列表。</p>
     */
    @Accessor("visibleSections")
    ObjectArrayList<SectionRenderDispatcher.RenderSection> voidcore$visibleSections();

    /**
     * 全量区块数组的容器（其 {@code sections} 字段是 {@code RenderSection[]}，元素可为 {@code null}）。
     *
     * <p>它是「本客户端渲染距离内所有区块」的完整集合，与遮挡图无关，
     * 因此是对端可见集合的正确来源：直接按对端视锥筛它，不需要跑
     * {@code setupRender}（那条路会改写共享遮挡图与相机缓存，无法还原）。</p>
     *
     * @return 世界未加载或区块尚未建好时为 {@code null}
     */
    @Accessor("viewArea")
    @Nullable
    ViewArea voidcore$viewArea();
}
