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
 *   <li><b>③ 决策优先级</b>：清理 &gt; 有活动任务（等）&gt; 第一个 READY（Execute）
 *       &gt; 为缺口下一张合成单（CPU 空闲时）/ 标 WAITING_CPU（CPU 全忙时）；</li>
 *   <li><b>缺口逐项可行动、状态整项</b>：只要还有一个可合成缺口就 {@link QueueAction.Craft}，
 *       全部不可合成才把该 outcome 就地改写成 {@link QueueStatus#BLOCKED_RECIPE}；</li>
 *   <li><b>下单口径 ≠ 显示口径</b>：下单选 ME 侧缺口（{@code craftGapsFor}），
 *       显示与状态仍用展示缺口（{@code missingFor}）；退避中的缺口先跳过，
 *       绝不被读成「缺配方」。</li>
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
        @DisplayName("CPU 冷却中 → Wait 且标 WAITING_CPU；冷却关掉后同一状态 → Craft")
        void cpuCoolingDownGatesCrafting() {
            // 【2026-12 修正后的规格】
            //
            // 旧实现：冷却时直接 return Wait，连缺口都不扫，于是这一项被显示成
            // 「缺材料」而实际它在等 CPU —— 面板无法区分「等一等就好」与「必须去装样板」。
            // 现在：冷却时仍扫缺口，把<b>确有可合成缺口</b>的项标成 WAITING_CPU，
            // 展示缺口原样保留（见 noFreeCpuMarksWaitingCpuAndKeepsDisplayGaps）。
            ctx.gap("A", req("minecraft:iron_ingot", 16L))
                    .craftable("minecraft:iron_ingot")
                    .cooling();
            List<QueueEntry> entries = queue(entry("A", 0));

            QueuePlanner.Plan cooling = plan(entries, ctx);
            assertEquals(QueueStatus.WAITING_CPU, cooling.outcomes().get(0).status(),
                    "有可合成缺口但没有空闲 CPU → 该项标 WAITING_CPU");
            assertInstanceOf(QueueAction.Wait.class, cooling.action(),
                    "CPU 冷却期间连合成单都不下");
            assertTrue(ctx.has("canCraft"),
                    "闸门挡住时仍要扫一遍缺口 —— 否则无法区分「等 CPU」与「缺配方」");

            ctx.cpuCoolingDown = false;
            QueuePlanner.Plan warm = plan(entries, ctx);
            QueueAction.Craft craft = assertInstanceOf(QueueAction.Craft.class, warm.action(),
                    "冷却结束后同一状态就产出合成单");
            assertEquals("A", craft.nodeId(), "合成单要挂回那一行（UI 靠它显示正在造什么）");
            assertEquals(req("minecraft:iron_ingot", 16L), craft.gap(),
                    "合成单必须带数量：缺多少就造多少");
            assertEquals(QueueStatus.BLOCKED_MATERIALS, warm.outcomes().get(0).status(),
                    "真正下单后状态回到缺材料（材料还没到手，只是正在造）");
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

        @Test
        @DisplayName("★★ 下单用「下单口径」，显示仍用「展示口径」：两者不同时必须按 ME 侧下单")
        void craftUsesMeGapsWhileDisplayKeepsDisplayGaps() {
            // 【这是本轮修正要钉住的那个 bug】
            //
            // 展示口径（missingFor）是「背包 / ME 各算一份取缺口更小的那条」——
            // 玩家看到「还差 4 个铜锭」时那是对的。但合成单只能消耗 ME 网络里的材料：
            // 背包里那几个不会被合成单用掉。
            //
            // 场景：展示口径说「只缺 4 个」，而 ME 侧其实缺 16 个。
            // 旧实现（用展示口径下单）会为 4 个下单一 —— 造不够，下一轮再来一次。
            ItemRequirement displayOnly = req("minecraft:copper_ingot", 4L);
            ItemRequirement meOnly = req("minecraft:copper_ingot", 16L);
            ctx.gap("A", displayOnly)
                    .craftGaps("A", meOnly)
                    .craftable("minecraft:copper_ingot");

            QueuePlanner.Plan p = plan(queue(entry("A", 0)), ctx);

            QueueAction.Craft craft = assertInstanceOf(QueueAction.Craft.class, p.action(),
                    "有可合成缺口就必须下单 —— 展示口径说「不缺」也不该让这一项停摆");
            assertEquals(meOnly, craft.gap(),
                    "下单量必须来自下单口径（ME 侧 16），不是展示口径（4）");

            // 显示侧没有被污染：reason 里仍然是展示口径那份清单。
            QueuePlanner.EntryOutcome outcome = p.outcomes().get(0);
            assertEquals(QueueStatus.BLOCKED_MATERIALS, outcome.status(),
                    "材料还没到手（只是正在造），状态必须保持 BLOCKED_MATERIALS");
            QueueBlockReason.MissingMaterials reason = assertInstanceOf(
                    QueueBlockReason.MissingMaterials.class, outcome.reason());
            assertEquals(List.of(displayOnly), reason.gaps(),
                    "玩家看到的缺口必须是展示口径（他自己缺 4 个），不能换成 AE2 的内部口径");
        }

        @Test
        @DisplayName("★★ 展示口径有缺口但 ME 侧不缺（背包能补齐）→ 不下单，也不误报缺配方")
        void displayGapButNoMeGapDoesNotCraft() {
            // 背包里的材料让这一项「展示上」缺一点，但 ME 侧完全不缺
            // （planForMe 的缺口清单为空）。此时为该缺口下合成单会多造一份，
            // 而把它读成「缺配方」更是纯粹的误导（样板明明在）。
            ItemRequirement displayOnly = req("minecraft:copper_ingot", 4L);
            ctx.gap("A", displayOnly)
                    .craftGaps("A")               // ME 侧没有缺口
                    .craftable("minecraft:copper_ingot");

            QueuePlanner.Plan p = plan(queue(entry("A", 0)), ctx);

            assertEquals(QueueStatus.BLOCKED_MATERIALS, p.outcomes().get(0).status(),
                    "展示口径仍有缺口 → 状态不变（面板继续显示玩家真实的处境）");
            assertInstanceOf(QueueAction.Wait.class, p.action(),
                    "ME 侧不缺就不该下单");
            assertFalse(p.outcomes().get(0).reason() instanceof QueueBlockReason.MissingRecipe,
                    "「ME 侧不用造」绝不等于「造不出来」—— 那是缺配方，玩家会去查一个不存在的样板问题");
        }

        @Test
        @DisplayName("★★ 第一个缺口退避中 → 跳过它，为同一项的下一个可造缺口下单")
        void coolingGapIsSkippedAndNextGapIsUsed() {
            // 退避是按「队列项 + 物品」记账的。若把它做成整项一个布尔，
            // 「第一个缺口在退避」就会整项跳过 —— 包括那个从没失败过、本来能造的缺口。
            ItemRequirement cooling = req("minecraft:iron_ingot", 16L);
            ItemRequirement ok = req("minecraft:gold_ingot", 8L);
            ctx.gap("A", cooling, ok)
                    .craftable("minecraft:iron_ingot", "minecraft:gold_ingot")
                    .coolingGap("A", "minecraft:iron_ingot");

            QueuePlanner.Plan p = plan(queue(entry("A", 0)), ctx);

            QueueAction.Craft craft = assertInstanceOf(QueueAction.Craft.class, p.action(),
                    "退避中的缺口要跳过并扫描后续项，而不是整项放弃");
            assertEquals(ok, craft.gap(),
                    "为第一个<b>不在退避中</b>的可合成缺口下单");
            assertEquals(QueueStatus.BLOCKED_MATERIALS, p.outcomes().get(0).status(),
                    "状态不变：材料确实还没到，只是先在造另一件");
        }

        @Test
        @DisplayName("★★ 全部缺口都在退避中 → Wait，但绝不改写成 BLOCKED_RECIPE")
        void allGapsCoolingWaitsWithoutClaimingMissingRecipe() {
            // 退避是「暂时性失败」，不是「造不出来」。若把它算成不可合成，
            // 这一项会被改写成 BLOCKED_RECIPE —— 玩家去样板终端里会找到样板，
            // 那句「缺配方」就成了纯粹的误导。
            ItemRequirement a = req("minecraft:iron_ingot", 16L);
            ItemRequirement b = req("minecraft:gold_ingot", 8L);
            ctx.gap("A", a, b)
                    .craftable("minecraft:iron_ingot", "minecraft:gold_ingot")
                    .coolingGap("A", "minecraft:iron_ingot")
                    .coolingGap("A", "minecraft:gold_ingot");

            QueuePlanner.Plan p = plan(queue(entry("A", 0)), ctx);

            assertEquals(QueueStatus.BLOCKED_MATERIALS, p.outcomes().get(0).status(),
                    "全在退避 → 状态保持缺材料（等退避结束），不改写");
            assertFalse(p.outcomes().get(0).reason() instanceof QueueBlockReason.MissingRecipe,
                    "退避中 ≠ 缺配方");
            assertInstanceOf(QueueAction.Wait.class, p.action(),
                    "退避期间不下单（再发一次计算只会重复同一次失败）");
        }

        @Test
        @DisplayName("★ 无空闲 CPU → 有可造缺口的项标 WAITING_CPU 且保留展示缺口，不误报缺配方")
        void noFreeCpuMarksWaitingCpuAndKeepsDisplayGaps() {
            // 旧实现：cpuCoolingDown() 为真时直接 return Wait，连缺口都不扫。
            // 结果是「在等 CPU」与「缺口造不出来」在面板上完全无法区分。
            ItemRequirement iron = req("minecraft:iron_ingot", 16L);
            ctx.gap("A", iron)
                    .craftable("minecraft:iron_ingot")
                    .cooling();

            QueuePlanner.Plan p = plan(queue(entry("A", 0)), ctx);

            QueuePlanner.EntryOutcome outcome = p.outcomes().get(0);
            assertEquals(QueueStatus.WAITING_CPU, outcome.status(),
                    "有可合成缺口但没有空闲 CPU → WAITING_CPU（不是 BLOCKED_MATERIALS，更不是缺配方）");
            QueueBlockReason.MissingMaterials reason = assertInstanceOf(
                    QueueBlockReason.MissingMaterials.class, outcome.reason(),
                    "reason 仍是展示缺口 —— 玩家缺什么这件事没有因为等 CPU 而改变");
            assertEquals(List.of(iron), reason.gaps(), "展示缺口原样保留");
            assertInstanceOf(QueueAction.Wait.class, p.action(),
                    "没有 CPU 就不下发合成单");
        }

        @Test
        @DisplayName("★ 无空闲 CPU 时：缺配方的项仍报 BLOCKED_RECIPE，不被涂成 WAITING_CPU")
        void noFreeCpuStillReportsMissingRecipeForUncraftableGaps() {
            // WAITING_CPU 只能标在「确有可合成缺口」的项上。把全局闸门无条件写成每项状态，
            // 会让「前置没满足 / 造不出来」的项都被说成「在等 CPU」——
            // 而那三种处境的修复动作完全不同。
            ctx.gap("A", req("voidcore:mystery_ingot", 2L))     // 造不出来
                    .gap("B", req("minecraft:iron_ingot", 16L)) // 能造，但在等 CPU
                    .craftable("minecraft:iron_ingot")
                    .cooling();
            List<QueueEntry> entries = queue(entry("A", 0), entry("B", 1));

            QueuePlanner.Plan p = plan(entries, ctx);

            assertEquals(QueueStatus.BLOCKED_RECIPE, p.outcomes().get(0).status(),
                    "A 的缺口造不出来 → 缺配方，与 CPU 忙不忙无关");
            assertEquals(QueueStatus.WAITING_CPU, p.outcomes().get(1).status(),
                    "B 只差一台空闲 CPU");
        }

        @Test
        @DisplayName("★ 无空闲 CPU 时 READY 项照常 Execute（Execute 不占合成 CPU）")
        void noFreeCpuDoesNotBlockReadyExecute() {
            // Execute 会扣 ME 材料，但它不占 AE2 的合成 CPU。
            // 让它跟着一起等，等于用「没有 CPU」拖住一次本来就能完成的购买。
            ctx.afford("A").cooling();
            QueuePlanner.Plan p = plan(queue(entry("A", 0)), ctx);

            QueueAction.Execute execute = assertInstanceOf(QueueAction.Execute.class, p.action(),
                    "CPU 闸门排在 Execute 之后");
            assertEquals("A", execute.nodeId());
            assertFalse(ctx.has("canCraft"),
                    "轮不到扫描缺口就返回了（第一个 READY 已经在 ③-3 命中）");
        }
    }

    // =====================================================================================
    // ④ 物质转化端口：独立原因，不得伪装成「等前置 matter_conversion_port」
    // =====================================================================================

    @Nested
    @DisplayName("④ 缺物质转化端口：独立原因、不伪装前置")
    class MatterPortBlock {

        @Test
        @DisplayName("缺端口 → WAITING_PREREQUISITE + MissingMatterPort(研究节点)，不是 WaitingPrerequisite")
        void missingPortIsIndependentReason() {
            ctx.missingPort("matter_port_item");
            QueuePlanner.Plan p = plan(queue(entry("matter_port_item", 0)), ctx);

            QueuePlanner.EntryOutcome outcome = p.outcomes().get(0);
            assertEquals(QueueStatus.WAITING_PREREQUISITE, outcome.status(),
                    "缺端口是「等外部条件」，与升级前置同归等待，但原因必须分开");
            QueueBlockReason.MissingMatterPort reason = assertInstanceOf(
                    QueueBlockReason.MissingMatterPort.class, outcome.reason(),
                    "缺端口必须是独立的 MissingMatterPort");
            assertEquals("matter_port_item", reason.nodeId(),
                    "原因带的是研究节点 id，不是方块 matter_conversion_port");
            assertFalse(outcome.reason() instanceof QueueBlockReason.WaitingPrerequisite,
                    "绝不能伪装成「等前置」—— matter_conversion_port 不是可购买的升级节点");
            assertInstanceOf(QueueAction.Wait.class, p.action(),
                    "缺端口不下合成单、不执行");
        }

        @Test
        @DisplayName("升级前置未满足优先于缺端口：先报 WaitingPrerequisite(真实前置)")
        void unmetUpgradePrerequisiteWinsOverMissingPort() {
            // 同一研究节点：既有真实未满足的升级前置，又缺端口。
            // 真实前置（GroupNotSatisfied）优先；缺端口不得抢先报告。
            ctx.unmet("matter_port_item", "era2_entry").missingPort("matter_port_item");
            QueuePlanner.Plan p = plan(queue(entry("matter_port_item", 0)), ctx);

            QueueBlockReason.WaitingPrerequisite reason = assertInstanceOf(
                    QueueBlockReason.WaitingPrerequisite.class, p.outcomes().get(0).reason(),
                    "真实未满足的升级前置应优先，缺端口不得抢先");
            assertEquals("era2_entry", reason.nodeId());
        }

        @Test
        @DisplayName("缺端口文案不出现「等前置 matter_conversion_port」")
        void descriptionNeverAimsAtBuyingPortAsPrerequisite() {
            String text = dev.voidcore.upgrade.net.QueueWireMapper.describeReason(
                    new QueueBlockReason.MissingMatterPort("matter_port_item"));
            assertFalse(text.contains("matter_conversion_port"),
                    "文案不能把方块当成可购买的节点：" + text);
            assertFalse(text.contains("等前置"),
                    "不能显示成「等前置（买下它就能推进）」：" + text);
            assertTrue(text.contains("端口"),
                    "必须明确告诉玩家缺的是物质转化端口：" + text);
        }

        @Test
        @DisplayName("默认世界（不缺端口）不会产出 MissingMatterPort")
        void noMissingPortNoReason() {
            ctx.afford("matter_port_item");
            QueuePlanner.Plan p = plan(queue(entry("matter_port_item", 0)), ctx);
            assertEquals(QueueStatus.READY, p.outcomes().get(0).status());
            assertFalse(p.outcomes().get(0).reason() instanceof QueueBlockReason.MissingMatterPort);
        }
    }

    // =====================================================================================
    // ⑤ 时代三入口实际联系度准入：独立原因、命中即停、恢复后按正常顺序执行/合成
    // =====================================================================================

    @Nested
    @DisplayName("⑤ 时代三入口实际联系度准入")
    class ActualContactAdmission {

        @Test
        @DisplayName("低联系度：即便可支付且可合成也只报 WAITING_PREREQUISITE + ActualContactTooLow，不触及下游查询")
        void lowContactBlocksBeforePaymentAndCraftQueries() {
            ctx.contactTooLow("era3_entry")
                    .afford("era3_entry")
                    .gap("era3_entry", req("minecraft:iron_ingot", 16L))
                    .craftable("minecraft:iron_ingot");

            QueuePlanner.Plan p = plan(queue(entry("era3_entry", 0)), ctx);

            QueuePlanner.EntryOutcome outcome = p.outcomes().get(0);
            assertEquals(QueueStatus.WAITING_PREREQUISITE, outcome.status(),
                    "联系度不足是可自愈等待，归 WAITING_PREREQUISITE");
            QueueBlockReason.ActualContactTooLow reason = assertInstanceOf(
                    QueueBlockReason.ActualContactTooLow.class, outcome.reason(),
                    "必须产出独立的 ActualContactTooLow，而不是伪装成等某个前置节点");
            assertEquals("era3_entry", reason.nodeId(), "原因携带的是时代三入口节点 id");
            assertFalse(outcome.reason() instanceof QueueBlockReason.WaitingPrerequisite,
                    "不得把联系度门槛伪装成 WaitingPrerequisite");
            assertInstanceOf(QueueAction.Wait.class, p.action(),
                    "低联系度命中后不执行、不下合成单");

            assertTrue(ctx.has("actualContactTooLow"), "planner 必须询问新门槛");
            int prereqAt = ctx.callLog.indexOf("firstUnmetPrerequisite");
            int contactAt = ctx.callLog.indexOf("actualContactTooLow");
            assertTrue(prereqAt >= 0 && contactAt > prereqAt,
                    "实际联系度门槛应排在普通前置检查之后，实际调用日志：" + ctx.callLog);
            for (String downstream : new String[] {
                    "missingMatterPort", "canAffordNow", "missingFor",
                    "craftGapsFor", "craftRetryReady", "canCraft"}) {
                assertFalse(ctx.has(downstream),
                        "低联系度命中即停，不得触及支付/缺料/合成查询：" + downstream);
            }
        }

        @Test
        @DisplayName("低联系度只阻塞该项，不牵连同轮后面的 READY 项")
        void lowContactDoesNotBlockOtherReadyItems() {
            ctx.contactTooLow("era3_entry").afford("other");

            QueuePlanner.Plan p = plan(
                    queue(entry("era3_entry", 0), entry("other", 1)), ctx);

            assertEquals(QueueStatus.WAITING_PREREQUISITE, p.outcomes().get(0).status());
            assertInstanceOf(QueueBlockReason.ActualContactTooLow.class,
                    p.outcomes().get(0).reason());
            assertEquals(QueueStatus.READY, p.outcomes().get(1).status());
            QueueAction.Execute execute = assertInstanceOf(
                    QueueAction.Execute.class, p.action());
            assertEquals("other", execute.nodeId(), "联系度门槛不得传播成整队阻塞");
        }

        @Test
        @DisplayName("联系度恢复后按正常顺序：可支付 → Execute，缺料可合成 → Craft")
        void contactRecoveryRestoresExecuteAndCraftOrder() {
            FakeQueueContext recoveredExecute = new FakeQueueContext().afford("era3_entry");
            QueuePlanner.Plan executed = plan(queue(entry("era3_entry", 0)), recoveredExecute);
            assertEquals(QueueStatus.READY, executed.outcomes().get(0).status());
            assertNull(executed.outcomes().get(0).reason());
            QueueAction.Execute execute = assertInstanceOf(
                    QueueAction.Execute.class, executed.action(),
                    "门槛恢复后，可支付项应按正常顺序 Execute");
            assertEquals("era3_entry", execute.nodeId());

            FakeQueueContext recoveredCraft = new FakeQueueContext()
                    .gap("era3_entry", req("minecraft:iron_ingot", 16L))
                    .craftable("minecraft:iron_ingot");
            QueuePlanner.Plan crafted = plan(queue(entry("era3_entry", 0)), recoveredCraft);
            assertEquals(QueueStatus.BLOCKED_MATERIALS, crafted.outcomes().get(0).status());
            QueueAction.Craft craft = assertInstanceOf(
                    QueueAction.Craft.class, crafted.action(),
                    "门槛恢复后，缺料且可合成项应按正常顺序 Craft");
            assertEquals("era3_entry", craft.nodeId());
            assertEquals("minecraft:iron_ingot", craft.gap().itemId());
        }

        @Test
        @DisplayName("稳定文案说明 100% 联系度门槛且不拼接变化中的实际 double")
        void stableDescriptionAvoidsDynamicDouble() {
            QueueBlockReason.ActualContactTooLow reason =
                    new QueueBlockReason.ActualContactTooLow("era3_entry");
            String text = dev.voidcore.upgrade.net.QueueWireMapper.describeReason(reason);

            assertFalse(text.isBlank(), "原因文案不能为空");
            assertTrue(text.contains("联系度"), "文案应明确联系度门槛：" + text);
            assertTrue(text.contains("100%"), "文案应给出稳定门槛 100%：" + text);
            assertTrue(text.contains("era3_entry"), "文案应能定位入口节点：" + text);
            assertEquals(text, dev.voidcore.upgrade.net.QueueWireMapper.describeReason(
                            new QueueBlockReason.ActualContactTooLow("era3_entry")),
                    "同一原因的文案必须稳定，不能拼入变化中的实际联系度 double");
            assertFalse(text.contains("等前置"), "不得伪装成等某个可购买的前置节点：" + text);
        }
    }
}
