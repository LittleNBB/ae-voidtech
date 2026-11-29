package dev.voidcore.upgrade.queue;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link QueuePlanner} 的决策契约测试：守住「<b>每轮恰好一个动作</b>」以及
 * 「<b>某个节点卡住时既不干等、也不错误地连带卡死别人</b>」这两条核心不变式。
 *
 * <h2>本类守护的五条契约</h2>
 * <ol>
 *   <li><b>① 全局暂停优先且不清理</b>：任一非 {@link PauseCause#NONE} 的原因都让整队
 *       {@link QueueStatus#PAUSED_GLOBAL} + {@link QueueAction.Paused} 且 {@code toRemove} 为空，
 *       连「已购买」都不查；</li>
 *   <li><b>② 求值顺序不可调换</b>：节点形态 → 所有者 → {@code not} → 前置 → 支付 → 缺口，命中即停；
 *       活动任务（{@link ActiveCraft}）排在<b>所有</b>普通推导之前，且命中后不再问任何条件；</li>
 *   <li><b>不传播阻塞</b>：A 缺料/等待前置完全不影响 B；OR 组只要有一条分支满足就是 READY；</li>
 *   <li><b>③ 决策优先级</b>：清理 &gt; 执行第一个 READY &gt; 有活动任务（等）&gt; CPU 冷却（等）
 *       &gt; 为缺口下一张合成单；</li>
 *   <li><b>缺口逐项可行动、状态整项</b>：只要还有一个可合成缺口就 {@link QueueAction.Craft}，
 *       全部不可合成才把该 outcome 就地改写成 {@link QueueStatus#BLOCKED_RECIPE}。</li>
 * </ol>
 *
 * <p>所有用例都用 {@link FakeQueueContext} 摆世界状态，<b>不碰任何 MC/AE2 类型</b>。</p>
 */
class QueuePlannerTest {

    /** 每个用例自己摆一份干净的世界（默认：不暂停、VALID、付不起、无缺口、无活动任务）。 */
    private FakeQueueContext ctx;

    @BeforeEach
    void setUp() {
        ctx = new FakeQueueContext();
    }

    // =====================================================================================
    // 小工具
    // =====================================================================================

    private static QueueEntry entry(String nodeId, long sequence) {
        return new QueueEntry(nodeId, sequence, null, null);
    }

    private static QueueEntry entry(String nodeId, long sequence,
                                    UUID addedBy, UUID ownerAtEnqueue) {
        return new QueueEntry(nodeId, sequence, addedBy, ownerAtEnqueue);
    }

    private static List<QueueEntry> queue(QueueEntry... entries) {
        return List.of(entries);
    }

    private static ItemRequirement req(String itemId, long amount) {
        return new ItemRequirement(itemId, amount);
    }

    private static QueuePlanner.Plan plan(List<QueueEntry> entries, FakeQueueContext context) {
        return QueuePlanner.plan(entries, context);
    }

    // =====================================================================================
    // ① 全局暂停
    // =====================================================================================

    @Nested
    @DisplayName("① 全局暂停：整队挂起、不清理、不查别的")
    class GlobalPause {

        @Test
        @DisplayName("任一暂停原因 → 非活动项 PAUSED_GLOBAL、动作 Paused(该原因)、toRemove 为空")
        void anyPauseCausePausesEverything() {
            // PauseCause 一共有 4 个常量：NONE + 3 个真正的暂停原因。
            // 「因 NONE 而暂停」是逻辑错误，所以这里只遍历那 3 个真正的暂停。
            //
            // 【2026-12-02 契约变更】本用例原先断言「每一项都是 PAUSED_GLOBAL」。
            // 现在只对**非活动项**成立：活动槽里那一项保留它自己的 CRAFTING /
            // CANCEL_REQUESTED（见下面两个专门的用例）。本用例保持「没有活动任务」
            // 这个前提，因此每一项仍然都该是 PAUSED_GLOBAL。
            for (PauseCause cause : PauseCause.values()) {
                if (cause == PauseCause.NONE) {
                    continue;
                }
                FakeQueueContext c = new FakeQueueContext().pause(cause);
                // 已购买也不该被清理：暂停时的「已购买」结论本身不可信。
                c.purchase("A").afford("B");
                List<QueueEntry> entries = queue(entry("A", 0), entry("B", 1));

                QueuePlanner.Plan p = plan(entries, c);

                assertEquals(2, p.outcomes().size(), "暂停时 outcomes 仍与 entries 同长（" + cause + "）");
                for (QueuePlanner.EntryOutcome outcome : p.outcomes()) {
                    assertEquals(QueueStatus.PAUSED_GLOBAL, outcome.status(),
                            "无活动任务时，每一项都是 PAUSED_GLOBAL（" + cause + "）");
                    QueueBlockReason.GlobalPause reason = assertInstanceOf(
                            QueueBlockReason.GlobalPause.class, outcome.reason(),
                            "暂停原因必须是结构化的 GlobalPause（" + cause + "）");
                    assertSame(cause, reason.cause(),
                            "GlobalPause 携带的原因必须与上下文返回值一致（" + cause + "）");
                }
                assertTrue(p.toRemove().isEmpty(),
                        "暂停期间不做任何清理，已购买项也留在原地（" + cause + "）");
                QueueAction.Paused paused = assertInstanceOf(QueueAction.Paused.class, p.action(),
                        "整队暂停的动作是 Paused（" + cause + "）");
                assertSame(cause, paused.cause(), "Paused 必须携带真实原因，而不是随便一个（" + cause + "）");

                // 命中即停：除了 globalPause 与 activeCraft 之外不该再问任何方法。
                // （activeCraft 是 2026-12-02 修正引入的：暂停分支需要它来保住活动项标签。）
                assertEquals(List.of("globalPause", "activeCraft"), c.callLog,
                        "暂停一旦命中就整轮返回，不再查询任何其它条件（" + cause + "）");
            }
        }

        @Test
        @DisplayName("暂停期间活动任务仍显示 CRAFTING（不被 PAUSED_GLOBAL 覆盖）")
        void pausedKeepsActiveCraftStatus() {
            // 【2026-12-02 新增】全局暂停的语义是「只禁止新的执行与提交，不冻结已提交任务
            // 的管理」。活动槽里那一项是外部事实（AE2 那边真的在跑），必须如实显示。
            //
            // 覆盖全部三个真正的暂停原因，而不只 STRUCTURE_NOT_FORMED：
            // 无论暂停原因是什么，活动任务的可见性都不该变。
            for (PauseCause cause : PauseCause.values()) {
                if (cause == PauseCause.NONE) {
                    continue;
                }
                FakeQueueContext c = new FakeQueueContext().pause(cause);
                c.active(new ActiveCraft("A", "minecraft:iron_ingot", 16L, false))
                        // A 同时「材料不足」+「前置未满足」：这些都不该影响它的 CRAFTING 标签。
                        .gap("A", req("minecraft:iron_ingot", 16L))
                        .unmet("A", "root")
                        .purchase("B");
                List<QueueEntry> entries = queue(entry("A", 0), entry("B", 1));

                QueuePlanner.Plan p = plan(entries, c);

                assertEquals(QueueStatus.CRAFTING, p.outcomes().get(0).status(),
                        "暂停期间活动项必须仍是 CRAFTING（" + cause + "）");
                assertNull(p.outcomes().get(0).reason(),
                        "活动项的原因不是暂停：填 GlobalPause 会让 UI 同时显示「暂停」与「合成中」（" + cause + "）");
                assertEquals(QueueStatus.PAUSED_GLOBAL, p.outcomes().get(1).status(),
                        "非活动项仍然是 PAUSED_GLOBAL（" + cause + "）");

                // 动作不变：仍是不做任何事的 Paused。
                QueueAction.Paused paused = assertInstanceOf(QueueAction.Paused.class, p.action(),
                        "标签变了，动作不能变（" + cause + "）");
                assertSame(cause, paused.cause(), "动作仍携带真实暂停原因（" + cause + "）");
                assertTrue(p.toRemove().isEmpty(),
                        "暂停期间不清理，即使 B 已购买（" + cause + "）");
            }
        }

        @Test
        @DisplayName("暂停期间取消中任务仍显示 CANCEL_REQUESTED（不释放活动槽、不真删）")
        void pausedKeepsCancelRequestedStatus() {
            // 【2026-12-02 新增】这是本修正最重要的一条：
            // 玩家在暂停期间发起的取消，其「等待权威回调」这一状态必须可见。
            // 若被涂成 PAUSED_GLOBAL，玩家无法判断自己的取消是否还在进行，
            // 而实际上 AE2 可能在退款、材料可能还在网络与 CPU 之间移动。
            for (PauseCause cause : PauseCause.values()) {
                if (cause == PauseCause.NONE) {
                    continue;
                }
                FakeQueueContext c = new FakeQueueContext().pause(cause);
                c.active(new ActiveCraft("A", "minecraft:iron_ingot", 16L, true))
                        .afford("B");
                List<QueueEntry> entries = queue(entry("A", 0), entry("B", 1));

                QueuePlanner.Plan p = plan(entries, c);

                assertEquals(QueueStatus.CANCEL_REQUESTED, p.outcomes().get(0).status(),
                        "暂停期间取消中项必须仍是 CANCEL_REQUESTED（" + cause + "）");
                assertNull(p.outcomes().get(0).reason(),
                        "取消中项的原因是「正在等回调」，不是暂停（" + cause + "）");
                assertEquals(QueueStatus.PAUSED_GLOBAL, p.outcomes().get(1).status(),
                        "B 材料够也仍是 PAUSED_GLOBAL —— 暂停期间绝不执行（" + cause + "）");

                // 三条铁律：不执行、不下单、不清理。
                QueueAction.Paused paused = assertInstanceOf(QueueAction.Paused.class, p.action(),
                        "取消中 + 暂停：动作只能是 Paused，绝不是 Execute(B) 或 Craft（" + cause + "）");
                assertSame(cause, paused.cause());
                assertTrue(p.toRemove().isEmpty(),
                        "活动槽不释放、项不真删：toRemove 必须为空（" + cause + "）");
            }
        }

        @Test
        @DisplayName("SNAPSHOT_NOT_READY 与 NETWORK_DOWN 是两个必须分开的原因")
        void snapshotNotReadyIsNotNetworkDown() {
            // 「数据包还没加载完」与「AE 网格断了」在调度器眼里都是「什么都不做」，
            // 但对玩家是完全不同的排查方向（等半秒 vs 去接线缆）。这条不能被合并。
            FakeQueueContext c = new FakeQueueContext().pause(PauseCause.SNAPSHOT_NOT_READY);
            List<QueueEntry> entries = queue(entry("A", 0));

            QueuePlanner.Plan p = plan(entries, c);

            QueueAction.Paused paused = assertInstanceOf(QueueAction.Paused.class, p.action());
            assertSame(PauseCause.SNAPSHOT_NOT_READY, paused.cause(),
                    "快照未就绪必须原样透出 SNAPSHOT_NOT_READY");
            assertNotEquals(PauseCause.NETWORK_DOWN, paused.cause(),
                    "绝不能显示成 NETWORK_DOWN —— 那会让玩家去拆线缆");
            QueueBlockReason.GlobalPause reason = assertInstanceOf(
                    QueueBlockReason.GlobalPause.class, p.outcomes().get(0).reason());
            assertSame(PauseCause.SNAPSHOT_NOT_READY, reason.cause(),
                    "每一项的阻塞原因与动作里的原因是同一个值，不能各写一份");
        }

        @Test
        @DisplayName("NONE 不是暂停：照常求值并执行")
        void noneMeansNotPaused() {
            ctx.afford("A");
            QueuePlanner.Plan p = plan(queue(entry("A", 0)), ctx);
            assertEquals(QueueStatus.READY, p.outcomes().get(0).status());
            assertInstanceOf(QueueAction.Execute.class, p.action());
        }
    }

    // =====================================================================================
    // ② 逐项求值
    // =====================================================================================

    @Nested
    @DisplayName("② 逐项求值：命中即停，不沿图传播")
    class PerEntryEvaluation {

        @Test
        @DisplayName("READY 节点：无活动任务、材料够 → Execute(该 id)")
        void readyNodeExecutes() {
            ctx.afford("A");
            QueuePlanner.Plan p = plan(queue(entry("A", 0)), ctx);

            QueuePlanner.EntryOutcome outcome = p.outcomes().get(0);
            assertEquals("A", outcome.nodeId());
            assertEquals(QueueStatus.READY, outcome.status());
            assertNull(outcome.reason(), "READY 没有阻塞原因可言，编一个只会让 UI 说假话");
            QueueAction.Execute action = assertInstanceOf(QueueAction.Execute.class, p.action());
            assertEquals("A", action.nodeId(), "Execute 的目标就是那个 READY 项");
            assertTrue(p.toRemove().isEmpty(), "没买过就不该有清理动作");
        }

        @Test
        @DisplayName("缺料项留原位：A 缺料、C 材料够 → Execute(C)，A 仍是 BLOCKED_MATERIALS 且排在前")
        void blockedItemStaysInPlaceAndLaterReadyRuns() {
            // 顺序 A、C：A 卡住，C 独立且可跑。调度器既不能干等 A，也不能把 A 挪走。
            ctx.afford("C");
            List<QueueEntry> entries = queue(entry("A", 0), entry("C", 1));

            QueuePlanner.Plan p = plan(entries, ctx);

            assertEquals("A", p.outcomes().get(0).nodeId(), "outcomes 必须与 entries 同序");
            assertEquals("C", p.outcomes().get(1).nodeId());
            assertEquals(QueueStatus.BLOCKED_MATERIALS, p.outcomes().get(0).status(),
                    "A 缺料，结论是 BLOCKED_MATERIALS（不是 READY、也不是被移除）");
            assertInstanceOf(QueueBlockReason.MissingMaterials.class, p.outcomes().get(0).reason());
            assertEquals(QueueStatus.READY, p.outcomes().get(1).status());
            assertTrue(p.toRemove().isEmpty(), "缺料项不该被移除 —— 队列是玩家的计划表");

            QueueAction.Execute action = assertInstanceOf(QueueAction.Execute.class, p.action());
            assertEquals("C", action.nodeId(), "跳过卡住的 A，执行后面独立可跑的 C");
        }

        @Test
        @DisplayName("OR 前置：B 的 any 组已被 C 满足 → B 是 READY 并被执行")
        void orPrerequisiteSatisfiedByAnotherBranch() {
            // B 的 any = [A, C]，C 已满足 → firstUnmetPrerequisite(B) == null → B 可跑。
            // A 自己还欠着前置，但那与 B 无关。
            ctx.unmet("A", "P").afford("B");
            List<QueueEntry> entries = queue(entry("A", 0), entry("B", 1));

            QueuePlanner.Plan p = plan(entries, ctx);

            assertEquals(QueueStatus.WAITING_PREREQUISITE, p.outcomes().get(0).status(),
                    "A 自身前置未满足 → WAITING_PREREQUISITE");
            QueueBlockReason.WaitingPrerequisite reason = assertInstanceOf(
                    QueueBlockReason.WaitingPrerequisite.class, p.outcomes().get(0).reason());
            assertEquals("P", reason.nodeId(), "原因里带的是「缺谁」，而不是「谁被我卡着」");
            assertEquals(QueueStatus.READY, p.outcomes().get(1).status(),
                    "B 的 any 组已被别的分支满足 → READY，不被 A 牵连");
            QueueAction.Execute action = assertInstanceOf(QueueAction.Execute.class, p.action());
            assertEquals("B", action.nodeId());
        }

        @Test
        @DisplayName("不传播阻塞：A 缺料，B 前置已满足且材料够 → B 是 READY")
        void blockingIsNotPropagatedToDescendants() {
            ctx.afford("B");
            List<QueueEntry> entries = queue(entry("A", 0), entry("B", 1));

            QueuePlanner.Plan p = plan(entries, ctx);

            assertEquals(QueueStatus.BLOCKED_MATERIALS, p.outcomes().get(0).status(), "A 缺料");
            assertEquals(QueueStatus.READY, p.outcomes().get(1).status(),
                    "B 不该因为 A 缺料而变成 WAITING_PREREQUISITE —— "
                            + "「上游被阻塞」不是「前置未满足」");
            assertNotEquals(QueueStatus.WAITING_PREREQUISITE, p.outcomes().get(1).status());
            QueueAction.Execute action = assertInstanceOf(QueueAction.Execute.class, p.action());
            assertEquals("B", action.nodeId());
        }

        @Test
        @DisplayName("节点缺失（ABSENT）→ UNREACHABLE + InvalidNode(nodeId)")
        void absentNodeIsInvalid() {
            ctx.state("ghost", NodeState.ABSENT).afford("ghost");
            QueuePlanner.Plan p = plan(queue(entry("ghost", 0)), ctx);

            assertEquals(QueueStatus.UNREACHABLE, p.outcomes().get(0).status());
            QueueBlockReason.InvalidNode reason = assertInstanceOf(
                    QueueBlockReason.InvalidNode.class, p.outcomes().get(0).reason(),
                    "「定义不存在」必须是 InvalidNode，不能与「没配方」混用");
            assertEquals("ghost", reason.nodeId(), "原因要能定位到是哪个 id 查不到");
            assertInstanceOf(QueueAction.Wait.class, p.action(),
                    "不可达项不产生任何执行动作（也不下合成单）");
        }

        @Test
        @DisplayName("节点被隔离（QUARANTINED）→ UNREACHABLE + QuarantinedNode(id, \"\")")
        void quarantinedNodeIsReportedSeparately() {
            ctx.state("q", NodeState.QUARANTINED);
            QueuePlanner.Plan p = plan(queue(entry("q", 0)), ctx);

            assertEquals(QueueStatus.UNREACHABLE, p.outcomes().get(0).status());
            QueueBlockReason.QuarantinedNode reason = assertInstanceOf(
                    QueueBlockReason.QuarantinedNode.class, p.outcomes().get(0).reason(),
                    "被隔离必须是 QuarantinedNode，不能退化成 InvalidNode");
            assertEquals("q", reason.nodeId());
            assertEquals("", reason.why(),
                    "QueueContext 不暴露隔离原因，所以用空串降级 —— 不要填「未知原因」这类假文案");
        }

        @Test
        @DisplayName("节点被禁用（DISABLED）→ UNREACHABLE + DisabledNode(id)")
        void disabledNodeIsReportedSeparately() {
            ctx.state("d", NodeState.DISABLED);
            QueuePlanner.Plan p = plan(queue(entry("d", 0)), ctx);

            assertEquals(QueueStatus.UNREACHABLE, p.outcomes().get(0).status());
            QueueBlockReason.DisabledNode reason = assertInstanceOf(
                    QueueBlockReason.DisabledNode.class, p.outcomes().get(0).reason(),
                    "「被禁用」的修复动作是打开开关，与缺失/隔离都不同");
            assertEquals("d", reason.nodeId());
            // 禁用 ≠ 已完成：绝不能顺手把它当成「已购买」而出队。
            assertTrue(p.toRemove().isEmpty(), "禁用不等于已购买，不能被静默出队");
        }

        @Test
        @DisplayName("OwnerChanged 与 not 条件不可混用：两种原因、两个不同 record 类型")
        void ownerChangedAndNotConditionAreDifferentReasons() {
            ctx.changeOwner("mine").blockPermanently("excluded");
            List<QueueEntry> entries = queue(entry("mine", 0), entry("excluded", 1));

            QueuePlanner.Plan p = plan(entries, ctx);

            assertEquals(QueueStatus.UNREACHABLE, p.outcomes().get(0).status());
            assertEquals(QueueStatus.UNREACHABLE, p.outcomes().get(1).status(),
                    "两者都是 UNREACHABLE —— 区分靠 reason，不靠 status");

            QueueBlockReason mineReason = p.outcomes().get(0).reason();
            QueueBlockReason excludedReason = p.outcomes().get(1).reason();
            assertInstanceOf(QueueBlockReason.OwnerChanged.class, mineReason,
                    "换主人是可自愈的「现在不行」");
            assertInstanceOf(QueueBlockReason.UnreachableNotCondition.class, excludedReason,
                    "not 条件成立是永久的「永远不行」");
            assertNotEquals(mineReason.getClass(), excludedReason.getClass(),
                    "把这两类合并，等于把「等一会儿」显示成「永远别等」");
        }

        @Test
        @DisplayName("非所有者入队：addedBy=B、ownerAtEnqueue=A、所有者未变 → 正常执行")
        void queuedByNonOwnerStillRuns() {
            // 有权限的玩家（B）替所有者（A）排队，是完全合法的任务。
            // 若内核拿 addedBy 去比所有者，这一项会被永久误判成「换主人了」。
            UUID userB = UUID.randomUUID();
            UUID userA = UUID.randomUUID();
            QueueEntry e = entry("A-locked", 0, userB, userA);
            ctx.afford("A-locked");

            QueuePlanner.Plan p = plan(queue(e), ctx);

            assertEquals(QueueStatus.READY, p.outcomes().get(0).status(),
                    "addedBy ≠ 所有者 不是阻塞条件");
            QueueAction.Execute action = assertInstanceOf(QueueAction.Execute.class, p.action());
            assertEquals("A-locked", action.nodeId());
            // 内核传给上下文的必须是整个队列项（实现方要拿 ownerAtEnqueue 去比当前所有者）。
            assertEquals(e, ctx.lastOwnerChangedQuery,
                    "ownerChanged 必须收到整项，否则实现方只能拿到 nodeId、无法比较所有者");
            assertEquals(userA, ctx.lastOwnerChangedQuery.ownerAtEnqueue(),
                    "比较对象是 ownerAtEnqueue（A），不是 addedBy（B）");
            assertEquals(userB, ctx.lastOwnerChangedQuery.addedBy(), "addedBy 只作审计用");
        }

        @Test
        @DisplayName("所有者变更 → UNREACHABLE + OwnerChanged，且该项仍留在 outcomes 里")
        void ownerChangedBlocksButKeepsTheEntry() {
            ctx.changeOwner("A").afford("A");
            QueuePlanner.Plan p = plan(queue(entry("A", 0)), ctx);

            assertEquals(QueueStatus.UNREACHABLE, p.outcomes().get(0).status());
            assertInstanceOf(QueueBlockReason.OwnerChanged.class, p.outcomes().get(0).reason());
            assertEquals(1, p.outcomes().size(), "阻塞项不许被移除：留着、标红、说清原因");
            assertEquals("A", p.outcomes().get(0).nodeId());
            assertTrue(p.toRemove().isEmpty(),
                    "阻塞不是清理理由 —— 队列是玩家的计划表，擅自删等于替玩家做决定");
            assertInstanceOf(QueueAction.Wait.class, p.action());
        }

        @Test
        @DisplayName("所有者在材料之前判定：材料也够也不会放行（资格优先于库存）")
        void ownerCheckComesBeforeMaterials() {
            // 同时满足「换主人」与「材料够」时必须是 OwnerChanged，
            // 且命中即停：不再问前置/材料（日志里不该出现 canAffordNow）。
            ctx.changeOwner("A").afford("A");
            plan(queue(entry("A", 0)), ctx);

            assertTrue(ctx.has("ownerChanged"));
            assertFalse(ctx.has("canAffordNow"), "换了主人就不必再算买不买得起");
            assertFalse(ctx.has("missingFor"), "连缺口都不该展开");
            assertFalse(ctx.has("firstUnmetPrerequisite"), "not 条件/前置也不再问");
        }
    }

    // =====================================================================================
    // ③ 决策顺序
    // =====================================================================================

    @Nested
    @DisplayName("③ 决策顺序")
    class DecisionOrder {

        @Test
        @DisplayName("已购自动出队：toRemove 含 A、action 是 Remove([A])")
        void purchasedIsRemovedFirst() {
            ctx.purchase("A").afford("A");
            QueuePlanner.Plan p = plan(queue(entry("A", 0)), ctx);

            assertEquals(List.of("A"), p.toRemove(), "已购项进 toRemove");
            QueueAction.Remove remove = assertInstanceOf(QueueAction.Remove.class, p.action());
            assertEquals(List.of("A"), remove.nodeIds(), "动作里也带上同一份清单");
            assertEquals(QueueStatus.READY, p.outcomes().get(0).status(),
                    "占位 READY：它确实没有阻塞原因，但不代表可执行");
            assertNull(p.outcomes().get(0).reason());
        }

        @Test
        @DisplayName("清理优先于执行：同轮里既已购又有 READY 时先 Remove")
        void removeBeatsExecute() {
            ctx.purchase("A").afford("B");
            QueuePlanner.Plan p = plan(queue(entry("A", 0), entry("B", 1)), ctx);

            assertEquals(List.of("A"), p.toRemove());
            assertInstanceOf(QueueAction.Remove.class, p.action(),
                    "先清理再干活 —— 每轮只做一个动作");
        }

        @Test
        @DisplayName("活动项已购：不出队，仍按 CRAFTING 求值（isActive 优先）")
        void activeCraftIsNotRemovedEvenIfPurchased() {
            // 这一单刚结算完、回调还没清槽。此刻删掉队列项，回调回来就没地方报「完成了」。
            ctx.active(new ActiveCraft("A", "minecraft:iron_ingot", 16L, false))
                    .purchase("A").afford("A");
            QueuePlanner.Plan p = plan(queue(entry("A", 0)), ctx);

            assertTrue(p.toRemove().isEmpty(), "活动项即使已购也不能出队");
            assertEquals(QueueStatus.CRAFTING, p.outcomes().get(0).status());
            assertNull(p.outcomes().get(0).reason());
            assertInstanceOf(QueueAction.Wait.class, p.action(), "活动槽占着 → 等");
            assertFalse(ctx.has("isPurchased"),
                    "isActive 已在前面短路，根本不该去问「买过没有」");
        }

        @Test
        @DisplayName("活动任务优先级：前置/材料/所有者全不满足，status 仍是 CRAFTING 且不做任何推导")
        void activeCraftOutranksAllLocalConditions() {
            // 外部事实优先：AE2 那边真有一单在跑，不能被本地重算覆盖成
            // WAITING_PREREQUISITE / BLOCKED_MATERIALS / UNREACHABLE。
            ctx.active(new ActiveCraft("A", "minecraft:gold_ingot", 8L, false))
                    .unmet("A", "P")
                    .changeOwner("A")
                    .gap("A", req("minecraft:iron_ingot", 16L));
            // 注意 affordable 没打开 → 材料也不够；ownerChangedIds 命中 → 所有者也不对。

            QueuePlanner.Plan p = plan(queue(entry("A", 0)), ctx);
            QueuePlanner.EntryOutcome outcome = p.outcomes().get(0);

            assertEquals(QueueStatus.CRAFTING, outcome.status(),
                    "活动项只报「正在合成」，其余条件一律不推导");
            assertNull(outcome.reason(), "CRAFTING 没有阻塞原因");
            assertEquals(2, ctx.callLog.size(),
                    "整个求值只有 globalPause + activeCraft 两次查询，实测：" + ctx.callLog);
            assertEquals(List.of("globalPause", "activeCraft"), ctx.callLog,
                    "活动项不做普通推导：不查节点形态/所有者/前置/材料");
            assertInstanceOf(QueueAction.Wait.class, p.action());
        }

        @Test
        @DisplayName("取消中（CANCEL_REQUESTED）：只有这一项时 → Wait，绝不提交下一单")
        void cancelRequestedStillOccupiesTheSlot() {
            ctx.active(new ActiveCraft("A", "minecraft:iron_ingot", 16L, true))
                    .gap("A", req("minecraft:netherite_ingot", 1L))
                    .craftable("minecraft:netherite_ingot");
            QueuePlanner.Plan p = plan(queue(entry("A", 0)), ctx);

            assertEquals(QueueStatus.CANCEL_REQUESTED, p.outcomes().get(0).status(),
                    "已发取消但未收回调 → CANCEL_REQUESTED（不是已取消）");
            QueueAction.Wait wait = assertInstanceOf(QueueAction.Wait.class, p.action(),
                    "退款未确认前既不下单也不执行");
            assertEquals(new QueueAction.Wait(), wait, "动作就是「什么都不做」");
        }

        @Test
        @DisplayName("取消期间禁止下单：A 取消中、B 材料够 → 绝不 Craft，也绝不 Execute(A)")
        void cancellingBlocksCraftingAndSelfExecution() {
            // 退款闸门（AUTO_UPGRADE_QUEUE_DESIGN §5.3）：取消未确认期间材料不可重新计入，
            // 所以绝不能为任何缺口下合成单。这条与 ③-2/③-3 的先后无关，恒成立。
            ctx.active(new ActiveCraft("A", "minecraft:iron_ingot", 16L, true))
                    .afford("B")
                    .gap("A", req("minecraft:netherite_ingot", 1L))
                    .craftable("minecraft:netherite_ingot");
            List<QueueEntry> entries = queue(entry("A", 0), entry("B", 1));

            QueuePlanner.Plan p = plan(entries, ctx);

            assertEquals(QueueStatus.CANCEL_REQUESTED, p.outcomes().get(0).status());
            assertFalse(p.action() instanceof QueueAction.Craft,
                    "取消期间绝不允许下合成单 —— 材料可能还在 CPU 里、可能在退回的路上、可能取消失败");
            assertFalse(p.action() instanceof QueueAction.Execute
                            && ((QueueAction.Execute) p.action()).nodeId().equals("A"),
                    "活动项 A 自己绝不可能被 Execute（它还在等回调）");
            assertFalse(ctx.has("canCraft"),
                    "活动槽非空时根本不该去逐项试算能不能造");
        }

        @Test
        @DisplayName("取消中 + 另一项 READY：活动槽占用期间连 Execute 都不做，必须 Wait")
        void cancelRequestedBlocksExecuteOfOtherReadyItems() {
            // 【2026-12-01 修正后的规格】
            //
            // 曾经的实现把「第一个 READY → Execute」排在「active != null → Wait」之前，
            // 于是 A 取消中、B 材料够时返回 Execute(B)。这条偏差被本用例原先以
            // 「⚠ 行为记录」的形式钉住，现在 main 侧已把两支顺序调换，断言随之收紧。
            //
            // 为什么 Execute 也必须等（不能只禁 Craft）：
            // Execute 的语义是「扣 ME 网络的料并写等级」，它会改同一份库存；
            // 而取消中的 A 正由 AE2 退还材料（中间产物稍后由 CPU 的 storeItems dump 回网）。
            // 两条账同 tick 改同一份库存，扣减/退还顺序不确定，玩家会看到「取消 A 后材料对不上」。
            // 依据 AUTO_UPGRADE_QUEUE_DESIGN.md §5.4 的串行策略。
            //
            // 不会永久卡死：取消是两段式的，权威回调（jobStateChange）必定到达并清空活动槽，
            // 下一轮 B 自然可以被执行。
            ctx.active(new ActiveCraft("A", "minecraft:iron_ingot", 16L, true))
                    .afford("B");
            List<QueueEntry> entries = queue(entry("A", 0), entry("B", 1));

            QueuePlanner.Plan p = plan(entries, ctx);

            // 状态标签仍然如实反映两项各自的处境：
            assertEquals(QueueStatus.CANCEL_REQUESTED, p.outcomes().get(0).status());
            assertEquals(QueueStatus.READY, p.outcomes().get(1).status());
            // 但动作必须是 Wait：活动槽还没释放，这一轮什么都不做。
            assertInstanceOf(QueueAction.Wait.class, p.action(),
                    "活动槽占用期间不得 Execute 其他 READY 项（Execute 会扣 ME 材料）");
        }

        @Test
        @DisplayName("CPU 冷却中 → Wait；冷却关掉后同一状态 → Craft")
        void cpuCoolingDownGatesCrafting() {
            ctx.gap("A", req("minecraft:iron_ingot", 16L))
                    .craftable("minecraft:iron_ingot")
                    .cooling();
            List<QueueEntry> entries = queue(entry("A", 0));

            QueuePlanner.Plan cooling = plan(entries, ctx);
            assertEquals(QueueStatus.BLOCKED_MATERIALS, cooling.outcomes().get(0).status(),
                    "冷却不改变该项的状态 —— 它是全局闸门，不是每项的阻塞原因");
            assertInstanceOf(QueueAction.Wait.class, cooling.action(),
                    "CPU 冷却期间连合成单都不下");
            assertFalse(ctx.has("canCraft"), "闸门挡住时不该去逐项试算能不能造");

            ctx.cpuCoolingDown = false;
            QueuePlanner.Plan warm = plan(entries, ctx);
            QueueAction.Craft craft = assertInstanceOf(QueueAction.Craft.class, warm.action(),
                    "冷却结束后同一状态就产出合成单");
            assertEquals("A", craft.nodeId(), "合成单要挂回那一行（UI 靠它显示正在造什么）");
            assertEquals(req("minecraft:iron_ingot", 16L), craft.gap(),
                    "合成单必须带数量：缺多少就造多少");
        }

        @Test
        @DisplayName("BLOCKED_RECIPE 不因单个缺口判死：还有可合成缺口 → Craft，状态仍 BLOCKED_MATERIALS")
        void oneCraftableGapKeepsTheItemActionable() {
            // 缺铁锭 ×16（能造）与神秘锭 ×2（造不出来）。有出路 → 先造铁锭。
            ItemRequirement iron = req("minecraft:iron_ingot", 16L);
            ItemRequirement mystery = req("voidcore:mystery_ingot", 2L);
            ctx.gap("A", iron, mystery).craftable("minecraft:iron_ingot");

            QueuePlanner.Plan p = plan(queue(entry("A", 0)), ctx);

            QueueAction.Craft craft = assertInstanceOf(QueueAction.Craft.class, p.action());
            assertEquals("A", craft.nodeId());
            assertEquals(iron, craft.gap(), "为第一个可合成缺口下单，而不是那个造不出来的");
            assertEquals(QueueStatus.BLOCKED_MATERIALS, p.outcomes().get(0).status(),
                    "材料还没到手（只是正在造），状态必须保持 BLOCKED_MATERIALS；"
                            + "标成 CRAFTING 是错的（那是 ActiveCraft 的语义）");
            assertFalse(p.outcomes().get(0).reason() instanceof QueueBlockReason.MissingRecipe,
                    "只要还有一条出路，就不能改写成「缺配方」");
        }

        @Test
        @DisplayName("全部缺口都不可合成 → 该项被改写成 BLOCKED_RECIPE + MissingRecipe，动作 Wait")
        void allGapsUncraftableBecomesBlockedRecipe() {
            ItemRequirement iron = req("minecraft:iron_ingot", 16L);
            ItemRequirement mystery = req("voidcore:mystery_ingot", 2L);
            ctx.gap("A", iron, mystery); // craftableItemIds 默认空 → 一个都造不出来

            QueuePlanner.Plan p = plan(queue(entry("A", 0)), ctx);

            assertEquals(QueueStatus.BLOCKED_RECIPE, p.outcomes().get(0).status(),
                    "求值阶段只问库存，BLOCKED_RECIPE 是决策阶段就地改写的产物");
            QueueBlockReason.MissingRecipe reason = assertInstanceOf(
                    QueueBlockReason.MissingRecipe.class, p.outcomes().get(0).reason(),
                    "改写时原因也必须换成 MissingRecipe，否则 UI 还会显示「缺材料」");
            assertEquals("minecraft:iron_ingot", reason.itemId(),
                    "带第一个不可合成缺口的 id（玩家要拿它去样板终端里搜）");
            assertInstanceOf(QueueAction.Wait.class, p.action(),
                    "造不出来就不下单，等人工干预");
        }

        @Test
        @DisplayName("③-5 遍历所有缺料项：前一项全不可造也不拖住后一项下单")
        void uncraftableItemDoesNotBlockLaterCrafting() {
            // 只看「第一个 BLOCKED_MATERIALS」就 Wait，等于让缺配方的项拖住整条队列。
            ctx.gap("A", req("voidcore:mystery_ingot", 2L))
                    .gap("B", req("minecraft:iron_ingot", 16L))
                    .craftable("minecraft:iron_ingot");
            List<QueueEntry> entries = queue(entry("A", 0), entry("B", 1));

            QueuePlanner.Plan p = plan(entries, ctx);

            assertEquals(QueueStatus.BLOCKED_RECIPE, p.outcomes().get(0).status(),
                    "A 全部缺口不可造 → 单独改写成 BLOCKED_RECIPE");
            assertEquals(QueueStatus.BLOCKED_MATERIALS, p.outcomes().get(1).status(),
                    "B 仍在求值阶段的状态（它马上要下单）");
            QueueAction.Craft craft = assertInstanceOf(QueueAction.Craft.class, p.action());
            assertEquals("B", craft.nodeId(), "为后面那个还有出路的项下单");
            assertEquals("minecraft:iron_ingot", craft.gap().itemId());
        }
    }
}
