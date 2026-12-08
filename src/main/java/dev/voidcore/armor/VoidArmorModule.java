package dev.voidcore.armor;

import com.mojang.serialization.Codec;
import dev.voidcore.registry.ModItems;
import javax.annotation.Nullable;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * 虚空装甲模块的种类枚举（唯一权威来源）。
 *
 * <p>本轮只有两种胸甲模块，<b>每种在胸甲上最多装 1 个</b>：</p>
 * <ul>
 *   <li>{@link #PORTAL} —— {@code voidcore:void_portal_module}（虚空传送模块）；</li>
 *   <li>{@link #PHASE} —— {@code voidcore:void_phase_module}（虚空相位模块）。</li>
 * </ul>
 *
 * <p>枚举给两样东西：稳定的存档编码（{@link #CODEC}，按名字）和稳定的网络编码序号
 * （{@link #ordinal()}，由 {@link VoidArmorModules} 使用）。</p>
 *
 * <p><b>加新模块只能在末尾追加</b>：序号是网络码流的一部分，中间插入或删除会让所有
 * 已装模块错位。存档用名字，所以存档侧不受影响 —— 这正是两套编码分开的原因。</p>
 *
 * <p>枚举<b>不放行为</b>：模块效果由 {@link VoidArmorItem#isModuleActive} 的调用方决定，
 * 这样「齐套 + 胸甲带模块」的判定只有一处，不会随模块数量增加而分裂成 N 份条件。</p>
 */
public enum VoidArmorModule implements StringRepresentable {

    /** 虚空传送模块。 */
    PORTAL("void_portal_module", "voidcore.tooltip.void_armor.module.portal"),

    /** 虚空相位模块。 */
    PHASE("void_phase_module", "voidcore.tooltip.void_armor.module.phase");

    /** 按名字的持久化编码（存档 / JSON）。 */
    public static final Codec<VoidArmorModule> CODEC = StringRepresentable.fromValues(VoidArmorModule::values);

    private final String serializedName;
    private final String tooltipKey;

    VoidArmorModule(String serializedName, String tooltipKey) {
        this.serializedName = serializedName;
        this.tooltipKey = tooltipKey;
    }

    @Override
    public String getSerializedName() {
        return this.serializedName;
    }

    /** 本地化键前缀（{@code .name} / {@code .desc} 由语言文件补全）。 */
    public String tooltipKey() {
        return this.tooltipKey;
    }

    /** 该模块对应的物品实例（用于把模块装回玩家光标）。 */
    public Item moduleItem() {
        return this == PORTAL
                ? ModItems.VOID_PORTAL_MODULE.get()
                : ModItems.VOID_PHASE_MODULE.get();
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
        if (item == ModItems.VOID_PORTAL_MODULE.get()) {
            return PORTAL;
        }
        if (item == ModItems.VOID_PHASE_MODULE.get()) {
            return PHASE;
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
