package dev.voidcore.logic;

/**
 * 球形侵蚀领域的<b>几何与节奏</b>（纯函数，零 Minecraft 依赖，可单测）。
 *
 * <h2>规格</h2>
 *
 * <p>以玩家当前位置为球心启动一次领域：<b>直径 16 格 = 半径 8 格</b>的球，
 * 按离球心的距离<b>从内到外、每个整数半径一层</b>向外扩张，
 * <b>半径每 2 tick 增加 1 格</b>，因此半径 8 的球<b>共 16 tick 完成</b>。
 * 超出世界高度的坐标略过。</p>
 *
 * <h2>时间表（唯一真相，逐条可测）</h2>
 *
 * <pre>
 * tick  0 → 处理半径 0 的球壳（1 格）
 * tick  2 → 处理半径 1 的球壳（26 格）
 * tick  4 → 半径 2
 * ...
 * tick 16 → 处理半径 8 的球壳（6 格），脉冲结束
 * </pre>
 *
 * <p>即 {@code layerStart(r) = 2 * r}，{@code TOTAL_TICKS = 2 * RADIUS = 16}，
 * 层的数量 {@code LAYER_COUNT = RADIUS + 1 = 9}。相邻两层之间空转 1 tick，
 * 这个空转<b>不是浪费</b>：它正是「半径每 2 tick 才增加一格」这个可观察节奏本身。</p>
 *
 * <h2>为什么每层在<b>单个</b> tick 内做完</h2>
 *
 * <p>规格把「每 2 tick 外扩一格」定为节奏，而不是「把一层的活摊到 2 tick 里」。
 * 若摊开，半径 r 要到 tick {@code 2r+2} 才完成，最后一层就会在 18 tick 收尾，
 * 与「16 tick 完成」冲突。所以每层的整片球壳在它自己的那一 tick 内处理完。</p>
 *
 * <p><b>代价要说清</b>：最大的第 7 层有 738 格，会在单 tick 内产生 738 次
 * {@code setBlock}。这是规格选择的结果，不是疏忽 —— 实测层大小见
 * {@link #layerSize(int)}（1, 26, 66, 158, 234, 410, 470, 738, 6）。
 * 若将来要削峰，正确的做法是改规格（把节奏改成「每 2 tick 推进半层」或降低半径），
 * 而不是在本类里偷偷引入第二套时间表。</p>
 *
 * <h2>为什么层是「球壳」而不是「半径 ≤ r 的实心球」</h2>
 *
 * <p>实心球会让内圈被反复处理（第 r 层把 0..r 全做一遍），总工作量是 O(r³) 的立方增长。
 * 球壳只碰<b>新进入</b>的那一层，每格恰好一次 —— 总格数就是球的整数格数
 * {@link #TOTAL_BLOCKS} = 2109。</p>
 *
 * <h2>为什么要预计算球壳偏移</h2>
 *
 * <p>如果按包围盒扫描再筛「是否属于本层」，半径 7 那层要扫 {@code 15³ = 3375} 个点
 * 才得到 738 个格 —— 扫描成本是有效工作的 4.5 倍。预计算每层的偏移列表（共 2109 项）之后，
 * 每 tick 处理的<b>恰好</b>是要转化的格数。</p>
 *
 * <h2>为什么还要一份「扁平顺序」的视图（{@link #cellLayer(int)} 等）</h2>
 *
 * <p>领域进入维持期后需要做 presence 巡检：每个 tick 只巡一段（<b>不做全服/全球扫描</b>），
 * 巡检游标就是一个 {@code 0..TOTAL_BLOCKS-1} 的扁平下标。扁平顺序固定为
 * 「层 0 → 层 8，层内索引升序」，因此游标推进与几何形状解耦，可以跨 tick 断点续扫。</p>
 *
 * <h2>为什么归属位图的下标是「包围盒内扁平位」而不是球内序号</h2>
 *
 * <p>归属位图（{@code BitSet}）要回答的问题是「这个坐标是不是我转化的」。
 * 用包围盒下标 {@link #ownershipIndex(int, int, int)}（{@code 17³ = 4913} 位 ≈ 614 字节）
 * 就能从坐标直接算出下标，<b>不需要</b>任何从坐标反查球内序号的表或哈希；
 * 而用球内序号则需要一张 2109 项的反查表，还必须在越界坐标上做特殊判定。</p>
 */
public final class VoidErosionSphere {

    /** 球半径（格）。直径 16 格 → 半径 8 格。 */
    public static final int RADIUS = 8;

    /** 半径每多少个 tick 增加 1 格（收回同样是每 2 tick 一层，只是方向相反）。 */
    public static final int TICKS_PER_LAYER = 2;

    /** 层的数量：半径 {@code 0..RADIUS} 各一层。 */
    public static final int LAYER_COUNT = RADIUS + 1;

    /** 完成一次脉冲的总 tick 数：{@code RADIUS * TICKS_PER_LAYER} = 16。 */
    public static final int TOTAL_TICKS = RADIUS * TICKS_PER_LAYER;

    /** 球心包围盒的边长（{@code 2R + 1 = 17}）。 */
    public static final int BOX_SIDE = 2 * RADIUS + 1;

    /** 包围盒的整数格总数（{@code 17³ = 4913}）：归属位图的位宽。 */
    public static final int BOX_CELLS = BOX_SIDE * BOX_SIDE * BOX_SIDE;

    /** 半径 8 球的整数格总数。 */
    public static final int TOTAL_BLOCKS;

    /** 偏移打包用的位宽（{@code 0..16} 需要 5 位）。 */
    private static final int OFFSET_BITS = 5;
    private static final int OFFSET_MASK = (1 << OFFSET_BITS) - 1;

    /** 每层的球壳偏移（打包：{@code (dx+R) | (dy+R)<<5 | (dz+R)<<10}）。 */
    private static final int[][] SHELL_OFFSETS = new int[LAYER_COUNT][];

    /** 扁平顺序（层 0 在前）下每格的层号，长度 {@link #TOTAL_BLOCKS}。 */
    private static final int[] CELL_LAYER;

    /** 扁平顺序下每格的打包偏移，长度 {@link #TOTAL_BLOCKS}。 */
    private static final int[] CELL_PACKED;

    /** 每层最大的单 tick 处理量（= 该层格数，因为整层在一个 tick 内做完）。 */
    public static final int MAX_BLOCKS_PER_TICK;

    static {
        // ① 先统计每层格数，好一次性分配数组（避免中途扩容）。
        int[] sizes = new int[LAYER_COUNT];
        for (int dx = -RADIUS; dx <= RADIUS; dx++) {
            for (int dy = -RADIUS; dy <= RADIUS; dy++) {
                for (int dz = -RADIUS; dz <= RADIUS; dz++) {
                    if (dx * dx + dy * dy + dz * dz <= RADIUS * RADIUS) {
                        sizes[shellIndex(dx, dy, dz)]++;
                    }
                }
            }
        }
        int total = 0;
        int max = 0;
        for (int layer = 0; layer < LAYER_COUNT; layer++) {
            SHELL_OFFSETS[layer] = new int[sizes[layer]];
            total += sizes[layer];
            max = Math.max(max, sizes[layer]);
        }
        TOTAL_BLOCKS = total;
        MAX_BLOCKS_PER_TICK = max;

        // ② 填充偏移。遍历顺序固定（x→y→z 升序），因此同一层内的索引是确定的、可复现的。
        int[] fill = new int[LAYER_COUNT];
        for (int dx = -RADIUS; dx <= RADIUS; dx++) {
            for (int dy = -RADIUS; dy <= RADIUS; dy++) {
                for (int dz = -RADIUS; dz <= RADIUS; dz++) {
                    if (dx * dx + dy * dy + dz * dz > RADIUS * RADIUS) {
                        continue;
                    }
                    int layer = shellIndex(dx, dy, dz);
                    SHELL_OFFSETS[layer][fill[layer]++] = pack(dx, dy, dz);
                }
            }
        }

        // ③ 再按「层 0 → 层 8，层内索引升序」展开成扁平视图（维持期巡检游标用）。
        CELL_LAYER = new int[TOTAL_BLOCKS];
        CELL_PACKED = new int[TOTAL_BLOCKS];
        int cursor = 0;
        for (int layer = 0; layer < LAYER_COUNT; layer++) {
            for (int index = 0; index < SHELL_OFFSETS[layer].length; index++) {
                CELL_LAYER[cursor] = layer;
                CELL_PACKED[cursor] = SHELL_OFFSETS[layer][index];
                cursor++;
            }
        }
    }

    private VoidErosionSphere() {
    }

    private static int pack(int dx, int dy, int dz) {
        return (dx + RADIUS) | ((dy + RADIUS) << OFFSET_BITS) | ((dz + RADIUS) << (OFFSET_BITS * 2));
    }

    /**
     * 某个偏移量落在第几层（球壳序号）。
     *
     * <p>返回 {@code floor(sqrt(dx²+dy²+dz²))}：球心（全 0）是第 0 层，
     * 距离 {@code [1,2)} 是第 1 层……距离恰好等于 {@link #RADIUS} 的点仍在第 8 层
     * （{@code floor(8.0) == 8}），所以半径 8 的球共 9 层。</p>
     */
    public static int shellIndex(int dx, int dy, int dz) {
        double distance = Math.sqrt((double) (dx * dx + dy * dy + dz * dz));
        return (int) Math.floor(distance);
    }

    /** 某个偏移量是否在球内（含球面）。 */
    public static boolean inside(int dx, int dy, int dz) {
        return dx * dx + dy * dy + dz * dz <= RADIUS * RADIUS;
    }

    /** 第 {@code layer} 层有多少格。 */
    public static int layerSize(int layer) {
        return layer < 0 || layer >= LAYER_COUNT ? 0 : SHELL_OFFSETS[layer].length;
    }

    /** 第 {@code layer} 层在哪个 tick 被处理（{@code 2 * layer}）。 */
    public static int layerStart(int layer) {
        return layer < 0 || layer >= LAYER_COUNT ? TOTAL_TICKS : layer * TICKS_PER_LAYER;
    }

    /**
     * 第 {@code layer} 层第 {@code index} 个球壳偏移的 X 分量（相对球心）。
     *
     * <p>三个分量方法而不是返回数组：脉冲的循环里不要为每格分配一个对象。</p>
     */
    public static int offsetX(int layer, int index) {
        return (SHELL_OFFSETS[layer][index] & OFFSET_MASK) - RADIUS;
    }

    /** 见 {@link #offsetX}。 */
    public static int offsetY(int layer, int index) {
        return ((SHELL_OFFSETS[layer][index] >>> OFFSET_BITS) & OFFSET_MASK) - RADIUS;
    }

    /** 见 {@link #offsetX}。 */
    public static int offsetZ(int layer, int index) {
        return ((SHELL_OFFSETS[layer][index] >>> (OFFSET_BITS * 2)) & OFFSET_MASK) - RADIUS;
    }

    /**
     * 该 tick 正在处理第几层。
     *
     * <p>{@code elapsedTicks} 从 0 开始：0→层 0，2→层 1，……，16→层 8。
     * 超过 {@link #TOTAL_TICKS} 返回 {@link #LAYER_COUNT}（表示「已经全部做完」）。</p>
     */
    public static int layerAt(int elapsedTicks) {
        if (elapsedTicks < 0) {
            return 0;
        }
        if (elapsedTicks > TOTAL_TICKS) {
            return LAYER_COUNT;
        }
        // 奇数 tick（1,3,5...）与它前面的偶数 tick 同层 —— 那正是「半径每 2 tick 才加一格」。
        return Math.min(elapsedTicks / TICKS_PER_LAYER, LAYER_COUNT - 1);
    }

    /** 是否已在 {@code elapsedTicks} 这一刻（含）完成全部层。 */
    public static boolean finishedAt(int elapsedTicks) {
        return elapsedTicks >= TOTAL_TICKS;
    }

    /**
     * 第 {@code layer} 层在 {@code elapsedTicks} 这一 tick 应当处理的格数。
     *
     * <p>整层只在它自己的那一个 tick 内处理（{@link #layerStart}），其余 tick 返回 0 ——
     * 中间的空转就是「半径每 2 tick 加一格」的节奏。</p>
     */
    public static int sliceFor(int layer, int elapsedTicks) {
        if (layer < 0 || layer >= LAYER_COUNT) {
            return 0;
        }
        return elapsedTicks == layerStart(layer) ? layerSize(layer) : 0;
    }

    /** 半径 ≤ {@code layer} 的实心球格数（诊断/预分配用）。 */
    public static int solidCount(int layer) {
        int clamped = Math.max(0, Math.min(layer, RADIUS));
        int count = 0;
        for (int dx = -clamped; dx <= clamped; dx++) {
            for (int dy = -clamped; dy <= clamped; dy++) {
                for (int dz = -clamped; dz <= clamped; dz++) {
                    if (dx * dx + dy * dy + dz * dz <= clamped * clamped) {
                        count++;
                    }
                }
            }
        }
        return count;
    }

    // =====================================================================
    // 归属于归属位图 / 维持期巡检的纯几何（收回与巡检都靠这几个方法，不新增表）
    // =====================================================================

    /**
     * 包围盒内的扁平下标（{@code 0..BOX_CELLS-1}），用作<b>归属位图</b>的位下标。
     *
     * <p>只对球内坐标有意义（球外坐标算出来的位永远保持 {@code false}）。
     * 用坐标直接算，避免维护一张 2109 项的反查表。</p>
     */
    public static int ownershipIndex(int dx, int dy, int dz) {
        return ((dx + RADIUS) * BOX_SIDE + (dy + RADIUS)) * BOX_SIDE + (dz + RADIUS);
    }

    /** 扁平顺序下的球内格总数（{@code == TOTAL_BLOCKS}）。 */
    public static int cellCount() {
        return TOTAL_BLOCKS;
    }

    /** 扁平顺序下第 {@code flat} 格的层号。 */
    public static int cellLayer(int flat) {
        return CELL_LAYER[flat];
    }

    /** 扁平顺序下第 {@code flat} 格的 X 分量（相对球心）。 */
    public static int cellX(int flat) {
        return (CELL_PACKED[flat] & OFFSET_MASK) - RADIUS;
    }

    /** 见 {@link #cellX}。 */
    public static int cellY(int flat) {
        return ((CELL_PACKED[flat] >>> OFFSET_BITS) & OFFSET_MASK) - RADIUS;
    }

    /** 见 {@link #cellX}。 */
    public static int cellZ(int flat) {
        return ((CELL_PACKED[flat] >>> (OFFSET_BITS * 2)) & OFFSET_MASK) - RADIUS;
    }

    /**
     * 收回第 {@code step} 步（0 起）处理哪一层：<b>从最外层往中心</b>，即 {@code RADIUS - step}。
     *
     * <p>step 0 → 层 8（6 格），step 1 → 层 7（738 格）……step 8 → 层 0（球心）。</p>
     */
    public static int retractLayerAt(int step) {
        return RADIUS - step;
    }

    /**
     * 收回第 {@code step} 步在收回开始后的第几个 tick 执行（{@code 2 * step}）。
     *
     * <p>与扩张共用同一个节奏常量：<b>每 2 tick 一层</b>，只是层号反向。
     * 因此一次完整收回同样是 {@code 2 * RADIUS = 16} tick 跨度的 9 步。</p>
     */
    public static int retractLayerStart(int step) {
        return step < 0 ? 0 : step * TICKS_PER_LAYER;
    }

    /** 收回一共几步（层数）。 */
    public static int retractSteps() {
        return LAYER_COUNT;
    }
}
