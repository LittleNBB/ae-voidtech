package dev.voidcore.upgrade.net;

import dev.voidcore.blockentity.MatterInputConfiguration;
import dev.voidcore.blockentity.PowerCoreBlockEntity;
import dev.voidcore.menu.UpgradeTreeMenu;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Handles configuration requests against the core bound to the player's open menu. */
public final class MatterInputConfigurationHandler {

    private MatterInputConfigurationHandler() {
    }

    public static void registerPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(MatterInputConfigurationRequestPayload.PROTOCOL_VERSION);
        registrar.playToServer(MatterInputConfigurationRequestPayload.TYPE,
                MatterInputConfigurationRequestPayload.STREAM_CODEC, MatterInputConfigurationHandler::handle);
        registrar.playToClient(MatterInputConfigurationSyncPayload.TYPE,
                MatterInputConfigurationSyncPayload.STREAM_CODEC, MatterInputConfigurationSyncPayload::handle);
    }

    public static void handle(MatterInputConfigurationRequestPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)
                || !(player.containerMenu instanceof UpgradeTreeMenu menu)
                || menu.containerId != payload.containerId()
                || !menu.stillValid(player)) {
            return;
        }
        if (!valid(payload.configuration())) {
            return;
        }
        PowerCoreBlockEntity core = menu.getCoreForPurchase();
        if (core == null) {
            return;
        }
        core.setMatterInputConfiguration(payload.configuration());
        PacketDistributor.sendToPlayer(player, new MatterInputConfigurationSyncPayload(
                menu.containerId, core.matterInputConfiguration()));
    }

    public static void sendInitial(UpgradeTreeMenu menu, ServerPlayer player) {
        if (player.containerMenu != menu || !menu.stillValid(player)) {
            return;
        }
        var core = menu.getCoreForPurchase();
        MatterInputConfiguration configuration = core == null
                ? MatterInputConfiguration.defaults() : core.matterInputConfiguration();
        PacketDistributor.sendToPlayer(player,
                new MatterInputConfigurationSyncPayload(menu.containerId, configuration));
    }

    private static boolean valid(dev.voidcore.blockentity.MatterInputConfiguration configuration) {
        return validChannel(configuration.item())
                && validChannel(configuration.fluid())
                && validChannel(configuration.chemical());
    }

    private static boolean validChannel(
            dev.voidcore.blockentity.MatterInputConfiguration.ChannelSettings settings) {
        return settings != null
                && settings.limitState() != null
                && settings.fixedLimit() >= 1
                && settings.whitelist().size()
                <= dev.voidcore.blockentity.MatterInputConfiguration.MAX_WHITELIST_ENTRIES;
    }
}
