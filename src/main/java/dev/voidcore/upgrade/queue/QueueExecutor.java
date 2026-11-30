package dev.voidcore.upgrade.queue;

import java.util.List;

import org.jetbrains.annotations.Nullable;

import net.minecraft.world.entity.player.Player;

import dev.voidcore.VoidCore;
import dev.voidcore.blockentity.PowerCoreBlockEntity;

/**
 * 队列执行器：把 {@link QueuePlanner} 每轮算出的那<b>一个</b> {@link QueueAction} 变成副作用。
 *
 * <h2>为什么它必须是独立的一层</h2>
 * <p>{@link QueuePlanner} 是纯函数（不扣料、不下单、不写 NBT），它只回答「这一轮该做什么」。
 * 本类接着回答「那就去做」。把两者分开的三个理由与 {@link QueueAction} 类注释同源：
 * 判定能进零 MC 的测试源集、每轮副作用只有一处、失败路径可以被单独审计。</p>
 *
 * <h2>本阶段的真实能力边界（写在这里，避免被误读成「已完整」）</h2>
 * <table border="1">
 *   <caption>五种动作的当前处置</caption>
 *   <tr><th>动作</th><th>当前行为</th><th>是否真有效果</th></tr>
 *   <tr><td>{@link QueueAction.Execute}</td><td>调 {@code tryUpgrade}，走完整购买事务</td><td>✅ 真扣料、真写等级</td></tr>
 *   <tr><td>{@link QueueAction.Remove}</td><td>逐项出队</td><td>✅ 真出队</td></tr>
 *   <tr><td>{@link QueueAction.Craft}</td><td><b>只记日志，不提交</b></td><td>❌ 占位</td></tr>
 *   <tr><td>{@link QueueAction.Wait}</td><td>什么都不做</td><td>—</td></tr>
 *   <tr><td>{@link QueueAction.Paused}</td><td>什么都不做</td><td>—</td></tr>
 * </table>
 *
 * <h2>{@code Craft} 为什么必须只记日志（而不是「顺手打开」）</h2>
 * <p>真实向 AE2 提交合成单需要先满足四件事：持久化产物缓冲区已就绪、容量校验、
 * 部分插入的处理、以及离线 / 区块卸载 / 重启三类恢复路径的验证。{@code CraftTicketRegistry}
 * 里那道 {@code SUBMIT_GATE_OPEN = false} 就是这条边界。本类<b>不绕过它</b>，
 * 也不假装提交成功。</p>
 *
 * <p><b>但它绝不能被当成「已提交」</b>（用户裁决原话）：所以这里既不写
 * {@code CraftTicket}、也不改队列项状态、更不把项标成完成。那一项继续是
 * {@link QueueStatus#BLOCKED_MATERIALS} —— 缺口还在，只是没人去补。
 * 于是下一轮 planner 会再算一次同样的缺口并再产出一次 {@code Craft}。
 * 这会每 20 tick 刷一行 debug 日志，是<b>刻意的</b>：它让「门禁关着」这件事
 * 在日志里持续可见，而不是安静地什么都不发生。</p>
 *
 * <h2>为什么执行器不自己判断「该不该执行」</h2>
 * <p>所有判定（前置、材料、所有者、形态、并发槽）都已在 {@link QueuePlanner} 里做完。
 * 执行器若再判一遍，就出现了两份真相，而它们迟早不一致 —— 不一致的表现是
 * 「判定说能买、执行说不能」，玩家只看到点了没反应。</p>
 *
 * <p>唯一允许的例外是 {@code tryUpgrade} 自己那道闸门（{@code UpgradePurchaseGate}）：
 * 那是<b>权威</b>判定，且它是幂等的、纯的，重复问一次不产生副作用。
 * 执行器把它的失败如实转成日志，不重试、不修改队列。</p>
 *
 * <h2>线程模型</h2>
 * <p>只在服务端主线程调用（核心 tick）。{@code tryUpgrade} 内部会改等级表并
 * {@code markForUpdate()}，那些都不是线程安全的。</p>
 */
public final class QueueExecutor {

    /** 一次执行的结果（供调用方决定是否需要标脏 / 记日志）。 */
    public enum Result {
        /** 什么都没做（Wait / Paused / 空的 Remove）。 */
        NO_OP,
        /** 真的完成了某个副作用（购买了 / 出队了）。 */
        APPLIED,
        /**
         * 有动作但没能生效（材料在判定与执行之间被拿走、闸门拒绝、节点被删）。
         *
         * <p><b>不是错误</b>：它表示「这一轮世界变了」，下一轮 planner 会重新求值。
         * 调用方不该重试、不该改队列。</p>
         */
        SKIPPED
    }

    private QueueExecutor() {
        // 纯静态工具类。执行器没有跨轮状态 —— 它需要的一切都在入参与核心上，
        // 这与 planner「不维护冻结集合」是同一条设计原则的两半。
    }

    /**
     * 执行一个动作。
     *
     * @param core   核心（非 {@code null}）
     * @param action 本轮动作（非 {@code null}）
     * @param payer  支付主体；{@code null} = 所有者不在线
     * @return 执行结果
     */
    public static Result apply(PowerCoreBlockEntity core, QueueAction action, @Nullable Player payer) {
        if (core == null || action == null) {
            return Result.NO_OP;
        }
        // sealed + 穷尽 switch：将来新增一种动作时这里会编译失败，
        // 而不是在某个 default 分支里被静默当成「什么都不做」。
        // 一个「本该扣料的新动作被执行成等待」的 bug 会悄无声息地卡住整个队列。
        return switch (action) {
            case QueueAction.Execute execute -> execute(core, execute, payer);
            case QueueAction.Craft craft -> craft(core, craft);
            case QueueAction.Remove remove -> remove(core, remove);
            case QueueAction.Wait ignored -> Result.NO_OP;
            case QueueAction.Paused ignored -> Result.NO_OP;
        };
    }

    // =====================================================================================
    // Execute
    // =====================================================================================

    /**
     * 购买这一项。
     *
     * <p>委托 {@code PowerCoreBlockEntity#tryUpgrade(id, player, LEVEL_UNSPECIFIED)} ——
     * 它已经在一个事务里做完了「闸门 → 支付 → 写等级 → 同步」，且<b>失败路径上一格材料都不扣</b>。</p>
     *
     * <p><b>用 {@code LEVEL_UNSPECIFIED} 重载</b>：幂等闸门比的是「客户端以为的等级」，
     * 而这里是服务端自己的调度循环，没有客户端快照可言。给一个假等级会让
     * 「核心其实已是 1 级」这类合法请求被闸门误拒（见那个重载的注释）。
     * 这条不构成安全漏洞：网络路径在 handler 第一步就拒绝不带等级的请求，
     * 客户端无法利用它。</p>
     *
     * <p><b>{@code payer == null} 时直接 SKIPPED</b>：planner 的 {@code canAffordNow}
     * 在没人付钱时恒为 false，所以这一支理论上不可达。但执行器不该依赖
     * 「上游一定正确」—— 一个空主体传进 {@code tryUpgrade} 会被它判 false 并静默返回，
     * 那样连日志都没有。这里显式记一行，让「所有者离线却试图执行」变成可见的事实。</p>
     */
    private static Result execute(PowerCoreBlockEntity core, QueueAction.Execute action,
                                  @Nullable Player payer) {
        String nodeId = action.nodeId();
        if (nodeId == null || nodeId.isBlank()) {
            return Result.SKIPPED;
        }
        if (payer == null) {
            VoidCore.LOGGER.debug("[voidcore] 队列：跳过购买 {} —— 所有者不在线", nodeId);
            return Result.SKIPPED;
        }
        boolean ok = core.tryUpgrade(nodeId, payer,
                dev.voidcore.upgrade.UpgradePurchaseGate.LEVEL_UNSPECIFIED);
        if (ok) {
            // tryUpgrade 内部已 setChanged + markForUpdate，这里不重复。
            VoidCore.LOGGER.info("[voidcore] 队列：自动购买完成 {}", nodeId);
            return Result.APPLIED;
        }
        // 失败原因玩家侧已经由 tryUpgrade 用聊天栏消息说明了（它不静默失败）。
        // 这里只补一条服务端日志 —— 调度器的决定与最终结果不一致，值得留痕。
        VoidCore.LOGGER.debug("[voidcore] 队列：购买 {} 未生效（判定与执行之间世界变了？）", nodeId);
        return Result.SKIPPED;
    }

    // =====================================================================================
    // Craft（占位）
    // =====================================================================================

    /**
     * 合成动作的<b>占位</b>处理：只记日志，不提交真实请求。
     *
     * <p><b>不做任何事的三条硬理由</b>（每条都对应一个会丢材料/丢物的坑）：</p>
     * <ol>
     *   <li>没有持久化产物缓冲区就提交，AE2 的 {@code CraftingCpuLogic#pushItems}
     *       会忽略 {@code insertCraftedItems} 的未插入量并照样 {@code finishJob(true)} ——
     *       产物直接丢；</li>
     *   <li>不校验容量，任务跑到最后才发现装不下，那时已经晚了；</li>
     *   <li>{@code CraftTicketRegistry.SUBMIT_GATE_OPEN} 是写死的 {@code false}，
     *       绕过它等于推翻一条经过评审的门禁。</li>
     * </ol>
     *
     * <p><b>哪些事绝对不能做</b>（用户裁决明确要求）：
     * 不标记「已提交」、不写 {@code CraftTicket}、不改队列项状态、
     * 不把项移出队列。这一项必须继续显示「缺材料」，否则玩家会以为材料在路上了。</p>
     *
     * <p>日志用 debug 级别：它会每 20 tick 重复一次（因为缺口没变），
     * 用 info 会把日志淹掉。但它<b>不是</b>沉默 —— 排查「为什么不动」时打开 debug 就能看到。</p>
     */
    private static Result craft(PowerCoreBlockEntity core, QueueAction.Craft action) {
        ItemRequirement gap = action.gap();
        VoidCore.LOGGER.debug(
                "[voidcore] 队列：节点 {} 缺 {}，但真实合成提交未开放"
                        + "（SUBMIT_GATE_OPEN=false，产物接收与恢复验证尚未通过）。"
                        + "该项保持「缺材料」状态，等材料自行到齐后一次付清。",
                action.nodeId(), gap == null ? "<null>" : gap.describe());
        return Result.NO_OP;
    }

    // =====================================================================================
    // Remove
    // =====================================================================================

    /**
     * 把已购买的项移出队列。
     *
     * <p>逐项调用 {@code UpgradeQueue#remove}（<b>不是</b> {@code removeByPlayer}）：
     * 后者会把 id 记进「玩家拒绝名单」，那会让自动研究再也不加它 ——
     * 而这里明明是「已经买到了」，不是「玩家不要」。</p>
     *
     * <p>单项删不掉（正在取消中 / 已被别处删掉）不算失败：{@code remove} 的返回值
     * 在这里只用来决定是否需要标脏。一个正在取消的项本来就该留在原地等回调。</p>
     */
    private static Result remove(PowerCoreBlockEntity core, QueueAction.Remove action) {
        List<String> nodeIds = action.nodeIds();
        if (nodeIds == null || nodeIds.isEmpty()) {
            return Result.NO_OP;
        }
        boolean changed = false;
        for (String nodeId : nodeIds) {
            if (core.upgradeQueueForDiagnostics().remove(nodeId)) {
                changed = true;
            }
        }
        if (changed) {
            // 队列存在 BE 里，改动必须落盘（否则重启后已买的项会回来）。
            core.markQueueChanged();
            VoidCore.LOGGER.debug("[voidcore] 队列：已购项出队 {}", nodeIds);
            return Result.APPLIED;
        }
        return Result.SKIPPED;
    }
}
