package dev.voidcore.blockentity;

import dev.voidcore.block.VoidTntBlock;
import dev.voidcore.logic.VoidTntVolume;
import dev.voidcore.registry.ModBlockEntities;
import dev.voidcore.world.VoidTerrain;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public class VoidTntBlockEntity extends BlockEntity {

    public static final String NBT_CURSOR = "cursor";

    private static final int CURSOR_IDLE = -1;

    private static final int BUDGET_PER_TICK = 128;

    private static final int NEXT_BATCH_DELAY = 1;

    private int cursor = CURSOR_IDLE;

    public VoidTntBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.VOID_TNT.get(), pos, state);
    }

    public void beginConversion() {
        this.cursor = 0;
        this.setChanged();
    }

    public void tickConversion(BlockState state) {
        if (!(this.level instanceof ServerLevel level)) {
            return;
        }
        if (this.cursor < 0) {
            return;
        }
        BlockPos origin = this.worldPosition;
        int size = state.getValue(VoidTntBlock.SIZE);
        VoidTntVolume volume = VoidTntVolume.at(
                origin.getX(), origin.getY(), origin.getZ(), size,
                level.getMinBuildHeight(), level.getMaxBuildHeight());
        int total = volume.count();

        int budget = BUDGET_PER_TICK;
        while (this.cursor < total && budget > 0) {
            int index = this.cursor;
            this.cursor++;
            budget--;

            int x = volume.xAt(index);
            int y = volume.yAt(index);
            int z = volume.zAt(index);
            BlockPos target = new BlockPos(x, y, z);

            if (target.equals(origin)) {
                continue;
            }

            VoidTerrain.convert(level, target);
        }

        this.setChanged();

        if (this.cursor >= total) {
            finish(level, origin);
        } else {
            level.scheduleTick(origin, state.getBlock(), NEXT_BATCH_DELAY);
        }
    }

    private void finish(ServerLevel level, BlockPos origin) {
        level.playSound(null, origin, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 1.0F, 0.6F);
        this.cursor = CURSOR_IDLE;
        this.setChanged();
        // The consumed charge leaves a void cell whose original state is air.
        if (level.setBlock(origin, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL)) {
            VoidTerrain.convert(level, origin);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt(NBT_CURSOR, this.cursor);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.cursor = tag.contains(NBT_CURSOR) ? tag.getInt(NBT_CURSOR) : CURSOR_IDLE;
    }
}
