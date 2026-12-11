package dev.voidcore.logic;

/**
 * 侵蚀领域「这一格该怎么处理」的<b>分类判据</b>（纯 JDK，零 Minecraft 依赖，可单测）。
 *
 * <h2>2026-12 需求变更：从「保留表面」改成「地表层可站立」</h2>
 *
 * <p><b>旧规格</b>（已废弃）：「只掏空被六邻域完全包裹的格，所有暴露表面一律保留」。
 * 实测证明这条是错的 —— 球在地表展开时全部表面都被保留，地形一点不变，
 * <b>从外面完全看不到领域存在，也看不到扩张</b>。</p>
 *
 * <p><b>新规格</b>（用户裁决）：「所有方块都变成虚空方块，只是地表那一层能站住」。</p>
 *
 * <p>三分类：</p>
 * <ul>
 *   <li>{@link Kind#STANDABLE} —— <b>地表层</b>。上方是空气、下方是实心，
 *       也就是「玩家脚下这一层」。转成<b>可站立的虚空方块</b>（外观相同、保留碰撞箱），
 *       于是视觉上它变了，但人站得住；</li>
 *   <li>{@link Kind#VOID} —— <b>内部层</b>。转成普通虚空方块（无碰撞）。
 *       挖空后能掉下去，这是虚空该有的样子；</li>
 *   <li>{@link Kind#SKIP} —— 不处理（已在球外 / 已是虚空 / 本领域已有归属）。</li>
 * </ul>
 *
 * <h2>为什么「地表层」判据是「上方空气 + 下方实心」而不是「上方空气」</h2>
 *
 * <p>只看「上方是空气」会把<b>树叶、草、花</b>这类悬空方块也判成地表层，
 * 它们变成可站立的虚空后会形成一片「浮在空中的地板」，既不像虚空也不好看。
 * 加上「下方实心」把它们排除掉 —— 真正的站立面必须下面有东西撑着。
 * 树干、建筑顶部同理被排除（下方是它们自己的结构，球内部分会按内部层处理）。</p>
 *
 * <h2>★ 为什么必须用「原始实心度快照」而不是实时读世界</h2>
 *
 * <p>扩张是<b>内→外</b>。处理层 3 时，它的内邻（层 2）<b>已经被转成虚空了</b>，
 * 而虚空的 {@code canOcclude()} 为 {@code false}。若实时判「下方是否实心」，
 * 内层刚变虚空就会让外层全都判不出地表层 —— 整个球的分类随扩张进度漂移，
 * 每次展开结果都不一致。所以调用方必须维护原始实心度快照，
 * 本类只消费「转化前」的值。</p>
 *
 * <h2>为什么入参是裸 {@code boolean} 而不是枚举数组</h2>
 *
 * <p>① 调用点零分配（每 tick 要判上千格）；② JUnit 可以<b>直接穷举</b>
 * 「上方 × 下方 × 球内 × 已虚空 × 已归属」的全部组合，把每条分类钉死。</p>
 */
public final class VoidErosionExposure {

    /** 一格的处置方式。 */
    public enum Kind {
        /** 不处理：球外 / 已是虚空 / 本领域已有归属。 */
        SKIP,
        /** 地表层：转成<b>可站立</b>的虚空方块（保留碰撞箱，人能站）。 */
        STANDABLE,
        /** 内部层：转成普通虚空方块（无碰撞）。 */
        VOID
    }

    private VoidErosionExposure() {
    }

    /**
     * 判定这一格该怎么处理。
     *
     * @param insideSphere      是否在有效球体内（凸起层裁掉后的范围）
     * @param alreadyVoid       该格当前是否已是虚空方块（普通或可站立）
     * @param ownedByThisField  该格是否已归本领域所有
     * @param selfSolid         该格自身的<b>原始</b>实心度
     * @param aboveSolid        上方邻格的<b>原始</b>实心度
     * @param belowSolid        下方邻格的<b>原始</b>实心度
     * @return 处置方式
     */
    public static Kind classify(boolean insideSphere,
                                boolean alreadyVoid,
                                boolean ownedByThisField,
                                boolean selfSolid,
                                boolean aboveSolid,
                                boolean belowSolid) {
        // ① 球外不碰。
        if (!insideSphere) {
            return Kind.SKIP;
        }
        // ② 已是虚空 / 已是本领域：跳过。
        //    绝不能重新转化 —— VoidTerrain.convert 会把「当前状态」（虚空本身）
        //    写进快照，覆盖掉真正的原方块，那格此后永久不可还原。
        if (alreadyVoid || ownedByThisField) {
            return Kind.SKIP;
        }
        // ③ 自身不是实心（空气 / 水 / 火把这类）→ 没有可转化的实体，跳过。
        //    注意：空气格本来也无需处理，它已经是「空」的了。
        if (!selfSolid) {
            return Kind.SKIP;
        }
        // ④ 地表层：上方是空气、下方有支撑 → 可站立。
        if (!aboveSolid && belowSolid) {
            return Kind.STANDABLE;
        }
        // ⑤ 其余实心格一律转普通虚空（内部层）。
        return Kind.VOID;
    }

    /**
     * 该分类是否需要写入方块。
     *
     * <p>单独开一个方法是为了让调用点的语义显式：
     * {@code if (!needsWrite(kind)) continue;} 比
     * {@code if (kind == SKIP) continue;} 更难写错方向。</p>
     */
    public static boolean needsWrite(Kind kind) {
        return kind == Kind.STANDABLE || kind == Kind.VOID;
    }
}
