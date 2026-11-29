package dev.voidcore.upgrade;

import org.jetbrains.annotations.Nullable;

/**
 * {@code schema_version} 的判定逻辑——<b>纯 JDK 类</b>，不碰 Gson / Minecraft / NeoForge。
 *
 * <h2>为什么单独一个类</h2>
 * <p>它是「文件格式元数据」的检查，本身与 MC 无关；但它的调用方
 * {@link UpgradeNodeLoader} 继承 {@code SimplePreparableReloadListener}。
 * 若把它写在 Loader 里，{@code test} 源集（零 MC 依赖）就<b>无法触碰</b>这段逻辑——
 * 实测过：引用 {@code UpgradeNodeLoader} 会直接编译失败
 * 「无法访问 SimplePreparableReloadListener」。</p>
 *
 * <p>抽出来以后，判定逻辑可以被纯 JUnit 完整覆盖，Loader 只负责「用已有的 Gson
 * 解析读出顶层字段 + 隔离文件」。</p>
 *
 * <h2>职责切分：解析归 Loader，判定归本类</h2>
 * <p>本类<b>不解析 JSON</b>，只接收 Loader 从<b>顶层</b>对象读出的三个标量：</p>
 * <ul>
 *   <li>{@code present} —— 顶层有没有 {@code schema_version} 这个键；</li>
 *   <li>{@code isJsonNumber} —— 那个值是不是 JSON 数字（不是字符串/布尔/数组/对象）；</li>
 *   <li>{@code rawNumberText} —— 若是数字，它的原始文本（用于拒绝小数并给出可读诊断）。</li>
 * </ul>
 *
 * <p><b>为什么不再扫原始 JSON 文本</b>（2026-11-29 追加修正）：旧实现用正则
 * 在整份原始文本里找 {@code "schema_version"\s*:\s*<标量>}。这会被字符串**内容**
 * 里的同样文本误命中——例如某个节点的 {@code note} 写着
 * {@code 说明："schema_version":2 表示新格式}，正则就会把 2 当成顶层版本号，
 * 把一个完全合法的 v1 文件隔离掉。解析必须交给真正的 JSON 解析器。</p>
 *
 * <h2>用户裁决（2026-11-29 M2-060）</h2>
 * <ul>
 *   <li>顶层整数版本字段，当前支持版本为 1；</li>
 *   <li><b>缺省按版本 1 解析</b>，保证现有数据包兼容；</li>
 *   <li>不支持的版本应<b>隔离对应资源</b>并报告明确错误；</li>
 *   <li>严格拒绝字符串、布尔值、null、数组、对象和小数版本值；</li>
 *   <li>属于文件格式元数据，<b>不进入 {@code UpgradeNode} 游戏属性</b>；</li>
 *   <li><b>不参与网络同步</b>；</li>
 *   <li>当前不实现复杂版本迁移系统。</li>
 * </ul>
 */
public final class SchemaVersionCheck {

    private SchemaVersionCheck() {
    }

    /**
     * 当前支持的 {@code schema_version}。
     *
     * <p>只有一个值，因为用户裁决「当前不实现复杂版本迁移系统」。
     * 真需要 v2 时，这里加常量并让 {@link #check} 接受多个合法值。</p>
     */
    public static final int SUPPORTED = 1;

    /** JSON 里承载版本号的字段名。 */
    public static final String FIELD = "schema_version";

    /**
     * 判定一个**顶层** {@code schema_version}。
     *
     * <p><b>判定表（严格）</b>：</p>
     * <table border="1">
     *   <caption>输入 → 结果</caption>
     *   <tr><th>顶层情况</th><th>结果</th></tr>
     *   <tr><td>键不存在</td><td>通过（缺省 = v1，兼容旧数据包）</td></tr>
     *   <tr><td>值为 JSON {@code null}</td><td>通过（显式 null 等同缺省）</td></tr>
     *   <tr><td>值是整数 {@code 1}</td><td>通过</td></tr>
     *   <tr><td>值是其它整数（0 / 2 / 99 / -1）</td><td>拒绝 → 隔离该文件</td></tr>
     *   <tr><td>值是小数（{@code 1.5} / {@code 1.0}）</td><td>拒绝 → 隔离该文件</td></tr>
     *   <tr><td>值是字符串（{@code "1"}）</td><td>拒绝 → 隔离该文件</td></tr>
     *   <tr><td>值是布尔（{@code true}）</td><td>拒绝 → 隔离该文件</td></tr>
     *   <tr><td>值是数组或对象</td><td>拒绝 → 隔离该文件</td></tr>
     * </table>
     *
     * <p><b>为什么 {@code 1.0} 也算小数</b>：JSON 里 {@code 1.0} 的原始文本含小数点，
     * 而「版本号是整数」这条契约要求作者写 {@code 1}。宽容 {@code 1.0} 会让
     * 「版本号可以带小数点」变成事实标准，将来 {@code 1.5} 就不好拒了。
     * 这里按**原始文本**判断，不看数值大小。</p>
     *
     * @param present       顶层是否存在 {@link #FIELD} 键
     * @param isJsonNumber  该值是否为 JSON 数字类型（由 Loader 用 Gson 判定）
     * @param rawNumberText 若是数字，其原始文本；否则可为 {@code null}
     * @return {@code null} = 通过；非 null = 人类可读诊断（调用方据此隔离该文件）
     */
    @Nullable
    public static String check(boolean present,
                               boolean isJsonNumber,
                               @Nullable String rawNumberText) {
        if (!present) {
            return null;    // 缺省 = v1
        }

        // 数字以外的类型（字符串 / 布尔 / 数组 / 对象）一律拒绝。
        // 显式 null 在 Loader 里已被折成「present = false」，走不到这里。
        if (!isJsonNumber) {
            return FIELD + " 必须是整数（实际类型不是 JSON 数字）。当前支持：" + SUPPORTED;
        }

        String raw = rawNumberText == null ? "" : rawNumberText.trim();
        if (raw.isEmpty()) {
            // Loader 承诺数字时一定给文本；到这里说明调用方有 bug，但不该崩。
            return FIELD + " 必须是整数（无法读取其文本）。当前支持：" + SUPPORTED;
        }

        // 小数：看原始文本里有没有 '.'，也接受科学计数法里的 'e'/'E'
        //（1e0 数值上是 1，但作者的意图是「浮点」，同样拒绝 —— 契约只收整数字面量）。
        if (raw.indexOf('.') >= 0 || raw.indexOf('e') >= 0 || raw.indexOf('E') >= 0) {
            return FIELD + " 必须是整数，不能是小数（实际：" + raw
                    + "）。当前支持：" + SUPPORTED;
        }

        int version;
        try {
            version = Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            // 超长数字（如 99999999999999）会走到这里
            return FIELD + " 不是合法整数（实际：" + raw + "）。当前支持：" + SUPPORTED;
        }

        if (version != SUPPORTED) {
            return "不支持的 " + FIELD + "=" + version
                    + "（当前支持：" + SUPPORTED + "）。"
                    + "该文件已被隔离；请用支持的版本重写，或升级模组";
        }
        return null;
    }
}
