package dev.voidcore.registry;

import dev.voidcore.VoidCore;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

public final class ModAttachments {
    public static final DeferredRegister<AttachmentType<?>> REGISTER =
            DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, VoidCore.MODID);

    public static final DeferredHolder<AttachmentType<?>, AttachmentType<CompoundTag>> VOID_TERRAIN =
            REGISTER.register("void_terrain", () -> AttachmentType.builder(() -> new CompoundTag())
                    .serialize(CompoundTag.CODEC, data -> !data.isEmpty())
                    .build());

    private ModAttachments() {}
}
