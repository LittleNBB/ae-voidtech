package dev.voidcore.armor;

import dev.voidcore.logic.VoidErosionRules;
import dev.voidcore.registry.ModArmorMaterials;
import dev.voidcore.registry.ModDataComponents;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/**
 * 虚空装甲（四件：头盔 / 胸甲 / 护腿 / 靴）。
 *
 * <p>物品本身<b>不带任何防护数值</b>（{@link ModArmorMaterials#VOID_ARMOR} 全 0）：
 * 「整套齐穿 → 免伤 / 免击退 / 净化有害效果」的判定集中在 {@link VoidArmorEvents}，
 * 这里只提供对外判定 API —— {@link #isFullSet(Player)} 与
 * {@link #isModuleActive(Player, VoidArmorModule)}，供其它系统直接复用；
 * 模块集合存在 {@link ModDataComponents#VOID_ARMOR_MODULES} 里。</p>
 *
 * <h2>模块装卸不在这里</h2>
 *
 * <p>装卸的唯一入口是<b>虚空元件工作台</b>（{@code voidcore:void_component_workbench}），
 * 由 {@code dev.voidcore.workbench.ArmorWorkbenchAdapter} 读写本类的模块组件。
 * 背包里右键装甲不再装卸模块 —— 那个钩子已经删除，不是「暂时没接」。</p>
 *
 * <h2>模块按槽位归属（2026-12 虚空侵蚀模块带来的扩展）</h2>
 *
 * <p>最初只有胸甲承载模块，所以「能不能装」是一个 {@code boolean}。加入虚空侵蚀模块
 * （装在<b>头盔</b>上）之后，「能不能装」不再是一个布尔值，而是
 * <b>「这件装甲的槽位 == 这个模块的槽位」</b>（{@link VoidArmorModule#slot()}）。
 * 两处都从这一条派生，不再各自维护映射表：</p>
 * <ul>
 *   <li>{@link #accepts(VoidArmorModule)} —— 工作台适配器的准入判断；</li>
 *   <li>{@link #isModuleActive(Player, VoidArmorModule)} —— 读<b>该模块所属槽位</b>的那一件。</li>
 * </ul>
 * <p>注意「读哪个槽位」必须跟着模块走，而不是跟着「当前这件物品」走：
 * 判定是从玩家出发的（{@code isModuleActive(player, module)}），
 * 若固定读胸甲，头盔上的侵蚀模块就永远不生效 —— 而且这种错<b>编译不报错</b>。</p>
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
     *
     * <p><b>布尔语义保持不变</b>（2026-12 模块计数化之后）：内部从
     * {@code contains(module)} 改成 {@code count(module) > 0}，两者真值完全等价，
     * 所以本项目 9 处调用点（侵蚀/相位/传送/汲取）行为一个字都没变。
     * 「装了几颗」另走 {@link #moduleCount(Player, VoidArmorModule)} /
     * {@link #moduleCount(ItemStack, VoidArmorModule)}。</p>
     */
    public static boolean isModuleActive(Player player, VoidArmorModule module) {
        return module != null
                && isFullSet(player)
                && hasModule(player.getItemBySlot(module.slot()), module);
    }

    /**
     * 该玩家身上某模块的<b>生效颗数</b>（不齐套或未装返回 0）。
     *
     * <p>侵蚀半径就靠它：{@code 1/2/3/4} 颗 → 有效半径 16/20/24/28。
     * 判定口径与 {@link #isModuleActive} 完全一致（同一个 {@code isFullSet} + 同一个槽位），
     * 所以「生效颗数 > 0」与「isModuleActive 为真」永远同真同假，
     * 不会出现「算半径时算到 3 颗、启动判定却说没模块」这种两套真相。</p>
     */
    public static int moduleCount(Player player, VoidArmorModule module) {
        if (player == null || module == null || !isFullSet(player)) {
            return 0;
        }
        return moduleCount(player.getItemBySlot(module.slot()), module);
    }

    /**
     * 某件物品上装了该模块几颗（<b>不看</b>是否齐套、是否穿在身上）。
     *
     * <p>工作台与 tooltip 用这个；玩法判定必须用带 {@link Player} 的那个。</p>
     */
    public static int moduleCount(ItemStack stack, VoidArmorModule module) {
        if (module == null) {
            return 0;
        }
        return readModules(stack).count(module);
    }

    /** 任意一件虚空装甲是否装着该模块（不看是否齐套 / 是否穿在身上）。 */
    public static boolean hasModule(ItemStack stack, VoidArmorModule module) {
        return stack != null && !stack.isEmpty()
                && stack.getItem() instanceof VoidArmorItem
                // count > 0 与旧的 contains 真值完全等价（模块已计数化）。
                && readModules(stack).count(module) > 0;
    }

    /**
     * 该玩家的侵蚀领域<b>有效半径</b>（16/20/24/28）。
     *
     * <p>推导的唯一真相在 {@link VoidErosionRules#effectiveRadius(int)}，本方法只做转发。
     * 模块未生效（未齐套 / 头盔没装）时返回 {@code 0} —— 调用方在
     * {@code requestPulse} 里已经先用 {@link #isModuleActive} 拒过了，
     * 所以 0 不会真的被拿去建几何（那会抛 {@code IllegalArgumentException}）。</p>
     */
    public static int erosionRadius(Player player) {
        return VoidErosionRules.effectiveRadius(moduleCount(player, VoidArmorModule.EROSION));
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
                int count = modules.count(module);
                // Component 本身不可变，withStyle 在 MutableComponent 上；
                // 用 Component.literal(...) 起链即可（它返回 MutableComponent）。
                MutableComponent line = Component.literal("· ")
                        .append(Component.translatable(module.tooltipKey() + ".name"));
                if (count > 1) {
                    // 只有可堆叠的模块（侵蚀，上限 4）会显示 ×N；
                    // 单颗模块维持原样，避免每行都挂一个没信息量的 ×1。
                    line.append(Component.literal(" ×" + count).withStyle(ChatFormatting.WHITE));
                }
                tooltip.add(line.withStyle(ChatFormatting.AQUA));
            }
        }
    }

    /** 本轮不提供附魔价值增长途径（后续做电耗时再谈）。 */
    @Override
    public int getEnchantmentValue() {
        return 0;
    }
}
