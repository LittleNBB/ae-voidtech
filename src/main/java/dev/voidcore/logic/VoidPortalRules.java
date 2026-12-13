package dev.voidcore.logic;

/**
 * 虚空传送门「门对」的纯几何 / 时序判定 —— <b>纯 JDK，零 MC / AE 依赖</b>。
 *
 * <h2>为什么单独成类</h2>
 * <p>传送门的判定散落在三处：<b>配对</b>（两个门能不能成一对）、<b>触发</b>（玩家站进门口没有）、
 * <b>出口</b>（从另一端哪个坐标出来、朝哪看）。这三件事都是纯算术，却很容易被写在方块实体
 * 的 tick 里与 {@code Level} / {@code Vec3} 缠在一起 —— 一旦缠住就只能开游戏复现，没法用 JUnit 钉住。
 * 抽成纯 JDK 类后：D 环能审阅、测试能钉边界、方块实体只负责取数据与调用。</p>
 *
 * <h2>三条必须守住的性质</h2>
 * <ul>
 *   <li><b>门对不能重合</b>：两端间距必须 {@code >= 1.5}，否则玩家从出口出来正好站在入口的触发盒里，
 *       下一 tick 又触发一次 —— 表现为无限循环传送、声音刷屏、甚至把玩家在两端之间来回拉扯。
 *       这是 {@link #MIN_PAIR_SEPARATION} 存在的唯一理由。</li>
 *   <li><b>未固定的门对要自己消失</b>：玩家搭好门却永远不穿，或者一次误操作留下半对门，
 *       会在世界里越积越多。{@link #UNFIXED_LIFETIME_TICKS} 让它在 1 分钟内自然过期，
 *       固定过的门对（玩家明确认领）永不过期。</li>
 *   <li><b>穿门后有冷却</b>：出口点抬高了 0.1 格，但仍可能因为挤压 / 撞击再次碰到触发盒；
 *       {@link #REENTRY_COOLDOWN_TICKS} 用一个 1 秒的静默期把「来回弹跳」压住。</li>
 * </ul>
 *
 * <p>两端保存的 yaw 都朝里。外侧（A、D）的有符号距离为负，只有向内穿过门面的轨迹才能传送。</p>
 *
 * <h2>为什么触发盒是轴对齐的、不带 yaw</h2>
 * <p>门有朝向，但触发盒<b>故意</b>按世界轴对齐：把玩家从触发盒里漏出去（旋转盒的角点在浮点下
 * 容易算漏）比触发盒略微偏大要难受得多 —— 偏大只是「站得稍远也能进门」，漏判却是「明明站在门口
 * 却进不去」。因此水平用 {@link #TRIGGER_HALF_WIDTH} / {@link #TRIGGER_HALF_DEPTH}，
 * 垂直用 {@link #TRIGGER_HEIGHT}，全部是保守取值。</p>
 */
public final class VoidPortalRules {

    /** 普通准星开门的默认最大间距（格）。 */
    public static final int DEFAULT_MAX_PAIR_DISTANCE = 128;

    /**
     * 用「蹲下按 V 记录两点」方式架门时的最大间距（格）。
     *
     * <p>记录点允许在视野之外，单独使用锚点距离。</p>
     *
     * <p>为什么不是「无上限」：门对触发时会做传送，两端若相距数万格，服务端要同时
     * 加载两处的区块，成本不可控。256 格既覆盖了「视野之外」，也不至于让
     * 一次传送跨越过多未加载区域。</p>
     */
    public static final double MAX_ANCHOR_PAIR_DISTANCE = 256.0D;

    /**
     * 两端最小间距（格）。防止出入口重叠：重叠时玩家从出口出来就站在入口触发盒里，
     * 下一 tick 立刻再次触发，形成死循环。
     */
    public static final double MIN_PAIR_SEPARATION = 1.5D;

    /** 未固定门对的存活时间：1200 tick = 60 秒。让「搭着玩」的门自然消失。 */
    public static final long UNFIXED_LIFETIME_TICKS = 1200L;

    /** 穿门后的再触发冷却：20 tick = 1 秒。压住两端之间的来回弹跳。 */
    public static final long REENTRY_COOLDOWN_TICKS = 20L;

    /** 触发盒水平半宽（格）。三格宽的门洞里，玩家贴着边也算进门。 */
    public static final double TRIGGER_HALF_WIDTH = 0.75D;

    /** 触发盒高度（格），从门底往上算。1.9 覆盖玩家站姿的身高，蹲下仍在内。 */
    public static final double TRIGGER_HEIGHT = 1.9D;

    /**
     * 触发盒沿门法线的半深（格）。
     *
     * <p><b>注意它比 {@link #TRIGGER_HALF_WIDTH} 小</b>：深度方向是「玩家前后跨进门的厚度」，
     * 玩家身体本身只有 0.3 半宽，0.6 的容差已经足够宽容；若误用半宽 0.75，
     * 站在门框里一格外的位置也会被判定为「在门里」，触发体验会变得黏手。</p>
     */
    public static final double TRIGGER_HALF_DEPTH = 0.6D;

    /** 触发盒下沿相对门底的下沉量（格）：脚踩在门底平面时不能算「在下界之外」。 */
    private static final double TRIGGER_LOWER_MARGIN = 0.1D;

    /** 门洞高度（格）。 */
    public static final double APERTURE_HEIGHT = 2.2D;

    /** 出口点的上抬量（格）：贴着地面生成容易被判定成卡方块，抬一点直接站住。 */
    private static final double EXIT_LIFT = 0.1D;

    private VoidPortalRules() {
    }

    /**
     * 三维点（纯数值，不用 Minecraft 的 {@code Vec3}）。
     *
     * <p>为什么自己造一个：{@code Vec3} 属于 {@code net.minecraft.world.phys}，一旦引入，
     * 本类的全部判定就无法在零 MC 的测试源集里跑。record 的 {@code equals} 也顺便让
     * 「出口点算得对不对」可以直接整体断言。</p>
     *
     * <p>构造器<b>拒绝 NaN / Infinity</b>：坐标里出现非有限值只有两种来源 —— 存档损坏或调用方传错，
     * 两者都该在入口处炸掉，而不是让 NaN 顺着比较运算一路「比较全 false」地静默失效。</p>
     */
    public record Point(double x, double y, double z) {

        public Point {
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
                throw new IllegalArgumentException(
                        "坐标分量必须有限，收到 (" + x + ", " + y + ", " + z + ")");
            }
        }

        /**
         * 与另一点的平方距离。
         *
         * <p>返回平方而不是开方：配对判定只需要和常量比大小，少一次 {@code sqrt}
         * 就少一处浮点误差（{@code 48.0} 正好能被精确平方，边界比较因此是干净的）。</p>
         *
         * @throws IllegalArgumentException {@code other} 为 {@code null}（不是 NPE：调用方约定按参数错误处理）
         */
        public double distanceSqr(Point other) {
            return VoidPortalRules.distanceSqr(this, other);
        }

        /** 平移，返回新实例（record 不可变，不做原地修改）。 */
        public Point offset(double dx, double dy, double dz) {
            return new Point(x + dx, y + dy, z + dz);
        }
    }

    /**
     * 两点平方距离；{@code null} 按参数错误抛出 {@link IllegalArgumentException}。
     *
     * <p>用 {@code IllegalArgumentException} 而不是让 NPE 自然发生，是为了让调用点
     * 「传错参数」与「代码 NPE 缺陷」在日志里可区分。</p>
     */
    public static double distanceSqr(Point a, Point b) {
        if (a == null || b == null) {
            throw new IllegalArgumentException("距离计算的两端都不能为 null");
        }
        double dx = a.x() - b.x();
        double dy = a.y() - b.y();
        double dz = a.z() - b.z();
        return dx * dx + dy * dy + dz * dz;
    }

    /**
     * 是否在给定的两端间距上限内：{@code 0 < d² <= maxDistance²}。
     *
     * <p><b>下界是开区间</b>：{@code d² == 0} 表示两个门在同一坐标，
     * 那是「自己穿自己」的死循环源头，必须拒绝（与 {@link #separatedEnough} 一起构成双保险）。</p>
     */
    public static boolean withinPairRange(double distanceSqr, double maxDistance) {
        return maxDistance > 0.0D && distanceSqr > 0.0D && distanceSqr <= maxDistance * maxDistance;
    }

    /**
     * 「蹲下按 V 记录两点」路径的间距判定：{@code 0 < d² <= MAX_ANCHOR_PAIR_DISTANCE²}。
     *
     */
    public static boolean withinAnchorPairRange(double distanceSqr) {
        return withinPairRange(distanceSqr, MAX_ANCHOR_PAIR_DISTANCE);
    }

    /** 两端是否离得够远：{@code d² >= MIN_PAIR_SEPARATION²}（等于边界算通过）。 */
    public static boolean separatedEnough(double distanceSqr) {
        return distanceSqr >= MIN_PAIR_SEPARATION * MIN_PAIR_SEPARATION;
    }

    /**
     * 门对是否过期应当被清除。
     *
     * <p>规则：<b>已固定 → 永不过期</b>；未固定 → 存活满 {@link #UNFIXED_LIFETIME_TICKS} 才算过期。</p>
     *
     * <p><b>时钟回退按「未过期」处理</b>（{@code nowTick < placedTick} 返回 {@code false}）：
     * tick 会因换档回退或 {@code /time set} 类操作跳变，若那时判成过期，玩家刚固定好的门对
     * 会在一次时间调整后凭空消失。宁可多留一分钟，也不要误删。</p>
     */
    public static boolean expired(long nowTick, long placedTick, boolean fixed) {
        if (fixed) {
            return false;
        }
        if (nowTick < placedTick) {
            return false;
        }
        return nowTick - placedTick >= UNFIXED_LIFETIME_TICKS;
    }

    /**
     * 现在是否允许再次触发传送。
     *
     * <p>{@code lastTriggerTick < 0} 表示「从未触发过」→ 永远放行（门对初次使用不会被自己的冷却挡住）。</p>
     *
     * <p>时钟回退（{@code nowTick < lastTriggerTick}）时差值为负，判定为<b>仍在冷却中</b>：
     * 这是保守方向 —— 多等一秒只是体感略钝，放行却可能立刻把玩家弹回原位。</p>
     */
    public static boolean canTriggerAgain(long nowTick, long lastTriggerTick) {
        if (lastTriggerTick < 0L) {
            return true;
        }
        return nowTick - lastTriggerTick >= REENTRY_COOLDOWN_TICKS;
    }

    /**
     * 玩家位置是否落在门的触发盒内（以门底中心为基准的轴对齐盒）。
     *
     * <pre>
     * |px - x| &lt;= TRIGGER_HALF_WIDTH          水平横向
     * py    ∈ [y - 0.1, y + TRIGGER_HEIGHT]  竖直（下沿略下沉，脚底站住不会漏判）
     * |pz - z| &lt;= TRIGGER_HALF_DEPTH          沿门法线的厚度
     * </pre>
     *
     * <p>深度方向用 {@link #TRIGGER_HALF_DEPTH} 而不是半宽，见该常量的说明。</p>
     */
    public static boolean insideTrigger(Point doorBase, double px, double py, double pz) {
        if (doorBase == null) {
            throw new IllegalArgumentException("门底坐标不能为 null");
        }
        double minY = doorBase.y() - TRIGGER_LOWER_MARGIN;
        double maxY = doorBase.y() + TRIGGER_HEIGHT;
        return Math.abs(px - doorBase.x()) <= TRIGGER_HALF_WIDTH
                && Math.abs(pz - doorBase.z()) <= TRIGGER_HALF_DEPTH
                && py >= minY
                && py <= maxY;
    }

    /**
     * 朝向 → 水平前进方向，返回 {@code {x, z}}。
     *
     * <p>用 Minecraft 的 yaw 约定：<b>yaw = 0 面向 +Z</b>，因此 {@code look.x = -sin(yaw)}、
     * {@code look.z = cos(yaw)}。这个符号是「出口朝向」最容易写反的地方 ——
     * 写反后玩家从门里出来会背对着门，看起来像「传送到了错误的一侧」。</p>
     *
     * <p>非有限 yaw 不做特殊处理（结果自然是 NaN），由 {@link Point} 的校验在
     * {@link #exitPoint} 处暴露成参数错误。</p>
     */
    public static double[] forward(double yawDegrees) {
        double radians = Math.toRadians(yawDegrees);
        return new double[] {-Math.sin(radians), Math.cos(radians)};
    }

    /**
     * 从 {@code from} 看向 {@code to} 的水平 yaw（度）。
     *
     * <p>{@link #forward(double)} 的逆运算：{@code forward(yaw) = (-sin, cos)}，
     * 所以 {@code yaw = atan2(-dx, dz)}。两处必须互为逆运算，改一处就要改另一处——
     * 这条对称性由测试钉住。</p>
     *
     * <p>用于「按两点架门」时让两扇门正对传送方向：玩家穿过去是继续往前走，
     * 而不是穿完还面朝门板。</p>
     *
     * @return yaw（度，未归一化；MC 的 yaw 可以直接取任意实数）
     * @throws IllegalArgumentException 两点重合时方向未定义
     */
    public static double yawToward(double fromX, double fromZ, double toX, double toZ) {
        double dx = toX - fromX;
        double dz = toZ - fromZ;
        if (dx * dx + dz * dz < 1.0E-12D) {
            throw new IllegalArgumentException("两点重合，方向未定义");
        }
        return Math.toDegrees(Math.atan2(-dx, dz));
    }

    /** 将水平速度按 Minecraft yaw 正方向旋转，返回 {@code {x, z}}。 */
    public static double[] rotateHorizontal(double x, double z, double yawDegrees) {
        if (!Double.isFinite(x) || !Double.isFinite(z) || !Double.isFinite(yawDegrees)) {
            throw new IllegalArgumentException("水平速度和旋转角度必须是有限值");
        }
        double radians = Math.toRadians(yawDegrees);
        double cos = Math.cos(radians);
        double sin = Math.sin(radians);
        return new double[] {x * cos - z * sin, x * sin + z * cos};
    }

    private static double planeDistance(Point door, double[] inward, double x, double z) {
        return (x - door.x()) * inward[0] + (z - door.z()) * inward[1];
    }

    /** A、D 是朝外的正面，B、C 和门平面本身显示虚空。 */
    public static boolean isEntranceSide(Point door, double yaw, double x, double z) {
        return planeDistance(door, forward(yaw), x, z) < 0;
    }

    /** 用两个服务端位置采样求轨迹与门面的交点，短步和一 tick 跨过整扇门使用同一判据。 */
    public static boolean crossesEntrance(Point door, double yaw, Point previous, Point current) {
        double[] inward = forward(yaw);
        double before = planeDistance(door, inward, previous.x(), previous.z());
        double after = planeDistance(door, inward, current.x(), current.z());
        if (before >= 0 || after < 0) {
            return false;
        }
        double t = -before / (after - before);
        double dx = previous.x() - door.x() + t * (current.x() - previous.x());
        double dz = previous.z() - door.z() + t * (current.z() - previous.z());
        double height = previous.y() - door.y() + t * (current.y() - previous.y());
        double lateral = dx * inward[1] - dz * inward[0];
        return Math.abs(lateral) <= TRIGGER_HALF_WIDTH && height >= -TRIGGER_LOWER_MARGIN && height <= TRIGGER_HEIGHT;
    }

    /**
     * 哪一侧的玩家进入了门：正数表示位于门朝向一侧，负数表示背向一侧。
     *
     * <p>玩家恰好落在门平面附近时，用水平速度反推进入侧，避免服务端 tick 采样点
     * 刚好越过平面时把出口随机固定到同一侧。静止且恰在平面上的退化情况固定返回 +1。</p>
     */
    public static int sideSign(Point doorBase, double yawDegrees,
                               double x, double z, double velocityX, double velocityZ) {
        if (doorBase == null || !Double.isFinite(yawDegrees)
                || !Double.isFinite(x) || !Double.isFinite(z)
                || !Double.isFinite(velocityX) || !Double.isFinite(velocityZ)) {
            throw new IllegalArgumentException("门姿态、玩家位置和速度必须是有限值");
        }

        double[] direction = forward(yawDegrees);
        double signedDistance = (x - doorBase.x()) * direction[0]
                + (z - doorBase.z()) * direction[1];
        if (signedDistance > 1.0E-4D) {
            return 1;
        }
        if (signedDistance < -1.0E-4D) {
            return -1;
        }

        double velocityTowardFront = velocityX * direction[0] + velocityZ * direction[1];
        return velocityTowardFront > 1.0E-4D ? -1 : 1;
    }

    /**
     * 出口点 = 门底 + 朝向 × {@code forwardOffset}，再上抬 0.1 格。
     *
     * <p>上抬的理由：出口坐标若正好等于方块底面，玩家会与脚下方块重叠，
     * 落地瞬间被挤压推送、甚至触发一次「卡在方块里」的脱困判定。
     * 抬 0.1 格既不改变所在方块，又能让物理先落地再稳定。</p>
     */
    public static Point exitPoint(Point exitBase, double yawDegrees, double forwardOffset) {
        if (exitBase == null) {
            throw new IllegalArgumentException("出口门底坐标不能为 null");
        }
        double[] dir = forward(yawDegrees);
        return exitBase.offset(dir[0] * forwardOffset, EXIT_LIFT, dir[1] * forwardOffset);
    }
}
