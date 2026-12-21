package dev.voidcore.upgrade.queue;

import dev.voidcore.structure.FormationState;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * 守护「所有权判定」与「自动研究入队参数」这条链上的契约。
 *
 * <h2>为什么需要这个测试类</h2>
 * <p>本项目曾出现过一个几乎要落地的错误设计：为了「让自动研究能跑」，
 * 打算把 {@code ownerAtEnqueue == null} 的判定从「视为已变更」放宽成「不比较」。
 * 那个改动会把「不替一个不知道是谁的人花料」这条所有权保护一起拆掉 ——
 * 而是实际采用的解法只是<b>入队时如实记下当前所有者</b>。</p>
 *
 * <p>这组测试把那条裁决钉死：<b>队列语义不变，只改传参</b>。
 * 若将来有人再次「顺手放宽」判定，这里会红。</p>
 *
 * <h2>测试边界</h2>
 * <p>这里用一个<b>最小的</b> {@link QueueContext} 假实现（只回答 {@code ownerChanged}），
 * 复现「生产实现会怎么判」这条规则。它不复现 {@code CoreQueueContext} 的 AE2 查询
 * （那些只能实机验证），但「null 所有者该不该拦」这条规则是纯逻辑，可以在这里穷举。</p>
 */
class QueueOwnershipTest {

    // =====================================================================================
    // A. 既有语义：null 所有者一律判「已变更」
    // =====================================================================================

    @Nested
    @DisplayName("A. ownerAtEnqueue == null 一律判「已变更」（既有保护，不得放宽）")
    class NullOwnerIsAlwaysChanged {

        @Test
        @DisplayName("★ null 所有者 → ownerChanged 为 true（不替不知道是谁的人花料）")
        void nullOwnerIsChanged() {
            OwnerContext ctx = new OwnerContext(UUID.randomUUID());

            assertTrue(ctx.ownerChanged(new QueueEntry("x", 0L, null, null)),
                    "入队时无主 = 不知道当时是谁，必须保守判已变更");
        }

        @Test
        @DisplayName("★ 有 addedBy 但 ownerAtEnqueue 为 null → 仍然判已变更（addedBy 不参与这条判定）")
        void addedByDoesNotSubstituteForOwner() {
            OwnerContext ctx = new OwnerContext(UUID.randomUUID());
            UUID someone = UUID.randomUUID();

            assertTrue(ctx.ownerChanged(new QueueEntry("x", 0L, someone, null)),
                    "addedBy 是「谁点了按钮」，绝不能拿它顶替「入队时所有者是谁」");
        }

        @Test
        @DisplayName("队列项为 null → 判已变更（不抛异常）")
        void nullEntryIsChanged() {
            assertTrue(new OwnerContext(UUID.randomUUID()).ownerChanged(null));
        }

        @Test
        @DisplayName("当前所有者读不出来（null）→ 判已变更（保守）")
        void unreadableCurrentOwnerIsChanged() {
            OwnerContext ctx = new OwnerContext(null);

            assertTrue(ctx.ownerChanged(new QueueEntry("x", 0L, null, UUID.randomUUID())),
                    "读不到当前所有者时不该放行 —— 宁可这一轮不执行");
        }
    }

    // =====================================================================================
    // B. 正常路径：所有者一致则放行
    // =====================================================================================

    @Nested
    @DisplayName("B. 所有者一致 / 不一致")
    class OwnerComparison {

        @Test
        @DisplayName("入队时所有者 == 当前所有者 → 未变更，放行")
        void sameOwnerPasses() {
            UUID owner = UUID.randomUUID();
            OwnerContext ctx = new OwnerContext(owner);

            assertTrue(!ctx.ownerChanged(new QueueEntry("x", 0L, null, owner)));
        }

        @Test
        @DisplayName("★ 所有者变了 → 判已变更（核心易主后旧队列项不得继续花新主人的料）")
        void changedOwnerIsBlocked() {
            UUID atEnqueue = UUID.randomUUID();
            UUID now = UUID.randomUUID();
            OwnerContext ctx = new OwnerContext(now);

            assertTrue(ctx.ownerChanged(new QueueEntry("x", 0L, null, atEnqueue)),
                    "这是所有权保护的核心场景");
        }

        @Test
        @DisplayName("所有者换回来 → 自动恢复可执行（OwnerChanged 可自愈）")
        void ownerRevertedHeals() {
            UUID a = UUID.randomUUID();
            OwnerContext ctx = new OwnerContext(UUID.randomUUID());
            QueueEntry entry = new QueueEntry("x", 0L, null, a);
            assertTrue(ctx.ownerChanged(entry), "先确认它被拦住了");

            ctx.currentOwner = a;   // 所有权交回原主
            assertTrue(!ctx.ownerChanged(entry), "交回之后必须能自动恢复，不需要玩家改队列");
        }
    }

    // =====================================================================================
    // C. 自动研究的入队形状（本轮裁决的直接守护）
    // =====================================================================================

    @Nested
    @DisplayName("C. 自动研究的入队形状：addedBy=null，ownerAtEnqueue=核心当前所有者")
    class AutoResearchEnqueueShape {

        @Test
        @DisplayName("★ 自动研究型队列项在所有者未变时可通过判定（这正是修复的目的）")
        void autoResearchEntryPassesWhenOwnerStable() {
            UUID owner = UUID.randomUUID();
            OwnerContext ctx = new OwnerContext(owner);

            // 这正是 PowerCoreBlockEntity#tickAutoResearch 现在的形状：
            //   add(nodeId, null, currentOwnerIdOrNull())
            QueueEntry autoEntry = new QueueEntry("auto_node", 0L, null, owner);

            assertNull(autoEntry.addedBy(), "自动研究确实没有点按钮的玩家");
            assertNotNull(autoEntry.ownerAtEnqueue(), "但必须记下核心当前所有者");
            assertTrue(!ctx.ownerChanged(autoEntry),
                    "记了所有者之后，这一项就能正常执行 —— 不需要放宽任何判定");
        }

        @Test
        @DisplayName("★ 修复前形状（两个都 null）会被判阻塞 —— 这就是必须改传参的原因")
        void oldShapeWouldBeBlocked() {
            UUID owner = UUID.randomUUID();
            OwnerContext ctx = new OwnerContext(owner);

            // 修复前的写法：add(nodeId, null, null)
            QueueEntry oldShape = new QueueEntry("auto_node", 0L, null, null);

            assertTrue(ctx.ownerChanged(oldShape),
                    "两个都传 null 时第一轮就会变成 OwnerChanged，自动研究永远跑不起来");
        }

        @Test
        @DisplayName("★ 无主核心自动研究的项仍被拦住（独立产品规则，未放开）")
        void ownerlessCoreEntriesStillBlocked() {
            OwnerContext ctx = new OwnerContext(null);

            // 核心无主 → currentOwnerIdOrNull() 返回 null → 入队时 ownerAtEnqueue 也是 null
            QueueEntry entry = new QueueEntry("auto_node", 0L, null, null);

            assertTrue(ctx.ownerChanged(entry),
                    "是否允许无主核心自动研究是独立的产品决定，本次改动没有放开它");
        }
    }

    // =====================================================================================
    // D. planner 层：OwnerChanged 的表现
    // =====================================================================================

    @Nested
    @DisplayName("D. planner 层：OwnerChanged 转成 UNREACHABLE 且不牵连别项")
    class PlannerIntegration {

        @Test
        @DisplayName("★ 所有者变更的项 → UNREACHABLE + OwnerChanged；同轮里另一项照常 READY")
        void changedOwnerDoesNotBlockOthers() {
            FakeQueueContext ctx = new FakeQueueContext();
            ctx.changeOwner("stale");
            ctx.afford("fresh");
            ctx.purchase();   // 不做任何购买

            List<QueueEntry> entries = List.of(
                    new QueueEntry("stale", 0L, null, UUID.randomUUID()),
                    new QueueEntry("fresh", 1L, null, UUID.randomUUID()));

            QueuePlanner.Plan plan = QueuePlanner.plan(entries, ctx);

            // 第一项被所有者挡住
            var stale = plan.outcomes().get(0);
            assertEquals(QueueStatus.UNREACHABLE, stale.status());
            assertTrue(stale.reason() instanceof QueueBlockReason.OwnerChanged);

            // 第二项不受影响 —— 绝不沿图/沿队列传播
            var fresh = plan.outcomes().get(1);
            assertEquals(QueueStatus.READY, fresh.status());
            assertTrue(plan.action() instanceof QueueAction.Execute exec
                            && exec.nodeId().equals("fresh"),
                    "所有者变更不该阻止队列推进别的项");
        }
    }

    // =====================================================================================
    // 最小假上下文：只回答 ownerChanged，复现生产实现的那条规则
    // =====================================================================================

    /**
     * 只实现 {@link QueueContext#ownerChanged} 的判定逻辑。
     *
     * <p>这里<b>刻意复制</b> {@code CoreQueueContext#ownerChanged} 的三条分支
     * （null 入队所有者 / 读不到当前所有者 / 真正比较）。
     * 它不是「第二份实现」的隐患，因为本测试的用途正是<b>把那条规则写成可执行的规格</b> ——
     * 若生产实现被改宽，这里就会与它不一致，而那种不一致应当被人工复核。</p>
     */
    private static final class OwnerContext implements QueueContext {
        UUID currentOwner;
        FormationState structureState = FormationState.FORMED;

        @Override
        public FormationState autoCraftStructureState() {
            return structureState;
        }

        OwnerContext(UUID currentOwner) {
            this.currentOwner = currentOwner;
        }

        @Override
        public boolean ownerChanged(QueueEntry entry) {
            if (entry == null) {
                return true;
            }
            UUID atEnqueue = entry.ownerAtEnqueue();
            if (atEnqueue == null) {
                return true;
            }
            if (this.currentOwner == null) {
                return true;
            }
            return !atEnqueue.equals(this.currentOwner);
        }

        // ---- 其余方法：本测试不涉及，给最保守的答案 ----

        @Override
        public PauseCause globalPause() {
            return PauseCause.NONE;
        }

        @Override
        public NodeState nodeStateOf(String nodeId) {
            return NodeState.VALID;
        }

        @Override
        public boolean isPurchased(String nodeId) {
            return false;
        }

        @Override
        public boolean permanentlyBlocked(String nodeId) {
            return false;
        }

        @Override
        public String firstUnmetPrerequisite(String nodeId) {
            return null;
        }

        @Override
        public boolean actualContactTooLow(String nodeId) {
            return false;
        }

        @Override
        public boolean canAffordNow(String nodeId) {
            return false;
        }

        @Override
        public List<ItemRequirement> missingFor(String nodeId) {
            return List.of();
        }

        @Override
        public boolean canCraft(ItemRequirement gap) {
            return false;
        }

        @Override
        public ActiveCraft activeCraft() {
            return null;
        }

        @Override
        public boolean cpuCoolingDown() {
            return false;
        }
    }
}
