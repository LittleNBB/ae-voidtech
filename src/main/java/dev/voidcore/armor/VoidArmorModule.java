package dev.voidcore.armor;

import com.mojang.serialization.Codec;
import dev.voidcore.registry.ModItems;
import javax.annotation.Nullable;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * 虚空装甲模块的种类枚举（唯一权威来源）。
 *
 * <p><b>模块按槽位归属</b>：每种模块只装得进它 {@link #slot() 所属槽位}的那一件装甲。
 * 每件装甲上每种模块最多装 {@link #maxCount()} 个（2026-12 起侵蚀模块可叠到 4 个，
 * 其余都是 1）。</p>
 * <ul>
 *   <li>{@link #PORTAL} —— {@code voidcore:void_portal_module}（虚空传送模块），胸甲；</li>
 *   <li>{@link #PHASE} —— {@code voidcore:void_phase_module}（虚空相位模块），胸甲；</li>
 *   <li>{@link #EROSION} —— {@code voidcore:void_erosion_module}（虚空侵蚀模块），<b>头盔</b>；</li>
 * </ul>
 *
 * <p>枚举给三样东西：稳定的存档编码（{@link #CODEC}，按名字）、稳定的网络编码序号
 * （{@link #ordinal()}，由 {@link VoidArmorModules} 使用）和<b>槽位归属</b>（{@link #slot()}）。</p>
 *
 * <p><b>加新模块只能在末尾追加</b>：序号是网络码流的一部分，中间插入或删除会让所有
 * 已装模块错位。存档用名字，所以存档侧不受影响 —— 这正是两套编码分开的原因。</p>
 *
 * <p>枚举<b>不放行为</b>：模块效果由 {@link VoidArmorItem#isModuleActive} 的调用方决定，
 * 这样「齐套 + 对应槽位带模块」的判定只有一处，不会随模块数量增加而分裂成 N 份条件。</p>
 */
public enum VoidArmorModule implements StringRepresentable {

    /**
     * 虚空传送模块（胸甲）。
     *
     * <p>每种模块最多装 {@link #maxCount()} 个；本模块为 1。</p>
     */
    PORTAL("void_portal_module", "voidcore.tooltip.void_armor.module.portal", EquipmentSlot.CHEST, 1),

    /** 虚空相位模块（胸甲）。 */
    PHASE("void_phase_module", "voidcore.tooltip.void_armor.module.phase", EquipmentSlot.CHEST, 1),

    /**
     * 虚空侵蚀模块（<b>头盔</b>）。
     *
     * <p>按新按键后以玩家当前位置为球心，启动球形侵蚀领域：
     * 按离球心距离从内到外逐层把方块变成 {@code voidcore:void_space}，
     * <b>地表层</b>转成可站立的变体 {@code voidcore:void_space_standable}（保留碰撞箱，
     * 玩家站得住），其余转普通虚空。</p>
     *
     * <p><b>可堆叠</b>（用户裁决 Q5，2026-12 扩到 5 档）：1/2/3/4/5 个
     * → 有效半径 16/20/24/28/32 格，第 6 个装不进头盔。半径推导的唯一真相在
     * {@link dev.voidcore.logic.VoidErosionRules#effectiveRadius(int)}。
     * 实现见 {@code dev.voidcore.armor.erosion.VoidErosionService}。</p>
     */
    EROSION("void_erosion_module", "voidcore.tooltip.void_armor.module.erosion", EquipmentSlot.HEAD,
            dev.voidcore.logic.VoidSphereGeometry.MAX_LEVEL),

    /**
     * 虚空汲取模块（<b>头盔</b>）。
     *
     * <p>让虚空结晶的消耗可以走 ME 网络：背包里没有结晶时，改从头盔绑定的
     * ME 无线访问点所在网络抽取。绑定方式与 AE2 无线终端完全一致 —— 把头盔放进
     * 无线访问点界面的链接槽；范围、在线与活跃判定都沿用访问点自己的口径，
     * 本模组不另设一套。实现见 {@code dev.voidcore.compat.ae2.VoidArmorWirelessLink}。</p>
     */
    SIPHON("void_siphon_module", "voidcore.tooltip.void_armor.module.siphon", EquipmentSlot.HEAD, 1);

    /** 按名字的持久化编码（存档 / JSON）。 */
    public static final Codec<VoidArmorModule> CODEC = StringRepresentable.fromValues(VoidArmorModule::values);

    private final String serializedName;
    private final String tooltipKey;
    private final EquipmentSlot slot;
    private final int maxCount;

    VoidArmorModule(String serializedName, String tooltipKey, EquipmentSlot slot, int maxCount) {
        this.serializedName = serializedName;
        this.tooltipKey = tooltipKey;
        this.slot = slot;
        this.maxCount = maxCount;
    }

    @Override
    public String getSerializedName() {
        return this.serializedName;
    }

    /** 本地化键前缀（{@code .name} / {@code .desc} 由语言文件补全）。 */
    public String tooltipKey() {
        return this.tooltipKey;
    }

    /**
     * 本模块只能装进哪个槽位的那一件装甲。
     *
     * <p>这是「按槽位兼容」的唯一真相：{@code VoidArmorItem} 拿自己的
     * {@code ArmorItem.Type#getSlot()} 与这里比对，不在别处维护第二张映射表 ——
     * 两张表迟早会漂移成「装得上但永远不生效」。</p>
     */
    public EquipmentSlot slot() {
        return this.slot;
    }

    /**
     * 这种模块最多能装几个（与 {@code VoidWandPlugin#maxCount} 同构）。
     *
     * <p>只有 {@link #EROSION} 是 4（每多 1 个有效半径 +4 格），其余都是 1。
     * 工作台的 {@code canInstallOne} 与 {@code maxInstallAmount} 都读这里，
     * 不在别处维护第二张上限表。</p>
     */
    public int maxCount() {
        return this.maxCount;
    }

    /** 该模块对应的物品实例（用于把模块装回玩家光标）。 */
    public Item moduleItem() {
        return switch (this) {
            case PORTAL -> ModItems.VOID_PORTAL_MODULE.get();
            case PHASE -> ModItems.VOID_PHASE_MODULE.get();
            case EROSION -> ModItems.VOID_EROSION_MODULE.get();
            case SIPHON -> ModItems.VOID_SIPHON_MODULE.get();
        };
    }

    /** 新建一个数量为 1 的模块物品栈。 */
    public ItemStack createStack() {
        return new ItemStack(this.moduleItem());
    }

    /**
     * 反查物品属于哪种模块；不是模块物品返回 {@code null}。
     *
     * <p>物品注册项在运行期才解析，所以这里<b>不能</b>缓存成静态表 ——
     * 类初始化可能早于注册表冻结（与 {@code GenesisHandler.Materials} 同一个坑）。</p>
     */
    @Nullable
    public static VoidArmorModule fromItem(@Nullable Item item) {
        if (item == null) {
            return null;
        }
        for (VoidArmorModule module : values()) {
            if (item == module.moduleItem()) {
                return module;
            }
        }
        return null;
    }

    /**
     * 按序号反查（网络解码用）。
     *
     * <p>越界回落 {@link #PORTAL} 而不是抛异常：编码侧永远只写合法序号，
     * 越界意味着对端模组版本不同。此时抛错会让断线报告指向无关的组件代码，
     * 回落至少让世界继续跑。</p>
     */
    public static VoidArmorModule byOrdinal(int ordinal) {
        VoidArmorModule[] all = values();
        return ordinal >= 0 && ordinal < all.length ? all[ordinal] : PORTAL;
    }
}
