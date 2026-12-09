package dev.voidcore.compat.ae2;

import appeng.api.config.Actionable;
import appeng.api.features.GridLinkables;
import appeng.api.features.IGridLinkableHandler;
import appeng.api.ids.AEComponents;
import appeng.api.implementations.blockentities.IWirelessAccessPoint;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.storage.MEStorage;
import dev.voidcore.armor.VoidArmorItem;
import dev.voidcore.armor.VoidArmorModule;
import dev.voidcore.registry.ModItems;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * 虚空头盔的 ME 无线链接：绑定方式与生效条件全部沿用 AE2 无线终端那套。
 *
 * <h2>绑定</h2>
 *
 * <p>把头盔放进 ME 无线访问点界面的<b>链接槽</b>即可 —— AE2 会问
 * {@link GridLinkables} 要本物品的 {@link IGridLinkableHandler}，
 * 拿到后把访问点位置写进 {@code AEComponents.WIRELESS_LINK_TARGET}。
 * 本模组不自己做绑定界面，也不需要额外网络包。</p>
 *
 * <h2>生效条件</h2>
 *
 * <p>与 {@code WirelessTerminalMenuHost#getAccessPointSignal} 同口径：
 * 同维度、区块已加载、该位置确实是无线访问点、访问点 {@code isActive()}、
 * 且玩家在它的 {@code getRange()} 之内。任何一条不满足都返回 {@code null}，
 * 调用方据此退回背包。</p>
 *
 * <p><b>不强制加载区块</b>：玩家走远导致区块卸载时就是「够不着」，不是「去把它加载出来」。</p>
 */
public final class VoidArmorWirelessLink {

    private static final IGridLinkableHandler HANDLER = new IGridLinkableHandler() {
        @Override
        public boolean canLink(ItemStack stack) {
            return true;
        }

        @Override
        public void link(ItemStack itemStack, GlobalPos pos) {
            itemStack.set(AEComponents.WIRELESS_LINK_TARGET, pos);
        }

        @Override
        public void unlink(ItemStack itemStack) {
            itemStack.remove(AEComponents.WIRELESS_LINK_TARGET);
        }
    };

    private VoidArmorWirelessLink() {
    }

    /** 注册头盔的链接能力。必须在物品注册完成之后调用（common setup）。 */
    public static void register() {
        GridLinkables.register(ModItems.VOID_ARMOR_HELMET.get(), HANDLER);
    }

    /**
     * 该玩家此刻能否从网络汲取结晶；不能则 {@code null}。
     *
     * <p>模块是否生效与链接是否可用是<b>两条独立判定</b>，这里一并做完 ——
     * 调用方只问这一个问题，不必自己记得先查模块。</p>
     */
    @Nullable
    public static IGrid siphonGrid(ServerPlayer player) {
        if (player == null || !VoidArmorItem.isModuleActive(player, VoidArmorModule.SIPHON)) {
            return null;
        }
        ItemStack helmet = player.getItemBySlot(EquipmentSlot.HEAD);
        GlobalPos linked = helmet.get(AEComponents.WIRELESS_LINK_TARGET);
        if (linked == null) {
            return null;
        }
        ServerLevel linkedLevel = player.getServer() == null ? null : player.getServer().getLevel(linked.dimension());
        if (linkedLevel == null || linkedLevel != player.level()) {
            // 跨维度不是同一个位置，也不是访问点范围能覆盖的。
            return null;
        }
        if (!linkedLevel.hasChunkAt(linked.pos())) {
            return null;
        }
        if (!(linkedLevel.getBlockEntity(linked.pos()) instanceof IWirelessAccessPoint accessPoint)) {
            return null;
        }
        if (!accessPoint.isActive()) {
            return null;
        }
        double range = accessPoint.getRange();
        if (!(range > 0.0D)) {
            return null;
        }
        double offX = linked.pos().getX() - player.getX();
        double offY = linked.pos().getY() - player.getY();
        double offZ = linked.pos().getZ() - player.getZ();
        if (offX * offX + offY * offY + offZ * offZ >= range * range) {
            return null;
        }
        return accessPoint.getGrid();
    }

    /**
     * 这个玩家现在还有没有虚空结晶可扣（背包或网络）。
     *
     * <p>创造模式恒为 {@code true}。网络侧走 {@code SIMULATE}，不实际扣。</p>
     */
    public static boolean hasVoidCrystal(ServerPlayer player) {
        if (player == null) {
            return false;
        }
        if (player.getAbilities().instabuild) {
            return true;
        }
        if (findInventoryCrystal(player) != null) {
            return true;
        }
        IGrid grid = siphonGrid(player);
        return grid != null && extractFromNetwork(grid, player, 1, Actionable.SIMULATE) >= 1;
    }

    /**
     * 扣一颗虚空结晶：<b>先背包、后网络</b>。创造模式不扣任何东西、恒成功。
     *
     * <p>顺序与侵蚀领域一致：身上有结晶时不去动网络库存。</p>
     */
    public static boolean consumeVoidCrystal(ServerPlayer player) {
        if (player == null) {
            return false;
        }
        if (player.getAbilities().instabuild) {
            return true;
        }
        ItemStack crystal = findInventoryCrystal(player);
        if (crystal != null) {
            crystal.shrink(1);
            player.getInventory().setChanged();
            return true;
        }
        IGrid grid = siphonGrid(player);
        return grid != null && extractFromNetwork(grid, player, 1, Actionable.MODULATE) >= 1;
    }

    @Nullable
    private static ItemStack findInventoryCrystal(ServerPlayer player) {
        var inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack slot = inventory.getItem(i);
            if (slot.is(ModItems.VOID_CORE.get())) {
                return slot;
            }
        }
        return null;
    }

    private static long extractFromNetwork(IGrid grid, ServerPlayer player, int amount, Actionable action) {
        MEStorage storage = grid.getStorageService().getInventory();
        return storage.extract(AEItemKey.of(ModItems.VOID_CORE.get()), amount, action,
                IActionSource.ofPlayer(player));
    }
}
