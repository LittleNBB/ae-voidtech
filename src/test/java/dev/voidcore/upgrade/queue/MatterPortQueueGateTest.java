package dev.voidcore.upgrade.queue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import dev.voidcore.upgrade.UpgradeNode;
import dev.voidcore.upgrade.UpgradePlayerState;
import dev.voidcore.upgrade.UpgradeTreeSnapshot;
import dev.voidcore.upgrade.UpgradeTreeValidator;
import dev.voidcore.upgrade.UpgradeUnlockEvaluator;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link MatterPortQueueGate} 的纯逻辑测试（零 Minecraft 依赖）。
 *
 * <p>锁住三条容易写错、且只有靠真实 evaluator + 真实快照才能验证的边界：</p>
 * <ol>
 *   <li>缺端口只在「本可购买」时成立（端口研究节点、时代已到、前置齐全）；</li>
 *   <li>快照里根本没有 {@code matter_conversion_port} 节点 —— 端口是方块不是节点，
 *       判定不依赖一个「可购买的前置」；</li>
 *   <li>{@code EraLocked} / {@code GroupNotSatisfied} 等真实阻塞<b>不会</b>被报告成缺端口，
 *       各自保留原有语义。</li>
 * </ol>
 *
 * <p>测试用的快照走生产同一条链路（定义 → {@link UpgradeTreeValidator#validate} → 快照），
 * 因此节点的时代/前置/隔离结论与真实数据一致。{@code costs} 一律传 {@code List.of()} ——
 * test 源集没有 MC classpath，绝不构造 {@code CostEntry}。</p>
 */
class MatterPortQueueGateTest {

    // ---- 构造助手 -------------------------------------------------------------------------

    private static UpgradeNode node(String id, int layer, Integer era, String eraEntry, List<String> all) {
        return new UpgradeNode(id, layer,
                UpgradeNode.Kind.SYSTEM, UpgradeNode.Role.BRANCH,
                UpgradeNode.Pacing.MINOR_UNLOCK,
                all, List.of(), List.of(), List.of(),
                List.of(),                       // ← costs：绝不构造 CostEntry
                1, true, era, eraEntry, "test", "builtin");
    }

    private static UpgradeNode root() {
        return new UpgradeNode("root", 0,
                UpgradeNode.Kind.ROOT, UpgradeNode.Role.ROOT,
                UpgradeNode.Pacing.MILESTONE,
                List.of(), List.of(), List.of(), List.of(),
                List.of(),
                1, true, null, null, "test", "builtin");
    }

    private static UpgradeTreeSnapshot snapshotOf(List<UpgradeNode> nodes) {
        UpgradeTreeValidator.Result result = UpgradeTreeValidator.validate(nodes);
        assertTrue(result.errors().isEmpty(), "测试树不该有硬错误：" + result.errors());
        return UpgradeTreeSnapshot.from(nodes, result);
    }

    /** era2 入口 + 物品通道研究节点（旧前置 ae_extract 作为显式 all 前置）。 */
    private static UpgradeTreeSnapshot itemTree() {
        return snapshotOf(List.of(
                root(),
                node("bandwidth", 1, 1, null, List.of("root")),
                node("contact", 1, 1, null, List.of("root")),
                node("ae_extract", 1, 1, null, List.of("root")),
                node("era2_entry", 7, 2, "era2_entry", List.of("bandwidth", "contact")),
                node("matter_port_item", 8, 2, null, List.of("era2_entry", "ae_extract"))));
    }

    /** 玩家已进入时代Ⅱ且买齐前置 —— 研究节点处于「本可购买」。 */
    private static UpgradePlayerState era2Ready() {
        return UpgradePlayerState.of(Map.of(
                "root", 1, "bandwidth", 1, "contact", 1, "ae_extract", 1, "era2_entry", 1), 2);
    }

    // ---- 1. 正常判定 ----------------------------------------------------------------------

    @Test
    @DisplayName("本可购买 + 缺端口 → true（缺端口是唯一阻塞）")
    void missingPortOnlyWhenPurchasable() {
        assertTrue(MatterPortQueueGate.missingMatterPort(itemTree(), era2Ready(), "matter_port_item", false),
                "时代已到、前置齐全、只缺端口 → 应判缺端口");
    }

    @Test
    @DisplayName("端口已装（researchAllowed=true）→ false")
    void portPresentNoReason() {
        assertFalse(MatterPortQueueGate.missingMatterPort(itemTree(), era2Ready(), "matter_port_item", true));
    }

    // ---- 2. 端口不是升级节点 --------------------------------------------------------------

    @Test
    @DisplayName("快照里没有 matter_conversion_port 节点也不影响判定（端口是方块不是节点）")
    void snapshotHasNoMatterConversionPortNode() {
        UpgradeTreeSnapshot snap = itemTree();
        assertTrue(snap.getNode("matter_conversion_port").isEmpty(),
                "matter_conversion_port 是方块，不应出现在升级树快照里");
        // 仍然能正确判断「缺端口」—— 说明原因不依赖一个不存在的「可购买前置」
        assertTrue(MatterPortQueueGate.missingMatterPort(snap, era2Ready(), "matter_port_item", false));
    }

    // ---- 3. 真实阻塞不得被改报成缺端口 ----------------------------------------------------

    @Test
    @DisplayName("EraLocked 研究节点 → false，绝不被报告成缺端口")
    void eraLockedIsNotMissingPort() {
        // 玩家仍在时代Ⅰ：evaluator 因时代门禁拒绝 → 缺端口不是原因。
        UpgradePlayerState era1 = UpgradePlayerState.of(Map.of(
                "root", 1, "bandwidth", 1, "contact", 1, "ae_extract", 1), 1);
        UpgradeUnlockEvaluator.UnlockResult r =
                UpgradeUnlockEvaluator.evaluate(itemTree(), era1, "matter_port_item");
        assertFalse(r.canPurchase(), "前提：时代不足时 evaluator 应拒绝购买");
        assertInstanceOf(UpgradeUnlockEvaluator.BlockReason.EraLocked.class, r.blockedBy(),
                "前提：该节点此刻是 EraLocked");
        assertFalse(MatterPortQueueGate.missingMatterPort(itemTree(), era1, "matter_port_item", false),
                "EraLocked 时不得产出缺端口原因");
    }

    @Test
    @DisplayName("GroupNotSatisfied 研究节点 → false（前置没满足时先报前置）")
    void groupNotSatisfiedIsNotMissingPort() {
        // 已到时代Ⅱ，但没买 era2_entry → 前置组未满足。
        UpgradePlayerState missingEntry = UpgradePlayerState.of(Map.of(
                "root", 1, "bandwidth", 1, "contact", 1, "ae_extract", 1), 2);
        UpgradeUnlockEvaluator.UnlockResult r =
                UpgradeUnlockEvaluator.evaluate(itemTree(), missingEntry, "matter_port_item");
        assertFalse(r.canPurchase());
        assertInstanceOf(UpgradeUnlockEvaluator.BlockReason.GroupNotSatisfied.class, r.blockedBy());
        assertFalse(MatterPortQueueGate.missingMatterPort(itemTree(), missingEntry, "matter_port_item", false));
    }

    // ---- 4. 边界 --------------------------------------------------------------------------

    @Test
    @DisplayName("非研究节点永远不因端口门槛产出原因")
    void nonResearchNodeNever() {
        assertFalse(MatterPortQueueGate.missingMatterPort(itemTree(), era2Ready(), "ae_extract", false));
    }

    @Test
    @DisplayName("null 输入安全返回 false")
    void nullSafe() {
        assertFalse(MatterPortQueueGate.missingMatterPort(null, era2Ready(), "matter_port_item", false));
        assertFalse(MatterPortQueueGate.missingMatterPort(itemTree(), null, "matter_port_item", false));
        assertFalse(MatterPortQueueGate.missingMatterPort(itemTree(), era2Ready(), null, false));
    }
}
