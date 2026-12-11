package dev.voidcore.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link VoidErosionRules} 的<b>消费与归属契约</b>（纯 JDK，不碰 Minecraft）。
 *
 * <p>钉死三件最容易写歪的事：</p>
 * <ul>
 *   <li><b>每 tick 恰好 1 颗</b>虚空结晶 —— 不折算、不加 interval、不多扣；</li>
 *   <li><b>创造模式免耗</b> —— 与 {@code VoidWandItem} 同一条惯例；</li>
 *   <li><b>绝不覆盖别人的快照</b> —— 已是 {@code void_space} 的格不 convert，
 *       不是自己转化的格不 restore。</li>
 * </ul>
 */
class VoidErosionRulesTest {

    @Test
    @DisplayName("维持费用口径固定为每 tick 1 颗（不提供频率配置）")
    void crystalsPerTickIsOne() {
        assertEquals(1, VoidErosionRules.CRYSTALS_PER_TICK, "用户口径：每 tick 1 颗");
        assertTrue(VoidErosionRules.mustRetractOnPaymentFailure(), "付不出就要转收回");
    }

    @Test
    @DisplayName("付费：有结晶就扣恰好 1 颗")
    void payConsumesExactlyOne() {
        FakePurse purse = new FakePurse(false, 3);
        assertTrue(VoidErosionRules.pay(purse));
        assertEquals(2, purse.total());
        assertTrue(VoidErosionRules.pay(purse));
        assertEquals(1, purse.total());
        assertTrue(VoidErosionRules.pay(purse));
        assertEquals(0, purse.total());
    }

    @Test
    @DisplayName("付费边界：0 颗付不出（不出现负数）")
    void payFailsWhenEmpty() {
        FakePurse purse = new FakePurse(false, 0);
        assertFalse(VoidErosionRules.pay(purse));
        assertEquals(0, purse.total(), "付不出时不能扣成负数");

        FakePurse one = new FakePurse(false, 1);
        assertTrue(VoidErosionRules.pay(one));
        assertEquals(0, one.total());
        assertFalse(VoidErosionRules.pay(one), "扣完最后一颗后立刻付不出");
    }

    @Test
    @DisplayName("付费：散落在多个槽位时逐个扣，只在当前槽扣完才换下一槽")
    void payUsesFirstAvailableSlot() {
        FakePurse purse = FakePurse.multi(1, 2, 3, 5);
        assertTrue(VoidErosionRules.pay(purse));
        assertEquals(0, purse.crystalsAt(0), "只扣了第一槽的那 1 颗");
        assertEquals(2, purse.crystalsAt(1), "后面的槽一颗不动");
        assertEquals(3, purse.crystalsAt(2));
        assertEquals(5, purse.crystalsAt(3));

        // 沿用 VoidWandItem.findCrystal 的惯例：取第一个非空结晶栈，
        // 该槽扣完后再落到下一个非空槽（不会跳过有货的槽）。
        FakePurse packed = FakePurse.multi(2, 0, 0, 3);
        assertEquals(2, packed.crystalsAt(0));
        assertTrue(VoidErosionRules.pay(packed));
        assertTrue(VoidErosionRules.pay(packed));
        assertEquals(0, packed.crystalsAt(0), "第一槽的 2 颗被扣光");
        assertTrue(VoidErosionRules.pay(packed), "第一槽空了就换到第 4 槽继续扣");
        assertEquals(2, packed.crystalsAt(3));
        assertTrue(VoidErosionRules.pay(packed));
        assertTrue(VoidErosionRules.pay(packed));
        assertEquals(0, packed.total(), "所有槽都空了");
        assertFalse(VoidErosionRules.pay(packed), "全空之后付不出");
    }

    @Test
    @DisplayName("创造模式免耗：付得出，但不扣任何物品")
    void creativePaysWithoutConsuming() {
        FakePurse creative = new FakePurse(true, 0);
        assertTrue(VoidErosionRules.pay(creative), "创造模式即便空包也付得出");
        assertEquals(0, creative.total(), "创造模式不扣物品");

        FakePurse creativeWithItems = new FakePurse(true, 5);
        for (int i = 0; i < 10; i++) {
            assertTrue(VoidErosionRules.pay(creativeWithItems));
        }
        assertEquals(5, creativeWithItems.total(), "创造模式永远不动背包");
    }

    @Test
    @DisplayName("空钱包（null）一律付不出，不抛异常")
    void nullPurseFails() {
        assertFalse(VoidErosionRules.pay(null));
    }

    @Test
    @DisplayName("归属保护：已是虚空、或已归本领域的格不得再 convert")
    void skipConvertWhenAlreadyVoidOrOwned() {
        assertTrue(VoidErosionRules.shouldSkipConvert(true, false),
                "已是 void_space 的格再 convert 会把虚空写进快照 → 永久不可还原");
        assertTrue(VoidErosionRules.shouldSkipConvert(false, true),
                "已归本领域的格不必重转");
        assertTrue(VoidErosionRules.shouldSkipConvert(true, true));
        assertFalse(VoidErosionRules.shouldSkipConvert(false, false),
                "普通未转化的格照常 convert");
    }

    @Test
    @DisplayName("收回保护：只还原自己转化的格")
    void skipRestoreUnlessOwned() {
        assertFalse(VoidErosionRules.shouldSkipRestore(true), "自己转化的格要还原");
        assertTrue(VoidErosionRules.shouldSkipRestore(false),
                "手杖/其他领域造的虚空绝不能收回");
    }

    @Test
    @DisplayName("还原结论四分类：不归自己=SKIP，已非虚空=ABANDON，失败=RETRY，成功=DONE")
    void decideRestoreClassifies() {
        assertEquals(VoidErosionRules.RestoreDecision.SKIP,
                VoidErosionRules.decideRestore(false, true, false),
                "别人的格连尝试都不能算");
        assertEquals(VoidErosionRules.RestoreDecision.SKIP,
                VoidErosionRules.decideRestore(false, false, false));

        assertEquals(VoidErosionRules.RestoreDecision.ABANDON,
                VoidErosionRules.decideRestore(true, false, false),
                "已不是虚空块：本领域无物可还，放弃归属（否则永远收不完）");
        assertEquals(VoidErosionRules.RestoreDecision.ABANDON,
                VoidErosionRules.decideRestore(true, false, true),
                "已非虚空时即便 restore 返回 true 也不算还了本领域的格");

        assertEquals(VoidErosionRules.RestoreDecision.RETRY,
                VoidErosionRules.decideRestore(true, true, false),
                "★ 关键：还原失败必须留在队里重试，不能当收完（会永久留洞）");
        assertEquals(VoidErosionRules.RestoreDecision.DONE,
                VoidErosionRules.decideRestore(true, true, true));
    }

    @Test
    @DisplayName("★ 收回期抑制冻结：只有「正在收回 + 同维度 + 本领域拥有的格」才豁免")
    void suppressEffectOnlyForRetiringOwnedCells() {
        assertTrue(VoidErosionRules.suppressEffect(true, true, true),
                "收回中 + 同维度 + 归本领域 → 必须放开冻结，否则实体占位 forever 挡住 restore");

        assertFalse(VoidErosionRules.suppressEffect(true, true, false),
                "收回中但格不归本领域（手杖/他人领域）→ 冻结伤害照旧");
        assertFalse(VoidErosionRules.suppressEffect(false, true, true),
                "扩张/维持期自己拥有的格 → 仍是杀伤区，冻结伤害照旧");
        assertFalse(VoidErosionRules.suppressEffect(false, false, false),
                "完全无关的虚空格 → 照旧");
    }

    @Test
    @DisplayName("★ 跨维度不得串味：另一个维度同坐标的收回中领域不能解除这里的冻结/伤害")
    void suppressEffectRequiresSameDimension() {
        // 方块坐标每维度独立，BlockPos 不含维度。另一个维度同坐标正在收回的领域
        // 若参与判定，就会把本维度正常使用的虚空杀伤区解除掉。
        assertFalse(VoidErosionRules.suppressEffect(true, false, true),
                "★ 收回中且归「它」所有，但不同维度 → 绝不豁免（跨维度同坐标是两个位置）");
        assertFalse(VoidErosionRules.suppressEffect(true, false, false));

        // 同维度才是豁免的必要条件
        assertTrue(VoidErosionRules.suppressEffect(true, true, true),
                "同维度 + 收回中 + 归本领域 → 唯一会豁免的组合");

        // 三个条件里任何一个为假都不豁免（真值表完备性）
        for (boolean retracting : new boolean[] {true, false}) {
            for (boolean sameDim : new boolean[] {true, false}) {
                for (boolean owned : new boolean[] {true, false}) {
                    boolean expected = retracting && sameDim && owned;
                    assertEquals(expected,
                            VoidErosionRules.suppressEffect(retracting, sameDim, owned),
                            "组合 (retracting=" + retracting + ", sameDim=" + sameDim
                                    + ", owned=" + owned + ") 判定不符");
                }
            }
        }
    }

    @Test
    @DisplayName("重叠判定：球心距离 ≤ 两半径之和视为重叠（最小防护用）")
    void sphereOverlap() {
        // 半径改用新的基础口径（1 个侵蚀模块 → 有效半径 16，不是改造前的 8）。
        int radius = VoidErosionRules.BASE_RADIUS;
        assertEquals(16, radius, "基础有效半径是 16（用户裁决：1 个模块 = 16 格）");
        assertTrue(VoidErosionRules.spheresOverlap(0, 0, 0, radius, radius), "同一点必然重叠");
        assertTrue(VoidErosionRules.spheresOverlap(32, 0, 0, radius, radius),
                "相距恰好 2R（32 格）仍只有一格相切，算重叠");
        assertFalse(VoidErosionRules.spheresOverlap(33, 0, 0, radius, radius),
                "相距 33 格时两球不相交");
        assertTrue(VoidErosionRules.spheresOverlap(8, 8, 8, radius, radius));
        assertFalse(VoidErosionRules.spheresOverlap(40, 40, 0, radius, radius));
        assertFalse(VoidErosionRules.spheresOverlap(0, 80, 0, radius, radius));
    }

    @Test
    @DisplayName("★ 半径推导：1~5 个侵蚀模块 → 16/20/24/28/32，参数半径 +1")
    void erosionRadiusRules() {
        assertEquals(16, VoidErosionRules.effectiveRadius(1), "1 个模块 → 16 格");
        assertEquals(20, VoidErosionRules.effectiveRadius(2), "2 个模块 → 20 格");
        assertEquals(24, VoidErosionRules.effectiveRadius(3), "3 个模块 → 24 格");
        assertEquals(28, VoidErosionRules.effectiveRadius(4), "4 个模块 → 28 格");
        assertEquals(32, VoidErosionRules.effectiveRadius(5), "5 个模块 → 32 格（2026-12 扩档）");

        // 超上限夹到 5（第 6 个装不进去，但已有数据不能越界）
        assertEquals(32, VoidErosionRules.effectiveRadius(6));
        assertEquals(32, VoidErosionRules.effectiveRadius(99));

        // 0 或负数 → 0（模块未生效，调用方应先拒；0 不能拿去建几何）
        assertEquals(0, VoidErosionRules.effectiveRadius(0));
        assertEquals(0, VoidErosionRules.effectiveRadius(-3));

        // 参数半径 = 有效半径 + 1（多算一层给凸起判据）
        for (int count = 1; count <= 5; count++) {
            assertEquals(VoidErosionRules.effectiveRadius(count) + 1,
                    VoidErosionRules.parameterRadius(VoidErosionRules.effectiveRadius(count)));
        }
        assertEquals(17, VoidErosionRules.parameterRadius(16));
        assertEquals(33, VoidErosionRules.parameterRadius(32));
    }

    @Test
    @DisplayName("★ 常量唯一真相：规则类的数值全部引用几何类（不另存字面量）")
    void radiusConstantsAreShared() {
        assertEquals(VoidSphereGeometry.BASE_EFFECTIVE_RADIUS, VoidErosionRules.BASE_RADIUS);
        assertEquals(VoidSphereGeometry.RADIUS_PER_LEVEL, VoidErosionRules.RADIUS_PER_EXTRA_MODULE);
        assertEquals(VoidSphereGeometry.MAX_LEVEL, VoidErosionRules.MAX_MODULES);
    }

    @Test
    @DisplayName("★ 占位判定：扩张/维持/收回都占位，只有 FINISHED 不占")
    void reservesSpaceIncludesRetracting() {
        assertTrue(VoidErosionRules.reservesSpace(VoidErosionFieldState.Stage.EXPANDING));
        assertTrue(VoidErosionRules.reservesSpace(VoidErosionFieldState.Stage.MAINTAINING));
        assertTrue(VoidErosionRules.reservesSpace(VoidErosionFieldState.Stage.RETRACTING),
                "★ 收回中仍占位：它会继续把自家格还原成原方块，"
                        + "新领域在它球内展开的格既无归属、事后又会被还原成洞");
        assertFalse(VoidErosionRules.reservesSpace(VoidErosionFieldState.Stage.FINISHED),
                "只有已收完（即将出队）的领域不再占位");
    }

    @Test
    @DisplayName("维持期补回：只补自己的格，且必须走「不改快照」的路径")
    void maintainReinstateRules() {
        // 自己拥有的格、已不是虚空 → 要补回虚空
        assertTrue(VoidErosionRules.needsReinstate(true, false),
                "自家格被人填掉了：必须补回，否则领域内会出现缺口");
        // 已经是虚空 → 不需要（而且绝不能 convert，否则快照被覆盖成虚空）
        assertFalse(VoidErosionRules.needsReinstate(true, true));
        // 不是自己的格 → 一律不碰（抢过来就是覆盖别人的快照）
        assertFalse(VoidErosionRules.needsReinstate(false, false));
        assertFalse(VoidErosionRules.needsReinstate(false, true));

        // 补回路径与 convert 路径必须是两条不同的判定：
        // 扩张期对自己拥有的格会跳过（已转化过），维持期则正是要补。
        assertTrue(VoidErosionRules.shouldSkipConvert(false, true),
                "扩张期：已归本领域的格跳过 convert");
        assertTrue(VoidErosionRules.needsReinstate(true, false),
                "维持期：同一个已归本领域的格、若已不是虚空，则必须补回 —— "
                        + "这两条判定不能互相代替");
    }

    /** 测试用钱包：槽位模型与 Minecraft 背包同为「多个槽位、每槽一堆」。 */
    private static final class FakePurse implements VoidErosionRules.Purse {

        private final boolean creative;
        private final int[] crystals;

        private FakePurse(boolean creative, int crystals) {
            this.creative = creative;
            this.crystals = new int[] {crystals};
        }

        private FakePurse(boolean creative, int[] crystals) {
            this.creative = creative;
            this.crystals = crystals;
        }

        /** 前三槽都是结晶，第 4 槽是「别的物品」以外的可结晶槽（本测试只关心数量）。 */
        private static FakePurse multi(int a, int b, int c, int d) {
            return new FakePurse(false, new int[] {a, b, c, d});
        }

        private int total() {
            int sum = 0;
            for (int value : this.crystals) {
                sum += value;
            }
            return sum;
        }

        private int crystalsAt(int slot) {
            return this.crystals[slot];
        }

        @Override
        public boolean creative() {
            return this.creative;
        }

        @Override
        public int slotCount() {
            return this.crystals.length;
        }

        @Override
        public boolean isCrystal(int slot) {
            return true;
        }

        @Override
        public int count(int slot) {
            return this.crystals[slot];
        }

        @Override
        public void consume(int slot, int amount) {
            this.crystals[slot] -= amount;
        }
    }
}
