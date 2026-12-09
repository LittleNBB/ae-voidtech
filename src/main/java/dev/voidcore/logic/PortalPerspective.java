package dev.voidcore.logic;

/**
 * 虚空门对的<b>对端透视变换</b> —— 纯 JDK，零 MC / 渲染依赖。
 *
 * <h2>本类解决什么问题</h2>
 *
 * <p>「站在 A 门前往里看，看到的是 B 门后面的世界」这句话在数学上是一次<b>刚体变换</b>：
 * 把整个世界的坐标按「A 门对齐到 B 门」的方式绕竖直轴旋转 + 平移，再把摄像机一起变换过去。
 * 这次变换的输入只有「视角位姿 + 两扇门的底点与 yaw」，输出只有「对端视角位姿」——
 * 全是算术，不含任何 GL 调用。所以它可以被 JUnit 钉死，而渲染那一层（离屏重绘、门形遮罩、
 * 状态恢复。</p>
 *
 * <h2>为什么不能写死 180°</h2>
 *
 * <p>两扇门的朝向各自独立，玩家可以搭出 90°、45°、甚至同向的一对门。
 * 若在对端相机上写死「转 180°」，两端同向时画面会转到背面，两端成 90° 时画面会歪。
 * 唯一正确的量是 <b>yaw 差</b> {@code Δ = bYaw - aYaw}：</p>
 *
 * <pre>
 * 对端相机 yaw = 玩家 yaw + Δ + 180°   （把视线翻到目标门外侧）
 * 对端相机位置 = R_y(-Δ) · 玩家位置 + T，其中 T 使 A 门底点恰好落到 B 门底点
 * 对端相机 pitch 不变                  （绕竖直轴旋转不改变俯仰）
 * </pre>
 *
 * <h2>旋转方向为什么是 -Δ</h2>
 *
 * <p>Minecraft 的 yaw 约定是 <b>yaw = 0 面向 +Z</b>，水平朝向
 * {@code forward(yaw) = (-sin yaw, cos yaw)}（见 {@link VoidPortalRules#forward(double)}）。
 * 右手系绕 +Y 轴旋转 θ 的矩阵是</p>
 *
 * <pre>
 * x' =  x·cosθ + z·sinθ
 * z' = -x·sinθ + z·cosθ
 * </pre>
 *
 * <p>位置旋转角仍是 {@code -Δ}，所以相机位置相对门面的前后侧别保持不变。
 * 视线在位置旋转后再翻转 180°，使它从目标门的对应侧朝门外延伸，避免相机回看目标门的内侧。</p>
 *
 * <h2>为什么位置也要变换</h2>
 *
 * <p>只转朝向不够：玩家站在 A 门前 2 格，看到的角度取决于他相对门面的<b>横向偏移</b>
 * （往门左边站，看到的是对端偏右的部分）。这个偏移必须随旋转一起映射过去，
 * 否则对端画面永远是「从门正中直看」，玩家横移时画面不跟着动，一眼就假。
 * {@link #throughDoor} 因此对位置做完整的 {@code R·P + T}，而不是只给个固定视点。</p>
 *
 * <h2>重叠门对为什么必须拒绝</h2>
 *
 * <p>两扇门重合时，{@code R·P + T} 退化成恒等变换：摄像机被映射到它自己身上，
 * 于是「对端」与「本端」是同一处画面 —— 既是无意义的渲染，也是递归渲染自身的入口。
 * {@link #isRenderablePair} 把这条前置条件与 {@link VoidPortalRules#separatedEnough}
 * 绑在一起，跟服务端配对规则共用同一个阈值，避免出现「服务端认为能配、客户端认为不能画」
 * 的分歧。</p>
 */
public final class PortalPerspective {

    /** 位置比较的容差（格）。浮点往返误差远小于它，而真实几何差远大于它。 */
    private static final double POSITION_EPSILON = 1.0E-6D;

    /** yaw 比较的容差（度）。 */
    private static final double YAW_EPSILON = 1.0E-4D;

    private PortalPerspective() {
    }

    /**
     * 一扇门的姿态：底点中心 + 朝向。
     *
     * <p>故意不复用 {@code VoidPortalPair.Side}：那个 record 带 {@code Vec3}，一旦引用，
     * 本类与它的测试就都拖上了 Minecraft 依赖，测试源集只能靠实机验证。这里只留四个标量。</p>
     *
     * @param x   门底中心 X
     * @param y   门底中心 Y
     * @param z   门底中心 Z
     * @param yaw 门朝向（度，MC 约定：0 面向 +Z）
     */
    public record Door(double x, double y, double z, float yaw) {

        public Door {
            requireFinite(x, "门底 X");
            requireFinite(y, "门底 Y");
            requireFinite(z, "门底 Z");
            requireFinite(yaw, "门朝向");
        }

        /** 水平朝向 {@code {x, z}}，与 {@link VoidPortalRules#forward(double)} 同一约定。 */
        public double[] forward() {
            return VoidPortalRules.forward(this.yaw);
        }
    }

    /**
     * 一个视角位姿（相机或玩家眼睛）。
     *
     * @param x     眼睛 X
     * @param y     眼睛 Y
     * @param z     眼睛 Z
     * @param yaw   视线水平朝向（度）
     * @param pitch 视线俯仰（度，MC 约定：低头为负）
     */
    public record Pose(double x, double y, double z, float yaw, float pitch) {

        public Pose {
            requireFinite(x, "视线 X");
            requireFinite(y, "视线 Y");
            requireFinite(z, "视线 Z");
            requireFinite(yaw, "视线 yaw");
            requireFinite(pitch, "视线 pitch");
        }
    }

    /**
     * 把「玩家在 {@code from} 门处的视角」映射成「对端相机在 {@code to} 门处的视角」。
     *
     * <p>公式见类注释。竖直方向只按两门底点的高差平移（{@code to.y - from.y}），
     * 因为绕竖直轴的旋转不改变 Y：两扇门搭在不同高度时，玩家站得比 A 门底高 0.5 格，
     * 对端相机也就比 B 门底高 0.5 格。漏掉这步会让高台上的门对隔着门看到地面下方。</p>
     *
     * @param viewer 玩家视角位姿
     * @param from   玩家所在的那扇门（A 端）
     * @param to     要看向的那扇门（B 端）
     * @return 对端相机位姿；yaw 已归一化到 {@code (-180, 180]}
     * @throws IllegalArgumentException 任一参数为 {@code null}（按调用方错误处理，不抛 NPE）
     */
    public static Pose throughDoor(Pose viewer, Door from, Door to) {
        if (viewer == null || from == null || to == null) {
            throw new IllegalArgumentException("对端透视的视角与两端门都不能为 null");
        }

        double delta = yawDelta(from.yaw, to.yaw);

        // θ = -Δ，见类注释「旋转方向为什么是 -Δ」。
        double theta = Math.toRadians(-delta);
        double cos = Math.cos(theta);
        double sin = Math.sin(theta);

        // T = to - R·from：先算出 from 被旋转后的落点，再用它去求平移量。
        double rotatedFromX = from.x * cos + from.z * sin;
        double rotatedFromZ = -from.x * sin + from.z * cos;
        double translateX = to.x - rotatedFromX;
        double translateZ = to.z - rotatedFromZ;
        double translateY = to.y - from.y;

        double px = viewer.x * cos + viewer.z * sin + translateX;
        double pz = -viewer.x * sin + viewer.z * cos + translateZ;
        double py = viewer.y + translateY;

        // 归一化在 double 域里做，只在这里窄化一次；否则 float+double 会触发精度告警。
        // 位置保留相对门平面的侧别，视线则翻转 180°，使相机朝向离开目标门的方向。
        double yaw = normalizeYaw((double) viewer.yaw() + delta + 180.0D);
        return new Pose(px, py, pz, (float) yaw, viewer.pitch());
    }

    /**
     * 对端透视的<b>双向合成恒等性</b>检查用：把位姿按 {@code from→to} 变换后再按 {@code to→from} 变换回来。
     *
     * <p>这个函数本身不渲染，它的价值在测试里：真实透视要求「两扇门都正确显示对方视角」，
     * 也就是 A→B 与 B→A 必须互为逆变换。位置使用门朝向差旋转，视线每次经过门再翻转 180°，
     * 往返的两个 180° 会抵消。</p>
     *
     * @param viewer 玩家视角位姿
     * @param a      A 端门
     * @param b      B 端门
     * @return A→B 再 B→A 之后的位姿
     */
    public static Pose roundTrip(Pose viewer, Door a, Door b) {
        return throughDoor(throughDoor(viewer, a, b), b, a);
    }

    /**
     * 该门对是否<b>允许做对端透视</b>。
     *
     * <p>三条前置条件，任一不满足都必须退回「只画自己门面」：</p>
     * <ol>
     *   <li>两门不重合：重合时变换退化为恒等，等于渲染自身（递归入口），
     *       阈值复用 {@link VoidPortalRules#separatedEnough} / {@link VoidPortalRules#MIN_PAIR_SEPARATION}。</li>
     *   <li>两门朝向都是有限值：NaN 会让整条变换链变成 NaN，投到屏幕上是一层不动的糊面，
     *       比不画更难排查。</li>
     *   <li>水平朝向不是 0 向量：{@code forward()} 在有限 yaw 下恒为单位向量，这条只在
     *       上游传进非有限值时兜底，与第 2 条共同守住。</li>
     * </ol>
     *
     * @param a A 端门
     * @param b B 端门
     * @return 可做对端透视返回 {@code true}；{@code null} 输入返回 {@code false}
     */
    public static boolean isRenderablePair(Door a, Door b) {
        if (a == null || b == null) {
            return false;
        }
        if (!Float.isFinite(a.yaw()) || !Float.isFinite(b.yaw())) {
            return false;
        }
        double dx = a.x() - b.x();
        double dy = a.y() - b.y();
        double dz = a.z() - b.z();
        return VoidPortalRules.separatedEnough(dx * dx + dy * dy + dz * dz);
    }

    /**
     * 两门朝向之差，归一化到 {@code (-180, 180]}。
     *
     * <p>归一化的意义：{@code a = 170}、{@code b = -170} 的真实差是 <b>20°</b>，
     * 而不是 {@code -340°}。不做归一化时，{@code -340°} 与 {@code +20°} 在数学上等价、
     * 在浮点里却会累积误差，并且让「差值为 0」这类判断失效。</p>
     *
     * <p>返回 {@code (-180, 180]} 而不是 {@code [-180, 180)}：把 ±180 收敛到 +180，
     * 使正对面（最常见的门对形态）有唯一表示。</p>
     */
    public static double yawDelta(float a, float b) {
        double delta = b - a;
        delta %= 360.0D;
        if (delta <= -180.0D) {
            delta += 360.0D;
        } else if (delta > 180.0D) {
            delta -= 360.0D;
        }
        return delta;
    }

    /** 把任意 yaw 归一化到 {@code (-180, 180]}。 */
    public static float normalizeYaw(float yaw) {
        return (float) normalizeYaw((double) yaw);
    }

    /**
     * 把任意 yaw 归一化到 {@code (-180, 180]}（double 重载）。
     *
     * <p>存在的理由：{@code viewer.yaw + delta} 里 {@code delta} 是 double，
     * 结果被提升为 double。若只有 float 重载，调用点就必须写一个显式窄化转换，
     * 而那正是本类的编译器在 {@code -Xlint} 下会报「可能有损失」的位置。
     * 在 double 域里归一化再窄化一次，误差只出现一次且发生在最后一步。</p>
     */
    public static double normalizeYaw(double yaw) {
        double v = yaw % 360.0D;
        if (v <= -180.0D) {
            v += 360.0D;
        } else if (v > 180.0D) {
            v -= 360.0D;
        }
        return v;
    }

    /** 位置比较容差（格），供渲染层与测试共用，避免两处各写一个魔数。 */
    public static double positionEpsilon() {
        return POSITION_EPSILON;
    }

    /** yaw 比较容差（度），供渲染层与测试共用。 */
    public static double yawEpsilon() {
        return YAW_EPSILON;
    }

    // ------------------------------------------------------------------
    // 门面几何：透视遮罩与「玩家是否看向这扇门」的判定
    // ------------------------------------------------------------------

    /** 门面四角的顶点序号：左下 / 右下 / 右上 / 左上，与渲染器 drawFace 的绕序一致。 */
    public static final int CORNER_LEFT_BOTTOM = 0;
    public static final int CORNER_RIGHT_BOTTOM = 1;
    public static final int CORNER_RIGHT_TOP = 2;
    public static final int CORNER_LEFT_TOP = 3;

    /**
     * 门面在水平面内的<b>法线</b> {@code {x, z}}，即朝向在水平面内转 90°。
     *
     * <p>约定与 {@code VoidPortalRenderer} 的 {@code leftBase} / {@code rightBase} 严格一致：
     * 左侧底角 = 底点 <b>减去</b> 法线 × 半宽。两处算的是同一件事，任何一边改符号都会让
     * 遮罩与门面错开半个门宽 —— 透视画面会从门框侧面漏出来。</p>
     *
     * <p>用「旋转 90°」而不是再算一次三角函数：两条轴必须严格正交，否则门面宽度会随
     * yaw 轻微变化，遮罩边缘抖动。</p>
     */
    public static double[] normal(Door door) {
        double[] f = door.forward();
        return new double[] {-f[1], f[0]};
    }

    /**
     * 门面四角的世界坐标，顺序见 {@link #CORNER_LEFT_BOTTOM} 等常量。
     *
     * <p>这是透视渲染里唯一需要的「遮罩形状」：对端画面必须被裁到这个四边形内，
     * 而不是铺满整屏。它同时也是判断「某条视线是否穿过门洞」的唯一几何依据。</p>
     *
     * @param door      门的姿态
     * @param halfWidth 门面半宽（格）
     * @param height    门面高度（格，从门底往上算）
     * @return {@code [4][3]} 的数组，每行是 {@code {x, y, z}}
     * @throws IllegalArgumentException 半宽或高度非正、非有限
     */
    public static double[][] frameCorners(Door door, double halfWidth, double height) {
        if (door == null) {
            throw new IllegalArgumentException("门不能为 null");
        }
        if (!Double.isFinite(halfWidth) || halfWidth <= 0.0D) {
            throw new IllegalArgumentException("门面半宽必须为正的有限值，收到 " + halfWidth);
        }
        if (!Double.isFinite(height) || height <= 0.0D) {
            throw new IllegalArgumentException("门面高度必须为正的有限值，收到 " + height);
        }

        double[] n = normal(door);
        // 左方向 = -法线；右侧与它严格反向。
        double lux = -n[0] * halfWidth;
        double luz = -n[1] * halfWidth;
        double topY = door.y() + height;

        return new double[][] {
                {door.x() + lux, door.y(), door.z() + luz},
                {door.x() - lux, door.y(), door.z() - luz},
                {door.x() - lux, topY, door.z() - luz},
                {door.x() + lux, topY, door.z() + luz},
        };
    }

    /**
     * 视点位于门面的哪一侧：返回 {@code (eye - doorBase) · normal}。
     *
     * <p>正值表示在法线一侧，负值表示在背面。透视只需要在「玩家与门面同侧且朝门看」时启用；
     * 玩家绕到背面时若还按正面算，画面会左右镜像 —— 这类错误在门对两侧造型对称时
     * 肉眼几乎看不出来，所以把它做成一个可断言的返回值而不是隐含在代码里。</p>
     */
    public static double sideOf(Door door, Pose eye) {
        if (door == null || eye == null) {
            throw new IllegalArgumentException("门与视点都不能为 null");
        }
        double[] n = normal(door);
        return (eye.x() - door.x()) * n[0] + (eye.z() - door.z()) * n[1];
    }

    /**
     * 视线是否真正<b>穿过这扇门的门洞</b>（射线与门面平面求交，再判交点是否落在矩形内）。
     *
     * <p>这是验收目标 1「玩家看向任一门面时」的判定，也是避免无谓离屏渲染的开关：
     * 玩家背对门、或只是从门边擦过时，交点为负距离或落在矩形外，此时不该做任何透视工作。</p>
     *
     * <p>求交用水平法线，因此可用纯代数求解：</p>
     * <pre>
     * t = ((doorBase - eye) · n) / (look · n)
     * 交点 = eye + look · t
     * 有效当且仅当 t &gt; 0 且交点落在 [底点, 底点+高度] × [-半宽, +半宽]
     * </pre>
     *
     * <p><b>视线与门面平行时 {@code look·n == 0}</b>：分母为零，此时无论玩家站哪都看不到
     * 门内，返回 {@code false} 而不是让 {@code t} 变成 ±Infinity —— 那个 Infinity 会一路传进
     * 相机坐标，投到屏幕上是「门面贴图瞬间缩成一个点」然后画面崩掉。</p>
     *
     * @param door      门
     * @param eye       视点
     * @param halfWidth 门面半宽
     * @param height    门面高度
     * @return 视线穿过门洞返回 {@code true}
     */
    public static boolean looksThroughDoor(Door door, Pose eye, double halfWidth, double height) {
        if (door == null || eye == null) {
            throw new IllegalArgumentException("门与视点都不能为 null");
        }
        double[] n = normal(door);

        // 视线单位向量（MC 约定：yaw 0 面向 +Z，pitch 低头为负）。
        double[] flat = VoidPortalRules.forward(eye.yaw());
        double pitchRad = Math.toRadians(eye.pitch());
        double ly = -Math.sin(pitchRad);
        double horizontalScale = Math.cos(pitchRad);
        double lx = flat[0] * horizontalScale;
        double lz = flat[1] * horizontalScale;

        double denominator = lx * n[0] + lz * n[1];
        if (Math.abs(denominator) < 1.0E-9D) {
            // 视线与门面平行（含正对门边擦过）：看不到门内。
            return false;
        }

        double numerator = (door.x() - eye.x()) * n[0] + (door.z() - eye.z()) * n[1];
        double t = numerator / denominator;
        if (!(t > 0.0D) || !Double.isFinite(t)) {
            return false;
        }

        double hitY = eye.y() + ly * t;
        if (hitY < door.y() || hitY > door.y() + height) {
            return false;
        }

        // 横向偏移：沿门面横向单位轴（法线在水平面内转 90°）度量。
        double ax = -n[1];
        double az = n[0];
        double offset = (eye.x() + lx * t - door.x()) * ax + (eye.z() + lz * t - door.z()) * az;
        return Math.abs(offset) <= halfWidth;
    }

    /**
     * 视线从 {@code eye} 看向 {@code target} 时，是否<b>穿过</b> {@code through} 的门面矩形。
     *
     * <p>用途：判定一扇门此刻是否正被「隔着另一扇门」看到。若为真，那扇门的门框
     * 就不该画出来 —— 因为门洞里显示的是「站在它那个位置的视角」，
     * 它自己理应落在画面之外，否则会在门洞里露出一个多余的门框。</p>
     *
     * <h2>为什么不是「离哪扇门近」</h2>
     *
     * <p>按距离判断会让远处的门从世界里彻底消失：玩家绕到侧面、或者退后几步，
     * 那扇门就凭空不见了。这里只在<b>视线真的从门洞里穿过去</b>时才成立，
     * 其余任何视角都返回 {@code false}，门照常绘制。</p>
     *
     * <h2>判定步骤</h2>
     *
     * <ol>
     *   <li>取 {@code through} 的门面四角，构造宽轴 / 高轴 / 法线三根正交轴；</li>
     *   <li>眼睛与目标门必须分居门平面<b>两侧</b>，否则连线不穿门面，直接返回 {@code false}；</li>
     *   <li>求连线与门平面的交点，换算到门面局部坐标，落在 [0,1]×[0,1] 内才算穿过门洞。
     *       这一步不能省：光看「分居两侧」会把门框旁边擦过去的情形也判成穿过。</li>
     * </ol>
     *
     * @param eye     视点
     * @param through 视线可能要穿过的门
     * @param target  被看向的门
     * @param halfWidth 门面半宽
     * @param height    门面高度
     * @return 视线确实穿过 {@code through} 的门面矩形返回 {@code true}
     */
    public static boolean isSeenThrough(
            Pose eye, Door through, Door target, double halfWidth, double height
    ) {
        if (eye == null || through == null || target == null) {
            return false;
        }
        double[][] corners = frameCorners(through, halfWidth, height);
        double[] leftBottom = corners[CORNER_LEFT_BOTTOM];
        double[] rightBottom = corners[CORNER_RIGHT_BOTTOM];
        double[] leftTop = corners[CORNER_LEFT_TOP];

        // 宽轴（左下→右下）与高轴（左下→左上）。门面是矩形，两轴天然正交。
        double wx = rightBottom[0] - leftBottom[0];
        double wy = rightBottom[1] - leftBottom[1];
        double wz = rightBottom[2] - leftBottom[2];
        double hx = leftTop[0] - leftBottom[0];
        double hy = leftTop[1] - leftBottom[1];
        double hz = leftTop[2] - leftBottom[2];

        double wLenSqr = wx * wx + wy * wy + wz * wz;
        double hLenSqr = hx * hx + hy * hy + hz * hz;
        if (wLenSqr < 1.0E-9D || hLenSqr < 1.0E-9D) {
            return false;
        }

        // 法线 = 宽轴 × 高轴，归一化。门是平面，法线就是它的朝向。
        double nx = wy * hz - wz * hy;
        double ny = wz * hx - wx * hz;
        double nz = wx * hy - wy * hx;
        double nLen = Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (nLen < 1.0E-9D) {
            return false;
        }
        nx /= nLen;
        ny /= nLen;
        nz /= nLen;

        // 眼睛与目标门到门平面的有符号距离。同号 = 同一侧，连线不穿门面。
        double eyeSide = (eye.x() - leftBottom[0]) * nx
                + (eye.y() - leftBottom[1]) * ny
                + (eye.z() - leftBottom[2]) * nz;
        double targetSide = (target.x() - leftBottom[0]) * nx
                + (target.y() - leftBottom[1]) * ny
                + (target.z() - leftBottom[2]) * nz;
        if (eyeSide * targetSide >= 0.0D) {
            return false;
        }

        // 连线与门平面的交点，参数化到 t ∈ (0,1)。
        double t = eyeSide / (eyeSide - targetSide);
        double px = eye.x() + t * (target.x() - eye.x());
        double py = eye.y() + t * (target.y() - eye.y());
        double pz = eye.z() + t * (target.z() - eye.z());

        // 交点换算到门面局部坐标，落在 [0,1]×[0,1] 内才算真的穿过门洞。
        double dx = px - leftBottom[0];
        double dy = py - leftBottom[1];
        double dz = pz - leftBottom[2];
        double u = (dx * wx + dy * wy + dz * wz) / wLenSqr;
        double v = (dx * hx + dy * hy + dz * hz) / hLenSqr;
        return u > 0.0D && u < 1.0D && v > 0.0D && v < 1.0D;
    }

    private static void requireFinite(double value, String name) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(name + "必须是有限值，收到 " + value);
        }
    }

    private static void requireFinite(float value, String name) {
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException(name + "必须是有限值，收到 " + value);
        }
    }
}
