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
 * <h2>五种动作的当前处置</h2>
 * <table border="1">
 *   <caption>五种动作的当前处置</caption>
 *   <tr><th>动作</th><th>当前行为</th><th>是否真有效果</th></tr>
 *   <tr><td>{@link QueueAction.Execute}</td><td>调 {@code tryUpgrade}，走完整购买事务</td><td>✅ 真扣料、真写等级</td></tr>
 *   <tr><td>{@link QueueAction.Remove}</td><td>逐项出队</td><td>✅ 真出队</td></tr>
 *   <tr><td>{@link QueueAction.Craft}</td><td><b>发起一次真实 AE2 合成</b>（异步计算 → 复核 → 提交）</td><td>✅ 真下单</td></tr>
 *   <tr><td>{@link QueueAction.Wait}</td><td>什么都不做</td><td>—</td></tr>
 *   <tr><td>{@link QueueAction.Paused}</td><td>什么都不做</td><td>—</td></tr>
 * </table>
 *
 * <h2>{@code Craft} 是两段式的（阶段 3）</h2>
 * <p>本类只做<b>第一段</b>：把缺口交给 {@code CoreCraftingRequester#requestCraft}，
 * 也就是「发起一次后台配方计算」。计算完成后由 requester 在 tick 里自己复核并提交 ——
 * 那一步<b>不经过本类</b>，因为它发生在若干 tick 之后，而执行器的契约是
 * 「这一轮做一个动作就返回」。</p>
 * <p>所以本方法返回 {@code APPLIED} 时，含义是「已成功发起」，而<b>不是</b>
 * 「AE2 已收下这一单」。这两件事之间隔着一次异步计算与十几次复核条件 ——
 * 把它们混成一个返回值，会让日志里出现「已提交」而 AE2 那边什么都没有。</p>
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
    // Craft
    // =====================================================================================

    /**
     * 为缺口发起一次真实 AE2 合成（阶段 3）。
     *
     * <h2>本方法只做「发起」</h2>
     * <p>{@code beginCraftingCalculation} 会立刻返回一个 Future，真正的配方树模拟
     * 在 AE2 的后台线程池里跑。所以这里的返回值只表示「已成功发起」——
     * <b>AE2 那边此刻还没有任何单</b>，队列项也仍是 {@link QueueStatus#BLOCKED_MATERIALS}。</p>
     *
     * <p>这样的返回值语义是刻意的：把「已发起」说成「已提交」会让日志与玩家的
     * 心智模型都错位 —— 而计算完成之后还有十几条复核（队列项还在不在、
     * 所有者换没换、缺口变没变、缓冲区装不装得下…），任意一条不成立都会让这次
     * 发起白费。{@code CoreCraftingRequester} 负责那一段，并在复核全部通过后
     * 才 {@code submitJob}。</p>
     *
     * <h2>它<b>绝不</b>做的事</h2>
     * <ul>
     *   <li>不改队列项状态（仍然「缺材料」，因为材料真的还没到手）；</li>
     *   <li>不把项移出队列；</li>
     *   <li>不扣料（扣料是 AE2 在 {@code submitJob} 成功后自己做的）。</li>
     * </ul>
     *
     * <h2>四种结果的日志分级</h2>
     * <ul>
     *   <li>{@link SubmitOutcome.Started} → debug（每单一行就够，成功路径不需要噪音）；</li>
     *   <li>{@link SubmitOutcome.Deferred} → debug（退避/已有任务，属于正常等待）；</li>
     *   <li>{@link SubmitOutcome.Rejected} → 不可自愈的用 info，可自愈的用 debug；</li>
     *   <li>{@link SubmitOutcome.Failed} → info（AE2 明确拒绝，玩家可能想知道）。</li>
     * </ul>
     */
    private static Result craft(PowerCoreBlockEntity core, QueueAction.Craft action) {
        ItemRequirement gap = action.gap();
        String nodeId = action.nodeId();
        if (gap == null || nodeId == null || nodeId.isBlank()) {
            return Result.SKIPPED;
        }

        // 取出这个队列项的当前 sequence：复核时要靠它识破「删了又重新入队」。
        long sequence = -1L;
        for (var entry : core.upgradeQueueForDiagnostics().entries()) {
            if (entry.nodeId().equals(nodeId)) {
                sequence = entry.sequence();
                break;
            }
        }
        if (sequence < 0L) {
            // planner 刚算完这一项，队列里却没有它了 —— 说明同一 tick 里有别处删了它。
            // 什么都不做：下一轮 planner 会看到一个更短的队列。
            VoidCore.LOGGER.debug("[voidcore] 队列：合成请求的节点 {} 已不在队列里，跳过", nodeId);
            return Result.SKIPPED;
        }

        long now = core.getLevel() == null ? 0L : core.getLevel().getGameTime();
        var request = new dev.voidcore.upgrade.queue.craft.CoreCraftingRequester.CraftRequest(
                nodeId, sequence, gap.itemId(), gap.amount(),
                core.currentOwnerIdOrNullPublic(), now);

        var outcome = core.craftingRequesterForQueue().requestCraft(request);
        return switch (outcome) {
            case dev.voidcore.upgrade.queue.craft.CoreCraftingRequester.SubmitOutcome.Started started -> {
                VoidCore.LOGGER.debug("[voidcore] 队列：已发起合成计算 {}", started.attempt().describe());
                // 发起成功不代表队列变了，但「有件事在推进」是状态变化 ——
                // 让 BE 标脏，面板与命令能立刻看到 pending。
                yield Result.APPLIED;
            }
            case dev.voidcore.upgrade.queue.craft.CoreCraftingRequester.SubmitOutcome.Deferred d -> {
                VoidCore.LOGGER.debug("[voidcore] 队列：暂不下单（{}）", d.why());
                yield Result.NO_OP;
            }
            case dev.voidcore.upgrade.queue.craft.CoreCraftingRequester.SubmitOutcome.Rejected r -> {
                if (r.reason().retryable()) {
                    VoidCore.LOGGER.debug(
                            "[voidcore] 队列：合成请求被拒（{}），可自愈，等下一轮：{}",
                            r.reason(), r.detail());
                } else {
                    // 不可自愈的拒绝（队列项被删 / 换主人 / 缓冲区非空…）值得留痕：
                    // 它说明「这条意图此刻不成立」，而玩家可能会去查为什么不动。
                    VoidCore.LOGGER.info(
                            "[voidcore] 队列：合成请求作废（{}）：{}", r.reason(), r.detail());
                }
                yield Result.SKIPPED;
            }
            case dev.voidcore.upgrade.queue.craft.CoreCraftingRequester.SubmitOutcome.Failed f -> {
                VoidCore.LOGGER.info(
                        "[voidcore] 队列：AE2 拒绝为 {} 合成 {}（{} {}），已记退避",
                        nodeId, gap.describe(), f.code(), f.detail());
                yield Result.SKIPPED;
            }
        };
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
