package dev.voidcore.upgrade;

import org.jetbrains.annotations.Nullable;

/**
 * {@code schema_version} 的判定逻辑——<b>纯 JDK 类</b>，不碰 Minecraft。
 *
 * <h2>为什么单独一个类</h2>
 * <p>它是「文件格式元数据」的检查，本身与 MC 无关；但它的调用方
 * {@link UpgradeNodeLoader} 继承 {@code SimplePreparableReloadListener}。
 * 若把它写在 Loader 里，{@code test} 源集（零 MC 依赖）就<b>无法触碰</b>这段逻辑——
 * 实测过：引用 {@code UpgradeNodeLoader} 会直接编译失败
 * 「无法访问 SimplePreparableReloadListener」。</p>
 *
 * <p>抽出来以后，判定逻辑可以被纯 JUnit 完整覆盖，Loader 只负责「调用 + 隔离文件」。</p>
 *
 * <h2>用户裁决（2026-11-29 M2-060）</h2>
 * <ul>
 *   <li>顶层整数版本字段，当前支持版本为 1；</li>
 *   <li><b>缺省按版本 1 解析</b>，保证现有数据包兼容；</li>
 *   <li>不支持的版本应<b>隔离对应资源</b>并报告明确错误；</li>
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
     * 真需要 v2 时，这里加常量并在 {@link #check(JsonElement)} 里分支。</p>
     */
    public static final int SUPPORTED = 1;

    /** JSON 里承载版本号的字段名。 */
    public static final String FIELD = "schema_version";

    /**
     * 从一个节点 JSON 文本里取出并检查 {@code schema_version}。
     *
     * <p><b>为什么入参是 String 而不是 {@code JsonElement}</b>：{@code test} 源集
     * 零 MC / 零 Gson 依赖（{@code build.gradle} 硬约束）。若签名带 {@code JsonElement}，
     * 测试连类都无法引用（实测：「找不到 com.google.gson.JsonElement 的类文件」）。
     * 用 String 让本类保持**纯 JDK**，判定逻辑可被完整单测；Loader 那边先
     * {@code JsonParser} 拿到文本再传进来，代价是一次多余的序列化 ——
     * 每个节点文件一次，可忽略。</p>
     *
     * <p>四种情况：</p>
     * <ul>
     *   <li>{@code null} / 空串 / 非对象文本 → {@code null}（不抢答，交给 Codec）；</li>
     *   <li>字段缺失或为 {@code null} → {@code null}（缺省 = v1，兼容）；</li>
     *   <li>等于 {@link #SUPPORTED} → {@code null}（通过）；</li>
     *   <li>其它任何值（含非整数）→ 返回人类可读诊断，调用方隔离该文件。</li>
     * </ul>
     *
     * <p><b>为什么不静默忽略未知版本</b>：格式版本的意义就是「作者声明他按哪版写的」。
     * 静默当 v1 处理，会在 v2 加了必填字段后变成「字段莫名其妙缺失」——
     * 那是最难查的一类问题。宁可隔离并明说。</p>
     *
     * @param jsonObjectText 节点 JSON 的**对象部分**文本（已由 Loader 取出）
     * @return {@code null} = 通过；非 null = 诊断串
     */
    @Nullable
    public static String checkText(@Nullable String jsonObjectText) {
        if (jsonObjectText == null || jsonObjectText.isBlank()) {
            return null;
        }
        // 只在文本里找 "schema_version" 后面那个标量。这里刻意不用 Gson：
        // 解析细节（嵌套、转义）由 Loader 的 JsonParser 负责，本类只做**版本号判定**。
        // 找不到字段 = 缺省，返回 null。
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\"" + FIELD + "\"\\s*:\\s*([^,}\\s]+)")
                .matcher(jsonObjectText);
        if (!m.find()) {
            return null;    // 缺省 = v1
        }
        String raw = m.group(1).trim();

        // 非数字（含带引号的字符串、true/false、null 字面量）一律拒绝
        if ("null".equals(raw)) {
            return null;    // 显式 null 等同缺省
        }
        int version;
        try {
            version = Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            return FIELD + " 必须是整数（实际：" + raw + "）。当前支持：" + SUPPORTED;
        }
        if (version != SUPPORTED) {
            return "不支持的 " + FIELD + "=" + version
                    + "（当前支持：" + SUPPORTED + "）。"
                    + "该文件已被隔离；请用支持的版本重写，或升级模组";
        }
        return null;
    }
}

