package dev.voidcore.upgrade.queue.craft;

import java.util.Objects;
import java.util.UUID;

/**
 * 一张已提交的合成单在本项目侧的**身份 + 状态 + 账目**记录。
 *
 * <h2>为什么不直接用 ICraftingLink 当身份</h2>
 * <p>因为 {@code ICraftingLink} 是 AE2 的对象，它<b>不能进 test 源集</b>（下面会解释），
 * 而且它携带着一个可变的 nexus 关联，不适合当值对象在各层之间传递。
 * 本 record 只保留调度真正需要的东西：</p>
 * <ul>
 *   <li>{@link #craftId()}：AE2 的 {@code getCraftingID()}。<b>这是唯一的稳定身份</b>，
 *       它在重启后依然有效（UUID 在提交时随机生成并写进 link 的 NBT）。</li>
 *   <li>{@link #nodeId()}：这一单是为队列里哪一项下的。<b>AE2 侧完全没有这个概念</b> ——
 *       link 里除了 craftId 不携带任何「谁要的」信息（已核验 {@code ICraftingLink} 的
 *       全部方法）。所以必须由我们自己落盘这张 sidecar。</li>
 *   <li>{@link #itemId()} / {@link #amount()}：这一单在造什么、造多少。
 *       用于诊断与「缺料清单」的展示，也用于恢复后判断是否还值得等。</li>
 *   <li>{@link #state()}：见 {@link CraftTicketState}。</li>
 *   <li>{@link #cancelRequested()}：与 {@code state == CANCEL_REQUESTED} 冗余？
 *       <b>不冗余</b>：状态可能因为恢复被重置成 {@link CraftTicketState#UNKNOWN}，
 *       而「玩家已经点过取消」这件事不能因为一次状态重算就丢掉 —— 丢了就等于
 *       让玩家点了一次完全没生效的按钮。</li>
 * </ul>
 * <h2>为什么这个包必须零 AE2 依赖</h2>
 * <p>项目硬约束：{@code test} 源集零 Minecraft 依赖（{@code gradle.properties} 与
 * {@code build.gradle} 双重注明，踩过两次坑）。{@code ICraftingLink} 引用了
 * {@code net.minecraft.nbt.CompoundTag}，把它带进本包会让整条测试链失效。
 * 所以本包只做纯逻辑，AE2 类型的转换在 {@code CoreCraftingRequester} 里发生。</p>
 *
 * <h2>线程模型</h2>
 * <p>不可变 record。状态推进靠「造一个新的」而不是 set 字段 —— 这与项目里
 * {@code ActiveCraft}、{@code QueueEntry} 等值的处理方式一致，也让
 * 「谁在什么时候改了状态」变成一次显式的赋值而不是隐蔽的副作用。</p>
 *
 * @param craftId          AE2 的 craftId（{@code getCraftingID()}），全局唯一且跨重启稳定
 * @param nodeId           这张单为队列里哪一项而下（AE2 不记这个，必须我们记）
 * @param itemId           正在合成的物品 id（诊断用）
 * @param amount           请求合成的数量
 * @param state            当前生命周期状态
 * @param cancelRequested  玩家是否已点过取消（与 state 分开存，理由见类注释）
 */
public record CraftTicket(
        UUID craftId,
        String nodeId,
        String itemId,
        long amount,
        CraftTicketState state,
        boolean cancelRequested) {

    public CraftTicket {
        Objects.requireNonNull(craftId, "craftId 不能为空：它是这张单唯一的稳定身份");
        if (nodeId == null || nodeId.isBlank()) {
            throw new IllegalArgumentException("nodeId 不能为空：否则这一单完成时不知道要推进哪一项");
        }
        if (itemId == null || itemId.isBlank()) {
            throw new IllegalArgumentException("itemId 不能为空");
        }
        if (amount <= 0) {
            throw new IllegalArgumentException("amount 必须 > 0，实际 " + amount);
        }
        Objects.requireNonNull(state, "state 不能为空：不确定时用 CraftTicketState.UNKNOWN");
    }

    /** 新提交的一张单：状态是 SUBMITTED，未请求取消。 */
    public static CraftTicket submitted(UUID craftId, String nodeId, String itemId, long amount) {
        return new CraftTicket(craftId, nodeId, itemId, amount, CraftTicketState.SUBMITTED, false);
    }

    /**
     * 换一个状态，其余字段原样带过去。
     *
     * <p>刻意<b>不</b>提供 {@code withCancelRequested(boolean)} 之外的便捷方法：
     * 状态转换在 {@link CraftTicketRegistry} 里集中处理，散落在调用点会让
     * 「取消中」与 {@code cancelRequested} 这两份信息迟早不一致。</p>
     */
    public CraftTicket withState(CraftTicketState newState) {
        if (newState == state) {
            return this;
        }
        return new CraftTicket(craftId, nodeId, itemId, amount, newState, cancelRequested);
    }

    /** 标记「玩家已请求取消」，状态同时推进到 CANCEL_REQUESTED。 */
    public CraftTicket requestCancel() {
        if (cancelRequested && state == CraftTicketState.CANCEL_REQUESTED) {
            return this;
        }
        return new CraftTicket(craftId, nodeId, itemId, amount,
                CraftTicketState.CANCEL_REQUESTED, true);
    }

    /**
     * 这一单是否仍占用活动槽。
     *
     * <p><b>终局即让出槽位</b>：一旦 AE2 给出权威结论（{@link CraftTicketState#DONE} /
     * {@link CraftTicketState#CANCELED}），活动槽就必须让出来 —— 否则会出现
     * 「{@code activeTicket()} 返回一张已经是 DONE 的单」这种情况，
     * 而调用方很容易假设「{@code activeTicket() != null} 就意味着还在跑」。
     * 那个假设不成立的话，调度器会把已经结束的任务继续当成在飞的，
     * 于是永远不提交下一单 —— 这比「提前让槽」危险得多。</p>
     *
     * <p><b>不变量：终局 &gt; cancelRequested。</b>
     * 一张点过取消的单在收到 DONE 之后，{@code cancelRequested} 仍为 {@code true}，
     * 但方法会先判终局并让槽 —— 历史取消请求不得覆盖已收到的终局结果。</p>
     *
     * <p>非终局时，{@code state.isActive()} 与 {@code cancelRequested} 任一为真即占槽。
     * 其中 {@link CraftTicketState#UNKNOWN} 与 {@link CraftTicketState#ORPHANED}
     * 都算活跃（前者「恢复后不能重复提交」，后者「孤儿必须人工处理」）。</p>
     */
    public boolean occupiesSlot() {
        if (state.isTerminal()) {
            return false;   // AE2 已给结论：无论如何都让槽
        }
        return state.isActive() || cancelRequested;
    }

    /** 送进 {@code QueueContext#activeCraft()} 的值。**不要**在别处另造一份翻译。 */
    public ActiveCraftView toActiveCraft() {
        return new ActiveCraftView(nodeId, itemId, amount, cancelRequested);
    }

    /**
     * 与 {@code dev.voidcore.upgrade.queue.ActiveCraft} 同形的最小值对象。
     *
     * <p>为什么不直接返回 {@code ActiveCraft}：那会让本包（{@code ...queue.craft}）
     * 反向依赖 {@code ...queue}，形成包间环；而这两个包同属可测试内核，
     * 环依赖在测试里会表现成「改一处要连带改两处 import」。转换由
     * {@code PowerCoreBlockEntity} 那一层做（它是 MC 层，反正两边都要认识）。</p>
     */
    public record ActiveCraftView(String nodeId, String itemId, long amount, boolean cancelRequested) {
    }

    /** 供日志/诊断。 */
    public String describe() {
        return craftId + " [" + nodeId + "] " + amount + "x " + itemId + " → " + state
                + (cancelRequested ? "（已请求取消）" : "");
    }
}
