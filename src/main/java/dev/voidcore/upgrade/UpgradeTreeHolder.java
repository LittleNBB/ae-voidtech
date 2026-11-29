package dev.voidcore.upgrade;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import org.jetbrains.annotations.Nullable;

import dev.voidcore.VoidCore;

/**
 * 服务端的「当前有效升级树」持有者 —— 即架构里的 <b>服务端 Access</b>。
 *
 * <h2>为什么需要它</h2>
 * 数据来源从 datapack registry 换成 {@code ResourceManager} 后（见
 * {@code docs/research/REGISTRY_RELOAD_EXPERIMENT.md}：原版 registry 不随 {@code /reload} 更新，
 * 且单个坏包会导致整个 registry 加载失败），必须有人保管「经过校验、当前生效」的那一份数据。
 *
 * <h2>生命周期（用户裁决的四条约束）</h2>
 * <ol>
 *   <li>{@code prepare()} 阶段构建<b>候选</b>快照，不碰当前快照</li>
 *   <li>{@code apply()} 阶段<b>校验通过才</b>原子替换</li>
 *   <li>重载失败 → 保留旧快照，<b>绝不先清空再尝试</b></li>
 *   <li>首次启动就没有有效快照 → 升级树功能<b>禁用</b>，不回退硬编码数据</li>
 * </ol>
 *
 * <h2>为什么用 {@link AtomicReference}</h2>
 * 快照本身不可变，替换的是引用。{@code AtomicReference} 让「读」与「换」都无锁且可见性正确 ——
 * 服务端主线程写、可能的多线程读（例如异步的判定缓存）不会看到半个状态。
 *
 * <p><b>没有静态可变字段以外的全局状态</b>：本类是唯一的持有者，
 * 且它明确区分「当前」与「候选」。{@code /reload} 失败时旧的继续服务。</p>
 */
public final class UpgradeTreeHolder {

    private UpgradeTreeHolder() {
    }

    /**
     * 当前有效快照。{@code null} = 还没有任何一次成功发布（启动即失败，或尚未加载）。
     *
     * <p>用 {@code null} 而不是「空快照」表达「没有」：空快照是一个合法状态
     * （数据包真的一个节点都没提供），两者语义不同。</p>
     */
    private static final AtomicReference<UpgradeTreeSnapshot> CURRENT = new AtomicReference<>(null);

    /**
     * generation 分配器。
     *
     * <p><b>为什么在 publish 的锁内分配</b>（用户裁决 §三.1）：generation 表达的是
     * 「发布顺序」，不是「构建顺序」。如果像早先那样在 {@code prepare} 阶段就取号，
     * 两个并发的重载可能「先取号的后发布」，客户端就会看到一个 generation 较小但内容更新的包，
     * 按「只接受更大 generation」的规则直接丢掉 —— 数据永远更新不了。</p>
     *
     * <p>所以在 {@link #publish} 里、持有 {@link #PUBLISH_LOCK} 时才取号并赋值，
     * 保证「谁先发布谁的号小」。</p>
     */
    private static final java.util.concurrent.atomic.AtomicLong GENERATION_SEQ =
            new java.util.concurrent.atomic.AtomicLong(0);

    /** 发布锁：generation 取号 + 快照换引用必须是一个原子动作。 */
    private static final Object PUBLISH_LOCK = new Object();

    /**
     * 发布一份**已校验**的快照，返回是否真的替换了。
     *
     * <p>调用点只有 {@link UpgradeNodeLoader#apply}，且那时已确认校验通过。</p>
     *
     * @param candidate 候选快照（不可变）
     * @return {@code true} 表示已替换；{@code false} 表示候选被拒（校验未过）
     */
    public static boolean publish(UpgradeTreeSnapshot candidate) {
        if (candidate == null) {
            VoidCore.LOGGER.error("[voidcore] 拒绝发布 null 快照");
            return false;
        }

        // 关键：**被隔离节点自身产生的错误不算致命**。
        //
        // 隔离的意义就是「把这个坏节点摘出去，让其余节点继续工作」
        // （docs/design/PREREQUISITE_MODEL.md §7.2）。如果隔离开了却还因为它的错误拒绝发布，
        // 那隔离就毫无意义 —— 一个第三方脏节点照样会拖垮整棵树。
        //
        // 所以这里只统计「不属于任何被隔离节点」的错误：
        // 那些错误来自仍然留在有效树里的节点，才是真正的致命问题（例如内置节点坏了）。
        List<UpgradeTreeValidator.Issue> fatal = candidate.errors().stream()
                .filter(issue -> !candidate.quarantined().containsKey(issue.nodeId()))
                .toList();

        if (!fatal.isEmpty()) {
            VoidCore.LOGGER.error("[voidcore] 升级树校验未通过（{} 个致命错误，另有 {} 个已隔离）"
                            + "，保留上一份有效快照。旧快照{}存在。",
                    fatal.size(),
                    candidate.errors().size() - fatal.size(),
                    current() == null ? "不" : "");
            for (UpgradeTreeValidator.Issue issue : fatal) {
                VoidCore.LOGGER.error("[voidcore]   [{}] {}", issue.code(), issue.message());
            }
            return false;
        }

        // 走到这里：要么没有错误，要么错误全部来自被隔离节点。
        //
        // 关键：generation 在这里（锁内）分配，而不是在 prepare 阶段。
        // 理由见 GENERATION_SEQ 的注释 —— 它表达的是「发布顺序」。
        UpgradeTreeSnapshot published;
        UpgradeTreeSnapshot previous;
        synchronized (PUBLISH_LOCK) {
            int generation = (int) (GENERATION_SEQ.incrementAndGet());
            published = candidate.withGeneration(generation);
            previous = CURRENT.getAndSet(published);
        }

        VoidCore.LOGGER.info("[voidcore] 升级树已发布：{} 个节点（generation {}）{}",
                published.validNodes().size(),
                published.generation(),
                previous == null ? "（首次）" : "（替换 generation " + previous.generation() + "）");
        if (!published.quarantined().isEmpty()) {
            VoidCore.LOGGER.warn("[voidcore] 已隔离 {} 个节点，其余节点正常工作",
                    published.quarantined().size());
        }

        // 发布成功 → 广播给在线玩家（用户裁决 §2 的严格顺序：
        // 构建 → 校验 → 原子发布 → 生成新 generation → 广播）。
        // 放在这里而不是调用方，是为了保证「发布成功」与「广播」不会有人漏掉一边。
        //
        // 注意：apply() 执行时服务器可能还不存在（首次加载早于 MinecraftServer 创建），
        // 此时 getCurrentServer() 为 null，broadcast 内部会安全跳过 —— 玩家登录时还会再发一次。
        try {
            dev.voidcore.upgrade.net.UpgradeTreeSyncSender.broadcastAfterPublish();
        } catch (Throwable t) {
            // 广播失败绝不能影响「已经发布成功」这个事实
            VoidCore.LOGGER.warn("[voidcore] 升级树广播失败（快照已发布，不影响服务端判定）：{}",
                    t.toString());
        }
        return true;
    }

    /** 当前有效快照；没有则 {@code null}。 */
    @Nullable
    public static UpgradeTreeSnapshot current() {
        return CURRENT.get();
    }

    /** 当前有效快照的 {@link Optional} 形式。 */
    public static Optional<UpgradeTreeSnapshot> currentOptional() {
        return Optional.ofNullable(CURRENT.get());
    }

    /**
     * 升级树功能当前是否可用。
     *
     * <p>GUI 打开升级树页面前必须查这个：为 {@code false} 时<b>拒绝打开升级树页面</b>并给出
     * 明确错误，而不是显示空白或回退硬编码（用户裁决 §3）。</p>
     */
    public static boolean isAvailable() {
        UpgradeTreeSnapshot snapshot = CURRENT.get();
        if (snapshot == null || snapshot.validNodes().isEmpty()) {
            return false;
        }
        // 与 publish 同一口径：只有「非隔离节点产生的错误」才算致命
        return snapshot.errors().stream()
                .noneMatch(issue -> !snapshot.quarantined().containsKey(issue.nodeId()));
    }

    /**
     * 清空当前快照。
     *
     * <p>调用时机只有两处：服务器停止（{@code ServerStoppedEvent}）、
     * 以及测试。**重载失败时不调用** —— 那是「保留旧快照」的场景。</p>
     */
    public static void clear() {
        UpgradeTreeSnapshot previous = CURRENT.getAndSet(null);
        if (previous != null) {
            VoidCore.LOGGER.info("[voidcore] 升级树快照已清空（原 generation {}）",
                    previous.generation());
        }
    }
}
