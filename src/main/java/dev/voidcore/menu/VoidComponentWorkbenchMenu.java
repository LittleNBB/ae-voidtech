package dev.voidcore.menu;

import dev.voidcore.VoidCore;
import dev.voidcore.blockentity.VoidComponentWorkbenchBlockEntity;
import dev.voidcore.registry.ModMenus;
import dev.voidcore.workbench.VoidWorkbenchAdapters;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;
import net.neoforged.neoforge.items.SlotItemHandler;
import org.jetbrains.annotations.Nullable;

/**
 * 虚空元件工作台的菜单：一格设备槽 + 一格模块输入槽 + 玩家背包。
 *
 * <h2>为什么模块输入槽是真实槽位</h2>
 *
 * <p>装卸如果走「点击背包里的模块」，就得自己发包、自己算光标、自己处理堆叠拆分；
 * 而一个真实槽位把这一切交给原版，点击、Shift 点击、堆叠语义全部免费且正确。
 * 输入槽里的模块由 {@link #broadcastChanges()} 每个服务端 tick 装走一颗，
 * 装不下的（已装同种、槽位不匹配）会原样留在槽里，不会被吞。</p>
 *
 * <h2>卸载为什么走 clickMenuButton</h2>
 *
 * <p>已装模块是渲染出来的列表而不是槽位（下标不固定、每种数量可变），
 * 所以点它要发一个意图。{@code clickMenuButton} 是原版已有的通道，
 * 服务端在这里按<b>下标取 typeId</b>再拆，不信客户端传来的任何内容。</p>
 *
 * <h2>为什么断线归还也挂在这个类上</h2>
 *
 * <p>原版 {@code ServerPlayer.disconnect()} 只把 {@code disconnected} 置真，
 * 不会调用 {@code doCloseContainer()}，所以只覆写 {@link #removed(Player)}
 * 覆盖不到断线。{@code PlayerLoggedOutEvent} 在 {@code PlayerList.remove()}
 * 里、玩家数据保存之前触发；在这个时机清空菜单的临时输入槽，归还到背包的
 * 物品仍会被写进玩家存档。清理 owner 与容器 owner 放在同一个类里，
 * 避免第二个模块对同一份输入槽重复归还或漏归还。</p>
 */
@EventBusSubscriber(modid = VoidCore.MODID)
public final class VoidComponentWorkbenchMenu extends AbstractContainerMenu {

    private static final int DEVICE_SLOT = 0;
    private static final int INPUT_SLOT = 1;
    private static final int INPUT_CONTAINER_SLOT = 0;
    private static final int FIRST_PLAYER_SLOT = 2;
    private static final int PLAYER_SLOT_COUNT = 36;

    @Nullable
    private final VoidComponentWorkbenchBlockEntity workbench;
    private final SimpleContainer inputContainer = new SimpleContainer(1);

    /** 服务端构造。 */
    public VoidComponentWorkbenchMenu(int containerId, Inventory playerInventory,
                                      VoidComponentWorkbenchBlockEntity workbench) {
        super(ModMenus.VOID_COMPONENT_WORKBENCH.get(), containerId);
        this.workbench = workbench;
        addSlots(playerInventory, workbench.getDeviceInventory());
    }

    /**
     * 客户端构造：从 buffer 读回方块坐标再解析方块实体。
     *
     * <p>解析不到时用一个空的占位 handler 顶上 —— 槽位下标必须与服务端一致，
     * 少加一个槽会让后面所有背包槽错位。玩家刚点开方块时区块必然已加载，
     * 真正走到占位分支只可能是菜单开着的过程中区块被卸载，
     * 而那种情况 {@link #stillValid} 已经在服务端把菜单关掉了。</p>
     */
    public VoidComponentWorkbenchMenu(int containerId, Inventory playerInventory, FriendlyByteBuf buf) {
        super(ModMenus.VOID_COMPONENT_WORKBENCH.get(), containerId);
        BlockPos pos = buf.readBlockPos();
        this.workbench = playerInventory.player.level().getBlockEntity(pos)
                instanceof VoidComponentWorkbenchBlockEntity be ? be : null;
        addSlots(playerInventory,
                this.workbench != null ? this.workbench.getDeviceInventory() : new ItemStackHandler(1));
    }

    private void addSlots(Inventory playerInventory, IItemHandler deviceHandler) {
        addSlot(new SlotItemHandler(deviceHandler, 0, 26, 18));
        addSlot(new ModuleInputSlot(INPUT_CONTAINER_SLOT, 134, 18));
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(playerInventory, col + row * 9 + 9, 8 + col * 18, 120 + row * 18));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlot(new Slot(playerInventory, col, 8 + col * 18, 176));
        }
    }

    /** 已装模块（渲染与卸载下标都用它）。 */
    public List<ItemStack> getModuleList() {
        return this.workbench == null ? List.of() : this.workbench.getModuleList();
    }

    public boolean hasDevice() {
        return this.workbench != null && !this.workbench.getDevice().isEmpty();
    }

    /**
     * 每个服务端 tick 把输入槽里的模块装进设备。
     *
     * <p>一次只装一颗且装到装不动为止：每种模块有上限，装满后剩下的会留在槽里，
     * 玩家能直接看到「这一颗装不进去」，而不是被静默吞掉。</p>
     */
    @Override
    public void broadcastChanges() {
        if (this.workbench != null && this.workbench.getLevel() != null
                && !this.workbench.getLevel().isClientSide()) {
            installFromInput();
        }
        super.broadcastChanges();
    }

    /**
     * 菜单关闭或服务端移除玩家时，归还还没装进设备的临时输入模块。
     *
     * <p>{@code super.removed(player)} 先处理光标栈（原版在玩家断线/死亡时
     * 会把光标物品直接掉落在玩家位置），然后才清理本菜单自己的输入容器。
     * 两个容器互相独立，不会争抢同一份物品。</p>
     *
     * <p>用 {@code try/finally} 是为了保证即使原版或其他 mod 的光标处理抛出
     * 异常，玩家暂存在输入槽里的模块仍然会被归还；{@link #returnPendingInput(Player)}
     * 本身先清空来源再交付，重复调用不会复制物品。</p>
     *
     * <p>客户端关闭界面同样会调用 {@code removed(player)}，但那是本地镜像；
     * 这里只在 {@link ServerPlayer} 上执行真正的归还。</p>
     */
    @Override
    public void removed(Player player) {
        try {
            super.removed(player);
        } finally {
            if (player instanceof ServerPlayer) {
                returnPendingInput(player);
            }
        }
    }

    /**
     * 断线兜底：原版断线不会走 {@code doCloseContainer()}，需要主动清理一次。
     *
     * <p>{@code PlayerLoggedOutEvent} 由 {@code PlayerList.remove()} 在
     * {@code save()} 之前触发，此时归还到背包的物品仍会被写进玩家存档；
     * 如果菜单已经正常关闭过，输入槽早已为空，这里不会重复归还。</p>
     */
    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player
                && player.containerMenu instanceof VoidComponentWorkbenchMenu menu) {
            menu.removed(player);
        }
    }

    /**
     * 把输入槽里剩下的未安装模块还给玩家：背包优先，背包放不下才掉落在玩家位置。
     *
     * <p>先 {@code removeItemNoUpdate} 把来源清空，再交给
     * {@link #giveToPlayer(Player, ItemStack)}。已成功安装的模块在
     * {@link #installFromInput()} 里已经逐颗从同一容器扣除，不会出现在这里；
     * 重复调用（正常关闭 + 断线兜底）第二次看到的只是空容器，因此不会复制。</p>
     */
    private void returnPendingInput(Player player) {
        ItemStack pending = this.inputContainer.removeItemNoUpdate(INPUT_CONTAINER_SLOT);
        if (!pending.isEmpty()) {
            giveToPlayer(player, pending);
        }
    }

    private void installFromInput() {
        ItemStack pending = this.inputContainer.getItem(0);
        while (!pending.isEmpty() && this.workbench != null
                && this.workbench.installOneModule(pending.copyWithCount(1))) {
            pending.shrink(1);
            playSound(1.4F);
        }
        if (pending.isEmpty()) {
            this.inputContainer.setItem(0, ItemStack.EMPTY);
        }
    }

    /** 「拆全部」的按钮 id 偏移：{@code id >= ALL_OFFSET} 表示拆光第 {@code id - ALL_OFFSET} 行。 */
    public static final int ALL_OFFSET = 1000;

    /** 卸载界面上第 {@code id} 行的那颗模块，交给玩家。 */
    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (this.workbench == null || player.isSpectator() || !stillValid(player)) {
            return false;
        }
        boolean all = id >= ALL_OFFSET;
        int index = all ? id - ALL_OFFSET : id;
        List<ItemStack> list = this.workbench.getModuleList();
        if (index < 0 || index >= list.size()) {
            return false;
        }
        String typeId = this.workbench.currentAdapter()
                .map(adapter -> adapter.moduleTypeId(list.get(index)))
                .orElse("");
        if (typeId.isEmpty()) {
            return false;
        }
        ItemStack removed = all
                ? this.workbench.uninstallAllModule(typeId)
                : this.workbench.uninstallOneModule(typeId);
        if (removed.isEmpty()) {
            return false;
        }
        giveToPlayer(player, removed);
        playSound(0.9F);
        return true;
    }

    /**
     * 把要归还的模块交给玩家：背包优先，背包放不下时掉落在玩家位置。
     *
     * <p>整栈直接委托目标版本原版 {@link Inventory#placeItemBackInInventory(ItemStack)}：
     * 它内部按剩余量循环（先找可叠加槽、再找空槽、按最大堆叠拆分），只有确实
     * 没有任何空间时才调用 {@code player.drop(stack, false)}。</p>
     *
     * <p>卸载与关闭/断线归还共用本方法，堆叠拆分、剩余物品掉落及槽位同步
     * 统一采用原版实现。</p>
     */
    private void giveToPlayer(Player player, ItemStack stack) {
        player.getInventory().placeItemBackInInventory(stack);
    }

    private void playSound(float pitch) {
        if (this.workbench != null && this.workbench.getLevel() != null) {
            this.workbench.getLevel().playSound(null, this.workbench.getBlockPos(),
                    SoundEvents.ITEM_PICKUP, SoundSource.BLOCKS, 0.6F, pitch);
        }
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = this.slots.get(index);
        if (!slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = slot.getItem();
        ItemStack original = stack.copy();

        if (index == DEVICE_SLOT) {
            if (!moveItemStackTo(stack, FIRST_PLAYER_SLOT, FIRST_PLAYER_SLOT + PLAYER_SLOT_COUNT, true)) {
                return ItemStack.EMPTY;
            }
        } else if (index == INPUT_SLOT) {
            if (!moveItemStackTo(stack, FIRST_PLAYER_SLOT, FIRST_PLAYER_SLOT + PLAYER_SLOT_COUNT, true)) {
                return ItemStack.EMPTY;
            }
        } else if (VoidWorkbenchAdapters.get(stack).isPresent()) {
            if (!moveItemStackTo(stack, DEVICE_SLOT, DEVICE_SLOT + 1, false)) {
                return ItemStack.EMPTY;
            }
        } else if (this.workbench != null && this.workbench.canInstallOne(stack)) {
            if (!moveItemStackTo(stack, INPUT_SLOT, INPUT_SLOT + 1, false)) {
                return ItemStack.EMPTY;
            }
        } else {
            return ItemStack.EMPTY;
        }

        if (stack.isEmpty()) {
            slot.set(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        if (stack.getCount() == original.getCount()) {
            return ItemStack.EMPTY;
        }
        slot.onTake(player, stack);
        return original;
    }

    @Override
    public boolean stillValid(Player player) {
        if (this.workbench == null) {
            return true;
        }
        Level level = player.level();
        return player.isAlive()
                && this.workbench.getLevel() == level
                && !this.workbench.isRemoved()
                && player.canInteractWithBlock(this.workbench.getBlockPos(), 0.0);
    }

    /** 模块输入槽：只收「此刻真的装得进去」的模块。 */
    private final class ModuleInputSlot extends Slot {

        private ModuleInputSlot(int containerIndex, int x, int y) {
            super(inputContainer, containerIndex, x, y);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return workbench != null && workbench.canInstallOne(stack);
        }

        @Override
        public int getMaxStackSize() {
            return 64;
        }
    }
}
