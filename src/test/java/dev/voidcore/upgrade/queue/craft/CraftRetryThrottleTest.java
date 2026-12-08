package dev.voidcore.upgrade.queue.craft;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 守护合成重试节流：{@link CraftRetryThrottle}。
 *
 * <h2>它守的是什么</h2>
 * <p>调度器每 20 tick 求值一次。一次真实提交失败（AE2 的 {@code NO_CPU_FOUND} /
 * {@code MISSING_INGREDIENT}，或计算结果是模拟/缺料）若不留痕迹，下一轮就会
 * <b>再算一遍完整配方树</b>：大整合包里单次几十毫秒，每 20 tick 一次就是
 * 常态化的后台负载，而玩家完全看不到原因。</p>
 *
 * <h2>这个文件钉住的四条性质</h2>
 * <ol>
 *   <li><b>指数退避</b>：40 → 80 → 160 → 320 → 600（封顶），不无限增长 ——
 *       封顶保证玩家手动补料后最迟 30 秒内会动起来；</li>
 *   <li><b>键隔离</b>：节点 A 的失败不该让节点 B 的另一件材料等着；</li>
 *   <li><b>成功即清零</b>：留着历史计数会让「昨天失败 5 次」影响今天的第一次重试；</li>
 *   <li><b>时间由调用方传入</b>：不读时钟，于是测试可以把时间「拨到未来」而不 sleep。</li>
 * </ol>
 *
 * <p><b>零 Minecraft 依赖</b>：只碰 {@code long} 与字符串。</p>
 */
class CraftRetryThrottleTest {

    private static final String NODE_A = "capbr_1";
    private static final String NODE_B = "capbr_2";
    private static final String IRON = "minecraft:iron_ingot";
    private static final String GOLD = "minecraft:gold_ingot";

    @Nested
    @DisplayName("冷却窗口")
    class CooldownWindow {

        @Test
        @DisplayName("从没失败过 → 不在冷却中，剩余 0")
        void neverFailedIsNotCooling() {
            CraftRetryThrottle throttle = new CraftRetryThrottle();

            assertFalse(throttle.isCoolingDown(NODE_A, IRON, 1000L),
                    "没有失败记录时不能拦着 —— 否则真实合成永远不会开始");
            assertEquals(0L, throttle.remainingCooldown(NODE_A, IRON, 1000L));
            assertEquals(0, throttle.failuresOf(NODE_A, IRON));
            assertEquals(0, throttle.size());
        }

        @Test
        @DisplayName("失败后进入冷却；到点即解除")
        void failureOpensAndClosesWindow() {
            CraftRetryThrottle throttle = new CraftRetryThrottle();
            long now = 1000L;

            int cooldown = throttle.recordFailure(NODE_A, IRON, now);

            assertEquals(CraftRetryThrottle.BASE_COOLDOWN_TICKS, cooldown,
                    "第一次失败的冷却必须是基础值（40 tick = 2 秒）");
            assertTrue(throttle.isCoolingDown(NODE_A, IRON, now),
                    "刚失败，必须在冷却中");
            assertTrue(throttle.isCoolingDown(NODE_A, IRON, now + cooldown - 1L),
                    "冷却结束前一 tick 仍然拦着");
            assertFalse(throttle.isCoolingDown(NODE_A, IRON, now + cooldown),
                    "★ 到点必须解除 —— 否则退避会变成永久封锁");
            assertEquals(0L, throttle.remainingCooldown(NODE_A, IRON, now + cooldown + 10L),
                    "过期之后剩余冷却归零（不能是负数）");
        }

        @Test
        @DisplayName("★ 指数退避：40 → 80 → 160 → 320 → 600（封顶），不无限增长")
        void backoffIsExponentialAndCapped() {
            assertEquals(40, CraftRetryThrottle.cooldownFor(1));
            assertEquals(80, CraftRetryThrottle.cooldownFor(2));
            assertEquals(160, CraftRetryThrottle.cooldownFor(3));
            assertEquals(320, CraftRetryThrottle.cooldownFor(4));
            assertEquals(600, CraftRetryThrottle.cooldownFor(5),
                    "第 5 次撞上 600 的上限（640 > 600）");

            // 封顶之后不再增长：这是「玩家手动补料后最迟 30 秒内会动起来」的保证。
            for (int failures = 5; failures <= 200; failures++) {
                assertEquals(CraftRetryThrottle.MAX_COOLDOWN_TICKS,
                        CraftRetryThrottle.cooldownFor(failures),
                        "第 " + failures + " 次失败仍必须封在 600 tick —— "
                                + "不封顶会让「等了 20 次」的项要等到天荒地老");
            }
        }

        @Test
        @DisplayName("连续失败会叠加退避，且 remainingCooldown 如实反映")
        void consecutiveFailuresEscalate() {
            CraftRetryThrottle throttle = new CraftRetryThrottle();
            long now = 1000L;

            throttle.recordFailure(NODE_A, IRON, now);
            assertEquals(1, throttle.failuresOf(NODE_A, IRON));

            int second = throttle.recordFailure(NODE_A, IRON, now);
            assertEquals(80, second, "第二次失败的冷却翻倍");
            assertEquals(2, throttle.failuresOf(NODE_A, IRON));
            assertEquals(80L, throttle.remainingCooldown(NODE_A, IRON, now),
                    "记录失败时冷却从现在开始算");
        }
    }

    @Nested
    @DisplayName("键隔离")
    class KeyIsolation {

        @Test
        @DisplayName("★ 不同物品 / 不同节点互不影响")
        void differentKeysAreIndependent() {
            CraftRetryThrottle throttle = new CraftRetryThrottle();
            long now = 1000L;

            throttle.recordFailure(NODE_A, IRON, now);

            assertTrue(throttle.isCoolingDown(NODE_A, IRON, now),
                    "前提：A 的铁锭在退避");
            assertFalse(throttle.isCoolingDown(NODE_A, GOLD, now),
                    "★ 同一节点的另一件材料不该被牵连：它的失败原因与铁锭无关");
            assertFalse(throttle.isCoolingDown(NODE_B, IRON, now),
                    "★ 另一节点的同一物品也不该被牵连：那是一条独立的意图");
            assertEquals(1, throttle.size(), "只有一条记录");
        }

        @Test
        @DisplayName("clearNode 只清该节点的全部记录")
        void clearNodeIsScoped() {
            CraftRetryThrottle throttle = new CraftRetryThrottle();
            long now = 1000L;

            throttle.recordFailure(NODE_A, IRON, now);
            throttle.recordFailure(NODE_A, GOLD, now);
            throttle.recordFailure(NODE_B, IRON, now);
            assertEquals(3, throttle.size());

            throttle.clearNode(NODE_A);

            assertEquals(1, throttle.size(), "A 的两条都被清掉，B 的保留");
            assertFalse(throttle.isCoolingDown(NODE_A, IRON, now));
            assertFalse(throttle.isCoolingDown(NODE_A, GOLD, now));
            assertTrue(throttle.isCoolingDown(NODE_B, IRON, now),
                    "别的节点不受影响 —— 否则「删掉一项」会让另一项提前重试");
        }
    }

    @Nested
    @DisplayName("成功即清零")
    class SuccessResets {

        @Test
        @DisplayName("★ 成功后计数与冷却都清掉（历史不该影响下一次）")
        void successClearsHistory() {
            CraftRetryThrottle throttle = new CraftRetryThrottle();
            long now = 1000L;

            throttle.recordFailure(NODE_A, IRON, now);
            throttle.recordFailure(NODE_A, IRON, now);
            throttle.recordFailure(NODE_A, IRON, now);
            assertEquals(3, throttle.failuresOf(NODE_A, IRON), "前提：累积了 3 次失败");

            throttle.recordSuccess(NODE_A, IRON);

            assertEquals(0, throttle.failuresOf(NODE_A, IRON),
                    "★ 成功必须清零：留着它会让「昨天失败 3 次」影响今天的第一次重试");
            assertFalse(throttle.isCoolingDown(NODE_A, IRON, now),
                    "成功之后不该还在冷却中");
            assertEquals(0, throttle.size(), "记录被移除");
        }

        @Test
        @DisplayName("成功只清自己那一条键")
        void successIsScopedToOneKey() {
            CraftRetryThrottle throttle = new CraftRetryThrottle();
            long now = 1000L;

            throttle.recordFailure(NODE_A, IRON, now);
            throttle.recordFailure(NODE_A, GOLD, now);

            throttle.recordSuccess(NODE_A, IRON);

            assertEquals(1, throttle.size(), "只清铁锭那一条");
            assertTrue(throttle.isCoolingDown(NODE_A, GOLD, now),
                    "金锭的退避必须保留 —— 顺手清掉会让它立刻多算一次");
        }

        @Test
        @DisplayName("计数清了之后重新失败从基础值开始（不是接着上次翻倍）")
        void failureAfterSuccessStartsFromBase() {
            CraftRetryThrottle throttle = new CraftRetryThrottle();
            long now = 1000L;

            throttle.recordFailure(NODE_A, IRON, now);
            throttle.recordFailure(NODE_A, IRON, now);
            throttle.recordSuccess(NODE_A, IRON);

            int cooldown = throttle.recordFailure(NODE_A, IRON, now);
            assertEquals(CraftRetryThrottle.BASE_COOLDOWN_TICKS, cooldown,
                    "★ 清零之后重新从 40 开始 —— 否则「成功过一次」的项会带着旧计数越等越久");
        }
    }

    @Nested
    @DisplayName("健壮性")
    class Robustness {

        @Test
        @DisplayName("null 参数不炸（退避是尽力而为的优化，不是正确性依赖）")
        void nullsAreTolerated() {
            CraftRetryThrottle throttle = new CraftRetryThrottle();

            assertFalse(throttle.isCoolingDown(null, IRON, 0L));
            assertFalse(throttle.isCoolingDown(NODE_A, null, 0L));
            assertEquals(0L, throttle.remainingCooldown(null, IRON, 0L));
            assertEquals(0, throttle.failuresOf(null, null));
            throttle.recordSuccess(null, null);   // 不该抛
            throttle.clearNode(null);             // 不该抛

            assertEquals(0, throttle.size());
        }

        @Test
        @DisplayName("clear() 清空全部（世界卸载 / 网格重建）")
        void clearAll() {
            CraftRetryThrottle throttle = new CraftRetryThrottle();
            throttle.recordFailure(NODE_A, IRON, 0L);
            throttle.recordFailure(NODE_B, GOLD, 0L);
            assertEquals(2, throttle.size());

            throttle.clear();

            assertEquals(0, throttle.size());
            assertFalse(throttle.isCoolingDown(NODE_A, IRON, 0L));
        }

        @Test
        @DisplayName("describe() 在空表与非空表上都能读（不抛、不返回 null）")
        void describeWorks() {
            CraftRetryThrottle throttle = new CraftRetryThrottle();
            assertEquals("无重试退避", throttle.describe(0L));

            throttle.recordFailure(NODE_A, IRON, 1000L);
            String text = throttle.describe(1000L);
            assertTrue(text.contains(NODE_A), "必须含节点 id：" + text);
            assertTrue(text.contains(IRON), "必须含物品 id：" + text);

            // 不传时刻时也要能读（诊断可能在拿不到 level 时被调用）
            assertTrue(throttle.describe(null).contains(IRON));
        }
    }
}
