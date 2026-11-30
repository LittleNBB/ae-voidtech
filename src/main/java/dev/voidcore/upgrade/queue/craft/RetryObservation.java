package dev.voidcore.upgrade.queue.craft;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;

/**
 * {@code /voidcore queue retry-recovery} 的<b>观测判定</b>——纯逻辑部分。
 *
 * <h2>为什么这一段要单独抽出来</h2>
 * <p>{@code CoreCraftingRequester#retryRecovery()} 的其余部分都碰 MC 类型
 * （{@code IGrid} / {@code IGridNode} / {@code ICraftingLink}），而本项目的
 * {@code test} 源集<b>没有 Minecraft 依赖</b>（{@code testRuntimeClasspath} 只有 JUnit）。
 * 于是那条命令最要紧的性质——<b>「观察到终局也不会改变任何状态」</b>——
 * 本来无法被任何自动测试守住。</p>
 *
 * <p>这与项目里 {@code TreeLayout}、{@code BitPacking}、{@code CraftPersistCodec}
 * 的做法一致：把能判定的部分抽到纯 JDK 层，MC 侧只剩机械适配。
 * 抽出之后，「观测不推进状态」不再是一句注释里的承诺，
 * 而是<b>结构上</b>成立的——本类<b>拿不到</b> {@link CraftTicketRegistry}，
 * 它没有能力改任何单。</p>
 *
 * <h2>类型参数说明</h2>
 * <p>本类刻意<b>不 import</b> {@code ICraftingLink}。调用方把 link 的两个布尔
 * 采样成 {@link LinkProbe} 再传进来，于是判定逻辑与 AE2 完全解耦。</p>
 *
 * <p><b>零 Minecraft 依赖</b>：可进 {@code test} 源集。</p>
 */
public final class RetryObservation {

    private RetryObservation() {
        // 纯静态工具类
    }

    /**
     * 对某一张单的 link 采样结果。
     *
     * <h2>为什么「没有 link 对象」必须是一个独立变体</h2>
     * <p>它和「有 link 但探测不到结论」是完全不同的处境：
     * 前者<b>没有数据可试</b>（只能等重启后从 NBT 恢复），
     * 后者是「看过一次，还不知道」。
     * 把它们混成一个 {@code false} 会让玩家失去唯一正确的下一步指引。</p>
     *
     * <p>用 sealed interface 而不是 {@code Boolean} 三元，
     * 是为了让调用方在 switch 里<b>被编译器强制</b>处理「缺失」这一支。</p>
     */
    public sealed interface LinkProbe permits LinkProbe.Absent, LinkProbe.Present {

        /** 内存里没有这条单的 link 对象。 */
        record Absent() implements LinkProbe {
        }

        /**
         * 有 link 对象，附上两个只读采样的结果。
         *
         * @param done     对应 {@code ICraftingLink#isDone()}
         * @param canceled 对应 {@code ICraftingLink#isCanceled()}
         */
        record Present(boolean done, boolean canceled) implements LinkProbe {
        }
    }

    /**
     * 对一批单做只读观测，产出 {@link RetryResult}。
     *
     * <h2>参与观测的集合</h2>
     * <p>= 占着活动槽 <b>且</b> 状态不是 {@link CraftTicketState#ORPHANED}。
     * 两者都满足才进循环，因此循环体内每张单<b>必然</b>恰好落进一个计数桶 ——
     * 这正是 {@link RetryResult.Probed} 那条「三分类之和 == total」不变式的前置条件。</p>
     *
     * <p><b>为什么不把 ORPHANED 放进来再跳过</b>：跳过它却不计数，
     * 会让 {@code total} 与三个分类描述<b>不同的集合</b>。
     * 那样即使断言全绿，报出来的数字也是错的。</p>
     *
     * <h2>本方法<b>绝不</b>做的事</h2>
     * <ul>
     *   <li>不改单的状态（拿不到 registry，结构上做不到）；</li>
     *   <li>不释放活动槽、不移除 link（同样做不到）；</li>
     *   <li>不把「观察到终局」当成「已终局」—— 它只计数，不推进。</li>
     * </ul>
     *
     * @param tickets 全部单（通常是 {@code registry.allTickets()}）
     * @param probes  craftId → 采样结果；返回 {@code null} 视同 {@link LinkProbe.Absent}
     * @return {@link RetryResult.NothingToDo}（没有可观测对象）或 {@link RetryResult.Probed}
     */
    public static RetryResult observe(List<CraftTicket> tickets,
                                      Function<UUID, LinkProbe> probes) {
        Objects.requireNonNull(tickets, "tickets 不能为空");
        Objects.requireNonNull(probes, "probes 不能为空");

        List<CraftTicket> observable = new ArrayList<>();
        for (CraftTicket t : tickets) {
            if (t.occupiesSlot() && t.state() != CraftTicketState.ORPHANED) {
                observable.add(t);
            }
        }
        if (observable.isEmpty()) {
            return new RetryResult.NothingToDo();
        }

        int observedTerminal = 0;
        int stillUnknown = 0;
        int noLinkData = 0;

        for (CraftTicket ticket : observable) {
            LinkProbe probe = probes.apply(ticket.craftId());
            if (probe == null || probe instanceof LinkProbe.Absent) {
                noLinkData++;
            } else if (probe instanceof LinkProbe.Present p) {
                if (p.done() || p.canceled()) {
                    observedTerminal++;
                } else {
                    stillUnknown++;
                }
            }
        }

        return new RetryResult.Probed(
                observable.size(), observedTerminal, stillUnknown, noLinkData);
    }
}
