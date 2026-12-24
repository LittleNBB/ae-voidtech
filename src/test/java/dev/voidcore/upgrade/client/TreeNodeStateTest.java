package dev.voidcore.upgrade.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import dev.voidcore.upgrade.UpgradeNode;
import dev.voidcore.upgrade.UpgradePlayerState;
import dev.voidcore.upgrade.client.TreeNodeState.NodeState;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link TreeNodeState} 的单元测试。
 *
 * <h2>这个文件在守什么</h2>
 * <p>{@code stateOf} 的<b>判定顺序</b>。顺序本身不是实现细节，而是一次真实事故的修复成果：
 * 原实现把「{@code level >= 1} 就返回 {@code UNLOCKED}」放在前置判断之前，
 * 结果 1 级节点跳过前置检查，而 {@code tryBuy} 当时只认 {@code PURCHASABLE}，
 * 于是任何 {@code max_level > 1} 的节点<b>买过一次就再也买不了</b> ——
 * 玩家看到的是「点了没反应」，没有报错、没有日志，是最难查的一类问题。</p>
 *
 * <p>因此下面每个用例都刻意<b>同时满足多条分支</b>（例如「{@code not} 命中 <b>且</b> 已满级」），
 * 让「谁先返回」这件事可以被断言。只造一个干净的单分支输入是测不出顺序的 ——
 * 那种用例在顺序被调换之后依然会绿。</p>
 *
 * <p>本测试零 Minecraft 依赖（{@link TreeNodeState} 也不依赖），
 * 所以能在纯 JDK + JUnit 的 test 源集里跑（见 {@code build.gradle} 的说明）。</p>
 */
class TreeNodeStateTest {

    // ---- 造数据 ---------------------------------------------------------------------------

    /** 「nodeId → 等级」的最小实现；查不到返回 0（与被测约定的读路径容错一致）。 */
    private static ToIntFunction<String> levels(Map<String, Integer> map) {
        return id -> map.getOrDefault(id, 0);
    }

    private static ToIntFunction<String> none() {
        return levels(Map.of());
    }

    /**
     * 节点构造器（本测试专用，不能复用 {@code dev.voidcore.upgrade.NodeBuilder}：
     * 那个类是包内可见的，本测试在 {@code ...upgrade.client} 包下）。
     *
     * <p>默认值 = 「一个普通的、条件齐全的、时代Ⅰ节点」，每个用例只覆写它关心的字段。</p>
     */
    private static final class N {

        private final String id;
        private int layer = 1;
        private boolean enabled = true;
        private Integer era = 1;
        private String eraEntry;
        private final List<String> all = new ArrayList<>();
        private final List<String> any = new ArrayList<>();
        private final List<UpgradeNode.PrereqGroup> groups = new ArrayList<>();
        private final List<String> notNodes = new ArrayList<>();

        private N(String id) {
            this.id = id;
        }

        private N enabled(boolean v) {
            this.enabled = v;
            return this;
        }

        private N era(Integer v) {
            this.era = v;
            return this;
        }

        /** 把自己声明成某个时代的入口（{@code eraEntry} 存的是<b>入口自己的 id</b>）。 */
        private N eraEntry() {
            this.eraEntry = this.id;
            return this;
        }

        private N all(String... ids) {
            this.all.addAll(List.of(ids));
            return this;
        }

        private N any(String... ids) {
            this.any.addAll(List.of(ids));
            return this;
        }

        private N group(int minRequired, String... ids) {
            this.groups.add(new UpgradeNode.PrereqGroup(List.of(ids), minRequired));
            return this;
        }

        private N not(String... ids) {
            this.notNodes.addAll(List.of(ids));
            return this;
        }

        /**
         * 走 Phase 3 的 17 参构造（无 {@code maxLevel}）。
         *
         * <p>刻意不用 16 参的旧构造：那个版本带 {@code maxLevel} 且已 {@code @Deprecated}，
         * 用它会让本测试在编译期产生过时告警，也会让人误以为「多级」还是有效语义。</p>
         */
        private UpgradeNode build() {
            return new UpgradeNode(this.id, this.layer,
                    UpgradeNode.Kind.SYSTEM, UpgradeNode.Role.BRANCH,
                    UpgradeNode.Pacing.MINOR_UNLOCK,
                    List.copyOf(this.all), List.copyOf(this.any), List.copyOf(this.groups),
                    List.copyOf(this.notNodes), List.of(),
                    this.enabled, this.era, this.eraEntry, "test", "builtin",
                    List.of(), (String) null);
        }
    }

    private static N node(String id) {
        return new N(id);
    }

    /** 便捷：判定一个「节点 + 等级表 + 时代」的三元组。 */
    private static NodeState stateOf(UpgradeNode node, Map<String, Integer> levels, int era) {
        return TreeNodeState.stateOf(node, levels(levels), era);
    }

    @Test
    void confirmedAdmissionKeepsExistingPriorityAndRefreshes() {
        UpgradeNode entry = node("e3").era(3).eraEntry().all("p").build();
        var ready = levels(Map.of("p", 1));
        assertEquals(NodeState.LOCKED, TreeNodeState.stateOf(entry, ready, 2));
        for (boolean admitted : new boolean[] {false, true, false}) {
            assertEquals(admitted, TreeNodeState.stateOf(entry, ready, 2, admitted).isBuyable());
            assertEquals(NodeState.LOCKED, TreeNodeState.stateOf(entry, none(), 2, admitted));
            assertEquals(NodeState.MAXED, TreeNodeState.stateOf(entry, levels(Map.of("e3", 1)), 2, admitted));
            assertEquals(NodeState.UNREACHABLE, TreeNodeState.stateOf(
                    node("e3").era(3).eraEntry().enabled(false).build(), ready, 2, admitted));
            assertEquals(NodeState.UNREACHABLE, TreeNodeState.stateOf(
                    node("e3").era(3).eraEntry().not("p").build(), ready, 2, admitted));
            for (UpgradeNode other : List.of(node("e1").era(1).eraEntry().build(),
                    node("e2").era(2).eraEntry().build(), node("ordinary").era(3).build())) {
                assertEquals(NodeState.PURCHASABLE, TreeNodeState.stateOf(other, none(), 3, admitted));
            }
        }
    }

    /** 时代Ⅰ（默认时代）。 */
    private static final int ERA_1 = UpgradePlayerState.FIRST_ERA;

    // ---- 1. 判定顺序（本文件存在的理由）----------------------------------------------------

    @Nested
    @DisplayName("1. 判定顺序：①enabled ②not ③满级 ④时代 ⑤前置 ⑥外观，一行都不能挪")
    class Order {

        @Test
        @DisplayName("① enabled=false 且等级已满 → UNREACHABLE（不是 MAXED：①在③之前）")
        void disabledBeatsMaxed() {
            UpgradeNode n = node("a").enabled(false).build();
            // 等级已满，若顺序被改成「先判满级」这里就会变成 MAXED —— 一个禁用节点被画成「已完成」。
            assertEquals(NodeState.UNREACHABLE, stateOf(n, Map.of("a", 1), ERA_1));
        }

        @Test
        @DisplayName("① enabled=false 且前置全满足、0 级 → 仍然 UNREACHABLE（不能被末尾的可买分支抢走）")
        void disabledBeatsPurchasable() {
            UpgradeNode n = node("a").enabled(false).all("p").build();
            assertEquals(NodeState.UNREACHABLE, stateOf(n, Map.of("p", 1), ERA_1));
        }

        @Test
        @DisplayName("★ ② not 命中且等级已满 → UNREACHABLE 而不是 MAXED（②在③之前）")
        void notBeatsMaxed() {
            // 这是最容易写反的一条：一个「被排除」的节点若显示成已满级，
            // 玩家会以为它已生效，而实际上它永远不可能生效。
            UpgradeNode n = node("a").not("forbidden").build();
            assertEquals(NodeState.UNREACHABLE,
                    stateOf(n, Map.of("a", 1, "forbidden", 1), ERA_1));
        }

        @Test
        @DisplayName("★ ② not 命中且时代不够 → UNREACHABLE 而不是 LOCKED（②在④之前）")
        void notBeatsEraGate() {
            UpgradeNode n = node("a").era(3).not("forbidden").build();
            // currentEra=1 < eraRank=3，④会返回 LOCKED —— 但②必须先返回 UNREACHABLE。
            assertEquals(NodeState.UNREACHABLE, stateOf(n, Map.of("forbidden", 1), ERA_1));
        }

        @Test
        @DisplayName("② not 命中且前置不满足 → UNREACHABLE（不是 LOCKED：排除条件优先于门槛）")
        void notBeatsPrereq() {
            UpgradeNode n = node("a").all("never_bought").not("forbidden").build();
            assertEquals(NodeState.UNREACHABLE, stateOf(n, Map.of("forbidden", 1), ERA_1));
        }

        @Test
        @DisplayName("★ ③ 已满级且前置不满足 → MAXED（买过的节点不会因为前置变动被重新锁住）")
        void maxedBeatsPrereq() {
            // 这是「③在⑤之前」的证据：反过来写，一次数据包改动就能让玩家已买的节点变灰。
            UpgradeNode n = node("a").all("never_bought").build();
            assertEquals(NodeState.MAXED, stateOf(n, Map.of("a", 1), ERA_1));
        }

        @Test
        @DisplayName("★ ③ 已满级且时代不够 → MAXED（③在④之前，已买了就不该被时代门禁重画）")
        void maxedBeatsEraGate() {
            UpgradeNode n = node("a").era(9).build();
            assertEquals(NodeState.MAXED, stateOf(n, Map.of("a", 1), ERA_1));
        }

        @Test
        @DisplayName("④ 时代不够 + 前置也不满足 → LOCKED（两支同值，但不得例外地变成可买）")
        void eraAndPrereqBothFail() {
            UpgradeNode n = node("a").era(9).all("never_bought").build();
            assertEquals(NodeState.LOCKED, stateOf(n, Map.of(), ERA_1));
        }

        @Test
        @DisplayName("⑥ 外观是最后一步：等级 0 → PURCHASABLE，等级 ≥1 → MAXED，不提前返回")
        void appearanceDecidedLast() {
            UpgradeNode n = node("a").build();
            assertEquals(NodeState.PURCHASABLE, stateOf(n, Map.of(), ERA_1));
            assertEquals(NodeState.MAXED, stateOf(n, Map.of("a", 1), ERA_1));
        }
    }

    // ---- 2. 时代门禁 -----------------------------------------------------------------------

    @Nested
    @DisplayName("2. 时代门禁与「时代入口豁免」")
    class EraGate {

        @Test
        @DisplayName("④ 节点 era=2、当前 era=1 → LOCKED")
        void eraNotReached() {
            UpgradeNode n = node("a").era(2).build();
            assertEquals(NodeState.LOCKED, stateOf(n, Map.of(), ERA_1));
        }

        @Test
        @DisplayName("时代相等即通过（门禁是「≥」，不是「>」）")
        void eraEqualPasses() {
            UpgradeNode n = node("a").era(2).build();
            assertEquals(NodeState.PURCHASABLE, stateOf(n, Map.of(), 2));
        }

        @Test
        @DisplayName("★ 时代入口豁免：era=2 的入口在 era=1 时不能要求 era>=2，否则死锁")
        void eraEntryExemptFromOwnGate() {
            // era 由「已解锁的最高入口」推出；入口被自己挡住 → 永远解不开这个时代。
            UpgradeNode entry = node("e2").era(2).eraEntry().build();
            assertEquals(NodeState.PURCHASABLE, stateOf(entry, Map.of(), ERA_1));
        }

        @Test
        @DisplayName("豁免只针对时代：入口的前置照常生效")
        void eraEntryStillNeedsPrereqs() {
            UpgradeNode entry = node("e2").era(2).eraEntry().all("p").build();
            assertEquals(NodeState.LOCKED, stateOf(entry, Map.of(), ERA_1));
            assertEquals(NodeState.PURCHASABLE, stateOf(entry, Map.of("p", 1), ERA_1));
        }

        @Test
        @DisplayName("豁免不针对 enabled：禁用的入口仍是 UNREACHABLE")
        void eraEntryStillRespectsEnabled() {
            UpgradeNode entry = node("e2").era(2).eraEntry().enabled(false).build();
            assertEquals(NodeState.UNREACHABLE, stateOf(entry, Map.of(), ERA_1));
        }

        @Test
        @DisplayName("root（era=null，eraRank=0）在任何时代都不被门禁挡住")
        void rootNodeNeverEraLocked() {
            UpgradeNode root = node("root").era(null).build();
            assertEquals(NodeState.PURCHASABLE, stateOf(root, Map.of(), ERA_1));
        }
    }

    // ---- 3. 前置（N-of-M）------------------------------------------------------------------

    @Nested
    @DisplayName("3. 前置必要条件：空前置视为满足，N-of-M 按 minRequired 计")
    class Prereqs {

        @Test
        @DisplayName("★ 空前置视为满足（「没有门槛」≠「已完成」，可买）")
        void emptyPrereqIsSatisfied() {
            UpgradeNode n = node("a").build();
            assertTrue(TreeNodeState.prereqsSatisfied(n, none()));
            assertEquals(NodeState.PURCHASABLE, stateOf(n, Map.of(), ERA_1));
        }

        @Test
        @DisplayName("all：少一个就不满足 → LOCKED")
        void allRequiresEveryOne() {
            UpgradeNode n = node("a").all("p1", "p2").build();
            assertEquals(NodeState.LOCKED, stateOf(n, Map.of("p1", 1), ERA_1));
            assertEquals(NodeState.PURCHASABLE, stateOf(n, Map.of("p1", 1, "p2", 1), ERA_1));
        }

        @Test
        @DisplayName("any：任一满足即可 → PURCHASABLE")
        void anyNeedsOnlyOne() {
            UpgradeNode n = node("a").any("p1", "p2").build();
            assertEquals(NodeState.PURCHASABLE, stateOf(n, Map.of("p2", 1), ERA_1));
            assertEquals(NodeState.LOCKED, stateOf(n, Map.of(), ERA_1));
        }

        @Test
        @DisplayName("★ N-of-M：3 选 2 时 2 个满足即通过（minRequired 是阈值，不是全量）")
        void nOfMThresholdReached() {
            UpgradeNode n = node("a").group(2, "p1", "p2", "p3").build();
            assertEquals(NodeState.PURCHASABLE, stateOf(n, Map.of("p1", 1, "p3", 1), ERA_1));
        }

        @Test
        @DisplayName("★ N-of-M：3 选 2 时只满足 1 个 → LOCKED")
        void nOfMBelowThreshold() {
            UpgradeNode n = node("a").group(2, "p1", "p2", "p3").build();
            assertEquals(NodeState.LOCKED, stateOf(n, Map.of("p2", 1), ERA_1));
        }

        @Test
        @DisplayName("未知前置 id（不在树里 / 快照未到）按 0 级处理，不抛异常")
        void unknownPrereqCountsAsZero() {
            UpgradeNode n = node("a").all("ghost").build();
            assertFalse(TreeNodeState.prereqsSatisfied(n, none()));
            assertEquals(NodeState.LOCKED, stateOf(n, Map.of(), ERA_1));
        }

        @Test
        @DisplayName("多组之间的「与」：任一组不满足即 LOCKED")
        void groupsAreAnded() {
            UpgradeNode n = node("a").group(1, "p1").group(2, "p2", "p3").build();
            // 第一组满足、第二组差一个。
            assertEquals(NodeState.LOCKED, stateOf(n, Map.of("p1", 1, "p2", 1), ERA_1));
            // 两组都满足。
            assertEquals(NodeState.PURCHASABLE,
                    stateOf(n, Map.of("p1", 1, "p2", 1, "p3", 1), ERA_1));
        }

        @Test
        @DisplayName("all 与 any 会被 effectiveGroups 展开，两条语法糖走同一套判定")
        void sugarExpandsIntoGroups() {
            UpgradeNode n = node("a").all("p1").any("p2", "p3").build();
            assertEquals(NodeState.LOCKED, stateOf(n, Map.of("p1", 1), ERA_1));
            assertEquals(NodeState.PURCHASABLE, stateOf(n, Map.of("p1", 1, "p3", 1), ERA_1));
        }
    }

    // ---- 4. 两个「可买」外观 ---------------------------------------------------------------

    @Nested
    @DisplayName("4. 可买外观：PURCHASABLE / UNLOCKED，且 isBuyable 是唯一判据")
    class Appearance {

        @Test
        @DisplayName("等级 0 且全通 → PURCHASABLE")
        void freshNodeIsPurchasable() {
            assertEquals(NodeState.PURCHASABLE, stateOf(node("a").build(), Map.of(), ERA_1));
        }

        @Test
        @DisplayName("★ 等级 ≥1 且全通 → MAXED（Phase 3 后一次可买，UNLOCKED 分支已不可达）")
        void boughtNodeIsMaxed() {
            // MAX_LEVEL 恒为 1，所以「已买过」必然「已满级」。
            // UNLOCKED 这个值因此不会由 stateOf 产出（见下一个用例），
            // 但它必须继续被 isBuyable() 认作可买 —— 那正是「1 级之后再也买不了」那个事故的根因。
            assertEquals(1, TreeNodeState.MAX_LEVEL);
            assertEquals(NodeState.MAXED, stateOf(node("a").build(), Map.of("a", 1), ERA_1));
        }

        @Test
        @DisplayName("UNLOCKED 当前不由 stateOf 产出，但 isBuyable() 必须认它（防事故复现）")
        void unlockedStaysBuyable() {
            assertTrue(NodeState.UNLOCKED.isBuyable());
            assertTrue(NodeState.PURCHASABLE.isBuyable());
        }

        @Test
        @DisplayName("LOCKED / UNREACHABLE / MAXED 都不可买")
        void nonBuyableStates() {
            assertFalse(NodeState.LOCKED.isBuyable());
            assertFalse(NodeState.UNREACHABLE.isBuyable());
            assertFalse(NodeState.MAXED.isBuyable());
        }
    }

    // ---- 5. approximateEra -----------------------------------------------------------------

    @Nested
    @DisplayName("5. approximateEra：已解锁入口里的最大 era，没有则时代Ⅰ")
    class ApproximateEra {

        @Test
        @DisplayName("没有任何已解锁入口 → FIRST_ERA（不是 0：0 会把所有非 root 节点画成锁定）")
        void noEntryFallsBackToFirstEra() {
            List<UpgradeNode> tree = List.of(
                    node("root").era(null).build(),
                    node("e2").era(2).eraEntry().build());
            assertEquals(UpgradePlayerState.FIRST_ERA,
                    TreeNodeState.approximateEra(tree, none()));
        }

        @Test
        @DisplayName("空表 / null → FIRST_ERA（不抛 NPE）")
        void emptyTreeIsFirstEra() {
            assertEquals(UpgradePlayerState.FIRST_ERA, TreeNodeState.approximateEra(List.of(), none()));
            assertEquals(UpgradePlayerState.FIRST_ERA, TreeNodeState.approximateEra(null, none()));
        }

        @Test
        @DisplayName("已解锁 era=2 入口 → 2")
        void unlockedEntryRaisesEra() {
            List<UpgradeNode> tree = List.of(node("e2").era(2).eraEntry().build());
            assertEquals(2, TreeNodeState.approximateEra(tree, levels(Map.of("e2", 1))));
        }

        @Test
        @DisplayName("多个入口取最大（era=2 与 era=3 都已解锁 → 3）")
        void takesMaxEntry() {
            List<UpgradeNode> tree = List.of(
                    node("e2").era(2).eraEntry().build(),
                    node("e3").era(3).eraEntry().build());
            assertEquals(3, TreeNodeState.approximateEra(tree, levels(Map.of("e2", 1, "e3", 1))));
        }

        @Test
        @DisplayName("普通节点（非入口）即使 era 更大也不抬高时代")
        void nonEntryNodesIgnored() {
            List<UpgradeNode> tree = List.of(
                    node("e2").era(2).eraEntry().build(),
                    node("deep").era(9).build());
            assertEquals(2, TreeNodeState.approximateEra(tree, levels(Map.of("e2", 1, "deep", 1))));
        }

        @Test
        @DisplayName("null 元素被跳过，不抛 NPE")
        void nullElementsSkipped() {
            List<UpgradeNode> tree = new ArrayList<>();
            tree.add(null);
            tree.add(node("e2").era(2).eraEntry().build());
            assertEquals(2, TreeNodeState.approximateEra(tree, levels(Map.of("e2", 1))));
        }
    }

    // ---- 6. notActive ----------------------------------------------------------------------

    @Nested
    @DisplayName("6. notActive：只按「引用节点 ≥ 1 级」判定")
    class NotActive {

        @Test
        @DisplayName("没有 not 条件 → false")
        void noNotNodes() {
            assertFalse(TreeNodeState.notActive(node("a").build(), none()));
        }

        @Test
        @DisplayName("引用节点已解锁 → true")
        void referencedUnlocked() {
            UpgradeNode n = node("a").not("forbidden").build();
            assertTrue(TreeNodeState.notActive(n, levels(Map.of("forbidden", 1))));
        }

        @Test
        @DisplayName("引用节点 0 级 / 不存在 → false（不成立，节点照常可买）")
        void referencedNotUnlocked() {
            UpgradeNode n = node("a").not("ghost").build();
            assertFalse(TreeNodeState.notActive(n, none()));
        }

        @Test
        @DisplayName("多个 not：任一命中即为 true")
        void anyNotHit() {
            UpgradeNode n = node("a").not("x", "y").build();
            assertTrue(TreeNodeState.notActive(n, levels(Map.of("y", 1))));
        }
    }

    // ---- 7. 纯函数契约 ---------------------------------------------------------------------

    @Nested
    @DisplayName("7. 纯函数契约：可重复调用、参数校验、不碰外部状态")
    class Purity {

        @Test
        @DisplayName("相同输入两次调用结果相同（没有隐藏缓存 / 字段）")
        void deterministic() {
            UpgradeNode n = node("a").era(2).all("p").build();
            Map<String, Integer> lv = Map.of("p", 1);
            assertEquals(stateOf(n, lv, ERA_1), stateOf(n, lv, ERA_1));
        }

        @Test
        @DisplayName("判定顺序不依赖 levelOf 的调用次数（不会只在某个分支才查等级）")
        void levelQueriedConsistently() {
            // 「禁用节点不查等级」是允许的（①直接返回），但可买节点必须查过自己的等级 ——
            // 否则 0 级与 1 级会被判成同一个状态。
            UpgradeNode n = node("a").build();
            int[] calls = {0};
            ToIntFunction<String> counting = id -> {
                calls[0]++;
                return 0;   // 全部按 0 级：等级表为空，但可买路径必须查过自己的等级
            };
            NodeState first = TreeNodeState.stateOf(n, counting, ERA_1);
            assertTrue(calls[0] > 0, "可买路径必须查过自己的等级");
            assertEquals(NodeState.PURCHASABLE, first);
        }

        @Test
        @DisplayName("null node / null levelOf → NPE（而不是悄悄判成某个状态）")
        void nullArgumentsRejected() {
            UpgradeNode n = node("a").build();
            assertThrows(NullPointerException.class,
                    () -> TreeNodeState.stateOf(null, none(), ERA_1));
            assertThrows(NullPointerException.class,
                    () -> TreeNodeState.stateOf(n, null, ERA_1));
            assertThrows(NullPointerException.class,
                    () -> TreeNodeState.approximateEra(List.of(n), null));
            assertThrows(NullPointerException.class,
                    () -> TreeNodeState.prereqsSatisfied(null, none()));
        }

        @Test
        @DisplayName("等级表不会被判定过程改写（入参只读）")
        void inputMapUntouched() {
            Map<String, Integer> lv = new HashMap<>(Map.of("p", 1));
            Map<String, Integer> before = Map.copyOf(lv);
            TreeNodeState.stateOf(node("a").all("p").build(), levels(lv), ERA_1);
            assertEquals(before, lv);
        }
    }
}
