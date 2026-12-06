package dev.voidcore.upgrade.layout;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 内置（手写）升级树坐标的读取器：纯 JDK，零 Minecraft 依赖。
 *
 * <p>资源 {@code /assets/voidcore/upgrade_tree_layout.tsv}（UTF-8）格式：
 * 数据行 {@code id layer x y}；边行 {@code edge parentId childId x1 y1 x2 y2 ...}
 * 只为折线中间拐点（端点由节点坐标给出）；{@code #} 注释与空行忽略。</p>
 *
 * <p>只读取一次（类初始化时）。资源缺失、格式非法、或与输入 spec 的 id/layer
 * 集合对不上时，{@link #match} 返回 {@code null}，调用方回退到
 * {@link TreeLayout} 的自动布局。</p>
 */
public final class BuiltInTreeLayout {

    private static final String RESOURCE = "/assets/voidcore/upgrade_tree_layout.tsv";

    /** 折线拐点（世界坐标）。 */
    public record Point(double x, double y) {
    }

    private record Node(int layer, double x, double y) {
    }

    private record Edge(String parent, String child, List<Point> bends) {
    }

    private record Resource(Map<String, Node> nodes, List<Edge> edges) {
    }

    /** 命中内置布局的结果：坐标 + 手写折线。 */
    public static final class Match {

        private final TreeLayout.Result layout;
        private final Map<String, List<Point>> bends;

        private Match(TreeLayout.Result layout, Map<String, List<Point>> bends) {
            this.layout = layout;
            this.bends = bends;
        }

        public TreeLayout.Result layout() {
            return this.layout;
        }

        /** 指定「前置 → 后继」的折线拐点；没有手写折线时返回空列表。 */
        public List<Point> bends(String prerequisiteId, String dependentId) {
            return this.bends.getOrDefault(key(prerequisiteId, dependentId), List.of());
        }
    }

    private BuiltInTreeLayout() {
    }

    /**
     * 若手写坐标覆盖的节点集合与层级与输入完全一致，则用它们出布局。
     *
     * @param specs 全部节点（半径从 spec 取，坐标与层级来自资源）
     * @return 命中的结果，或 {@code null}（空输入 / 资源不可用 / 集合已变）
     */
    public static Match match(List<TreeLayout.NodeSpec> specs) {
        if (specs == null || specs.isEmpty()) {
            return null;
        }
        Resource res = Holder.VALUE;
        if (res == null || res.nodes().size() != specs.size()) {
            return null;
        }
        Map<String, TreeLayout.NodeSpec> byId = new HashMap<>(specs.size() * 2);
        for (TreeLayout.NodeSpec spec : specs) {
            if (spec == null || spec.id() == null || byId.put(spec.id(), spec) != null) {
                return null;
            }
        }

        Map<String, TreeLayout.Pos> positions = new HashMap<>(specs.size() * 2);
        double minX = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (TreeLayout.NodeSpec spec : byId.values()) {
            Node authored = res.nodes().get(spec.id());
            // 少一个节点 / 层号变了 → 手写坐标已不可信，整份作废
            if (authored == null || authored.layer() != spec.layer()) {
                return null;
            }
            double r = spec.radius();
            positions.put(spec.id(), new TreeLayout.Pos(spec.id(), authored.x(), authored.y(), r));
            minX = Math.min(minX, authored.x() - r);
            maxX = Math.max(maxX, authored.x() + r);
            minY = Math.min(minY, authored.y() - r);
            maxY = Math.max(maxY, authored.y() + r);
        }

        // 绘制顺序：layer 升序 → x → id（上层压住下层，且结果确定）
        List<TreeLayout.Pos> order = new ArrayList<>(positions.values());
        order.sort(Comparator.comparingInt((TreeLayout.Pos p) -> byId.get(p.id()).layer())
                .thenComparingDouble(TreeLayout.Pos::x)
                .thenComparing(TreeLayout.Pos::id));

        // 只有子节点确实声明了该前置时才采用这条折线
        Map<String, List<Point>> bends = new HashMap<>();
        for (Edge edge : res.edges()) {
            TreeLayout.NodeSpec child = byId.get(edge.child());
            if (child != null && child.prereqIds().contains(edge.parent())) {
                bends.put(key(edge.parent(), edge.child()), edge.bends());
            }
        }
        return new Match(new TreeLayout.Result(positions, order, minX, maxX, minY, maxY), bends);
    }

    private static Resource parse() {
        try (InputStream in = BuiltInTreeLayout.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                return null;
            }
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(in, StandardCharsets.UTF_8));
            Map<String, Node> nodes = new LinkedHashMap<>();
            List<String[]> rawEdges = new ArrayList<>();
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.charAt(0) == '#') {
                    continue;
                }
                String[] tok = trimmed.split("\\s+");
                if ("edge".equals(tok[0])) {
                    rawEdges.add(tok);
                    continue;
                }
                if (tok.length != 4) {
                    return null;
                }
                double x = number(tok[2]);
                double y = number(tok[3]);
                int layer;
                try {
                    layer = Integer.parseInt(tok[1]);
                } catch (NumberFormatException ex) {
                    return null;
                }
                if (!Double.isFinite(x) || !Double.isFinite(y)
                        || nodes.put(tok[0], new Node(layer, x, y)) != null) {
                    return null;   // 非有限值或重复 id
                }
            }

            List<Edge> edges = new ArrayList<>(rawEdges.size());
            Set<String> seen = new HashSet<>();
            for (String[] tok : rawEdges) {
                if (tok.length < 5 || (tok.length - 3) % 2 != 0) {
                    return null;
                }
                Node parent = nodes.get(tok[1]);
                Node child = nodes.get(tok[2]);
                if (parent == null || child == null || tok[1].equals(tok[2])
                        || parent.y() <= child.y() || !seen.add(key(tok[1], tok[2]))) {
                    return null;   // 端点未知 / 方向错 / 重复边
                }
                List<Point> pts = new ArrayList<>((tok.length - 3) / 2);
                double prevY = parent.y();
                for (int i = 3; i < tok.length; i += 2) {
                    double x = number(tok[i]);
                    double y = number(tok[i + 1]);
                    if (!Double.isFinite(x) || !Double.isFinite(y) || y >= prevY) {
                        return null;   // 折线必须一路严格向上
                    }
                    prevY = y;
                    pts.add(new Point(x, y));
                }
                if (prevY <= child.y()) {
                    return null;   // 最后一个拐点必须仍在前置之上
                }
                edges.add(new Edge(tok[1], tok[2], List.copyOf(pts)));
            }
            return new Resource(Map.copyOf(nodes), List.copyOf(edges));
        } catch (IOException | RuntimeException ex) {
            return null;
        }
    }

    /** 解析失败返回 NaN，由调用方的有限性检查兜住。 */
    private static double number(String text) {
        try {
            return Double.parseDouble(text);
        } catch (NumberFormatException ex) {
            return Double.NaN;
        }
    }

    private static String key(String parent, String child) {
        return parent + '\u0000' + child;
    }

    /** 只解析一次；失败也确定为 {@code null}（JVM 类初始化保证线程安全）。 */
    private static final class Holder {

        private static final Resource VALUE = parse();
    }
}
