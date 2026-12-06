package dev.voidcore.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.ToIntFunction;

import org.jetbrains.annotations.Nullable;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import dev.voidcore.logic.CostEntry;
import dev.voidcore.modifier.FactorRegistry;
import dev.voidcore.upgrade.UpgradeNode;
import dev.voidcore.upgrade.client.TreeNodeState.NodeState;

/**
 * 升级节点「详情」的<b>只读数据投影</b>：节点名、状态、材料与前置条目。
 *
 * <h2>它是哪一层</h2>
 * <p>本类只把已有的判定结果与数据包定义翻译成<b>可渲染的数据</b>，不画任何像素、
 * 不做布局、不缓存、不写任何状态。绘制（配色、行高、图标槽、按钮、tooltip 排版）
 * 全部属于 {@code UpgradeTreeScreen} 与 {@code VoidPalette} 的职责。</p>
 *
 * <h2>数据来源</h2>
 * <ol>
 *   <li>显示文案来自本地化资源以及节点、物品和标签定义。</li>
 *   <li><b>不改动判定</b>：状态、前置进度、是否入队都是入参，本类只读不写；
 *       判定口径仍由 {@link TreeNodeState} 与服务端 {@code UpgradeUnlockEvaluator} 负责。</li>
 *   <li><b>不猜客户端存储</b>：材料只从节点的 {@code singleCost()} 派生，
 *       不读背包 / ME / 队列快照，因此<b>绝不</b>声称「材料已备齐」。</li>
 * </ol>
 *
 * <p><b>为什么用 {@link ToIntFunction} 而不是传 {@code UpgradeTreeMenu}</b>：
 * 「某节点几级」是这一层唯一需要的玩家状态查询。收成一个函数之后，本类不依赖菜单、
 * 屏幕或布局，调用方换任何状态来源都不必改这里（与 {@link TreeNodeState} 同一取向）。</p>
 */
final class UpgradeNodeDetails {

    /**
     * 前置条目里「已满足」的行首标记。
     *
     * <p>写成常量而不是散在字符串里：标记是渲染契约的一部分，
     * 想换成图标或空字符串时只改这一处，不会漏掉某个分支。</p>
     */
    static final String MARK_MET = "✓ ";

    /** 前置条目里「未满足」的行首标记（与 {@link #MARK_MET} 成对）。 */
    static final String MARK_MISSING = "✗ ";

    /** 状态后缀分隔符（状态 + 入队标记共用一行时使用）。 */
    private static final String STATUS_SEPARATOR = " · ";

    /** 原版物品标签名的 key 前缀（{@code tag.item.<namespace>.<path 的 / 换成 .>}）。 */
    private static final String TAG_NAME_KEY_PREFIX = "tag.item.";

    private UpgradeNodeDetails() {
    }

    /** 一行前置条目。{@code nodeId} 非空时渲染层可以据此跳转到该节点。 */
    record Row(Component text, Tone tone, @Nullable String nodeId) {
    }

    /**
     * 一条材料需求。
     *
     * @param icon    图标物品（<b>数量恒为 1</b>；需求量在 {@link #caption} 里，
     *                不能靠 {@code stack.getCount()} 表达 —— 成本上限 2304 远超
     *                {@code ItemStack} 的 99）。标签时这只是<b>其中一个样本</b>。
     * @param caption 一行本地化文字：物品名 × 数量；标签则是「任意 <标签名> × 数量」。
     * @param tooltip 悬停用的精确 id：物品是 {@code namespace:path}，
     *                标签是 {@code #namespace:path}（标签 id 必须能一眼看到，否则「任意 X」无法核对）。
     */
    record Material(ItemStack icon, Component caption, Component tooltip) {
    }

    /**
     * 整个详情面板的数据。
     *
     * @param status       状态文案（已购买 / 前置已满足 / 未解锁 / 不可用，可能带「已入队」）
     * @param material     {@code null} 表示<b>没有材料需求</b>，此时渲染层用
     *                     {@code gui.voidcore.cost.free}；非 {@code null} 时即便节点已购买也照常给出
     * @param requirements 前置与解释条目，<b>已购买时同样给出</b>（玩家仍需要看到它靠什么解锁）
     */
    record Detail(Component status, @Nullable Material material, List<Row> requirements) {

        Detail {
            requirements = requirements == null ? List.of() : List.copyOf(requirements);
        }
    }

    /** 条目的语气。渲染层据此选颜色；本层不决定任何色值。 */
    enum Tone {
        /** 弱化：说明性的、不构成阻塞的信息（如「该节点未启用」）。 */
        MUTED,
        /** 普通：只是信息，没有达成/未达成的含义（如时代标签本身）。 */
        NORMAL,
        /** 已满足。 */
        MET,
        /** 未满足 / 阻塞。 */
        MISSING
    }

    /**
     * 节点显示名：沿用既有的 {@code voidcore.upgrade.<id>.name}，缺失时回落到<b>裸 id</b>。
     *
     * <p>回落而不是抛异常或显示 lang key：数据包作者新增节点时通常会漏翻，
     * 那时界面上出现 {@code capbr_1} 至少还能让人对上 JSON；出现
     * {@code voidcore.upgrade.capbr_1.name} 只会被当成 bug。</p>
     */
    static Component name(UpgradeNode node) {
        Objects.requireNonNull(node, "node");
        return Component.translatableWithFallback(node.nameKey() + ".name", node.id());
    }

    /**
     * 生成详情数据。
     *
     * @param node    被查看节点（非 {@code null}）
     * @param state   已经算好的视觉状态（{@code null} 按「不可用」处理，读路径不抛异常）
     * @param era     当前时代（客户端近似值，调用方每帧算一次）
     * @param queued  该节点是否已在自动研究队列里
     * @param levelOf 「nodeId → 等级」，查不到<b>必须返回 0</b>；{@code null} 视为全 0
     * @param lookup  「nodeId → 节点定义」，查不到返回 {@code null}；
     *                用于把候选前置的 id 换成显示名，缺失时行内直接显示裸 id
     */
    static Detail describe(UpgradeNode node,
                           NodeState state,
                           int era,
                           boolean queued,
                           ToIntFunction<String> levelOf,
                           Function<String, UpgradeNode> lookup) {
        Objects.requireNonNull(node, "node");
        ToIntFunction<String> levels = levelOf == null ? id -> 0 : levelOf;

        List<Row> rows = new ArrayList<>();

        // ① 时代：节点声明了时代就说明它属于哪一代；未达时用 MISSING 指出这就是阻塞原因。
        //    时代入口豁免（与服务端判定器一致）：它是打开那道门的钥匙，不能被自己挡住。
        if (node.era() != null) {
            boolean eraOk = node.isEraEntry() || era >= node.eraRank();
            rows.add(new Row(Component.translatable("gui.voidcore.tree.ui.era", node.eraRank()),
                    eraOk ? Tone.NORMAL : Tone.MISSING, null));
        }

        // ② 禁用：enabled=false 参与拓扑但不参与购买，语义上**不是**「已完成」。
        if (!node.enabled()) {
            rows.add(new Row(Component.translatable("gui.voidcore.tree.blocked.disabled"),
                    Tone.MUTED, null));
        }
        // ModifierCollector 当前仍以固定值计算联系度上限。
        if (node.effects().stream().anyMatch(effect -> FactorRegistry.CONTACT_CAP_BONUS.equals(effect.factorId()))) {
            rows.add(new Row(Component.translatable("gui.voidcore.tree.effect.contact_cap_pending"),
                    Tone.MUTED, null));
        }

        // ③ 排除条件：只报**已成立**的那些 —— 未成立时它不影响任何事，列出来只会让人以为有门槛。
        //    行上带 nodeId，渲染层可以让玩家跳到那个「把门关上」的节点。
        for (String notId : node.notNodes()) {
            if (levels.applyAsInt(notId) >= 1) {
                Component text = Component.empty()
                        .append(Component.translatable("gui.voidcore.tree.blocked.not"))
                        .append(" ")
                        .append(nameOf(notId, lookup));
                rows.add(new Row(text, Tone.MISSING, notId));
            }
        }

        // ④ 前置条件：走 effectiveGroups()，于是 all / any / N-of-M 只有一条路径。
        //    每组先给一行「已完成 s · 需 r/t」，再逐个列出候选：
        //    组头说明「还差几个」，候选行说明「差哪一个」。
        for (UpgradeNode.PrereqGroup group : node.effectiveGroups()) {
            int satisfied = 0;
            for (String candidate : group.nodes()) {
                if (levels.applyAsInt(candidate) >= 1) {
                    satisfied++;
                }
            }
            boolean groupMet = satisfied >= group.minRequired();
            rows.add(new Row(Component.translatable("gui.voidcore.tree.ui.group",
                    satisfied, group.minRequired(), group.nodes().size()),
                    groupMet ? Tone.MET : Tone.MISSING, null));

            for (String candidate : group.nodes()) {
                boolean done = levels.applyAsInt(candidate) >= 1;
                Component text = Component.literal(done ? MARK_MET : MARK_MISSING)
                        .append(nameOf(candidate, lookup));
                rows.add(new Row(text, done ? Tone.MET : Tone.MISSING, candidate));
            }
        }

        return new Detail(statusOf(state, queued), materialOf(node), rows);
    }

    /**
     * 状态文案。
     *
     * <p>「已购买」复用既有的 {@code gui.voidcore.upgrade.max}，不新造一个同义 key ——
     * 同一个状态在树 tooltip 与详情面板里必须是同一句话。</p>
     *
     * <p><b>入队标记覆盖除「已购买 / 不可用」以外的全部状态</b>：
     * {@code handleAdd} 允许把<b>锁定</b>节点先入队等前置（所以 LOCKED 必须显示「已入队」，
     * 否则玩家排了队却看不到它）；{@code MAXED} 留在队列里只是等待出队，
     * 再说「已入队」会让人以为还有下一步动作；{@code UNREACHABLE} 进不了队列，
     * 显示它等于骗人。</p>
     */
    static Component statusOf(@Nullable NodeState state, boolean queued) {
        NodeState effective = state == null ? NodeState.UNREACHABLE : state;
        Component base = switch (effective) {
            case MAXED -> Component.translatable("gui.voidcore.upgrade.max");
            case LOCKED -> Component.translatable("gui.voidcore.tree.ui.status.locked");
            case UNREACHABLE -> Component.translatable("gui.voidcore.tree.ui.status.unavailable");
            // 「前置已满足」只描述门槛，**不**声称材料够 —— 材料由服务端支付路径说了算。
            case PURCHASABLE, UNLOCKED -> Component.translatable("gui.voidcore.tree.ui.status.ready");
        };
        boolean queuedVisible = effective != NodeState.MAXED && effective != NodeState.UNREACHABLE;
        if (queued && queuedVisible) {
            return Component.empty().append(base).append(STATUS_SEPARATOR)
                    .append(Component.translatable("gui.voidcore.tree.ui.queued"));
        }
        return base;
    }

    /**
     * 材料：{@code null} = 无需材料（纯前置 / 解锁类节点）。
     *
     * <p>只读 {@link UpgradeNode#singleCost()}：Phase 3 之后节点一次性购买，
     * 下标 0 就是唯一一份价格；读 {@code costs} 列表再自己挑会让「只取第一项」
     * 这条规则出现第二个实现。</p>
     */
    @Nullable
    private static Material materialOf(UpgradeNode node) {
        CostEntry cost = node.singleCost();
        return cost == null ? null : materialOf(cost);
    }

    private static Material materialOf(CostEntry cost) {
        int count = cost.count();
        if (cost.isTag()) {
            ResourceLocation tagId = cost.tag();
            // The common tags used by the built-in tree have terminal-specific translations.
            String path = tagId.getNamespace() + "." + tagId.getPath().replace('/', '.');
            Component fallback = Component.translatableWithFallback(TAG_NAME_KEY_PREFIX + path, "#" + tagId);
            Component tagName = Component.translatableWithFallback(
                    "gui.voidcore.tree.ui.material_tag." + path, fallback.getString());
            Component caption = Component.translatable("gui.voidcore.tree.ui.material",
                    Component.translatable("gui.voidcore.tree.ui.tag", tagName), count);
            Component tip = Component.translatable("gui.voidcore.tree.ui.material_tag_tip", "#" + tagId);
            return new Material(tagSampleIcon(cost), caption, tip);
        }

        ResourceLocation itemId = cost.item();
        // 类型上 itemId 可空，但 CostEntry 的构造器保证 item / tag 恰好给一个；这里只做诚实兜底。
        String itemText = itemId == null ? "" : itemId.toString();
        ItemStack icon = itemStackOf(itemId);
        // 物品名用栈自身的显示名（已本地化）；物品没注册时退回精确 id，不显示空白。
        Component itemName = icon.isEmpty() ? Component.literal(itemText) : icon.getHoverName();
        Component caption = Component.translatable("gui.voidcore.tree.ui.material", itemName, count);
        return new Material(icon, caption, Component.literal(itemText));
    }

    /**
     * 标签的图标：<b>随便取一个成员做样本</b>。
     *
     * <p>这不是「该标签就是这件物品」的断言，只是让玩家有个能认的图案；
     * 数量恒为 1，需求数量在 caption 里。标签为空（未绑定 / 无成员）时返回
     * {@link ItemStack#EMPTY}，由渲染层画空槽，绝不 fallback 成某个具体物品。</p>
     */
    private static ItemStack tagSampleIcon(CostEntry cost) {
        TagKey<Item> key = cost.tagKey();
        if (key == null) {
            return ItemStack.EMPTY;
        }
        var named = BuiltInRegistries.ITEM.getTag(key);
        if (named.isEmpty()) {
            return ItemStack.EMPTY;
        }
        for (Holder<Item> holder : named.get()) {
            Item item = holder.value();
            if (item != null && item != Items.AIR) {
                return new ItemStack(item);
            }
        }
        return ItemStack.EMPTY;
    }

    /** 物品 id → 数量 1 的图标栈；未注册 / 空气时给空栈（不抛异常，不伪造图标）。 */
    private static ItemStack itemStackOf(@Nullable ResourceLocation itemId) {
        if (itemId == null) {
            return ItemStack.EMPTY;
        }
        Item item = BuiltInRegistries.ITEM.get(itemId);
        return item == null || item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
    }

    /**
     * 候选前置的显示名：定义在就按节点名，定义缺失（数据包换版本、id 拼错）时显示裸 id。
     *
     * <p>裸 id 比「未知节点」有用：玩家与作者看到的都是可以直接去 JSON 里搜的字符串。</p>
     */
    private static Component nameOf(@Nullable String nodeId, @Nullable Function<String, UpgradeNode> lookup) {
        if (nodeId == null) {
            return Component.empty();
        }
        UpgradeNode ref = lookup == null ? null : lookup.apply(nodeId);
        return ref == null ? Component.literal(nodeId) : name(ref);
    }
}
