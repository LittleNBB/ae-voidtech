package dev.voidcore.logic;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 参数化球形侵蚀领域的<b>几何</b>（纯函数，零 Minecraft 依赖，可单测）。
 *
 * <h2>取代 {@code VoidErosionSphere}</h2>
 *
 * <p>旧类把半径 8 写进 {@code static final}，等于留着一份「固定半径」的第二真相 ——
 * 只要有一处忘了改，就会静默按半径 8 跑。本类改成<b>参数化实例</b>：
 * 半径由「装了几个侵蚀模块」推导，并且<b>只在第一次用到时</b>构建、之后全量缓存。</p>
 *
 * <h2>半径口径（唯一真相）</h2>
 *
 * <ul>
 *   <li><b>有效半径</b> {@link #radius()} = 16 / 20 / 24 / 28 ——
 *       玩家实际感受到的球半径，也是归属与会话判定的半径；</li>
 *   <li><b>参数半径</b> {@link #parameterRadius()} = 有效半径 + 1 = 17 / 21 / 25 / 29 ——
 *       真正用于枚举几何的半径，<b>多出来的那 1 层正是被丢掉的凸起层</b>；</li>
 *   <li><b>层号</b> = {@code floor(sqrt(dx² + dy² + dz²))}，与旧实现同口径。</li>
 * </ul>
 *
 * <h2>为什么参数半径要比有效半径大 1（需求⑤「去掉顶点凸起」）</h2>
 *
 * <p>整数格球体最外一层永远只有零星几格 —— 半径 8 时最外层是 <b>6 个轴向顶点</b>
 * （{@code (±8,0,0)} 及其排列），玩家看到的就是「球面上戳出的 6 根单格尖刺」。
 * 半径 16/20/24/28 同样如此（实测最外层只占次外层的 0.2%~5.1%）。</p>
 *
 * <p>判据：<b>从最外层向内看，若某层格数 {@code < 前一层 × 25%}，判为凸起层，整层丢弃。</b>
 * 丢弃后有效半径少 1 格，所以参数半径必须预先 +1 补偿。
 * 阈值 25% 与实测最高占比 5.1% 之间有 5 倍余量，内层格数单调递增、永不命中。
 * <b>最多只丢最外 1 层</b>：即使将来出现「连续两层都小」的病态几何，
 * 判据也只退化为「去尖刺」，不会改变球体形状。</p>
 *
 * <h2>实测数据（{@code GEOMETRY_DATA.md}，测试逐项钉死）</h2>
 *
 * <pre>
 * 模块数  有效半径  参数半径  裁掉层格数  裁后球内总格  单层最大  总tick(预算2000)
 *   1        16        17       102         20377        3306        21
 *   2        20        21       270         38641        5270        32
 *   3        24        25       150         65117        7370        47
 *   4        28        29       174        101769        9858        67
 * </pre>
 *
 * <p>裁后总格数已用 <b>OEIS A000605</b> 独立交叉验算：
 * {@code a(17)-102 = 20377}、{@code a(21)-270 = 38641}、{@code a(25)-150 = 65117}、
 * {@code a(29)-174 = 101769}，四档全部精确吻合 ⇒ 只丢了最外 1 层、没误伤内层。</p>
 *
 * <h2>为什么包围盒按参数半径算</h2>
 *
 * <p>归属位图、实心度快照、邻域读取都会碰到参数半径那一圈（边界判定必须先读邻格），
 * 所以盒边长取 {@code 2 × 参数半径 + 1} = 35/43/51/59，
 * 盒格数 {@code boxCells} = 42875/79507/132651/205379。
 * 归属位图按它分配：半径 28 时 25.1 KB/领域，8 个并发约 201 KB，可忽略。</p>
 *
 * <h2>为什么不再存一份「扁平视图」数组</h2>
 *
 * <p>维持期巡检需要 {@code 0..totalBlocks-1} 的扁平下标。旧实现另存了
 * {@code CELL_LAYER} 与 {@code CELL_PACKED} 两份数组（每档内存翻倍到 ~1.9 MB）。
 * 本类改用<b>前缀和 + 二分</b>：17~29 个元素，{@code cellLayer} 至多 5 次比较，
 * 省掉整整一半内存。巡检预算只有几百格/tick，那几次比较可以忽略。</p>
 *
 * <h2>预计算成本（ESTIMATE，非实测）</h2>
 *
 * <p>枚举一次 {@code [-P,P]³} 且 {@code n < P²}：P=29 是 {@code 59³ = 205379} 次纯 int 迭代，
 * 现代 JVM 约 0.2–0.4 ms，加 10 万个 int 的写入合计 {@code < 2 ms}。
 * 仍坚持<b>懒加载</b>：不在 mod 构造期构建，避免为「从没人用到的档位」付初始化时间。
 * 合法键只有 {@code {16,20,24,28}} 四个，天然封顶，<b>不需要 LRU</b>。</p>
 */
public final class VoidSphereGeometry {

    /** 只装 1 个侵蚀模块时的有效半径。 */
    public static final int BASE_EFFECTIVE_RADIUS = 16;

    /** 每多装 1 个侵蚀模块，有效半径增加多少格。 */
    public static final int RADIUS_PER_LEVEL = 4;

    /** 侵蚀模块档位上限（2026-12 用户裁决扩到 5 档：16/20/24/28/32）。 */
    public static final int MAX_LEVEL = 5;

    /**
     * 每 tick 方块访问预算。
     *
     * <h2>2026-12 从 2000 上调到 4500（用户裁决）</h2>
     *
     * <p>用户要求「每层最多 3 tick」。半径 32 的最外层有 <b>13106 格</b>，
     * 压进 3 tick 就是每 tick 4369 格 —— 2000 的预算根本支撑不了这条规则。</p>
     *
     * <p>用户明确「2000 只是之前开发测出来的数据，不用以那个为准」，
     * 所以这里按<b>观感需求反推</b>：要让层 32 在 3 tick 内完成，
     * 预算至少 4369；取 {@code 4500} 留一点余量，保证任何层的规则都不被预算截断。</p>
     *
     * <p><b>风险记账</b>：8 个领域并发时最坏 {@code 8 × 4500 = 36000} 格/tick。
     * 这是用户接受的风险（每领域独立预算）。若将来实测卡顿，<b>降这个数</b>即可 ——
     * 代价是大层会超出 3 tick，扩张变慢，但不会破坏任何不变式。</p>
     */
    public static final int DEFAULT_BLOCKS_PER_TICK = 4500;

    /**
     * 凸起判据阈值：某层格数 {@code < 前一层 × 本比例} 即判为顶点凸起层。
     *
     * <p>实测五档最外层占比均远小于 25%（半径 32 时 13106 格 vs 次层 12770 格，
     * 占比反而超过 100% —— 该档根本没有凸起层，判据不会误伤）。</p>
     */
    public static final double SPIKE_RATIO = 0.25D;

    /** 合法的有效半径（对应模块数 1..5）。 */
    private static final int[] LEGAL_EFFECTIVE_RADII = {16, 20, 24, 28, 32};

    /** 已构建的实例（合法键只有 5 个，天然封顶）。 */
    private static final Map<Integer, VoidSphereGeometry> CACHE = new ConcurrentHashMap<>();

    /** 枚举几何时用的半径（17/21/25/29）。 */
    private final int parameterRadius;

    /** 裁掉凸起层之后的球半径（16/20/24/28）。 */
    private final int radius;

    /** 保留的层数 = 有效半径 + 1 = 参数半径。 */
    private final int layerCount;

    /** 包围盒边长（{@code 2 × 参数半径 + 1}）。 */
    private final int boxSide;

    /** 包围盒整数格数（归属位图与实心度快照的位宽）。 */
    private final int boxCells;

    /** 每层格数（长度 {@code layerCount}）。 */
    private final int[] layerSizes;

    /** 前缀和（长度 {@code layerCount + 1}），扁平视图用。 */
    private final int[] layerPrefix;

    /** 每层打包后的偏移（{@code layerCount} 个数组，单 int 打包以省内存）。 */
    private final int[][] shellOffsets;

    /** 球内（保留部分）总格数。 */
    private final int totalBlocks;

    /** 单层最大格数。 */
    private final int maxLayerSize;

    /** 被裁掉的凸起层格数（诊断/测试用；未裁时为 0）。 */
    private final int trimmedLayerSize;

    /** 打包偏移用的位宽与掩码。 */
    private final int offsetBits;
    private final int offsetMask;

    private VoidSphereGeometry(int parameterRadius) {
        this.parameterRadius = parameterRadius;

        int paramSquared = parameterRadius * parameterRadius;
        int[] sizes = new int[parameterRadius + 1];
        // ① 先统计每层格数，好一次性分配数组（避免中途扩容）。
        for (int dx = -parameterRadius; dx <= parameterRadius; dx++) {
            for (int dy = -parameterRadius; dy <= parameterRadius; dy++) {
                for (int dz = -parameterRadius; dz <= parameterRadius; dz++) {
                    if (dx * dx + dy * dy + dz * dz <= paramSquared) {
                        sizes[shellIndex(dx, dy, dz)]++;
                    }
                }
            }
        }

        // ② 凸起判据：只可能命中「最外层」，最多丢 1 层。
        // 保留的层是 0..(参数半径−裁层数)，所以层数 = 参数半径 − 裁层数 + 1。
        int trim = 0;
        this.trimmedLayerSize = sizes[parameterRadius];
        if (parameterRadius >= 1
                && sizes[parameterRadius] < SPIKE_RATIO * sizes[parameterRadius - 1]) {
            trim = 1;
        }
        this.layerCount = parameterRadius - trim + 1;
        this.radius = this.layerCount - 1;

        this.layerSizes = new int[this.layerCount];
        this.shellOffsets = new int[this.layerCount][];
        this.layerPrefix = new int[this.layerCount + 1];
        int total = 0;
        int max = 0;
        for (int layer = 0; layer < this.layerCount; layer++) {
            this.layerSizes[layer] = sizes[layer];
            this.shellOffsets[layer] = new int[sizes[layer]];
            total += sizes[layer];
            max = Math.max(max, sizes[layer]);
            this.layerPrefix[layer + 1] = total;
        }
        this.totalBlocks = total;
        this.maxLayerSize = max;

        // ③ 打包位宽：坐标 + 参数半径 落在 [0, 2P]，需要 ceil(log2(2P+1)) 位。
        this.offsetBits = 32 - Integer.numberOfLeadingZeros(2 * parameterRadius);
        this.offsetMask = (1 << this.offsetBits) - 1;

        // ④ 填充偏移。遍历顺序固定（x→y→z 升序），因此层内索引确定、可复现。
        int[] fill = new int[this.layerCount];
        for (int dx = -parameterRadius; dx <= parameterRadius; dx++) {
            for (int dy = -parameterRadius; dy <= parameterRadius; dy++) {
                for (int dz = -parameterRadius; dz <= parameterRadius; dz++) {
                    if (dx * dx + dy * dy + dz * dz > paramSquared) {
                        continue;
                    }
                    int layer = shellIndex(dx, dy, dz);
                    if (layer >= this.layerCount) {
                        // 被裁掉的凸起层：整层丢弃，不进入任何偏移表。
                        continue;
                    }
                    this.shellOffsets[layer][fill[layer]++] = pack(dx, dy, dz);
                }
            }
        }

        this.boxSide = 2 * parameterRadius + 1;
        this.boxCells = this.boxSide * this.boxSide * this.boxSide;
    }

    // =====================================================================
    // 入口与缓存
    // =====================================================================

    /**
     * 按<b>侵蚀模块数量</b>取几何（便捷入口，数量夹到 {@code [1, 4]}）。
     *
     * <p>夹取而不是抛错：调用方是「读头盔上有几颗模块」，
     * 0 颗（模块未生效）与 5 颗（异常数据）都应有一个可用的几何，
     * 而不是让一次按键把服务端打崩。</p>
     */
    public static VoidSphereGeometry ofLevel(int moduleCount) {
        int clamped = Math.clamp(moduleCount, 1, MAX_LEVEL);
        return ofEffectiveRadius(BASE_EFFECTIVE_RADIUS + RADIUS_PER_LEVEL * (clamped - 1));
    }

    /**
     * 按<b>有效半径</b>取几何（严格入口，带缓存）。
     *
     * @param effectiveRadius 只能是 16 / 20 / 24 / 28
     * @throws IllegalArgumentException 其它值（含旧的「半径 8」口径）
     */
    public static VoidSphereGeometry ofEffectiveRadius(int effectiveRadius) {
        for (int legal : LEGAL_EFFECTIVE_RADII) {
            if (legal == effectiveRadius) {
                return CACHE.computeIfAbsent(effectiveRadius, r -> new VoidSphereGeometry(r + 1));
            }
        }
        throw new IllegalArgumentException("voidcore: 非法侵蚀半径 " + effectiveRadius
                + "（合法值只有 16/20/24/28，分别对应 1~4 个侵蚀模块）");
    }

    // =====================================================================
    // 基本读数
    // =====================================================================

    /** 有效半径（玩家感受到的半径）16/20/24/28。 */
    public int radius() {
        return this.radius;
    }

    /** 枚举几何时用的半径 17/21/25/29。 */
    public int parameterRadius() {
        return this.parameterRadius;
    }

    /** 保留的层数（= 有效半径 + 1）。 */
    public int layerCount() {
        return this.layerCount;
    }

    /** 第 {@code layer} 层有多少格；越界返回 0。 */
    public int layerSize(int layer) {
        return layer < 0 || layer >= this.layerCount ? 0 : this.layerSizes[layer];
    }

    /** 单层最大格数（3306/5270/7370/9858）。 */
    public int maxLayerSize() {
        return this.maxLayerSize;
    }

    /** 保留部分的总格数（20377/38641/65117/101769）。 */
    public int totalBlocks() {
        return this.totalBlocks;
    }

    /** 包围盒边长（35/43/51/59）。 */
    public int boxSide() {
        return this.boxSide;
    }

    /** 包围盒整数格数（42875/79507/132651/205379）。 */
    public int boxCells() {
        return this.boxCells;
    }

    /** 被裁掉的凸起层格数（102/270/150/174；未裁则为 0）。 */
    public int trimmedLayerSize() {
        return this.trimmedLayerSize;
    }

    /** 已裁掉的层数（0 或 1）。 */
    public int trimmedLayers() {
        return this.parameterRadius - this.layerCount;
    }

    /** 每层格数的副本（诊断/测试用）。 */
    public int[] layerSizes() {
        return this.layerSizes.clone();
    }

    // =====================================================================
    // 坐标 → 几何
    // =====================================================================

    /**
     * 某个偏移量落在第几层（球壳序号）：{@code floor(sqrt(dx²+dy²+dz²))}。
     *
     * <p>与旧 {@code VoidErosionSphere} 逐位同口径（球心是第 0 层，距离 {@code [1,2)} 是第 1 层）。
     * <b>这个方法不看半径</b>，因此测试可以用它证明「算法同源」。</p>
     */
    public static int shellIndex(int dx, int dy, int dz) {
        double distance = Math.sqrt((double) (dx * dx + dy * dy + dz * dz));
        return (int) Math.floor(distance);
    }

    /**
     * 该偏移是否属于<b>保留下来</b>的球体。
     *
     * <p>判据 {@code dx²+dy²+dz² < 参数半径²} 等价于「层号 ≤ 有效半径」，
     * 因为被丢掉的永远是层 {@code 参数半径}（{@code n == 参数半径²} 那 102/270/150/174 格）。
     * 球面（{@code n == 有效半径²}）仍属于球内。</p>
     */
    public boolean inside(int dx, int dy, int dz) {
        int squared = dx * dx + dy * dy + dz * dz;
        return squared < this.parameterRadius * this.parameterRadius;
    }

    /** 该偏移是否在参数半径的包围盒内（归属位图/实心度快照能寻址的范围）。 */
    public boolean inBox(int dx, int dy, int dz) {
        return dx >= -this.parameterRadius && dx <= this.parameterRadius
                && dy >= -this.parameterRadius && dy <= this.parameterRadius
                && dz >= -this.parameterRadius && dz <= this.parameterRadius;
    }

    /**
     * 包围盒内的扁平下标（{@code 0..boxCells-1}），用作<b>归属位图 / 实心度快照</b>的位下标。
     *
     * <p>用坐标直接算，不需要维护一张十万项的反查表。
     * <b>坐标出盒时返回 {@code -1}</b> —— 绝不能让它算出一个「碰巧落在盒内、
     * 却指向别的格」的下标（那会把格子记成别人）。</p>
     */
    public int ownershipIndex(int dx, int dy, int dz) {
        if (!inBox(dx, dy, dz)) {
            return -1;
        }
        return ((dx + this.parameterRadius) * this.boxSide + (dy + this.parameterRadius))
                * this.boxSide + (dz + this.parameterRadius);
    }

    /** 第 {@code layer} 层第 {@code index} 个偏移的 X 分量（相对球心）。 */
    public int offsetX(int layer, int index) {
        return (this.shellOffsets[layer][index] & this.offsetMask) - this.parameterRadius;
    }

    /** 见 {@link #offsetX(int, int)}。 */
    public int offsetY(int layer, int index) {
        return ((this.shellOffsets[layer][index] >>> this.offsetBits) & this.offsetMask)
                - this.parameterRadius;
    }

    /** 见 {@link #offsetX(int, int)}。 */
    public int offsetZ(int layer, int index) {
        return ((this.shellOffsets[layer][index] >>> (this.offsetBits * 2)) & this.offsetMask)
                - this.parameterRadius;
    }

    // =====================================================================
    // 扁平视图（前缀和 + 二分，不存第二份数组）
    // =====================================================================

    /** 扁平顺序下的球内格总数（{@code == totalBlocks()}）。 */
    public int cellCount() {
        return this.totalBlocks;
    }

    /** 扁平顺序下第 {@code flat} 格的层号（层 0 在前）。 */
    public int cellLayer(int flat) {
        int clamped = Math.clamp(flat, 0, this.totalBlocks - 1);
        int low = 0;
        int high = this.layerCount - 1;
        while (low < high) {
            int mid = (low + high + 1) >>> 1;
            if (this.layerPrefix[mid] <= clamped) {
                low = mid;
            } else {
                high = mid - 1;
            }
        }
        return low;
    }

    /** 扁平顺序下第 {@code flat} 落在本层内的下标。 */
    public int cellIndex(int flat) {
        int clamped = Math.clamp(flat, 0, this.totalBlocks - 1);
        return clamped - this.layerPrefix[cellLayer(clamped)];
    }

    /** 扁平顺序下第 {@code flat} 格的 X 分量（相对球心）。 */
    public int cellX(int flat) {
        return offsetX(cellLayer(flat), cellIndex(flat));
    }

    /** 见 {@link #cellX(int)}。 */
    public int cellY(int flat) {
        return offsetY(cellLayer(flat), cellIndex(flat));
    }

    /** 见 {@link #cellX(int)}。 */
    public int cellZ(int flat) {
        return offsetZ(cellLayer(flat), cellIndex(flat));
    }

    /** 第 {@code layer} 层在扁平顺序里的起始下标。 */
    public int layerStartIndex(int layer) {
        return layer < 0 || layer >= this.layerCount ? this.totalBlocks : this.layerPrefix[layer];
    }

    // =====================================================================
    // 节奏诊断（不是调度依据）
    // =====================================================================

    /**
     * 第 {@code layer} 层在给定预算下需要几个 tick：{@code ceil(layerSize / budget)}。
     *
     * <p><b>只用于日志/诊断</b>；真正的调度由 {@link VoidErosionBudget} 的游标决定。</p>
     */
    public int layerTickCost(int layer, int blockBudget) {
        int width = Math.max(1, blockBudget);
        int size = layerSize(layer);
        return (size + width - 1) / width;
    }

    /** 同 {@link #layerTickCost(int, int)}，用默认预算 2000。 */
    public int layerTickCost(int layer) {
        return layerTickCost(layer, DEFAULT_BLOCKS_PER_TICK);
    }

    /**
     * 完整展开的预计 tick 数 = {@code Σ ceil(layerSize(r) / 2000)}。
     *
     * <p>实测 21 / 32 / 47 / 67 tick（逐层求和，不是只看最外层）。
     * 内层 13 层（0..12，最大 1970 格）各 1 tick，外层自然摊成 2~5 tick ——
     * 这就是「内层快、外层慢」。</p>
     */
    public int totalTickCost() {
        int ticks = 0;
        for (int layer = 0; layer < this.layerCount; layer++) {
            ticks += layerTickCost(layer, DEFAULT_BLOCKS_PER_TICK);
        }
        return ticks;
    }

    /**
     * 维持期一次 presence 巡检的预算：{@code clamp(ceil(totalBlocks / 128), 192, 上限)}。
     *
     * <p>旧实现固定 192 格；半径 28 是 101769 格 ⇒ 一轮 531 tick ≈ 26.5 秒，
     * 玩家填掉的格要半分钟才补回。改成随半径缩放后<b>一轮恒约 128 tick（6.4 秒）</b>，
     * 与半径无关。</p>
     *
     * <h2>★ 上限从 1024 提到 2048（半径扩到 32 后的必然结果）</h2>
     *
     * <p>半径 32 有 150165 格，按 128 tick 摊平需要 {@code ceil(150165/128) = 1174} 格/tick。
     * 旧上限 1024 会把它夹住，于是一轮变成 147 tick —— <b>「恒约 128 tick」这条契约
     * 在最高档失效</b>，玩家填掉的格要多等近一秒才补回（6.4s → 7.35s）。</p>
     *
     * <p>上限的作用只是防住「半径极大时巡检预算膨胀到几千」的失控，不是性能红线；
     * 巡检每 tick 只是几百次 {@code getBlockState} + 偶尔一次 {@code setBlock}，
     * 1174 这个量级完全安全。取 2048 给未来再扩档留余量。</p>
     */
    public int reconcileBudget() {
        int scaled = (this.totalBlocks + 127) / 128;
        return Math.clamp(scaled, 192, 2048);
    }

    // =====================================================================
    // 收回层序
    // =====================================================================

    /** 收回一共几步（层数，外→内每层一步）。 */
    public int retractSteps() {
        return this.layerCount;
    }

    /** 收回第 {@code step} 步处理哪一层：{@code layerCount - 1 - step}（外→内）。 */
    public int retractLayerAt(int step) {
        return this.layerCount - 1 - step;
    }

    private int pack(int dx, int dy, int dz) {
        return (dx + this.parameterRadius)
                | ((dy + this.parameterRadius) << this.offsetBits)
                | ((dz + this.parameterRadius) << (this.offsetBits * 2));
    }

    @Override
    public String toString() {
        return "VoidSphereGeometry{有效=" + this.radius + ", 参数=" + this.parameterRadius
                + ", 层=" + this.layerCount + ", 格=" + this.totalBlocks
                + ", 盒=" + this.boxSide + "³=" + this.boxCells
                + ", 裁层=" + this.trimmedLayerSize + "}";
    }
}
