package dev.voidcore.armor.erosion;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.storage.MEStorage;
import dev.voidcore.VoidCore;
import dev.voidcore.armor.VoidArmorItem;
import dev.voidcore.armor.VoidArmorModule;
import dev.voidcore.armor.net.VoidArmorNetHandler;
import dev.voidcore.compat.ae2.VoidArmorWirelessLink;
import dev.voidcore.logic.VoidErosionFieldState;
import dev.voidcore.logic.VoidErosionRules;
import dev.voidcore.logic.VoidSphereGeometry;
import dev.voidcore.registry.ModItems;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * 虚空侵蚀领域的<b>服务端管理器</b>（纯服务端可加载，不 import 任何 client 包）。
 *
 * <h2>R 是一个开关，不是一个启动键</h2>
 *
 * <p>同一个空意图包（{@link dev.voidcore.armor.net.VoidErosionPayload}）表示两种动作：</p>
 * <ul>
 *   <li><b>没有本人领域</b> —— 扣 1 颗虚空结晶启动，领域以服务端读到的玩家位置为球心扩张；</li>
 *   <li><b>已有本人领域</b> —— 开始<b>收回</b>（从最外层往中心），<b>不重启</b>、不换球心。</li>
 * </ul>
 *
 * <p>这条「活动领域时按 R 只能触发收回」同时是防刷键的核心：连续发包不可能反复创建领域，
 * 第二次开始全部落在收回分支（而且是幂等的，见
 * {@link VoidErosionFieldState#beginRetract(long)}）。</p>
 *
 * <h2>维持费用：每 tick 1 颗，不加频率配置</h2>
 *
 * <p>覆盖 {@code EXPANDING} 与 {@code MAINTAINING} 的<b>每一个服务器 tick</b>：
 * 见 {@link VoidErosionRules#CRYSTALS_PER_TICK}。创造模式遵循 {@code VoidWandItem}
 * 的既有免耗惯例。付不出即转收回 —— 与主动收回同一条路径，不写第二套出队分支。</p>
 *
 * <h2>为什么每 tick 都用 UUID 找在线玩家</h2>
 *
 * <p>死亡（{@code PlayerEvent.Clone}）会换实体、换维度会重建实体，任何缓存的
 * {@code ServerPlayer} 都会失效；而「向失效实体扣物品」不报错，只是静默扣不到。
 * 所以本类只持有 {@link UUID}，每 tick {@code getPlayerList().getPlayer(uuid)} 现查。</p>
 *
 * <h2>线程</h2>
 *
 * <p>只允许服务端主线程访问：网络包处理（{@code PayloadRegistrar} 默认主线程）与
 * 服务端 tick 事件都在主线程。因此用普通 {@link ArrayList}，不用并发容器 ——
 * 并发容器只会掩盖「有人在别的线程碰它」这个真正的 bug。</p>
 */
public final class VoidErosionService {

    /** 同时最多存在多少个<b>仍在维持</b>的领域（收回中的不占名额）。 */
    private static final int MAX_ACTIVE = 8;

    /** 全部在跑的领域。 */
    private static final List<VoidErosionPulse> ACTIVE = new ArrayList<>();

    private VoidErosionService() {
    }

    /**
     * 处理一次 R 意图（服务端）。语义见类注释：无领域则启动，有领域则收回。
     *
     * @return 是否真的启动了一个新领域
     */
    public static boolean requestPulse(ServerPlayer player) {
        if (player == null || player.level().isClientSide()) {
            return false;
        }
        if (!(player.level() instanceof ServerLevel level)) {
            return false;
        }
        if (!player.isAlive() || player.isSpectator()) {
            return false;
        }

        // ① 已有本人领域：R 只能触发收回，绝不重启 / 不换球心。
        VoidErosionPulse existing = findFor(player.getUUID());
        if (existing != null) {
            requestRetract(player, existing);
            return false;
        }

        if (!VoidArmorItem.isModuleActive(player, VoidArmorModule.EROSION)) {
            // 齐套 + 头盔带侵蚀模块，二者都由 isModuleActive 一并判定（唯一真相）。
            player.displayClientMessage(
                    Component.translatable("voidcore.msg.armor.erosion.unavailable"), true);
            return false;
        }
        if (maintainingCount() >= MAX_ACTIVE) {
            VoidCore.LOGGER.warn("[voidcore] 侵蚀领域数量已达上限 {}，拒绝 {} 的新请求",
                    MAX_ACTIVE, player.getGameProfile().getName());
            player.displayClientMessage(
                    Component.translatable("voidcore.msg.armor.erosion.busy"), true);
            return false;
        }

        // ② 球心 = 服务端此刻读到的真实位置。客户端从未提供任何坐标。
        BlockPos center = player.blockPosition();

        // ③ 半径由头盔上的侵蚀模块颗数推导（1/2/3/4 → 16/20/24/28），
        // 唯一真相在 VoidErosionRules.effectiveRadius。几何带缓存，首次构建 < 2 ms。
        // 必须在重叠判定之前算出来 —— 判据要拿「新球半径 + 对方球半径」比距离。
        int moduleCount = VoidArmorItem.moduleCount(player, VoidArmorModule.EROSION);
        VoidSphereGeometry geometry = VoidSphereGeometry.ofLevel(moduleCount);

        if (overlapsOtherField(level.dimension(), center, geometry.radius())) {
            // 与正在维持的其他领域重叠：两套归属位图会在对方收回时互相留洞，
            // 这里直接拒绝并给出提示（最小防护，不做全服扫描）。
            player.displayClientMessage(
                    Component.translatable("voidcore.msg.armor.erosion.overlap"), true);
            return false;
        }

        // ④ 启动费：1 颗虚空结晶（创造免耗）。付不出则不启动。
        PurseAdapter purse = new PurseAdapter(player);
        if (!VoidErosionRules.pay(purse)) {
            player.displayClientMessage(
                    Component.translatable("voidcore.msg.armor.erosion.need_crystal"), true);
            return false;
        }

        VoidErosionPulse pulse = new VoidErosionPulse(
                player.getUUID(), level.dimension(), center, geometry, level.getGameTime());
        // 启动那一 tick 的那 1 颗就是上面付掉的这颗，避免同一 tick 再扣一次。
        pulse.state().markPaid(level.getGameTime());
        ACTIVE.add(pulse);

        level.playSound(null, center, SoundEvents.ENDER_DRAGON_GROWL, SoundSource.PLAYERS, 0.6F, 0.5F);
        player.displayClientMessage(
                Component.translatable("voidcore.msg.armor.erosion.start"), true);
        VoidCore.LOGGER.debug("[voidcore] 侵蚀领域启动 by {} at {} in {}（{} 颗模块，半径 {}，{} 层，共 {} tick）",
                player.getGameProfile().getName(), center, level.dimension().location(),
                moduleCount, geometry.radius(), geometry.layerCount(), geometry.totalTickCost());
        // 雾状态上报：客户端据此决定「内部清晰 + 边界模糊」的雾距。
        VoidArmorNetHandler.sendErosionFieldState(player, pulse);
        return true;
    }

    /** 触发收回并给反馈（幂等：已在收回中只提示一次）。 */
    private static void requestRetract(ServerPlayer player, VoidErosionPulse pulse) {
        ServerLevel level = player.level() instanceof ServerLevel sl ? sl : null;
        long gameTime = level != null ? level.getGameTime() : 0L;
        if (pulse.requestRetract(gameTime, VoidErosionPulse.RetractCause.PLAYER)) {
            if (level != null) {
                level.playSound(null, pulse.center(), SoundEvents.BEACON_DEACTIVATE,
                        SoundSource.PLAYERS, 0.7F, 0.8F);
            }
            player.displayClientMessage(
                    Component.translatable("voidcore.msg.armor.erosion.retracting"), true);
        } else {
            player.displayClientMessage(
                    Component.translatable("voidcore.msg.armor.erosion.retract_ignored"), true);
        }
    }

    /**
     * 每个服务端 tick 推进所有领域（由 {@code VoidErosionEvents} 挂在
     * {@code ServerTickEvent.Post}）。
     *
     * <p>每 tick 都<b>现查</b>在线玩家来判定「能不能维持」：玩家离线 / 死亡 / 换维 /
     * 卸下头盔（整套失效）都只置「脱钩」，领域自己在随后的 tick 里走无可付费 → 收回，
     * <b>不直接丢状态</b> —— 直接丢会让半个球永久留在世界里。</p>
     */
    public static void tickAll(MinecraftServer server) {
        if (server == null || ACTIVE.isEmpty()) {
            return;
        }
        Iterator<VoidErosionPulse> it = ACTIVE.iterator();
        while (it.hasNext()) {
            VoidErosionPulse pulse = it.next();
            ServerLevel level = server.getLevel(pulse.dimension());
            if (level == null) {
                // 维度已卸载/不存在：无法再读写方块。不静默丢弃，先记账再出队。
                VoidCore.LOGGER.warn("[voidcore] 侵蚀领域所在维度已卸载，无法收回：{}", pulse);
                it.remove();
                continue;
            }

            ServerPlayer owner = server.getPlayerList().getPlayer(pulse.owner());
            if (!canMaintain(owner, pulse)) {
                pulse.detachOwner();
            }

            long gameTime = level.getGameTime();
            VoidErosionFieldState.Stage before = pulse.stage();
            boolean done = pulse.tick(level, gameTime, owner == null ? null : new PurseAdapter(owner));
            if (done) {
                it.remove();
                finish(level, pulse);
            } else if (before != pulse.stage()) {
                onStageChanged(level, owner, pulse);
            }
        }
    }

    /**
     * 该玩家此刻能否为这个领域付费维持。
     *
     * <p>四个条件合并成一条判定（不写四套几乎相同的分支，否则迟早漂移成
     * 「换维后还能继续维持」）：在线、活着、与本领域同维度、装备仍满足侵蚀模块。</p>
     */
    private static boolean canMaintain(@Nullable ServerPlayer owner, VoidErosionPulse pulse) {
        if (owner == null || !owner.isAlive() || owner.isSpectator()) {
            return false;
        }
        if (!owner.level().dimension().equals(pulse.dimension())) {
            return false;
        }
        return VoidArmorItem.isModuleActive(owner, VoidArmorModule.EROSION);
    }

    /** 阶段切换的<b>边沿</b>反馈（不做电平刷屏）。 */
    private static void onStageChanged(ServerLevel level, @Nullable ServerPlayer owner,
                                       VoidErosionPulse pulse) {
        // 雾状态跟着阶段走：从扩张进维持、或转入收回，半径/中心不变但 active 语义要重发一次
        // （也顺带覆盖「客户端重连后对齐」这一需求）。
        if (owner != null) {
            VoidArmorNetHandler.sendErosionFieldState(owner, pulse);
        }
        switch (pulse.stage()) {
            case MAINTAINING -> {
                level.playSound(null, pulse.center(), SoundEvents.END_PORTAL_SPAWN,
                        SoundSource.PLAYERS, 0.5F, 1.4F);
                if (owner != null) {
                    owner.displayClientMessage(
                            Component.translatable("voidcore.msg.armor.erosion.maintaining"), true);
                }
            }
            case RETRACTING -> {
                // 只有「自动」收回才提示缺晶/失主；主动按 R 的提示已在 requestRetract 里发过。
                if (owner == null) {
                    return;
                }
                switch (pulse.retractCause()) {
                    case OUT_OF_CRYSTAL -> owner.displayClientMessage(
                            Component.translatable("voidcore.msg.armor.erosion.out_of_crystal"), true);
                    case OWNER_GONE -> owner.displayClientMessage(
                            Component.translatable("voidcore.msg.armor.erosion.owner_gone"), true);
                    default -> {
                        // PLAYER / SHUTDOWN：PLAYER 已在自己那条路径提示过，SHUTDOWN 没有玩家可提示。
                    }
                }
            }
            default -> {
                // EXPANDING / FINISHED 无边沿提示。
            }
        }
    }

    /** 领域结束（全部收回完成）时的收尾：音效 + 日志 + 清雾状态。 */
    private static void finish(ServerLevel level, VoidErosionPulse pulse) {
        level.playSound(null, pulse.center(), SoundEvents.AMETHYST_BLOCK_CHIME,
                SoundSource.BLOCKS, 1.0F, 0.5F);
        // 领域出队：必须发一条 cleared()，否则客户端会一直加着雾（那是「领域没了雾还在」的来源）。
        ServerPlayer owner = level.getServer() == null ? null
                : level.getServer().getPlayerList().getPlayer(pulse.owner());
        if (owner != null) {
            VoidArmorNetHandler.sendErosionFieldState(owner, null);
        }
        if (pulse.ownedCount() > 0) {
            // 收回跑完仍有残留：多半是被方块（砂砾/铁轨）或实体占位挡住，记录但不无限重试。
            VoidCore.LOGGER.warn("[voidcore] 侵蚀领域收回结束仍有 {} 格未还原：{}",
                    pulse.ownedCount(), pulse);
        } else if (pulse.skippedUnloaded() > 0) {
            // 未加载区块导致的跳过必须可见 —— 否则运维无从判断「为什么球没挖满」。
            VoidCore.LOGGER.warn("[voidcore] 侵蚀领域结束，其中 {} 格因区块未加载而跳过转化：{}",
                    pulse.skippedUnloaded(), pulse);
        } else {
            VoidCore.LOGGER.debug("[voidcore] 侵蚀领域收回完成：{}", pulse);
        }
    }

    /**
     * 让某个玩家的领域<b>开始无晶体收回</b>（死亡 / 登出 / 换维度 / 卸下头盔）。
     *
     * <p><b>只脱钩，不丢状态</b>：旧实现直接 {@code removeIf}，等于把半个球永久留在世界里。
     * 现在领域留在 {@link #ACTIVE} 里由服务器时钟收回，收完才出队。</p>
     *
     * @return 是否找到了该玩家的领域
     */
    public static boolean cancelFor(@Nullable UUID playerId) {
        if (playerId == null || ACTIVE.isEmpty()) {
            return false;
        }
        boolean found = false;
        for (VoidErosionPulse pulse : ACTIVE) {
            if (pulse.belongsTo(playerId)) {
                pulse.detachOwner();
                found = true;
            }
        }
        return found;
    }

    /** 该玩家是否已有在跑的领域（含收回中）。 */
    public static boolean isActiveFor(@Nullable UUID playerId) {
        return findFor(playerId) != null;
    }

    /** 找该玩家的领域。 */
    @Nullable
    public static VoidErosionPulse findFor(@Nullable UUID playerId) {
        if (playerId == null) {
            return null;
        }
        for (VoidErosionPulse pulse : ACTIVE) {
            if (pulse.belongsTo(playerId)) {
                return pulse;
            }
        }
        return null;
    }

    /** 仍在付费维持（扩张 + 维持）的领域数；收回中的不占上限。 */
    public static int maintainingCount() {
        int count = 0;
        for (VoidErosionPulse pulse : ACTIVE) {
            if (pulse.state().paying()) {
                count++;
            }
        }
        return count;
    }

    /**
     * 新球是否与<b>任何仍占着空间的</b>既有领域重叠（同维度）。
     *
     * <p>最小防护：重叠的两个领域各有独立归属位图，一方收回会在另一方球内留洞，
     * 且巡检会互相抢占 —— 所以直接不允许新建。<b>只遍历现有的少量 ACTIVE</b>，
     * 不做任何世界扫描。</p>
     *
     * <p><b>收回中的领域同样要避开</b>（判据见
     * {@link VoidErosionRules#reservesSpace}）：它还会继续把自家格还原成原方块，
     * 新领域在它球内展开的那些格既拿不到归属、事后又会被还原成洞。
     * 只有 {@code FINISHED}（即将出队、已无待还格）不再占位。</p>
     */
    private static boolean overlapsOtherField(
            net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension,
            BlockPos center, int radius) {
        for (VoidErosionPulse other : ACTIVE) {
            if (!other.dimension().equals(dimension)) {
                continue;
            }
            if (!VoidErosionRules.reservesSpace(other.stage())) {
                continue;
            }
            BlockPos otherCenter = other.center();
            if (VoidErosionRules.spheresOverlap(
                    (long) center.getX() - otherCenter.getX(),
                    (long) center.getY() - otherCenter.getY(),
                    (long) center.getZ() - otherCenter.getZ(),
                    radius, other.effectiveRadius())) {
                return true;
            }
        }
        return false;
    }

    /**
     * 这个方块坐标（在<b>给定维度</b>）是否落在某个「正在收回、且该格归它所有」的领域里，
     * 因而要<b>抑制虚空格的冻结与伤害</b>。
     *
     * <p>供 {@code VoidSpaceBlock#entityInside} 每 tick 调用。开销是
     * 「ACTIVE 里的领域数 × 一次维度比较 + AABB 短路」，通常 0~1 个领域，没有世界扫描。</p>
     *
     * <h2>为什么参数是 {@link ServerLevel} 而不是 {@link BlockPos}</h2>
     *
     * <p>{@code BlockPos} <b>不含维度信息</b>：主世界与下界的 {@code (100,64,100)}
     * 是两个毫不相干的位置，却会算出同一个 {@code BlockPos}。若只按坐标匹配，
     * 一个在下界收回中的领域会让主世界同坐标的虚空格也解除冻结与伤害 ——
     * 那是另一名玩家正常使用的区域，行为取决于「另一个维度有没有人在收领域」，
     * 属于极难复现的跨维度串味。</p>
     *
     * <p>所以维度必须由调用方给出（{@code entityInside} 手里本来就有
     * {@code ServerLevel}），由一个入口统一过滤。用 {@code ServerLevel} 而不是
     * {@code ResourceKey} 作参数是为了让调用点不可能「忘记传维度」——
     * 少一个参数就少一次写错的机会。</p>
     *
     * <p>为什么必须给这条查询开一个口：{@code VoidTerrain.restore} 在格内有实体时拒绝还原，
     * 而虚空格会冻结所有实体 —— 不放开就会「实体被冻住 → 永远占位 → 永久留洞」。
     * 详见 {@link VoidErosionRules#suppressEffect(boolean, boolean)}。</p>
     */
    public static boolean suppressesEffectAt(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null) {
            return false;
        }
        net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension =
                level.dimension();
        for (VoidErosionPulse pulse : ACTIVE) {
            if (!pulse.dimension().equals(dimension)) {
                // 跨维度同坐标不是同一个位置：跳过（Pulse 侧还有第二道同款判定）。
                continue;
            }
            if (pulse.suppressesEffectAt(dimension, pos)) {
                return true;
            }
        }
        return false;
    }

    /** 当前在跑的领域数（诊断/测试用）。 */
    public static int activeCount() {
        return ACTIVE.size();
    }

    /**
     * 停服<b>前</b>的尽力收回（由 {@code ServerStoppingEvent} 调用，<b>不是</b> ServerStopped）。
     *
     * <p><b>时机是硬约束</b>：必须挂在 {@code ServerStoppingEvent}。已对
     * neoforge-21.1.249 源码核实，{@code MinecraftServer#runServer} 里
     * {@code handleServerStopping}（L724）在 {@code stopServer()}（L742）<b>之前</b>，
     * 后者内部执行 {@code saveAllChunks(false, true, false)} 并逐维度
     * {@code ServerLevel#close()}，之后才 {@code handleServerStopped}（L750）。
     * 也就是说停服完成事件触发时世界已关闭：写进去的还原不会被保存，
     * 访问已关闭的 level 更是未定义行为。所以收回只能在这个更早的时机做。</p>
     *
     * <p>停服前没有「未来 tick」可以推进节奏，所以这里逐层一次性收完（外→内），
     * 再补内外两轮重扫，最后把仍收不回来的格数按 WARN 记进日志 —— 避免 silent leak：
     * 至少运维能在日志里看到「哪个领域、在哪个维度、还剩几格」。此处的还原会被随后的
     * {@code saveAllChunks} 一并落盘。</p>
     */
    public static void retractAllOnShutdown(@Nullable MinecraftServer server) {
        if (ACTIVE.isEmpty()) {
            return;
        }
        int fields = ACTIVE.size();
        int leftover = 0;
        for (VoidErosionPulse pulse : ACTIVE) {
            ServerLevel level = server == null ? null : server.getLevel(pulse.dimension());
            if (level == null) {
                VoidCore.LOGGER.warn("[voidcore] 停服收回失败（维度不可用），领域丢弃：{}", pulse);
                leftover += pulse.ownedCount();
                continue;
            }
            leftover += pulse.retractImmediately(level);
        }
        if (leftover > 0) {
            VoidCore.LOGGER.warn("[voidcore] 停服收回：{} 个领域中共有 {} 格无法还原，"
                    + "原方块快照仍随区块存档保留，可用手杖手工还原", fields, leftover);
        } else {
            VoidCore.LOGGER.info("[voidcore] 停服收回完成：{} 个领域全部还原", fields);
        }
        ACTIVE.clear();
    }

    /**
     * 清空运行时列表（<b>纯内存操作，不碰任何 world</b>）。
     *
     * <p>挂在 {@code ServerStoppedEvent}：那时各个 {@code ServerLevel} 都已 close，
     * 这个方法因此被刻意写成「只清一个 list」——不查维度、不读方块、不调
     * {@code VoidTerrain}。真正的收回去 {@link #retractAllOnShutdown}，
     * 它必须跑在世界关闭之前。</p>
     */
    public static void clearAll() {
        ACTIVE.clear();
    }

    /** 只读快照（诊断用）：当前在跑的领域。 */
    public static List<VoidErosionPulse> snapshot() {
        return List.copyOf(ACTIVE);
    }

    /**
     * 供渲染/诊断：某个位置是否落在任何在跑领域的球内。
     *
     * <p>刻意<b>不</b>在每 tick 调用它做任何事：领域是「写方块」的作业，
     * 留这个方法只是为了将来做粒子预览时不必重新推导几何。</p>
     */
    public static boolean covers(Vec3 position) {
        for (VoidErosionPulse pulse : ACTIVE) {
            BlockPos center = pulse.center();
            double dx = position.x - (center.getX() + 0.5D);
            double dy = position.y - (center.getY() + 0.5D);
            double dz = position.z - (center.getZ() + 0.5D);
            // 用**实例**半径（16/20/24/28），不是固定常量 —— 半径现在随模块数变化。
            int radius = pulse.effectiveRadius();
            if (dx * dx + dy * dy + dz * dz <= (double) radius * radius) {
                return true;
            }
        }
        return false;
    }

    /**
     * 把「背包 + 可选网络」适配成 {@link VoidErosionRules.Purse}。
     *
     * <p>背包侧沿用 {@code VoidWandItem} 的既有惯例：
     * {@code inventory.getContainerSize()} 遍历 + {@code slot.is(ModItems.VOID_CORE.get())}。
     * 创造模式返回空栈占位、不扣任何物品。</p>
     *
     * <h2>网络槽</h2>
     *
     * <p>装了虚空汲取模块且头盔绑定可达时，在背包槽位<b>之后</b>多出一个「网络槽」。
     * {@link VoidErosionRules#pay} 按槽位顺序找第一个有结晶的槽，所以顺序天然是
     * 「先背包、后网络」—— 玩家身上有结晶时不会去动网络里的库存。</p>
     *
     * <p>网络槽的 {@code count} 走 {@code SIMULATE}、{@code consume} 走 {@code MODULATE}，
     * 语义与背包槽一致：先看有没有，再真的扣。</p>
     */
    private static final class PurseAdapter implements VoidErosionRules.Purse {

        private final ServerPlayer player;
        @Nullable
        private final IGrid grid;

        private PurseAdapter(ServerPlayer player) {
            this.player = player;
            this.grid = VoidArmorWirelessLink.siphonGrid(player);
        }

        private int inventorySize() {
            return this.player.getInventory().getContainerSize();
        }

        @Override
        public boolean creative() {
            return this.player.getAbilities().instabuild;
        }

        @Override
        public int slotCount() {
            return inventorySize() + (this.grid == null ? 0 : 1);
        }

        @Override
        public boolean isCrystal(int slot) {
            if (slot < inventorySize()) {
                ItemStack stack = this.player.getInventory().getItem(slot);
                return !stack.isEmpty() && stack.is(ModItems.VOID_CORE.get());
            }
            // 网络槽有没有结晶由 count() 用 SIMULATE 判定，这里恒真。
            return true;
        }

        @Override
        public int count(int slot) {
            if (slot < inventorySize()) {
                return this.player.getInventory().getItem(slot).getCount();
            }
            return extractFromNetwork(Integer.MAX_VALUE, Actionable.SIMULATE);
        }

        @Override
        public void consume(int slot, int amount) {
            if (slot < inventorySize()) {
                ItemStack stack = this.player.getInventory().getItem(slot);
                stack.shrink(amount);
                this.player.getInventory().setChanged();
                return;
            }
            extractFromNetwork(amount, Actionable.MODULATE);
        }

        private int extractFromNetwork(int amount, Actionable action) {
            if (this.grid == null || amount <= 0) {
                return 0;
            }
            MEStorage storage = this.grid.getStorageService().getInventory();
            long extracted = storage.extract(
                    AEItemKey.of(ModItems.VOID_CORE.get()), amount, action,
                    IActionSource.ofPlayer(this.player));
            return (int) Math.clamp(extracted, 0L, (long) amount);
        }
    }
}
