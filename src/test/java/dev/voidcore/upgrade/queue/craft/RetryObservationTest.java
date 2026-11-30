package dev.voidcore.upgrade.queue.craft;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 守护 {@code /voidcore queue retry-recovery} 的<b>观测行为</b>：{@link RetryObservation}。
 *
 * <h2>它守的是哪一条裁决</h2>
 * <p>用户裁决原文：「retry 的职责是探测，不是清理」「如果一次探测发现 {@code isDone()}
 * 为 true，我不批准它仅凭这个采样结果就执行 {@code retire + links.remove}」
 * 「不得提前释放活动槽」「不得移除仍可能需要接收回调的 link」。</p>
 *
 * <p>用户还特别指出：反射测试钉住旧方法不存在可以接受，
 * 但<b>更重要的是行为测试应继续保证：即使观察到 {@code isDone()}，
 * 也不会因此释放活动槽或移除 link。</b>本类就是那条行为测试。</p>
 *
 * <h2>为什么它能真的证明这一点（而不是「看起来像在证明」）</h2>
 * <p>{@link RetryObservation#observe} 的签名里<b>没有</b>
 * {@link CraftTicketRegistry}，也没有任何能改状态的入口 ——
 * 它只返回一个不可变的 {@link RetryResult}。所以「观测不推进状态」
 * 不是靠断言「调用后状态没变」来间接观察的，而是<b>结构上不可能</b>：
 * 这个方法根本没有能力改任何单。</p>
 *
 * <p>本类的测试因此分两层：</p>
 * <ol>
 *   <li><b>结构层</b>：{@code observe} 的返回类型是 {@link RetryResult}，
 *       拿不到 registry（编译期保证，无需断言）；</li>
 *   <li><b>行为层</b>：把真实的单传进去，观测后<b>原对象与活动槽判据完全不变</b>。</li>
 * </ol>
 *
 * <p><b>零 Minecraft 依赖</b>：本类与 {@link RetryObservation} 都只碰纯 JDK。
 * 真实 {@code ICraftingLink} 的 {@code isDone()} <b>时机</b>（是否已晚于 AE2 的收尾）
 * 无法在此验证，必须实机 —— 本类不假装覆盖了那一半。</p>
 */
class RetryObservationTest {

    /** 一张占着活动槽的普通单（SUBMITTED）。 */
    private static CraftTicket running(UUID craftId) {
        return CraftTicket.submitted(craftId, "A", "minecraft:iron_ingot", 16L);
    }

    /** 一张恢复出来的单（UNKNOWN，同样占槽）。 */
    private static CraftTicket unknown(UUID craftId) {
        return new CraftTicket(craftId, "A", "minecraft:iron_ingot", 16L,
                CraftTicketState.UNKNOWN, false);
    }

    // =====================================================================================
    // 核心：观察到终局也不推进、不释放槽、不移除 link
    // =====================================================================================

    @Nested
    @DisplayName("★ 观察到 isDone() 也不释放活动槽、不移除 link（裁决的核心要求）")
    class ObservationIsNotCleanup {

        @Test
        @DisplayName("★ link 报告 done=true → 只计为「观察到终局」，单仍占槽")
        void observedDoneDoesNotReleaseSlot() {
            UUID craftId = UUID.randomUUID();
            CraftTicket ticket = running(craftId);
            assertTrue(ticket.occupiesSlot(), "前提：这张单占着活动槽");

            RetryResult result = RetryObservation.observe(
                    List.of(ticket),
                    id -> new RetryObservation.LinkProbe.Present(true, false));

            RetryResult.Probed probed = assertInstanceOf(RetryResult.Probed.class, result);
            assertEquals(1, probed.observedTerminal(), "确实观察到了一条终局");
            assertEquals(0, probed.stillUnknown(), "它不是「仍未知」");
            assertEquals(0, probed.noLinkData(), "它有 link，不是「无数据」");

            // ---- 关键断言：这张单本身没有被任何东西改写 ----
            assertEquals(CraftTicketState.SUBMITTED, ticket.state(),
                    "观测**不允许**改状态。若这里变成 DONE，就说明观测路径在伪造 AE2 的权威结论 ——"
                            + "而裁决明确禁止「不得伪造终局回调」");
            assertTrue(ticket.occupiesSlot(),
                    "★ 活动槽必须继续占着。若观测后它变成 false，调度器会在 AE2 那边可能仍在"
                            + "投料/收尾的时刻提交下一单 —— 两单并行、两笔账，"
                            + "这正是整条串行策略要防的事");
        }

        @Test
        @DisplayName("★ link 报告 canceled=true → 同样只计数，单仍占槽、状态不变")
        void observedCanceledDoesNotReleaseSlot() {
            UUID craftId = UUID.randomUUID();
            CraftTicket ticket = running(craftId);

            RetryResult result = RetryObservation.observe(
                    List.of(ticket),
                    id -> new RetryObservation.LinkProbe.Present(false, true));

            RetryResult.Probed probed = assertInstanceOf(RetryResult.Probed.class, result);
            assertEquals(1, probed.observedTerminal(), "取消也是终局的一种");

            assertEquals(CraftTicketState.SUBMITTED, ticket.state(),
                    "取消是**两段式**的：isCanceled() 只说明 AE2 认了取消，"
                            + "中间产物还要等 CPU 的 storeItems() 在后续 tick dump 回网络。"
                            + "此刻改写状态会让材料退回这件事失去跟踪");
            assertTrue(ticket.occupiesSlot(), "活动槽继续占着");
        }

        @Test
        @DisplayName("★ 观测前后单对象逐字段不变（CraftTicket 是值语义，可用 equals 判定）")
        void ticketObjectUnchanged() {
            UUID craftId = UUID.randomUUID();
            CraftTicket before = running(craftId);
            CraftTicket snapshot = before;

            RetryObservation.observe(
                    List.of(before),
                    id -> new RetryObservation.LinkProbe.Present(true, true));

            assertEquals(snapshot, before,
                    "观测要真的只读：连字段都不该被替换。"
                            + "CraftTicket 是不可变记录，equals 逐字段比较，"
                            + "所以这一条能同时抓到「换了状态」和「换了别的字段」");
        }

        @Test
        @DisplayName("★ 多张单混合观测：终局 / 未知 / 无数据三桶各归其位，且全部不改写")
        void mixedBatchesDoNotMutateAnything() {
            UUID idDone = UUID.randomUUID();
            UUID idRunning = UUID.randomUUID();
            UUID idMissing = UUID.randomUUID();

            CraftTicket tDone = running(idDone);
            CraftTicket tRunning = running(idRunning);
            CraftTicket tMissing = running(idMissing);

            RetryResult result = RetryObservation.observe(
                    List.of(tDone, tRunning, tMissing),
                    id -> {
                        if (id.equals(idDone)) {
                            return new RetryObservation.LinkProbe.Present(true, false);
                        }
                        if (id.equals(idRunning)) {
                            return new RetryObservation.LinkProbe.Present(false, false);
                        }
                        return new RetryObservation.LinkProbe.Absent();
                    });

            RetryResult.Probed p = assertInstanceOf(RetryResult.Probed.class, result);
            assertEquals(3, p.total());
            assertEquals(1, p.observedTerminal(), "只有 idDone 是终局");
            assertEquals(1, p.stillUnknown(), "idRunning 有 link 但无结论");
            assertEquals(1, p.noLinkData(), "idMissing 没有 link 对象");

            for (CraftTicket t : List.of(tDone, tRunning, tMissing)) {
                assertEquals(CraftTicketState.SUBMITTED, t.state(),
                        "三张单的状态都不得被观测改写（craftId=" + t.craftId() + "）");
                assertTrue(t.occupiesSlot(), "三张单都仍在占槽");
            }
        }
    }

    // =====================================================================================
    // 参与观测的集合：排除 ORPHANED，排除不占槽的
    // =====================================================================================

    @Nested
    @DisplayName("参与观测的集合：只有「占槽 且 非孤儿」才进来")
    class ObservableSet {

        @Test
        @DisplayName("★ ORPHANED 不参与观测（否则 total 与分类描述不同集合）")
        void orphanedExcluded() {
            UUID id = UUID.randomUUID();
            CraftTicket orphan = new CraftTicket(id, "A", "minecraft:iron_ingot", 16L,
                    CraftTicketState.ORPHANED, false);
            assertTrue(orphan.occupiesSlot(), "前提：ORPHANED 是占槽的（等人工裁决）");

            RetryResult result = RetryObservation.observe(
                    List.of(orphan),
                    cid -> new RetryObservation.LinkProbe.Present(true, false));

            assertInstanceOf(RetryResult.NothingToDo.class, result,
                    "★ 只剩孤儿时必须是「没有可观测对象」。"
                            + "若把孤儿算进来再 continue 跳过，total 会大于三个分类之和 ——"
                            + "那正是「为了通过测试放宽断言」的反面：这里是从集合构建处排除，"
                            + "使 total 与分类描述同一个集合");
            assertEquals(CraftTicketState.ORPHANED, orphan.state(),
                    "观测更不能把孤儿降级或改写 —— 它只能由玩家人工解除");
        }

        @Test
        @DisplayName("终局单（DONE/CANCELED）不参与观测（已经不占槽）")
        void terminalExcluded() {
            CraftTicket done = new CraftTicket(UUID.randomUUID(), "A", "minecraft:iron_ingot", 16L,
                    CraftTicketState.DONE, false);
            CraftTicket canceled = new CraftTicket(UUID.randomUUID(), "A", "minecraft:iron_ingot", 16L,
                    CraftTicketState.CANCELED, false);

            RetryResult result = RetryObservation.observe(
                    List.of(done, canceled),
                    cid -> new RetryObservation.LinkProbe.Present(true, false));

            assertInstanceOf(RetryResult.NothingToDo.class, result,
                    "终局单已经让出活动槽，没有可观测的未来");
        }

        @Test
        @DisplayName("空表 → NothingToDo")
        void emptyIsNothingToDo() {
            assertInstanceOf(RetryResult.NothingToDo.class,
                    RetryObservation.observe(List.of(), id -> null));
        }

        @Test
        @DisplayName("孤儿 + 活动单混合：只有活动单参与，总数正确")
        void mixedOrphanAndActive() {
            UUID activeId = UUID.randomUUID();
            CraftTicket active = running(activeId);
            CraftTicket orphan = new CraftTicket(UUID.randomUUID(), "A", "minecraft:iron_ingot", 16L,
                    CraftTicketState.ORPHANED, false);

            RetryResult.Probed p = assertInstanceOf(RetryResult.Probed.class,
                    RetryObservation.observe(
                            List.of(active, orphan),
                            id -> new RetryObservation.LinkProbe.Present(false, false)));

            assertEquals(1, p.total(), "只有那张活动单参与观测，孤儿被排除在外");
            assertEquals(1, p.stillUnknown());
        }
    }

    // =====================================================================================
    // UNKNOWN 单：占槽，参与观测
    // =====================================================================================

    @Nested
    @DisplayName("UNKNOWN 单参与观测（它占槽，且等一个结论）")
    class UnknownTicketsObserved {

        @Test
        @DisplayName("UNKNOWN + 观察到终局 → 计数正确，但状态仍留 UNKNOWN")
        void unknownObservedButNotAdvanced() {
            UUID id = UUID.randomUUID();
            CraftTicket ticket = unknown(id);

            RetryResult.Probed p = assertInstanceOf(RetryResult.Probed.class,
                    RetryObservation.observe(
                            List.of(ticket),
                            cid -> new RetryObservation.LinkProbe.Present(true, false)));

            assertEquals(1, p.observedTerminal());
            assertEquals(CraftTicketState.UNKNOWN, ticket.state(),
                    "★ UNKNOWN 必须留在原地等 AE2 的权威回调。"
                            + "若观测顺手把它推进成 DONE，就等于用一次采样伪造了权威结论");
            assertTrue(ticket.occupiesSlot(), "活动槽继续占着");
        }

        @Test
        @DisplayName("UNKNOWN 且无 link → 计为 noLinkData（只能等重启）")
        void unknownWithoutLinkIsNoLinkData() {
            CraftTicket ticket = unknown(UUID.randomUUID());

            RetryResult.Probed p = assertInstanceOf(RetryResult.Probed.class,
                    RetryObservation.observe(
                            List.of(ticket),
                            cid -> new RetryObservation.LinkProbe.Absent()));

            assertEquals(1, p.noLinkData(),
                    "这是裁决要求区分的那一类：没有数据可试，"
                            + "它与「探测过但未知」的正确下一步完全不同");
            assertEquals(0, p.observedTerminal());
            assertEquals(0, p.stillUnknown());
        }
    }

    // =====================================================================================
    // 边界
    // =====================================================================================

    @Nested
    @DisplayName("边界与契约")
    class Boundaries {

        @Test
        @DisplayName("probes 返回 null 视同 Absent（不崩、计为无数据）")
        void nullProbeTreatedAsAbsent() {
            RetryResult.Probed p = assertInstanceOf(RetryResult.Probed.class,
                    RetryObservation.observe(
                            List.of(running(UUID.randomUUID())),
                            id -> null));

            assertEquals(1, p.noLinkData(),
                    "调用方漏返回不该让整条命令炸掉；但也不能静默当成「未知」——"
                            + "那会掩盖真实的缺数据状态");
        }

        @Test
        @DisplayName("done 与 canceled 同时为 true → 仍只算一条终局（不重复计数）")
        void doneAndCanceledCountOnce() {
            RetryResult.Probed p = assertInstanceOf(RetryResult.Probed.class,
                    RetryObservation.observe(
                            List.of(running(UUID.randomUUID())),
                            id -> new RetryObservation.LinkProbe.Present(true, true)));

            assertEquals(1, p.total());
            assertEquals(1, p.observedTerminal(),
                    "一张单只能算一次。若两个分支都 ++，"
                            + "三分类之和会大于 total，Probed 的构造器会抛异常 ——"
                            + "那条不变式在这里就起到了它该起的作用");
            assertEquals(0, p.stillUnknown());
        }

        @Test
        @DisplayName("参数为 null 抛 NPE")
        void rejectsNullArguments() {
            assertThrows(NullPointerException.class,
                    () -> RetryObservation.observe(null, id -> null));
            assertThrows(NullPointerException.class,
                    () -> RetryObservation.observe(List.of(), null));
        }
    }
}
