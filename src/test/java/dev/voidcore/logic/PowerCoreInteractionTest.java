package dev.voidcore.logic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * 发电核心右键判定顺序的单测。
 *
 * <p><b>为什么能测</b>：判定被抽成
 * {@link PowerCoreInteraction#decide(boolean, boolean, boolean, boolean)}，入参只有四个
 * {@code boolean}，出参是枚举 —— 本项目的 test 源集是<b>纯 JDK + JUnit</b>
 * （{@code build.gradle} 明确不引入任何 Minecraft 依赖，见其中 M2-006 的注释），
 * 所以任何吃 {@code ItemStack} / {@code Player} 的写法都编不过。这里测的正是「顺序」这条
 * 唯一的逻辑，方块层只剩下「拿判定结果去 openMenu / feed / 放行原版」的机械分派。</p>
 *
 * <p><b>测不到的部分（如实记录）</b>：{@code openMenu} 真的弹窗、{@code feed} 真的扣物品，
 * 以及「原版在潜行时会旁路方块使用、因此必须靠 {@code RightClickBlock} 监听纠正派发」这条
 * 派发事实，都需要 MC 运行时验证，不能在本项目的 test 源集里跑。
 * 派发结论已按 1.21.1 源码逐行核验（{@code ServerPlayerGameMode#useItemOn} 的
 * {@code flag1} 判据，见 {@code PowerCoreBlock} 类注释）。</p>
 */
class PowerCoreInteractionTest {

    private static final boolean EMPTY_HAND = true;
    private static final boolean ITEM_IN_HAND = false;
    private static final boolean NO_SECONDARY_USE = false;
    private static final boolean SECONDARY_USE = true;
    private static final boolean NOT_BLOCK_ITEM = false;
    private static final boolean IS_BLOCK_ITEM = true;
    private static final boolean NORMAL = false;
    private static final boolean SPECTATOR = true;

    @Test
    @DisplayName("普通右键 + 空手 → 打开只读状态 GUI")
    void emptyHandOpensStatusGui() {
        assertEquals(PowerCoreInteraction.Action.OPEN_STATUS,
                PowerCoreInteraction.decide(EMPTY_HAND, NO_SECONDARY_USE, NOT_BLOCK_ITEM, NORMAL));
    }

    @Test
    @DisplayName("普通右键 + 手持非方块物品 → 同一个状态 GUI，且绝不投料")
    void ordinaryHeldItemOpensSameStatusGui() {
        assertEquals(PowerCoreInteraction.Action.OPEN_STATUS,
                PowerCoreInteraction.decide(ITEM_IN_HAND, NO_SECONDARY_USE, NOT_BLOCK_ITEM, NORMAL),
                "普通右键手持物品必须开窗且不消耗物品");
        assertNotEquals(PowerCoreInteraction.Action.FEED,
                PowerCoreInteraction.decide(ITEM_IN_HAND, NO_SECONDARY_USE, NOT_BLOCK_ITEM, NORMAL),
                "普通右键一旦进入投料分支，手里拿着材料点核心就会既扣物品又打不开状态页");
    }

    @Test
    @DisplayName("普通右键 + 手持方块物品 → 同样开状态 GUI（不放置、不消耗）")
    void ordinaryHeldBlockItemOpensStatusGui() {
        assertEquals(PowerCoreInteraction.Action.OPEN_STATUS,
                PowerCoreInteraction.decide(ITEM_IN_HAND, NO_SECONDARY_USE, IS_BLOCK_ITEM, NORMAL),
                "手持方块普通右键仍必须开窗，否则玩家没法在建筑途中查看核心状态");
    }

    @Test
    @DisplayName("潜行 + 手持非方块物品 → 投料（且不开 GUI）")
    void sneakWithNonBlockItemFeeds() {
        assertEquals(PowerCoreInteraction.Action.FEED,
                PowerCoreInteraction.decide(ITEM_IN_HAND, SECONDARY_USE, NOT_BLOCK_ITEM, NORMAL));
        assertNotEquals(PowerCoreInteraction.Action.OPEN_STATUS,
                PowerCoreInteraction.decide(ITEM_IN_HAND, SECONDARY_USE, NOT_BLOCK_ITEM, NORMAL),
                "潜行是复用手动的投料入口，它必须与开窗互斥");
    }

    @Test
    @DisplayName("潜行 + 手持方块物品 → 不介入（保留原版潜行放置 / 蹲着开漏斗界面）")
    void sneakWithBlockItemIsLeftToVanilla() {
        assertEquals(PowerCoreInteraction.Action.NONE,
                PowerCoreInteraction.decide(ITEM_IN_HAND, SECONDARY_USE, IS_BLOCK_ITEM, NORMAL),
                "把方块吞进投料通道会破坏玩家的建造与漏斗操作手感");
        assertNotEquals(PowerCoreInteraction.Action.FEED,
                PowerCoreInteraction.decide(ITEM_IN_HAND, SECONDARY_USE, IS_BLOCK_ITEM, NORMAL));
    }

    @Test
    @DisplayName("潜行 + 空手 → 仍开 GUI（没有「投空」这种动作）")
    void sneakWithEmptyHandStillOpensStatusGui() {
        assertEquals(PowerCoreInteraction.Action.OPEN_STATUS,
                PowerCoreInteraction.decide(EMPTY_HAND, SECONDARY_USE, NOT_BLOCK_ITEM, NORMAL));
    }

    @Test
    @DisplayName("旁观模式 → 什么都不做（潜行与否、手上有没有东西都一样）")
    void spectatorDoesNothing() {
        assertEquals(PowerCoreInteraction.Action.NONE,
                PowerCoreInteraction.decide(EMPTY_HAND, NO_SECONDARY_USE, NOT_BLOCK_ITEM, SPECTATOR));
        assertEquals(PowerCoreInteraction.Action.NONE,
                PowerCoreInteraction.decide(ITEM_IN_HAND, NO_SECONDARY_USE, NOT_BLOCK_ITEM, SPECTATOR));
        assertEquals(PowerCoreInteraction.Action.NONE,
                PowerCoreInteraction.decide(ITEM_IN_HAND, SECONDARY_USE, NOT_BLOCK_ITEM, SPECTATOR),
                "旁观者潜行右键也必须被拦住，否则会便宜地消耗展示用物品");
        assertEquals(PowerCoreInteraction.Action.NONE,
                PowerCoreInteraction.decide(ITEM_IN_HAND, SECONDARY_USE, IS_BLOCK_ITEM, SPECTATOR));
    }

    @Test
    @DisplayName("「潜行 + 非方块物品」是唯一进入投料的分支")
    void feedRequiresSneakAndNonBlockItemTogether() {
        assertNotEquals(PowerCoreInteraction.Action.FEED,
                PowerCoreInteraction.decide(EMPTY_HAND, NO_SECONDARY_USE, NOT_BLOCK_ITEM, NORMAL));
        assertNotEquals(PowerCoreInteraction.Action.FEED,
                PowerCoreInteraction.decide(ITEM_IN_HAND, NO_SECONDARY_USE, NOT_BLOCK_ITEM, NORMAL));
        assertNotEquals(PowerCoreInteraction.Action.FEED,
                PowerCoreInteraction.decide(EMPTY_HAND, SECONDARY_USE, NOT_BLOCK_ITEM, NORMAL));
        assertNotEquals(PowerCoreInteraction.Action.FEED,
                PowerCoreInteraction.decide(ITEM_IN_HAND, SECONDARY_USE, IS_BLOCK_ITEM, NORMAL));
        assertEquals(PowerCoreInteraction.Action.FEED,
                PowerCoreInteraction.decide(ITEM_IN_HAND, SECONDARY_USE, NOT_BLOCK_ITEM, NORMAL));
    }

    @Test
    @DisplayName("枚举仍只有三条动作（新增分支必须同步本测试与方块层分派）")
    void actionSetIsStable() {
        assertEquals(3, PowerCoreInteraction.Action.values().length);
    }
}
