package dev.voidcore.upgrade.queue.craft;

import java.util.Objects;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

/**
 * 玩家「最近一次有效操作的核心」的会话绑定记录。
 *
 * <h2>为什么需要它（不能只靠菜单上下文）</h2>
 * <p>管理命令（尤其是 {@code acknowledge-orphan}，它正是用来处理异常状态的出口）
 * 不能在「玩家必须开着 GUI」的前提下才能执行 —— 那会让最需要它的时候用不了。
 * 而现有 {@code UpgradeBuyRequestHandler.resolveCore(player)} 完全依赖
 * {@code player.containerMenu}，命令执行时菜单通常是关着的。</p>
 *
 * <h2>记录什么、什么时候清（按裁决）</h2>
 * <table border="1">
 *   <caption>生命周期</caption>
 *   <tr><th>时机</th><th>动作</th></tr>
 *   <tr><td>玩家打开有效的核心升级界面</td><td>写入 / 更新</td></tr>
 *   <tr><td>玩家关闭菜单</td><td><b>不清除</b>（否则又退化成「必须开着 GUI」）</td></tr>
 *   <tr><td>玩家打开另一个核心</td><td>更新为新核心</td></tr>
 *   <tr><td>玩家断线</td><td>清除</td></tr>
 * </table>
 * <p>死亡 / 换维度等事件<b>不自行扩大清理规则</b>（按裁决）；
 * 命令执行时用 {@link CoreBindingValidator} 重新校验绑定的有效性。</p>
 *
 * <h2>为什么记录来源 terminal</h2>
 * <p>只有核心坐标是不够的：命令执行时必须重新验证「这个终端还在、那个朝向还连着这个核心」。
 * 少了来源信息就无法做这层校验，也就无法排除「终端被拆、线缆被换、核心被换人」之后
 * 一次失效绑定继续可用的风险。</p>
 *
 * <p><b>零 MC 依赖</b>：用 {@code String} 存维度 id、{@code long} 存压缩后的坐标与朝向，
 * 这样本类可进 {@code test} 源集。MC 类型的转换在适配层做。</p>
 *
 * @param coreDim       核心所在维度 id（如 {@code "minecraft:overworld"}）
 * @param coreX         核心坐标
 * @param coreY
 * @param coreZ
 * @param terminalDim   来源终端所在维度 id
 * @param terminalX     终端宿主坐标
 * @param terminalY
 * @param terminalZ
 * @param terminalSide  来源朝向（0..5，对应 {@code Direction} 的 3D data value）
 * @param recordedTick  记录时刻的游戏 tick（仅供诊断，不参与判定）
 */
public record CoreBinding(
        String coreDim, int coreX, int coreY, int coreZ,
        String terminalDim, int terminalX, int terminalY, int terminalZ,
        int terminalSide,
        long recordedTick) {

    public CoreBinding {
        Objects.requireNonNull(coreDim, "coreDim 不能为空");
        Objects.requireNonNull(terminalDim, "terminalDim 不能为空");
        if (terminalSide < 0 || terminalSide > 5) {
            // Direction 的 3D data value 是 0..5。超出范围说明传错了，
            // 而一个错误的朝向会让后续「终端那一面还连着核心吗」的校验静默失效。
            throw new IllegalArgumentException("terminalSide 必须在 0..5，实际 " + terminalSide);
        }
    }

    /** 核心坐标的紧凑表示（用于日志与命令输出）。 */
    public String corePosText() {
        return coreX + ", " + coreY + ", " + coreZ;
    }

    /** 终端坐标的紧凑表示。 */
    public String terminalPosText() {
        return terminalX + ", " + terminalY + ", " + terminalZ;
    }

    /**
     * 同一核心？只比维度与坐标。
     *
     * <p>用于「玩家打开另一个核心时更新」的判定：来源 terminal 可能不同
     * （同一个核心可以从多个终端操作），但那是同一条绑定。</p>
     */
    public boolean sameCore(@Nullable CoreBinding other) {
        if (other == null) {
            return false;
        }
        return coreDim.equals(other.coreDim)
                && coreX == other.coreX && coreY == other.coreY && coreZ == other.coreZ;
    }

    /** 供日志：一行描述。 */
    public String describe() {
        return "core=" + coreDim + "@(" + corePosText() + ")"
                + " terminal=" + terminalDim + "@(" + terminalPosText() + ") side=" + terminalSide;
    }

    /**
     * 供 {@code CoreAccessService} 的 map 使用的键。
     *
     * <p>抽成静态方法而不是让调用方拼字符串：键的构造只该有一处，
     * 否则某处漏写维度就会让两个不同维度的同坐标核心撞在一起。</p>
     */
    public static String keyOf(UUID playerId) {
        Objects.requireNonNull(playerId, "playerId 不能为空");
        return playerId.toString();
    }
}
