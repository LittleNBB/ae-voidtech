package dev.voidcore.upgrade;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 升级效果（{@code effects}）从 JSON 到网络包的<b>数据链契约测试</b>
 * （纯 JDK + JUnit，不碰任何 Minecraft 类）。
 *
 * <h2>这组测试防的是哪一次事故</h2>
 * <p>节点 JSON 支持 {@code "effects": [{factor, op, value}]}，加载链上有两处会
 * <b>重建</b> {@link UpgradeNode}（record 不可变，只能逐字段新建）：</p>
 * <ol>
 *   <li>{@code UpgradeNodeCodec#withId} —— 加载器解析完把文件路径推导的 id 注入回去；</li>
 *   <li>{@code UpgradeNodeLoader#withSource} —— 加载器给节点打上 {@code builtin} / {@code datapack:...}。</li>
 * </ol>
 * <p>两处当时都用 <b>16 参构造器</b>重建，把 {@code effects} 丢成 {@code List.of()}。
 * 净效果：JSON 里写的效果<b>永远到不了</b>校验器与效果合并器。</p>
 *
 * <p><b>为什么这个缺陷至今没有任何测试发现</b>：16 参构造器是 {@link UpgradeNode}
 * 提供的兼容重载（缺 effects ≡ 空 effects，语义完全合法），所以编译器不报错；
 * 而本项目的 test 源集是纯 JDK（{@code build.gradle:34-49} 有完整记账：试过的两条
 * 引入 MC 的路都失败），<b>没有任何测试真的解析过节点 JSON</b>。250 个测试全绿，
 * 缺陷照样在。</p>
 *
 * <p>症状会是「升级买了但没效果」—— 而且只在 {@code effects} 被消费之后才可见。
 * 所以这里退一步，用<b>源码文本</b>守住接线形态：哪两处必须转发、线格式里
 * {@code effects} 必须在 {@code costs} 之后、协议版本必须来自单一真相。</p>
 *
 * <h2>为什么必须用去注释后的源码</h2>
 * <p>本类以及被检查的文件在 javadoc 里<b>会提到</b>被禁止出现的常量名/调用名
 * （例如「这里是 private static final PAYLOAD_VERSION」这类解释）。直接扫全文会把
 * 那段解释判成违规。所以断言一律跑在 {@link #readCode(String)} 上 —— 它剥掉块注释
 * 与行注释，只留真正的代码。</p>
 */
@DisplayName("升级效果数据链契约")
class NodeEffectPipelineContractTest {

    /** 从 Gradle 的 test 工作目录（项目根）回推。 */
    private static final Path JAVA = Path.of("src", "main", "java", "dev", "voidcore");

    private static String read(String relative) throws IOException {
        return Files.readString(JAVA.resolve(relative));
    }

    /**
     * 去掉注释后再断言（与 {@code UpgradeBuyRequestChannelTest#readCode} 同一套做法）。
     *
     * <p>实现很朴素（不是完整 Java 词法分析）：先去块注释，再逐行去掉 {@code //} 之后的内容。
     * 对本项目足够 —— 这里的断言只关心「某个调用的名字出现在代码里还是出现在注释里」，
     * 而相关文件的字符串字面量里不含 {@code //}。</p>
     */
    private static String readCode(String relative) throws IOException {
        String src = read(relative);
        src = src.replaceAll("(?s)/\\*.*?\\*/", "");
        StringBuilder out = new StringBuilder(src.length());
        for (String line : src.split("\n", -1)) {
            int cut = line.indexOf("//");
            out.append(cut >= 0 ? line.substring(0, cut) : line).append('\n');
        }
        return out.toString();
    }

    // -----------------------------------------------------------------------
    // 方法体提取（不依赖绝对行号/缩进）
    // -----------------------------------------------------------------------

    /**
     * 取出名为 {@code name} 的<b>方法定义</b>的方法体（含两端花括号之间的内容，不含花括号本身）。
     *
     * <p><b>为什么不能靠缩进或行号</b>：本项目注释里经常夹带代码片段，行号随注释增减而漂移，
     * 缩进也会因为嵌套位置不同而变。所以按语法特征定位：找 {@code name(}，
     * 用括号配平找到实参列表的 {@code )}，<b>紧跟其后的非空白字符必须是</b> {@code \{} ——
     * 这样能自然跳过调用点（{@code withId(node, id)} 后面是 {@code ,} 或 {@code )}）
     * 与注释里的提及（已被 {@link #readCode} 剥掉）。</p>
     *
     * <p>再按花括号配平截出方法体；扫描时跳过字符串与字符字面量，避免日志文案里的
     * {@code {}} 占位符（例如 {@code version={}}）干扰配平。</p>
     */
    private static String methodBody(String code, String name) {
        int from = 0;
        while (true) {
            int at = code.indexOf(name + "(", from);
            if (at < 0) {
                return null;
            }
            from = at + name.length();
            int argOpen = at + name.length();
            int argClose = matchDelimiter(code, argOpen, '(', ')');
            if (argClose < 0) {
                continue;
            }
            int brace = argClose + 1;
            while (brace < code.length() && Character.isWhitespace(code.charAt(brace))) {
                brace++;
            }
            // throws 子句：跳过 "throws ..." 直到 '{' 或 ';'
            if (code.startsWith("throws", brace)) {
                int semi = code.indexOf(';', brace);
                int open = code.indexOf('{', brace);
                if (open < 0 || (semi >= 0 && semi < open)) {
                    continue;
                }
                brace = open;
            }
            if (brace >= code.length() || code.charAt(brace) != '{') {
                continue;
            }
            int end = matchDelimiter(code, brace, '{', '}');
            if (end < 0) {
                return null;
            }
            return code.substring(brace + 1, end);
        }
    }

    /**
     * 从 {@code openIdx} 处的开括号开始配平，返回配对闭括号的下标；找不到返回 -1。
     *
     * <p>跳过 {@code "..."} 与 {@code '...'} 字面量（含反斜杠转义），因为方法体里的
     * 日志文案会带 {@code {}} 占位符。</p>
     */
    private static int matchDelimiter(String s, int openIdx, char open, char close) {
        int depth = 0;
        for (int i = openIdx; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\'') {
                int j = i + 1;
                while (j < s.length()) {
                    char d = s.charAt(j);
                    if (d == '\\') {
                        j += 2;
                        continue;
                    }
                    if (d == c) {
                        break;
                    }
                    j++;
                }
                i = j;
                continue;
            }
            if (c == open) {
                depth++;
            } else if (c == close) {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static String requireBody(String code, String name, String file) {
        String body = methodBody(code, name);
        assertNotNull(body, "在 " + file + " 里找不到方法 " + name + " 的定义 —— "
                + "提取器靠「`)` 之后紧跟 `{`」识别方法定义，若签名形态变了请同步更新本测试");
        return body;
    }

    // ----------------------------------------------------------------------- 1

    @Test
    @DisplayName("codecWithId 路径上的重建（withId）转发了 effects")
    void withIdForwardsEffects() throws IOException {
        String code = readCode("upgrade/UpgradeNodeCodec.java");
        String body = requireBody(code, "withId", "UpgradeNodeCodec.java");

        // 这是本次修复的核心：withId 用 17 参构造器重建，最后一个实参是 n.effects()。
        // 用 16 参构造器时编译器不会报错（兼容重载把 effects 补成 List.of()），
        // 于是 JSON 里的效果被静默丢弃 —— 编译期与单测都看不出。
        assertTrue(body.contains("n.effects()"),
                "UpgradeNodeCodec#withId 必须把 n.effects() 转发给新实例。"
                        + "缺这一项 = JSON 里写的 effects 永远到不了校验器，"
                        + "而 16 参兼容构造器会让编译器保持沉默（静默丢数据）");
    }

    // ----------------------------------------------------------------------- 2

    @Test
    @DisplayName("withSource 路径上的重建（withSource）转发了 effects")
    void withSourceForwardsEffects() throws IOException {
        String code = readCode("upgrade/UpgradeNodeLoader.java");
        String body = requireBody(code, "withSource", "UpgradeNodeLoader.java");

        assertTrue(body.contains("node.effects()"),
                "UpgradeNodeLoader#withSource 必须把 node.effects() 转发给新实例。"
                        + "它是加载链上最后一道重建：漏在这里，节点被打了 source 之后"
                        + "effects 就变成空表，且没有任何日志");
    }

    // ----------------------------------------------------------------------- 3

    @Test
    @DisplayName("两处线格式都把 effects 写在 costs 之后（顺序不一致 = 客户端整包串位）")
    void effectsFollowCostsOnTheWire() throws IOException {
        // 项目已经踩过一次这个坑（M2-045）：notNodes 与 groups 在两处线格式里顺序不同，
        // 客户端进世界时 VarInt too big 崩溃。effects 是追加字段，只要漏了任何一处的顺序，
        // 旧客户端读完 costs 就会把 effects 的字节当成下一个节点的 id 继续读。
        assertEffectWriteAfterCosts("upgrade/UpgradeNodeCodec.java");
        assertEffectWriteAfterCosts("upgrade/net/UpgradeTreeSyncPayload.java");
    }

    private static void assertEffectWriteAfterCosts(String relative) throws IOException {
        String code = readCode(relative);          // 去注释：注释里也能提到这两个调用名

        String writeCost = relative.equals("upgrade/UpgradeNodeCodec.java")
                ? "CostSpecRegistryBufCodec.writeList" : "CostSpecFriendlyBufCodec.writeList";
        String readCost = relative.equals("upgrade/UpgradeNodeCodec.java")
                ? "CostSpecRegistryBufCodec.readList" : "CostSpecFriendlyBufCodec.readList";
        int costs = code.indexOf(writeCost);
        int effects = code.indexOf("NodeEffectWire.writeList");

        assertTrue(costs >= 0, relative + " 必须调用独立成本 wire adapter 写成本");
        assertTrue(effects >= 0, relative + " 必须调用 NodeEffectWire.writeList 写效果（Step 2 新增字段）");
        assertTrue(costs < effects,
                relative + " 的线格式里 NodeEffectWire.writeList 必须出现在 CostSpec.writeList 之后。"
                        + "顺序是协议的一部分：两处（UpgradeNodeCodec / UpgradeTreeSyncPayload）"
                        + "只要有一处不同，客户端就会整包串位（M2-045 的真实崩溃形态）");

        // 读取侧同理：写与读必须镜像，否则「服务端发得对、客户端解得错」。
        int costsRead = code.indexOf(readCost);
        int effectsRead = code.indexOf("NodeEffectWire.readList");
        assertTrue(costsRead >= 0 && effectsRead > costsRead,
                relative + " 的读取顺序必须与写入顺序镜像（costs 先、effects 后）");
    }

    // ----------------------------------------------------------------------- 4

    @Test
    @DisplayName("registrar 的版本号来自 UpgradeTreeSyncPayload.PROTOCOL_VERSION（单一真相）")
    void registrarUsesSingleSourceOfTruth() throws IOException {
        String sender = readCode("upgrade/net/UpgradeTreeSyncSender.java");
        String body = requireBody(sender, "registerPayloads", "UpgradeTreeSyncSender.java");

        assertTrue(body.contains("event.registrar(UpgradeTreeSyncPayload.PROTOCOL_VERSION)"),
                "event.registrar(...) 的实参必须是 UpgradeTreeSyncPayload.PROTOCOL_VERSION。"
                        + "此前发送器自持一份 PAYLOAD_VERSION = \"1\"，而 payload 里的 "
                        + "PROTOCOL_VERSION 全项目零引用 —— 两份真相，改错那一份毫无效果");

        // 单一真相的机械保证：发送器里不许再出现自己的版本常量。
        assertFalse(sender.contains("PAYLOAD_VERSION"),
                "UpgradeTreeSyncSender 不得再定义自己的 PAYLOAD_VERSION —— "
                        + "两个「协议版本」常量里必然有一个是死代码");

        // 线格式在 costs 之后新增了 effects → 版本必须升号。
        //
        // ⚠ 这里断言的是「不低于 2」而不是「等于 2」：
        // 版本号会随线格式演进继续上涨（Phase 1 因引入 MULTIPLY_RAW 升到 3）。
        // 锁死具体值会让每次合理升号都被迫改测试，久而久之变成「测试挡路就改测试」。
        // 真正要守的是下面这条不变式：**不低于引入 effects 的那个版本**。
        String payload = readCode("upgrade/net/UpgradeTreeSyncPayload.java");
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("PROTOCOL_VERSION\\s*=\\s*\"(\\d+)\"").matcher(payload);
        assertTrue(m.find(),
                "UpgradeTreeSyncPayload 里必须有 PROTOCOL_VERSION = \"<数字>\" 常量");
        int version = Integer.parseInt(m.group(1));
        assertTrue(version >= 2,
                "PROTOCOL_VERSION 必须 >= 2：线格式在 costs 之后追加了 effects，"
                        + "不升号时旧客户端会把 effects 的字节当成下一个节点的 id 读，整包串位。"
                        + "实际版本 " + version);
    }
}
