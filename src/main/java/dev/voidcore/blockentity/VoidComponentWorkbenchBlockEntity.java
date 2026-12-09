package dev.voidcore.blockentity;

import appeng.blockentity.grid.AENetworkedBlockEntity;
import dev.voidcore.registry.ModBlockEntities;
import dev.voidcore.workbench.VoidWorkbenchAdapter;
import dev.voidcore.workbench.VoidWorkbenchAdapters;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.items.ItemStackHandler;

/**
 * 虚空元件工作台的方块实体：一格「待配置物品」库存 + ME 网格节点。
 *
 * <h2>为什么物品留在方块里而不是菜单槽里</h2>
 *
 * <p>玩家可以放下物品走开，关掉界面也不会把东西弹出来；拆除时由
 * {@link #addAdditionalDrops} 归还。配置数据本身始终写在物品栈的数据组件上，
 * 方块实体<b>不持有任何配置状态</b> —— 它只是给那个栈提供一个落脚点。</p>
 *
 * <h2>为什么接 ME 网格</h2>
 *
 * <p>与闪电科技的过载装备工作台同构，也是 {@code AENetworkedBlockEntity}。
 * 节点不耗电、不占频道（{@code setIdlePowerUsage(0).setFlags()}），
 * 当前不注册任何服务 —— 它只是让工作台成为网络上的一员，
 * 后续要给「网络供晶模块」解析核心网格时不必再改方块实体类型。</p>
 */
public class VoidComponentWorkbenchBlockEntity extends AENetworkedBlockEntity {

    private static final String NBT_DEVICE = "device";

    private final ItemStackHandler deviceInventory = new ItemStackHandler(1) {
        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return VoidWorkbenchAdapters.get(stack).isPresent();
        }

        @Override
        protected void onContentsChanged(int slot) {
            ItemStack device = getStackInSlot(slot);
            VoidWorkbenchAdapters.get(device).ifPresent(adapter -> adapter.onDeviceInserted(device));
            VoidComponentWorkbenchBlockEntity.this.setChanged();
        }
    };

    public VoidComponentWorkbenchBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.VOID_COMPONENT_WORKBENCH.get(), pos, state);
        // 不自耗电、不要求频道：工作台是配置站，不参与网络结算。
        getMainNode().setIdlePowerUsage(0.0D).setFlags();
    }

    public ItemStackHandler getDeviceInventory() {
        return this.deviceInventory;
    }

    /** 设备槽里的物品；空则 {@link ItemStack#EMPTY}。 */
    public ItemStack getDevice() {
        return this.deviceInventory.getStackInSlot(0);
    }

    /** 设备槽里的物品由哪个适配器配置；槽空或不可配置则空。 */
    public Optional<VoidWorkbenchAdapter> currentAdapter() {
        return VoidWorkbenchAdapters.get(getDevice());
    }

    public List<ItemStack> getModuleList() {
        return currentAdapter().map(adapter -> adapter.listModules(getDevice())).orElse(List.of());
    }

    public boolean canInstallOne(ItemStack candidate) {
        return currentAdapter().map(adapter -> adapter.canInstallOne(getDevice(), candidate)).orElse(false);
    }

    /** 装一颗；成功才通知适配器并标脏。 */
    public boolean installOneModule(ItemStack candidate) {
        Optional<VoidWorkbenchAdapter> adapter = currentAdapter();
        if (adapter.isEmpty() || !adapter.get().installOne(getDevice(), candidate)) {
            return false;
        }
        onModulesChanged(adapter.get());
        return true;
    }

    /** 拆一颗；拆下来的是空栈则不通知。 */
    public ItemStack uninstallOneModule(String typeId) {
        Optional<VoidWorkbenchAdapter> adapter = currentAdapter();
        if (adapter.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ItemStack removed = adapter.get().uninstallOne(getDevice(), typeId);
        if (!removed.isEmpty()) {
            onModulesChanged(adapter.get());
        }
        return removed;
    }

    /** 一次拆下该种的全部。 */
    public ItemStack uninstallAllModule(String typeId) {
        Optional<VoidWorkbenchAdapter> adapter = currentAdapter();
        if (adapter.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ItemStack removed = adapter.get().uninstallAll(getDevice(), typeId);
        if (!removed.isEmpty()) {
            onModulesChanged(adapter.get());
        }
        return removed;
    }

    private void onModulesChanged(VoidWorkbenchAdapter adapter) {
        adapter.onModulesChanged(getDevice());
        // 组件是原地改的，ItemStackHandler 不会自己通知；这里显式标脏让存档与界面跟上。
        this.setChanged();
    }

    @Override
    public void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put(NBT_DEVICE, this.deviceInventory.serializeNBT(registries));
    }

    @Override
    public void loadTag(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadTag(tag, registries);
        if (tag.contains(NBT_DEVICE)) {
            this.deviceInventory.deserializeNBT(registries, tag.getCompound(NBT_DEVICE));
        }
    }

    @Override
    public void addAdditionalDrops(Level level, BlockPos pos, List<ItemStack> drops) {
        super.addAdditionalDrops(level, pos, drops);
        ItemStack device = getDevice();
        if (!device.isEmpty()) {
            drops.add(device.copy());
            this.deviceInventory.setStackInSlot(0, ItemStack.EMPTY);
        }
    }
}
