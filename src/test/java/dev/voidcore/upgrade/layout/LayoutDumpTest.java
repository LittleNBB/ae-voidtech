package dev.voidcore.upgrade.layout;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * 诊断工具：把<b>真实布局算法</b>跑在当前数据包的节点上，导出一份 JSON
 * 供预览渲染脚本画图。
 *
 * <h2>为什么这样做</h2>
 * <p>之前我用 Python 直接读 JSON、自己实现了一遍近似布局来画预览图。
 * 那是错的：两份实现迟早漂移，预览图会「看起来对」而游戏里不一样。
 * 现在预览图读的是<b>同一个 {@link TreeLayout}</b> 的输出。</p>
 *
 * <h2>怎么跑</h2>
 * <pre>
 * gradlew.bat test --tests "*LayoutDump*" -Dvoidcore.dumpLayout=true
 * </pre>
 * <p>默认（不带该属性）跳过，避免 CI 里产生副作用文件。</p>
 */
class LayoutDumpTest {

    /**
     * 导出布局。
     *
     * <p>可选 {@code -Dvoidcore.dumpEra=1} 只导出某个时代的节点 + root：
     * 时代Ⅱ 还是旧的人工长链（等第二次交付才重写），会把它那 42 层的高度
     * 撑进包围盒，导致时代Ⅰ 单独验收时看不出真实占比。
     * 过滤发生在<b>调用 {@link TreeLayout#compute} 之前</b>，
     * 所以坐标仍然是真算法在同一批输入上的结果，不是另算一遍。</p>
     */
    @Test
    @EnabledIfSystemProperty(named = "voidcore.dumpLayout", matches = "true")
    void dump() throws IOException {
        Path dataDir = Path.of("src", "main", "resources",
                "data", "voidcore", "voidcore", "upgrade_node");
        if (!Files.isDirectory(dataDir)) {
            return;
        }

        List<TreeLayout.NodeSpec> specs = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        List<String> factors = new ArrayList<>();
        List<Integer> eras = new ArrayList<>();
        List<Boolean> isSystem = new ArrayList<>();

        // ⚠ 这里手写一个极简 JSON 读取：只取 layout 需要的字段 + 预览要的元数据。
        // 用真 Codec 需要 MC 类型（DFU 在 test 源集不可用），所以用最笨的字符串解析。
        try (var stream = Files.list(dataDir)) {
            for (Path f : stream.sorted().toList()) {
                if (!f.toString().endsWith(".json")) {
                    continue;
                }
                String id = f.getFileName().toString().replace(".json", "");
                String text = Files.readString(f, StandardCharsets.UTF_8);

                int layer = intField(text, "\"layer\"", 0);
                List<String> prereqs = new ArrayList<>();
                prereqs.addAll(stringArray(text, "\"all\""));
                prereqs.addAll(stringArray(text, "\"any\""));

                // 可选按时代过滤（含 root，否则没前置的 root 被滤掉后子节点会失去起点）
                String eraFilter = System.getProperty("voidcore.dumpEra", "");
                int era = text.contains("\"era\": 2") ? 2 : 1;
                boolean isRoot = text.contains("\"kind\": \"root\"");
                if (!eraFilter.isEmpty() && !isRoot
                        && !String.valueOf(era).equals(eraFilter)) {
                    continue;
                }

                specs.add(new TreeLayout.NodeSpec(id, layer, prereqs, 9.0D));

                // 预览用元数据
                String note = firstString(text, "\"note\"");
                notes.add(note);
                factors.add(firstString(text, "\"factor\""));
                eras.add(era);
                isSystem.add(text.contains("\"kind\": \"system\""));
            }
        }

        // 过滤后，指向被滤掉节点的前置引用必须去掉，否则会画出悬空边
        java.util.Set<String> keep = new java.util.HashSet<>();
        for (TreeLayout.NodeSpec s : specs) {
            keep.add(s.id());
        }
        for (int i = 0; i < specs.size(); i++) {
            TreeLayout.NodeSpec s = specs.get(i);
            List<String> kept = new ArrayList<>();
            for (String p : s.prereqIds()) {
                if (keep.contains(p)) {
                    kept.add(p);
                }
            }
            if (kept.size() != s.prereqIds().size()) {
                specs.set(i, new TreeLayout.NodeSpec(s.id(), s.layer(), kept, s.radius()));
            }
        }

        TreeLayout.Result res = TreeLayout.compute(specs, 44.0D, 40.0D);

        StringBuilder sb = new StringBuilder();
        sb.append("{\n\"nodes\": [\n");
        for (int i = 0; i < specs.size(); i++) {
            TreeLayout.NodeSpec s = specs.get(i);
            TreeLayout.Pos p = res.byId().get(s.id());
            if (i > 0) {
                sb.append(",\n");
            }
            sb.append("  {\"id\": \"").append(esc(s.id())).append("\"")
                    .append(", \"layer\": ").append(s.layer())
                    .append(", \"x\": ").append(p == null ? 0.0D : p.x())
                    .append(", \"y\": ").append(p == null ? 0.0D : p.y())
                    .append(", \"era\": ").append(eras.get(i))
                    .append(", \"system\": ").append(isSystem.get(i))
                    .append(", \"factor\": \"").append(esc(factors.get(i))).append("\"")
                    .append(", \"note\": \"").append(esc(notes.get(i))).append("\"")
                    .append(", \"prereqs\": [");
            for (int k = 0; k < s.prereqIds().size(); k++) {
                if (k > 0) {
                    sb.append(", ");
                }
                sb.append("\"").append(esc(s.prereqIds().get(k))).append("\"");
            }
            sb.append("]}");
        }
        sb.append("\n],\n");
        sb.append("\"bounds\": {\"minX\": ").append(res.minX())
                .append(", \"maxX\": ").append(res.maxX())
                .append(", \"minY\": ").append(res.minY())
                .append(", \"maxY\": ").append(res.maxY()).append("},\n");
        sb.append("\"fitZoom\": ").append(
                        TreeLayout.fitZoom(res, 412.0D, 272.0D, 12.0D, 0.12F, 2.0F))
                .append(",\n");
        // 真实 GUI 视口（UpgradeTreeScreen：MAX_W=420, MAX_H=300, VIEW_PAD=4,
        // HEADER_H=16, FOOTER_H=12 → 412 x 272）
        sb.append("\"viewport\": {\"w\": 412, \"h\": 272},\n");
        sb.append("\"count\": ").append(specs.size()).append("\n}\n");

        String eraTag = System.getProperty("voidcore.dumpEra", "");
        String outName = eraTag.isEmpty()
                ? "layout_dump.json" : "layout_dump_era" + eraTag + ".json";
        Files.writeString(Path.of(outName), sb.toString(),
                StandardCharsets.UTF_8);
    }

    private static String esc(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    /** 取 {@code "key": 123} 的整数值。 */
    private static int intField(String text, String key, int fallback) {
        int i = text.indexOf(key);
        if (i < 0) {
            return fallback;
        }
        int c = text.indexOf(':', i);
        if (c < 0) {
            return fallback;
        }
        int j = c + 1;
        while (j < text.length() && !Character.isDigit(text.charAt(j)) && text.charAt(j) != '-') {
            j++;
        }
        int k = j;
        while (k < text.length() && (Character.isDigit(text.charAt(k)) || text.charAt(k) == '-')) {
            k++;
        }
        try {
            return Integer.parseInt(text.substring(j, k));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** 取 {@code "key": "value"} 的第一个字符串值。 */
    private static String firstString(String text, String key) {
        int i = text.indexOf(key);
        if (i < 0) {
            return "";
        }
        int q = text.indexOf('"', text.indexOf(':', i) + 1);
        if (q < 0) {
            return "";
        }
        int e = text.indexOf('"', q + 1);
        return e < 0 ? "" : text.substring(q + 1, e);
    }

    /** 取 {@code "key": ["a", "b"]} 的字符串数组。 */
    private static List<String> stringArray(String text, String key) {
        List<String> out = new ArrayList<>();
        int i = text.indexOf(key);
        if (i < 0) {
            return out;
        }
        int open = text.indexOf('[', i);
        int close = text.indexOf(']', open < 0 ? i : open);
        if (open < 0 || close < 0) {
            return out;
        }
        String body = text.substring(open + 1, close);
        int p = 0;
        while ((p = body.indexOf('"', p)) >= 0) {
            int e = body.indexOf('"', p + 1);
            if (e < 0) {
                break;
            }
            out.add(body.substring(p + 1, e));
            p = e + 1;
        }
        return out;
    }
}
