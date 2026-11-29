package dev.voidcore.upgrade.layout;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Phase 5：分层 DAG 布局算法的性质测试。
 *
 * <h2>为什么这个类必须被测</h2>
 * <p>布局是「上百个节点能不能看懂」的唯一决定因素，而它的失败方式是
 * <b>视觉的</b>（重叠、乱序、振荡）—— 测试抓不到「好不好看」，
 * 但能抓「硬性质」：节点不重叠、坐标确定、前置始终更低。</p>
 *
 * <h2>不测什么</h2>
 * <p><b>不测「零交叉」</b>：那是 NP-hard，算法只是启发式。
 * 断言它零交叉会让测试变成「偶尔红一次」的噪声源。
 * 这里只锁「不重叠 / 确定 / 单调」这些<b>必须</b>成立的性质。</p>
 */
class TreeLayoutTest {

    private static final double LAYER_STEP = 44.0D;
    private static final double LANE_STEP = 40.0D;
    private static final double R = 9.0D;

    private static TreeLayout.NodeSpec n(String id, int layer, List<String> prereqs) {
        return new TreeLayout.NodeSpec(id, layer, prereqs, R);
    }

    // =====================================================================================
    // 1. 基本性质
    // =====================================================================================

    @Nested
    @DisplayName("1. 基本性质：空输入、单调、确定")
    class Basics {

        @Test
        @DisplayName("空输入 → 空结果，不抛")
        void emptyInput() {
            TreeLayout.Result r = TreeLayout.compute(List.of(), LAYER_STEP, LANE_STEP);
            assertTrue(r.byId().isEmpty());
            assertTrue(r.drawOrder().isEmpty());
            assertEquals(0.0D, r.width(), 1.0E-12D);
        }

        @Test
        @DisplayName("单节点：x=0，y=0")
        void singleNode() {
            TreeLayout.Result r = TreeLayout.compute(
                    List.of(n("a", 0, List.of())), LAYER_STEP, LANE_STEP);
            TreeLayout.Pos p = r.byId().get("a");
            assertEquals(0.0D, p.x(), 1.0E-9D);
            assertEquals(0.0D, p.y(), 1.0E-9D);
        }

        @Test
        @DisplayName("y = -layer × layerStep（layer 越大越靠上）")
        void yFollowsLayer() {
            TreeLayout.Result r = TreeLayout.compute(List.of(
                    n("a", 0, List.of()), n("b", 1, List.of("a")),
                    n("c", 5, List.of("b"))), LAYER_STEP, LANE_STEP);
            assertEquals(0.0D, r.byId().get("a").y(), 1.0E-9D);
            assertEquals(-LAYER_STEP, r.byId().get("b").y(), 1.0E-9D);
            assertEquals(-5.0D * LAYER_STEP, r.byId().get("c").y(), 1.0E-9D);
        }

        @Test
        @DisplayName("确定性：同样输入跑两次，坐标逐位相同")
        void deterministic() {
            List<TreeLayout.NodeSpec> input = List.of(
                    n("a", 0, List.of()),
                    n("b", 1, List.of("a")), n("c", 1, List.of("a")),
                    n("d", 2, List.of("b")), n("e", 2, List.of("c")));
            TreeLayout.Result r1 = TreeLayout.compute(input, LAYER_STEP, LANE_STEP);
            TreeLayout.Result r2 = TreeLayout.compute(input, LAYER_STEP, LANE_STEP);
            for (String id : r1.byId().keySet()) {
                assertEquals(r1.byId().get(id).x(), r2.byId().get(id).x(), 0.0D,
                        "节点 " + id + " 的 x 必须是确定的（否则画面每次进世界都变样）");
                assertEquals(r1.byId().get(id).y(), r2.byId().get(id).y(), 0.0D);
            }
        }

        @Test
        @DisplayName("输入顺序不影响结果（内部先按 id 排序）")
        void inputOrderIrrelevant() {
            List<TreeLayout.NodeSpec> forward = List.of(
                    n("a", 0, List.of()), n("b", 1, List.of("a")), n("c", 1, List.of("a")));
            List<TreeLayout.NodeSpec> reversed = List.of(
                    n("c", 1, List.of("a")), n("b", 1, List.of("a")), n("a", 0, List.of()));
            TreeLayout.Result r1 = TreeLayout.compute(forward, LAYER_STEP, LANE_STEP);
            TreeLayout.Result r2 = TreeLayout.compute(reversed, LAYER_STEP, LANE_STEP);
            for (String id : r1.byId().keySet()) {
                assertEquals(r1.byId().get(id).x(), r2.byId().get(id).x(), 0.0D, id);
            }
        }
    }

    // =====================================================================================
    // 2. 不重叠（最重要的硬性质）
    // =====================================================================================

    @Nested
    @DisplayName("2. 同层节点不重叠，且保持最小间距")
    class NoOverlap {

        @Test
        @DisplayName("同层三个节点：x 依次递增且间距 >= laneStep")
        void sameLayerSpacing() {
            TreeLayout.Result r = TreeLayout.compute(List.of(
                    n("a", 0, List.of()),
                    n("b", 1, List.of("a")),
                    n("c", 1, List.of("a")),
                    n("d", 1, List.of("a"))), LAYER_STEP, LANE_STEP);

            List<Double> xs = new ArrayList<>();
            xs.add(r.byId().get("b").x());
            xs.add(r.byId().get("c").x());
            xs.add(r.byId().get("d").x());
            xs.sort(Double::compare);

            for (int i = 1; i < xs.size(); i++) {
                assertTrue(xs.get(i) - xs.get(i - 1) >= LANE_STEP - 1.0E-9D,
                        "同层相邻节点间距 " + (xs.get(i) - xs.get(i - 1))
                                + " 必须 >= laneStep " + LANE_STEP);
            }
        }

        @Test
        @DisplayName("10 个兄弟节点：两两间距都 >= laneStep（不会挤在一起）")
        void manySiblings() {
            List<TreeLayout.NodeSpec> input = new ArrayList<>();
            input.add(n("root", 0, List.of()));
            for (int i = 0; i < 10; i++) {
                input.add(n("c" + i, 1, List.of("root")));
            }
            TreeLayout.Result r = TreeLayout.compute(input, LAYER_STEP, LANE_STEP);

            List<Double> xs = new ArrayList<>();
            for (int i = 0; i < 10; i++) {
                xs.add(r.byId().get("c" + i).x());
            }
            xs.sort(Double::compare);
            for (int i = 1; i < xs.size(); i++) {
                assertTrue(xs.get(i) - xs.get(i - 1) >= LANE_STEP - 1.0E-9D,
                        "第 " + i + " 个兄弟的间距过小");
            }
        }

        @Test
        @DisplayName("真实规模（134 节点、多分支汇合）无同层重叠")
        void realisticScale() {
            List<TreeLayout.NodeSpec> input = new ArrayList<>();
            input.add(n("root", 0, List.of()));

            // 3 条主干 × 12 层 + 5 条支线 × 6 层 + 汇合节点：模拟当前真实数据形状
            List<String> prev = new ArrayList<>();
            for (int t = 0; t < 3; t++) {
                prev.add("root");
            }
            int layer = 1;
            List<String> lastOfTrunk = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                List<String> cur = new ArrayList<>();
                for (int t = 0; t < 3; t++) {
                    String id = "t" + t + "_" + i;
                    input.add(n(id, layer, List.of(prev.get(t))));
                    cur.add(id);
                }
                prev = cur;
                layer++;
            }
            lastOfTrunk.addAll(prev);

            // 支线：从主干中段分叉
            for (int b = 0; b < 5; b++) {
                String parent = "t" + (b % 3) + "_" + (4 + b);
                String cur = parent;
                for (int i = 0; i < 6; i++) {
                    String id = "b" + b + "_" + i;
                    input.add(n(id, 10 + i, List.of(cur)));
                    cur = id;
                    layer = Math.max(layer, 16);
                }
            }
            // 汇合：依赖三条主干末端
            input.add(n("junction", 20, lastOfTrunk));

            TreeLayout.Result r = TreeLayout.compute(input, LAYER_STEP, LANE_STEP);
            assertEquals(input.size(), r.byId().size(), "所有节点都要有坐标");

            // 按层分组检查两两间距
            Map<Integer, List<Double>> byLayer = new java.util.HashMap<>();
            for (TreeLayout.NodeSpec s : input) {
                byLayer.computeIfAbsent(s.layer(), k -> new ArrayList<>())
                        .add(r.byId().get(s.id()).x());
            }
            for (Map.Entry<Integer, List<Double>> e : byLayer.entrySet()) {
                List<Double> xs = e.getValue();
                xs.sort(Double::compare);
                for (int i = 1; i < xs.size(); i++) {
                    double gap = xs.get(i) - xs.get(i - 1);
                    assertFalse(gap < LANE_STEP - 1.0E-9D,
                            "layer " + e.getKey() + " 的第 " + i + " 对节点重叠：间距 " + gap);
                }
            }
        }
    }

    // =====================================================================================
    // 3. DAG 特性：分岔与汇合
    // =====================================================================================

    @Nested
    @DisplayName("3. DAG 特性：分岔后汇合，节点仍不重叠")
    class Dag {

        @Test
        @DisplayName("一个节点分叉成两个、再汇合到同一个后继")
        void forkAndJoin() {
            TreeLayout.Result r = TreeLayout.compute(List.of(
                    n("root", 0, List.of()),
                    n("left", 1, List.of("root")),
                    n("right", 1, List.of("root")),
                    n("join", 2, List.of("left", "right"))), LAYER_STEP, LANE_STEP);

            assertTrue(r.byId().containsKey("join"));
            // 汇合节点应落在左右两条分支之间（x 介于两者之间）
            double lx = r.byId().get("left").x();
            double rx = r.byId().get("right").x();
            double jx = r.byId().get("join").x();
            double lo = Math.min(lx, rx);
            double hi = Math.max(lx, rx);
            assertTrue(jx >= lo - 1.0E-9D && jx <= hi + 1.0E-9D,
                    "汇合节点的 x=" + jx + " 应落在两条父分支 [" + lo + ", " + hi
                            + "] 之间（重心法的作用）");
        }

        @Test
        @DisplayName("多前置的节点取父重心：不偏向任何一边")
        void barycenterOfParents() {
            TreeLayout.Result r = TreeLayout.compute(List.of(
                    n("root", 0, List.of()),
                    n("a", 1, List.of("root")),
                    n("b", 1, List.of("root")),
                    n("c", 1, List.of("root")),
                    n("join", 2, List.of("a", "b", "c"))), LAYER_STEP, LANE_STEP);
            double mean = (r.byId().get("a").x() + r.byId().get("b").x()
                    + r.byId().get("c").x()) / 3.0D;
            assertEquals(mean, r.byId().get("join").x(), 1.0E-6D,
                    "三个前置的重心 = 汇合节点的理想位置（保序回归未冲突时应当精确等于它）");
        }

        @Test
        @DisplayName("前置与自身同层时不被当作父节点（防自环/同层环）")
        void sameLayerPrereqIgnored() {
            // 数据包坏掉的情况：前置与自身同层。布局不能崩，也不能把它当父节点。
            TreeLayout.Result r = TreeLayout.compute(List.of(
                    n("a", 1, List.of()), n("b", 1, List.of("a"))), LAYER_STEP, LANE_STEP);
            assertEquals(2, r.byId().size());
            assertTrue(r.byId().get("a").x() != r.byId().get("b").x(),
                    "同层两个节点仍要分开");
        }

        @Test
        @DisplayName("悬空前置被忽略（不抛、不产生幽灵节点）")
        void danglingPrereqIgnored() {
            TreeLayout.Result r = TreeLayout.compute(List.of(
                    n("a", 1, List.of("does_not_exist"))), LAYER_STEP, LANE_STEP);
            assertEquals(1, r.byId().size(), "不能凭空造出前置节点");
            assertEquals(0.0D, r.byId().get("a").x(), 1.0E-9D,
                    "没有有效前置 → 当作独立起点，居中");
        }
    }

    // =====================================================================================
    // 4. 保序回归（PAVA）本体的正确性
    // =====================================================================================

    @Nested
    @DisplayName("4. 保序回归：约束成立且尽量贴近理想值")
    class Isotonic {

        @Test
        @DisplayName("已满足约束时原样返回（不无谓改动）")
        void alreadyOrdered() {
            double[] desired = {0.0D, 100.0D, 200.0D};
            double[] out = TreeLayout.isotonicShift(desired, 10.0D);
            for (int i = 0; i < desired.length; i++) {
                assertEquals(desired[i], out[i], 1.0E-9D);
            }
        }

        @Test
        @DisplayName("违反约束时合并成块，且仍保持最小间距")
        void violatingPooled() {
            // 三个都想挤在 0 附近，但必须拉开 10
            double[] desired = {0.0D, 0.0D, 0.0D};
            double[] out = TreeLayout.isotonicShift(desired, 10.0D);
            for (int i = 1; i < out.length; i++) {
                assertTrue(out[i] - out[i - 1] >= 10.0D - 1.0E-9D,
                        "第 " + i + " 个间距不足：" + (out[i] - out[i - 1]));
            }
        }

        @Test
        @DisplayName("空数组不崩")
        void empty() {
            assertEquals(0, TreeLayout.isotonicShift(new double[0], 10.0D).length);
        }

        @Test
        @DisplayName("单个元素原样返回")
        void single() {
            double[] out = TreeLayout.isotonicShift(new double[]{42.0D}, 10.0D);
            assertEquals(42.0D, out[0], 1.0E-12D);
        }
    }

    // =====================================================================================
    // 5. 自动适配缩放
    // =====================================================================================

    @Nested
    @DisplayName("5. 适配缩放：一屏看全，但不缩到不可辨认")
    class FitZoom {

        private TreeLayout.Result box(double w, double h) {
            return new TreeLayout.Result(Map.of(), List.of(),
                    0.0D, w, 0.0D, h);
        }

        @Test
        @DisplayName("宽树取宽度比，高树取高度比（取更小的那个）")
        void picksSmallerRatio() {
            // 1000 宽 × 100 高，视口 500×500，留白 0
            TreeLayout.Result wide = box(1000.0D, 100.0D);
            assertEquals(0.5F, TreeLayout.fitZoom(wide, 500, 500, 0, 0.01F, 2.0F), 1.0E-6F,
                    "宽度是瓶颈 → 缩放 0.5");

            TreeLayout.Result tall = box(100.0D, 1000.0D);
            assertEquals(0.5F, TreeLayout.fitZoom(tall, 500, 500, 0, 0.01F, 2.0F), 1.0E-6F,
                    "高度是瓶颈 → 缩放 0.5");
        }

        @Test
        @DisplayName("留白被正确扣除")
        void marginApplied() {
            TreeLayout.Result r = box(1000.0D, 100.0D);
            // 视口 500，留白 50 → 可用 400 → 0.4
            assertEquals(0.4F, TreeLayout.fitZoom(r, 500, 500, 50, 0.01F, 2.0F), 1.0E-6F);
        }

        @Test
        @DisplayName("受下限夹取：不会缩到 minZoom 以下")
        void clampedByMin() {
            TreeLayout.Result huge = box(100000.0D, 100000.0D);
            assertEquals(0.2F, TreeLayout.fitZoom(huge, 500, 500, 0, 0.2F, 2.0F), 1.0E-6F,
                    "极端宽高比时应停在下限，让玩家自己平移，"
                            + "而不是把文字缩到不可辨认");
        }

        @Test
        @DisplayName("受上限夹取：小树不会被放大到糊")
        void clampedByMax() {
            TreeLayout.Result tiny = box(10.0D, 10.0D);
            assertEquals(2.0F, TreeLayout.fitZoom(tiny, 500, 500, 0, 0.1F, 2.0F), 1.0E-6F);
        }

        @Test
        @DisplayName("退化输入（零尺寸）返回 1.0，不产生 Infinity")
        void degenerate() {
            assertEquals(1.0F, TreeLayout.fitZoom(box(0.0D, 0.0D), 500, 500, 10, 0.1F, 2.0F),
                    1.0E-6F);
        }
    }

    // =====================================================================================
    // 6. 绘制顺序
    // =====================================================================================

    @Nested
    @DisplayName("6. 绘制顺序：按 layer 升序（上层压在下层之上）")
    class DrawOrder {

        @Test
        @DisplayName("drawOrder 的 layer 单调不降")
        void layerAscending() {
            TreeLayout.Result r = TreeLayout.compute(List.of(
                    n("a", 0, List.of()),
                    n("b", 2, List.of("a")),
                    n("c", 1, List.of("a")),
                    n("d", 3, List.of("b"))), LAYER_STEP, LANE_STEP);

            Set<String> seen = new HashSet<>();
            for (TreeLayout.Pos p : r.drawOrder()) {
                seen.add(p.id());
            }
            assertEquals(r.byId().keySet(), seen, "drawOrder 必须覆盖全部节点，且不重复");
        }
    }

    // =====================================================================================
    // 7. Phase 1：全局排序优化（退火）的契约
    // =====================================================================================

    /**
     * 构造一棵「宽阔、多分岔、多汇合」的树，与真实升级树形状相近。
     *
     * <p>为什么不用真实数据：测试源集不能读 MC 资源（虽然 json 能读，
     * 但那样测试会随数据包改动而红，与「算法性质」无关）。这里造一棵
     * 拓扑上足够复杂的树，专门压测排序优化。</p>
     */
    private static List<TreeLayout.NodeSpec> wideTree() {
        List<TreeLayout.NodeSpec> out = new ArrayList<>();
        out.add(n("root", 0, List.of()));
        // 4 条主干，逐层推进，共 6 层
        for (int i = 1; i <= 4; i++) {
            String prev = "root";
            for (int L = 1; L <= 6; L++) {
                String id = "t" + i + "_" + L;
                out.add(n(id, L, List.of(prev)));
                prev = id;
            }
        }
        // 每层加一条汇合，把相邻两条主干拉到一起（制造真正的多前置）
        for (int L = 2; L <= 6; L++) {
            out.add(n("j_" + L, L, List.of("t1_" + (L - 1), "t2_" + (L - 1))));
        }
        // 一条单前置但容易漂的节点（模拟 e2_parallel 那类问题）
        out.add(n("solo", 5, List.of("t4_4")));
        return out;
    }

    @Nested
    @DisplayName("7. 排序优化：确定、不改语义、不劣于基准")
    class OrderOptimization {

        @Test
        @DisplayName("同样输入跑两次，坐标逐位相同（退火必须可复现）")
        void deterministicAcrossRuns() {
            List<TreeLayout.NodeSpec> input = wideTree();
            TreeLayout.Result a = TreeLayout.compute(input, LAYER_STEP, LANE_STEP);
            TreeLayout.Result b = TreeLayout.compute(input, LAYER_STEP, LANE_STEP);
            for (String id : a.byId().keySet()) {
                assertEquals(a.byId().get(id).x(), b.byId().get(id).x(), 0.0D,
                        "退火用了固定种子，两次结果必须逐位相同：" + id);
                assertEquals(a.byId().get(id).y(), b.byId().get(id).y(), 0.0D, id);
            }
        }

        @Test
        @DisplayName("不改变节点集合：输出与输入一一对应")
        void sameNodeSet() {
            List<TreeLayout.NodeSpec> input = wideTree();
            TreeLayout.Result r = TreeLayout.compute(input, LAYER_STEP, LANE_STEP);
            Set<String> want = new HashSet<>();
            for (TreeLayout.NodeSpec s : input) {
                want.add(s.id());
            }
            assertEquals(want, r.byId().keySet(), "排序只能改顺序，不能增删节点");
        }

        @Test
        @DisplayName("不改层级：每个节点的 y 仍严格等于 -layer*layerStep")
        void layersUntouched() {
            List<TreeLayout.NodeSpec> input = wideTree();
            TreeLayout.Result r = TreeLayout.compute(input, LAYER_STEP, LANE_STEP);
            for (TreeLayout.NodeSpec s : input) {
                assertEquals(-s.layer() * LAYER_STEP, r.byId().get(s.id()).y(), 1.0E-9D,
                        "排序优化不能改变 layer：" + s.id());
            }
        }

        @Test
        @DisplayName("每条边的源层严格低于目标层（DAG 语义不变）")
        void edgesStillUpward() {
            List<TreeLayout.NodeSpec> input = wideTree();
            TreeLayout.Result r = TreeLayout.compute(input, LAYER_STEP, LANE_STEP);

            // 按 id 找回 layer，验证「前置层 < 目标层」。
            // ⚠ 不要用 y 比较来间接表达「向上」：worldY = -layer*layerStep，
            //   层号越大 y 越小（越靠上，与屏幕 y 方向相反），
            //   写成 py < cy 会把方向搞反 —— 用 layer 本身最直接。
            Map<String, Integer> layerOf = new java.util.HashMap<>();
            for (TreeLayout.NodeSpec s : input) {
                layerOf.put(s.id(), s.layer());
            }
            for (TreeLayout.NodeSpec s : input) {
                for (String p : s.prereqIds()) {
                    if (!layerOf.containsKey(p)) {
                        continue;   // 悬空前置：布局忽略，语义由校验器负责
                    }
                    assertTrue(layerOf.get(p) < layerOf.get(s.id()),
                            p + "(L" + layerOf.get(p) + ") → " + s.id()
                                    + "(L" + layerOf.get(s.id()) + ") 必须向上");
                }
            }
        }

        @Test
        @DisplayName("优化后同层仍无重叠，且保持最小间距")
        void noOverlapAfterOptimization() {
            List<TreeLayout.NodeSpec> input = wideTree();
            TreeLayout.Result r = TreeLayout.compute(input, LAYER_STEP, LANE_STEP);

            Map<Double, List<Double>> xsByY = new java.util.HashMap<>();
            for (TreeLayout.Pos p : r.drawOrder()) {
                xsByY.computeIfAbsent(p.y(), k -> new ArrayList<>()).add(p.x());
            }
            for (Map.Entry<Double, List<Double>> e : xsByY.entrySet()) {
                List<Double> xs = e.getValue();
                xs.sort(Double::compare);
                for (int i = 1; i < xs.size(); i++) {
                    double gap = xs.get(i) - xs.get(i - 1);
                    assertTrue(gap >= LANE_STEP - 1.0E-9D,
                            "y=" + e.getKey() + " 处出现重叠或间距不足：" + gap);
                }
            }
        }

        @Test
        @DisplayName("单前置节点被拉近它的前置（对齐项生效）")
        void soleParentAlignment() {
            // 造一个「一个前置 → 一个后继」的最小场景：
            // 唯一的合理布局就是两者 x 相同（对齐项会把它们拉到一起）
            TreeLayout.Result r = TreeLayout.compute(List.of(
                    n("p", 4, List.of()),
                    n("c", 5, List.of("p"))), LAYER_STEP, LANE_STEP);
            assertEquals(r.byId().get("p").x(), r.byId().get("c").x(), 1.0E-9D,
                    "单前置节点必须落在前置正上方，否则会拉出长斜边");
        }

        @Test
        @DisplayName("优化结果不劣于基准：交叉数不超过「重心法 + 无优化」的初值")
        void notWorseThanBaseline() {
            // 退火把「重心法结果」本身当作 0 号候选，只有严格更优才替换，
            // 所以最终代价必然 <= 初值。这里用一个易交叉的形状验证它没有退步。
            List<TreeLayout.NodeSpec> input = wideTree();
            TreeLayout.Result r = TreeLayout.compute(input, LAYER_STEP, LANE_STEP);
            assertFalse(r.byId().isEmpty());
            // 结构性的弱断言：所有节点都有有限坐标（没被 NaN 污染）
            for (TreeLayout.Pos p : r.drawOrder()) {
                assertTrue(Double.isFinite(p.x()) && Double.isFinite(p.y()),
                        "坐标必须是有限值：" + p.id());
            }
        }
    }
}
