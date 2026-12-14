package dev.voidcore;

import com.mojang.logging.LogUtils;
import dev.voidcore.blockentity.PowerCoreBlockEntity;
import dev.voidcore.blockentity.VoidComponentWorkbenchBlockEntity;
import dev.voidcore.compat.ae2.VoidArmorWirelessLink;
import dev.voidcore.registry.ModArmorMaterials;
import dev.voidcore.registry.ModAttachments;
import dev.voidcore.registry.ModBlockEntities;
import dev.voidcore.registry.ModBlocks;
import dev.voidcore.registry.ModCapabilities;
import dev.voidcore.registry.ModCreativeTabs;
import dev.voidcore.registry.ModDataComponents;
import dev.voidcore.registry.ModItems;
import dev.voidcore.registry.ModMenus;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.common.NeoForge;
import dev.voidcore.upgrade.UpgradeNodeLoader;
import dev.voidcore.upgrade.net.UpgradeTreeSyncSender;
import dev.voidcore.upgrade.UpgradeTreeHolder;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import org.slf4j.Logger;

/**
 * 虚空核心（Void Core）主类 —— Minecraft 1.21.1 / NeoForge 21.1 / AE2 19.2.20 硬依赖。
 *
 * <p>本类只做三件事：① 把各 {@code DeferredRegister} 挂到 mod 事件总线；② 注册 config；
 * ③ 预留后续切片的挂载点（FMLCommonSetupEvent / 游戏总线监听）。</p>
 *
 * <p>骨架阶段（S1）不写任何 AE2 API 调用：AE2 仅在 build.gradle 里以 compileOnly 出现，
 * 代码里只引用物品 id 字符串。C 环按 PLAN §6.1 接入 ME 网格。</p>
 */
@Mod(VoidCore.MODID)
public final class VoidCore {

    /** 注册命名空间。规则 {@code [a-z][a-z0-9_]*}，不能带连字符。 */
    public static final String MODID = "voidcore";

    /** PLAN §6.4 代码片段里用的别名，值相同，避免 C 环照抄 PLAN 时编译失败。 */
    public static final String MOD_ID = MODID;

    /** 显示名（lang 与 toml 里的正式名字）。 */
    public static final String MOD_NAME = "Void Core";

    public static final Logger LOGGER = LogUtils.getLogger();

    public VoidCore(IEventBus modEventBus, ModContainer modContainer) {
        // 注册表：顺序无关（各 DeferredRegister 自己监听对应的 RegisterEvent），但物品要引用方块，
        // 所以这里先挂 ModBlocks。
        ModBlocks.REGISTER.register(modEventBus);
        // 虚空装甲材质：必须在 ModItems 之前完成解析语义（ArmorItem 构造时会读材质），
        // 但 DeferredRegister 的实际注册是各自独立的 RegisterEvent，顺序只在
        // 「物品构造 lambda 求值时」才生效 —— lambda 延迟到 registry 事件，此时材质已注册。
        // 仍按依赖顺序摆放，便于阅读。
        ModArmorMaterials.REGISTER.register(modEventBus);
        ModItems.REGISTER.register(modEventBus);
        ModBlockEntities.REGISTER.register(modEventBus);
        ModAttachments.REGISTER.register(modEventBus);
        ModMenus.REGISTER.register(modEventBus);
        ModDataComponents.REGISTER.register(modEventBus);
        ModCreativeTabs.REGISTER.register(modEventBus);

        // 能力注册（S1 为空实现；S3 起注册 AE2 网格宿主与 FE 存储，见 PLAN §6.1D / §6.5）。
        modEventBus.addListener(ModCapabilities::register);

        // M2-016（方案 B 第 4 步）：升级树同步通道。
        // playToClient —— 本包只允许服务端发往客户端。
        modEventBus.addListener(UpgradeTreeSyncSender::registerPayloads);

        // 购买请求通道（playToServer）—— 这次崩溃的直接修复点，缺这一行就等于
        // 「客户端在发一个从未注册的包」，NeoForge 会在客户端发送前硬校验并抛
        // UnsupportedOperationException（见 crash-2026-11-29_15.05.16-client.txt）。
        // 必须是 mod 事件总线：RegisterPayloadHandlersEvent 是 IModBusEvent。
        modEventBus.addListener(dev.voidcore.upgrade.net.UpgradeBuyRequestHandler::registerPayloads);

        // 队列操作通道（playToServer）：加入 / 移除 / 移动。
        // 三个包共用一个处理器 —— 它们的服务端前置校验完全相同，
        // 抄三遍就是三份会各自漂移的校验（详见 QueueOpsHandler 类注释）。
        modEventBus.addListener(dev.voidcore.upgrade.net.QueueOpsHandler::registerPayloads);
        modEventBus.addListener(dev.voidcore.upgrade.net.MatterInputConfigurationHandler::registerPayloads);
        modEventBus.addListener(dev.voidcore.wand.VoidSlashNetwork::registerPayloads);

        // 同步的「发送时机」全部收敛在 UpgradeTreeSyncSender 里，这里只做挂载：
        // 玩家登录 → 发当前已发布快照；发布成功 → 由 publish 内部广播。
        NeoForge.EVENT_BUS.addListener(UpgradeTreeSyncSender::onPlayerJoin);

        // COMMON 配置 -> run/config/voidcore-common.toml（键表见 PLAN §5.3）。
        modContainer.registerConfig(ModConfig.Type.COMMON, VoidCoreConfig.SPEC);

        // S3（PLAN §6.1B 的关键约束）：必须给 POWER_CORE 方块注入 BE 类型 + 服务端 ticker。
        // AEBaseEntityBlock#newBlockEntity 的实现是 blockEntityType.create(pos, state)，
        // 不设置 → 运行时 NPE。放这里是唯一安全时机：方块注册的 lambda 里取 BlockEntityType
        // 会撞上注册顺序问题；commonSetup 在世界加载前执行，此时 DeferredHolder 必已解析。
        // ticker 用服务端专用（clientTicker = null）；签名 (Level, BlockPos, BlockState, BE) -> void。
        modEventBus.addListener((FMLCommonSetupEvent event) -> {
            ModBlocks.POWER_CORE.get().setBlockEntity(
                    PowerCoreBlockEntity.class,
                    ModBlockEntities.POWER_CORE.get(),
                    null,
                    PowerCoreBlockEntity::serverTick);
        });

        // 工作台同理必须注入 BE 类型，但不注册 ticker —— 它不做每 tick 的事。
        modEventBus.addListener((FMLCommonSetupEvent event) -> {
            ModBlocks.VOID_COMPONENT_WORKBENCH.get().setBlockEntity(
                    VoidComponentWorkbenchBlockEntity.class,
                    ModBlockEntities.VOID_COMPONENT_WORKBENCH.get(),
                    null,
                    null);
        });

        // 头盔的 ME 无线链接能力：必须在物品注册解析完成之后（common setup）才能取到物品实例。
        modEventBus.addListener((FMLCommonSetupEvent event) -> VoidArmorWirelessLink.register());

        // 配置自检（M2-001-D）：commonSetup 时 COMMON 配置已加载，可以安全读值。
        // 只做诊断、不修改玩家配置 —— 但把"升级其实没生效"这种静默失效变成日志可见。
        modEventBus.addListener((FMLCommonSetupEvent event) -> {
            double perLevel = VoidCoreConfig.bandwidthPerLevel();
            double base = VoidCoreConfig.bandwidthBase();
            // 吞吐在 BE 里是 (int) Math.floor(bandwidth)，所以带宽增量 < 1 时升级会被取整吃掉。
            if (perLevel > 0.0D && perLevel < 1.0D) {
                LOGGER.warn("[voidcore] feeding.bandwidthPerLevel = {} (< 1) — the core floors bandwidth "
                        + "to an integer, so each bandwidth upgrade will NOT raise throughput. "
                        + "This usually means an old voidcore-common.toml predates the item-per-tick model; "
                        + "delete the file or set bandwidthPerLevel to 1.0 or higher.", perLevel);
            }
            if (base > 0.0D && base < 1.0D) {
                LOGGER.warn("[voidcore] feeding.bandwidthBase = {} (< 1) — floor() makes it 0 items/tick, "
                        + "so the core will never consume anything. Set it to 1.0 or higher.", base);
            }
        });

        // S2 虚空核心合成监听：GenesisHandler 用 @EventBusSubscriber 自动挂到游戏总线，这里无需注册。

        // M2-013：升级节点 JSON 的启动自检。
        //
        // 为什么用 reload listener 而不是单测：UpgradeNodeCodec 依赖 MC 的 Codec / GSON，
        // 而本项目的 test 源集是纯 JDK + JUnit（这条约束已踩过两次坑）。
        // 所以「JSON 写得对不对」只能在运行时验证 —— 服务器启动与 /reload 时真的读一遍、
        // 走一遍 Codec，坏文件会以 error 级别日志列出「哪个文件、哪个字段」。
        //
        // 挂在游戏总线的 AddReloadListenerEvent 上（不是 mod 事件总线）：
        // 资源重载属于游戏生命周期，且 /reload 会再次触发，整合包作者改完不必重启。
        NeoForge.EVENT_BUS.addListener((AddReloadListenerEvent event) ->
                event.addListener(new UpgradeNodeLoader()));

        // 用户裁决 §3 第 6 条与验收场景「退出世界再进入」：服务器停止时清空快照，
        // 避免上一个世界的升级树残留到下一个世界。
        // 注意：只在这一个时机清理 —— 重载失败时**不能**清（那是「保留旧快照」的场景）。
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> UpgradeTreeHolder.clear());

        // FE 直存的可选 FE 频道缓存必须在服务器停止时丢弃（见 MeFeKey 的「缓存与失效」）：
        // 下一次启动是新的 AE2 注册表实例，旧引用不该被带过去。
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event) ->
                dev.voidcore.compat.ae2.MeFeKey.reset());

        // ---- 阶段 2B-C：管理命令 + 核心绑定生命周期 ----
        //
        // 命令注册挂在 RegisterCommandsEvent（它在 ReloadableServerResources 重建时触发，
        // 已核验其 javadoc；注意它属于游戏总线而不是 mod 总线）。
        NeoForge.EVENT_BUS.addListener(dev.voidcore.command.VoidCoreCommands::register);

        // 断线时清除玩家→核心的会话绑定（按裁决：关闭菜单不清，断线才清）。
        // 用 PlayerLoggedOutEvent 而不是 PlayerLoggedInEvent：后者没有"离开"语义。
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) -> {
            if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer sp) {
                dev.voidcore.upgrade.queue.craft.CoreAccessService.get().clear(sp.getUUID());
            }
        });

        // 发电核心的右键派发：普通右键开状态页，潜行 + 非方块物品才投料。
        // 原版 ServerPlayerGameMode#useItemOn 在「潜行且手非空」时会整条旁路方块使用
        // （随后走 Item#useOn = 放置），所以必须在这里把派发纠正回 useItemOn
        // （只 setUseBlock(TRUE)，不动 useItem）。扣物品逻辑仍然只有 PowerCoreBlock#useItemOn 一份；
        // 监听器自身限定 power_core + 主手 + 潜行 + 非方块物品，且不越过已取消或被显式 FALSE 的事件。
        NeoForge.EVENT_BUS.addListener(dev.voidcore.block.PowerCoreBlock::onRightClickBlock);

        // 服务器停止时清空全部绑定：跨世界的会话绑定没有意义。
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event) ->
                dev.voidcore.upgrade.queue.craft.CoreAccessService.get().clearAll());

        // 虚空装甲：相位/传送的运行时状态必须跟着服务器生命周期走。
        // 启动时把存档里已固定的门对装回内存镜像（必须早于任何玩家登录），
        // 停止时清空内存镜像与相位运行时 —— 否则同一个 UUID 下次登录会带着
        // 上一次世界的 phaseEngaged = true 回来（"一进服就穿墙且不落地"）。
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.server.ServerStartedEvent e) ->
                dev.voidcore.armor.portal.VoidPortalService.reloadFromSave(e.getServer()));
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent e) -> {
            dev.voidcore.armor.portal.VoidPortalService.clearRuntime();
            dev.voidcore.armor.state.VoidArmorRuntime.clearAll();
        });

        // 按键/网络包通道（客户端→服务端）。必须是 mod 事件总线：
        // RegisterPayloadHandlersEvent 是 IModBusEvent，挂在游戏总线上不会触发。
        // 类由 net 包提供，签名固定为 registerPayloads(RegisterPayloadHandlersEvent)。
        modEventBus.addListener(dev.voidcore.armor.net.VoidArmorNet::registerPayloads);

        // 客户端队列视图的清空**不在这里**：ClientPlayerNetworkEvent 是客户端专用类，
        // 在 VoidCore（两端都加载）里 import 它会让专用服务器 NoClassDefFoundError。
        // 它挂在 ClientSetup 上（Dist.CLIENT）。

        LOGGER.info("{} loaded (modId={})", MOD_NAME, MODID);
    }

    /** 生成 {@code voidcore:<path>} 形式的 ResourceLocation。 */
    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MODID, path);
    }
}
