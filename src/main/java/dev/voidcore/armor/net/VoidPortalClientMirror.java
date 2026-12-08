package dev.voidcore.armor.net;

import java.util.UUID;

import org.jetbrains.annotations.Nullable;

/**
 * 传送门同步数据的<b>两端可加载中转站</b> —— 纯数据，零客户端 import。
 *
 * <h2>为什么不能直接把数据写进渲染器</h2>
 *
 * <p>{@code playToClient} 的 handler 是<b>方法引用（类字面量）</b>，它必须能被
 * 「注册载荷」这一侧的代码引用到。而载荷注册发生在 <b>mod 构造期</b>，
 * <b>专用服务器上也会执行</b>。若 handler 直接调 {@code dev.voidcore.client.*}
 * 里的类，那么专用服务器加载 handler 所在类时就会顺带解析那个
 * {@code net.minecraft.client.*} 依赖 —— 典型的
 * {@code NoClassDefFoundError: net/minecraft/client/...}，且报错位置在
 * 「网络包注册」这种看起来毫不相干的地方（本项目的 {@code ClientSetup} 注释里
 * 记着同一条纪律：客户端类只能被 {@code Dist.CLIENT} 的代码碰）。</p>
 *
 * <p>所以链路拆成三段：</p>
 * <pre>
 * 包到达 → VoidArmorNetHandler.handlePortalSync（两端可加载）
 *        → VoidPortalClientMirror.set(...)（本类，两端可加载，纯数据）
 *        → 渲染器（client 包，稍后由主代理接到本类上）
 * </pre>
 *
 * <p><b>客户端类第一次被加载的位置因此变成「渲染器自己被加载时」</b>，
 * 而不是「网络注册时」。那个位置本来就在 {@code Dist.CLIENT} 里，
 * 专用服务器永远不会走到。</p>
 *
 * <h2>线程</h2>
 *
 * <p>写入发生在网络包处理（已被 {@code PayloadRegistrar} 切到主线程），
 * 读取发生在渲染线程（客户端主线程，同一线程），所以<b>不需要</b>同步。
 * 字段仍声明为 {@code volatile}：万一将来有人把 handler 改成
 * {@code HandlerThread.NETWORK}，至少不会漏掉可见性（{@code VoidPhaseFlags}
 * 因为同样的理由也是 volatile —— 那是有先例的写法，不是随手加的）。</p>
 *
 * <h2>为什么不存「有没有门」的布尔</h2>
 *
 * <p>{@code view == null} 本身就是「没有门」。多一个布尔就多一个
 * 「布尔说 false 但 view 还在」的非法组合，而它一定会出现。</p>
 */
public final class VoidPortalClientMirror {

    private VoidPortalClientMirror() {
    }

    /**
     * 一扇门对的只读视图（客户端渲染用）。
     *
     * @param owner 所有者（渲染器只在 {@code owner} 是自己时才画）
     * @param ax    入口底点 X
     * @param ay    入口底点 Y
     * @param az    入口底点 Z
     * @param aYaw  入口朝向（度）
     * @param bx    出口底点 X
     * @param by    出口底点 Y
     * @param bz    出口底点 Z
     * @param bYaw  出口朝向（度）
     * @param fixed 是否已固定
     * @param dimension 门对所属维度 id
     */
    public record View(UUID owner,
                       double ax, double ay, double az, float aYaw,
                       double bx, double by, double bz, float bYaw,
                       boolean fixed,
                       String dimension) {
    }

    /** 当前应绘制的门对；{@code null} 表示没有门。 */
    private static volatile View view;

    /** 写入最新视图；传 {@code null} 等价于 {@link #clear()}。 */
    public static void set(@Nullable View next) {
        view = next;
    }

    /** 读当前视图；没有门时返回 {@code null}。 */
    @Nullable
    public static View get() {
        return view;
    }

    /** 清空（服务端说「没有门了」、退出世界、断线都走这里）。 */
    public static void clear() {
        view = null;
    }
}
