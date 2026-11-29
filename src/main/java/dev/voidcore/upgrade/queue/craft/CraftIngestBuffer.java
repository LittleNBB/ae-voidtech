package dev.voidcore.upgrade.queue.craft;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.jetbrains.annotations.Nullable;

/**
 * 核心本地持久化产物缓冲区：承接 ME 网络<b>没能收下</b>的合成产物，并在网络恢复后转存回去。
 *
 * <h2>为什么必须有它（这决定了整个 2B 的形态）</h2>
 * <p>AE2 的产物投递路径有一处不可修复的缺陷（已源码核验）：</p>
 * <pre>
 * CraftingCpuLogic#pushItems (:290-300)
 *   inserted = job.link.insert(what, amount, type);
 *   // "we ignore any remainder (could be the entire input if there is no requester),
 *   //  we already marked the items as done, and we might even finish the job."
 *   ⋮
 *   if (job.remainingAmount &lt;= 0) finishJob(true);      // ← 忽略返回值照样算完成
 * </pre>
 * <p>也就是说：{@code insertCraftedItems} 返回「我只收下 7 个、还有 9 个没处放」时，
 * AE2 <b>不会重试</b>，那 9 个就是丢了。源码自己留了三个 TODO 承认这件事。</p>
 * <p>所以结论是硬的：<b>我们不能把「没放进去」这个事实交回给 AE2</b>，
 * 必须自己在那一次调用里就把物品<i>接住</i>。接住的地方就是本类 ——
 * 一个有容量上限、可持久化、能防止重复转存的本地仓库。</p>
 *
 * <h2>为什么不用简单的「未插入就记日志」</h2>
 * <p>那是把丢物变成一个可见的记录而已，玩家资产仍然蒸发了。
 * 阶段 2A 的实现就是那样（如实返回 + ERROR 日志），当时的定位是「这条 ERROR
 * 是 2B 的验收目标」。本类就是来消灭它的。</p>
 *
 * <h2>容量：为什么必须有上限，且为什么提交前要预留</h2>
 * <p>无上限的本地仓库等于「物品可以凭空存在核心方块里」，玩家可以把它当无限箱子，
 * 也可以靠它绕过网络容量。所以有 {@link #capacity()}。</p>
 * <p>有了上限就出现一个必须提前解决的时序问题：<b>AE2 是在任务跑到最后才投交付物的</b>，
 * 那时再发现缓冲区装不下就已经晚了（AE2 会丢弃）。因此调度器必须在
 * {@code submitJob} <b>之前</b>用 {@link #canReserve(long)} 确认
 * 「网络 + 缓冲区」的合计接收能力足够容纳 {@code plan.finalOutput().amount()}。
 * 不够就不提交 —— 宁可不做，也不做一半扔掉。</p>
 *
 * <h2>物品身份：为什么用 String key 而不是 AEKey</h2>
 * <p>本包必须零 MC/AE2 依赖（{@code test} 源集硬约束）。所以这里只存
 * 「物品 id 字符串 → 数量」，AE2 的 {@code AEKey} 与 {@code ItemStack} 的互相转换
 * 由 {@code CoreCraftingRequester} 那一层做。这也顺带让缓冲区的语义
 * <b>可在纯 JUnit 下穷举测试</b>——包括「部分插入」「跨多个 ItemStack」
 * 「NBT 往返」这些最容易出错的路径。</p>
 *
 * <h2>防止重复转存（flush 的幂等性）</h2>
 * <p>{@link #flush} 的契约是：<b>先把要转存的内容摘出来，再尝试插入，只把真正插入成功的部分从账上扣掉</b>。
 * 顺序不能反 —— 若先扣账再插入，插入失败时物品就凭空消失了；
 * 若插入后不扣账，下次 flush 会再插一遍，等于复制物品。
 * 并且 {@code flush} 允许「网络中途变满」而只成功一部分：剩下的仍留在账上，下次继续。</p>
 *
 * <h2>线程模型</h2>
 * <p>非线程安全，只在服务端主线程使用。对外返回的视图全是不可变副本。</p>
 */
public final class CraftIngestBuffer {

    /**
     * 默认容量（物品总数）。
     *
     * <p>取 8192 的理由：单次合成产物最大数量由 {@code CostEntry.MAX_COUNT}（2304）
     * 与队列一次只合成「一个缺口」的策略共同约束，8192 足够容纳数轮未转存的产物，
     * 同时不至于大到能当无限箱子用。</p>
     */
    public static final int DEFAULT_CAPACITY = 8192;

    private final int capacity;

    /**
     * 物品 id → 数量。用 {@link LinkedHashMap} 保证迭代顺序稳定：
     * flush 的记录顺序会进日志与测试断言，不稳定会让「同样的状态两次跑出不同顺序」。
     */
    private final Map<String, Long> stored = new LinkedHashMap<>();

    /** 已用容量（物品总数），避免每次 O(n) 求和。 */
    private long used;

    public CraftIngestBuffer() {
        this(DEFAULT_CAPACITY);
    }

    public CraftIngestBuffer(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("缓冲区容量必须 > 0，实际 " + capacity);
        }
        this.capacity = capacity;
    }

    /** 总容量。 */
    public int capacity() {
        return capacity;
    }

    /** 已用数量。 */
    public long used() {
        return used;
    }

    /** 剩余可接收数量。 */
    public long free() {
        return Math.max(0L, (long) capacity - used);
    }

    /** 是否为空。 */
    public boolean isEmpty() {
        return stored.isEmpty();
    }

    /**
     * 能否一次性收下 {@code amount} 个。
     *
     * <p>提交前预留校验用：{@code plan.finalOutput().amount()} 必须过这一关才允许提交。</p>
     */
    public boolean canReserve(long amount) {
        if (amount <= 0L) {
            return true;   // 不需要空间
        }
        return free() >= amount;
    }

    /**
     * 收下物品（AE2 投递时调用）。
     *
     * <p><b>这是「物品不丢」的最后一道防线</b>，所以它的返回值语义必须是
     * 「我真的接住了多少」：接不下的部分如实返回 0，绝不谎报。</p>
     *
     * @param itemId 物品 id（非空、非空白）
     * @param amount 请求接收的数量（&gt; 0）
     * @return 实际接住的数量（{@code 0 <= 返回值 <= amount}），受剩余容量限制
     */
    public long accept(String itemId, long amount) {
        Objects.requireNonNull(itemId, "itemId 不能为空");
        if (itemId.isBlank()) {
            throw new IllegalArgumentException("itemId 不能是空白串");
        }
        if (amount <= 0L) {
            return 0L;
        }
        long canTake = Math.min(amount, free());
        if (canTake <= 0L) {
            return 0L;
        }
        stored.merge(itemId, canTake, Long::sum);
        used += canTake;
        return canTake;
    }

    /**
     * 尝试把缓冲区内容转存到外部（ME 网络）。
     *
     * <p><b>转存器只负责「尽力插入」，不负责记账</b>：它返回每种物品成功插入的数量，
     * 本类据此扣账。这个分工让「插入」这个必须碰 AE2 的动作留在适配层，
     * 而「扣多少账」这个容易出错的逻辑留在可测试的纯 JDK 层。</p>
     *
     * <p><b>防重复插入的关键</b>：只扣「实际插入成功的量」。
     * 若某物品插入返回 0，它就原样留在账上，下次 flush 再试 ——
     * 不会因为「试过了」就丢掉，也不会因为「试过了」就重复计一次。</p>
     *
     * @param sink 转存器；对每种物品返回成功插入的数量
     * @return 本次实际转存出去的物品明细（供日志），可能为空
     */
    public List<Flushed> flush(FlushSink sink) {
        Objects.requireNonNull(sink, "sink 不能为空");
        if (stored.isEmpty()) {
            return List.of();
        }

        // 先拷贝快照再遍历：sink 的实现可能（间接）触碰本对象，
        // 而且我们要在遍历中改 stored。
        List<Map.Entry<String, Long>> snapshot = new ArrayList<>(stored.entrySet());
        List<Flushed> flushed = new ArrayList<>();

        for (Map.Entry<String, Long> entry : snapshot) {
            String itemId = entry.getKey();
            long want = entry.getValue();
            if (want <= 0L) {
                continue;
            }
            long inserted;
            try {
                inserted = sink.insert(itemId, want);
            } catch (RuntimeException e) {
                // 一个物品转存失败不该连累其它物品。留在账上，下次再试。
                // 不在这里打日志：本类是纯 JDK，不依赖项目日志门面；
                // 由调用方（CoreCraftingRequester）在拿到结果后统一记录。
                continue;
            }
            if (inserted <= 0L) {
                continue;   // 网络满了 / 离线：原样留着
            }
            // 夹一次：转存器若返回超过期望（实现 bug），不能让它把账扣成负数或超扣。
            long actual = Math.min(inserted, want);
            stored.put(itemId, want - actual);
            if (want - actual <= 0L) {
                stored.remove(itemId);
            }
            used -= actual;
            flushed.add(new Flushed(itemId, actual));
        }

        if (stored.isEmpty()) {
            used = 0L;   // 防御性归零：避免累计误差
        }
        return List.copyOf(flushed);
    }

    /**
     * 转存器：把物品插进 ME 网络，返回<b>真正插入</b>的数量。
     *
     * <p>实现方（适配层）必须用 {@code Actionable.MODULATE}：本方法代表真实的物品移动，
     * 不是探测。若返回 {@code 0}，本类会认为「这次没进去」并保留账目。</p>
     */
    @FunctionalInterface
    public interface FlushSink {
        long insert(String itemId, long amount);
    }

    /** 一次成功转存记录。 */
    public record Flushed(String itemId, long amount) {
    }

    // ---------------------------------------------------------------------------------------
    // 视图与存档
    // ---------------------------------------------------------------------------------------

    /** 当前内容（不可变副本，按插入顺序）。 */
    public Map<String, Long> contents() {
        return Map.copyOf(stored);
    }

    /**
     * 导出为有序条目列表，供 NBT 落盘。
     *
     * <p>用 {@code List} 而不是直接 {@code Map}：NBT 的 compound 无序，
     * 而我们需要「同样的内容写出一致的字节」以便测试断言与 diff 阅读。</p>
     */
    public List<Entry> snapshot() {
        List<Entry> out = new ArrayList<>(stored.size());
        for (Map.Entry<String, Long> e : stored.entrySet()) {
            out.add(new Entry(e.getKey(), e.getValue()));
        }
        return List.copyOf(out);
    }

    /**
     * 从落盘条目恢复。
     *
     * <p><b>总容量超限时按顺序收下、后面的丢弃并报告</b>，而不是整体拒绝：
     * 整体拒绝会让一个被改过的存档导致全部缓冲物品消失（更糟）。
     * 调用方应把 {@code dropped} 非空的情况记成 ERROR —— 那是数据损坏的信号。</p>
     *
     * @param entries 条目（可为空）
     * @return 因容量不足而被丢弃的数量（{@code 0} = 全部恢复成功）
     */
    public long restore(List<Entry> entries) {
        if (entries == null || entries.isEmpty()) {
            return 0L;
        }
        long dropped = 0L;
        for (Entry e : entries) {
            if (e == null || e.itemId() == null || e.itemId().isBlank() || e.amount() <= 0L) {
                continue;   // 坏条目：跳过，不计入 dropped（它不是「放不下」）
            }
            long taken = accept(e.itemId(), e.amount());
            dropped += (e.amount() - taken);
        }
        return dropped;
    }

    /** 清空（仅诊断命令与测试用；正常路径靠 {@link #flush} 自然清空）。 */
    public void clear() {
        stored.clear();
        used = 0L;
    }

    /** 存档条目。 */
    public record Entry(String itemId, long amount) {
        public Entry {
            Objects.requireNonNull(itemId, "itemId 不能为空");
        }
    }

    /** 供日志：一行摘要。 */
    public String describe() {
        if (stored.isEmpty()) {
            return "空（0/" + capacity + "）";
        }
        return used + "/" + capacity + " 件：" + stored;
    }

    /** 供诊断：某物品当前缓冲量（没有则为 0）。 */
    public long amountOf(String itemId) {
        Long v = stored.get(itemId);
        return v == null ? 0L : v;
    }

    /** 供测试与诊断：内部一致性自检，返回问题描述列表（空 = 一致）。 */
    public List<String> selfCheck() {
        List<String> problems = new ArrayList<>();
        long sum = 0L;
        for (Map.Entry<String, Long> e : stored.entrySet()) {
            if (e.getValue() == null || e.getValue() <= 0L) {
                problems.add("非正数量残留：" + e.getKey() + "=" + e.getValue());
            } else {
                sum += e.getValue();
            }
        }
        if (sum != used) {
            problems.add("used=" + used + " 与实际求和=" + sum + " 不一致");
        }
        if (used > capacity) {
            problems.add("used=" + used + " 超过容量 " + capacity);
        }
        return List.copyOf(problems);
    }
}
