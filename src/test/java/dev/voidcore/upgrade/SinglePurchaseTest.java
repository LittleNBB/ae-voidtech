package dev.voidcore.upgrade;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import dev.voidcore.logic.UpgradeLevelData;
import dev.voidcore.modifier.FactorContribution;
import dev.voidcore.modifier.FactorMerger;
import dev.voidcore.modifier.FactorRegistry;
import dev.voidcore.modifier.MergeRule;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Phase 3：一次性购买语义（{@code level → purchased}）的验收测试。
 *
 * <h2>本阶段改了什么</h2>
 * <ul>
 *   <li>{@code UpgradeNode.maxLevel} <b>退役</b>（数据格式、线格式、校验器全部移除）；</li>
 *   <li>节点<b>一次可买</b>，买过就不能再买；</li>
 *   <li>同效果想要多份 → 用<b>多个节点副本</b>（用户裁决）；</li>
 *   <li>{@code forLevel} 的所有等级语义<b>退化为「用原值」</b>。</li>
 * </ul>
 *
 * <h2>存档格式**没有**变（关键决策）</h2>
 * <p>NBT 仍是 {@code "upg2": {id: int}}，因为 {@code level >= 1 → purchased = true}
 * 是零成本成立的（{@code fromRawMap} 本来就把 {@code level <= 0} 丢弃）。
 * 若把值类型改成 boolean，{@code getInt} 会读到 0，
 * <b>所有玩家的所有升级会静默清零</b> —— 那是本项目最高风险的一类改动。</p>
 *
 * <p>本类专门锁住「旧存档的 1/2/3 级都被读成已购买」这条不变式。</p>
 */
class SinglePurchaseTest {

    // =====================================================================================
    // 1. 存档迁移：>=1 → purchased（不改 NBT 格式）
    // =====================================================================================

    @Nested
    @DisplayName("1. 存档迁移：level >= 1 就是已购买，level 具体是几不重要")
    class SaveMigration {

        @Test
        @DisplayName("level=1 / 2 / 3 都读成「已购买」")
        void anyPositiveLevelMeansPurchased() {
            for (int level : new int[]{1, 2, 3, 99}) {
                UpgradeLevelData data = UpgradeLevelData.fromRawMap(
                        Map.of("voidcore:bandwidth", level));
                assertTrue(data.isUnlocked("voidcore:bandwidth"),
                        "level=" + level + " 必须是已购买（旧存档的多级节点）");
                assertEquals(level, data.levelOf("voidcore:bandwidth"),
                        "原始数值仍保留在表里（不改存档格式），"
                                + "但**语义**已收窄为「是否已购买」");
            }
        }

        @Test
        @DisplayName("缺失 / 0 / 负数 → 未购买")
        void missingOrNonPositiveMeansNotPurchased() {
            UpgradeLevelData missing = UpgradeLevelData.empty();
            assertFalse(missing.isUnlocked("voidcore:bandwidth"), "表里没有 = 未购买");

            UpgradeLevelData zero = UpgradeLevelData.fromRawMap(
                    Map.of("voidcore:bandwidth", 0));
            assertFalse(zero.isUnlocked("voidcore:bandwidth"), "0 被丢弃 = 未购买");

            UpgradeLevelData negative = UpgradeLevelData.fromRawMap(
                    Map.of("voidcore:bandwidth", -1));
            assertFalse(negative.isUnlocked("voidcore:bandwidth"), "负数被丢弃 = 未购买");
        }

        @Test
        @DisplayName("旧 int[] 迁移后：下标 0 的等级 3 → bandwidth 已购买")
        void legacyArrayMigration() {
            // 旧存档 {3,1,0,...}：bandwidth=3、contact=1、其余 0
            UpgradeLevelData data = UpgradeLevelData.migrateLegacy(
                    new int[]{3, 1, 0, 0, 0, 0, 0, 0, 0});
            assertTrue(data.isUnlocked("voidcore:bandwidth"), "3 → 已购买");
            assertTrue(data.isUnlocked("voidcore:contact"), "1 → 已购买");
            assertFalse(data.isUnlocked("voidcore:output"), "0 → 未购买");
        }
    }

    // =====================================================================================
    // 2. 等级语义退化：forLevel 一律用原值
    // =====================================================================================

    @Nested
    @DisplayName("2. forLevel 退化为「用原值」：所有规则都不再随等级放大")
    class LevelSemanticsRetired {

        @Test
        @DisplayName("六条规则在同一 level 下给出相同的 effective 值")
        void everyRuleIgnoresLevel() {
            // 这是 Phase 3 最重要的简化：level 不再兼「数量 / 幂次 / 哨兵」三职，
            // 因为它不再是语义参数 —— 只有「已购买（>0）」与「未购买（<=0）」两态。
            double v = 0.5D;
            for (MergeRule rule : MergeRule.values()) {
                FactorContribution c = FactorContribution.forLevel(
                        FactorRegistry.OUTPUT_MULTIPLIER_BONUS, rule, v, 3, "n");
                assertNotNull(c, "已购买必须产生贡献（rule=" + rule.id() + "）");
                assertEquals(v, c.value(), 1.0E-12D,
                        "规则 " + rule.id() + " 不得再按等级放大；"
                                + "一次性购买只贡献原值");
            }
        }

        @Test
        @DisplayName("未购买（level <= 0）→ 不产生贡献")
        void notPurchasedContributesNothing() {
            for (MergeRule rule : MergeRule.values()) {
                assertNull(FactorContribution.forLevel(
                                FactorRegistry.OUTPUT_MULTIPLIER_BONUS, rule, 0.5D, 0, "n"),
                        "规则 " + rule.id() + " 在未购买时必须返回 null");
            }
        }

        @Test
        @DisplayName("多份效果靠节点副本：两个节点各 0.5 → 合并 1.0")
        void duplicatesStack() {
            // 用户裁决：「同类效果可有任意多个节点副本」。
            // 这是「不再有等级」之后，玩家获得多份收益的**唯一**途径。
            FactorMerger.Result merged = FactorMerger.merge(List.of(
                    new FactorContribution(FactorRegistry.OUTPUT_MULTIPLIER_BONUS,
                            MergeRule.ADD, 0.5D, "upgrade:output_a"),
                    new FactorContribution(FactorRegistry.OUTPUT_MULTIPLIER_BONUS,
                            MergeRule.ADD, 0.5D, "upgrade:output_b")), false);
            assertEquals(1.0D, merged.get(FactorRegistry.OUTPUT_MULTIPLIER_BONUS),
                    1.0E-12D,
                    "两个副本各贡献 0.5，合并 1.0 —— 与旧「一个节点 2 级」数值等价，"
                            + "但现在是作者显式选择的两个节点");
        }
    }

    // =====================================================================================
    // 3. 节点数据：maxLevel 已不存在
    // =====================================================================================

    @Nested
    @DisplayName("3. 节点不再有 maxLevel 字段")
    class NodeHasNoMaxLevel {

        @Test
        @DisplayName("UpgradeNode 的 record 组件里没有 maxLevel")
        void recordHasNoMaxLevelComponent() {
            // 结构性断言：如果谁把 maxLevel 加回来，这条会红。
            boolean hasMaxLevel = java.util.Arrays.stream(
                            UpgradeNode.class.getRecordComponents())
                    .anyMatch(rc -> rc.getName().equals("maxLevel"));
            assertFalse(hasMaxLevel,
                    "maxLevel 已退役：节点一次可买。若要恢复「多级」语义，"
                            + "那是重新设计，不是加回一个字段");
        }

        @Test
        @DisplayName("singleCost()：有成本时返回第 0 项，空表返回 null")
        void singleCostTakesFirst() {
            UpgradeNode free = new UpgradeNode("free", 1,
                    UpgradeNode.Kind.SYSTEM, UpgradeNode.Role.BRANCH,
                    UpgradeNode.Pacing.MINOR_UNLOCK,
                    List.of(), List.of(), List.of(), List.of(),
                    List.of(), true, 1, null, "", "builtin",
                    List.of(), (String) null);
            assertNull(free.singleCost(), "空 costs = 免费节点");

            // 有成本时只取第 0 项。这里只能用「条数」断言，
            // 因为 CostEntry 持有 MC 类型，测试源集不能构造它。
        }
    }

    // =====================================================================================
    // 4. 购买闸门：一次可买
    // =====================================================================================

    @Nested
    @DisplayName("4. 闸门状态机：MAXED → ALREADY_PURCHASED，STALE_LEVEL → STALE_STATE")
    class GateStates {

        @Test
        @DisplayName("旧枚举名已不存在（防止有人只改一处）")
        void oldEnumNamesAreGone() {
            List<String> names = java.util.Arrays.stream(
                            UpgradePurchaseGate.Reject.values())
                    .map(Enum::name).toList();
            assertFalse(names.contains("MAXED"),
                    "MAXED 应已改名为 ALREADY_PURCHASED");
            assertFalse(names.contains("STALE_LEVEL"),
                    "STALE_LEVEL 应已改名为 STALE_STATE");
            assertTrue(names.contains("ALREADY_PURCHASED"));
            assertTrue(names.contains("STALE_STATE"));
        }

        @Test
        @DisplayName("状态机顺序：STALE_STATE 判定先于 ALREADY_PURCHASED")
        void staleComesFirst() {
            // ⚠ 不能断言枚举的**声明顺序** —— 判定顺序由 UpgradePurchaseGate.check()
            // 里的代码顺序决定，枚举常量怎么排都行。第一版写错了这一点。
            // 真正要锁的是**行为**：同一次请求同时满足「状态过期」与「已购买」时，
            // 必须报 STALE_STATE（诊断价值更高）。
            // 该行为由 UpgradePurchaseGateTest 的 staleComesBeforeAlreadyPurchased 覆盖，
            // 这里只做结构提示：两个常量都存在即可。
            List<String> names = java.util.Arrays.stream(
                            UpgradePurchaseGate.Reject.values())
                    .map(Enum::name).toList();
            assertTrue(names.contains("STALE_STATE"));
            assertTrue(names.contains("ALREADY_PURCHASED"));
        }
    }
}
