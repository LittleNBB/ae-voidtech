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
     * 发布成功后的广播 hook。由组合入口在启动时注入，使本类不再直接依赖网络层。
     *
     * <p>{@code null} 表示尚未注入（例如纯单测）：发布本身照常完成，只是不广播。</p>
     */
    @Nullable
    private static volatile Runnable postPublishBroadcastHook;

    /**
     * 注入「发布成功后广播」的窄 hook（只此一个动作，不是通用事件框架）。
     *
     * @param hook 广播动作；{@code null} 表示清除
     */
    public static void setPostPublishBroadcastHook(@Nullable Runnable hook) {
        postPublishBroadcastHook = hook;
    }

    /**
     * 发布一份**已校验**的快照，返回是否真的替换了。
     *
     * <p>调用点只有 {@link UpgradeNodeLoader#apply}，且那时已确认校验通过。</p>
     *
     * <p><b>已有有效树时的整次拒发</b>（所有者裁决）：只要当前存在已发布的有效快照，
     * 候选快照上的任何校验错误或隔离节点都会拒绝本次发布，保留当前快照实例与 generation
     * 不变。首次加载（没有有效快照）继续沿用原有的 fatalErrors 判定，不在本方法内改变
     * 首次加载行为。</p>
     *
     * @param candidate 候选快照（不可变）
     * @return {@code true} 表示已替换；{@code false} 表示候选被拒
     */
    public static boolean publish(UpgradeTreeSnapshot candidate) {
        if (candidate == null) {
            VoidCore.LOGGER.error("[voidcore] 拒绝发布 null 快照");
            return false;
        }

        UpgradeTreeSnapshot existing = CURRENT.get();
        boolean previousValid = isValidTree(existing);
        boolean candidateHasErrors = !candidate.ok() || !candidate.quarantined().isEmpty();

        // 已有有效快照时，候选的任何校验错误或隔离都让整次重载失败：
        // 保留旧快照与 generation，绝不递增代数。
        if (previousValid && candidateHasErrors) {
            VoidCore.LOGGER.error("[voidcore] 升级树重载被拒绝：候选存在 {} 个校验错误 / {} 个隔离节点，"
                            + "保留现有快照 generation {}（不递增）。",
                    candidate.errors().size(), candidate.quarantined().size(),
                    existing.generation());
            logCandidateDiagnostics(candidate);
            return false;
        }

        // 判据由 UpgradeTreeSnapshot 统一提供（isAvailable 共用同一条规则）：
        // 只有「不属于任何被隔离节点」的错误才是真正的致命问题（例如内置节点坏了）。
        // 保留给首次加载（尚无有效快照）与直接调用方使用。
        List<UpgradeTreeValidator.Issue> fatal = candidate.fatalErrors();

        if (!fatal.isEmpty()) {
            VoidCore.LOGGER.error("[voidcore] 升级树校验未通过（{} 个致命错误，另有 {} 个已隔离）"
                            + "，保留上一份有效快照。旧快照{}存在。",
                    fatal.size(),
                    candidate.errors().size() - fatal.size(),
                    existing == null ? "不" : "");
            for (UpgradeTreeValidator.Issue issue : fatal) {
                VoidCore.LOGGER.error("[voidcore]   [{}] {}", issue.code(), issue.message());
            }
            // 被隔离节点的错误与隔离原因同样属于被拒候选；全部输出，避免只留在对象里。
            logCandidateDiagnostics(candidate, fatal);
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
            for (java.util.Map.Entry<String, String> entry : published.quarantined().entrySet()) {
                VoidCore.LOGGER.warn("[voidcore]   [ISOLATED] 节点={} 原因={}",
                        entry.getKey(), entry.getValue());
            }
        }

        // 发布成功 → 广播给在线玩家（用户裁决 §2 的严格顺序：
        // 构建 → 校验 → 原子发布 → 生成新 generation → 广播）。
        // 放在这里而不是调用方，是为了保证「发布成功」与「广播」不会有人漏掉一边。
        // 广播动作由组合入口通过窄 hook 注入，本类不直接依赖网络层。
        //
        // 注意：apply() 执行时服务器可能还不存在（首次加载早于 MinecraftServer 创建），
        // 此时注入的广播实现会安全跳过 —— 玩家登录时还会再发一次。
        Runnable broadcastHook = postPublishBroadcastHook;
        if (broadcastHook != null) {
            try {
                broadcastHook.run();
            } catch (Throwable t) {
                // 广播失败绝不能影响「已经发布成功」这个事实
                VoidCore.LOGGER.warn("[voidcore] 升级树广播失败（快照已发布，不影响服务端判定）：{}",
                        t.toString());
            }
        }
        return true;
    }

    /** 当前有效快照；没有则 {@code null}。 */
    @Nullable
    public static UpgradeTreeSnapshot current() {
        return CURRENT.get();
    }

    /**
     * 该快照是否可作为「已有有效树」用于整次拒发判断。
     *
     * <p>与 {@link #isAvailable()} 同一口径：非空、至少有一个有效节点且没有致命错误。
     * 首次加载失败、空快照或全部隔离后的空快照不算有效树。</p>
     */
    static boolean isValidTree(@Nullable UpgradeTreeSnapshot snapshot) {
        return snapshot != null
                && !snapshot.validNodes().isEmpty()
                && !snapshot.hasFatalErrors();
    }

    /**
     * 输出候选快照中的全部校验错误与隔离明细。
     *
     * <p>参数 {@code alreadyLogged} 用于首次加载的 fatal 分支避免重复打印同一条 fatal 错误，
     * 但仍会补全其余错误与隔离原因。</p>
     */
    private static void logCandidateDiagnostics(UpgradeTreeSnapshot candidate) {
        logCandidateDiagnostics(candidate, List.of());
    }

    private static void logCandidateDiagnostics(UpgradeTreeSnapshot candidate,
                                                List<UpgradeTreeValidator.Issue> alreadyLogged) {
        for (UpgradeTreeValidator.Issue issue : candidate.errors()) {
            if (alreadyLogged.contains(issue)) {
                continue;
            }
            boolean quarantined = issue.nodeId() != null
                    && candidate.quarantined().containsKey(issue.nodeId());
            VoidCore.LOGGER.error("[voidcore]   [{}] 节点={} 已隔离={} {}",
                    issue.code(), issue.nodeId(), quarantined, issue.message());
        }
        for (java.util.Map.Entry<String, String> entry : candidate.quarantined().entrySet()) {
            VoidCore.LOGGER.error("[voidcore]   [ISOLATED] 节点={} 原因={}",
                    entry.getKey(), entry.getValue());
        }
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
        return isValidTree(CURRENT.get());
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
