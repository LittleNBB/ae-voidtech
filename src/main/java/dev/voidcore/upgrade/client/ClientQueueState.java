package dev.voidcore.upgrade.client;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import dev.voidcore.upgrade.net.QueueItemWire;

/**
 * 客户端保存的<b>队列视图</b>（服务端下发，只读）。
 *
 * <h2>为什么要独立于 {@code ClientTreeState}</h2>
 * <p>升级树的状态机是「只接受更大的 generation」—— 那是正确的：树定义变了才需要重建布局，
 * 旧代数重放应当被丢弃。但队列<b>不是</b>那样：</p>
 * <ul>
 *   <li>队列变化（玩家加入一项、材料到齐、合成进度推进）<b>不改变</b> {@code generation}；</li>
 *   <li>同一个 generation 会有<b>很多次</b>队列更新；</li>
 *   <li>若把队列塞进 {@code ClientTreeState.accept} 的判定里，
 *       第二次以后的队列更新会全部被当成「过期包」丢掉 ——
 *       表现是「队列面板只在 reload 后变一次，之后永远不动」。</li>
 * </ul>
 * <p>所以队列单独存、单独接受：<b>后到的覆盖先到的</b>，不比较版本。</p>
 *
 * <h2>线程</h2>
 * <p>网络处理器在主线程写、渲染在主线程读。用 {@link AtomicReference} 存不可变快照，
 * 是为了「万一某天有人在别的线程读」也不崩 —— 与 {@code ClientTreeState} 同一取向。</p>
 */
public final class ClientQueueState {

    /** 一次完整的队列视图（不可变）。 */
    public record Snapshot(List<QueueItemWire> items, String action,
                           String pauseReason, int limit, boolean autoResearchPaused) {
        public Snapshot {
            items = items == null ? List.of() : List.copyOf(items);
            action = action == null ? "" : action;
            pauseReason = pauseReason == null ? "" : pauseReason;
        }

        /** 空视图（还没收到过任何包）。 */
        public static Snapshot empty() {
            return new Snapshot(List.of(), "", "", 0, false);
        }

        /**
         * 兼容旧签名的便利构造（不含暂停标志）。
         *
         * <p>保留它是为了让「还没更新的调用点/测试」继续编译 —— 但<b>生产路径
         * 必须传暂停标志</b>，否则面板上「已暂停」永远不会显示。</p>
         */
        public Snapshot(List<QueueItemWire> items, String action, String pauseReason, int limit) {
            this(items, action, pauseReason, limit, false);
        }
    }

    private static final AtomicReference<Snapshot> CURRENT =
            new AtomicReference<>(Snapshot.empty());

    private ClientQueueState() {
    }

    /**
     * 接受一份新的队列视图（无条件覆盖）。
     *
     * <p><b>不比较版本</b>：见类注释 —— 队列更新与 generation 无关，
     * 后到的就是更新的。重复包会覆盖成同样的内容，代价只是一次赋值。</p>
     */
    public static void accept(Snapshot incoming) {
        if (incoming != null) {
            CURRENT.set(incoming);
        }
    }

    /** 当前视图（永不为 {@code null}）。 */
    public static Snapshot snapshot() {
        return CURRENT.get();
    }

    /** 退出世界 / 断线时清空，避免把上一个服务器的队列显示到下一个。 */
    public static void clear() {
        CURRENT.set(Snapshot.empty());
    }
}
