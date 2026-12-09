package dev.voidcore.armor;

import dev.voidcore.registry.ModArmorMaterials;
import dev.voidcore.registry.ModDataComponents;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.SlotAccess;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickAction;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/**
 * 虚空装甲（四件：头盔 / 胸甲 / 护腿 / 靴）。
 *
 * <p>物品本身<b>不带任何防护数值</b>（{@link ModArmorMaterials#VOID_ARMOR} 全 0）：
 * 「整套齐穿 → 免伤 / 免击退 / 净化有害效果」的判定集中在 {@link VoidArmorEvents}，
 * 这里只提供两件事：</p>
 * <ol>
 *   <li><b>对外判定 API</b> —— {@link #isFullSet(Player)} 与
 *       {@link #isModuleActive(Player, VoidArmorModule)}，供其它系统直接复用；</li>
 *   <li><b>模块装卸</b> —— 覆盖原版背包的「抓起模块右键对应装甲 / 空手右键拿出模块」，
 *       模块集合存在 {@link ModDataComponents#VOID_ARMOR_MODULES} 里。</li>
 * </ol>
 *
 * <h2>模块按槽位归属（2026-12 虚空侵蚀模块带来的扩展）</h2>
 *
 * <p>最初只有胸甲承载模块，所以「能不能装」是一个 {@code boolean}。加入虚空侵蚀模块
 * （装在<b>头盔</b>上）之后，「能不能装」不再是一个布尔值，而是
 * <b>「这件装甲的槽位 == 这个模块的槽位」</b>（{@link VoidArmorModule#slot()}）。
 * 三处都从这一条派生，不再各自维护映射表：</p>
 * <ul>
 *   <li>{@link #accepts(VoidArmorModule)} —— 装卸钩子的准入判断；</li>
 *   <li>{@link #isModuleActive(Player, VoidArmorModule)} —— 读<b>该模块所属槽位</b>的那一件；</li>
 *   <li>{@link #appendHoverText} —— 非空模块集才画「已装模块」标题。</li>
 * </ul>
 * <p>注意「读哪个槽位」必须跟着模块走，而不是跟着「当前这件物品」走：
 * 判定是从玩家出发的（{@code isModuleActive(player, module)}），
 * 若固定读胸甲，头盔上的侵蚀模块就永远不生效 —— 而且这种错<b>编译不报错</b>。</p>
 *
 * <h2>模块装卸为什么用 overrideOtherStackedOnMe</h2>
 *
 * <p>这是原版背包<b>已经内置</b>的钩子：{@code AbstractContainerMenu#tryItemClickBehaviourOverride}
 * 会先问「光标物品的 {@code overrideStackedOnOther}」，再问「格子物品的
 * {@code overrideOtherStackedOnMe}」。皮革包（{@code BundleItem}）就是这样做到
 * 「拿东西往包里右键塞」的。选它而不是自己监听 {@code ClickType.PICKUP}，好处是：
 * <b>不需要额外网络包、不需要自建菜单、创造模式背包也一样生效</b>
 * （创造背包走的是同一套 {@code AbstractContainerMenu} 点击路径）。</p>
 *
 * <p>参数语义容易搞反，这里写清：{@code overrideOtherStackedOnMe(selfStack=胸甲,
 * carriedStack=光标上的物品, slot=胸甲所在的格子, action, player, carriedAccess=光标访问器)}。
 * 所以：光标有模块 → 装进胸甲；光标为空 → 从胸甲拿出最后一个模块放到光标上。</p>
 *
 * <h2>防复制</h2>
 *
 * <p>四条：① 只处理 {@link ClickAction#SECONDARY}（右键），左键完全走原版；
 * ② 每次都校验 {@link Slot#allowModification(Player)} 与 {@link Slot#mayPickup(Player)}；
 * ③ 装卸都是「先算新状态、再用 {@code ItemStack#set} 整体替换」，不做
 * 「双方各加一半」这类会漂移的操作；④ 装的那一份只 {@code shrink(1)} 光标栈，
 * 不做 {@code split} 再丢一半 —— 只动一个来源。</p>
 *
 * <h2>语言键（由主代理补资源）</h2>
 * <ul>
 *   <li>{@code item.voidcore.void_armor_helmet/chestplate/leggings/boots} —— 物品名；</li>
 *   <li>{@code item.voidcore.void_armor.set_bonus} —— 齐套说明；</li>
 *   <li>{@code voidcore.tooltip.void_armor.modules} —— 「已装模块」标题；</li>
 *   <li>{@code voidcore.tooltip.void_armor.module.portal.name/.desc}、</li>
 *   <li>{@code voidcore.tooltip.void_armor.module.phase.name/.desc}、</li>
 *   <li>{@code voidcore.tooltip.void_armor.module.erosion.name/.desc}。</li>
 * </ul>
 */
public class VoidArmorItem extends ArmorItem {

    /** 模块 tooltip 标题键。 */
    public static final String TOOLTIP_HEADER = "voidcore.tooltip.void_armor.modules";

    /** 齐套说明键。 */
    public static final String TOOLTIP_SET_BONUS = "item.voidcore.void_armor.set_bonus";

    /** 该件所属槽位（由 {@link ArmorItem.Type#getSlot()} 决定，模块归属比对用）。 */
    private final EquipmentSlot slot;

    public VoidArmorItem(Type type, Properties properties) {
        super(ModArmorMaterials.VOID_ARMOR, type, properties.stacksTo(1).fireResistant());
        // 槽位来自 ArmorItem.Type，不在本类里重写一遍映射：
        // 头盔承载侵蚀模块、胸甲承载传送/相位模块，全部由 VoidArmorModule#slot() 对齐。
        this.slot = type.getSlot();
    }

    /** 该件所属的装备槽位。 */
    public EquipmentSlot armorSlot() {
        return this.slot;
    }

    /**
     * 该件能否装这个模块（装卸钩子的准入判断）。
     *
     * <p>唯一规则：<b>模块的归属槽位等于本件的槽位</b>。于是「虚空侵蚀模块只能进头盔、
     * 传送/相位模块只能进胸甲」不需要任何额外分支；将来加护腿/靴模块也只要在枚举里
     * 声明槽位，这里一行都不用改。</p>
     */
    public boolean accepts(@Nullable VoidArmorModule module) {
        return module != null && module.slot() == this.slot;
    }

    // =========================================================================
    // 对外判定 API
    // =========================================================================

    /**
     * 是否<b>整套齐穿</b>（服务端判定）。
     *
     * <p>四件都必须是 {@link VoidArmorItem}，且各自在正确槽位。直接查
     * {@code getItemBySlot}，不看 NBT、不看自定义名 —— 「拿附魔/改名绕过」不成立。</p>
     *
     * <p><b>只有服务端的结果可信</b>：客户端物品栏是同步副本，可以拿来做 UI 提示，
     * 但任何影响玩法的判断都必须由服务端调用（{@link VoidArmorEvents} 全部带
     * {@code isClientSide} 守卫）。旁观者不算（创造旁观者不该被当成装甲能力）。</p>
     */
    public static boolean isFullSet(Player player) {
        if (player == null || player.isSpectator()) {
            return false;
        }
        return isArmorOf(player.getItemBySlot(EquipmentSlot.HEAD), Type.HELMET)
                && isArmorOf(player.getItemBySlot(EquipmentSlot.CHEST), Type.CHESTPLATE)
                && isArmorOf(player.getItemBySlot(EquipmentSlot.LEGS), Type.LEGGINGS)
                && isArmorOf(player.getItemBySlot(EquipmentSlot.FEET), Type.BOOTS);
    }

    /**
     * 该模块是否<b>正在生效</b>。
     *
     * <p>语义按规格：<b>齐套 + 模块所属槽位的那一件上装着这个模块</b>。这样「只穿一件带模块」
     * 不会白送能力，玩家必须凑齐四件 —— 这是「虚空装甲」作为一整套的设计意图。</p>
     *
     * <p><b>读哪个槽位跟着模块走</b>（{@link VoidArmorModule#slot()}），不写死胸甲：
     * 虚空侵蚀模块在头盔上，写死 {@code EquipmentSlot.CHEST} 会让它永远判定为未生效。</p>
     */
    public static boolean isModuleActive(Player player, VoidArmorModule module) {
        return module != null
                && isFullSet(player)
                && hasModule(player.getItemBySlot(module.slot()), module);
    }

    /** 任意一件虚空装甲是否装着该模块（不看是否齐套 / 是否穿在身上）。 */
    public static boolean hasModule(ItemStack stack, VoidArmorModule module) {
        return stack != null && !stack.isEmpty()
                && stack.getItem() instanceof VoidArmorItem
                && readModules(stack).contains(module);
    }

    /**
     * 读模块集：没有组件时返回 {@link VoidArmorModules#EMPTY}。
     *
     * <p>{@code ItemStack#get} 对缺失组件返回 {@code null}，这里统一兜成空集，
     * 调用方就不必到处写 null 判断。</p>
     */
    public static VoidArmorModules readModules(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return VoidArmorModules.EMPTY;
        }
        VoidArmorModules modules = stack.get(ModDataComponents.VOID_ARMOR_MODULES.get());
        return modules == null ? VoidArmorModules.EMPTY : modules;
    }

    /**
     * 写模块集：空集时<b>移除整个组件</b>而不是存一个空列表。
     *
     * <p>组件是 {@code persistent + networkSynchronized} 的，存空集会让每件胸甲都多带一段
     * 无用数据（并且改变物品签名、影响堆叠比较）。</p>
     */
    public static void writeModules(ItemStack stack, VoidArmorModules modules) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        if (modules == null || modules.isEmpty()) {
            stack.remove(ModDataComponents.VOID_ARMOR_MODULES.get());
        } else {
            stack.set(ModDataComponents.VOID_ARMOR_MODULES.get(), modules);
        }
    }

    private static boolean isArmorOf(ItemStack stack, Type type) {
        return !stack.isEmpty()
                && stack.getItem() instanceof VoidArmorItem armor
                && armor.getType() == type;
    }

    // =========================================================================
    // 模块装卸（原版背包右键钩子）
    // =========================================================================

    @Override
    public boolean overrideOtherStackedOnMe(ItemStack selfStack, ItemStack carriedStack, Slot slot,
                                            ClickAction action, Player player, SlotAccess carriedAccess) {
        // 只接管右键。左键（PRIMARY）留给原版做「拿起 / 放下」，否则玩家的基本操作会被吃掉。
        if (action != ClickAction.SECONDARY) {
            return false;
        }
        // 双方都必须允许修改：这是防复制的第一道闸（冒险模式 / 被锁定的槽位）。
        if (!slot.allowModification(player) || !slot.mayPickup(player)) {
            return false;
        }

        if (carriedStack.isEmpty()) {
            return uninstallOne(selfStack, slot, carriedAccess, player);
        }
        return installOne(selfStack, carriedStack, slot, player);
    }

    /**
     * 装一个模块：光标上的模块物品 → 本件装甲。
     *
     * <p>返回 {@code false} 表示「这次点击不该被我们接管」，原版会继续按普通点击处理 ——
     * 例如光标拿的不是模块、模块不属于本件槽位、或本件已经装着同一种。刻意<b>不</b>返回
     * {@code true} 来「假装处理了」，否则玩家会看到点了没反应、还以为物品被吞了。</p>
     */
    private boolean installOne(ItemStack selfStack, ItemStack carriedStack, Slot slot, Player player) {
        VoidArmorModule module = VoidArmorModule.fromItem(carriedStack.getItem());
        // 槽位不匹配（例如拿侵蚀模块右键胸甲）：交回原版，不吞物品。
        if (!accepts(module)) {
            return false;
        }
        VoidArmorModules current = readModules(selfStack);
        if (current.contains(module)) {
            // 每种最多 1 个：已装则交回原版（右键会正常放回，不会复制）。
            return false;
        }

        writeModules(selfStack, current.with(module));
        // 只从光标扣 1：模块物品本轮不可堆叠，但即便可堆叠也只动一个来源。
        carriedStack.shrink(1);
        slot.setChanged();
        // 原地右键不触发原版的槽位自动同步，这里显式广播一次。
        player.containerMenu.broadcastChanges();
        playSound(player, 1.4F);
        return true;
    }

    /**
     * 拆一个模块：胸甲里最后一个模块 → 光标。
     *
     * <p>「最后一个」由 {@link VoidArmorModules#last()} 定义（按枚举序号最大），
     * 保证同样的胸甲每次拆出同一种模块 —— 否则玩家无法预测拆到哪件。</p>
     *
     * <p>光标必须<b>真的空着</b>才会走到这里（调用方已判 {@code carriedStack.isEmpty()}），
     * 所以 {@code carriedAccess.set(...)} 不会覆盖玩家的东西。</p>
     */
    private boolean uninstallOne(ItemStack selfStack, Slot slot, SlotAccess carriedAccess, Player player) {
        VoidArmorModules current = readModules(selfStack);
        VoidArmorModule module = current.last();
        if (module == null) {
            // 本件上没有模块：交回原版，右键就是普通的拿起半组行为。
            return false;
        }

        writeModules(selfStack, current.without(module));
        carriedAccess.set(module.createStack());
        slot.setChanged();
        player.containerMenu.broadcastChanges();
        playSound(player, 0.9F);
        return true;
    }

    private static void playSound(Player player, float pitch) {
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.6F, pitch);
    }

    // =========================================================================
    // 其它覆写
    // =========================================================================

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip,
                                TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);

        tooltip.add(Component.translatable(TOOLTIP_SET_BONUS).withStyle(ChatFormatting.DARK_PURPLE));

        VoidArmorModules modules = readModules(stack);
        if (!modules.isEmpty()) {
            tooltip.add(Component.translatable(TOOLTIP_HEADER).withStyle(ChatFormatting.GRAY));
            for (VoidArmorModule module : modules.modules()) {
                tooltip.add(Component.literal("· ")
                        .append(Component.translatable(module.tooltipKey() + ".name"))
                        .withStyle(ChatFormatting.AQUA));
            }
        }
    }

    /** 本轮不提供附魔价值增长途径（后续做电耗时再谈）。 */
    @Override
    public int getEnchantmentValue() {
        return 0;
    }
}
