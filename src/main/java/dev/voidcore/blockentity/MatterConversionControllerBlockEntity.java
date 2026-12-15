package dev.voidcore.blockentity;

import dev.voidcore.registry.ModBlockEntities;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

public class MatterConversionControllerBlockEntity extends BlockEntity {

    private static final String NBT_RING_ID = "RingId";
    private static final String NBT_RING_ID_STATUS = "RingIdStatus";
    private static final String RING_ID_STATUS_INVALID = "invalid";

    public enum RingIdentityStatus {
        NEW,
        VALID,
        MIGRATED,
        INVALID
    }

    @Nullable
    private UUID ringId = UUID.randomUUID();
    private RingIdentityStatus ringIdentityStatus = RingIdentityStatus.NEW;
    private boolean identityNeedsSave = true;

    public MatterConversionControllerBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.MATTER_CONVERSION_CONTROLLER.get(), pos, state);
    }

    @Nullable
    public UUID getRingId() {
        return this.ringId;
    }

    public RingIdentityStatus getRingIdentityStatus() {
        return this.ringIdentityStatus;
    }

    public boolean hasUsableRingIdentity() {
        return this.ringId != null && this.ringIdentityStatus != RingIdentityStatus.INVALID;
    }

    @Override
    public void setLevel(Level level) {
        super.setLevel(level);
        if (this.identityNeedsSave) {
            this.identityNeedsSave = false;
            setChanged();
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (this.ringIdentityStatus == RingIdentityStatus.INVALID || this.ringId == null) {
            tag.remove(NBT_RING_ID);
            tag.putString(NBT_RING_ID_STATUS, RING_ID_STATUS_INVALID);
        } else {
            tag.putUUID(NBT_RING_ID, this.ringId);
            tag.remove(NBT_RING_ID_STATUS);
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains(NBT_RING_ID_STATUS)) {
            this.ringId = null;
            this.ringIdentityStatus = RingIdentityStatus.INVALID;
            this.identityNeedsSave = true;
        } else if (!tag.contains(NBT_RING_ID)) {
            if (this.ringIdentityStatus != RingIdentityStatus.MIGRATED || this.ringId == null) {
                this.ringId = UUID.randomUUID();
            }
            this.ringIdentityStatus = RingIdentityStatus.MIGRATED;
            this.identityNeedsSave = true;
        } else if (tag.hasUUID(NBT_RING_ID)) {
            UUID loadedRingId = tag.getUUID(NBT_RING_ID);
            if (isLegalRingId(loadedRingId)) {
                this.ringId = loadedRingId;
                this.ringIdentityStatus = RingIdentityStatus.VALID;
            } else {
                this.ringId = null;
                this.ringIdentityStatus = RingIdentityStatus.INVALID;
                this.identityNeedsSave = true;
            }
        } else {
            this.ringId = null;
            this.ringIdentityStatus = RingIdentityStatus.INVALID;
            this.identityNeedsSave = true;
        }
    }

    private static boolean isLegalRingId(UUID ringId) {
        return ringId.getMostSignificantBits() != 0L || ringId.getLeastSignificantBits() != 0L;
    }
}
