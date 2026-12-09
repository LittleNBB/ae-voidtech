package dev.voidcore.wand;

import com.mojang.serialization.Codec;
import dev.voidcore.registry.ModItems;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * 虚空手杖的插件种类。
 *
 * <p>三种各自管自己的上限，不设总上限：</p>
 * <ul>
 *   <li>{@link #RANGE} —— 射程。装 1/2/3/4 个，斩波飞 4/8/12/16 格。<b>0 个不能放斩波。</b></li>
 *   <li>{@link #FREEZE} —— 开关式，装 1 个就让斩波方块冻结实体。</li>
 *   <li>{@link #DAMAGE} —— 每级 +4 点/tick，基础 4，封顶 20（与侵蚀领域同高），
 *       所以 4 个就封顶。</li>
 * </ul>
 *
 * <p><b>加新种类只能在末尾追加</b>：序号是网络码流的一部分。</p>
 */
public enum VoidWandPlugin implements StringRepresentable {

    RANGE("void_wand_plugin_range", "voidcore.tooltip.void_wand.plugin.range", 4),

    FREEZE("void_wand_plugin_freeze", "voidcore.tooltip.void_wand.plugin.freeze", 1),

    DAMAGE("void_wand_plugin_damage", "voidcore.tooltip.void_wand.plugin.damage", 4);

    /** 按名字的持久化编码（存档 / JSON）。 */
    public static final Codec<VoidWandPlugin> CODEC = StringRepresentable.fromValues(VoidWandPlugin::values);

    /** 存档键，不可改。 */
    public final String serializedName;
    public final String tooltipKey;
    /** 这种插件最多能装几颗。 */
    public final int maxCount;

    VoidWandPlugin(String serializedName, String tooltipKey, int maxCount) {
        this.serializedName = serializedName;
        this.tooltipKey = tooltipKey;
        this.maxCount = maxCount;
    }

    @Override
    public String getSerializedName() {
        return this.serializedName;
    }

    /** 该插件对应的物品实例。 */
    public Item moduleItem() {
        return switch (this) {
            case RANGE -> ModItems.VOID_WAND_PLUGIN_RANGE.get();
            case FREEZE -> ModItems.VOID_WAND_PLUGIN_FREEZE.get();
            case DAMAGE -> ModItems.VOID_WAND_PLUGIN_DAMAGE.get();
        };
    }

    /** 新建一个数量为 1 的插件物品栈。 */
    public ItemStack createStack() {
        return new ItemStack(this.moduleItem());
    }

    /** 反查物品属于哪种插件；不是插件物品返回 {@code null}。 */
    public static VoidWandPlugin fromItem(Item item) {
        if (item == null) {
            return null;
        }
        for (VoidWandPlugin plugin : values()) {
            if (item == plugin.moduleItem()) {
                return plugin;
            }
        }
        return null;
    }

    public static VoidWandPlugin byOrdinal(int ordinal) {
        VoidWandPlugin[] values = values();
        return ordinal >= 0 && ordinal < values.length ? values[ordinal] : values[0];
    }
}
