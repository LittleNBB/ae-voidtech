package dev.voidcore.client;

import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.Model;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;

public final class VoidArmorClientExtensions implements IClientItemExtensions {
    private final Map<HumanoidModel<?>, VoidArmorModel> outerModels = new WeakHashMap<>();
    private final Map<HumanoidModel<?>, VoidArmorModel> leggingsModels = new WeakHashMap<>();

    @Override
    public HumanoidModel<?> getHumanoidArmorModel(LivingEntity entity, ItemStack stack, EquipmentSlot slot,
                                                  HumanoidModel<?> original) {
        var modelSet = Minecraft.getInstance().getEntityModels();
        if (slot == EquipmentSlot.LEGS) {
            return leggingsModels.computeIfAbsent(original, key ->
                    VoidArmorModel.createLeggingsModel(modelSet.bakeLayer(VoidArmorModel.LEGGINGS_LAYER)));
        }
        return outerModels.computeIfAbsent(original, key ->
                VoidArmorModel.createOuterModel(modelSet.bakeLayer(VoidArmorModel.OUTER_LAYER)));
    }

    @Override
    public void setupModelAnimations(LivingEntity entity, ItemStack stack, EquipmentSlot slot, Model model,
                                     float limbSwing, float limbSwingAmount, float partialTick, float ageInTicks,
                                     float netHeadYaw, float headPitch) {
        if (model instanceof VoidArmorModel armor) {
            armor.setFlowTime(ageInTicks, entity.getId());
        }
    }
}
