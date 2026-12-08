package dev.voidcore.upgrade.queue.craft;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 守护提交前复核：{@link CraftSubmitGate}。
 *
 * <h2>为什么这一层必须被穷举测</h2>
 * <p>异步计算从发起到完成跨几十 tick。期间核心可能被拆、网格可能断电或换了一个、
 * 队列项可能被删或删了再加、所有者可能换人、数据包可能被 {@code /reload}、
 * 缓冲区可能装入新产物、缺口可能被喂饱或抽走 —— 而那份计算结果<b>看起来永远合法</b>：
 * 非模拟、有 finalOutput、数量也说得过去。</p>
 *
 * <p>唯一的防线就是这里。每一条拒绝理由都对应「世界变了」的一种，
 * 而它们的共同后果是：<b>为一条已经不成立的意图，在别人的网络上扣一批料</b>。</p>
 *
 * <h2>为什么要一条一条测「只有它不成立」</h2>
 * <p>复核的顺序是「命中即停」，所以「同时有三条不满足时报告哪一条」不重要 ——
 * 重要的是<b>每一条单独不满足时都必须被抓住</b>。因此每个用例只翻转一个参数，
 * 其余全部保持在「可以提交」的基线上。这样任何一条被写反、被漏判、或被
 * 前一条掩盖，都会立刻变红。</p>
 *
 * <p><b>零 Minecraft 依赖</b>：只碰 JUnit 与待测类。</p>
 */
class CraftSubmitGateTest {

    private static final String NODE = "capbr_1";
    private static final String ITEM = "minecraft:iron_ingot";
    private static final long TOKEN = 3L;
    private static final long SEQ = 7L;
    private static final long AMOUNT = 16L;

    /**
     * 基线：<b>一切正常</b>，因此必须返回 {@code Submit}。
     *
     * <p>每个用例从它出发只改一个参数。基线本身也是最重要的一条断言 ——
     * 若它不成立，说明复核存在一个「永远拒绝」的 bug，而那种 bug 的表现是
     * 「真实合成永远不发生」，且没有任何错误日志。</p>
     */
    private static CraftSubmitGate.Decision baseline() {
        return CraftSubmitGate.check(
                TOKEN,               // attemptToken
                TOKEN,               // currentToken（同一个 → 没有过期）
                true,                // corePresent
                true,                // gridAvailable
                true,                // networkActive
                true,                // sameGrid
                true,                // queueEntryPresent
                SEQ,                 // queueEntrySequence
                SEQ,                 // attemptSequence
                true,                // ownerMatches
                true,                // recoveryCompleted
                true,                // prerequisitesOk
                true,                // ingestBufferEmpty
                true,                // canReserveForOutput
                false,               // planSimulation（不是模拟）
                ITEM,                // planOutputItemId
                AMOUNT,              // planOutputAmount
                ITEM,                // plannedItemId
                AMOUNT,              // plannedAmount
                AMOUNT);             // currentGapAmount
    }

    /** 断言被拒且理由是 {@code expected}。 */
    private static void assertDenied(CraftSubmitGate.Decision decision,
                                     CraftSubmitGate.Reject expected) {
        var denied = assertInstanceOf(CraftSubmitGate.Decision.Denied.class, decision,
                "本应被拒绝，实际却允许提交 —— 这条条件没有起作用");
        assertEquals(expected, denied.reason());
    }

    @Nested
    @DisplayName("基线：全部条件成立时必须允许提交")
    class HappyPath {

        @Test
        @DisplayName("★ 全部条件成立 → Submit（否则真实合成永远不会发生）")
        void allGoodAllows() {
            var decision = baseline();
            assertInstanceOf(CraftSubmitGate.Decision.Submit.class, decision,
                    "复核存在「永远拒绝」的 bug 时，真实合成永远不会发生，且不会有任何错误日志");
        }
    }

    @Nested
    @DisplayName("① token：过期与槽空")
    class TokenChecks {

        @Test
        @DisplayName("token 与当前不同 → STALE_TOKEN（迟到的完成结果必须丢弃）")
        void staleTokenRejected() {
            assertDenied(CraftSubmitGate.check(
                    TOKEN, TOKEN + 1L, true, true, true, true, true, SEQ, SEQ,
                    true, true, true, true, true, false, ITEM, AMOUNT, ITEM, AMOUNT, AMOUNT),
                    CraftSubmitGate.Reject.STALE_TOKEN);
        }

        @Test
        @DisplayName("当前 token 为 -1（槽已空）→ STALE_TOKEN（区块卸载后的结果）")
        void emptySlotRejected() {
            assertDenied(CraftSubmitGate.check(
                    TOKEN, -1L, true, true, true, true, true, SEQ, SEQ,
                    true, true, true, true, true, false, ITEM, AMOUNT, ITEM, AMOUNT, AMOUNT),
                    CraftSubmitGate.Reject.STALE_TOKEN);
        }

        @Test
        @DisplayName("attemptToken 为 -1 → NO_PENDING_CALCULATION（调用顺序错误）")
        void negativeTokenRejected() {
            assertDenied(CraftSubmitGate.check(
                    -1L, -1L, true, true, true, true, true, SEQ, SEQ,
                    true, true, true, true, true, false, ITEM, AMOUNT, ITEM, AMOUNT, AMOUNT),
                    CraftSubmitGate.Reject.NO_PENDING_CALCULATION);
        }
    }

    @Nested
    @DisplayName("② 核心与网格")
    class CoreAndGrid {

        @Test
        @DisplayName("核心已不存在 → CORE_GONE（方块被拆 / 世界卸载）")
        void coreGoneRejected() {
            assertDenied(CraftSubmitGate.check(
                    TOKEN, TOKEN, false, true, true, true, true, SEQ, SEQ,
                    true, true, true, true, true, false, ITEM, AMOUNT, ITEM, AMOUNT, AMOUNT),
                    CraftSubmitGate.Reject.CORE_GONE);
        }

        @Test
        @DisplayName("网格不可用 → GRID_UNAVAILABLE")
        void gridUnavailableRejected() {
            assertDenied(CraftSubmitGate.check(
                    TOKEN, TOKEN, true, false, true, true, true, SEQ, SEQ,
                    true, true, true, true, true, false, ITEM, AMOUNT, ITEM, AMOUNT, AMOUNT),
                    CraftSubmitGate.Reject.GRID_UNAVAILABLE);
        }

        @Test
        @DisplayName("★ 有网但节点不活动 → NETWORK_INACTIVE（getGrid() 非 null 也不够）")
        void networkInactiveRejected() {
            // 这一条最容易被漏：getGrid() 在「没电 / 频道不足」时仍返回非 null，
            // 而那种网格上所有存储 I/O 都返回 0 —— 于是「没电」会被误读成「材料全缺」。
            assertDenied(CraftSubmitGate.check(
                    TOKEN, TOKEN, true, true, false, true, true, SEQ, SEQ,
                    true, true, true, true, true, false, ITEM, AMOUNT, ITEM, AMOUNT, AMOUNT),
                    CraftSubmitGate.Reject.NETWORK_INACTIVE);
        }

        @Test
        @DisplayName("★ 网格换了 → GRID_CHANGED（旧计划是按另一个网络的库存算的）")
        void gridChangedRejected() {
            assertDenied(CraftSubmitGate.check(
                    TOKEN, TOKEN, true, true, true, false, true, SEQ, SEQ,
                    true, true, true, true, true, false, ITEM, AMOUNT, ITEM, AMOUNT, AMOUNT),
                    CraftSubmitGate.Reject.GRID_CHANGED);
        }
    }

    @Nested
    @DisplayName("④ 队列项与所有者")
    class QueueAndOwner {

        @Test
        @DisplayName("队列项被删 → QUEUE_ENTRY_GONE")
        void entryGoneRejected() {
            assertDenied(CraftSubmitGate.check(
                    TOKEN, TOKEN, true, true, true, true, false, -1L, SEQ,
                    true, true, true, true, true, false, ITEM, AMOUNT, ITEM, AMOUNT, AMOUNT),
                    CraftSubmitGate.Reject.QUEUE_ENTRY_GONE);
        }

        @Test
        @DisplayName("队列项存在但 sequence 变了 → QUEUE_ENTRY_REPLACED（删了又加回来）")
        void entryReplacedRejected() {
            // 这条与「被删」分开：玩家看到的是「我明明加回来了」，
            // 而实际这是另一条意图 —— 用旧计划为它下单会消耗一次不该发生的合成。
            assertDenied(CraftSubmitGate.check(
                    TOKEN, TOKEN, true, true, true, true, true, SEQ + 1L, SEQ,
                    true, true, true, true, true, false, ITEM, AMOUNT, ITEM, AMOUNT, AMOUNT),
                    CraftSubmitGate.Reject.QUEUE_ENTRY_REPLACED);
        }

        @Test
        @DisplayName("所有者已变更 → OWNER_CHANGED")
        void ownerChangedRejected() {
            assertDenied(CraftSubmitGate.check(
                    TOKEN, TOKEN, true, true, true, true, true, SEQ, SEQ,
                    false, true, true, true, true, false, ITEM, AMOUNT, ITEM, AMOUNT, AMOUNT),
                    CraftSubmitGate.Reject.OWNER_CHANGED);
        }
    }

    @Nested
    @DisplayName("⑥ 前置（数据包可能在计算期间被 reload）")
    class Prerequisite {

        @Test
        @DisplayName("★ 前置已不满足 → PREREQUISITE_LOST")
        void prerequisiteLostRejected() {
            assertDenied(CraftSubmitGate.check(
                    TOKEN, TOKEN, true, true, true, true, true, SEQ, SEQ,
                    true, true, false, true, true, false, ITEM, AMOUNT, ITEM, AMOUNT, AMOUNT),
                    CraftSubmitGate.Reject.PREREQUISITE_LOST);
        }
    }

    @Nested
    @DisplayName("⑦⑧ 恢复与缓冲区")
    class RecoveryAndBuffer {

        @Test
        @DisplayName("恢复未完成 → RECOVERY_INCOMPLETE（不知道旧单是否还在跑）")
        void recoveryIncompleteRejected() {
            assertDenied(CraftSubmitGate.check(
                    TOKEN, TOKEN, true, true, true, true, true, SEQ, SEQ,
                    true, false, true, true, true, false, ITEM, AMOUNT, ITEM, AMOUNT, AMOUNT),
                    CraftSubmitGate.Reject.RECOVERY_INCOMPLETE);
        }

        @Test
        @DisplayName("缓冲区非空 → INGEST_BUFFER_NOT_EMPTY（会与旧产物混账）")
        void bufferNotEmptyRejected() {
            assertDenied(CraftSubmitGate.check(
                    TOKEN, TOKEN, true, true, true, true, true, SEQ, SEQ,
                    true, true, true, false, true, false, ITEM, AMOUNT, ITEM, AMOUNT, AMOUNT),
                    CraftSubmitGate.Reject.INGEST_BUFFER_NOT_EMPTY);
        }

        @Test
        @DisplayName("缓冲区容量不够 → NO_CAPACITY_FOR_OUTPUT")
        void noCapacityRejected() {
            assertDenied(CraftSubmitGate.check(
                    TOKEN, TOKEN, true, true, true, true, true, SEQ, SEQ,
                    true, true, true, true, false, false, ITEM, AMOUNT, ITEM, AMOUNT, AMOUNT),
                    CraftSubmitGate.Reject.NO_CAPACITY_FOR_OUTPUT);
        }
    }

    @Nested
    @DisplayName("⑨ 计划本身：拒绝模拟与错误产物")
    class PlanChecks {

        @Test
        @DisplayName("★ 计划是模拟 → PLAN_IS_SIMULATION（缺料时段最真实的形态）")
        void simulationRejected() {
            assertDenied(CraftSubmitGate.check(
                    TOKEN, TOKEN, true, true, true, true, true, SEQ, SEQ,
                    true, true, true, true, true, true, ITEM, AMOUNT, ITEM, AMOUNT, AMOUNT),
                    CraftSubmitGate.Reject.PLAN_IS_SIMULATION);
        }

        @Test
        @DisplayName("计划产物不是我们要造的 → PLAN_OUTPUT_MISMATCH")
        void wrongOutputRejected() {
            assertDenied(CraftSubmitGate.check(
                    TOKEN, TOKEN, true, true, true, true, true, SEQ, SEQ,
                    true, true, true, true, true, false,
                    "minecraft:gold_ingot", AMOUNT, ITEM, AMOUNT, AMOUNT),
                    CraftSubmitGate.Reject.PLAN_OUTPUT_MISMATCH);
        }

        @Test
        @DisplayName("计划产物取不到（null）→ PLAN_OUTPUT_MISMATCH")
        void nullOutputRejected() {
            assertDenied(CraftSubmitGate.check(
                    TOKEN, TOKEN, true, true, true, true, true, SEQ, SEQ,
                    true, true, true, true, true, false, null, AMOUNT, ITEM, AMOUNT, AMOUNT),
                    CraftSubmitGate.Reject.PLAN_OUTPUT_MISMATCH);
        }

        @Test
        @DisplayName("★ 计划数量少于缺口 → PLAN_AMOUNT_MISMATCH（少造 = 材料还是不够）")
        void wrongAmountRejected() {
            assertDenied(CraftSubmitGate.check(
                    TOKEN, TOKEN, true, true, true, true, true, SEQ, SEQ,
                    true, true, true, true, true, false, ITEM, AMOUNT - 1L, ITEM, AMOUNT, AMOUNT),
                    CraftSubmitGate.Reject.PLAN_AMOUNT_MISMATCH);
        }

        @Test
        @DisplayName("★★ 计划数量多于请求量 → 允许提交（AE2 的批量产出是正常行为）")
        void moreOutputThanRequestedIsAllowed() {
            // 【2026-12 修正】旧实现要求「恰好相等」，于是「1 原木 → 4 木板」这类
            // 批量产出的计划会被一律判成 PLAN_AMOUNT_MISMATCH —— 结果是
            // 批量产出的材料永远造不出来，队列卡在「缺材料」上再也不动。
            //
            // 必须守住的只有「不能少造」；多出来的那部分由产物缓冲区与
            // 容量预留（按 planOutputAmount 算）如实承接，活动单登记的也是它。
            var decision = CraftSubmitGate.check(
                    TOKEN, TOKEN, true, true, true, true, true, SEQ, SEQ,
                    true, true, true, true, true, false, ITEM, AMOUNT * 4L, ITEM, AMOUNT, AMOUNT);
            assertInstanceOf(CraftSubmitGate.Decision.Submit.class, decision,
                    "多造是 AE2 的正常行为，不该被当成错误拒绝");
        }
    }

    @Nested
    @DisplayName("⑪ ME 侧缺口：重新确认")
    class GapRevalidation {

        @Test
        @DisplayName("缺口已消失（材料在计算期间被喂进来）→ GAP_GONE")
        void gapGoneRejected() {
            assertDenied(CraftSubmitGate.check(
                    TOKEN, TOKEN, true, true, true, true, true, SEQ, SEQ,
                    true, true, true, true, true, false, ITEM, AMOUNT, ITEM, AMOUNT, 0L),
                    CraftSubmitGate.Reject.GAP_GONE);
        }

        @Test
        @DisplayName("★ 缺口数量变了 → GAP_CHANGED（用旧数量下单会多扣或少造）")
        void gapChangedRejected() {
            assertDenied(CraftSubmitGate.check(
                    TOKEN, TOKEN, true, true, true, true, true, SEQ, SEQ,
                    true, true, true, true, true, false, ITEM, AMOUNT, ITEM, AMOUNT, AMOUNT - 4L),
                    CraftSubmitGate.Reject.GAP_CHANGED);

            // 变多同样是变化：用旧数量下单会造不够，下一轮还要再来一次。
            assertDenied(CraftSubmitGate.check(
                    TOKEN, TOKEN, true, true, true, true, true, SEQ, SEQ,
                    true, true, true, true, true, false, ITEM, AMOUNT, ITEM, AMOUNT, AMOUNT + 4L),
                    CraftSubmitGate.Reject.GAP_CHANGED);
        }
    }

    @Nested
    @DisplayName("retryable()：区分「等一等会好」与「这条意图已不成立」")
    class Retryability {

        @Test
        @DisplayName("暂时性失败可重试（网格/恢复/缓冲区/缺口/模拟）")
        void transientReasonsAreRetryable() {
            assertTrue(CraftSubmitGate.Reject.GRID_UNAVAILABLE.retryable());
            assertTrue(CraftSubmitGate.Reject.NETWORK_INACTIVE.retryable(),
                    "没电是可自愈的：供上电就能提交");
            assertTrue(CraftSubmitGate.Reject.GRID_CHANGED.retryable(),
                    "网格换了：下一轮在新网络上重新算即可");
            assertTrue(CraftSubmitGate.Reject.RECOVERY_INCOMPLETE.retryable());
            assertTrue(CraftSubmitGate.Reject.INGEST_BUFFER_NOT_EMPTY.retryable(),
                    "缓冲区转存完就能提交");
            assertTrue(CraftSubmitGate.Reject.NO_CAPACITY_FOR_OUTPUT.retryable());
            assertTrue(CraftSubmitGate.Reject.GAP_GONE.retryable());
            assertTrue(CraftSubmitGate.Reject.GAP_CHANGED.retryable());
            assertTrue(CraftSubmitGate.Reject.PLAN_IS_SIMULATION.retryable(),
                    "缺料是典型的「等一等就好」");
        }

        @Test
        @DisplayName("不可自愈的失败不重试（队列项没了/换主人/前置丢失/实现错误）")
        void permanentReasonsAreNotRetryable() {
            assertFalse(CraftSubmitGate.Reject.QUEUE_ENTRY_GONE.retryable(),
                    "队列项被删了：重试只是浪费一棵配方树的计算");
            assertFalse(CraftSubmitGate.Reject.QUEUE_ENTRY_REPLACED.retryable(),
                    "这是另一条意图：它的缺口由下一轮重新求值，不该沿用旧的发起");
            assertFalse(CraftSubmitGate.Reject.OWNER_CHANGED.retryable(),
                    "换主人了：不替无关的人花料，重试也不会变好");
            assertFalse(CraftSubmitGate.Reject.PREREQUISITE_LOST.retryable(),
                    "前置没了：等玩家补上前置，那不是「重试」能解决的问题");
            assertFalse(CraftSubmitGate.Reject.CORE_GONE.retryable(),
                    "核心都没了：在这个对象上重试毫无意义");
            assertFalse(CraftSubmitGate.Reject.STALE_TOKEN.retryable(),
                    "迟到的结果：下一次计算会有新 token");
            assertFalse(CraftSubmitGate.Reject.NO_PENDING_CALCULATION.retryable(),
                    "调用顺序错误，属于编程 bug");
            assertFalse(CraftSubmitGate.Reject.PLAN_OUTPUT_MISMATCH.retryable(),
                    "AE2 算出了别的东西：这是实现或数据包问题，不是「等一等」");
            assertFalse(CraftSubmitGate.Reject.PLAN_AMOUNT_MISMATCH.retryable(),
                    "少造说明两边口径已经分叉，重试只会重复同一次分叉");
        }
    }
}
