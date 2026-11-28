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
     * <p><b>M2-039：成本已接通数据包。</b>此前这里固定用 placeholderCosts
     * （flint x 1），数据包里的 costs 字段虽然被解析了却从未被支付流程使用 ——
     * 那等于成本数据化只做了一半。</p>
     *
     * <p><b>回退策略</b>：节点没写 costs 时仍回退到占位成本。
     * 理由：{@code costs: []} 是「免费」的合法表达，而「完全没写 costs 字段」
     * 与「写了空数组」在当前 Codec 下都会得到空列表，两者无法区分 ——
     * 若把空列表一律当免费，所有尚未配置成本的节点会瞬间全部免费。
     * 在校验器能区分这两种情况之前，宁可回退占位。</p>
     */
    private static Upgrade toUpgrade(UpgradeNode node) {
        int maxLevel = node.maxLevel();
        List<UpgradeCost> costs = resolveCosts(node, maxLevel);
        return Upgrade.of(node.id(), maxLevel, costs, node.enabled(), node.nameKey());
    }

    /**
     * 把数据包的 {@link dev.voidcore.logic.CostEntry} 展开成支付用的
     * {@link UpgradeCost} 列表。
     *
     * <p><b>标签展开在运行期做</b>：CostEntry 只存 ResourceLocation
     * （加载期用裸 JsonOps 拿不到注册表），真正的 TagKey 展开必须在服务端
     * 运行时进行 —— 本方法正是在运行时被调用的。</p>
     *
     * <p><b>展开失败的处理</b>：标签存在但没有任何物品加入时展开为空。
     * 此时绝不能返回空需求（那会变成免费升级），也不能返回空列表
     * （支付时账面 0 需求同样会成功）。做法是把整条成本表置空，
     * 于是 nextCost 返回 null、tryUpgrade 报「已满级」——
     * 玩家看到「买不了」而不是「免费买到」。</p>
     */
    private static List<UpgradeCost> resolveCosts(UpgradeNode node, int maxLevel) {
        List<dev.voidcore.logic.CostEntry> entries = node.costs();
        if (entries == null || entries.isEmpty()) {
            return placeholderCosts(maxLevel);
        }
        List<UpgradeCost> result = new ArrayList<>(entries.size());
        for (dev.voidcore.logic.CostEntry entry : entries) {
            List<net.minecraft.world.item.ItemStack> stacks =
                    entry.expand(ServerUpgradeAccess::tagMembers);
            if (stacks.isEmpty()) {
                VoidCore.LOGGER.error(
                        "node {} cost entry {} unresolvable; upgrade is unpurchasable",
                        node.id(), entry.describe());
                return List.of();
            }
            result.add(new UpgradeCost(stacks));
        }
        return List.copyOf(result);
    }

    /** 取某个物品标签的成员（运行期；注册表可用）。 */
    private static List<net.minecraft.world.item.Item> tagMembers(
            net.minecraft.tags.TagKey<net.minecraft.world.item.Item> tag) {
        var holders = net.minecraft.core.registries.BuiltInRegistries.ITEM.getTag(tag);
        if (holders.isEmpty()) {
            return List.of();
        }
        return holders.get().stream()
                .map(net.minecraft.core.Holder::value)
                .filter(item -> item != net.minecraft.world.item.Items.AIR)
                .toList();
    }

    /**
     * 占位成本：仅作为「节点未配置 costs」时的回退。
     * 一旦所有内置节点都配好 costs，本方法可以删除。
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
    public static java.util.Optional<UpgradeNode> node(@Nullable String id) {
        if (id == null) {
            return java.util.Optional.empty();
        }
        UpgradeTreeSnapshot snapshot = UpgradeTreeHolder.current();
        return snapshot == null ? java.util.Optional.empty() : snapshot.getNode(normalize(id));
    }
}
