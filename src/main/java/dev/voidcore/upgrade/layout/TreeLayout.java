package dev.voidcore.upgrade.layout;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 升级树的**分层 DAG 布局**（纯 JDK，零 Minecraft 依赖）。
 *
 * <h2>为什么单独一个类</h2>
 * <p>{@code UpgradeTreeScreen} 继承 {@code AbstractContainerMenu} 的兄弟类
 * {@code AbstractContainerScreen}（MC 类型），而本项目 {@code test} 源集
 * <b>零 Minecraft 依赖</b>。布局算法是纯几何 + 纯图论，与 MC 无关，
 * 抽出来才能被 JUnit 覆盖、也才能让预览渲染直接复用同一份实现
 * （而不是我另写一份 Python 近似版，两份迟早漂移）。</p>
 *
 * <h2>为什么不是「普通树的子树宽度分配」</h2>
 * <p>升级树是 <b>DAG</b>：允许多前置、分岔与<b>汇合</b>。
 * 「每个节点占据其全部后代所需宽度」在汇合处会重复计算同一段空间
 * （一个节点的后代若同时被两条支路需要，宽度该记给谁？），
 * 结果要么重叠要么留出空洞。所以这里用分层 DAG 的标准做法：</p>
 * <ol>
 *   <li><b>纵向</b>：直接取节点的 {@code layer}，保证「总是向上」；</li>
 *   <li><b>同层顺序</b>：重心法（barycenter）多轮扫描，减少交叉；</li>
 *   <li><b>横向坐标</b>：每个节点取「前置的重心」作为理想位置，
 *       再用保序回归（PAVA）在<b>不破坏同层最小间距</b>的前提下逼近它。</li>
 * </ol>
 *
 * <h2>关于「不交叉」的诚实说明</h2>
 * <p><b>不承诺绝对零交叉。</b>最小化边交叉是 NP-hard，重心法是启发式。
 * 汇合关系复杂时，优先级是：<b>节点不重叠 &gt; 分支可读 &gt; 交叉尽量少 &gt; 严格零交叉</b>。
 * 布局也保持<b>确定性</b>：同样的输入永远得到同样的坐标（同分时按 id 兜底），
 * 这样两端的画面一致，也不会有「重进世界树就变样」的怪现象。</p>
 *
 * <h2>坐标约定</h2>
 * <p>世界坐标：{@code y = -layer * layerStep}（layer 越大越靠上），
 * {@code x} 由算法决定、以 0 附近为中心。屏幕坐标由调用方乘缩放后得到。</p>
 */
public final class TreeLayout {

    /**
     * 布局的输入：一个节点的<b>最小投影</b>。
     *
     * <p>刻意不含 {@code costs} / {@code effects} / {@code category} ——
     * 布局只关心「谁是谁的前置」和「在第几层」。这也让本类能脱离
     * {@code UpgradeNode}（它间接依赖 MC 的 {@code ResourceLocation}）单独测试。</p>
     *
     * @param id        节点 id
     * @param layer     层级（越大越靠上）
     * @param prereqIds 前置 id（{@code all + any + groups} 的并集，调用方负责去重）
     * @param radius    碰撞半径（世界单位）；不同类型的节点尺寸不同
     */
    public record NodeSpec(String id, int layer, List<String> prereqIds, double radius) {

        public NodeSpec {
            prereqIds = prereqIds == null ? List.of() : List.copyOf(prereqIds);
        }
    }

    /** 一个节点的最终坐标。 */
    public record Pos(String id, double x, double y, double radius) {
    }

    /**
     * 布局结果。
     *
     * @param byId      id → 坐标（绘制与命中测试都查它）
     * @param drawOrder 绘制顺序：<b>按 layer 升序</b>，保证上层节点压在下层之上
     * @param minX/maxX/minY/maxY 包围盒（含半径），供调用方算初始缩放
     */
    public record Result(Map<String, Pos> byId, List<Pos> drawOrder,
                         double minX, double maxX, double minY, double maxY) {

        public Result {
            byId = Map.copyOf(byId);
            drawOrder = List.copyOf(drawOrder);
        }

        public static Result empty() {
            return new Result(Map.of(), List.of(), 0.0D, 0.0D, 0.0D, 0.0D);
        }

        public double width() {
            return maxX - minX;
        }

        public double height() {
            return maxY - minY;
        }
    }

    /** 重心扫描轮数。8 轮之后顺序基本稳定，再多也没有可见收益。 */
    private static final int SWEEPS = 8;

    /**
     * 模拟退火的固定随机种子。
     *
     * <p><b>为什么必须固定</b>：布局要确定性 —— 同样的输入永远得到同样的坐标，
     * 否则玩家每次重进世界看到的树都不一样，两端画面也会不一致。
     * 用固定种子 + {@link java.util.Random}（其序列在 JDK 里是规范化的）即可保证。</p>
     */
    private static final long ANNEAL_SEED = 20261129L;

    /** 退火重启次数（不同扰动幅度的初值）。取最好的一次。 */
    private static final int ANNEAL_RESTARTS = 6;

    /** 每次重启的迭代次数。 */
    private static final int ANNEAL_ITERS = 24000;

    /** 退火初温 / 终温（以「目标函数单位」计，见 {@link #layoutCost}）。 */
    private static final double ANNEAL_T0 = 3.0D;
    private static final double ANNEAL_T1 = 0.02D;

    // ---- 目标函数权重 ----------------------------------------------------------------
    //
    // 主目标是交叉数，边长与对齐是**次要**的平局裁决项：
    // 单纯最小化交叉会得到「交叉少但线条横七竖八」的布局，
    // 而单纯最小化边长会退回重心法（它就是最短边的局部最优）。
    //
    // 比例按实测标定：一条交叉 = CROSS_WEIGHT；整棵树总边长量级约 2.5e4，
    // 所以 LEN_WEIGHT=0.4 时「1 条交叉」≈「缩短 2500 单位总边长」
    // ≈ 整棵树平均每条边缩短 16 单位 —— 不至于为了 1 条交叉把布局拉烂。

    /** 每条交叉的代价。必须远大于边长项，保证减交叉优先。 */
    private static final double CROSS_WEIGHT = 1000.0D;
    /** 每世界单位总边长的代价。 */
    private static final double LEN_WEIGHT = 0.4D;
    /**
     * 单前置节点与其唯一前置的横向偏移代价（每世界单位）。
     *
     * <p>专门解决 {@code e2_parallel} 那类问题：它只有一个前置，
     * 从几何上就该待在正上方；被排到半层之外会拉出长斜边、穿过多条竖边。
     * 这个权重让「交叉数不变但对齐更好」的交换也能被接受。</p>
     */
    private static final double ALIGN_WEIGHT = 1.2D;

    private TreeLayout() {
    }

    /**
     * 计算布局。
     *
     * @param nodes     全部节点（可为空）
     * @param layerStep 相邻 layer 的纵向间距（世界单位）
     * @param laneStep  同层相邻节点的最小横向间距（世界单位）
     */
    public static Result compute(List<NodeSpec> nodes, double layerStep, double laneStep) {
        if (nodes == null || nodes.isEmpty()) {
            return Result.empty();
        }
        // ---- 0. 基础索引 ------------------------------------------------------------
        Map<String, NodeSpec> specById = new LinkedHashMap<>();
        for (NodeSpec n : nodes) {
            specById.put(n.id(), n);
        }

        // layer → 该层节点 id（初值按 id 排，保证确定性）
        TreeMap<Integer, List<String>> byLayer = new TreeMap<>();
        for (NodeSpec n : nodes) {
            byLayer.computeIfAbsent(n.layer(), k -> new ArrayList<>()).add(n.id());
        }
        for (List<String> ids : byLayer.values()) {
            ids.sort(Comparator.naturalOrder());
        }

        // 前置 → 后继（只保留布局里真实存在的，悬空引用忽略）
        Map<String, List<String>> childrenOf = new HashMap<>();
        for (NodeSpec n : nodes) {
            for (String p : n.prereqIds()) {
                if (specById.containsKey(p) && !p.equals(n.id())) {
                    childrenOf.computeIfAbsent(p, k -> new ArrayList<>()).add(n.id());
                }
            }
        }

        List<Integer> layers = new ArrayList<>(byLayer.keySet());

        // ---- 1. 重心法排同层顺序（减少交叉）------------------------------------------
        //
        // 每轮从下往上用「前置的平均位置」排，再从上往下用「后继的平均位置」排。
        // 位置用**层内归一化坐标**（0..1），否则层大小不同会让重心失去意义。
        for (int sweep = 0; sweep < SWEEPS; sweep++) {
            if (sweep % 2 == 0) {
                // 下 → 上：本层按前置重心排
                for (int li = 1; li < layers.size(); li++) {
                    reorderByNeighbors(byLayer, layers.get(li),
                            id -> parentsOf(id, specById, byLayer), specById);
                }
            } else {
                // 上 → 下：本层按后继重心排
                for (int li = layers.size() - 2; li >= 0; li--) {
                    reorderByNeighbors(byLayer, layers.get(li),
                            id -> childrenOf.getOrDefault(id, List.of()), specById);
                }
            }
        }

        // ---- 1b. 全局排序优化（模拟退火）--------------------------------------------
        //
        // 取代原来的两轮贪心相邻换位。为什么换：
        //   贪心换位只接受「交叉数严格减少」的单次相邻交换，
        //   实测在 33 条交叉上完全卡死（每一种单次交换都不改善），
        //   但模拟退火能从同一初值走到 26 条 —— 说明那是**局部最优**，不是最优。
        //   贪心还拒绝「交叉数不变、但布局明显更整齐」的交换长距离移动。
        //
        // 这里只改**同层内的顺序**，不动节点集合、不改 layer、不改前置关系；
        // 前置关系的语义完全由 specById 决定，本步骤只读不写。
        Map<String, Double> xOf = optimizeOrder(
                layers, byLayer, specById, childrenOf, laneStep);

        // ---- 2. 横向坐标由 optimizeOrder 内部按最终顺序算好 ---------------------------
        // （它每次试算都必须重算 PAVA，否则判据和最终输出不是同一份公式）

        // ---- 3. 输出 --------------------------------------------------------------
        Map<String, Pos> byId = new LinkedHashMap<>();
        List<Pos> drawOrder = new ArrayList<>(nodes.size());
        double minX = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;

        for (int layer : layers) {
            double worldY = -layer * layerStep;
            for (String id : byLayer.get(layer)) {
                NodeSpec spec = specById.get(id);
                double x = xOf.getOrDefault(id, 0.0D);
                double r = spec.radius();
                Pos pos = new Pos(id, x, worldY, r);
                byId.put(id, pos);
                drawOrder.add(pos);
                minX = Math.min(minX, x - r);
                maxX = Math.max(maxX, x + r);
                minY = Math.min(minY, worldY - r);
                maxY = Math.max(maxY, worldY + r);
            }
        }
        return new Result(byId, drawOrder, minX, maxX, minY, maxY);
    }

    /**
     * 第 2 步：按当前同层顺序算横向坐标（前置重心 + PAVA 保序回归）。
     *
     * <p>抽成方法是因为「几何换位」要对每一种候选顺序重新算一遍 ——
     * 必须保证试算与最终采用的是<b>同一份</b>公式，不能另写一遍。</p>
     */
    private static Map<String, Double> computeX(List<Integer> layers,
                                                Map<Integer, List<String>> byLayer,
                                                Map<String, NodeSpec> specById,
                                                double laneStep) {
        Map<String, Double> xOf = new HashMap<>();
        for (int li = 0; li < layers.size(); li++) {
            int layer = layers.get(li);
            List<String> order = byLayer.get(layer);
            int n = order.size();

            // 理想位置
            double[] desired = new double[n];
            for (int i = 0; i < n; i++) {
                String id = order.get(i);
                List<String> parents = parentsOf(id, specById, byLayer);
                if (parents.isEmpty()) {
                    // 没有前置（root / 独立起点）：在这一层均匀铺开，围绕 0
                    desired[i] = (i - (n - 1) / 2.0D) * laneStep;
                } else {
                    double sum = 0.0D;
                    int cnt = 0;
                    for (String p : parents) {
                        Double px = xOf.get(p);
                        if (px != null) {   // 前置必然在更低层，已算过
                            sum += px;
                            cnt++;
                        }
                    }
                    desired[i] = cnt == 0
                            ? (i - (n - 1) / 2.0D) * laneStep
                            : sum / cnt;
                }
            }

            // 保序回归：求 x[i] 使 Σ(x[i]-desired[i])² 最小，且 x[i] >= x[i-1] + laneStep。
            // 换元 y[i] = x[i] - i*laneStep 后就是「y 单调不减」的标准 PAVA。
            double[] xs = isotonicShift(desired, laneStep);
            for (int i = 0; i < n; i++) {
                xOf.put(order.get(i), xs[i]);
            }
        }
        return xOf;
    }

    /**
     * 全局排序优化：模拟退火，返回最终顺序下的横向坐标。
     *
     * <h2>为什么换掉贪心相邻换位</h2>
     * <p>贪心每一步都要求目标严格变好，一旦进入「任何单次相邻交换都不改善」的状态就停住。
     * 实测当前 142 节点 / 16 层在这个状态下有 33 条交叉，而退火能从同一初值走到 26 条
     * —— 贪心停的是<b>局部最优</b>。贪心也拒绝「交叉不变但布局明显更整齐」的交换。</p>
     *
     * <h2>可复现性</h2>
     * <p>固定种子、固定重启数与迭代数、固定初值序列，因此同一输入永远得到同一输出。
     * {@code java.util.Random} 的序列在 JDK 规范里是确定的。</p>
     *
     * <h2>本方法不改变任何业务语义</h2>
     * <ul>
     *   <li>只重排每层的元素顺序（同层内的落位次序）；</li>
     *   <li>节点集合、{@code layer}、前置关系全部只读；</li>
     *   <li>不删除、不隐藏任何边 —— 交叉数用全部相邻层边统计。</li>
     * </ul>
     */
    /**
     * 全局排序优化：模拟退火，返回最终顺序下的横向坐标。
     *
     * <h2>为什么换掉贪心相邻换位</h2>
     * <p>贪心每一步都要求目标严格变好，一旦进入「任何单次相邻交换都不改善」的状态就停住。
     * 实测当前 142 节点 / 16 层在这个状态下有 33 条交叉，而退火能从同一初值走到 26 条
     * —— 贪心停的是<b>局部最优</b>。贪心也拒绝「交叉不变但布局明显更整齐」的交换。</p>
     *
     * <h2>可复现性</h2>
     * <p>固定种子、固定重启数与迭代数、固定初值序列，因此同一输入永远得到同一输出。
     * {@code java.util.Random} 的序列在 JDK 规范里是确定的。</p>
     *
     * <h2>本方法不改变任何业务语义</h2>
     * <ul>
     *   <li>只重排每层的元素顺序（同层内的落位次序）；</li>
     *   <li>节点集合、{@code layer}、前置关系全部只读；</li>
     *   <li>不删除、不隐藏任何边 —— 交叉数用全部相邻层边统计。</li>
     * </ul>
     *
     * <h2>性能：为什么热路径里没有 {@code String} 和 {@code Map}</h2>
     * <p>退火要跑 {@code 6 重启 × 24000 迭代 = 144000} 次「换一对 → 重算 X → 重算代价」。
     * 早期实现每次都在 {@code HashMap<String, Double>} 上按节点 id 查前置坐标，
     * 143 个节点时单次 {@code compute} 实测 <b>3611 ms</b> —— 它跑在
     * {@code Screen.init()} 里，也就是渲染线程，玩家看到的是「点开树就冻住三秒」。</p>
     *
     * <p>现在：所有 id 在一开始就转成 {@code int} 下标（{@code idxById}），
     * 图结构（前置表、边表、分带、单前置对齐表）全部预展开成 {@code int[]}，
     * 每层顺序用 {@code int[]} 原地换位，坐标用 {@code double[]} 原地重算。
     * 热路径退化成纯数组遍历，<b>零分配</b>（标量数组与顺序数组在外层一次性分配）。</p>
     *
     * <p><b>输出必须逐位相同</b>：这些数组的构造顺序刻意与旧实现保持一致
     * （{@code childrenOf} 的迭代顺序、{@code soleParent} 的迭代顺序），
     * 因为代价函数里的浮点求和不满足结合律 —— 换个加法顺序可能出现末位差异，
     * 而退火的接受判据 {@code trial <= cur} 会把末位差异放大成不同的最终布局。
     * 因此换的只是<b>数据结构</b>，不是<b>算法</b>。</p>
     */
    private static Map<String, Double> optimizeOrder(
            List<Integer> layers,
            TreeMap<Integer, List<String>> byLayer,
            Map<String, NodeSpec> specById,
            Map<String, List<String>> childrenOf,
            double laneStep) {

        List<Integer> movable = new ArrayList<>();
        for (int layer : layers) {
            if (byLayer.get(layer).size() > 1) {
                movable.add(layer);
            }
        }
        if (movable.isEmpty()) {
            return computeX(layers, byLayer, specById, laneStep);
        }

        // ---- 拓扑不变量，预先算好（顺序怎么变都不变）----
        // soleParent：单前置节点 → 唯一前置，供对齐项使用
        Map<String, String> soleParent = new HashMap<>();
        for (NodeSpec spec : specById.values()) {
            List<String> parents = parentsOf(spec.id(), specById, byLayer);
            if (parents.size() == 1) {
                soleParent.put(spec.id(), parents.get(0));
            }
        }
        // edgeList：相邻层边（与常态绘制范围一致），三元组 {srcId, dstId, dstLayer}
        List<Object[]> edgeList = new ArrayList<>();
        for (Map.Entry<String, List<String>> e : childrenOf.entrySet()) {
            NodeSpec src = specById.get(e.getKey());
            if (src == null) {
                continue;
            }
            for (String child : e.getValue()) {
                NodeSpec dst = specById.get(child);
                if (dst != null && dst.layer() - src.layer() == 1) {
                    edgeList.add(new Object[]{src.id(), child, dst.layer()});
                }
            }
        }

        // ---- 转成下标数组（以下全部是热路径的数据结构）--------------------------------
        int nodeCount = specById.size();
        Map<String, Integer> idxById = new HashMap<>(nodeCount * 2);
        List<String> idList = new ArrayList<>(nodeCount);
        for (String id : specById.keySet()) {
            idxById.put(id, idList.size());
            idList.add(id);
        }

        // 前置表：节点下标 → 前置下标（过滤口径与 parentsOf 完全一致）
        int[][] parentIdx = new int[nodeCount][];
        for (int k = 0; k < nodeCount; k++) {
            List<String> ps = parentsOf(idList.get(k), specById, byLayer);
            int[] arr = new int[ps.size()];
            int cnt = 0;
            for (String p : ps) {
                Integer pi = idxById.get(p);
                if (pi != null) {
                    arr[cnt++] = pi;
                }
            }
            if (cnt != arr.length) {
                arr = java.util.Arrays.copyOf(arr, cnt);
            }
            parentIdx[k] = arr;
        }

        int edgeCount = edgeList.size();
        int[] edgeSrc = new int[edgeCount];
        int[] edgeDst = new int[edgeCount];
        Map<Integer, List<Integer>> bandMap = new LinkedHashMap<>();
        for (int k = 0; k < edgeCount; k++) {
            Object[] e = edgeList.get(k);
            edgeSrc[k] = idxById.get((String) e[0]);
            edgeDst[k] = idxById.get((String) e[1]);
            bandMap.computeIfAbsent((Integer) e[2], z -> new ArrayList<>()).add(k);
        }
        // 分带：交叉只可能在同一目标层带内发生，跨带两两比较没有意义
        int[][] bandEdges = new int[bandMap.size()][];
        int bi = 0;
        for (List<Integer> band : bandMap.values()) {
            int[] arr = new int[band.size()];
            for (int t = 0; t < arr.length; t++) {
                arr[t] = band.get(t);
            }
            bandEdges[bi++] = arr;
        }

        // 单前置对齐表（迭代顺序沿用 soleParent 的 HashMap 顺序）
        int soleCount = soleParent.size();
        int[] soleChild = new int[soleCount];
        int[] solePar = new int[soleCount];
        int si = 0;
        for (Map.Entry<String, String> e : soleParent.entrySet()) {
            soleChild[si] = idxById.get(e.getKey());
            solePar[si] = idxById.get(e.getValue());
            si++;
        }

        // 每层的顺序（可原地换位的那份）与可动层在 layers 里的下标
        int layerCount = layers.size();
        int[][] orders = new int[layerCount][];
        int maxLayerSize = 0;
        for (int li = 0; li < layerCount; li++) {
            List<String> ids = byLayer.get(layers.get(li));
            int[] arr = new int[ids.size()];
            for (int t = 0; t < arr.length; t++) {
                arr[t] = idxById.get(ids.get(t));
            }
            orders[li] = arr;
            maxLayerSize = Math.max(maxLayerSize, arr.length);
        }
        int[] movableIdx = new int[movable.size()];
        for (int t = 0; t < movable.size(); t++) {
            movableIdx[t] = layers.indexOf(movable.get(t));
        }

        // ---- 标量缓冲（只分配一次）------------------------------------------------
        double[] x = new double[nodeCount];
        double[] bestX = new double[nodeCount];
        double[] desired = new double[maxLayerSize];
        double[] blockVal = new double[maxLayerSize];
        int[] blockCnt = new int[maxLayerSize];

        computeXInto(orders, parentIdx, x, laneStep, desired, blockVal, blockCnt);
        double bestCost = layoutCost(edgeSrc, edgeDst, bandEdges, soleChild, solePar, x);
        System.arraycopy(x, 0, bestX, 0, nodeCount);
        int[][] bestOrder = copyOrderIdx(orders);

        java.util.Random shuffleRng = new java.util.Random(ANNEAL_SEED);

        for (int restart = 0; restart < ANNEAL_RESTARTS; restart++) {
            // 0 号用重心法结果（本身是很好的起点）；其余做幅度递增的确定性扰动
            if (restart > 0) {
                for (int li : movableIdx) {
                    int[] order = orders[li];
                    int n = order.length;
                    int swaps = Math.min(n, restart * 2);
                    for (int s = 0; s < swaps; s++) {
                        int i = shuffleRng.nextInt(n);
                        int j = shuffleRng.nextInt(n);
                        int tmp = order[i];
                        order[i] = order[j];
                        order[j] = tmp;
                    }
                }
            }

            computeXInto(orders, parentIdx, x, laneStep, desired, blockVal, blockCnt);
            double cur = layoutCost(edgeSrc, edgeDst, bandEdges, soleChild, solePar, x);

            java.util.Random rng = new java.util.Random(ANNEAL_SEED + 7919L * restart);
            double T = ANNEAL_T0;
            double cool = Math.pow(ANNEAL_T1 / ANNEAL_T0, 1.0D / ANNEAL_ITERS);

            for (int it = 0; it < ANNEAL_ITERS; it++) {
                int li = movableIdx[rng.nextInt(movableIdx.length)];
                int[] order = orders[li];
                int n = order.length;
                int i = rng.nextInt(n);
                int j = rng.nextInt(n);
                if (i != j) {
                    int tmp = order[i];
                    order[i] = order[j];
                    order[j] = tmp;

                    computeXInto(orders, parentIdx, x, laneStep, desired, blockVal, blockCnt);
                    double trial = layoutCost(
                            edgeSrc, edgeDst, bandEdges, soleChild, solePar, x);
                    if (trial <= cur
                            || rng.nextDouble() < Math.exp((cur - trial) / Math.max(T, 1.0E-9D))) {
                        cur = trial;
                        if (trial < bestCost) {
                            bestCost = trial;
                            System.arraycopy(x, 0, bestX, 0, nodeCount);
                            bestOrder = copyOrderIdx(orders);
                        }
                    } else {
                        // 不接受，还原（与旧实现的 Collections.swap 等价）
                        int undo = order[i];
                        order[i] = order[j];
                        order[j] = undo;
                    }
                }
                T *= cool;
            }
        }

        // 把最优顺序写回 byLayer，供输出阶段使用
        for (int li : movableIdx) {
            int[] source = bestOrder[li];
            List<String> target = byLayer.get(layers.get(li));
            if (source != null && source.length == target.size()) {
                for (int t = 0; t < target.size(); t++) {
                    target.set(t, idList.get(source[t]));
                }
            }
        }

        Map<String, Double> out = new HashMap<>(nodeCount * 2);
        for (int k = 0; k < nodeCount; k++) {
            out.put(idList.get(k), bestX[k]);
        }
        return out;
    }

    /** 深拷贝同层顺序（只拷下标，不复制节点对象）。 */
    private static int[][] copyOrderIdx(int[][] orders) {
        int[][] out = new int[orders.length][];
        for (int i = 0; i < orders.length; i++) {
            out[i] = orders[i].clone();
        }
        return out;
    }

    /**
     * 热路径版 {@link #computeX}：按层升序算横向坐标，<b>原地写入</b> {@code x}。
     *
     * <p>与 {@link #computeX} 逐位等价，只是不分配 {@code Map} / {@code double[]}：
     * 退火每次试算都要调它，而一次 {@code compute} 要试算 14 万次。
     * 保序回归（PAVA）在这里内联展开，用 {@code desired/blockVal/blockCnt} 三块外部缓冲。</p>
     */
    private static void computeXInto(int[][] orders, int[][] parentIdx, double[] x,
                                     double laneStep, double[] desired,
                                     double[] blockVal, int[] blockCnt) {
        for (int[] order : orders) {
            int n = order.length;
            if (n == 0) {
                continue;
            }
            // 理想位置 → 换元 y[i] = desired[i] - i*gap（换元后约束就是「单调不减」）
            for (int i = 0; i < n; i++) {
                int[] ps = parentIdx[order[i]];
                double d;
                if (ps.length == 0) {
                    // 没有前置（root / 独立起点）：在这一层均匀铺开，围绕 0
                    d = (i - (n - 1) / 2.0D) * laneStep;
                } else {
                    double sum = 0.0D;
                    int cnt = 0;
                    for (int p : ps) {
                        if (p >= 0) {   // 前置必然在更低层，已算过
                            sum += x[p];
                            cnt++;
                        }
                    }
                    d = cnt == 0 ? (i - (n - 1) / 2.0D) * laneStep : sum / cnt;
                }
                desired[i] = d - i * laneStep;
            }

            // PAVA：用「块」表示，块值单调不减
            int top = -1;
            for (int i = 0; i < n; i++) {
                top++;
                blockVal[top] = desired[i];
                blockCnt[top] = 1;
                while (top > 0 && blockVal[top - 1] > blockVal[top]) {
                    double mergedSum = blockVal[top - 1] * blockCnt[top - 1]
                            + blockVal[top] * blockCnt[top];
                    int mergedCnt = blockCnt[top - 1] + blockCnt[top];
                    top--;
                    blockVal[top] = mergedSum / mergedCnt;
                    blockCnt[top] = mergedCnt;
                }
            }

            int k = 0;
            for (int b = 0; b <= top; b++) {
                for (int c = 0; c < blockCnt[b]; c++) {
                    x[order[k]] = blockVal[b] + k * laneStep;
                    k++;
                }
            }
        }
    }

    /**
     * 热路径版代价函数：交叉为主，边长与对齐为辅。
     *
     * <p>三个量纲不同，靠权重归一（见 CROSS/LEN/ALIGN_WEIGHT 的注释）。
     * <b>交叉按「边对」计数</b>（一对相交的边算 1 条），与基准口径完全一致。</p>
     *
     * <p>求和顺序与旧实现一致（边长按边表顺序、对齐按 soleParent 顺序）：
     * 浮点加法不满足结合律，换个顺序就可能出现末位差异，而退火的接受判据会放大它。</p>
     */
    private static double layoutCost(int[] edgeSrc, int[] edgeDst, int[][] bandEdges,
                                     int[] soleChild, int[] solePar, double[] x) {
        double totalLen = 0.0D;
        for (int k = 0; k < edgeSrc.length; k++) {
            totalLen += Math.abs(x[edgeDst[k]] - x[edgeSrc[k]]);
        }

        int crossings = 0;
        for (int[] band : bandEdges) {
            for (int i = 0; i < band.length; i++) {
                double a0 = x[edgeSrc[band[i]]];
                double a1 = x[edgeDst[band[i]]];
                for (int j = i + 1; j < band.length; j++) {
                    double b0 = x[edgeSrc[band[j]]];
                    double b1 = x[edgeDst[band[j]]];
                    // 同带两条边相交 ⟺ 它们的 x 序翻转
                    if ((a0 - b0) * (a1 - b1) < 0.0D) {
                        crossings++;
                    }
                }
            }
        }

        double misalign = 0.0D;
        for (int k = 0; k < soleChild.length; k++) {
            misalign += Math.abs(x[soleChild[k]] - x[solePar[k]]);
        }

        return CROSS_WEIGHT * crossings + LEN_WEIGHT * totalLen + ALIGN_WEIGHT * misalign;
    }

    /** 某节点的前置（只含布局内、且层号更小的 —— 前置按契约总是更低层）。 */
    private static List<String> parentsOf(String id, Map<String, NodeSpec> specById,
                                          Map<Integer, List<String>> byLayer) {
        NodeSpec spec = specById.get(id);
        if (spec == null) {
            return List.of();
        }
        List<String> out = new ArrayList<>(spec.prereqIds().size());
        for (String p : spec.prereqIds()) {
            NodeSpec ps = specById.get(p);
            if (ps != null && !p.equals(id) && ps.layer() < spec.layer()) {
                out.add(p);
            }
        }
        return out;
    }

    /** 按「邻居在本层的归一化位置重心」重排一层；同分按 id 兜底保证确定性。 */
    private static void reorderByNeighbors(TreeMap<Integer, List<String>> byLayer, int layer,
                                           java.util.function.Function<String, List<String>> neighbors,
                                           Map<String, NodeSpec> specById) {
        List<String> order = byLayer.get(layer);
        if (order == null || order.size() <= 1) {
            return;
        }
        // 各层的归一化位置
        Map<String, Double> norm = new HashMap<>();
        for (Map.Entry<Integer, List<String>> e : byLayer.entrySet()) {
            List<String> ids = e.getValue();
            int sz = ids.size();
            for (int i = 0; i < sz; i++) {
                norm.put(ids.get(i), sz <= 1 ? 0.5D : i / (double) (sz - 1));
            }
        }

        Map<String, Double> key = new HashMap<>();
        for (String id : order) {
            List<String> nb = neighbors.apply(id);
            double sum = 0.0D;
            int cnt = 0;
            for (String x : nb) {
                Double v = norm.get(x);
                if (v != null) {
                    sum += v;
                    cnt++;
                }
            }
            // 没有邻居的节点保持原位（用它当前的归一化位置），不要被吸到中间
            double fallback = norm.getOrDefault(id, 0.5D);
            key.put(id, cnt == 0 ? fallback : sum / cnt);
        }
        order.sort(Comparator.<String, Double>comparing(key::get)
                .thenComparing(Comparator.naturalOrder()));
    }

    /**
     * 保序回归：在 {@code x[i] >= x[i-1] + gap} 约束下最小化 {@code Σ(x[i]-desired[i])²}。
     *
     * <p>换元 {@code y[i] = x[i] - i*gap} 后约束变成 {@code y} 单调不减，
     * 即标准的 PAVA（Pool Adjacent Violators），O(n)。</p>
     *
     * <p><b>为什么不用「先从左推一遍、再从右推一遍」</b>：那两遍会互相破坏
     * （右推会把节点往左移，重新违反左边的约束），迭代下去可能来回振荡。
     * PAVA 是这个问题的最优解，且一次算完。</p>
     */
    static double[] isotonicShift(double[] desired, double gap) {
        int n = desired.length;
        if (n == 0) {
            return new double[0];
        }
        double[] y = new double[n];
        for (int i = 0; i < n; i++) {
            y[i] = desired[i] - i * gap;
        }

        // PAVA：用「块」表示，块值单调不减
        double[] blockVal = new double[n];
        int[] blockCnt = new int[n];
        int top = -1;
        for (int i = 0; i < n; i++) {
            top++;
            blockVal[top] = y[i];
            blockCnt[top] = 1;
            while (top > 0 && blockVal[top - 1] > blockVal[top]) {
                double mergedSum = blockVal[top - 1] * blockCnt[top - 1]
                        + blockVal[top] * blockCnt[top];
                int mergedCnt = blockCnt[top - 1] + blockCnt[top];
                top--;
                blockVal[top] = mergedSum / mergedCnt;
                blockCnt[top] = mergedCnt;
            }
        }

        double[] out = new double[n];
        int k = 0;
        for (int b = 0; b <= top; b++) {
            for (int c = 0; c < blockCnt[b]; c++) {
                out[k] = blockVal[b] + k * gap;
                k++;
            }
        }
        return out;
    }

    /**
     * 算「让整棵树刚好铺满视口」的缩放。
     *
     * <p>用户裁决：一屏看全是<b>概览能力</b>，但不能为了塞下所有节点把文字缩到不可辨认。
     * 所以返回值有下限（{@code minZoom}）；低于它的部分靠玩家自己平移，
     * 而不是继续缩小。</p>
     *
     * @param viewportW 可用像素宽
     * @param viewportH 可用像素高
     * @param margin    四周留白（像素）
     * @param minZoom   缩放下限（防止缩到看不清）
     * @param maxZoom   缩放上限（小树不该被放大到糊）
     */
    public static float fitZoom(Result layout, double viewportW, double viewportH,
                                double margin, float minZoom, float maxZoom) {
        double w = layout.width();
        double h = layout.height();
        if (!(w > 0.0D) && !(h > 0.0D)) {
            return 1.0F;
        }
        double availW = Math.max(1.0D, viewportW - 2.0D * margin);
        double availH = Math.max(1.0D, viewportH - 2.0D * margin);
        double zx = w > 0.0D ? availW / w : Double.MAX_VALUE;
        double zy = h > 0.0D ? availH / h : Double.MAX_VALUE;
        double z = Math.min(zx, zy);
        return (float) Math.max(minZoom, Math.min(maxZoom, z));
    }
}
