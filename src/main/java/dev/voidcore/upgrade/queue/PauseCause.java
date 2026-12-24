package dev.voidcore.upgrade.queue;

/**
 * 全局暂停的原因：整条自动升级队列为什么<b>整体</b>停下来。
 *
 * <h2>为什么暂停要带原因（而不是一个 boolean {@code paused}）</h2>
 * <p>暂停对调度器而言确实只需要一个布尔值 —— {@link QueuePlanner} 第①步只看
 * {@code cause != NONE} 就整队返回。玩家需要看到具体原因：</p>
 * <ul>
 *   <li>{@link #NETWORK_DOWN} → 「去把线接好 / 检查能量」，是可操作的；</li>
 *   <li>{@link #SNAPSHOT_NOT_READY} → 「刚进世界/刚重载，等一两秒」，什么都不用做；</li>
 * </ul>
 * <p>若把这些原因显示成同一句「暂停中」，玩家会去修一个不存在的问题 —— 最典型的错误归因见下。
 * 这与 {@code UpgradePurchaseGate.Reject} 的设计取向一致：拒绝要分类，因为<b>每种拒绝对应一个不同的玩家动作</b>。</p>
 *
 * <h2>{@link #SNAPSHOT_NOT_READY} 必须与 {@link #NETWORK_DOWN} 分开（本项目已踩过的坑）</h2>
 * <p>两者的外部表现都是「核心说我连不上」，但根因完全不同：</p>
 * <ul>
 *   <li>网络断开是 AE2 网格真的没了（核心被拆离线缆、区块没加载、能量不足导致节点失活）；</li>
 *   <li>快照未就绪是<b>我们自己的数据</b>还没到 —— 服务端的数据包重载尚未完成、
 *       {@code ServerUpgradeAccess} 里的快照还是 {@code null}、或者同步包还没送到客户端。</li>
 * </ul>
 * <p>把「数据包没加载完」显示成「网络断开」，代价不是一句错文案，而是<b>错误的排查方向</b>：
 * 玩家/整合包作者会去拆线缆、加能量、换区块加载器，而真正需要做的只是等半秒。
 * 更糟的是它会污染问题报告 —— 「我一进服就显示网络断开」，我们却要在网络侧找一个不存在的 bug。
 * 因此这两个值必须分开，哪怕它们在调度器眼里是同一个「什么都不做」。</p>
 *
 * <h2>结构暂停值保留兼容性</h2>
 * <p>{@link #STRUCTURE_NOT_FORMED} 保留既有枚举顺序。当前生产结构规则通过
 * {@link QueueBlockReason.StructureNotFormed} 表达逐项缺料合成等待。</p>
 *
 * <p><b>零 Minecraft 依赖</b>：本枚举只有名字，没有「怎么检测」的语义 ——
 * 检测需要 AE2 网格与自己那套多方块逻辑，那属于 {@link QueueContext} 的实现方。
 * 内核只消费结论，这样它才能在纯 JUnit 里被构造出来（见 {@link QueueStatus} 类注释末段）。</p>
 */
public enum PauseCause {

    /**
     * 没有暂停：队列可以正常推进。
     *
     * <p>用 {@code NONE} 而不是 {@code null} 当「运行中」的哨兵：{@code null} 会让每个
     * {@link QueueContext} 的实现都要在 {@code globalPause()} 里决定「返回 null 还是返回哨兵」，
     * 而这个决定一旦有一处不一致，就会在 {@code ==} 比较上静默出错。值域封闭的枚举没有这个问题。</p>
     */
    NONE,

    /**
     * ME 网络断开：核心的网格节点失活，读不到库存、也发不了合成单。
     *
     * <p>此时<b>绝不允许</b>扣任何材料：网络都没了，「够不够」这个问题的答案没有意义，
     * 而按「不够」去执行只会让玩家白等或触发不该触发的合成单。</p>
     */
    NETWORK_DOWN,

    /**
     * 升级树快照 / 数据包尚未就绪（服务端还在重载，或本 tick 还拿不到快照）。
     *
     * <p>这<b>不是错误</b>，是正常的启动时序：数据包在服务端启动与 {@code /reload} 期间会短暂缺失。
     * 此时队列整队暂停、什么都不做，等下一轮；<b>不得</b>据此把任何节点判定成
     * {@link QueueStatus#UNREACHABLE} —— 「现在读不到定义」与「定义里没有这个节点」是两件事，
     * 混淆就会让玩家在一次 {@code /reload} 后看到满屏红字。</p>
     */
    SNAPSHOT_NOT_READY,

    /** 兼容既有暂停值，当前生产结构规则走逐项 StructureNotFormed。 */
    STRUCTURE_NOT_FORMED
}
