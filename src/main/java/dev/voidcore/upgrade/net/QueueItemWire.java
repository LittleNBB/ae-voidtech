package dev.voidcore.upgrade.net;

import java.util.ArrayList;
import java.util.List;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * 队列项在<b>网络线格式</b>下的形状。
 *
 * <h2>它不是 {@code QueueEntry}，也不是 {@code QueuePlanner.EntryOutcome}</h2>
 * <p>两者的职责都不同：</p>
 * <ul>
 *   <li>{@code QueueEntry} 是「玩家想要什么」（持久化用，字段最小）；</li>
 *   <li>{@code EntryOutcome} 是「内核算出的结论」（含 {@code QueueBlockReason} 这类
 *       带嵌套 record 的结构，用 {@code sealed} 表达，做 codec 会绑死网络协议）；</li>
 *   <li>本类是「<b>客户端画一行需要的东西</b>」—— 一个扁平的、已本地化好的快照。</li>
 * </ul>
 * <p>混用会让网络协议与内核模型绑死：以后改 {@code EntryOutcome} 的字段就要同步改
 * 协议版本。本类是<b>独立类型</b>，将来内核怎么改都不必然影响它。</p>
 *
 * <h2>客户端<b>不推导</b>任何东西（用户裁决）</h2>
 * <p>状态、缺口、原因文案、探测进度<b>全部由服务端算好</b>放进这里。
 * 客户端只负责画。这条约束的实际意义：</p>
 * <ul>
 *   <li>若让客户端自己判断「材料够不够」，它需要一份库存快照 —— 而那份快照
 *       必然比服务端的旧，于是面板会显示「够」而实际买不了；</li>
 *   <li>{@code blockReasonText} 是一句<b>服务端生成的</b>人类可读文案，
 *       客户端不再拿 {@code QueueBlockReason} 去查表 ——
 *       否则两边的文案迟早不一致，而玩家报障时会引用他看到的那个版本。</li>
 * </ul>
 *
 * @param nodeId          节点 id（完整写法，供客户端查显示的节点名）
 * @param sequence        排序键（客户端<b>不显示它</b>，只用来保证顺序稳定；
 *                        界面上显示的是连续的行号，见 {@code QueuePanel}）
 * @param status          {@code QueueStatus} 的名字（客户端不枚举它，只按字符串查色）
 * @param gaps            缺口清单（最多 {@link #MAX_GAPS} 项）
 * @param gapOverflow     还有多少缺口没被列出来（0 = 全列了）
 * @param reasonText      一句人类可读的阻塞原因；无阻塞时为空串
 * @param probesDone      仅 {@code UNKNOWN} 活动单有意义（判定进度）
 * @param probesRequired  同上
 * @param inFlight        是否占着活动槽 —— 决定「删除」按钮是否显示为「取消中」
 */
public record QueueItemWire(
        String nodeId,
        long sequence,
        String status,
        List<GapWire> gaps,
        int gapOverflow,
        String reasonText,
        int probesDone,
        int probesRequired,
        boolean inFlight) {

    /** 单个缺口：物品 id + 数量。 */
    public record GapWire(String itemId, long amount) {

        /** 编解码：{@code UTF itemId + VarLong amount}。 */
        public static final StreamCodec<ByteBuf, GapWire> STREAM_CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.STRING_UTF8, GapWire::itemId,
                        ByteBufCodecs.VAR_LONG, GapWire::amount,
                        GapWire::new);

        public GapWire {
            itemId = itemId == null ? "" : itemId;
        }
    }

    /**
     * 单行最多显示几个缺口。
     *
     * <p>一个节点可能缺 10 种材料，全列会把队列面板撑爆、把「本轮动作」挤出视野。
     * 超出部分用 {@link #gapOverflow} 表示成「等 N 项」，与
     * {@code /voidcore queue inspect} 的口径一致（那里也是 3 项）。</p>
     */
    public static final int MAX_GAPS = 3;

    public static final StreamCodec<ByteBuf, QueueItemWire> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public QueueItemWire decode(ByteBuf buf) {
                    // 手写而不是 composite：StreamCodec.composite 最多 6 组字段，
                    // 而本 record 有 9 个。硬拆成嵌套 composite 会让「读写顺序」这件事
                    // 藏在两层，而顺序一旦不一致就是「服务端算对了、客户端显示别的」——
                    // 那种 bug 只在真实联机时暴露（M2-045 就是这么炸过一次）。
                    // 手写让 encode 与 decode 两段逐行对照，一眼可审。
                    String nodeId = ByteBufCodecs.STRING_UTF8.decode(buf);
                    long sequence = ByteBufCodecs.VAR_LONG.decode(buf);
                    String status = ByteBufCodecs.STRING_UTF8.decode(buf);
                    int gapCount = ByteBufCodecs.VAR_INT.decode(buf);
                    List<GapWire> gaps = new ArrayList<>(Math.max(0, gapCount));
                    for (int i = 0; i < gapCount; i++) {
                        gaps.add(GapWire.STREAM_CODEC.decode(buf));
                    }
                    int gapOverflow = ByteBufCodecs.VAR_INT.decode(buf);
                    String reasonText = ByteBufCodecs.STRING_UTF8.decode(buf);
                    int probesDone = ByteBufCodecs.VAR_INT.decode(buf);
                    int probesRequired = ByteBufCodecs.VAR_INT.decode(buf);
                    boolean inFlight = ByteBufCodecs.BOOL.decode(buf);
                    return new QueueItemWire(nodeId, sequence, status, gaps, gapOverflow,
                            reasonText, probesDone, probesRequired, inFlight);
                }

                @Override
                public void encode(ByteBuf buf, QueueItemWire value) {
                    // ⚠ 必须与 decode 逐字节同序
                    ByteBufCodecs.STRING_UTF8.encode(buf, value.nodeId());
                    ByteBufCodecs.VAR_LONG.encode(buf, value.sequence());
                    ByteBufCodecs.STRING_UTF8.encode(buf, value.status());
                    ByteBufCodecs.VAR_INT.encode(buf, value.gaps().size());
                    for (GapWire gap : value.gaps()) {
                        GapWire.STREAM_CODEC.encode(buf, gap);
                    }
                    ByteBufCodecs.VAR_INT.encode(buf, value.gapOverflow());
                    ByteBufCodecs.STRING_UTF8.encode(buf, value.reasonText());
                    ByteBufCodecs.VAR_INT.encode(buf, value.probesDone());
                    ByteBufCodecs.VAR_INT.encode(buf, value.probesRequired());
                    ByteBufCodecs.BOOL.encode(buf, value.inFlight());
                }
            };

    /**
     * 规范化：拒绝 {@code null}，并<b>强制截断缺口列表</b>。
     *
     * <p>截断放在这里而不是交给调用方：这是一个「网络包不该被打爆」的硬约束，
     * 任何一处忘了它都会让某个节点缺 40 种材料时把包撑大。</p>
     */
    public QueueItemWire {
        nodeId = nodeId == null ? "" : nodeId;
        status = status == null ? "" : status;
        reasonText = reasonText == null ? "" : reasonText;
        List<GapWire> safe = new ArrayList<>();
        int overflow = 0;
        if (gaps != null) {
            int kept = 0;
            for (GapWire gap : gaps) {
                if (gap == null) {
                    continue;
                }
                if (kept < MAX_GAPS) {
                    safe.add(gap);
                    kept++;
                } else {
                    overflow++;
                }
            }
        }
        gaps = List.copyOf(safe);
        // 调用方若已显式给出 overflow，与截断结果相加：
        // 两者都只是「还有多少没显示」，合起来才是真实总数。
        // （紧凑构造器里参数名就是字段名，直接引用参数即可。）
        gapOverflow = Math.max(gapOverflow, 0) + overflow;
    }
}
