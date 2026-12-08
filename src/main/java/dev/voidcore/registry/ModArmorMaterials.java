package dev.voidcore.registry;

import dev.voidcore.VoidCore;
import java.util.List;
import java.util.Map;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.crafting.Ingredient;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 虚空装甲材质注册（{@code voidcore:void_armor}）。
 *
 * <p>1.21.1 的 {@link ArmorMaterial} 是<b>注册表对象</b>而不是枚举：必须
 * {@code DeferredRegister.create(Registries.ARMOR_MATERIAL, MODID)} 注册，物品侧拿
 * {@code DeferredHolder<ArmorMaterial, ArmorMaterial>} 作为 {@code Holder<ArmorMaterial>}
 * 传给 {@link ArmorItem} 构造器。不要照 1.20.1 及更早的 {@code ArmorMaterial} 枚举写法。</p>
 *
 * <h2>独立材质 Layer = 独立贴图，但共用原版模型</h2>
 *
 * <p>{@code ArmorMaterial.Layer} 只负责「贴图从哪来」，模型仍是
 * {@code HumanoidArmorLayer} 里那套原版 {@code HumanoidModel}（头盔/胸甲/护腿/靴）。
 * 一个 {@code Layer} 会解析出<b>两张</b>图（{@code ArmorMaterial.Layer#resolveTexture}）：</p>
 * <ul>
 *   <li>外层（{@code texture(false)}）→ {@code textures/models/armor/void_armor_layer_1.png}</li>
 *   <li>内层（{@code texture(true)}）→ {@code textures/models/armor/void_armor_layer_2.png}</li>
 * </ul>
 *
 * <p>也就是说资源侧要交的正是这两张 PNG（命名由 {@code assetName = voidcore:void_armor}
 * 推导，<b>不能</b>自己另起文件名）。这是本轮唯一需要玩家侧补的资源，代码侧不再有其它贴图约定。</p>
 *
 * <h2>为什么数值全是 0</h2>
 *
 * <p>本轮规格明确「暂不做配方、电耗、数值或外观」：防护值、韧性、击退抗性、附魔能力
 * 一律给 0 —— 免伤来自 {@code VoidArmorEvents} 的整套判定，而不是这层属性数字。
 * 后续要加数值时<b>只改这一处</b>，四件物品会自动跟随（{@link ArmorItem} 在构造时
 * 用材质算 {@code ItemAttributeModifiers}）。</p>
 */
public final class ModArmorMaterials {

    private ModArmorMaterials() {
    }

    public static final DeferredRegister<ArmorMaterial> REGISTER =
            DeferredRegister.create(Registries.ARMOR_MATERIAL, VoidCore.MODID);

    /**
     * 虚空装甲材质。
     *
     * <p>{@code repairIngredient} 给 {@link Ingredient#EMPTY}：本轮无修复途径
     * （物品本身也 {@code stacksTo(1)} 且无耐久玩法）；给空原料而不是随便找个物品，
     * 是为了避免「意外能用铁锭修虚空装甲」这种后续会让人困惑的行为。</p>
     */
    public static final DeferredHolder<ArmorMaterial, ArmorMaterial> VOID_ARMOR =
            REGISTER.register("void_armor", () -> new ArmorMaterial(
                    Map.of(
                            ArmorItem.Type.HELMET, 0,
                            ArmorItem.Type.CHESTPLATE, 0,
                            ArmorItem.Type.LEGGINGS, 0,
                            ArmorItem.Type.BOOTS, 0),
                    0,
                    SoundEvents.ARMOR_EQUIP_GENERIC,
                    () -> Ingredient.EMPTY,
                    List.of(new ArmorMaterial.Layer(ResourceLocation.fromNamespaceAndPath(VoidCore.MODID, "void_armor"))),
                    0.0F,
                    0.0F));
}
