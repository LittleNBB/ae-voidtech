package dev.voidcore.upgrade;

import org.jetbrains.annotations.Nullable;

/**
 * {@code max_level} 字段的判定逻辑 —— <b>纯 JDK 类</b>，不碰 Gson / Minecraft / NeoForge。
 *
 * <h2>为什么单独一个类（与 {@link SchemaVersionCheck} 同一套路）</h2>
 * <p>{@code test} 源集是纯 JDK + JUnit，零 Minecraft 依赖
 * （见 {@code build.gradle:34-49} 记录的两条失败尝试）。
 * 若把判定写在 {@link UpgradeNodeLoader} 里，那段逻辑永远无法被单测触碰 ——
 * 因为引用 Loader 会牵出 {@code SimplePreparableReloadListener}。
 * 所以：<b>解析归 Loader，判定归本类</b>。</p>
 *
 * <h2>为什么需要这个检查（用户裁决 2026-12-02）</h2>
 * <p>Phase 3 之后升级节点是<b>布尔式</b>：未购买 / 已购买。
 * 一个节点最多买一次，{@code max_level} 这个字段已从
 * {@code UpgradeNodeCodec} 的线格式里删除。</p>
 *
 * <p><b>但"字段已删"不等于"写了会被报错"</b>：DataFixerUpper 的 Codec
 * 对多余字段是<b>静默忽略</b>的。后果是：数据包作者写了
 * {@code "max_level": 3}，节点照常加载、看起来完全正常，
 * 而作者以为自己做了一个可升 3 级的节点 —— <b>实际只能买 1 次，且没有任何提示</b>。</p>
 *
 * <p>用户裁决原文：「{@code max_level > 1} 明确报错」「不要静默截断成 1」
 * 「错误信息指出具体节点 ID 和配置字段」。本类执行这条裁决。</p>
 *
 * <h2>为什么拒绝规则只在 {@code > 1} 上生效</h2>
 * <ul>
 *   <li>{@code max_level = 1}：<b>合法</b>。它表达的正是当前的布尔语义
 *       （最多一级），旧数据包里常见，不应报错。</li>
 *   <li>{@code max_level > 1}：<b>报错</b>。作者在表达一个已废弃的设计意图。</li>
 *   <li>{@code max_level <= 0}：<b>报错</b>。节点永远买不到，是配置错误。</li>
 *   <li>字段缺失：<b>合法</b>。这是当前 143 个节点的实际状态。</li>
 * </ul>
 *
 * <h2>⚠ 本类只管「升级节点」这一个维度</h2>
 * <p>用户明确划定边界：「布尔式节点不意味着整个升级系统没有数值等级。
 * 时代等级、联系度等级、模块参数都可以继续存在。我们废弃的是
 * <b>单个升级节点可以重复购买、逐级提升效果</b>的设计」。</p>
 *
 * <p>所以本类<b>不得</b>被扩展去限制 {@code era}、{@code layer}、
 * 联系度参数或任何其它带"等级"概念的系统。</p>
 */
public final class MaxLevelCheck {

    /** 当前设计允许的最大购买等级（布尔式：一次可买）。 */
    public static final int ALLOWED_MAX_LEVEL = 1;

    private MaxLevelCheck() {
    }

    /**
     * 判定一个节点的 {@code max_level} 配置是否合法。
     *
     * <p>本方法不解析 JSON：调用方（{@code UpgradeNodeLoader}）负责从<b>顶层</b>对象
     * 读出三个标量，因为「是不是数字」「原始文本是什么」只有真正的 JSON 解析器知道。
     * 与 {@link SchemaVersionCheck#check(boolean, boolean, String)} 同一分工。</p>
     *
     * @param present      顶层是否存在 {@code max_level} 键
     * @param isJsonNumber 该值是否为 JSON 数字（不是字符串 / 布尔 / 数组 / 对象）
     * @param rawNumberText 若是数字，它的原始文本（用于拒绝小数并给出可读诊断）
     * @param nodeId       节点 id，用于错误信息定位（可为 {@code null}，此时退化为文件名）
     * @return {@code null} 表示通过；非 {@code null} 是可读的错误诊断
     */
    @Nullable
    public static String check(boolean present,
                               boolean isJsonNumber,
                               @Nullable String rawNumberText,
                               @Nullable String nodeId) {
        if (!present) {
            // 字段缺失 = 当前 143 个节点的常态，合法。
            return null;
        }
        String where = "节点「" + (nodeId == null ? "(未知 id)" : nodeId) + "」的 max_level";

        if (!isJsonNumber) {
            return where + " 必须是 JSON 整数（当前是 " + describeKind(rawNumberText, isJsonNumber)
                    + "）。Phase 3 后节点一次可买，该字段应当省略或写 "
                    + ALLOWED_MAX_LEVEL + "。";
        }

        String text = rawNumberText == null ? "" : rawNumberText.trim();
        Integer value = parseIntStrict(text);
        if (value == null) {
            return where + " 必须是整数，实际写的是「" + text + "」。"
                    + "小数版本没有语义：Phase 3 后节点一次可买。";
        }

        if (value > ALLOWED_MAX_LEVEL) {
            return where + " = " + value + " 不合法：Phase 3 后升级节点是布尔式"
                    + "（未购买 / 已购买），一次可买，不支持逐级提升。"
                    + "请删除该字段，或改为 " + ALLOWED_MAX_LEVEL + "。"
                    + "（若想要「可重复购买、逐级变强」，当前设计不支持，"
                    + "应拆成多个节点。）";
        }
        if (value <= 0) {
            return where + " = " + value + " 不合法：节点必须至少可购买一次"
                    + "（合法值 " + ALLOWED_MAX_LEVEL + "），写 0 或负数会让该节点永远买不到。";
        }
        return null;
    }

    /** 宽松地描述值的种类，仅用于错误信息。 */
    private static String describeKind(@Nullable String raw, boolean isNumber) {
        if (raw == null) {
            return isNumber ? "数字" : "未知类型";
        }
        String t = raw.trim();
        if (t.startsWith("\"")) {
            return "字符串";
        }
        if ("true".equals(t) || "false".equals(t)) {
            return "布尔值";
        }
        if (t.startsWith("[") || t.startsWith("{")) {
            return "数组或对象";
        }
        if ("null".equals(t)) {
            return "null";
        }
        return isNumber ? "数字" : "未知类型";
    }

    /**
     * 严格解析整数文本：拒绝小数、拒绝带正号、拒绝空白以外的任何修饰。
     *
     * <p>为什么不用 {@code Integer.parseInt} 直接包 try：它对 {@code "+3"} 和
     * {@code " 3 "} 也接受，而这两种写法在数据包里都不是作者的本意，
     * 报错比宽容更有价值（作者会立刻发现自己写错了）。</p>
     *
     * @return 解析成功返回数值；不是严格整数返回 {@code null}
     */
    @Nullable
    static Integer parseIntStrict(@Nullable String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        String t = text.trim();
        if (t.isEmpty()) {
            return null;
        }
        int start = 0;
        boolean negative = false;
        if (t.charAt(0) == '-') {
            negative = true;
            start = 1;
            if (t.length() == 1) {
                return null;
            }
        }
        for (int i = start; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c < '0' || c > '9') {
                return null;   // 含小数点 / 指数 / 加减号 / 任何非数字
            }
        }
        try {
            long parsed = Long.parseLong((negative ? "-" : "") + t.substring(start));
            if (parsed < Integer.MIN_VALUE || parsed > Integer.MAX_VALUE) {
                return null;
            }
            return (int) parsed;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
