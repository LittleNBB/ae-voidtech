package dev.voidcore.armor.erosion;

import dev.voidcore.armor.net.VoidErosionFieldStatePayload;
import dev.voidcore.logic.VoidErosionExposure;
import dev.voidcore.logic.VoidErosionFieldState;
import dev.voidcore.logic.VoidSphereGeometry;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

public final class VoidErosionClientState {
    public record View(ResourceLocation dimension, BlockPos center, VoidSphereGeometry sphere,
                       int layers, BitSet released) {
        public boolean covers(BlockPos pos) {
            return VoidErosionExposure.covers(layers, pos.getX() - center.getX(),
                    pos.getY() - center.getY(), pos.getZ() - center.getZ());
        }

        public boolean releasedAt(BlockPos pos) {
            return released.get(sphere.ownershipIndex(pos.getX() - center.getX(),
                    pos.getY() - center.getY(), pos.getZ() - center.getZ()));
        }
    }

    private static volatile List<View> fields = List.of();

    private VoidErosionClientState() {}

    public static List<View> fields() { return fields; }

    public static void accept(VoidErosionFieldStatePayload payload) {
        if (payload.radius() == 0) {
            clear();
            return;
        }
        List<View> next = new ArrayList<>(fields);
        next.removeIf(view -> view.dimension().equals(payload.dimension()) && view.center().equals(payload.center()));
        if (payload.layers() > 0) {
            VoidSphereGeometry sphere = VoidSphereGeometry.ofEffectiveRadius(payload.radius());
            next.add(new View(payload.dimension(), payload.center(), sphere, payload.layers(),
                    VoidErosionFieldState.decodeReleased(sphere, payload.released())));
        }
        fields = List.copyOf(next);
    }

    public static void clear() { fields = List.of(); }

    @Nullable
    public static View covering(ResourceLocation dimension, BlockPos pos) {
        List<View> current = fields;
        for (int index = 0; index < current.size(); index++) {
            View view = current.get(index);
            if (view.dimension().equals(dimension) && view.covers(pos)) return view;
        }
        return null;
    }

    public static boolean convertedAt(ResourceLocation dimension, BlockPos pos) {
        View view = covering(dimension, pos);
        return view != null && !view.releasedAt(pos);
    }
}
