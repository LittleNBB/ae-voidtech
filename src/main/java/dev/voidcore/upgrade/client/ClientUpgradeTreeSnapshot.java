package dev.voidcore.upgrade.client;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import dev.voidcore.upgrade.UpgradeNode;

/**
 * 客户端侧的<b>只读升级树副本</b>：网络层收到的、已完成校验与隔离的节点集合。
 *
 * <h2>为什么不直接复用服务端的 {@code dev.voidcore.upgrade.UpgradeTreeSnapshot}</h2>
 * <p>服务端那个快照的构造函数要求传入 {@code UpgradeTreeValidator.Result}，因此它天然绑定
 * 「校验器 / Issue / quarantine」这一整套服务端语义。客户端的处境完全不同：
 * 校验只在服务端做，客户端拿到的是<b>已经过滤好的有效节点</b> —— 它没有任何校验信息可存，
 * 也不该存。若强行复用服务端类型，客户端就得伪造一个空的 {@code Result}，
 * 于是「客户端也可以有 quarantine」这条假路径就出现了，迟早有人写出
 * 「客户端按隔离表过滤」这种与服务端重复判定的代码。</p>
 *
 * <p>所以这里是<b>另一个类</b>，不是服务端快照的子集视图。两边的共同点只有
 * {@link UpgradeNode} 这份纯数据（它零 MC 依赖），这也正是本类能做到
 * 「零 Minecraft 网络依赖」的原因：不碰 netty、不碰 payload，
 * 网络层把解码好的 {@code List<UpgradeNode>} 交进来即可。</p>
 *
 * <h2>不可变</h2>
 * <p>所有容器在构造期一次性冻结（{@link List#copyOf} / {@link Collections#unmodifiableMap}），
 * 之后再无写方法。不可变带来两个直接好处：
 * 网络线程解码后整份替换引用即可，渲染线程读到的永远是完整状态，不会看到半个快照；
 * 也无需为读加锁（用户裁决 §4 的性能诉求）。</p>
 *
 * <h2>generation 的语义</h2>
 * <p>代数由服务端单调递增（服务端快照从 1 起，见 {@code UpgradeTreeHolder#publish}）。
 * 客户端只用它做一件事：拒绝「重复包 / 过期包」（用户裁决 §4 与 §三.1）。
 * 本类只<b>保存</b>代数，比较逻辑在 {@link ClientTreeState#accept}，因为
 * 「接受与否」是状态机的职责，不是数据对象的。</p>
 *
 * <p><b>本类不可变 ⇒ 线程安全</b>：可以在任意线程构造与读取。
 * 但 GUI 组件仍需在渲染线程使用它（Minecraft 的渲染约束不由本类负责）。</p>
 */
public final class ClientUpgradeTreeSnapshot {

    /**
     * 「还没有数据」的共享空快照：代数固定为 0。
     *
     * <p>为什么是单例：{@link ClientTreeState} 在 LOADING / UNAVAILABLE 时每次
     * {@code snapshot()} 都要返回空快照，若每次新建对象，渲染线程每帧都会多一次分配，
     * 而且引用相等性也没法用来做便宜判断。空快照不可变，共享绝对安全。</p>
     */
    private static final ClientUpgradeTreeSnapshot EMPTY =
            new ClientUpgradeTreeSnapshot(0, List.of());

    /** id → 节点（保持首次出现顺序；不可变）。 */
    private final Map<String, UpgradeNode> byId;

    /** 与 {@link #byId} 同内容的列表视图，预计算以免 {@link #nodes()} 每次都重建集合。 */
    private final List<UpgradeNode> nodes;

    /** 服务端快照代数；0 表示「还没有数据」。 */
    private final int generation;

    /**
     * 由服务端同步包的内容构造客户端快照。
     *
     * <p><b>容错而非抛异常</b>：网络层交来的列表可能为 {@code null}（空包）或含
     * {@code null} 元素，这两种情况在下游只会变成「GUI 少一格」，直接抛异常则会让
     * 一次脏包把客户端连接搞崩 —— 读路径容错优于严格（同服务端 {@code getNode(null)} 的口径）。</p>
     *
     * <p><b>同 id 重复时后者覆盖前者、但保留首次出现的位置</b>：与服务端快照
     * {@code byId} 的构建口径一致，避免「客户端列表顺序」与「服务端列表顺序」出现两个真相。
     * 正常情况下服务端已保证 id 唯一，这里只是不让脏数据改变整体顺序。</p>
     *
     * <p><b>generation 负数按 0 处理</b>：0 是「还没有数据」的专用值。
     * 负数只可能来自解码错误，若原样保留，{@link ClientTreeState} 的比较规则会把它
     * 当成「很旧的包」而永远拒绝，反而让这个错误更难被发现（表现为「一直 LOADING」）。</p>
     *
     * @param generation 服务端快照代数（&gt;= 1；&lt;= 0 视为 0）
     * @param nodes      已通过服务端校验的有效节点（可为 {@code null}）
     */
    public static ClientUpgradeTreeSnapshot of(int generation, List<UpgradeNode> nodes) {
        if (nodes == null || nodes.isEmpty()) {
            // 空列表 + 真实代数：语义上是「服务器确实同步了，但树是空的」。
            // 注意这与 EMPTY（代数 0，含义「没有数据」）不是同一个东西，
            // 所以这里不能直接返回 EMPTY，否则会把代数信息丢掉、让后续包被判成重复。
            return generation <= 0 ? EMPTY : new ClientUpgradeTreeSnapshot(generation, List.of());
        }
        return new ClientUpgradeTreeSnapshot(generation, nodes);
    }

    /**
     * 「还没有数据」的空快照：{@code generation == 0}、零节点。
     *
     * <p>这是 LOADING 与 UNAVAILABLE 状态下 {@code snapshot()} 的返回值。
     * 它<b>不代表</b>「服务器说没有树」—— 那是 {@link ClientTreeState.Status#UNAVAILABLE}
     * 这个状态本身表达的（用户裁决 §4 的三态要求）。</p>
     */
    public static ClientUpgradeTreeSnapshot empty() {
        return EMPTY;
    }

    private ClientUpgradeTreeSnapshot(int generation, List<UpgradeNode> rawNodes) {
        // 负数与 0 统一成 0：见 of() 的说明。
        this.generation = Math.max(0, generation);

        Map<String, UpgradeNode> kept = new LinkedHashMap<>();
        for (UpgradeNode node : rawNodes) {
            if (node == null || node.id() == null) {
                continue;   // 脏数据静默跳过，理由见 of() 的容错说明
            }
            kept.put(node.id(), node);
        }
        this.byId = Collections.unmodifiableMap(kept);
        // nodes 与 byId 同源，保证 nodes().size() == size() 与 id 查找结果永远一致。
        this.nodes = List.copyOf(kept.values());
    }

    // -----------------------------------------------------------------------
    // 查询（全部只读，无副作用 ⇒ 可在渲染线程自由调用）
    // -----------------------------------------------------------------------

    /** 服务端快照代数；0 表示「还没有数据」。客户端用它拒绝过期包。 */
    public int generation() {
        return this.generation;
    }

    /**
     * 按 id 取节点。
     *
     * <p>返回 {@link Optional} 而不是 {@code null}：GUI 会拿「当前选中节点 id」这种
     * 可能已失效的字符串来查表（重同步后节点可能已不存在），返回值类型强迫调用方
     * 显式处理「不存在」，而不是让 {@code null} 一路流进 {@code node.layer()}。</p>
     *
     * <p>{@code null} 入参返回空：读路径容错，不为一个空 key 抛异常。</p>
     */
    public Optional<UpgradeNode> getNode(String id) {
        if (id == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(this.byId.get(id));
    }

    /**
     * 全部节点（不可变，按 id 首次出现顺序）。
     *
     * <p>这里<b>没有</b>「被隔离节点」的概念 —— 服务端已把它们挡在同步包之外
     * （{@code UpgradeTreeSnapshot#validNodes()}），客户端再筛一遍只会让
     * 「为什么这个节点不显示」出现两个可能的解释点。</p>
     */
    public List<UpgradeNode> nodes() {
        return this.nodes;
    }

    /** 是否一个节点都没有（空树或还没数据）。 */
    public boolean isEmpty() {
        return this.nodes.isEmpty();
    }

    /** 节点数量。GUI 判断「是否值得渲染整棵树」时会用到。 */
    public int size() {
        return this.nodes.size();
    }

    @Override
    public String toString() {
        return "ClientUpgradeTreeSnapshot{generation=" + this.generation
                + ", nodes=" + this.nodes.size() + '}';
    }
}
