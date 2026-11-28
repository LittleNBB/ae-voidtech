package dev.voidcore.upgrade.client;

import java.util.concurrent.atomic.AtomicReference;

/**
 * 客户端升级树的<b>访问状态机</b>：回答「现在能不能进升级树页面」这一个问题。
 *
 * <h2>为什么需要三态（用户裁决 §4）</h2>
 * <p>「没有数据」有两种完全不同的原因，混成一个 {@code boolean available} 就必然出错：</p>
 * <ol>
 *   <li><b>还没收到</b>（{@link Status#LOADING}）：同步包还在路上。此时应当等待/显示加载态，
 *       而不是告诉玩家「本服务器没有升级树」—— 后者是一个会被玩家当真的事实陈述。</li>
 *   <li><b>服务端明确说没有</b>（{@link Status#UNAVAILABLE}）：服务端校验失败或首次启动就没有
 *       有效快照。此时必须<b>拒绝</b>打开页面并给出明确错误，绝不显示空白页、绝不回退硬编码
 *       （与 {@code UpgradeTreeHolder#isAvailable} 的服务端口径一致）。</li>
 *   <li><b>有数据</b>（{@link Status#READY}）：才可以渲染。</li>
 * </ol>
 *
 * <h2>与「空快照」的区别（关键，用户裁决 §4）</h2>
 * <p>{@link ClientUpgradeTreeSnapshot#empty()} 是<b>数据</b>上的空（generation=0）；
 * {@link Status#UNAVAILABLE} 是<b>结论</b>上的空（服务端已答复「这次真的没有树」）。
 * 两者都表现为「零节点」，但前者是「暂时不知道」，后者是「确定了没有」。
 * 只用快照 {@code isEmpty()} 判断会把这两件事合并，于是「还在加载」被误报成「没有树」，
 * 或者反过来 ——「确实没有树」被当成「等一会儿就好」，玩家永远停在加载态。</p>
 *
 * <h2>版本规则（用户裁决 §三.1）</h2>
 * <ul>
 *   <li>{@link #accept} 只接受 {@code incoming.generation() > currentGeneration}，
 *       相等或更小一律丢弃：同步包可能乱序、可能重复（重连重发、服务端主动重推），
 *       接受一个「不大于当前」的包只会让客户端回退到旧树。</li>
 *   <li>{@link #reset()} 把代数<b>归 0</b>。这是必须的：换服务器后新服务器的 generation
 *       从 1 重新开始，若还留着上一个服务器的 7，新服务器的一个合法包会被当成过期包拒掉，
 *       客户端就永远停在 LOADING。</li>
 * </ul>
 *
 * <h2>线程模型</h2>
 * <p>一次写入 = 一次 {@link AtomicReference} 的 CAS，被写入的 {@link State} 是不可变 record。
 * 于是「状态」与「快照」永远是一起变的：渲染线程绝不会读到「status 已经是 READY
 * 但快照还是上一代的」这种撕裂组合（若用两个独立字段，这种撕裂是必然发生的）。
 * {@link #accept} 从网络线程调用、{@link #snapshot()} / {@link #status()} 从渲染线程调用，
 * 无需加锁。</p>
 *
 * <p><b>本类自身线程安全，但 GUI 组件仍需在渲染线程使用快照</b>：
 * 这里只保证「读到的引用是完整且可见的」，不保证 Minecraft 的渲染调用发生在正确线程，
 * 更不保证「读到之后到渲染完成之间快照不会被换掉」—— 换掉也没关系，因为快照不可变，
 * 渲染到一半用的还是那一份自洽的数据。</p>
 *
 * <h2>为什么不放实例字段</h2>
 * <p>客户端状态天然是「每个连接一份」，而 {@code Minecraft} 进程同时只有一个活动连接，
 * 且网络层与渲染层都拿不到同一个可注入的宿主对象（与 §3.2「实例由宿主创建」的
 * 服务端情形不同：服务端有 {@code MinecraftServer} 可挂，客户端没有稳定的挂载点）。
 * 因此这里用静态持有 + 显式 {@link #reset()} 生命周期，并在 {@code reset()} 里
 * 彻底归零来避免「跨服务器残留」这个静态状态唯一的真实风险。</p>
 */
public final class ClientTreeState {

    /** 三态。见类注释的「为什么需要三态」。 */
    public enum Status {
        /** 还没收到同步包：不知道服务器有没有树，不能当作「没有」。 */
        LOADING,
        /** 收到有效快照：可以渲染。 */
        READY,
        /** 服务端明确答复「这次没有可用快照」：拒绝打开页面。 */
        UNAVAILABLE
    }

    /**
     * 一个不可变的状态单元。
     *
     * @param status    当前状态
     * @param snapshot  与状态配套的快照（READY 时是有效数据；其余状态是 {@code empty()}）
     * @param watermark 本次连接上<b>见过的最大代数</b>（单调不减；{@code reset()} 才归 0）
     */
    private record State(Status status, ClientUpgradeTreeSnapshot snapshot, int watermark) {

        /** 对外暴露的快照：非 READY 一律归零成 empty，避免调用方拿半份数据去渲染。 */
        ClientUpgradeTreeSnapshot exposed() {
            return this.status == Status.READY ? this.snapshot : ClientUpgradeTreeSnapshot.empty();
        }
    }

    /**
     * 初态 = LOADING、空快照、代数 0。
     *
     * <p>初态选 LOADING 而不是 UNAVAILABLE：类刚加载时什么都没发生，
     * 「还没同步」是唯一诚实的状态；把它写成 UNAVAILABLE 会让「刚进游戏那一瞬」错误地
     * 声明服务器没有升级树。</p>
     */
    private static final AtomicReference<State> STATE = new AtomicReference<>(
            new State(Status.LOADING, ClientUpgradeTreeSnapshot.empty(), 0));

    private ClientTreeState() {
    }

    // -----------------------------------------------------------------------
    // 读（渲染线程）
    // -----------------------------------------------------------------------

    /** 当前状态。一次读即一个自洽的状态单元，不会出现半更新。 */
    public static Status status() {
        return STATE.get().status();
    }

    /**
     * 当前客户端快照。
     *
     * <p>LOADING / UNAVAILABLE 时返回 {@link ClientUpgradeTreeSnapshot#empty()}（generation=0）——
     * 调用方可以无条件地把它传给渲染代码，不需要先判状态。需要区分「没数据」与
     * 「确定没有」时请读 {@link #status()}，那是唯一权威的区分点。</p>
     */
    public static ClientUpgradeTreeSnapshot snapshot() {
        return STATE.get().exposed();
    }

    /**
     * 是否允许进入升级树页面。
     *
     * <p>只有 READY 才允许（用户裁决 §4）：LOADING 与 UNAVAILABLE 都必须把入口关掉，
     * 否则玩家会看到一个空白页面，而空白页面无法区分「加载中」与「这服没树」。</p>
     *
     * <p><b>额外要求快照非空</b>：READY 但零节点属于异常组合（服务端在没有有效节点时
     * 应当发 UNAVAILABLE，见 {@link #markUnavailable}）。这种数据下打开一个空页面
     * 比明确拒绝更糟，所以这里按「不可用」处理，宁可严格。</p>
     */
    public static boolean canOpenTree() {
        State state = STATE.get();
        return state.status() == Status.READY && !state.snapshot().isEmpty();
    }

    // -----------------------------------------------------------------------
    // 生命周期（网络层调用）
    // -----------------------------------------------------------------------

    /**
     * 收到同步包：只有当 {@code incoming.generation() > 当前代数} 时才接受。
     *
     * <p><b>为什么必须严格大于</b>（用户裁决 §三.1）：同步包不保证按代到达 ——
     * 重连重发、服务端重推、同一 tick 内两次发布都可能让旧包后到。
     * 若接受「相等」的包，一个内容已被服务端修正但代数相同的脏包就能覆盖正确数据；
     * 若接受「更小」的包，客户端会整体回退到旧树，而玩家的购买进度已按新树算过。</p>
     *
     * <p>比较基准是 {@code watermark}（本连接见过的最大代数）而不是对外暴露的快照代数：
     * 处于 UNAVAILABLE 时对外快照是 generation=0，若拿它作基准，服务端在
     * 「说没有树」之后重发的旧包就会被重新接受，把已确定的「没有树」翻回旧数据。
     * 两个基准在 READY 下完全等价，所以这条区分只在异常路径上生效。</p>
     *
     * <p>任何代数都接受为 READY —— 包括「空节点但代数更高」的快照：
     * 那是服务端「这次同步了，但有效节点为零」的真实陈述，语义上仍是一次有效发布；
     * 只是 {@link #canOpenTree()} 会因空节点而保持关闭。</p>
     *
     * @param incoming 解码好的客户端快照（{@code null} 视为无效包，直接拒绝）
     * @return {@code true} 表示已接受并替换状态；{@code false} 表示重复包/过期包被丢弃
     */
    public static boolean accept(ClientUpgradeTreeSnapshot incoming) {
        if (incoming == null) {
            return false;
        }
        while (true) {
            State current = STATE.get();
            if (incoming.generation() <= current.watermark()) {
                // 重复包（==）与过期包（<）统一丢弃，且不改动状态：
                // 一次被丢弃的包不该产生任何副作用（比如把 UNAVAILABLE 翻成 READY）。
                return false;
            }
            State next = new State(Status.READY, incoming, incoming.generation());
            if (STATE.compareAndSet(current, next)) {
                VERSION_BUMP.incrementAndGet();   // 通知 GUI 重建（§5）
                return true;
            }
            // CAS 失败 = 网络线程与别的写者并发，重读后按最新代数重新比较。
        }
    }

    /**
     * 服务端明确报告「没有可用快照」。
     *
     * <p>这不是「清空」，而是「把结论记下来」：状态转 UNAVAILABLE、对外快照归
     * {@code empty()}，于是 {@link #canOpenTree()} 立刻为 {@code false}（用户裁决 §4
     * 要求「没有树」必须体现为不可进入，而不是空白页）。</p>
     *
     * <p><b>watermark 只升不降</b>（取与 {@code serverGeneration} 的较大者）：
     * 与 {@link #accept} 的理由相同 —— 服务端在代数 5 上宣布没有树之后，
     * 一个仍滞留的代数 5 旧包不应该把树「复活」。若服务端随后真的发布了代数 6，
     * 代数更高，照常接受，无需额外重置。</p>
     *
     * @param serverGeneration 服务端报告此结论时的代数（可为 0）
     */
    public static void markUnavailable(int serverGeneration) {
        while (true) {
            State current = STATE.get();
            // Math.max：既不允许 watermark 倒退，也不允许它被负数拉低。
            int watermark = Math.max(current.watermark(), Math.max(serverGeneration, 0));
            State next = new State(Status.UNAVAILABLE, ClientUpgradeTreeSnapshot.empty(), watermark);
            if (STATE.compareAndSet(current, next)) {
                VERSION_BUMP.incrementAndGet();   // 状态变了，GUI 也要重建（§5）
                return;
            }
        }
    }

    /**
     * 断开连接 / 切换服务器时清空到初态：LOADING、空快照、<b>代数归 0</b>。
     *
     * <p><b>为什么代数必须归 0</b>（用户裁决 §三.1 末句）：generation 只在单个连接内单调。
     * 换服务器后新服务器的代数从 1 起步，若保留旧服务器的 7，新服务器的合法包
     * （1..7）会全部被判成过期包丢光 —— 表现为「进服务器后升级树永远加载不出来」，
     * 而且这个 bug 只在你从「玩久了的服务器」切到「新服务器」时出现，极难复现。
     * 归 0 让「新连接的第一包」恒被接受，这正是 reset 存在的意义。</p>
     *
     * <p>同理清空快照引用：旧服务器的节点 id 在新服务器上可能指向完全不同的东西，
     * 继续持有它会让 GUI 在一次重连的间隙渲染出别的服务器的升级树。</p>
     */
    public static void reset() {
        STATE.set(new State(Status.LOADING, ClientUpgradeTreeSnapshot.empty(), 0));
        VERSION_BUMP.incrementAndGet();
    }

    // -----------------------------------------------------------------------
    // GUI 失效通知（用户裁决 §5）
    // -----------------------------------------------------------------------

    /**
     * 快照变更版本号：**只要状态或快照被替换就递增**。
     *
     * <h3>为什么需要它</h3>
     * 用户裁决 §5 点名了 {@code PowerCoreScreen.visibleNodes} 这类缓存：
     * 它长期持有 {@code Upgrade} 对象，`/reload` 之后仍会渲染旧节点。
     *
     * <p>本计数器给 GUI 一个**极低成本的变更检测**：界面在 {@code render} 里比一次
     * {@code int}，不同就重建本地缓存。比让网络线程反向去戳 GUI 安全得多 ——
     * 后者会引入客户端类依赖、跨线程操作 UI，而且界面没打开时还得处理「戳不到」的情况。</p>
     *
     * <h3>为什么用单独计数器，不直接用 generation</h3>
     * `generation` 只反映「服务端发布了第几版」，它**不会**因为
     * {@code markUnavailable} 或 {@code reset} 而变化（那两者不改变代数，
     * 后者还会归零）。但 GUI 在 UNAVAILABLE 与 reset 之后同样必须重建 ——
     * 否则会继续显示已经不成立的树。所以变更检测必须覆盖**状态变化**，不只是数据变化。
     *
     * <h3>GUI 的正确用法</h3>
     * <pre>{@code
     * private int cachedVersion = -1;
     *
     * void refreshIfStale() {
     *     if (ClientTreeState.changeVersion() == cachedVersion) {
     *         return;                       // 没变，什么都不做
     *     }
     *     cachedVersion = ClientTreeState.changeVersion();
     *     this.visibleNodeIds = ClientTreeState.snapshot().nodes().stream()
     *             .map(UpgradeNode::id)     // ★ 只缓存 id，不缓存节点对象
     *             .toList();
     * }
     * }</pre>
     */
    private static final java.util.concurrent.atomic.AtomicInteger VERSION_BUMP =
            new java.util.concurrent.atomic.AtomicInteger(0);

    /**
     * 快照/状态的变更版本号（单调递增，每次替换 +1）。
     *
     * <p>GUI 缓存 {@code int} 并在渲染时比较，不同即重建。见 {@link #VERSION_BUMP} 的注释。</p>
     */
    public static int changeVersion() {
        return VERSION_BUMP.get();
    }
}
