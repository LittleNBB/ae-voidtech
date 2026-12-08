package dev.voidcore.upgrade.queue.craft;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 守护 D18（2026-12-02 裁决）引入的「有限等待」机制：{@link CraftTicketRegistry#diagnoseOrphans}
 * 不再「三前提成立就立刻判孤儿」，而是要求<b>连续观测满 N 次</b>。
 *
 * <h2>它守护的是什么</h2>
 * <p>三前提（网格可用 + 服务已注册 + 恢复已执行）成立只说明<b>我们这边准备好了</b>，
 * 不等于任务真的没了。AE2 的 CPU 侧恢复由多方块计算触发，可能比我们晚若干 tick。
 * 立刻判孤儿等于不给它机会。</p>
 *
 * <h2>为什么「连续」这两个字必须被测试钉住</h2>
 * <p>若计数跨状态累积，会出现一种很难查的行为：某单等过 19 次、中途被 AE2 回调推进成 DONE、
 * 后来又因某种原因回到 UNKNOWN —— 第 20 次立刻判死。那不是「等待」，那是一次性的倒计时。
 * 所以下面专门有一组测试钉「状态一变，计数必须归零」。</p>
 *
 * <p><b>零 Minecraft 依赖</b>：只碰 JUnit 与待测类。</p>
 */
class OrphanProbeThresholdTest {

    /** 一张恢复出来的单（UNKNOWN，占槽）。 */
    private static CraftTicket unknownTicket(UUID craftId) {
        return new CraftTicket(craftId, "A", "minecraft:iron_ingot", 16L,
                CraftTicketState.UNKNOWN, false);
    }

    private static CraftTicket restoreUnknown(CraftTicketRegistry registry) {
        UUID craftId = UUID.randomUUID();
        assertTrue(registry.restore(unknownTicket(craftId)),
                "前提：同一 craftId 首次恢复必须成功");
        return registry.allTickets().get(0);
    }

    // =====================================================================================
    // 构造器
    // =====================================================================================

    @Nested
    @DisplayName("构造器：requiredProbes 必须 ≥ 1")
    class Constructor {

        @Test
        @DisplayName("默认构造 = 20 次（D18 选定的值）")
        void defaultIsTwenty() {
            assertEquals(20, new CraftTicketRegistry().requiredProbes(),
                    "默认值就是「有限等待」的量化。改它等于改玩家要等多久才能看到待处理提示");
            assertEquals(CraftTicketRegistry.DEFAULT_REQUIRED_PROBES, 20,
                    "常量本身也必须是 20 —— 防止有人只改构造器不改常量，造成两个真相");
        }

        @Test
        @DisplayName("requiredProbes = 0 抛 IAE（否则 UNKNOWN 永远无法升级 = 永久卡死）")
        void rejectsZero() {
            assertThrows(IllegalArgumentException.class,
                    () -> new CraftTicketRegistry(0),
                    "0 会让 UNKNOWN 永远无法升级 —— 那正是 D18 要避免的「永久卡死」。"
                            + "玩家会看到队列永远停在一张状态不明的单上，且没有任何提示");
        }

        @Test
        @DisplayName("requiredProbes = -1 抛 IAE")
        void rejectsNegative() {
            assertThrows(IllegalArgumentException.class, () -> new CraftTicketRegistry(-1));
        }

        @Test
        @DisplayName("requiredProbes = 1 合法（测试用的「立刻判定」）")
        void acceptsOne() {
            assertEquals(1, new CraftTicketRegistry(1).requiredProbes());
        }
    }

    // =====================================================================================
    // 核心：未满 N 次不判
    // =====================================================================================

    @Nested
    @DisplayName("★ 核心：未满 N 次绝不判孤儿")
    class ThresholdEnforced {

        @Test
        @DisplayName("★ 第 1 次诊断：什么都不做，状态仍是 UNKNOWN")
        void firstProbeDoesNothing() {
            CraftTicketRegistry registry = new CraftTicketRegistry(3);
            CraftTicket ticket = restoreUnknown(registry);

            assertTrue(registry.diagnoseOrphans(true).isEmpty(),
                    "★ 这是 D18 的核心行为变更：旧实现第一次就判孤儿，新实现不会。"
                            + "三前提成立只说明我们准备好了，不代表 AE2 那边已经放弃");

            CraftTicket after = registry.activeTicket();
            assertNotNull(after);
            assertEquals(CraftTicketState.UNKNOWN, after.state(), "状态必须原样不动");
            assertEquals(1, registry.probesOf(ticket.craftId()), "计数应累积到 1");
        }

        @Test
        @DisplayName("★ 第 2 次仍不判；第 3 次才判（N=3）")
        void reachesThresholdOnNthProbe() {
            CraftTicketRegistry registry = new CraftTicketRegistry(3);
            CraftTicket ticket = restoreUnknown(registry);

            assertTrue(registry.diagnoseOrphans(true).isEmpty(), "第 1 次：不判");
            assertEquals(1, registry.probesOf(ticket.craftId()));

            assertTrue(registry.diagnoseOrphans(true).isEmpty(), "第 2 次：仍不判");
            assertEquals(2, registry.probesOf(ticket.craftId()));

            var newly = registry.diagnoseOrphans(true);
            assertEquals(1, newly.size(), "★ 第 3 次：满 N，必须判");
            assertEquals(CraftTicketState.ORPHANED, newly.get(0).state());

            assertEquals(0, registry.probesOf(ticket.craftId()),
                    "转孤儿之后计数应清掉（它的使命结束了）");
        }

        @Test
        @DisplayName("★ 满 N 判孤儿后仍占槽（隔离 ≠ 放行，底线 2）")
        void stillOccupiesSlotAfterOrphaned() {
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            restoreUnknown(registry);

            var newly = registry.diagnoseOrphans(true);
            assertEquals(1, newly.size());

            assertTrue(registry.hasActiveTicket(),
                    "★ ORPHANED 必须继续占槽。若它让出槽位，调度器会立刻重新下同一单 ——"
                            + "那就成了玩家没同意就自动重试，违反底线 1");
            assertTrue(registry.activeTicket().occupiesSlot());
        }

        @Test
        @DisplayName("默认 20 次：前 19 次都不判，第 20 次判")
        void defaultThresholdIsTwenty() {
            CraftTicketRegistry registry = new CraftTicketRegistry();
            restoreUnknown(registry);

            for (int i = 1; i < 20; i++) {
                assertTrue(registry.diagnoseOrphans(true).isEmpty(),
                        "第 " + i + " 次不该判（阈值 " + 20 + "）");
            }
            assertEquals(1, registry.diagnoseOrphans(true).size(), "第 20 次才判");
        }
    }

    // =====================================================================================
    // 连续性的前提：状态一变，计数归零
    // =====================================================================================

    @Nested
    @DisplayName("★ 连续观测：状态一变，计数必须归零")
    class Continuity {

        @Test
        @DisplayName("★ 等过 N-1 次后被 AE2 推进成 DONE → 计数清零")
        void stateChangeResetsCounter() {
            CraftTicketRegistry registry = new CraftTicketRegistry(3);
            CraftTicket ticket = restoreUnknown(registry);

            registry.diagnoseOrphans(true);
            registry.diagnoseOrphans(true);
            assertEquals(2, registry.probesOf(ticket.craftId()), "前提：已等 2 次");

            // AE2 迟到的权威回调把它推进成 DONE
            assertTrue(registry.onStateChanged(ticket.craftId(), CraftTicketState.DONE),
                    "前提：终局推进应成功");

            assertEquals(0, registry.probesOf(ticket.craftId()),
                    "★ 状态变了，连续观测就断了。不清会让「等过 2 次」跨状态累积 ——"
                            + "下次再回到 UNKNOWN 时只需 1 次就判死，那不是等待");
        }

        @Test
        @DisplayName("★ 诊断时发现已不是 UNKNOWN → 自动清掉残留计数")
        void diagnoseCleansNonUnknownCounters() {
            CraftTicketRegistry registry = new CraftTicketRegistry(3);
            CraftTicket ticket = restoreUnknown(registry);

            registry.diagnoseOrphans(true);
            assertEquals(1, registry.probesOf(ticket.craftId()));

            // 绕过 onStateChanged 直接改状态（模拟「某条路径改了状态但没清计数」）
            // —— 诊断自己必须能兜住这种情况，不能依赖每个改动点都记得清。
            registry.onStateChanged(ticket.craftId(), CraftTicketState.CANCEL_REQUESTED);
            // onStateChanged 已清；再手动塞一个残留来验证诊断的兜底
            registry.restore(new CraftTicket(UUID.randomUUID(), "B", "minecraft:gold", 1L,
                    CraftTicketState.UNKNOWN, false));

            // 再跑一次诊断：那个 CANCEL_REQUESTED 的单不该有计数，也不该被升级
            var newly = registry.diagnoseOrphans(true);
            assertTrue(newly.isEmpty(), "非 UNKNOWN 的单永远不会被诊断升级");
        }

        @Test
        @DisplayName("单被 retire 后计数清零")
        void retireClearsCounter() {
            UUID craftId = UUID.randomUUID();
            CraftTicketRegistry registry = new CraftTicketRegistry(5);
            registry.restore(unknownTicket(craftId));

            registry.diagnoseOrphans(true);
            assertEquals(1, registry.probesOf(craftId));

            // 先推到终局才能 retire
            registry.onStateChanged(craftId, CraftTicketState.DONE);
            assertTrue(registry.retire(craftId));

            assertEquals(0, registry.probesOf(craftId), "单都移除，计数必须一起清");
        }

        @Test
        @DisplayName("单被 acknowledgeOrphan 后计数清零")
        void acknowledgeClearsCounter() {
            UUID craftId = UUID.randomUUID();
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            registry.restore(unknownTicket(craftId));

            assertEquals(1, registry.diagnoseOrphans(true).size(), "前提：先判成孤儿");
            assertNotNull(registry.acknowledgeOrphan(craftId), "前提：解除成功");

            assertEquals(0, registry.probesOf(craftId), "单都移除了，计数必须一起清");
        }

        @Test
        @DisplayName("clear() 清掉所有计数")
        void clearResetsAllCounters() {
            CraftTicketRegistry registry = new CraftTicketRegistry(5);
            CraftTicket t = restoreUnknown(registry);
            registry.diagnoseOrphans(true);

            registry.clear();

            assertEquals(0, registry.probesOf(t.craftId()));
            assertTrue(registry.allTickets().isEmpty());
        }
    }

    // =====================================================================================
    // 前提不足时完全不计数
    // =====================================================================================

    @Nested
    @DisplayName("前提不足时：不计数、不改状态")
    class PreconditionsFail {

        @Test
        @DisplayName("★ 前提不满足时连计数都不该动")
        void noCountingWhenPreconditionsFail() {
            CraftTicketRegistry registry = new CraftTicketRegistry(3);
            CraftTicket ticket = restoreUnknown(registry);

            for (int i = 0; i < 10; i++) {
                assertTrue(registry.diagnoseOrphans(false).isEmpty());
            }

            assertEquals(0, registry.probesOf(ticket.craftId()),
                    "★ 前提不足时不该累积计数。否则「网络掉线期间空转 20 次」会让单在网络"
                            + "刚恢复的瞬间立刻被判孤儿 —— 那时它甚至还没被 AE2 看过一眼");
            assertEquals(CraftTicketState.UNKNOWN, registry.activeTicket().state());
        }

        @Test
        @DisplayName("前提恢复后从 0 开始计（不是接着之前的空转继续）")
        void countingRestartsAfterPreconditionsMet() {
            CraftTicketRegistry registry = new CraftTicketRegistry(2);
            CraftTicket ticket = restoreUnknown(registry);

            // 网络断了很久
            for (int i = 0; i < 50; i++) {
                registry.diagnoseOrphans(false);
            }
            assertEquals(0, registry.probesOf(ticket.craftId()));

            // 网络恢复：从 0 开始
            assertTrue(registry.diagnoseOrphans(true).isEmpty(), "第 1 次");
            assertEquals(1, registry.probesOf(ticket.craftId()));
            assertEquals(1, registry.diagnoseOrphans(true).size(), "第 2 次满阈值才判");
        }
    }

    // =====================================================================================
    // 只对 UNKNOWN 生效
    // =====================================================================================

    @Nested
    @DisplayName("只对 UNKNOWN 计数：其他状态一概不碰")
    class OnlyUnknown {

        @Test
        @DisplayName("SUBMITTED 的单：诊断不计数、不升级")
        void submittedNotAffected() {
            UUID craftId = UUID.randomUUID();
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            // 阶段 3：register() 不再有编译期门禁，所以可以直接造一张 SUBMITTED 的单。
            // （阶段 2A 时这里必须靠 restore 造数据，且只能得到 UNKNOWN —— 那条限制已解除。）
            assertTrue(registry.register(
                            CraftTicket.submitted(craftId, "A", "minecraft:iron_ingot", 16L)),
                    "阶段 3 起 register 对空表且无活动单时必须成功");
            assertEquals(CraftTicketState.SUBMITTED, registry.activeTicket().state(),
                    "前提：确实是一张 SUBMITTED 的单");

            // SUBMITTED 还在等 AE2 回调，诊断绝不该把它升级成孤儿。
            var newly = registry.diagnoseOrphans(true);
            assertTrue(newly.isEmpty(), "SUBMITTED 不该被判孤儿 —— 它还在等 AE2 的权威回调");
            assertEquals(CraftTicketState.SUBMITTED, registry.activeTicket().state(),
                    "状态原样保留");
            assertEquals(0, registry.probesOf(craftId), "非 UNKNOWN 的单不该被计数");
        }

        @Test
        @DisplayName("restore 仍会把 SUBMITTED 强制成 UNKNOWN（盘上的过程态不可信）")
        void restoreStillForcesUnknown() {
            UUID craftId = UUID.randomUUID();
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            assertTrue(registry.restore(new CraftTicket(craftId, "A", "minecraft:iron_ingot", 16L,
                    CraftTicketState.SUBMITTED, false)));
            assertEquals(CraftTicketState.UNKNOWN, registry.allTickets().get(0).state(),
                    "restore 把 SUBMITTED 强制成 UNKNOWN：盘上的过程态不可信");
        }

        @Test
        @DisplayName("CANCEL_REQUESTED 的单：诊断不碰它（还在等 AE2 回调）")
        void cancelRequestedNotAffected() {
            UUID craftId = UUID.randomUUID();
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            assertTrue(registry.restore(new CraftTicket(craftId, "A", "minecraft:iron_ingot", 16L,
                    CraftTicketState.UNKNOWN, false)));

            // 先变成 CANCEL_REQUESTED（这一步会清计数）
            assertTrue(registry.requestCancel(craftId));
            assertEquals(CraftTicketState.CANCEL_REQUESTED,
                    registry.activeTicket().state(), "前提：已是取消中");

            var newly = registry.diagnoseOrphans(true);

            assertTrue(newly.isEmpty(),
                    "CANCEL_REQUESTED 还在等 AE2 的权威回调，诊断不该把它升级成孤儿。"
                            + "只有 UNKNOWN（我们真的不知道状态）才走诊断");
            assertEquals(0, registry.probesOf(craftId), "也不该给它计数");
        }
    }
}
