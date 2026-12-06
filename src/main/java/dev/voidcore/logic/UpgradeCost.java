package dev.voidcore.logic;

import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * 一级升级的材料需求（PLAN §5.5）。
 *
 * <p>只用 item + count：{@code ItemStack} 里 {@code getCount()} 是需求量，
 * **禁止**依赖 NBT / 数据组件做判定（便于背包与 ME 网络两种支付通道共用）。</p>
 *
 * <h2>M2-042：为什么改成「惰性展开」</h2>
 * <p>成本项现在可能是一个<b>物品标签</b>（如 {@code c:ingots/copper}），
 * 而标签内容<b>只有在服务端完全启动后才绑定完成</b>。实测证据：</p>
 * <pre>
 * AddReloadListenerEvent 阶段:  tag present=true  size=0   ← 内容还没绑定
 * ServerStartedEvent 之后:      tag present=true  size=1   ← 内容到位
 * </pre>
 *
 * <p>因此<b>不能在构建升级树时展开标签</b> —— 那时展开必然为空，
 * 而空展开会被判定为「不可支付」，导致所有用标签的成本全部失效。
 * 正确做法是把 {@link CostEntry} 原样留着，等到<b>真正支付时</b>再展开。</p>
 *
 * <p>这不改变对外的 {@link #items()} 语义：调用方仍然拿到已经解析好的
 * {@link ItemStack} 列表，只是解析时机从「建树时」推迟到「访问时」。</p>
 */
public final class UpgradeCost {

    /** 数据来源：优先用 entries（懒展开），否则用 items（已展开，供旧调用方与测试）。 */
    private final List<CostEntry> entries;
    private final List<ItemStack> preResolved;

    /** 旧构造方式：已经展开好的 ItemStack 列表。<b>同样会按物品聚合</b>（见 {@link #items()}）。 */
    public UpgradeCost(List<ItemStack> items) {
        this.entries = List.of();
        this.preResolved = List.copyOf(mergeByItem(items));
    }

    /**
     * 把物品列表按 {@link Item} 聚合成「每个物品一条需求」。
     *
     * <p>两条构造路径（懒展开 / 预展开）必须走同一套聚合规则，
     * 否则「从代码构造的成本」与「从数据包构造的成本」在重复物品上行为不一致 ——
     * 那种不一致只在特定整合包里才暴露，极难排查。</p>
     */
    private static List<ItemStack> mergeByItem(List<ItemStack> items) {
        java.util.Map<Item, Integer> merged = new java.util.LinkedHashMap<>();
        for (ItemStack stack : items) {
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            long sum = (long) merged.getOrDefault(stack.getItem(), 0) + stack.getCount();
            merged.put(stack.getItem(), (int) Math.min(Integer.MAX_VALUE, sum));
        }
        List<ItemStack> out = new ArrayList<>(merged.size());
        merged.forEach((item, count) -> out.add(new ItemStack(item, count)));
        return out;
    }

    private UpgradeCost(List<CostEntry> entries, boolean lazy) {
        this.entries = List.copyOf(entries);
        this.preResolved = null;
    }

    /**
     * 从数据包的 {@link CostEntry} 构造（**推荐**）。
     *
     * <p>展开推迟到 {@link #items()} 被调用时，那时服务端标签已绑定完成。</p>
     */
    public static UpgradeCost ofEntries(List<CostEntry> entries) {
        return new UpgradeCost(entries, true);
    }

    /** 空需求（例如只靠前置条件解锁的节点）。 */
    public static UpgradeCost free() {
        return new UpgradeCost(List.of());
    }

    /**
     * 是否没有任何需求。
     *
     * <p><b>{@code preResolved} 在懒展开路径下是 {@code null}</b>（构造器只在预展开路径赋值），
     * 所以这里必须先判空再问 {@code isEmpty()} —— 直接链式调用会让
     * {@code UpgradeCost.ofEntries(List.of())}（真正的免费节点）在
     * {@code canAffordNow} 里抛 NPE，而那正好是「免费节点不能买」这种最刺眼的表现。</p>
     */
    public boolean isEmpty() {
        return entries.isEmpty() && (preResolved == null || preResolved.isEmpty());
    }

    /**
     * 支付用的<b>需求视图</b>：每条需求 = 一组<b>等价候选物品</b> + <b>一个总数</b>。
     *
     * <p>与 {@link #items()} 的区别就是这一条：标签展开出的成员是<b>候选</b>，
     * 合计凑够 {@code count} 即算支付，而不是每个成员各要 {@code count}。
     * 具体物品（以及预展开的旧构造路径）是「只有一个候选」的退化情形。</p>
     *
     * <p><b>标签在访问时展开</b>：调用点一定在服务端运行时，那时
     * {@code registry.tags} 已绑定完成（见类注释 M2-042 的实测证据）。</p>
     *
     * <p><b>为什么不用 {@link #items()} 反过来推</b>：那个列表里同一标签的每个成员
     * 都带着<b>完整</b>需求量，成员数 > 1 时无法区分「N 个候选合起来要这么多」
     * 与「N 个物品各要这么多」—— 而这是什么，只有 {@link CostEntry#isTag()} 知道。
     * 所以判定必须回到成本项本身。</p>
     *
     * @return 需求列表；空列表 = 免费。<b>{@code null} = 解析不出（未知/空标签、
     *         未知物品），必须按「买不了」处理 —— 绝不当成零需求</b>
     */
    @Nullable
    public List<PaymentPlan.Need> needs() {
        if (preResolved != null) {
            // 预展开路径：构造时已按物品聚合，因此每个物品天然只有一条精确需求。
            List<PaymentPlan.Need> out = new ArrayList<>(preResolved.size());
            for (ItemStack stack : preResolved) {
                if (stack == null || stack.isEmpty()) {
                    return null;
                }
                out.add(PaymentPlan.item(itemIdOf(stack.getItem()), stack.getCount()));
            }
            return List.copyOf(out);
        }
        List<PaymentPlan.Need> out = new ArrayList<>(entries.size());
        for (CostEntry entry : entries) {
            List<ItemStack> expanded = expandOne(entry);
            if (expanded.isEmpty()) {
                // 未知物品 / 空标签 / 未定义标签：不可支付（不是免费）。
                return null;
            }
            List<String> ids = new ArrayList<>(expanded.size());
            for (ItemStack stack : expanded) {
                ids.add(itemIdOf(stack.getItem()));
            }
            out.add(entry.isTag()
                    ? PaymentPlan.anyOf(ids, entry.count())      // 候选合计 count 个
                    : PaymentPlan.item(ids.get(0), entry.count())); // 唯一候选，精确数量
        }
        return List.copyOf(out);
    }

    private static String itemIdOf(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).toString();
    }

    /**
     * 展开后的物品列表，<b>同一物品已聚合成一条</b>。
     *
     * <p><b>每次调用都会重新展开标签</b>，所以不要在热路径上反复调用
     * （支付路径每级只调一次，可以接受）。</p>
     *
     * <p><b>标签展开为空时返回空列表</b>：调用方会因库存不足而支付失败。
     * 这比返回空列表安全 —— 空列表等于「免费升级」。见 {@link #unusable()}。</p>
     *
     * <h2>为什么必须聚合（阶段 3 / M-2B-3）</h2>
     * <p>标签展开会产出多个 {@code ItemStack}，而**不同成本项可能展开出同一个物品**。
     * 例如某个节点同时要 {@code c:gems/diamond ×40} 和 {@code minecraft:diamond ×10}，
     * 或者两个 tag 在整合包里存在交集。</p>
     *
     * <p>不聚合的后果是<b>静默的账目错误</b>：</p>
     * <ul>
     *   <li>预检阶段对每个 {@code ItemStack} 单独 {@code SIMULATE(10)} ——
     *       库存 40 时两次都通过，于是认为「够付 50」，**实际不够**；</li>
     *   <li>扣款阶段第一次扣走 40，第二次只扣到 0，于是<b>部分扣款</b>，
     *       触发回滚，玩家看到「材料不足」但库存已被动过（回滚可能失败）。</li>
     * </ul>
     *
     * <p>聚合之后，「这个物品总共要多少」是一个数，预检和扣款都只需要问一次。</p>
     *
     * <p><b>聚合是按物品身份（{@code Item}）而非 {@code ItemStack.equals}</b>：
     * 不同 count 的同一个物品必须合并；而带 NBT 组件差异的物品在本模组里不出现
     * （成本只声明 item 或 tag，不带组件），所以不需要更细的键。</p>
     */
    public List<ItemStack> items() {
        if (preResolved != null) {
            return preResolved;   // 构造时已聚合
        }
        List<ItemStack> raw = new ArrayList<>(entries.size());
        for (CostEntry entry : entries) {
            List<ItemStack> expanded = expandOne(entry);
            if (expanded.isEmpty()) {
                // 标签为空/未定义 → 无法支付。返回空列表会让整单「零需求」而成功，
                // 所以这里保持空，由调用方按「不足」处理。
                // 但为了不误判成免费，整张表要标记不可用 —— 见 unusable()。
                return List.of();
            }
            raw.addAll(expanded);
        }
        return List.copyOf(mergeByItem(raw));
    }

    /**
     * 这张成本表是否因标签无法展开而<b>不可用</b>。
     *
     * <p>为 {@code true} 时调用方应视为「买不了」，而不是「免费」。</p>
     */
    public boolean unusable() {
        if (preResolved != null) {
            return false;
        }
        for (CostEntry entry : entries) {
            if (expandOne(entry).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /** 原始成本项（未展开）；链路诊断用。 */
    public List<CostEntry> entries() {
        return entries;
    }

    private static List<ItemStack> expandOne(CostEntry entry) {
        if (entry.isTag()) {
            TagKey<Item> key = entry.tagKey();
            var named = BuiltInRegistries.ITEM.getTag(key);
            if (named.isEmpty()) {
                return List.of();
            }
            List<ItemStack> stacks = new ArrayList<>();
            for (Holder<Item> holder : named.get()) {
                Item item = holder.value();
                if (item != Items.AIR) {
                    stacks.add(new ItemStack(item, entry.count()));
                }
            }
            return stacks;
        }
        Item item = BuiltInRegistries.ITEM.get(entry.item());
        if (item == null || item == Items.AIR) {
            return List.of();
        }
        return List.of(new ItemStack(item, entry.count()));
    }

    /** 供日志/提示。 */
    public String describe() {
        if (preResolved != null) {
            return Payments.describe(preResolved);
        }
        StringBuilder sb = new StringBuilder();
        for (CostEntry e : entries) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(e.describe());
        }
        return sb.toString();
    }

    @Nullable
    public static UpgradeCost ofNullable(List<CostEntry> entries) {
        return entries == null || entries.isEmpty() ? null : UpgradeCost.ofEntries(entries);
    }
}
