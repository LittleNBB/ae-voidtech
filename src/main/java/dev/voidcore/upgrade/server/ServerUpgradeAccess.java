package dev.voidcore.upgrade.server;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.jetbrains.annotations.Nullable;

import dev.voidcore.VoidCore;
import dev.voidcore.logic.Upgrade;
import dev.voidcore.logic.UpgradeCost;
import dev.voidcore.upgrade.UpgradeNode;
import dev.voidcore.upgrade.UpgradeTreeHolder;
import dev.voidcore.upgrade.UpgradeTreeSnapshot;

/**
 * 服务端的升级树访问入口 —— 架构里的 **服务端 Access**。
 *
 * <h2>它解决什么问题</h2>
 * 迁移前，业务代码直接调 {@code UpgradeTree.byId(...)} / {@code UpgradeTree.all()}，
 * 背后是 `UpgradeTree.createNodes()` 的**硬编码表**。数据驱动之后，
 * 「当前有效的升级树」只存在于 {@link UpgradeTreeHolder}，且会随 `/reload` 整份替换。
 *
 * <p>本类是业务代码唯一应当使用的查询入口：<b>每次都从 holder 取当前快照</b>，
 * 因此永远读到最新的那一份，不会出现「改了 JSON 但核心还在按旧表算」。</p>
 *
 * <h2>为什么不直接暴露 {@link UpgradeTreeSnapshot}</h2>
 * 快照里是 {@link UpgradeNode}（纯数据包定义：拓扑、前置、等级上限、note），
 * 而业务侧还需要**成本表**与**显示名 key** —— 那些是 {@link Upgrade} 的职责
 * （用户裁决：两个 record 暂不合并）。
 *
 * <p>所以本类做一层**适配**：以 {@link UpgradeNode} 为权威（有哪些节点、上限多少），
 * 再用 {@link Upgrade#of} 把成本表挂上去。成本表暂时仍来自
 * `UpgradeTree.createNodes()` 的占位值 —— 那是下一步的事，
 * 但**节点的存在性与等级上限已经由数据包决定**。</p>
 *
 * <h2>线程</h2>
 * 只在服务端逻辑线程调用。{@link UpgradeTreeHolder#current()} 本身是线程安全的。
 */
public final class ServerUpgradeAccess {

    private ServerUpgradeAccess() {
    }

    /**
     * 当前是否有一份可用的升级树。
     *
     * <p>业务侧在做任何升级相关操作前应当先问这个：为 {@code false} 时
     * 升级功能整体停用（用户裁决：首次启动就失败时禁用，不回退硬编码）。</p>
     */
    public static boolean isAvailable() {
        return UpgradeTreeHolder.isAvailable();
    }

    /** 当前快照；没有则 {@code null}。 */
    @Nullable
    public static UpgradeTreeSnapshot snapshot() {
        return UpgradeTreeHolder.current();
    }

    /**
     * 当前全部可用节点（已转成业务侧使用的 {@link Upgrade}）。
     *
     * <p>顺序稳定（按 id 排序），但**位置不构成身份**：调用方要按 id 查找，
     * 不要假设某个节点永远在下标 N。</p>
     */
    public static List<Upgrade> all() {
        UpgradeTreeSnapshot snapshot = UpgradeTreeHolder.current();
        if (snapshot == null) {
            return List.of();
        }

        // 按 generation 缓存：CoreData.get 由 ContainerData 驱动，每 tick 可能被调用多次，
        // 而本方法要排序 + 逐节点构造 Upgrade。不快存的话，每次同步都是几十个对象分配。
        //
        // 缓存键用 generation 而不是「快照对象同一性」：generation 在每次成功发布时递增
        // （见 UpgradeTreeHolder.GENERATION_SEQ），所以它就是「这份数据变没变」的准确指纹。
        Cached cached = CACHE.get();
        if (cached != null && cached.generation() == snapshot.generation()) {
            return cached.nodes();
        }

        List<UpgradeNode> sorted = new ArrayList<>(snapshot.validNodes());
        // 按 id 排序：两端（服务端 CoreData 与客户端 visibleNodes）必须用同一规则，
        // 否则「槽位号 → 节点」的映射会对不上（第 5 步迁移里的关键不变量）。
        sorted.sort(java.util.Comparator.comparing(UpgradeNode::id));

        List<Upgrade> out = new ArrayList<>(sorted.size());
        for (UpgradeNode node : sorted) {
            out.add(toUpgrade(node));
        }
        List<Upgrade> result = List.copyOf(out);
        CACHE.set(new Cached(snapshot.generation(), result));
        return result;
    }

    /** 缓存条目：generation + 该代对应的不可变节点列表。 */
    private record Cached(int generation, List<Upgrade> nodes) {
    }

    /**
     * 单槽缓存。用 {@link java.util.concurrent.atomic.AtomicReference} 而不是锁：
     * 最坏情况是两个线程各算一遍（结果相同），比加锁更便宜。
     */
    private static final java.util.concurrent.atomic.AtomicReference<Cached> CACHE =
            new java.util.concurrent.atomic.AtomicReference<>(null);

    /** 按 id 查节点；未知 / 不可用返回 {@code null}。 */
    @Nullable
    public static Upgrade byId(@Nullable String id) {
        if (id == null) {
            return null;
        }
        UpgradeTreeSnapshot snapshot = UpgradeTreeHolder.current();
        if (snapshot == null) {
            return null;
        }
        // 快照里的 id 是裸名（本命名空间），但调用方可能传 "voidcore:bandwidth"。
        String key = normalize(id);
        return snapshot.getNode(key).map(ServerUpgradeAccess::toUpgrade).orElse(null);
    }

    /**
     * 把外部传来的 id 规范成快照里的键。
     *
     * <p>接受两种写法：裸名 {@code "bandwidth"}，以及带本模组命名空间的
     * {@code "voidcore:bandwidth"}（后者来自 {@code ResourceLocation}）。其它命名空间原样保留，
     * 查不到就是查不到。</p>
     */
    static String normalize(String id) {
        String lower = id.toLowerCase(java.util.Locale.ROOT);
        String prefix = VoidCore.MODID + ":";
        return lower.startsWith(prefix) ? lower.substring(prefix.length()) : lower;
    }

    /**
     * 节点是否处于「已登记但不可购买」状态。
     *
     * <p>{@code enabled == false} 的节点参与拓扑、不进购买与效果计算
     * （`UPGRADE_TREE_GRAPH_DESIGN.md` §5.0.4）。快照本身已排除被隔离节点，
     * 但禁用节点仍可能在 validNodes 里（它们是合法定义，只是不启用）。</p>
     */
    public static boolean isLocked(@Nullable Upgrade upgrade) {
        return upgrade == null || !upgrade.enabled();
    }

    /** 按 id 判锁定；未知 id 也视为锁定。 */
    public static boolean isLocked(@Nullable String id) {
        return isLocked(byId(id));
    }

    /**
     * 把 {@link UpgradeNode} 适配成业务侧使用的 {@link Upgrade}。
     *
     * <p><b>成本表来自哪里</b>：目前仍取 {@code UpgradeTree} 的占位成本
     * （{@code flint × 1}），因为成本尚未数据化。节点<b>存在性</b>与
     * <b>等级上限</b>已经由数据包决定 —— 这是本步的目标。
     * 成本数据化是后续独立的一步（`UpgradeCost` 含 {@code ItemStack}，需要 `RegistryOps`）。</p>
     */
    private static Upgrade toUpgrade(UpgradeNode node) {
        int maxLevel = node.maxLevel();
        List<UpgradeCost> costs = placeholderCosts(maxLevel);
        return Upgrade.of(node.id(), maxLevel, costs, node.enabled(), node.nameKey());
    }

    /**
     * 占位成本：与迁移前 {@code UpgradeTree.createNodes()} 的行为保持一致。
     *
     * <p>保持不变的理由：本步只换「数据来源」，**不改数值平衡**
     * （用户裁决 §五：不改变升级成本和效果计算公式）。
     * 成本数据化时连同数值一起调整。</p>
     */
    private static List<UpgradeCost> placeholderCosts(int maxLevel) {
        return dev.voidcore.logic.UpgradeTree.placeholderCostsForMigration(maxLevel);
    }

    /** 当前快照的一行摘要（命令/日志用）。 */
    public static String describe() {
        UpgradeTreeSnapshot snapshot = UpgradeTreeHolder.current();
        if (snapshot == null) {
            return "升级树：不可用（没有已发布的快照）";
        }
        return String.format("升级树：generation=%d，节点=%d，隔离=%d",
                snapshot.generation(), snapshot.validNodes().size(),
                snapshot.quarantined().size());
    }

    /** 按 id 取原始数据节点（GUI/诊断需要拓扑信息时用）。 */
    public static Optional<UpgradeNode> node(@Nullable String id) {
        if (id == null) {
            return Optional.empty();
        }
        UpgradeTreeSnapshot snapshot = UpgradeTreeHolder.current();
        return snapshot == null ? Optional.empty() : snapshot.getNode(normalize(id));
    }
}
