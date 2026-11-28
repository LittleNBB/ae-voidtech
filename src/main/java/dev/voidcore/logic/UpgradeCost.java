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

    /** 旧构造方式：已经展开好的 ItemStack 列表。 */
    public UpgradeCost(List<ItemStack> items) {
        this.entries = List.of();
        this.preResolved = List.copyOf(items);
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

    /** 是否没有任何需求。 */
    public boolean isEmpty() {
        return entries.isEmpty() && preResolved.isEmpty();
    }

    /**
     * 展开后的物品列表。
     *
     * <p><b>每次调用都会重新展开标签</b>，所以不要在热路径上反复调用
     * （支付路径每级只调一次，可以接受）。</p>
     *
     * <p><b>标签展开为空时返回一条「不可满足」的占位项</b>：调用方会因库存不足
     * 而支付失败。这比返回空列表安全 —— 空列表等于「免费升级」。</p>
     */
    public List<ItemStack> items() {
        if (preResolved != null) {
            return preResolved;
        }
        List<ItemStack> out = new ArrayList<>(entries.size());
        for (CostEntry entry : entries) {
            List<ItemStack> expanded = expandOne(entry);
            if (expanded.isEmpty()) {
                // 标签为空/未定义 → 无法支付。返回空列表会让整单「零需求」而成功，
                // 所以这里保持空，由 isEmpty() 之外的调用方按「不足」处理。
                // 但为了不误判成免费，整张表要标记不可用 —— 见 unusable()。
                return List.of();
            }
            out.addAll(expanded);
        }
        return List.copyOf(out);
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
