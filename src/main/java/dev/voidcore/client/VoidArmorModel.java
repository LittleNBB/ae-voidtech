package dev.voidcore.client;

import static dev.voidcore.client.VoidArmorShell.Finish.*;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.voidcore.VoidCore;
import java.util.List;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;

public final class VoidArmorModel extends HumanoidModel<LivingEntity> {
    public static final ModelLayerLocation OUTER_LAYER = layer("void_armor_outer");
    public static final ModelLayerLocation LEGGINGS_LAYER = layer("void_armor_leggings");

    private record Section(ModelPart bone, VoidArmorShell shell) {}

    private final List<Section> sections;
    private double flowTime;

    private VoidArmorModel(ModelPart root, boolean leggings) {
        super(root);
        sections = leggings
                ? List.of(new Section(body, waist()), new Section(leftLeg, leg(1)), new Section(rightLeg, leg(-1)))
                : List.of(new Section(head, VoidArmorHelmet.create()), new Section(body, torso()),
                        new Section(leftArm, arm(1)), new Section(rightArm, arm(-1)),
                        new Section(leftLeg, foot(1)), new Section(rightLeg, foot(-1)));
    }

    public static VoidArmorModel createOuterModel(ModelPart root) {
        return new VoidArmorModel(root, false);
    }

    public static VoidArmorModel createLeggingsModel(ModelPart root) {
        return new VoidArmorModel(root, true);
    }

    public static LayerDefinition createOuterLayer() {
        return LayerDefinition.create(createMesh(CubeDeformation.NONE, 0), 64, 32);
    }

    public static LayerDefinition createLeggingsLayer() {
        return createOuterLayer();
    }

    private static ModelLayerLocation layer(String name) {
        return new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(VoidCore.MODID, name), "main");
    }

    void setFlowTime(float ageInTicks, int wearerId) {
        flowTime = ageInTicks / 20.0 + (wearerId & 255) * .37;
    }

    @Override
    public void renderToBuffer(PoseStack poses, VertexConsumer out, int light, int overlay, int color) {
        for (Section section : sections) {
            if (!section.bone.visible) {
                continue;
            }
            poses.pushPose();
            if (young) {
                boolean isHead = section.bone == head;
                float scale = isHead ? .75F : .5F;
                poses.scale(scale, scale, scale);
                poses.translate(0, isHead ? 1.0F : 1.5F, 0);
            }
            section.bone.translateAndRotate(poses);
            section.shell.render(poses.last(), out, light, overlay, color, flowTime);
            poses.popPose();
        }
    }

    private static VoidArmorShell torso() {
        VoidArmorShell chest = new VoidArmorShell(1, 4);
        chest.box(LINING, -4.32F, -.32F, -2.33F, 4.32F, 10.07F, 2.33F);
        chest.box(INK, -3.41F, -.54F, -2.73F, 3.41F, 1.48F, 2.73F);
        chest.front(RIB, INK, 2.73F, .62F, -3.68F, 4, 3.68F, 4, 3.68F, 7.4F, 2.47F, 9.85F, -2.47F, 9.85F, -3.68F, 7.4F);
        chest.front(SLATE, INK, 3.26F, 1.13F,
                -4.56F, .84F, 4.56F, .84F, 4.56F, 4.59F, 1.68F, 6.88F, -1.68F, 6.88F, -4.56F, 4.59F);
        chest.box(INK, -2.53F, .61F, -3.76F, 2.53F, 5.79F, -3.06F);
        chest.front(DEPTH, SLATE, 4.18F, .68F, 0, .54F, 2.61F, 3.13F, 0, 5.82F, -2.61F, 3.13F);
        chest.front(MIST, GOLD, 4.57F, .32F, 0, 1.54F, 1.52F, 3.13F, 0, 4.73F, -1.52F, 3.13F);
        chest.box(LIGHT, -.51F, 2.61F, -4.7F, .51F, 3.63F, -4.36F);
        chest.back(RIB, INK, 3.12F, 1.03F, -3.78F, .12F, 3.78F, .12F, 3.78F, 6.33F, 1.23F, 9.35F, -1.23F, 9.35F, -3.78F, 6.33F);
        chest.box(RAIL, -1.03F, -.35F, 2.82F, 1.03F, 9.98F, 4.05F);
        chest.back(INK, SILVER, 4.67F, 1.1F, 0, .98F, 2.64F, 3.84F, 0, 6.73F, -2.64F, 3.84F);
        chest.back(MIST, GOLD, 5.21F, .42F, 0, 1.61F, 1.98F, 3.84F, 0, 6.07F, -1.98F, 3.84F);
        chest.back(DEPTH, INK, 5.34F, .32F, 0, 2.58F, 1.06F, 3.84F, 0, 5.1F, -1.06F, 3.84F);
        chest.box(LIGHT, -.57F, 3.54F, 5.29F, .57F, 4.14F, 5.45F);
        chest.box(SILVER, -1.39F, 6.61F, 3.68F, 1.39F, 7.57F, 4.47F);
        chest.box(IVORY, -1.08F, 8.13F, 3.45F, 1.08F, 9.11F, 4.23F);
        chest.beginPairs();
        chest.box(INLAY, .79F, .15F, -3.94F, 4.49F, 1.91F, -2.81F);
        chest.box(SILVER, 2.49F, 1.68F, -3.83F, 4.74F, 4.92F, -2.96F);
        chest.front(MIST, SLATE, 4.27F, .91F, 2.67F, 1.38F, 4.75F, 1.38F, 4.75F, 4.41F, 2.67F, 4.41F);
        chest.front(MIST, SILVER, 4.04F, .92F, 1.58F, 4.22F, 3.87F, 4.22F, 3.87F, 5.73F, 1.58F, 5.73F);
        chest.box(GOLD, 1.23F, 5.14F, -4.24F, 2.15F, 6.08F, -3.52F);
        chest.box(VENT, 2.02F, 5.51F, -3.38F, 4.27F, 7.49F, -2.27F);
        chest.box(IVORY, .18F, 6.43F, -3.53F, 2.77F, 7.62F, -2.97F);
        chest.box(SILVER, .18F, 8.2F, -3.09F, 2.32F, 9.28F, -2.52F);
        chest.side(SLATE, INK, 4.45F, .58F, -2.97F, .36F, 2.93F, .36F, 2.93F, 5.16F, .5F, 7.24F, -2.97F, 5.68F);
        chest.box(SLATE, 1.17F, -.2F, 2.19F, 4.71F, 3.22F, 3.81F);
        chest.box(INLAY, 1.36F, -.24F, 3.49F, 4.84F, 1.04F, 4.64F);
        chest.box(VENT, 2.06F, .94F, 3.56F, 4.08F, 3.37F, 4.22F);
        chest.box(IVORY, 3.94F, .41F, 3.18F, 4.94F, 3.65F, 4.83F);
        chest.box(GOLD, 2.86F, 2.93F, 3.91F, 3.81F, 3.97F, 4.69F);
        chest.back(INK, SLATE, 3.97F, 1.39F, 1.21F, 5.42F, 4.33F, 3.34F, 4.33F, 7.43F, 2.72F, 9.32F, 1.21F, 9.32F);
        chest.back(MIST, SILVER, 4.53F, .92F, 1.43F, 5.88F, 3.37F, 4.39F, 4.49F, 4.39F, 4.49F, 5.91F, 1.43F, 7.44F);
        chest.back(CERAMIC, SLATE, 4.17F, .78F, 1.61F, 7.98F, 3.88F, 6.84F, 3.88F, 7.99F, 2.72F, 9.12F, 1.61F, 9.12F);
        return chest;
    }

    private static VoidArmorShell arm(int side) {
        VoidArmorShell arm = new VoidArmorShell(side, 3.25F);
        arm.box(LINING, -1.32F, -2.32F, -2.34F, 3.32F, 10.32F, 2.34F);
        arm.box(RIB, -.72F, 1.76F, -2.48F, 3.52F, 4.21F, 2.48F);
        arm.box(INK, -.24F, -2.67F, -2.99F, 4.23F, 1.81F, 2.99F);
        arm.box(CERAMIC, .34F, -3.18F, -3.18F, 4.18F, -.82F, 3.17F);
        arm.front(MIST, SILVER, 3.31F, .55F, 1.27F, -1.01F, 4.22F, -1.01F, 4.22F, 1.04F, 1.27F, 1.04F);
        arm.back(MIST, SLATE, 3.28F, .79F, 1.13F, -1.04F, 4.19F, -1.04F, 4.19F, 1.18F, 1.13F, 1.18F);
        arm.box(INK, 2.93F, -2.19F, 2.84F, 4.13F, .36F, 3.53F);
        arm.box(SILVER, 3.02F, -2.09F, 3.35F, 4.04F, -1.14F, 3.69F);
        arm.side(INK, SLATE, 4.49F, .53F, -2.69F, -1.71F, 2.69F, -1.71F, 2.69F, 1.42F, 0, 2.44F, -2.69F, 1.42F);
        arm.side(VENT, INK, 4.64F, .33F, -1.97F, -1.29F, 1.97F, -1.29F, 1.97F, 1.14F, -1.97F, 1.14F);
        arm.box(INK, 5.33F, -2.99F, -2.87F, 5.93F, 1.83F, 2.82F);
        arm.side(MIST, SILVER, 6.46F, .93F,
                -3.12F, -2.88F, 3.16F, -2.88F, 3.16F, .36F, 2.04F, 1.52F, -3.12F, 1.52F);
        arm.box(IVORY, 5.26F, -3.54F, -2.16F, 6.56F, -2.39F, 2.97F);
        arm.box(INK, 6.12F, -1.36F, -3.21F, 6.69F, -.35F, .88F);
        arm.box(LIGHT, 6.42F, -1.32F, -2.47F, 6.81F, -.42F, -1.54F);
        arm.box(GOLD, 5.38F, -1.37F, -3.33F, 6.54F, -.38F, -2.89F);
        arm.side(SLATE, INK, 3.79F, .68F, -1.78F, 2.1F, 2.43F, 1.57F, 2.43F, 4.69F, .39F, 5.12F, -1.78F, 4.14F);
        arm.box(SILVER, 2.34F, 2.01F, -2.65F, 3.89F, 2.91F, .51F);
        arm.box(INK, 3.44F, 2.27F, -1.61F, 4.04F, 4.39F, 1.44F);
        arm.box(SILVER, 3.81F, 2.81F, -.56F, 4.31F, 3.86F, .41F);
        arm.box(SLATE, 1.25F, 3.16F, -2.71F, 3.53F, 4.28F, -2.14F);
        arm.back(VENT, INK, 2.95F, .71F, .14F, 2.38F, 3.32F, 2.38F, 3.32F, 4.79F, 1.72F, 5.71F, .14F, 4.79F);
        arm.box(SILVER, 1.09F, 3.36F, 2.72F, 3.19F, 4.32F, 3.18F);
        arm.front(INK, SLATE, 2.85F, 5.58F,
                -.65F, 5.47F, 2.75F, 4.54F, 3.83F, 5.73F, 3.83F, 8.72F, 2.85F, 9.41F, -.65F, 8.19F);
        arm.front(MIST, SILVER, 3.04F, .41F, -.39F, 5.43F, 3.49F, 5.43F, 3.49F, 8.28F, -.39F, 8.28F);
        arm.box(SLATE, -.42F, 7.42F, -3.19F, 1.49F, 8.72F, -2.88F);
        arm.box(GOLD, 2.48F, 7.57F, -3.24F, 3.49F, 8.59F, -2.83F);
        arm.side(CERAMIC, SLATE, 4.19F, .68F, -2.78F, 5.49F, -.18F, 3.84F, 2.33F, 4.91F, 2.33F, 8.59F, -2.78F, 9.16F);
        arm.side(RAIL, INK, 4.53F, .51F, -1, 4.98F, .68F, 4.43F, .68F, 8.36F, -1, 8.58F);
        arm.box(LIGHT, 4.35F, 5.55F, -.67F, 4.67F, 7.45F, .22F);
        arm.back(IVORY, SLATE, 2.98F, .51F, .08F, 5.72F, 3.25F, 5.22F, 3.25F, 8.32F, .08F, 7.69F);
        arm.box(SLATE, 2.14F, 5.46F, 2.69F, 3.22F, 8.16F, 3.24F);
        arm.box(GOLD, 2.23F, 7.11F, 3.07F, 3.16F, 8.08F, 3.38F);
        arm.box(RIB, -.85F, 8.84F, -2.59F, 3.58F, 9.62F, 2.59F);
        arm.front(TREAD, INK, 2.68F, .42F, -.46F, 9.16F, 3.26F, 9.16F, 3.26F, 10.41F, -.46F, 10.41F);
        arm.side(SLATE, INK, 3.71F, .48F, -2.16F, 9.39F, 2.17F, 9.39F, 2.17F, 10.39F, -2.16F, 10.39F);
        return arm;
    }

    private static VoidArmorShell waist() {
        VoidArmorShell belt = new VoidArmorShell(1, 11);
        belt.box(RIB, -4.39F, 9.94F, -2.48F, 4.39F, 12.28F, 2.48F);
        belt.box(INK, -4.67F, 10.16F, -2.83F, 4.67F, 11.79F, 2.83F);
        belt.box(SLATE, -1.53F, 9.63F, -3.33F, 1.53F, 12.56F, -2.55F);
        belt.box(SOCKET, -1.41F, 10.05F, -3.55F, 1.41F, 12.15F, -3.03F);
        belt.box(GOLD, -.5F, 10.54F, -3.65F, .5F, 11.56F, -3.27F);
        belt.back(SLATE, INK, 3.23F, .64F, -1.79F, 10, 1.79F, 10, 1.79F, 11.3F, 1, 12.26F, -1, 12.26F, -1.79F, 11.3F);
        belt.box(INK, -1.52F, 10.08F, 3.02F, 1.52F, 11.9F, 3.71F);
        belt.back(MIST, SILVER, 3.84F, .52F, -.97F, 10.43F, .97F, 10.43F, .97F, 11.43F, -.97F, 11.43F);
        belt.beginPairs();
        belt.front(RAIL, SLATE, 3.14F, .48F, 1.83F, 10.18F, 4.12F, 10.18F, 4.12F, 11.74F, 1.83F, 11.74F);
        belt.front(IVORY, SLATE, 3.34F, .78F, 3.24F, 10.05F, 4.68F, 10.05F, 4.95F, 11.95F, 3.24F, 11.39F);
        belt.back(VENT, SLATE, 3.07F, .53F, 1.94F, 10.23F, 4.3F, 10.23F, 4.3F, 11.75F, 1.94F, 11.75F);
        belt.box(IVORY, 2.48F, 9.79F, 2.46F, 3.59F, 12.18F, 3.39F);
        return belt;
    }

    private static VoidArmorShell leg(int side) {
        VoidArmorShell leg = new VoidArmorShell(side, 6);
        float overlap = side > 0 ? .04F : 0;
        leg.box(LINING, -2.31F, -.28F - overlap, -2.32F - overlap, 2.31F, 8.43F + overlap, 2.32F + overlap);
        leg.front(INK, SLATE, 2.71F, .71F, -1.53F, .42F, 2.41F, .02F, 2.41F, 3.42F, .31F, 4.87F, -1.53F, 3.64F);
        leg.box(INLAY, -.71F, .39F, -2.97F, 2.4F, 3.22F, -2.41F);
        leg.box(SILVER, 1.34F, 2.99F, -3.14F, 2.47F, 4.02F, -2.55F);
        leg.side(SLATE, INK, 2.81F, .7F, -2.64F, -.14F, 2.46F, -.14F, 2.46F, 3.39F, -.03F, 4.5F, -2.64F, 3.26F);
        leg.side(MIST, SILVER, 3.22F, .74F, -2.44F, .18F, 1.98F, .18F, 1.98F, 2.34F, .04F, 3.88F, -2.44F, 2.35F);
        leg.back(RAIL, SLATE, 2.83F, .73F, .08F, .26F, 2.28F, .26F, 2.28F, 3.89F, .08F, 3.29F);
        leg.box(SILVER, 1.54F, .68F, 2.28F, 2.66F, 4.63F, 2.99F);
        leg.back(INLAY, SLATE, 3.22F, .73F, -1.24F, .44F, 2.32F, .44F, 2.32F, 1.94F, .98F, 3.18F, -1.24F, 2.21F);
        leg.box(INK, 1.29F, 3.61F, 2.52F, 2.81F, 5.36F, 3.14F);
        leg.box(GOLD, 1.52F, 4.01F, 2.95F, 2.53F, 5.01F, 3.36F);
        leg.box(RIB, -1.72F, 4.29F, -2.57F, 2.57F, 6.34F, 2.58F);
        leg.side(SOCKET, INK, 2.99F, .66F, -2.34F, 5.25F, -.34F, 3.64F, 1.74F, 5.25F, -.34F, 6.94F);
        leg.box(SILVER, 2.77F, 4.74F, -.84F, 3.19F, 5.76F, .19F);
        leg.box(SLATE, -1.57F, 4.38F, -3.08F, 2.54F, 6.66F, -2.28F);
        leg.front(MIST, SILVER, 3.59F, .84F, -1.36F, 4.49F, 2.47F, 4.49F, 2.47F, 5.85F, 1.55F, 6.77F, -.46F, 6.77F, -1.36F, 5.85F);
        leg.box(INK, 1.33F, 4.28F, -3.69F, 2.57F, 5.65F, -2.88F);
        leg.box(GOLD, 1.51F, 4.46F, -3.77F, 2.39F, 5.44F, -3.44F);
        leg.front(RAIL, INK, 2.89F, .72F, -.96F, 6.19F, 1.94F, 6.19F, 1.94F, 8.38F, -.96F, 8.38F);
        leg.back(IVORY, SLATE, 2.81F, .68F, -.81F, 6.24F, 2.43F, 5.74F, 2.43F, 8.41F, -.81F, 8.41F);
        leg.box(RAIL, -.33F, 5.28F, 2.36F, .86F, 7.49F, 3.09F);
        leg.side(VENT, INK, 2.79F, .59F, -1.31F, 6.04F, 2.49F, 5.57F, 2.49F, 8.08F, -1.31F, 8.08F);
        return leg;
    }

    private static VoidArmorShell foot(int side) {
        VoidArmorShell boot = new VoidArmorShell(side, 6);
        float overlap = side > 0 ? .04F : 0;
        boot.box(INK, -2.34F, 8.28F - overlap, -2.38F - overlap, 2.34F, 12.29F + overlap, 2.39F + overlap);
        boot.box(TREAD, -1.77F, 11.42F, -4.11F, 2.61F, 12.35F, 2.94F);
        boot.front(SLATE, INK, 3.08F, .81F, -1.64F, 8.2F, 2.39F, 7.56F, 2.39F, 10.54F, -1.64F, 10.59F);
        boot.box(CERAMIC, -1.08F, 7.97F, -3.29F, 1.92F, 10.08F, -2.78F);
        boot.front(MIST, SILVER, 3.94F, 1.54F, -1.65F, 10.07F, 2.54F, 10.07F, 2.54F, 11.64F, -1.65F, 11.64F);
        boot.box(SLATE, -1.7F, 11.17F, -4.18F, 2.57F, 11.72F, -3.38F);
        boot.side(IVORY, SLATE, 2.81F, .57F, -2.69F, 7.69F, 1.91F, 8.29F, 2.44F, 10.63F, .39F, 11.62F, -2.69F, 10.49F);
        boot.side(VENT, INK, 3.03F, .43F, -1.75F, 8.44F, 1.45F, 8.87F, 1.45F, 10.31F, -1.75F, 9.91F);
        boot.box(GOLD, 2.87F, 9.68F, .51F, 3.11F, 10.57F, 1.49F);
        boot.back(VENT, INK, 3.03F, .86F, -1.37F, 8.89F, 2.13F, 8.49F, 2.13F, 11.73F, -1.37F, 11.73F);
        boot.back(LIGHT, GOLD, 3.17F, .26F, -.33F, 10.34F, 1.3F, 10.34F, 1.3F, 10.76F, -.33F, 10.76F);
        return boot;
    }
}
