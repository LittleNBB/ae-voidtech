package dev.voidcore.phase2d;

import dev.voidcore.structure.FormationState;
import dev.voidcore.upgrade.net.QueueItemWire;
import dev.voidcore.upgrade.net.QueueWireMapper;
import dev.voidcore.upgrade.queue.ItemRequirement;
import dev.voidcore.upgrade.queue.QueueAction;
import dev.voidcore.upgrade.queue.QueueBlockReason;
import dev.voidcore.upgrade.queue.QueueEntry;
import dev.voidcore.upgrade.queue.QueuePlanner;
import dev.voidcore.upgrade.queue.QueueStatus;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 在现有 Minecraft 运行时中动态核对真实 Wire 映射与缺口构造。 */
class QueueStructureWireBehaviorTest {
    private static final String NODE = "test:missing";

    private static QueueEntry entry(String node, long sequence) {
        return new QueueEntry(node, sequence, null, null);
    }

    @ParameterizedTest
    @EnumSource(FormationState.class)
    @NullSource
    void wireRetainsClippedGapsAndSpecificStructureReason(FormationState state) {
        var gaps = new ArrayList<ItemRequirement>();
        for (int i = 0; i < QueueItemWire.MAX_GAPS + 3; i++) {
            gaps.add(new ItemRequirement("test:item_" + i, i + 1));
        }
        var reason = new QueueBlockReason.StructureNotFormed(gaps, state);
        var result = new QueuePlanner.Plan(List.of(new QueuePlanner.EntryOutcome(NODE,
                QueueStatus.WAITING_STRUCTURE, reason)), List.of(), new QueueAction.Wait());
        var wire = QueueWireMapper.toWire(List.of(entry(NODE, 1)), result, null, Set.of()).getFirst();
        assertEquals("WAITING_STRUCTURE", wire.status());
        assertEquals(QueueItemWire.MAX_GAPS, wire.gaps().size());
        assertEquals(3, wire.gapOverflow());
        for (int i = 0; i < wire.gaps().size(); i++) {
            assertEquals(gaps.get(i).itemId(), wire.gaps().get(i).itemId());
            assertEquals(gaps.get(i).amount(), wire.gaps().get(i).amount());
        }
        String expected = switch (reason.state()) {
            case CHECKING -> "检测中";
            case CHUNKS_UNLOADED -> "所需区块未加载";
            case LOCKED -> "尚未开放中央球体";
            case MISSING_BLOCK -> "缺少方块";
            case WRONG_STATE -> "方块状态不符";
            case FORMED -> "已成型";
            case NEEDS_SPHERE -> "需要先建成球体";
            case NO_CONTROLLER -> "缺少控制器";
            case BLUEPRINT_UNAVAILABLE -> "蓝图不可用";
        };
        assertEquals("中央球体：" + expected, wire.reasonText());
        assertEquals("等待", QueueWireMapper.describeAction(result));
    }
}
