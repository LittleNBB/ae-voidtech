package dev.voidcore.upgrade.queue;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 队列内核<b>值类型</b>的类型契约测试：守住「非法数据在入口就被挡住」与
 * 「所有对外容器都是不可变副本」两条底线。
 *
 * <h2>为什么这些断言值得单独写一个类</h2>
 * <p>这些 record 的紧凑构造器里藏着内核<b>全部</b>的数据校验。它们失效时不会有编译错误，
 * 只会在运行时表现为「玩家看到一行无名条目」「日志里搜不到东西」「面板显示的数字
 * 和判定时用的数字不一样」——都是最难反查的那类问题。所以这里逐条钉住：</p>
 * <ul>
 *   <li>{@link ItemRequirement}：{@code itemId} 非 null 非空白、{@code amount > 0}；</li>
 *   <li>{@link QueueEntry}：只钉 {@code nodeId}，两个 UUID <b>刻意</b>允许 null；</li>
 *   <li>{@link QueueBlockReason.MissingMaterials} 与 {@link QueueAction.Remove}：
 *       拥有容器，且必须 {@code List.copyOf}；</li>
 *   <li>{@link QueuePlanner.Plan}：{@code action} 非空（不能让调用方的穷尽 switch 在 tick 里 NPE）；</li>
 *   <li>{@link ActiveCraft}：{@code cancelRequested} 两态语义（取消中仍占槽）。</li>
 * </ul>
 *
 * <p><b>零 Minecraft 依赖</b>：本类只碰 {@code java.util.*} 与内核的 11 个类。</p>
 */
class QueueTypesTest {

    // =====================================================================================
    // ItemRequirement
    // =====================================================================================

    @Nested
    @DisplayName("ItemRequirement：两条不变式钉在校验点上")
    class ItemRequirementContract {

        @Test
        @DisplayName("拒绝 null itemId（NPE）与空白 itemId（IAE）")
        void rejectsNullOrBlankItemId() {
            assertThrows(NullPointerException.class,
                    () -> new ItemRequirement(null, 1L),
                    "itemId == null 是编程错误，走 requireNonNull 的 NPE 更贴近惯例");
            assertThrows(IllegalArgumentException.class,
                    () -> new ItemRequirement("", 1L),
                    "空 id 在 UI 上是一行无名条目、在日志里是没法 grep 的空白");
            assertThrows(IllegalArgumentException.class,
                    () -> new ItemRequirement("   ", 1L),
                    "纯空白同样没有任何可执行语义");
        }

        @Test
        @DisplayName("拒绝 amount <= 0（0 与负数都是上游算错了）")
        void rejectsNonPositiveAmount() {
            assertThrows(IllegalArgumentException.class,
                    () -> new ItemRequirement("minecraft:iron_ingot", 0L),
                    "「还要 0 个」不是需求，放行会让下游发出一次莫名的空合成单");
            assertThrows(IllegalArgumentException.class,
                    () -> new ItemRequirement("minecraft:iron_ingot", -1L),
                    "负数是溢出/算错的信号，必须挡在入口");
            // 边界：1 个是合法的。
            assertEquals(1L, new ItemRequirement("minecraft:iron_ingot", 1L).amount());
        }

        @Test
        @DisplayName("describe() 形如 \"16x minecraft:iron_ingot\"")
        void describeUsesCountThenId() {
            ItemRequirement iron = new ItemRequirement("minecraft:iron_ingot", 16L);
            assertEquals("16x minecraft:iron_ingot", iron.describe(),
                    "文案形状必须与 UpgradeCost#describe() 一致 —— "
                            + "队列缺口清单与购买成本清单长得一样，才不会被误读成两种东西");
            // 数量在前、id 在后；中间是一个空格。
            assertTrue(iron.describe().startsWith("16x "), "数量在前，紧跟 \"x \"");
            assertTrue(iron.describe().endsWith("minecraft:iron_ingot"));
        }
    }

    // =====================================================================================
    // QueueEntry
    // =====================================================================================

    @Nested
    @DisplayName("QueueEntry：只钉 nodeId，UUID 可以为 null")
    class QueueEntryContract {

        @Test
        @DisplayName("拒绝 null nodeId（NPE）与空白 nodeId（IAE）")
        void rejectsNullOrBlankNodeId() {
            assertThrows(NullPointerException.class,
                    () -> new QueueEntry(null, 0L, null, null));
            assertThrows(IllegalArgumentException.class,
                    () -> new QueueEntry("  ", 0L, null, null));
        }

        @Test
        @DisplayName("两个 UUID 都可以是 null，且 null 有真实含义（不记名 / 入队时无主）")
        void nullUuidsAreAllowed() {
            QueueEntry anonymousOwnerless = new QueueEntry("A", 0L, null, null);
            assertNull(anonymousOwnerless.addedBy(),
                    "null = 不记名入队（系统/自动化/旧存档迁移），不影响执行逻辑");
            assertNull(anonymousOwnerless.ownerAtEnqueue(),
                    "null = 入队时核心无主；实现方应当把它当作「已变更」保守处理");

            UUID addedBy = UUID.randomUUID();
            UUID owner = UUID.randomUUID();
            QueueEntry named = new QueueEntry("B", 1L, addedBy, owner);
            assertEquals(addedBy, named.addedBy());
            assertEquals(owner, named.ownerAtEnqueue());
            assertEquals(1L, named.sequence());
        }

        @Test
        @DisplayName("record 语义：同字段的两项相等，不同 sequence 不相等")
        void recordEquality() {
            UUID owner = UUID.randomUUID();
            assertEquals(new QueueEntry("A", 0L, null, owner),
                    new QueueEntry("A", 0L, null, owner),
                    "record 的值语义被依赖（测试里用 assertEquals 比较整项）");
            assertFalse(new QueueEntry("A", 0L, null, owner)
                    .equals(new QueueEntry("A", 1L, null, owner)));
        }
    }

    // =====================================================================================
    // 容器不可变
    // =====================================================================================

    @Nested
    @DisplayName("容器一律不可变副本")
    class ImmutableContainers {

        @Test
        @DisplayName("MissingMaterials 的 gaps 是副本：改传入的可变 list 不影响 record")
        void missingMaterialsCopiesGaps() {
            List<ItemRequirement> mutable = new ArrayList<>();
            mutable.add(new ItemRequirement("minecraft:iron_ingot", 16L));

            QueueBlockReason.MissingMaterials reason =
                    new QueueBlockReason.MissingMaterials(mutable);

            // 关键动作：调用方（上下文实现方）之后继续改自己那个 list。
            mutable.add(new ItemRequirement("minecraft:gold_ingot", 1L));
            mutable.clear();

            assertEquals(1, reason.gaps().size(),
                    "Plan 会被 UI 跨 tick 持有；暴露内部列表会让同一份结论显示两个内容");
            assertEquals("minecraft:iron_ingot", reason.gaps().get(0).itemId());
            assertThrows(UnsupportedOperationException.class,
                    () -> reason.gaps().add(new ItemRequirement("minecraft:dirt", 1L)),
                    "副本本身也必须不可变");
        }

        @Test
        @DisplayName("MissingMaterials 的 null gaps 被规范化成空列表（不抛 NPE）")
        void missingMaterialsNullGapsBecomesEmpty() {
            QueueBlockReason.MissingMaterials reason =
                    new QueueBlockReason.MissingMaterials(null);
            assertTrue(reason.gaps().isEmpty(),
                    "上下文实现方返回 null 是自然的手滑；规范化成空只是「材料不足但没细节」，"
                            + "抛异常会让整个调度循环崩在 tick 里");
        }

        @Test
        @DisplayName("QueueAction.Remove 的 nodeIds 是副本且不可变")
        void removeCopiesNodeIds() {
            List<String> mutable = new ArrayList<>(List.of("A", "B"));
            QueueAction.Remove remove = new QueueAction.Remove(mutable);

            mutable.add("C");

            assertEquals(List.of("A", "B"), remove.nodeIds(),
                    "顺序有意义（保持 sequence 升序），且不随后续改动变化");
            assertThrows(UnsupportedOperationException.class, () -> remove.nodeIds().add("D"));
        }

        @Test
        @DisplayName("QueueAction.Remove 的 null 被规范化成空列表")
        void removeNullBecomesEmpty() {
            assertTrue(new QueueAction.Remove(null).nodeIds().isEmpty(),
                    "「删 0 个」在语义上等于 Wait，安全；绝不能在 tick 里抛 NPE");
        }
    }

    // =====================================================================================
    // Plan
    // =====================================================================================

    @Nested
    @DisplayName("QueuePlanner.Plan：action 非空，两个列表规范化")
    class PlanContract {

        @Test
        @DisplayName("拒绝 null action（NPE）")
        void rejectsNullAction() {
            NullPointerException ex = assertThrows(NullPointerException.class,
                    () -> new QueuePlanner.Plan(List.of(), List.of(), null),
                    "null action 会让调用方的穷尽 switch 在 tick 里抛 NPE，"
                            + "且堆栈指不到任何有用的地方 —— 宁可让构造在这里失败");
            assertTrue(ex.getMessage() != null && ex.getMessage().contains("action"),
                    "异常信息要能直接指出是 action 的问题");
        }

        @Test
        @DisplayName("两个 null 列表被规范化成空列表，且都是不可变副本")
        void normalizesNullLists() {
            QueuePlanner.Plan plan = new QueuePlanner.Plan(null, null, new QueueAction.Wait());
            assertTrue(plan.outcomes().isEmpty(), "null outcomes 视作「没有项」");
            assertTrue(plan.toRemove().isEmpty(), "null toRemove 视作「不清理」");
            assertThrows(UnsupportedOperationException.class, () -> plan.toRemove().add("A"));
        }

        @Test
        @DisplayName("plan() 对 null entries / null ctx 抛 NPE（不静默返回空 Plan）")
        void planRejectsNullInputs() {
            FakeQueueContext ctx = new FakeQueueContext();
            assertThrows(NullPointerException.class, () -> QueuePlanner.plan(null, ctx),
                    "静默返回空 Plan 会被当成「队列已清空」，进而删掉玩家的排队");
            assertThrows(NullPointerException.class, () -> QueuePlanner.plan(List.of(), null),
                    "ctx 为 null 是调用方的编程错误");
        }

        @Test
        @DisplayName("空队列：outcomes 与 toRemove 为空、action 是 Wait（不是 null）")
        void emptyQueueIsAWait() {
            QueuePlanner.Plan plan = QueuePlanner.plan(List.of(), new FakeQueueContext());
            assertTrue(plan.outcomes().isEmpty());
            assertTrue(plan.toRemove().isEmpty());
            assertTrue(plan.action() instanceof QueueAction.Wait,
                    "空队列也必须有一个非空的动作 —— Wait 才是「什么都不做」的表达");
        }
    }

    // =====================================================================================
    // ActiveCraft
    // =====================================================================================

    @Nested
    @DisplayName("ActiveCraft：cancelRequested 的两态语义")
    class ActiveCraftContract {

        @Test
        @DisplayName("cancelRequested=false → CRAFTING；true → CANCEL_REQUESTED（都占着活动槽）")
        void cancelRequestedOnlyChangesTheLabel() {
            ActiveCraft running = new ActiveCraft("A", "minecraft:iron_ingot", 16L, false);
            ActiveCraft cancelling = new ActiveCraft("A", "minecraft:iron_ingot", 16L, true);

            assertFalse(running.cancelRequested(), "false = 正常合成中");
            assertTrue(cancelling.cancelRequested(), "true = 已发取消、但未收到权威回调");
            assertEquals(running.nodeId(), cancelling.nodeId(),
                    "两者指的是同一单 —— 取消不改变它「占着活动槽」这个事实");
            assertEquals(16L, cancelling.amount(), "amount 是 AE2 口径的 long");
            assertFalse(running.equals(cancelling),
                    "cancelRequested 参与 record 相等性，planner 据此只改状态标签");
        }
    }
}
