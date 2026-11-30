package dev.voidcore.upgrade.layout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * {@link TreeLayout#compute} 的<b>缓存 + 后台计算</b>外壳（纯 JDK，零 Minecraft 依赖）。
 *
 * <h2>为什么需要它</h2>
 * <p>143 个节点的分层 DAG 布局要跑 {@code 6 重启 × 24000 迭代} 的模拟退火。
 * 即便把热路径全部换成 {@code int[]}/{@code double[]}（见
 * {@link TreeLayout#optimizeOrder} 的性能段落），单次仍是 <b>约 650 ms</b>。</p>
 *
 * <p>{@code UpgradeTreeScreen.init()} 在<b>渲染线程</b>上调用它，于是玩家看到的是
 * 「每次点开终端都卡一下」。两个独立的原因是叠在一起的：</p>
 * <ol>
 *   <li><b>重复计算</b>：树的形状是<b>纯函数</b>——同输入必然同输出，
 *       而输入只在 {@code /reload} 或数据包变更时才变。可玩家开一次界面就要算一次。</li>
 *   <li><b>算在渲染线程</b>：那 650 ms 里 GUI 完全不响应，连鼠标都不动。</li>
 * </ol>
 *
 * <h2>为什么可以放到别的线程</h2>
 * <p>{@link TreeLayout} 与 {@link TreeLayout.Result} 都是<b>纯 JDK、不可变</b>的：
 * 不碰 OpenGL、不碰 {@code Minecraft}、不碰任何 {@code net.minecraft.*} 类型，
 * 算完交出去的 {@code Result} 是 {@code record} 且内部集合已 {@code copyOf}。
 * 所以「后台线程算、渲染线程读」之间不存在可见性问题 ——
 * 唯一的交接点是一个不可变对象引用，用 {@link AtomicReference} 发布即可。</p>
 *
 * <p><b>这与「不要在后台线程碰 GUI」不矛盾</b>：本类不碰 GUI，它产出的是数据。
 * 渲染线程拿到结果后仍然在自己的线程上画。</p>
 *
 * <h2>失效判定：按内容指纹，不按代数</h2>
 * <p>不用 {@code generation} 做键，因为「同一批节点换了个代数」不该触发重算
 * （那只会白算 650 ms 换来一模一样的坐标），而「代数没变但节点内容变了」却必须重算。
 * 指纹直接由 {@link TreeLayout.NodeSpec} 的内容算：{@code 排序后的 id + layer + 前置 + 半径}，
 * 再带上 {@code layerStep} / {@code laneStep}。</p>
 *
 * <h2>线程模型</h2>
 * <ul>
 *   <li>{@link #peek}：渲染线程，无锁读，立刻返回（未算好返回 {@code null}）；</li>
 *   <li>{@link #request}: 渲染线程，触发一个后台线程；同一指纹正在算时<b>不重复起线程</b>；</li>
 *   <li>后台线程算完 {@link AtomicReference#set} 一次；之后的 {@link #peek} 就能读到。</li>
 * </ul>
 *
 * <p>只缓存<b>最近一份</b>：玩家不会同时看两棵树，多份缓存只是占内存。
 * 后台线程设为 daemon，退出游戏时不等它算完。</p>
 */
public final class TreeLayoutCache {

    /** 一份缓存：指纹 → 结果。不可变，整体替换以保证「读到的那份是自洽的」。 */
    private record Entry(String key, TreeLayout.Result result) {

        Entry {
            if (key == null || result == null) {
                throw new IllegalArgumentException("Entry 不允许 null 字段");
            }
        }
    }

    /** 最近一次算好的结果（可能为空 = 还没算过任何东西）。 */
    private static final AtomicReference<Entry> CACHED = new AtomicReference<>();

    /**
     * 当前正在计算的指纹（{@code null} = 没有线程在算）。
     *
     * <p><b>存指纹而不是布尔</b>，是因为「已经在算」只有对<b>同一个指纹</b>才成立。
     * 早期版本用一个 {@code AtomicBoolean} 当闸门，后果是：数据一变（{@code /reload}、
     * 换时代），旧指纹的线程还在跑，新指纹的请求全被那道闸门挡回去 —— 新布局要等
     * 旧布局算完（约 650 ms）才开始，而旧结果算完立刻作废。玩家看到的是
     * 「改完数据后要卡两倍时间才出树」。</p>
     *
     * <p>现在换了指纹就允许再起一个线程，旧线程算完因指纹不匹配而被丢弃
     * （见 {@link #request} 里的 {@code capturedKey} 校验）。代价是多用一个后台线程，
     * 换来的是「数据变更后立刻按新数据算」，这才是玩家感知得到的差别。</p>
     */
    private static final AtomicReference<String> COMPUTING_KEY = new AtomicReference<>();

    /**
     * 缓存世代。{@link #clear} 时 +1，正在跑的线程发现自己那一代的号对不上就<b>不发布</b>。
     *
     * <p>没有它的话，{@link #clear}（断开连接 / 换服务器）之后一个仍在跑的旧线程
     * 会把上一台服务器的布局写回缓存，而指纹恰好可能与新服务器的某份输入相同 ——
     * 于是玩家在新服务器上看到旧服务器的树。版本号是这个竞态唯一可靠的堵法。</p>
     */
    private static final java.util.concurrent.atomic.AtomicInteger EPOCH =
            new java.util.concurrent.atomic.AtomicInteger();

    private TreeLayoutCache() {
    }

    /**
     * 内容指纹：同指纹 ⇒ 同布局。
     *
     * <p>{@code layerStep/laneStep} 也进指纹：它们参与坐标计算，
     * 改了它们而沿用旧缓存会得到「用新间距排版、实际却是旧间距坐标」的错位。</p>
     *
     * <p><b>为什么不用 {@code List.hashCode()}</b>：{@code NodeSpec} 的
     * {@code prereqIds} 是 {@code List.copyOf} 生成的不可变列表，其 {@code hashCode}
     * 依赖元素顺序；而调用方传入的 {@code prereqIds} 顺序可能来自
     * {@code all + any + groups} 的并集，两次构造若顺序不同就会算出不同 hashCode
     * —— 于是就白白重算。这里显式排序，把「顺序不同但集合相同」归一成同一指纹。</p>
     */
    public static String key(List<TreeLayout.NodeSpec> nodes, double layerStep, double laneStep) {
        List<TreeLayout.NodeSpec> sorted = new ArrayList<>(nodes);
        sorted.sort(java.util.Comparator.comparing(TreeLayout.NodeSpec::id));
        StringBuilder sb = new StringBuilder(sorted.size() * 48);
        sb.append(layerStep).append('|').append(laneStep).append('|');
        for (TreeLayout.NodeSpec n : sorted) {
            sb.append(n.id()).append(',')
                    .append(n.layer()).append(',')
                    .append(n.radius()).append(',');
            // 前置也排序：只要集合相同，指纹就相同
            List<String> ps = new ArrayList<>(n.prereqIds());
            ps.sort(java.util.Comparator.naturalOrder());
            for (String p : ps) {
                sb.append(p).append(';');
            }
            sb.append('|');
        }
        return sb.toString();
    }

    /**
     * 读缓存（渲染线程，无锁、立即返回）。
     *
     * @return 指纹匹配的结果；尚未算好 / 指纹不匹配时 {@code null}
     */
    public static TreeLayout.Result peek(String key) {
        Entry e = CACHED.get();
        if (e == null || !e.key().equals(key)) {
            return null;
        }
        return e.result();
    }

    /**
     * 触发后台计算（渲染线程调用，<b>立即返回</b>）。
     *
     * <p>已经算过同一指纹 → 什么都不做（{@link #peek} 非空）。<br>
     * <b>同一指纹</b>已有线程在算 → 什么都不做（重复起线程没有收益）。<br>
     * 其它情况（含「另一个指纹正在算」）→ 起一个 daemon 线程，算完原子发布。</p>
     *
     * <p><b>为什么允许两个指纹的线程并存</b>：数据变更（{@code /reload}、换时代）
     * 会让旧指纹的结果立刻失去意义。若用一把「有线程在算」的总闸门挡住新请求，
     * 新布局必须等旧布局跑完才轮到，白等约 650 ms。允许并存后，
     * 新指纹的布局立刻开始算，旧线程算完时因指纹不匹配被丢弃。</p>
     */
    public static void request(String key, List<TreeLayout.NodeSpec> nodes,
                               double layerStep, double laneStep) {
        if (peek(key) != null) {
            return;   // 已有可用结果
        }
        // 同一指纹已在算：不必重复起线程。
        if (key.equals(COMPUTING_KEY.get())) {
            return;
        }
        COMPUTING_KEY.set(key);

        // key 是调用方先算好的；若与传入节点不一致，缓存会永久错过（存进去的 key
        // 与 peek 用的 key 永远不等）。以传入 nodes 为准重算一次，保证同源。
        String actualKey = key(nodes, layerStep, laneStep);
        // 拷贝一份输入：调用方可能在下一次同步时替换掉原列表。
        List<TreeLayout.NodeSpec> input = new ArrayList<>(nodes);
        int epoch = EPOCH.get();

        Thread worker = new Thread(() -> {
            try {
                TreeLayout.Result result = TreeLayout.compute(input, layerStep, laneStep);
                // 期间被 clear() 过 → 这一份属于上一代数据，丢弃。
                if (EPOCH.get() != epoch) {
                    return;
                }
                CACHED.set(new Entry(actualKey, result));
            } catch (RuntimeException e) {
                // 后台线程的异常没人接。这里吞掉并让缓存保持未命中：
                // 下一次 request 会重试，玩家看到的是「一直在布局」而不是崩溃。
                // 布局算法不依赖外部输入，能抛出的只有数据自相矛盾（如 id 重复）。
            } finally {
                // 只清掉「自己的」标记，不要把后来者的标记抹掉。
                COMPUTING_KEY.compareAndSet(actualKey, null);
            }
        }, "voidcore-tree-layout");
        worker.setDaemon(true);
        worker.start();
    }

    /**
     * 同步取（缓存命中则立即返回，否则当场算）。
     *
     * <p>给<b>非 GUI</b> 调用方（数据导出、测试）用；界面路径请用
     * {@link #peek} + {@link #request}，不要在主线程上等 650 ms。</p>
     */
    public static TreeLayout.Result get(String key, List<TreeLayout.NodeSpec> nodes,
                                        double layerStep, double laneStep) {
        TreeLayout.Result hit = peek(key);
        if (hit != null) {
            return hit;
        }
        TreeLayout.Result result = TreeLayout.compute(nodes, layerStep, laneStep);
        CACHED.set(new Entry(key(nodes, layerStep, laneStep), result));
        return result;
    }

    /**
     * 清空缓存（换服务器 / 断开连接时调用；数据包内容变了本类也会自动重算）。
     *
     * <p>同时推进 {@link #EPOCH}：正在跑的线程算完后会发现世代对不上而不发布。
     * 光清空 {@code CACHED} 不够 —— 旧线程在清空之后才写回，等于清了个寂寞。</p>
     */
    public static void clear() {
        EPOCH.incrementAndGet();
        CACHED.set(null);
    }
}
