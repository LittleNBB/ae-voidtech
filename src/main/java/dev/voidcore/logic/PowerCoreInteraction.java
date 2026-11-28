package dev.voidcore.logic;

/**
 * 发电核心的<b>右键判定顺序</b>（用户裁决：「发电核心点开只能查看状态，在虚空升级终端里才能查看升级」）。
 *
 * <p>这条顺序是 M1 主通道（投料）与新的只读状态页之间<b>唯一</b>的分岔点，所以它被抽成一个
 * 零 Minecraft 依赖的纯函数放进 {@code logic/}：方块层只负责执行判定结果，
 * 判定本身可以被 {@code src/test} 的纯 JDK 单测覆盖（{@link #decide} 的入参全是 {@code boolean}，
 * 不需要 {@code ItemStack} / {@code Player}）。</p>
 *
 * <h2>判定顺序（自上而下，第一条命中即返回）</h2>
 * <ol>
 *   <li><b>旁观者</b> → {@link Action#NONE}（不投料、不开窗，与原版一致）</li>
 *   <li><b>空手</b> → {@link Action#OPEN_STATUS}（打开只读状态 GUI）</li>
 *   <li><b>手持任意物品</b> → {@link Action#FEED}（投料，<b>不</b>开 GUI）</li>
 * </ol>
 *
 * <p><b>为什么「手持物品」必须优先于开窗</b>：M1 的玩家流程就是「手里攥着材料狂点核心」。
 * 一旦开窗抢在投料之前，玩家每点一次都要先关界面，投料通道废掉。
 * 这也是 {@code void_core_panel} 被废弃后<b>不再有任何物品能开窗</b>的原因 ——
 * 开窗入口只剩空手，物品永远只投料。</p>
 *
 * <p><b>为什么不做「手持 void_core_panel 则开窗」</b>：该物品已废弃（注册已移除），
 * 存档里的旧实例会变成空气，不存在「手上还拿着面板」这种状态；这里也不留任何兼容分支，
 * 免得以后有人把它当成复活点。</p>
 */
public final class PowerCoreInteraction {

    /** 右键发电核心的三种结果（方块层据此分支，不再自己判断顺序）。 */
    public enum Action {
        /** 打开只读状态 GUI（空手）。 */
        OPEN_STATUS,
        /** 投 1 个物品进输入槽（手持物品，M1 主通道）。 */
        FEED,
        /** 什么都不做，交回 AE 基类 / 原版（旁观者，或未来新增的否决条件）。 */
        NONE
    }

    private PowerCoreInteraction() {
    }

    /**
     * 判定一次右键（顺序见类注释）。
     *
     * @param handEmpty 主手是否空栈（{@code ItemStack#isEmpty()}）
     * @param spectator 玩家是否处于旁观模式（{@code Player#isSpectator()}）
     * @return 该执行的动作，永不为 {@code null}
     */
    public static Action decide(boolean handEmpty, boolean spectator) {
        if (spectator) {
            // 旁观者不参与任何交互：既不投料（会消耗展示用物品），也不开窗。
            return Action.NONE;
        }
        // 空手 = 查看状态；手持物品 = 投料。顺序不可颠倒（见类注释）。
        return handEmpty ? Action.OPEN_STATUS : Action.FEED;
    }
}
