package dev.voidcore.logic;

/**
 * 「这一格是否<b>被包裹</b>」的判定（纯 JDK，零 Minecraft 依赖，可单测）。
 *
 * <h2>需求：表面可站立</h2>
 *
 * <p>侵蚀领域不能在脚下留洞。规格是：<b>只转化「六邻域全实心」的格</b>，
 * 于是暴露的表面（地面 / 墙面 / 天花板）全部保留，玩家站在领域内仍然踩得到地。</p>
 *
 * <h2>为什么入参是 6 个 {@code boolean} 而不是数组或枚举</h2>
 *
 * <ul>
 *   <li>{@link #isEnclosed} 因此可以被 JUnit <b>穷举 64 种组合</b>验证真值表；</li>
 *   <li>调用点零分配 —— 半径 28 的领域要在 67 tick 内遍历 10 万格，
 *       每格开一个数组在这里是纯浪费。</li>
 * </ul>
 *
 * <h2>★ 顺序不变量（本需求最容易写错的地方）</h2>
 *
 * <p>如果把「暴露性」直接对着<b>当前世界状态</b>判，会踩一个必然发生的死锁：</p>
 *
 * <ol>
 *   <li>扩张是<b>内→外</b>的；</li>
 *   <li>处理层 3 时，它的内邻（层 2）<b>已经被我们转成 {@code void_space}</b>；</li>
 *   <li>而 {@code void_space} 的 {@code canOcclude()} 是 {@code false}；</li>
 *   <li>于是层 3 的每一格都「有一个面暴露」→ 整层保留 → <b>球永远挖不出东西</b>。</li>
 * </ol>
 *
 * <p>解法是<b>原始实心度快照</b>（memoized original-solidity）：任何格在<b>被转化之前</b>
 * 先把它的实心度写进快照，此后永不重读。内层格在自己的 tick 里已经写过，
 * 所以外层读到的永远是转化<b>之前</b>的原始值 —— 顺序不变量成立。</p>
 *
 * <p>快照的数据结构（两个 {@code BitSet}）活在 MC 侧的 {@code VoidErosionPulse}，
 * 本类只提供两个纯函数：{@link #isEnclosed} 与 {@link #shouldConvert}，
 * 保证「判据」与「读世界」彻底分开 —— 判据可以单测，读世界的对错只影响取值、
 * 不影响逻辑。</p>
 *
 * <h2>实心度判据只允许有一处</h2>
 *
 * <p>{@link Solidity} 接口把「什么算实心」压成一个可替换的实现。
 * MC 侧用 {@code BlockState#canOcclude()}（字段缓存，零世界查询）；
 * 若实机抽验发现玻璃/树叶/半砖的取值不符合直觉，
 * <b>只需要改那一处实现</b>，本类与调用点都不用动。</p>
 */
public final class VoidErosionExposure {

    private VoidErosionExposure() {
    }

    /**
     * 六邻域是否全为实心（即「被包裹」）。
     *
     * @param nx 负 X 方向的邻格是否实心
     * @param px 正 X 方向的邻格是否实心
     * @param ny 负 Y 方向（下方）
     * @param py 正 Y 方向（上方）
     * @param nz 负 Z 方向
     * @param pz 正 Z 方向
     * @return 只有<b>六个都为 {@code true}</b> 时才返回 {@code true}
     */
    public static boolean isEnclosed(boolean nx, boolean px,
                                     boolean ny, boolean py,
                                     boolean nz, boolean pz) {
        return nx && px && ny && py && nz && pz;
    }

    /**
     * 六邻域是否存在至少一个暴露面（即「是表面层」）。
     *
     * <p>与 {@link #isEnclosed} <b>严格互补</b>，不存在第三种状态：
     * 一格要么被完全包裹（可挖），要么有一面朝外（保留）。
     * 这条互补关系由测试穷举 64 种组合钉死 —— 它保证判据不可能出现
     * 「既不挖也不留」的灰色地带（那会让某格永远僵在原地）。</p>
     */
    public static boolean isSurface(boolean nx, boolean px,
                                    boolean ny, boolean py,
                                    boolean nz, boolean pz) {
        return !isEnclosed(nx, px, ny, py, nz, pz);
    }

    /**
     * 该格这一 tick 是否应当被转化。
     *
     * <p>四个条件缺一不可：</p>
     * <ol>
     *   <li>{@code insideRetainedSphere} —— 该格属于保留的球体（参数半径之外不碰）；</li>
     *   <li>{@code alreadyVoid} —— 已是虚空就跳过（否则 {@code convert} 会把虚空本身
     *       写进快照，那格永久不可还原，是本特性里唯一会造成不可逆世界损坏的路径）；</li>
     *   <li>{@code ownedByThisField} —— 已归本领域的格不必重转；</li>
     *   <li>{@code enclosed} —— 六邻域全实心（表面保留）。</li>
     * </ol>
     *
     * <p>与 {@link VoidErosionRules#shouldSkipConvert(boolean, boolean)} 的关系：
     * 那条判据管的是「快照安全」，本方法在它之上再加「几何」与「暴露性」两条。
     * 两者都保留 —— 快照安全是绝对的，不能因为暴露性判定写错就失去保护。</p>
     */
    public static boolean shouldConvert(boolean insideRetainedSphere,
                                        boolean alreadyVoid,
                                        boolean ownedByThisField,
                                        boolean enclosed) {
        if (!insideRetainedSphere) {
            return false;
        }
        if (VoidErosionRules.shouldSkipConvert(alreadyVoid, ownedByThisField)) {
            return false;
        }
        return enclosed;
    }

    /**
     * 「某格是否是实心」的成本最低来源。
     *
     * <p>抽成接口的两个理由：① 纯 JDK 测试可以喂假实现，穷举顺序不变量；
     * ② 实机抽验若发现某个方块的取值不符合直觉，<b>只改一处实现</b>，
     * 判据与调用点都不动（这一条是方案里标注 UNVERIFIED 的兜底手段）。</p>
     */
    @FunctionalInterface
    public interface Solidity {

        /** 该偏移（相对球心）是否实心。 */
        boolean isSolidAt(int dx, int dy, int dz);
    }
}
