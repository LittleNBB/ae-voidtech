package dev.voidcore.armor.erosion;

import javax.annotation.Nullable;
import net.minecraft.resources.ResourceLocation;

/**
 * 侵蚀领域雾状态的<b>两端可加载中转站</b> —— 纯数据，零客户端 import。
 *
 * <h2>为什么需要它（不能直接把数据写进 {@code VoidSpaceView}）</h2>
 *
 * <p>{@code playToClient} 的 handler 是<b>方法引用（类字面量）</b>，它必须能被
 * 「注册载荷」这一侧的代码引用到。而载荷注册发生在 <b>mod 构造期</b>，
 * <b>专用服务器上也会执行</b>。若 handler 直接调 {@code dev.voidcore.client.*}
 * 里的类，专用服务器加载 handler 所在类时就会顺带解析那个
 * {@code net.minecraft.client.*} 依赖 —— 典型的
 * {@code NoClassDefFoundError}，且报错位置在「网络包注册」这种看起来毫不相干的地方。</p>
 *
 * <p>所以链路拆成三段（与 {@code VoidPortalClientMirror} 完全同构）：</p>
 * <pre>
 * 包到达 → VoidArmorNetHandler.handleErosionFieldState（两端可加载）
 *        → VoidErosionClientState.set(...)（本类，两端可加载，纯数据）
 *        → VoidSpaceView.shortenFog 读它（client 包，Dist.CLIENT）
 * </pre>
 *
 * <h2>★ 为什么触发条件必须换（需求①带来的必然结果）</h2>
 *
 * <p>旧的雾判定是「<b>相机所在格是 {@code void_space}</b>」。需求①要求
 * <b>地表那层保留</b>之后，玩家站在领域里通常踩在<b>保留的地面上</b>，
 * 相机所在格是空气 ⇒ 旧判定返回 {@code false} ⇒ <b>雾根本不会生效</b>。</p>
 *
 * <p>所以触发条件改成两路并联：</p>
 * <pre>
 * 应加雾 ⟺ (相机所在格是 void_space)              // 手杖造的虚空，沿用旧判定
 *        ∨ (相机坐标落在某个已激活领域的球内)      // 侵蚀领域，走本类（同步包）
 * </pre>
 *
 * <h2>为什么存的是「球的描述」而不是「一个布尔」</h2>
 *
 * <p>雾距要按<b>径向渐变</b>算（{@code near = R × 0.60}、{@code far = R × 1.80}），
 * 客户端必须知道<b>半径</b>才能算。只发「有没有雾」的话，客户端要么写死一个半径
 * （那就在 4 档半径里必然错 3 档），要么再发一个包 —— 一次发全更简单。</p>
 *
 * <h2>线程</h2>
 *
 * <p>写入发生在网络包处理（已被 {@code PayloadRegistrar} 切到主线程），
 * 读取发生在渲染线程（客户端主线程，同一线程），所以<b>不需要</b>同步。
 * 字段仍声明为 {@code volatile}：万一将来有人把 handler 改成
 * {@code HandlerThread.NETWORK}，至少不会漏掉可见性（{@code VoidPhaseFlags} /
 * {@code VoidPortalClientMirror} 因为同样的理由也是 volatile —— 有先例的写法）。</p>
 *
 * <h2>为什么 {@code view == null} 就表示「没有领域」</h2>
 *
 * <p>多一个「有没有领域」的布尔就多一个「布尔说 false 但 view 还在」的非法组合，
 * 而它一定会出现。{@code view == null} 本身就是「没有」。</p>
 */
public final class VoidErosionClientState {

    private VoidErosionClientState() {
    }

    /**
     * 一个激活领域的只读视图（客户端算雾距用）。
     *
     * @param dimension       领域所在维度
     * @param centerX         球心 X
     * @param centerY         球心 Y
     * @param centerZ         球心 Z
     * @param effectiveRadius 有效半径（16/20/24/28）—— 雾距公式的主参数
     * @param parameterRadius 参数半径（17/21/25/29）—— 供调试/将来画边界
     */
    public record View(ResourceLocation dimension,
                       int centerX, int centerY, int centerZ,
                       int effectiveRadius, int parameterRadius) {
    }

    /** 当前应加雾的领域；{@code null} 表示没有激活领域。 */
    private static volatile View view;

    /** 写入最新视图；传 {@code null} 等价于 {@link #clear()}。 */
    public static void set(@Nullable View next) {
        view = next;
    }

    /** 读当前视图；没有领域时返回 {@code null}。 */
    @Nullable
    public static View get() {
        return view;
    }

    /** 清空（服务端说「没有领域了」、登录清残留、退出世界都走这里）。 */
    public static void clear() {
        view = null;
    }

    /**
     * 该坐标（在给定维度）是否落在激活领域内。
     *
     * <p>用<b>有效半径</b>而不是参数半径：玩家感受到的球是裁掉凸起层之后那个，
     * 用参数半径会让雾的触发范围比实际领域大一圈（伪影）。
     * 判定用整数坐标的平方和，不做开方 —— 每帧渲染调用，避免无谓的 {@code sqrt}。</p>
     *
     * @param dimension 相机所在维度
     * @param x         相机方块坐标 X
     * @param y         相机方块坐标 Y
     * @param z         相机方块坐标 Z
     */
    public static boolean covers(ResourceLocation dimension, int x, int y, int z) {
        View current = view;
        if (current == null) {
            return false;
        }
        // 维度必须一致：方块坐标每维度独立，跨维度同坐标是两个毫不相干的位置。
        if (dimension == null || !current.dimension().equals(dimension)) {
            return false;
        }
        long dx = (long) x - current.centerX();
        long dy = (long) y - current.centerY();
        long dz = (long) z - current.centerZ();
        long radius = current.effectiveRadius();
        return dx * dx + dy * dy + dz * dz <= radius * radius;
    }
}
