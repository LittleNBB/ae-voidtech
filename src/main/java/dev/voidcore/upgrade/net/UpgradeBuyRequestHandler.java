package dev.voidcore.upgrade.net;

import dev.voidcore.VoidCore;
import dev.voidcore.blockentity.PowerCoreBlockEntity;
import dev.voidcore.menu.PowerCoreMenu;
import dev.voidcore.upgrade.UpgradeNode;
import dev.voidcore.upgrade.UpgradeTreeHolder;
import dev.voidcore.upgrade.server.ServerUpgradeAccess;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 服务端处理购买请求。
 *
 * <h2>校验顺序（用户审查 §1）</h2>
 * <pre>
 * ① generation 匹配？   不匹配 → 拒绝 + 提示刷新（界面已过期，节点含义可能已变）
 * ② 当前快照里有这节点？  没有   → 拒绝（被删 / 被隔离）
 * ③ 节点可购买？         否     → 拒绝（数据包 enabled=false）
 * ④ 交给 BE 重新验证 + 计价 + 扣材料
 * </pre>
 *
 * <p><b>为什么先比 generation</b>：如果先按 nodeId 查节点，一个「旧界面 + 恰好仍存在的节点」
 * 会通过前两步 —— 玩家点的是槽位 2（他以为是 node_c），而 node_c 在新快照里也还在，
 * 只是位置变了。这时服务端会以为他想买 node_c 并「验证通过」。
 * 先比版本能直接识别「这个界面用的是旧数据」，语义上更准确，也更安全。</p>
 *
 * <h2>为什么不复用 clickMenuButton</h2>
 * 那个通道只有 1 个 int，装不下「身份 + 版本」。既然要做对，就单独一个包，
 * 顺便把身份从「位置」改成「稳定 id」。
 */
public final class UpgradeBuyRequestHandler {

    private UpgradeBuyRequestHandler() {
    }

    public static void handle(UpgradeBuyRequestPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            UpgradeBuyRequestPayload.Result result = process(payload, player);
            logResult(payload, player, result);
        });
    }

    /** 真正校验逻辑，抽出来便于阅读与未来单测。 */
    private static UpgradeBuyRequestPayload.Result process(UpgradeBuyRequestPayload payload, ServerPlayer player) {
        // ① 版本一致性：界面是否基于当前快照
        UpgradeTreeHolder.current();
        var snapshot = UpgradeTreeHolder.current();
        if (snapshot == null) {
            // 服务端自己没有可用树：请求无从校验
            player.displayClientMessage(
                    Component.translatable("voidcore.msg.upgrade.unavailable"), true);
            return UpgradeBuyRequestPayload.Result.NOT_PURCHASABLE;
        }
        int currentGeneration = snapshot.generation();
        if (payload.expectedGeneration() != currentGeneration) {
            // 不静默丢弃：明确告诉玩家数据已更新，让他重新打开界面
            player.displayClientMessage(
                    Component.translatable("voidcore.msg.upgrade.stale"),
                    true);
            return UpgradeBuyRequestPayload.Result.STALE_GENERATION;
        }

        // ② 当前快照里有没有这个节点（用 id，不用位置）
        String rawId = payload.nodeId().toString();
        UpgradeNode node = ServerUpgradeAccess.node(rawId).orElse(null);
        if (node == null) {
            player.displayClientMessage(
                    Component.translatable("voidcore.msg.upgrade.locked"), false);
            return UpgradeBuyRequestPayload.Result.NODE_NOT_FOUND;
        }

        // ③ 数据包说它不可购买
        if (!node.enabled()) {
            player.displayClientMessage(
                    Component.translatable("voidcore.msg.upgrade.locked"), false);
            return UpgradeBuyRequestPayload.Result.NOT_PURCHASABLE;
        }

        // ④ 找到玩家刚打开的那个核心，交给它重新验证 + 计价 + 扣材料
        PowerCoreBlockEntity core = resolveCore(player);
        if (core == null) {
            return UpgradeBuyRequestPayload.Result.INVALID;
        }
        boolean ok = core.tryUpgrade(node.id(), player);
        return ok ? UpgradeBuyRequestPayload.Result.OK : UpgradeBuyRequestPayload.Result.NOT_PURCHASABLE;
    }

    /**
     * 从玩家当前打开的菜单反查核心。
     *
     * <p>不从包里的坐标取：那等于让客户端指定「给哪个核心升级」，
     * 一个精心构造的包就能远程升级任意位置的核心。这里只认「玩家此刻真的开着这个菜单」。</p>
     */
    private static PowerCoreBlockEntity resolveCore(ServerPlayer player) {
        if (player.containerMenu instanceof PowerCoreMenu menu) {
            return menu.getCoreForPurchase();
        }
        return null;
    }

    private static void logResult(UpgradeBuyRequestPayload payload, ServerPlayer player,
                                  UpgradeBuyRequestPayload.Result result) {
        if (result == UpgradeBuyRequestPayload.Result.OK) {
            VoidCore.LOGGER.debug("[voidcore] 购买成功：{} by {}",
                    payload.describe(), player.getGameProfile().getName());
        } else {
            VoidCore.LOGGER.info("[voidcore] 购买被拒（{}）：{} by {}",
                    result, payload.describe(), player.getGameProfile().getName());
        }
    }
}
