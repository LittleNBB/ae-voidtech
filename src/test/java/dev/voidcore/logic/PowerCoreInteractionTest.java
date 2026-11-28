package dev.voidcore.logic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * 发电核心右键判定顺序的单测（任务 3：必须验证「投料没坏」）。
 *
 * <p><b>为什么能测</b>：判定被抽成 {@link PowerCoreInteraction#decide(boolean, boolean)}，
 * 入参只有两个 {@code boolean}，出参是枚举 —— 本项目的 test 源集是<b>纯 JDK + JUnit</b>
 * （{@code build.gradle} 明确不引入任何 Minecraft 依赖，见其中 M2-006 的注释），
 * 所以任何吃 {@code ItemStack} / {@code Player} 的写法都编不过。这里测的正是「顺序」这条
 * 唯一的逻辑，方块层只剩下「拿判定结果去 openMenu / feed」的机械分派。</p>
 *
 * <p><b>测不到的部分（如实记录）</b>：{@code openMenu} 真的弹窗、{@code feed} 真的扣物品，
 * 都需要 MC 运行时（{@code ServerPlayer} / {@code SimpleMenuProvider}），属于实机验证项，
 * 不能在本项目的 test 源集里跑。</p>
 */
class PowerCoreInteractionTest {

    private static final boolean EMPTY_HAND = true;
    private static final boolean ITEM_IN_HAND = false;
    private static final boolean NORMAL = false;
    private static final boolean SPECTATOR = true;

    @Test
    @DisplayName("空手 → 打开只读状态 GUI（不投料）")
    void emptyHandOpensStatusGui() {
        assertEquals(PowerCoreInteraction.Action.OPEN_STATUS,
                PowerCoreInteraction.decide(EMPTY_HAND, NORMAL));
    }

    @Test
    @DisplayName("手持任意物品 → 投料，且绝不开 GUI（M1 主通道不能被抢）")
    void itemInHandFeedsAndNeverOpensGui() {
        assertEquals(PowerCoreInteraction.Action.FEED,
                PowerCoreInteraction.decide(ITEM_IN_HAND, NORMAL));
        assertNotEquals(PowerCoreInteraction.Action.OPEN_STATUS,
                PowerCoreInteraction.decide(ITEM_IN_HAND, NORMAL),
                "手持物品时开窗会顶掉投料，M1 主通道直接失效");
    }

    @Test
    @DisplayName("首创者（旁观模式）→ 什么都不做")
    void spectatorDoesNothing() {
        assertEquals(PowerCoreInteraction.Action.NONE,
                PowerCoreInteraction.decide(EMPTY_HAND, SPECTATOR));
        assertEquals(PowerCoreInteraction.Action.NONE,
                PowerCoreInteraction.decide(ITEM_IN_HAND, SPECTATOR));
    }

    @Test
    @DisplayName("空手与手持物品必须落在不同分支（顺序没有退化成同一支）")
    void handStateIsTheOnlyDiscriminator() {
        PowerCoreInteraction.Action empty = PowerCoreInteraction.decide(EMPTY_HAND, NORMAL);
        PowerCoreInteraction.Action full = PowerCoreInteraction.decide(ITEM_IN_HAND, NORMAL);
        assertNotEquals(empty, full, "空手与手持物品的结果必须不同，否则投料或开窗有一个已经丢了");
        assertEquals(3, PowerCoreInteraction.Action.values().length);
    }
}
