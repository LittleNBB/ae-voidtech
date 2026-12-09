package dev.voidcore.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;

import org.lwjgl.opengl.GL11;

/**
 * 门洞的模板缓冲标记与「门洞外才画」的限制。
 *
 * <h2>解决什么问题</h2>
 *
 * <p>门洞那块像素只应该显示门面贴图（对端视角的画面）。但原版在门面之后还会画云、
 * 雨雪、世界边界等，这些 pass：</p>
 *
 * <ul>
 *   <li>按<b>主相机</b>坐标做视差计算（云就是这样），与门面所在位置无关；</li>
 *   <li>在各自的 {@code setupRenderState()} 里自己设置深度测试等状态。</li>
 * </ul>
 *
 * <p>因此靠门面的深度值<b>挡不住</b>它们——实机验证过：门里出现的仍是主视角的云。
 * 唯一可靠的办法是在门面绘制时把门洞写进模板缓冲，之后那些 pass 做一次
 * 「模板等于我标记的值就跳过」的测试。</p>
 *
 * <h2>为什么用 8 位整值 1 而不是更复杂的编码</h2>
 *
 * <p>本模组同一时刻只有一对门（每玩家一对，且门对的两端很少同时进入视锥），
 * 不需要 IP 那种「模板值 = 门层数」的递推。用 1 表示「这里是门洞」足够，
 * 也为将来嵌套留出了余量（2、3… 仍然空闲）。</p>
 *
 * <h2>状态复原为什么必须写在 finally 里</h2>
 *
 * <p>模板测试是全局 GL 状态。若限制开着就返回，后续所有绘制都会被裁在门洞外，
 * 表现为「整个世界消失，只剩门里那点画面」。这类事故的代价远大于一个 finally。</p>
 */
public final class PortalStencil {

    /** 门洞在模板缓冲里的标记值。0 是清空后的默认值（「不是门洞」）。 */
    public static final int PORTAL_STENCIL_VALUE = 1;

    private PortalStencil() {
    }

    /**
     * 把当前绘制的几何标记进模板缓冲（值 = {@link #PORTAL_STENCIL_VALUE}）。
     *
     * <p>调用时机：画门面之前。它不改颜色/深度掩码，所以门面本身的绘制不受影响，
     * 只是「顺带」在门洞像素上盖了一个模板标记。</p>
     *
     * <p>用 {@code GL_ALWAYS} + {@code GL_REPLACE}：无论该像素原先是什么值都覆盖成 1。
     * 不用 {@code GL_INCR}（IP 的层数递推）是因为这里不需要计数——
     * 两扇门在屏幕上重叠时，取「任一是门洞」就够了。</p>
     */
    public static void markPortalArea() {
        GlStateManager._enableDepthTest();
        GL11.glEnable(GL11.GL_STENCIL_TEST);
        // 始终通过模板测试，把参考值写进去。
        GL11.glStencilFunc(GL11.GL_ALWAYS, PORTAL_STENCIL_VALUE, 0xFF);
        GL11.glStencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_REPLACE);
        GL11.glStencilMask(0xFF);
    }

    /**
     * 进入「不在门洞内绘制」状态：之后绘制的内容若落在门洞像素上会被丢弃。
     *
     * <p>调用方<b>必须</b>在 finally 里调 {@link #endMask()}，否则整个世界都会被裁掉。</p>
     *
     * <p>{@code GL_NOTEQUAL}：模板值不等于 1（即不是门洞）的像素才放行。
     * 这比 {@code GL_EQUAL, 0} 更稳——将来若引入嵌套门（值 2、3），
     * 它们同样「不等于 1」，于是这些 pass 也一并跳过，语义自然正确。</p>
     */
    public static void beginMask() {
        GL11.glEnable(GL11.GL_STENCIL_TEST);
        GL11.glStencilFunc(GL11.GL_NOTEQUAL, PORTAL_STENCIL_VALUE, 0xFF);
        // 只做测试，不改模板内容。
        GL11.glStencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_KEEP);
        GL11.glStencilMask(0x00);
    }

    /**
     * 关闭模板限制，恢复正常绘制。
     *
     * <p>顺序：先恢复写掩码，再关测试。反过来的话，某些驱动在
     * {@code glDisable} 之后仍会保留一个过期的 stencil mask。</p>
     */
    public static void endMask() {
        GL11.glStencilMask(0xFF);
        GL11.glDisable(GL11.GL_STENCIL_TEST);
        // 恢复成「始终通过」，避免任何残留的 func 影响后续绘制。
        GL11.glStencilFunc(GL11.GL_ALWAYS, 0, 0xFF);
        GL11.glStencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_KEEP);
    }

    /**
     * 清空模板缓冲。
     *
     * <p>每帧开头必须清一次：模板值不会像颜色那样被自然覆盖，
     * 上一帧的门洞位置会一直残留，导致门移走后那块区域仍然是「门洞」。</p>
     */
    public static void clear() {
        GL11.glClearStencil(0);
        GL11.glClear(GL11.GL_STENCIL_BUFFER_BIT);
        RenderSystem.assertOnRenderThread();
    }
}
