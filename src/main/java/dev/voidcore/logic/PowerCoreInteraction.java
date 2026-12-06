package dev.voidcore.logic;

/**
 * 发电核心的右键判定：普通右键开状态页，潜行 + 非方块物品才投料。
 *
 * <p>零 Minecraft 依赖的纯函数，放在 {@code logic/} 以便被 {@code src/test} 的
 * 纯 JDK 单测覆盖；方块层只执行判定结果。</p>
 *
 * <p>方块物品在潜行时整条排除，好让原版的潜行放置（以及对着漏斗蹲下右键开界面）
 * 照常生效；方块与大批量材料走核心上方漏斗投料。</p>
 */
public final class PowerCoreInteraction {

    /** 右键发电核心的三种结果。 */
    public enum Action {
        /** 打开只读状态 GUI。 */
        OPEN_STATUS,
        /** 投 1 个物品进输入槽（潜行 + 主手为非方块物品）。 */
        FEED,
        /** 不接管，交回 AE 基类 / 原版。 */
        NONE
    }

    private PowerCoreInteraction() {
    }

    /**
     * 判定一次右键。
     *
     * @param mainHandEmpty       主手是否空栈
     * @param secondaryUse        是否按住潜行（{@code Player#isSecondaryUseActive()}）
     * @param mainHandIsBlockItem 主手是否为 {@code BlockItem}
     * @param spectator           是否旁观模式
     * @return 该执行的动作，永不为 {@code null}
     */
    public static Action decide(boolean mainHandEmpty, boolean secondaryUse, boolean mainHandIsBlockItem,
                                boolean spectator) {
        if (spectator) {
            // 旁观者不参与任何交互。
            return Action.NONE;
        }
        // 空手（潜行与否）与普通右键都是「看状态」，且不消耗任何物品。
        if (!secondaryUse || mainHandEmpty) {
            return Action.OPEN_STATUS;
        }
        // 潜行 + 方块 = 原版放置语义，本模组不介入；其余潜行手持物品才投料。
        return mainHandIsBlockItem ? Action.NONE : Action.FEED;
    }
}
