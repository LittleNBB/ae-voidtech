package dev.voidcore.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.voidcore.armor.erosion.VoidErosionClientState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
public abstract class ErosionCloudMixin {
    @Inject(method = "renderClouds", at = @At("HEAD"), cancellable = true, require = 1)
    private void voidcore$hideEnclosedClouds(PoseStack poses, Matrix4f view, Matrix4f projection, float partialTick,
                                             double eyeX, double eyeY, double eyeZ, CallbackInfo callback) {
        var level = Minecraft.getInstance().level;
        if (level == null || VoidErosionClientState.fields().isEmpty()) return;
        var field = VoidErosionClientState.covering(level.dimension().location(), BlockPos.containing(eyeX, eyeY, eyeZ));
        if (field != null && field.layers() == field.sphere().layerCount()) callback.cancel();
    }
}
