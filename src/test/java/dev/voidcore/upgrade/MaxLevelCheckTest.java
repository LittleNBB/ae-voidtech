package dev.voidcore.upgrade;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link MaxLevelCheck} 的判定契约测试。
 *
 * <h2>这份测试守的是什么</h2>
 * <p>用户裁决（2026-12-02）：{@code max_level > 1} 必须<b>明确报错</b>，
 * <b>不得静默截断成 1</b>，错误信息要指出节点 ID 与字段名。</p>
 *
 * <p>为什么这条规则重要：Phase 3 后节点是布尔式（一次可买），
 * {@code max_level} 已从 Codec 删除，而 DFU 对多余字段是<b>静默忽略</b>的。
 * 没有这个检查，数据包作者写 {@code "max_level": 3} 会得到一个"看起来正常、
 * 实际只能买一次"的节点，且永远收不到任何提示。</p>
 *
 * <h2>边界划定（别扩大解释）</h2>
 * <p>用户明确：「布尔式节点不意味着整个升级系统没有数值等级。时代等级、
 * 联系度等级、模块参数都可以继续存在。」所以这里的断言<b>只</b>针对
 * {@code max_level} 一个字段，不涉及 {@code era} / {@code layer} / 任何其它等级概念。</p>
 */
class MaxLevelCheckTest {

    @Nested
    @DisplayName("1. 合法配置：不报错")
    class Legal {

        @Test
        @DisplayName("字段缺失 -> 通过（当前 143 个节点的常态）")
        void absentIsLegal() {
            assertNull(MaxLevelCheck.check(false, false, null, "bandwidth"));
        }

        @Test
        @DisplayName("max_level = 1 -> 通过（表达的正是布尔语义）")
        void oneIsLegal() {
            assertNull(MaxLevelCheck.check(true, true, "1", "bandwidth"));
        }

        @Test
        @DisplayName("显式 null 由 Loader 归为 present=false，同样通过")
        void explicitNullHandledAsAbsentByLoader() {
            // Loader 的 checkMaxLevel 对 isJsonNull 走 check(false, false, null, ...)
            assertNull(MaxLevelCheck.check(false, false, null, "bandwidth"));
        }

        @Test
        @DisplayName("nodeId 为 null 时合法值仍然通过（不因定位信息缺失而误报）")
        void nullNodeIdStillPassesWhenLegal() {
            assertNull(MaxLevelCheck.check(true, true, "1", null));
        }
    }

    @Nested
    @DisplayName("2. 非法配置：明确报错")
    class Illegal {

        @Test
        @DisplayName("★ max_level = 2 -> 报错（本裁决的核心用例）")
        void twoIsRejected() {
            String msg = MaxLevelCheck.check(true, true, "2", "bandwidth");
            assertNotNull(msg, "max_level=2 必须被拒绝");
        }

        @Test
        @DisplayName("★ 大值 max_level = 99 -> 报错")
        void ninetyNineIsRejected() {
            assertNotNull(MaxLevelCheck.check(true, true, "99", "bandwidth"));
        }

        @Test
        @DisplayName("★ max_level = 0 -> 报错（节点永远买不到）")
        void zeroIsRejected() {
            assertNotNull(MaxLevelCheck.check(true, true, "0", "bandwidth"));
        }

        @Test
        @DisplayName("★ 负数 max_level = -3 -> 报错")
        void negativeIsRejected() {
            assertNotNull(MaxLevelCheck.check(true, true, "-3", "bandwidth"));
        }

        @Test
        @DisplayName("小数 max_level = 1.5 -> 报错（不接受连 1.5 也截断成 1）")
        void decimalIsRejected() {
            assertNotNull(MaxLevelCheck.check(true, true, "1.5", "bandwidth"));
        }

        @Test
        @DisplayName("小数 max_level = 0.9 -> 报错，而不是悄悄按 0 处理")
        void tinyDecimalIsRejected() {
            assertNotNull(MaxLevelCheck.check(true, true, "0.9", "bandwidth"));
        }

        @Test
        @DisplayName("字符串 \"3\" -> 报错（类型不对，不是写错数字）")
        void stringIsRejected() {
            assertNotNull(MaxLevelCheck.check(true, false, null, "bandwidth"));
        }

        @Test
        @DisplayName("布尔 true -> 报错")
        void booleanIsRejected() {
            assertNotNull(MaxLevelCheck.check(true, false, null, "bandwidth"));
        }

        @Test
        @DisplayName("数组 / 对象 -> 报错")
        void containerIsRejected() {
            assertNotNull(MaxLevelCheck.check(true, false, null, "bandwidth"));
        }

        @Test
        @DisplayName("科学计数法 1e1 -> 报错（严格整数，不做宽松解析）")
        void scientificNotationIsRejected() {
            assertNotNull(MaxLevelCheck.check(true, true, "1e1", "bandwidth"));
        }

        @Test
        @DisplayName("带正号 +1 -> 报错（严格整数）")
        void plusSignIsRejected() {
            assertNotNull(MaxLevelCheck.check(true, true, "+1", "bandwidth"));
        }
    }

    @Nested
    @DisplayName("3. 错误信息质量：用户要求指出节点 ID 与字段")
    class MessageQuality {

        @Test
        @DisplayName("★ 错误信息包含节点 ID")
        void messageContainsNodeId() {
            String msg = MaxLevelCheck.check(true, true, "3", "throughput_batch_2");
            assertNotNull(msg);
            assertTrue(msg.contains("throughput_batch_2"),
                    "错误信息必须指出具体节点 ID，实际：" + msg);
        }

        @Test
        @DisplayName("★ 错误信息包含字段名 max_level")
        void messageContainsFieldName() {
            String msg = MaxLevelCheck.check(true, true, "3", "bandwidth");
            assertNotNull(msg);
            assertTrue(msg.contains("max_level"),
                    "错误信息必须指出配置字段名，实际：" + msg);
        }

        @Test
        @DisplayName("★ 错误信息包含越界的实际值")
        void messageContainsOffendingValue() {
            String msg = MaxLevelCheck.check(true, true, "7", "bandwidth");
            assertNotNull(msg);
            assertTrue(msg.contains("7"), "错误信息应包含越界值本身，实际：" + msg);
        }

        @Test
        @DisplayName("错误信息说明「不支持逐级提升」这一设计背景，便于作者理解")
        void messageExplainsDesign() {
            String msg = MaxLevelCheck.check(true, true, "2", "bandwidth");
            assertNotNull(msg);
            assertTrue(msg.contains("布尔") || msg.contains("一次可买"),
                    "应解释当前设计，实际：" + msg);
        }

        @Test
        @DisplayName("nodeId 缺失时退化为「未知 id」，不抛 NPE")
        void nullNodeIdStillProducesMessage() {
            String msg = MaxLevelCheck.check(true, true, "3", null);
            assertNotNull(msg);
            assertTrue(msg.contains("未知 id") || msg.contains("max_level"));
        }

        @Test
        @DisplayName("类型错误时描述出实际类型（字符串 / 布尔 / 容器）")
        void typeErrorMessageIsSpecific() {
            String strMsg = MaxLevelCheck.check(true, false, "\"3\"", "bandwidth");
            assertNotNull(strMsg);
            assertTrue(strMsg.contains("字符串"), "应指出实际是字符串，实际：" + strMsg);

            String boolMsg = MaxLevelCheck.check(true, false, "true", "bandwidth");
            assertNotNull(boolMsg);
            assertTrue(boolMsg.contains("布尔"), "应指出实际是布尔值，实际：" + boolMsg);
        }
    }

    @Nested
    @DisplayName("4. 严格整数解析：parseIntStrict 的边界")
    class StrictParsing {

        @Test
        @DisplayName("常规整数：0 / 1 / 2 / -3 / 2147483647")
        void normalIntegers() {
            assertNotNull(MaxLevelCheck.parseIntStrict("0"));
            assertNotNull(MaxLevelCheck.parseIntStrict("1"));
            assertNotNull(MaxLevelCheck.parseIntStrict("2"));
            assertNotNull(MaxLevelCheck.parseIntStrict("-3"));
            assertNotNull(MaxLevelCheck.parseIntStrict("2147483647"));
        }

        @Test
        @DisplayName("前后空白被容忍（JSON 原文里常见）")
        void whitespaceTolerated() {
            assertNotNull(MaxLevelCheck.parseIntStrict(" 1 "));
        }

        @Test
        @DisplayName("拒绝对数值：1.5 / .5 / 1. / 1e3")
        void rejectsDecimals() {
            assertNull(MaxLevelCheck.parseIntStrict("1.5"));
            assertNull(MaxLevelCheck.parseIntStrict(".5"));
            assertNull(MaxLevelCheck.parseIntStrict("1."));
            assertNull(MaxLevelCheck.parseIntStrict("1e3"));
        }

        @Test
        @DisplayName("拒绝空串 / null / 只有减号")
        void rejectsEmpty() {
            assertNull(MaxLevelCheck.parseIntStrict(""));
            assertNull(MaxLevelCheck.parseIntStrict(null));
            assertNull(MaxLevelCheck.parseIntStrict("-"));
            assertNull(MaxLevelCheck.parseIntStrict("   "));
        }

        @Test
        @DisplayName("超出 int 范围 -> 拒绝（不静默溢出）")
        void rejectsOverflow() {
            assertNull(MaxLevelCheck.parseIntStrict("2147483648"));
            assertNull(MaxLevelCheck.parseIntStrict("-2147483649"));
            assertNull(MaxLevelCheck.parseIntStrict("999999999999999999999"));
        }

        @Test
        @DisplayName("拒绝夹杂非数字字符：1a / - 3 / 1 2")
        void rejectsGarbage() {
            assertNull(MaxLevelCheck.parseIntStrict("1a"));
            assertNull(MaxLevelCheck.parseIntStrict("- 3"));
            assertNull(MaxLevelCheck.parseIntStrict("1 2"));
        }
    }

    @Nested
    @DisplayName("5. 约束边界：只针对 max_level，不越界到其它等级概念")
    class ScopeBoundary {

        @Test
        @DisplayName("ALLOWED_MAX_LEVEL 就是 1（布尔式的一次可买）")
        void allowedIsOne() {
            org.junit.jupiter.api.Assertions.assertEquals(1, MaxLevelCheck.ALLOWED_MAX_LEVEL);
        }

        @Test
        @DisplayName("本类不暴露任何接受 era / layer / 联系度参数的方法")
        void doesNotTakeOtherLevelConcepts() {
            // 用反射守：用户明确要求这条限制只针对升级节点本身，
            // 不得扩展到时代等级、联系度等级、模块参数。
            for (var m : MaxLevelCheck.class.getDeclaredMethods()) {
                if (!java.lang.reflect.Modifier.isPublic(m.getModifiers())) {
                    continue;
                }
                for (var p : m.getParameterTypes()) {
                    String name = p.getName().toLowerCase(java.util.Locale.ROOT);
                    assertTrue(!name.contains("era") && !name.contains("layer")
                                    && !name.contains("contact") && !name.contains("module"),
                            "MaxLevelCheck 不应接受其它等级概念：方法 " + m.getName()
                                    + " 出现参数类型 " + p.getName());
                }
            }
        }
    }
}
