package dev.voidcore.upgrade.queue.craft;

import java.util.Objects;

/**
 * {@code /voidcore queue retry-recovery} 的结果。
 *
 * <h2>为什么必须区分四种结果（而不是一个「成功/失败」）</h2>
 * <p>这条命令的真实能力很窄（见 {@code CoreCraftingRequester#retryRecovery} 的说明）：
 * 它只能<b>观察内存里已有的 link 对象</b>，既不能重建缺失的 link，也不能重挂。
 * 所以「什么都没做成」有很多种性质完全不同的原因，把它们统一显示成「恢复失败」
 * 会让玩家得到一个错误的心智模型 —— 他会以为「试过了，救不回来」，
 * 而实际上其中一种情况（{@link Probed#noLinkData}）是<b>根本没有数据可试</b>。</p>
 *
 * <p>这正是裁决里明确要求的：「返回结果应明确区分『没有恢复数据』和『探测后仍然未知』。
 * 不能统一显示成『恢复失败』。」</p>
 *
 * <h2>2026-12-02 裁决后的语义收缩：本命令是<b>纯观测</b>，不改任何状态</h2>
 * <p>裁决原文：「retry 可以报告观察到的状态。不得伪造终局回调。不得提前释放活动槽。
 * 不得移除仍可能需要接收回调的 link。原有权威回调路径继续负责终局清理。」
 * 以及：「如果一次探测发现 {@code isDone()} 为 true，我不批准它仅凭这个采样结果就执行
 * {@code retire + links.remove}。除非准确版本 AE2 源码能证明 {@code isDone()} 的时机
 * 已经晚于所有必须保留的交付和收尾操作。」</p>
 *
 * <p>因此计数被改名为 {@link Probed#observedTerminal}：它是「<b>观察到的</b>终局」，
 * 不是「<b>已应用</b>的终局」。观察到不等于推进 —— 推进只由 AE2 的权威
 * {@code jobStateChange} 回调做。原来那个 {@code becameTerminal} 名字本身就在
 * 暗示「我把它推进了」，是一个与实现不符的承诺。</p>
 *
 * <p><b>零 MC 依赖</b>：可进 {@code test} 源集，探测逻辑的判定分支能被穷举测试。</p>
 */
public sealed interface RetryResult permits
        RetryResult.NotReady, RetryResult.NothingToDo, RetryResult.Probed {

    /**
     * 前提不满足：网格不可用 / 节点未就绪。
     *
     * <p>此时<b>什么都没做</b> —— 不探测、不改状态、不释放活动槽。
     * 这是 fail-closed 的落点：证明不了能安全探测，就什么都不碰。</p>
     *
     * @param reason 人类可读原因（中文，直接进命令输出）
     */
    record NotReady(String reason) implements RetryResult {
        public NotReady {
            Objects.requireNonNull(reason, "reason 不能为空");
        }
    }

    /** 没有任何可观测的合成单（无单 / 全部已是孤儿），没有可探测的对象。 */
    record NothingToDo() implements RetryResult {
    }

    /**
     * 观测完成。
     *
     * <p>三个计数<b>刻意分开</b>，因为它们对玩家意味着三件不同的事：</p>
     * <ul>
     *   <li>{@link #observedTerminal}：link 报告它已经结束/取消 —— 但<b>只是观察</b>，
     *       我方状态与活动槽都没动，等 AE2 权威回调来落实；</li>
     *   <li>{@link #stillUnknown}：有 link、看过一次、但仍无结论 —— 继续等或走诊断；</li>
     *   <li>{@link #noLinkData}：<b>没有 link 数据</b>，无从探测 —— 这类单只能等重启后
     *       从 NBT 重新恢复；把它和「探测过但未知」混为一谈会掩盖真实的缺数据状态。</li>
     * </ul>
     *
     * <h2>不变式（构造时强制）</h2>
     * <p>{@code total == observedTerminal + stillUnknown + noLinkData}。
     * 依赖调用点纪律是不可靠的：未来任何新增的探测分支只要忘记某个计数器，
     * 命令显示的统计就会自相矛盾（例如「共 3 条，其中 1 + 1 + 0」），
     * 而玩家会据此判断「还有一单不知道去哪了」。
     * 在构造器里拒绝，这个矛盾就永远不会离开工厂。</p>
     *
     * @param total            参与观测的活动单总数
     * @param observedTerminal link 报告已终局的条数（<b>仅观察，未推进状态</b>）
     * @param stillUnknown     有 link 但仍无结论的条数
     * @param noLinkData       没有 link 对象、无法探测的条数
     */
    record Probed(int total, int observedTerminal, int stillUnknown, int noLinkData)
            implements RetryResult {

        public Probed {
            if (total < 0 || observedTerminal < 0 || stillUnknown < 0 || noLinkData < 0) {
                throw new IllegalArgumentException(
                        "计数不能为负：total=" + total + ", observedTerminal=" + observedTerminal
                                + ", stillUnknown=" + stillUnknown + ", noLinkData=" + noLinkData);
            }
            int sum = observedTerminal + stillUnknown + noLinkData;
            if (sum != total) {
                // 用 Math.addExact 的语义容易漏溢出，这里的量级（单核心的活动单数）
                // 远小于 int 上限，直接比较即可；溢出在负数检查里已先被挡住。
                throw new IllegalArgumentException(
                        "三个分类之和必须等于总数，否则命令输出的统计自相矛盾："
                                + "total=" + total + "，但 observedTerminal(" + observedTerminal
                                + ") + stillUnknown(" + stillUnknown + ") + noLinkData("
                                + noLinkData + ") = " + sum);
            }
        }

        /**
         * 是否至少观察到一条终局。
         *
         * <p><b>它不代表「有进展」。</b>观察到的终局不会被本命令应用 ——
         * 活动槽要等 AE2 的权威回调才会释放。所以这里刻意不叫
         * {@code madeProgress()}：那个名字会让调用方以为队列真的推进了。</p>
         */
        public boolean observedAnyTerminal() {
            return observedTerminal > 0;
        }
    }
}
