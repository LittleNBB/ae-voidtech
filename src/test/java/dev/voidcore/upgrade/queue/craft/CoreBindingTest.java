package dev.voidcore.upgrade.queue.craft;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 守护 {@link CoreBinding} 的<b>身份判定</b>契约：绑定的「同一个核心」只由
 * <b>维度 + 坐标</b>决定，来源终端（terminal）不参与；而键的构造只有一处。
 *
 * <h2>为什么「跨维度同坐标不能算同一个核心」是这里最重要的一条</h2>
 * <p>{@code sameCore} 的调用点是 {@code CoreAccessService#record}：玩家打开另一个核心时，
 * 它决定「这条绑定是更新还是换了一个核心」。若只比坐标而漏比维度，
 * 主世界 {@code (10,64,-20)} 与下界 {@code (10,64,-20)} 就是同一个核心 ——
 * 于是玩家在下界打开核心后，主世界那条绑定的「未换核心」判断为真，
 * 诊断日志被吞掉；更糟的是任何按绑定回查核心的路径都可能打到<b>另一个维度</b>的方块上。
 * 坐标在 MC 里从来不是全维度唯一的，所以维度必须是身份的一部分。</p>
 *
 * <h2>为什么 terminal 信息被刻意排除在身份之外</h2>
 * <p>同一个核心可以从多个终端操作（多面、多台终端）。若把终端坐标也算进身份，
 * 「同一个核心、换了一台终端」会被判成「换了一个核心」，触发一次本不该发生的
 * 绑定更新 —— 而绑定更新正是命令权限校验的依据，多一次少一次都会让
 * 「刚刚那个核心」与「现在这个核心」错位。</p>
 *
 * <h2>为什么 {@code keyOf} 是静态方法而不是让调用方拼字符串</h2>
 * <p>键的构造只该有一处。任一处漏写维度（或换成别的格式），两个不同维度的
 * 同坐标核心就会在 map 里撞在一起 —— 那是一种只有跨维度时才会出现的、
 * 平时测不出来的错。</p>
 *
 * <p><b>零 Minecraft 依赖</b>：只碰 {@code java.util.UUID}、JUnit 与本 record。</p>
 */
class CoreBindingTest {

    /** 基准绑定：主世界 (10,64,-20) 的核心，来源是主世界 (12,64,-20) 的终端（朝向值 2）。 */
    private static CoreBinding sample() {
        return new CoreBinding("minecraft:overworld", 10, 64, -20,
                "minecraft:overworld", 12, 64, -20, 2, 1234L);
    }

    // =====================================================================================
    // 构造器校验
    // =====================================================================================

    @Nested
    @DisplayName("构造器：非法绑定在入口就被挡住")
    class ConstructorGuards {

        @Test
        @DisplayName("拒绝 null coreDim（NPE）")
        void rejectsNullCoreDim() {
            assertThrows(NullPointerException.class,
                    () -> new CoreBinding(null, 10, 64, -20,
                            "minecraft:overworld", 12, 64, -20, 0, 0L),
                    "维度是身份的一半。null 维度会让 sameCore 里的 equals 变成 NPE，"
                            + "或者在调用方补一个「空字符串兜底」之后让两个不同维度的核心撞键");
        }

        @Test
        @DisplayName("拒绝 null terminalDim（NPE）")
        void rejectsNullTerminalDim() {
            assertThrows(NullPointerException.class,
                    () -> new CoreBinding("minecraft:overworld", 10, 64, -20,
                            null, 12, 64, -20, 0, 0L),
                    "terminalDim 是命令执行时「终端还在那个维度吗」这一层校验的唯一依据；"
                            + "允许 null 就等于悄悄放弃这条校验");
        }

        @Test
        @DisplayName("terminalSide = -1 / 6 抛 IllegalArgumentException（越界即传错）")
        void rejectsOutOfRangeSide() {
            assertThrows(IllegalArgumentException.class,
                    () -> new CoreBinding("minecraft:overworld", 10, 64, -20,
                            "minecraft:overworld", 12, 64, -20, -1, 0L),
                    "Direction 的 3D data value 只有 0..5。-1 若被接受，"
                            + "后续把整数还原成方向时会被取模映射到另一个朝向，"
                            + "于是「那一面还连着这个核心吗」的校验查的是另一个面");
            assertThrows(IllegalArgumentException.class,
                    () -> new CoreBinding("minecraft:overworld", 10, 64, -20,
                            "minecraft:overworld", 12, 64, -20, 6, 0L),
                    "6 越界同理：一个错的朝向会让终端校验静默失效，"
                            + "而失效是看不出来的 —— 它只会表现为「命令偶尔能用偶尔不能用」");
        }

        @Test
        @DisplayName("terminalSide = 0 与 5 是合法边界（不抛）")
        void acceptsBoundarySides() {
            CoreBinding down = new CoreBinding("minecraft:overworld", 10, 64, -20,
                    "minecraft:overworld", 12, 64, -20, 0, 0L);
            CoreBinding east = new CoreBinding("minecraft:overworld", 10, 64, -20,
                    "minecraft:overworld", 12, 64, -20, 5, 0L);
            assertEquals(0, down.terminalSide(),
                    "0（DOWN）是 Direction 3D data value 的第一个合法值，必须被接受");
            assertEquals(5, east.terminalSide(),
                    "5 是上界。把边界写成 4 会让最后一个朝向的终端永远记不进绑定，"
                            + "而那种失败是静默的：只是「有些面的终端偶尔不生效」");
        }
    }

    // =====================================================================================
    // 坐标文本
    // =====================================================================================

    @Nested
    @DisplayName("坐标文本：供日志与命令输出，格式必须可复读")
    class PositionText {

        @Test
        @DisplayName("corePosText() 形如 \"10, 64, -20\"（含负坐标与空格分隔）")
        void corePosTextFormat() {
            assertEquals("10, 64, -20", sample().corePosText(),
                    "这条文本会直接进玩家看到的命令输出。格式一旦变成 \"[10,64,-20]\" 或漏掉负号，"
                            + "玩家按坐标去现场就找不到核心；空格分隔必须与 describe() 的括号格式配套");
        }

        @Test
        @DisplayName("terminalPosText() 与核心坐标分开取，不会串")
        void terminalPosTextFormat() {
            assertEquals("12, 64, -20", sample().terminalPosText(),
                    "终端坐标与核心坐标是两组独立的数。若两者共用同一份拼接，"
                            + "「终端校验失败」的报错就会把核心坐标念成终端坐标，玩家会去拆错方块");
        }
    }

    // =====================================================================================
    // sameCore
    // =====================================================================================

    @Nested
    @DisplayName("sameCore()：只按维度 + 坐标判身份")
    class SameCore {

        @Test
        @DisplayName("同维度同坐标 → true")
        void trueForSameDimensionAndPos() {
            CoreBinding a = sample();
            CoreBinding b = sample();
            assertTrue(a.sameCore(b), "同一份记录的重复构造必须判为同一核心，否则每次开窗都会记一条「换了核心」");
            assertTrue(a.sameCore(a), "自反性是后续所有比较的前提");
        }

        @Test
        @DisplayName("★ 不同维度、同坐标 → false（跨维度绝不能当同一核心）")
        void falseForDifferentDimension() {
            CoreBinding overworld = sample();
            CoreBinding nether = new CoreBinding("minecraft:the_nether", 10, 64, -20,
                    "minecraft:overworld", 12, 64, -20, 2, 1234L);

            assertFalse(overworld.sameCore(nether),
                    "坐标在 MC 里从来不是全维度唯一的：主世界 (10,64,-20) 与下界 (10,64,-20) "
                            + "是两个毫不相干的方块。若这里返回 true，按绑定回查核心就可能"
                            + "打到另一个维度的方块上，而且「换了一个核心」的更新会被静默吞掉");
            assertFalse(nether.sameCore(overworld), "判定必须对称，否则「谁先记的」会改变结论");
        }

        @Test
        @DisplayName("同维度不同坐标 → false（任一轴不同即不同核心）")
        void falseForDifferentPos() {
            CoreBinding base = sample();
            CoreBinding otherX = new CoreBinding("minecraft:overworld", 11, 64, -20,
                    "minecraft:overworld", 12, 64, -20, 2, 1234L);
            CoreBinding otherY = new CoreBinding("minecraft:overworld", 10, 65, -20,
                    "minecraft:overworld", 12, 64, -20, 2, 1234L);
            CoreBinding otherZ = new CoreBinding("minecraft:overworld", 10, 64, -21,
                    "minecraft:overworld", 12, 64, -20, 2, 1234L);

            assertFalse(base.sameCore(otherX), "X 不同就是另一个核心");
            assertFalse(base.sameCore(otherY),
                    "Y 只差 1 也必须判不同：核心是单个方块，上下相邻的两个核心是两个核心");
            assertFalse(base.sameCore(otherZ), "Z 不同同理");
        }

        @Test
        @DisplayName("null → false（不抛）")
        void falseForNull() {
            assertFalse(sample().sameCore(null),
                    "调用方拿到的「上一个绑定」在首次记录时就是 null。这里抛 NPE 会让"
                            + "玩家第一次打开核心界面就崩在日志路径上");
        }

        @Test
        @DisplayName("★ 忽略 terminal 信息：同一核心从不同终端操作仍是同一核心")
        void ignoresTerminalInfo() {
            CoreBinding fromSide2 = sample();
            // 同一核心，换一台终端：不同终端坐标、不同朝向、不同维度 id（理论上不该跨界，但
            // 这里刻意把它写成一个极端值，用来证明 terminal 那一组字段确实不参与判定）。
            CoreBinding fromAnotherTerminal = new CoreBinding(
                    "minecraft:overworld", 10, 64, -20,
                    "minecraft:the_nether", 99, 5, 77, 5, 9999L);

            assertTrue(fromSide2.sameCore(fromAnotherTerminal),
                    "一个核心可以从多个终端、多个面操作。把终端算进身份会让「同一个核心换台终端」"
                            + "被判成「换了一个核心」，触发一次本不该发生的绑定更新 —— "
                            + "而绑定正是命令权限校验的依据");
        }
    }

    // =====================================================================================
    // describe
    // =====================================================================================

    @Nested
    @DisplayName("describe()：一行里同时给出核心与终端，才追得了现场")
    class Describe {

        @Test
        @DisplayName("同时包含核心与终端信息（两边都能反查到具体方块）")
        void containsBothSides() {
            String text = sample().describe();

            assertTrue(text.contains("minecraft:overworld"),
                    "维度必须出现：没有它就分不清玩家是在主世界还是在下界操作");
            assertTrue(text.contains("10, 64, -20"),
                    "核心坐标必须出现：这是命令最终作用的那个方块");
            assertTrue(text.contains("12, 64, -20"),
                    "终端坐标必须出现：核心校验失败时，玩家要知道该拆/该查的是哪一台终端");
            assertTrue(text.contains("side=2"),
                    "朝向必须出现：同一台终端的不同面是不同的连接，"
                            + "只报坐标不带朝向无法复现「那一面还连着核心吗」的判定");
        }
    }

    // =====================================================================================
    // keyOf
    // =====================================================================================

    @Nested
    @DisplayName("keyOf()：键的构造只有一处")
    class KeyOf {

        @Test
        @DisplayName("同一 UUID 稳定得到同一个键")
        void stableForSamePlayer() {
            UUID playerId = UUID.fromString("0f8fad5b-d9cb-469f-a165-70867728950e");
            assertEquals(CoreBinding.keyOf(playerId), CoreBinding.keyOf(playerId),
                    "同一次会话里反复取键必须命中同一条绑定；不稳定的键会让"
                            + "「刚刚打开的核心」在命令执行时凭空消失");
            assertEquals(playerId.toString(), CoreBinding.keyOf(playerId),
                    "键就是 UUID 的字符串形式。改成别的编码后，旧格式的键会"
                            + "与新的并存而互不可见");
        }

        @Test
        @DisplayName("不同 UUID 得到不同键")
        void distinctForDifferentPlayers() {
            UUID a = UUID.fromString("0f8fad5b-d9cb-469f-a165-70867728950e");
            UUID b = UUID.fromString("0f8fad5b-d9cb-469f-a165-70867728950f");
            // 只差最后一位：这是最容易被「截断/取哈希前几位」一类实现撞掉的情形。
            assertNotEquals(CoreBinding.keyOf(a), CoreBinding.keyOf(b),
                    "两个玩家的绑定必须互不可见；撞键会让 A 的绑定被 B 读走，"
                            + "而 B 的命令就会作用到 A 的核心上");
        }

        @Test
        @DisplayName("null playerId 抛 NPE（不返回一个「空键」）")
        void rejectsNull() {
            assertThrows(NullPointerException.class,
                    () -> CoreBinding.keyOf(null),
                    "返回 \"null\" 这样的兜底键会让所有拿不到玩家的调用点挤进同一条绑定，"
                            + "把「没有会话」伪装成「有一个会话」。宁可在开发期炸出来");
        }
    }
}
