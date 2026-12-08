package dev.voidcore.upgrade.queue.craft;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 守护 {@link CraftTicketRegistry} 的<b>生命周期</b>契约：幂等、终局不可回头、
 * 两段式取消、只在终局允许移除。
 *
 * <h2>为什么造数据从 {@code restore()} 起步</h2>
 * <p>{@code restore()} 把状态重置成 {@link CraftTicketState#UNKNOWN}，
 * 正好是真实重载后的起点；需要一张「在跑且未请求取消」的单时，再走一次
 * {@code onStateChanged(id, SUBMITTED)} 把它从 UNKNOWN 推进上去。
 * 这样每条用例走的都是生产路径，而不是手工构造一个生产里不会出现的状态。</p>
 *
 * <p>（阶段 2A 时这里还要解释「{@code register()} 被门禁拦死」；阶段 3 删掉那道
 * 常量之后限制已解除，但用 restore 起步仍是更贴近真实生命周期的造数据方式。）</p>
 *
 * <h2>本类钉住的三条铁律</h2>
 * <ol>
 *   <li><b>重复通知幂等</b>：AE2 取消路径上 {@code jobStateChange} 会送达两次，
 *       而 {@code CraftingLinkNexus#req} 未被清空；重复到达不得改变任何东西。</li>
 *   <li><b>终局不可回头</b>：已 DONE 的单收到 CANCELED 必须拒绝，
 *       否则它的材料账会被再算一遍（多退或少扣）。</li>
 *   <li><b>取消是两段式</b>：{@code requestCancel} 之后仍占槽，
 *       直到 AE2 给出权威终局。发出 cancel() 不等于取消已完成。</li>
 * </ol>
 *
 * <p><b>零 Minecraft 依赖</b>：只碰 {@code java.util.*}、JUnit 与三个待测类。</p>
 */
class CraftTicketRegistryLifecycleTest {

    /** 落盘单：已提交、未请求取消。恢复后是 UNKNOWN + 不占槽。 */
    private static CraftTicket persistedRunning(UUID craftId) {
        return CraftTicket.submitted(craftId, "A", "minecraft:iron_ingot", 16L);
    }

    /**
     * 造一张「在跑且未请求取消」的单。
     *
     * <p>restore → UNKNOWN（不占槽），再 onStateChanged(SUBMITTED) → 占槽且
     * {@code cancelRequested == false}。这是能测 {@code requestCancel} 推进的唯一形态：
     * 用 {@code cancelRequested = true} 的落盘单恢复出来的记录，会被
     * {@code requestCancel} 当成「已请求过」而提前返回 false。</p>
     */
    private static UUID restoreRunning(CraftTicketRegistry registry) {
        UUID craftId = UUID.randomUUID();
        registry.restore(persistedRunning(craftId));
        assertTrue(registry.onStateChanged(craftId, CraftTicketState.SUBMITTED),
                "前提：UNKNOWN → SUBMITTED 必须是一次真实推进");
        return craftId;
    }

    // =====================================================================================
    // activeTicket
    // =====================================================================================

    @Nested
    @DisplayName("activeTicket()：返回占槽的那一张，没有则为 null")
    class ActiveTicketLookup {

        @Test
        @DisplayName("空表 → null")
        void nullWhenEmpty() {
            assertNull(new CraftTicketRegistry().activeTicket(),
                    "空表没有活动单；返回一张假单会让调用方以为可以改它的状态");
        }

        @Test
        @DisplayName("有活动单 → 返回它；只有终局单 → null")
        void returnsOccupyingTicket() {
            CraftTicketRegistry registry = new CraftTicketRegistry();
            UUID craftId = restoreRunning(registry);

            CraftTicket active = registry.activeTicket();
            assertNotNull(active, "刚推进到 SUBMITTED，必须能查到");
            assertEquals(craftId, active.craftId(), "返回的必须是这一张");

            // 推进到终局后，槽位应当让出来。
            registry.onStateChanged(craftId, CraftTicketState.DONE);
            assertNull(registry.activeTicket(),
                    "终局单不占槽，不该再被当成活动单返回 —— 否则调度器会对一张已结束的单发 cancel");
        }
    }

    // =====================================================================================
    // onStateChanged
    // =====================================================================================

    @Nested
    @DisplayName("onStateChanged()：幂等，且终局不可回头")
    class StateChanges {

        @Test
        @DisplayName("未知 craftId → false 且不凭空造单")
        void unknownCraftIdIsIgnored() {
            CraftTicketRegistry registry = new CraftTicketRegistry();
            assertFalse(registry.onStateChanged(UUID.randomUUID(), CraftTicketState.DONE),
                    "陌生通知（别人手动合成的单、另一个核心的队列）必须静默忽略");
            assertTrue(registry.allTickets().isEmpty(),
                    "绝不能因为收到一条陌生通知就造出一张单 —— 那会凭空占掉活动槽");
        }

        @Test
        @DisplayName("正常推进：UNKNOWN → DONE 返回 true")
        void advancesFromUnknown() {
            CraftTicketRegistry registry = new CraftTicketRegistry();
            UUID craftId = UUID.randomUUID();
            registry.restore(persistedRunning(craftId));

            assertTrue(registry.onStateChanged(craftId, CraftTicketState.DONE),
                    "UNKNOWN 是非终局，收到权威结论必须推进");
            assertEquals(CraftTicketState.DONE, registry.allTickets().get(0).state());
        }

        @Test
        @DisplayName("幂等：同 craftId 连续两次 DONE，第二次返回 false")
        void duplicateDoneIsIdempotent() {
            CraftTicketRegistry registry = new CraftTicketRegistry();
            UUID craftId = UUID.randomUUID();
            registry.restore(persistedRunning(craftId));

            assertTrue(registry.onStateChanged(craftId, CraftTicketState.DONE), "第一次推进");
            assertFalse(registry.onStateChanged(craftId, CraftTicketState.DONE),
                    "取消路径上 jobStateChange 会送达两次（nexus 的 req 未被清空），"
                            + "第二次必须无副作用");
            assertEquals(CraftTicketState.DONE, registry.allTickets().get(0).state());
            assertTrue(registry.selfCheck().isEmpty(), "重复通知之后内部仍须自洽");
        }

        @Test
        @DisplayName("终局不可回头：DONE 之后收到 CANCELED → false 且状态仍是 DONE")
        void doneCannotBecomeCanceled() {
            CraftTicketRegistry registry = new CraftTicketRegistry();
            UUID craftId = UUID.randomUUID();
            registry.restore(persistedRunning(craftId));
            registry.onStateChanged(craftId, CraftTicketState.DONE);

            assertFalse(registry.onStateChanged(craftId, CraftTicketState.CANCELED),
                    "让已完成的一单被改写成取消，它的材料账会被再算一遍（多退一笔料）");
            assertEquals(CraftTicketState.DONE, registry.allTickets().get(0).state(),
                    "状态必须原样停在 DONE");
        }

        @Test
        @DisplayName("终局不可回头：CANCELED 之后收到 DONE → false 且状态仍是 CANCELED")
        void canceledCannotBecomeDone() {
            CraftTicketRegistry registry = new CraftTicketRegistry();
            UUID craftId = UUID.randomUUID();
            registry.restore(persistedRunning(craftId));
            registry.onStateChanged(craftId, CraftTicketState.CANCELED);

            assertFalse(registry.onStateChanged(craftId, CraftTicketState.DONE),
                    "反向同样不许：否则「已取消、材料已退」的一单会被算成产物到手");
            assertEquals(CraftTicketState.CANCELED, registry.allTickets().get(0).state());
        }
    }

    // =====================================================================================
    // requestCancel
    // =====================================================================================

    @Nested
    @DisplayName("requestCancel()：两段式取消，请求后仍占槽")
    class CancelRequests {

        @Test
        @DisplayName("requestCancel(null) 取消当前活动单")
        void nullCancelsActive() {
            CraftTicketRegistry registry = new CraftTicketRegistry();
            UUID craftId = restoreRunning(registry);

            assertTrue(registry.requestCancel(null),
                    "null = 「取消当前活动单」，这是 queue remove 的语义");
            CraftTicket ticket = registry.allTickets().get(0);
            assertEquals(CraftTicketState.CANCEL_REQUESTED, ticket.state());
            assertTrue(ticket.cancelRequested(), "取消标记必须同时落下");
            assertEquals(craftId, ticket.craftId(), "取消不改变身份");
        }

        @Test
        @DisplayName("无活动单时 requestCancel(null) → false")
        void nullWithoutActiveIsFalse() {
            CraftTicketRegistry registry = new CraftTicketRegistry();
            assertFalse(registry.requestCancel(null),
                    "没有活动单时请求取消是无意义的；返回 true 会让调用方以为取消生效了");
        }

        @Test
        @DisplayName("requestCancel(craftId) 推进到 CANCEL_REQUESTED；再次调用返回 false")
        void explicitIdIsIdempotent() {
            CraftTicketRegistry registry = new CraftTicketRegistry();
            UUID craftId = restoreRunning(registry);

            assertTrue(registry.requestCancel(craftId), "第一次请求取消应生效");
            assertFalse(registry.requestCancel(craftId),
                    "已请求过就返回 false：重复请求会向 AE2 多发一次 link.cancel()");
            assertEquals(CraftTicketState.CANCEL_REQUESTED,
                    registry.allTickets().get(0).state(), "状态不被第二次调用扰动");
        }

        @Test
        @DisplayName("已终局的单 requestCancel → false")
        void terminalCannotBeCanceled() {
            CraftTicketRegistry registry = new CraftTicketRegistry();
            UUID craftId = UUID.randomUUID();
            registry.restore(persistedRunning(craftId));
            registry.onStateChanged(craftId, CraftTicketState.DONE);

            assertFalse(registry.requestCancel(craftId),
                    "对已完成的单再发 cancel 只会让 AE2 侧多一条无意义的取消通知");
        }

        @Test
        @DisplayName("requestCancel 之后仍占用活动槽（hasActiveTicket 仍为 true）")
        void stillOccupiesSlotAfterCancelRequest() {
            CraftTicketRegistry registry = new CraftTicketRegistry();
            UUID craftId = restoreRunning(registry);
            registry.requestCancel(craftId);

            assertTrue(registry.hasActiveTicket(),
                    "这条是两段式取消的核心：发出 cancel() 不等于取消已完成，"
                            + "材料还在 CPU 里没 dump 回网，此刻放行新单就是两条账改同一份库存");
            assertNotNull(registry.activeTicket(), "仍应能查到这张「取消中」的单");
        }

        @Test
        @DisplayName("取消请求落盘后再恢复：UNKNOWN + cancelRequested 仍占槽")
        void cancelRequestSurvivesRestore() {
            CraftTicketRegistry registry = new CraftTicketRegistry();
            UUID craftId = UUID.randomUUID();
            registry.restore(new CraftTicket(craftId, "A", "minecraft:iron_ingot", 16L,
                    CraftTicketState.CANCEL_REQUESTED, true));

            CraftTicket restored = registry.allTickets().get(0);
            assertEquals(CraftTicketState.UNKNOWN, restored.state(), "状态被重置成不可信");
            assertTrue(registry.hasActiveTicket(),
                    "但「玩家点了取消还没等到结果」让槽必须继续被占着");
        }
    }

    // =====================================================================================
    // retire
    // =====================================================================================

    @Nested
    @DisplayName("retire()：只在终局允许移除")
    class Retirement {

        @Test
        @DisplayName("非终局（SUBMITTED）→ false，单仍在表里")
        void refusesNonTerminal() {
            CraftTicketRegistry registry = new CraftTicketRegistry();
            UUID craftId = restoreRunning(registry);

            assertFalse(registry.retire(craftId),
                    "移除还活着的单会造成「AE2 那边还跑着，我这边槽已空」→ 下一轮再提一单，两单并行");
            assertEquals(1, registry.allTickets().size(), "单必须还在");
            assertTrue(registry.hasActiveTicket(), "槽位不能被这次失败的调用清掉");
        }

        @Test
        @DisplayName("终局 → true，真正移除，之后 hasActiveTicket() 为 false")
        void removesTerminal() {
            CraftTicketRegistry registry = new CraftTicketRegistry();
            UUID craftId = UUID.randomUUID();
            registry.restore(persistedRunning(craftId));
            registry.onStateChanged(craftId, CraftTicketState.DONE);

            assertTrue(registry.retire(craftId), "终局单可以退役");
            assertTrue(registry.allTickets().isEmpty(), "必须真的从表里删掉，不是标记");
            assertFalse(registry.hasActiveTicket(), "移除后槽位应当让出来");
            assertFalse(registry.retire(craftId), "重复退役返回 false（已经没有这张单）");
        }
    }

    // =====================================================================================
    // allTickets / clear / selfCheck / describe
    // =====================================================================================

    @Nested
    @DisplayName("诊断与容器：不可变副本、自检、描述")
    class Diagnostics {

        @Test
        @DisplayName("allTickets() 返回不可变副本：改动抛 UnsupportedOperationException")
        void allTicketsIsImmutable() {
            CraftTicketRegistry registry = new CraftTicketRegistry();
            registry.restore(persistedRunning(UUID.randomUUID()));

            List<CraftTicket> snapshot = registry.allTickets();
            assertEquals(1, snapshot.size());
            assertThrows(UnsupportedOperationException.class,
                    () -> snapshot.add(persistedRunning(UUID.randomUUID())),
                    "暴露可变列表会让调用方在 tick 中途改动内部 map，触发 ConcurrentModificationException");
            assertThrows(UnsupportedOperationException.class,
                    () -> snapshot.clear(),
                    "副本本身也必须不可变，否则「快照」名不副实");
        }

        @Test
        @DisplayName("clear() 清空后 hasActiveTicket() 为 false")
        void clearEmptiesEverything() {
            CraftTicketRegistry registry = new CraftTicketRegistry();
            restoreRunning(registry);
            assertTrue(registry.hasActiveTicket(), "前提：清空前确实有活动单");

            registry.clear();
            assertFalse(registry.hasActiveTicket(), "世界卸载后不能残留「有一单在跑」的判断");
            assertTrue(registry.allTickets().isEmpty());
            assertNull(registry.activeTicket());
            assertTrue(registry.selfCheck().isEmpty(), "清空后自检必须干净");
        }

        @Test
        @DisplayName("selfCheck() 在没有活动单时返回空列表")
        void selfCheckIsEmptyWhenIdle() {
            assertTrue(new CraftTicketRegistry().selfCheck().isEmpty(),
                    "空注册表是自洽的；这里返回任何东西都会让调试命令误报");
        }

        @Test
        @DisplayName("selfCheck() 在有一张活动单时同样是空列表（不是「只有空表才干净」）")
        void selfCheckIsEmptyWithOneActive() {
            CraftTicketRegistry registry = new CraftTicketRegistry();
            restoreRunning(registry);
            assertTrue(registry.selfCheck().isEmpty(),
                    "一张活动单不违反串行策略；若这里出现条目，说明 hasActive 与 tickets 已不一致");
        }

        @Test
        @DisplayName("describe() 在空 / 有活动单两种情况下都不抛")
        void describeNeverThrows() {
            CraftTicketRegistry registry = new CraftTicketRegistry();
            assertNotNull(registry.describe(), "空表的描述是「无合成单」这类文案，不是 null");
            assertTrue(registry.describe().contains("无"), "空表应明确说「无」");

            restoreRunning(registry);
            String withActive = registry.describe();
            assertNotNull(withActive);
            assertTrue(withActive.contains("minecraft:iron_ingot"),
                    "有活动单时应给出这张单的内容，便于按日志反查");
        }
    }

    // =====================================================================================
    // 终局即让出槽位
    // =====================================================================================

    @Nested
    @DisplayName("终局即让出槽位：AE2 给了结论就不该再装作还在跑")
    class TerminalReleasesSlot {

        @Test
        @DisplayName("已请求取消的单收到 DONE 后，occupiesSlot() 立即为 false")
        void cancelRequestedReleasesSlotOnTerminal() {
            // 【2026-12-02 修正】原实现里 occupiesSlot() 是
            //   state.isActive() || cancelRequested
            // 于是「玩家点过取消」的单在收到 DONE 之后仍然占着槽
            // （cancelRequested 从不清除），只能靠 retire() 收尾。
            //
            // 那个行为的危害不是「多占一会儿」，而是 activeTicket() 会返回一张
            // state 已经是 DONE 的单 —— 而调用方极易假设「activeTicket() 非 null
            // 就意味着还在跑」。一旦按那个假设写调度，已经结束的任务会被永远
            // 当成在飞，从此再也不提交下一单。
            //
            // 修正后：终局优先，DONE/CANCELED 一律让槽。
            CraftTicketRegistry registry = new CraftTicketRegistry();
            UUID craftId = UUID.randomUUID();
            // 一张「玩家点过取消」的落盘单：UNKNOWN + cancelRequested=true。
            registry.restore(new CraftTicket(craftId, "A", "minecraft:iron_ingot", 16L,
                    CraftTicketState.UNKNOWN, true));
            assertTrue(registry.hasActiveTicket(), "前提：非终局 + 已请求取消 → 占槽");

            assertTrue(registry.onStateChanged(craftId, CraftTicketState.DONE),
                    "UNKNOWN 是非终局，收到 DONE 必须推进");
            assertEquals(CraftTicketState.DONE, registry.allTickets().get(0).state());

            assertFalse(registry.hasActiveTicket(),
                    "终局后必须让出槽位 —— 否则 activeTicket() 会返回一张已 DONE 的单");
            assertNull(registry.activeTicket(),
                    "activeTicket() 非 null 必须等价于「还在跑」，这条不能有例外");
            // 让槽不等于自动删除：记录仍在，由调用方在报告完成/取消后 retire。
            assertEquals(1, registry.allTickets().size(), "让槽不等于删记录，仍留给调用方收尾");
            assertTrue(registry.retire(craftId), "retire 仍然是清掉它的正道");
            assertEquals(0, registry.allTickets().size());
        }

        @Test
        @DisplayName("CANCELED 同样让槽（取消也是终局）")
        void canceledAlsoReleasesSlot() {
            CraftTicketRegistry registry = new CraftTicketRegistry();
            UUID craftId = UUID.randomUUID();
            registry.restore(new CraftTicket(craftId, "A", "minecraft:iron_ingot", 16L,
                    CraftTicketState.UNKNOWN, true));
            assertTrue(registry.onStateChanged(craftId, CraftTicketState.CANCELED));
            assertFalse(registry.hasActiveTicket(), "CANCELED 是终局，同样让槽");
            assertNull(registry.activeTicket());
        }
    }
}
