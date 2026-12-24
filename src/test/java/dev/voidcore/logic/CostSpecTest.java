package dev.voidcore.logic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * {@link CostSpec} 的纯 JDK 值约束测试。
 *
 * <p>该测试运行在零 Minecraft classpath 的标准 test source set 中。</p>
 */
class CostSpecCodecTest {

    /**
     * Count limit remains a pure model invariant.
     */
    @Test
    @DisplayName("MAX_COUNT 锁定为设计文档约定的 2304")
    void maxCountMatchesDesignDocument() {
        assertEquals(2304, CostSpec.MAX_COUNT,
                "MAX_COUNT 变更必须同步 docs/design/UPGRADE_COST_DESIGN.md §5 第 6 项");
    }

    /**
     * 上限必须远小于 {@code Integer.MAX_VALUE}：成本要按「背包里真有几个」来支付，
     * 一个不设上界的数字会让「作者多打几个 0」变成运行期的怪现象，
     * 而不是加载期就能看见的报错（见设计文档 §2 的加载期诊断表）。
     */
    @Test
    @DisplayName("MAX_COUNT 是收敛的上界，不是 int 上限")
    void maxCountIsABoundedBudget() {
        assertTrue(CostSpec.MAX_COUNT > 0, "上限必须是正数");
        assertTrue(CostSpec.MAX_COUNT < Integer.MAX_VALUE,
                "上限必须显著小于 int 上限，否则上界校验形同虚设");
    }

    @Test
    void costSpecValidatesExclusiveIdsAndCountWithoutMinecraft() {
        assertEquals(CostSpec.ofItem("flint", 1), CostSpec.ofItem("minecraft:flint", 1));
        assertEquals("minecraft:flint", CostSpec.ofItem("flint", 1).item());
        assertEquals("c:ingots/copper", CostSpec.ofTag("c:ingots/copper", 1).tag());
        assertThrows(IllegalArgumentException.class, () -> new CostSpec(null, null, 1));
        assertThrows(IllegalArgumentException.class, () -> new CostSpec("minecraft:flint", "c:flint", 1));
        assertThrows(IllegalArgumentException.class, () -> CostSpec.ofItem("minecraft:flint", 0));
        assertThrows(IllegalArgumentException.class,
                () -> CostSpec.ofItem("minecraft:flint", CostSpec.MAX_COUNT + 1));
        assertThrows(IllegalArgumentException.class, () -> CostSpec.ofItem("bad id", 1));
    }
}
