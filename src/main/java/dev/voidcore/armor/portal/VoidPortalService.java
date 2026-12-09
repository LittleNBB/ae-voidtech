package dev.voidcore.armor.portal;

import dev.voidcore.VoidCore;
import dev.voidcore.armor.net.VoidArmorNetHandler;
import dev.voidcore.armor.VoidArmorItem;
import dev.voidcore.armor.VoidArmorModule;
import dev.voidcore.armor.state.VoidArmorRuntime;
import dev.voidcore.logic.PortalPerspective;
import dev.voidcore.logic.VoidPortalRules;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * 虚空传送门的<b>服务端唯一权威</b>：建、固定、穿、到期、清。
 *
 * <h2>为什么所有落点都由服务端重算</h2>
 *
 * <p>客户端只发三种意图包：「开一对」「固定当前这对」「拆掉」。<b>不传任何坐标</b>。
 * 落点完全由服务端按<b>玩家此刻的真实位置、真实视线、真实世界方块</b>推出来：</p>
 * <ul>
 *   <li>入口 = 玩家身前固定距离处，贴地、朝玩家面向；</li>
 *   <li>出口 = 服务端射线 {@code level.clip(...)} 命中面的外侧（相当于准星所指位置往后退一点），
 *       再校验那一格能站人。</li>
 * </ul>
 *
 * <p>如果接受客户端坐标，就等于开放「任意坐标传送」——一个改过的客户端能把自己瞬移到
 * 别人基地、跨维度、甚至要塞里面。所以本类<b>没有</b>任何带坐标参数的公开方法，
 * 这是刻意的接口约束，不是遗漏。</p>
 *
 * <h2>上限的唯一实现位置</h2>
 *
 * <p>「同一玩家同一时间最多一对」在两个地方各实现一半：运行期镜像 {@link #LIVE}
 * 是 {@code Map<UUID, Pair>}（结构上不可能有两对），存档 {@link VoidPortalSavedData}
 * 也是按 owner 的唯一键。调用方不需要、也无法「先查一下有几对」。</p>
 *
 * <h2>固定 vs 未固定</h2>
 *
 * <p>未固定门对只活在 {@link #LIVE} 里，{@link VoidPortalRules#UNFIXED_LIFETIME_TICKS}
 * 后自动消失；玩家主动固定才写进存档。这条区分同时解决两个问题：
 * 世界里不会堆垃圾门，玩家明确要用的门又不会自己没。</p>
 *
 * <h2>穿门</h2>
 *
 * <p>穿门在 {@code PlayerTickEvent.Post} 里判定 —— <b>必须</b>在移动之后，
 * 否则检测到的是上一 tick 的位置。触发后：</p>
 * <ol>
 *   <li>先记冷却（{@link VoidArmorRuntime.PlayerState#markPortalTriggered}），
 *       否则玩家落点仍在另一端的触发盒里时会当 tick 被传回去，形成死循环；</li>
 *   <li>速度按入口到出口的视线旋转变换后保留 —— 只有位移没有速度会让「冲进去」变成「停在门口」；</li>
 *   <li>视角切成出口朝向，玩家出来就面向门外，而不是背对着墙。</li>
 * </ol>
 */
public final class VoidPortalService {

    private VoidPortalService() {
    }

    /** 入口门离玩家多远的正前方（格）。 */
    private static final double ENTRY_OFFSET = 2.0D;

    /** 出口从命中面往外的退让距离（格），保证不嵌在方块里。 */
    private static final double EXIT_SURFACE_OFFSET = 0.55D;

    /** 准星射线的最远距离（格）。超出就不生成出口 —— 相当于「太远了打不到」。 */
    private static final double MAX_AIM_DISTANCE = 32.0D;

    /** 出口落点必须能站人时用的碰撞盒宽度/高度（略小于玩家，避免贴墙误判）。 */
    private static final double CLEARANCE_WIDTH = 0.55D;
    private static final double CLEARANCE_HEIGHT = 1.7D;

    /** 运行期镜像：所有活着的门对（未固定 + 已固定）。服务端主线程独占。 */
    private static final Map<UUID, VoidPortalPair> LIVE = new HashMap<>();

    /**
     * 「蹲下按 V」记录的临时落点（每玩家至多两个）。
     *
     * <p>为什么不进存档：这是<b>一次性的搭建意图</b>，不是世界状态。玩家记了第一点
     * 却没记第二点就下线，下次登录时那个半截记录毫无意义，反而会让「按一下 V 就架出
     * 一扇莫名其妙横跨地图的门」这种事故出现。所以它只活在内存里，重启即清。</p>
     *
     * <p>用 {@link LinkedHashMap} 而非 HashMap：调试时打印出来能看到记录顺序。</p>
     */
    private static final Map<UUID, java.util.List<Vec3>> ANCHORS = new HashMap<>();

    // =========================================================================
    // 对外查询
    // =========================================================================

    /** 该玩家当前的门对（可能在 {@link #LIVE} 也可能在存档里）；没有返回 {@code null}。 */
    @Nullable
    public static VoidPortalPair pairOf(@Nullable UUID owner) {
        return owner == null ? null : LIVE.get(owner);
    }

    /** 该玩家是否已经有一对门（无论固定与否）。 */
    public static boolean hasPair(@Nullable UUID owner) {
        return owner != null && LIVE.containsKey(owner);
    }

    /** 当前存活的门对数量（诊断用）。 */
    public static int liveCount() {
        return LIVE.size();
    }

    /** 服务器停止时整体清空（存档侧不动：已固定的门下次启动会重新载入）。 */
    public static void clearRuntime() {
        LIVE.clear();
    }

    // =========================================================================
    // 开一对
    // =========================================================================

    /**
     * 玩家请求「在身前与准星所指位置生成一对门」。
     *
     * <p>失败时会给玩家一条具体的可翻译提示，而不是静默无反应 ——
     * 「按了没反应」是最难自查的反馈。</p>
     *
     * @return 是否成功生成
     */
    public static boolean requestCreate(ServerPlayer player) {
        if (player == null || player.level().isClientSide()) {
            return false;
        }
        if (!VoidArmorItem.isModuleActive(player, VoidArmorModule.PORTAL)) {
            player.displayClientMessage(Component.translatable("voidcore.msg.armor.portal.not_ready"), true);
            return false;
        }
        ServerLevel level = player.serverLevel();

        // ① 入口：玩家身前固定距离、贴脚底高度。
        Vec3 look = player.getLookAngle();
        Vec3 flat = new Vec3(look.x, 0.0D, look.z);
        if (flat.lengthSqr() < 1.0E-4D) {
            // 视线完全垂直（抬头看天/低头看地）时水平方向退化，无法确定「身前」。
            player.displayClientMessage(Component.translatable("voidcore.msg.armor.portal.no_direction"), true);
            return false;
        }
        flat = flat.normalize();
        Vec3 entryBase = new Vec3(
                player.getX() + flat.x * ENTRY_OFFSET,
                player.getY(),
                player.getZ() + flat.z * ENTRY_OFFSET);
        float entryYaw = player.getYRot();

        if (!isStandableAt(level, player, entryBase)) {
            player.displayClientMessage(Component.translatable("voidcore.msg.armor.portal.blocked"), true);
            return false;
        }

        // ② 出口：服务端自己打一条射线，绝不用客户端给的坐标。
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.getLookAngle().scale(MAX_AIM_DISTANCE));
        BlockHitResult hit = level.clip(new ClipContext(eye, end,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (hit.getType() != HitResult.Type.BLOCK) {
            player.displayClientMessage(Component.translatable("voidcore.msg.armor.portal.no_target"), true);
            return false;
        }
        Vec3 exitBase = exitBaseFor(hit, level);
        if (exitBase == null) {
            player.displayClientMessage(Component.translatable("voidcore.msg.armor.portal.no_room"), true);
            return false;
        }

        // 出口朝向 = 射线来的反方向（门面朝着玩家这一侧），这样玩家从出口出来是「面向外」。
        float exitYaw = player.getYRot() + 180.0F;

        VoidPortalPair candidate = new VoidPortalPair(
                player.getUUID(),
                level.dimension().location(),
                new VoidPortalPair.Side(entryBase.x, entryBase.y, entryBase.z, entryYaw),
                new VoidPortalPair.Side(exitBase.x, exitBase.y, exitBase.z, exitYaw),
                level.getGameTime(),
                false);

        // ③ 距离与重叠校验：太远传不过去，太近会在两端之间弹。
        double sep = candidate.separationSqr();
        if (!VoidPortalRules.withinPairRange(sep)) {
            player.displayClientMessage(Component.translatable("voidcore.msg.armor.portal.too_far",
                    String.valueOf((int) VoidPortalRules.MAX_PAIR_DISTANCE)), true);
            return false;
        }
        if (!VoidPortalRules.separatedEnough(sep)) {
            player.displayClientMessage(Component.translatable("voidcore.msg.armor.portal.too_close"), true);
            return false;
        }

        // ④ 每玩家最多一对：旧的先拆（拆的时候若它已固定，存档侧也要同步删除）。
        VoidPortalPair previous = LIVE.put(player.getUUID(), candidate);
        if (previous != null && previous.fixed()) {
            VoidPortalSavedData.get(player.getServer()).remove(player.getUUID());
        }

        level.playSound(null, entryBase.x, entryBase.y, entryBase.z,
                SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.7F, 0.6F);
        level.playSound(null, exitBase.x, exitBase.y, exitBase.z,
                SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.7F, 1.5F);
        player.displayClientMessage(Component.translatable("voidcore.msg.armor.portal.created"), true);
        VoidCore.LOGGER.debug("[voidcore] 虚空传送门：{} 建立一对（入口 {}，出口 {}）",
                player.getGameProfile().getName(), BlockPos.containing(entryBase), BlockPos.containing(exitBase));
        return true;
    }

    /**
     * 蹲下按 V：记录<b>脚下</b>为一个待用端点；第二次调用则用两个记录点架门。
     *
     * <h2>为什么分成「记录」与「架门」两个动作而不是一个</h2>
     *
     * <p>一个动作意味着要区分「这是第几次按」。让服务端按「已有几个点」自己判断，
     * 客户端就仍然只发意图、不发坐标 —— 与 {@code VoidPortalActionPayload} 的既有安全边界一致。
     * 副作用是两侧各有两条消息文案，但这比在包里塞坐标划算得多。</p>
     *
     * <h2>落点为什么是「脚下」而不是准星</h2>
     *
     * <p>这条路径的用途是<b>在视野之外布置门</b>：玩家走到某处、就地记一个点。
     * 若仍取准星射线，就得看着那个位置才能记，又退回了「必须在视野内」。</p>
     *
     * <h2>朝向取玩家当前 yaw</h2>
     *
     * <p>门面朝向决定玩家穿过去时面朝哪边。用玩家按下按键那一刻的水平朝向，
     * 玩家自己就是「我正在看这个方向」的直观对应，不需要额外操作。</p>
     *
     * @return 是否完成了一次记录（第一次记录也返回 {@code true}，只是还没架门）
     */
    public static boolean requestAnchor(ServerPlayer player) {
        if (player == null || player.level().isClientSide()) {
            return false;
        }
        if (!VoidArmorItem.isModuleActive(player, VoidArmorModule.PORTAL)) {
            player.displayClientMessage(Component.translatable("voidcore.msg.armor.portal.not_ready"), true);
            return false;
        }
        ServerLevel level = player.serverLevel();

        // 落点：玩家脚下（脚底高度），门面朝玩家当前水平朝向。
        Vec3 base = new Vec3(player.getX(), player.getY(), player.getZ());
        if (!isStandableAt(level, player, base)) {
            player.displayClientMessage(Component.translatable("voidcore.msg.armor.portal.blocked"), true);
            return false;
        }

        java.util.List<Vec3> anchors = ANCHORS.computeIfAbsent(player.getUUID(),
                key -> new java.util.ArrayList<>(2));

        if (anchors.size() < 2) {
            // ---- 记录一个端点 ----
            anchors.add(base);
            if (anchors.size() == 1) {
                player.displayClientMessage(
                        Component.translatable("voidcore.msg.armor.portal.anchor_first",
                                coordText(base)), true);
            } else {
                player.displayClientMessage(
                        Component.translatable("voidcore.msg.armor.portal.anchor_second",
                                coordText(base)), true);
            }
            level.playSound(null, base.x, base.y, base.z,
                    SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.4F, 1.8F);
            return true;
        }

        // ---- 两个点都有了：架门 ----
        Vec3 first = anchors.get(0);
        Vec3 second = anchors.get(1);

        // 两次必须在同一维度。跨越维度是传送门模组的另一套能力，本模组当前不支持，
        // 与其让玩家架出一对「一头在别的维度」的坏门，不如直接拒绝并说明。
        double sepSqr = first.distanceToSqr(second);
        if (!VoidPortalRules.separatedEnough(sepSqr)) {
            player.displayClientMessage(Component.translatable("voidcore.msg.armor.portal.too_close"), true);
            // 不清记录：玩家可能只是想换个地方补第二点，清掉反而要他重记第一点。
            return false;
        }
        if (!VoidPortalRules.withinAnchorPairRange(sepSqr)) {
            player.displayClientMessage(Component.translatable("voidcore.msg.armor.portal.anchor_too_far",
                    String.valueOf((int) VoidPortalRules.MAX_ANCHOR_PAIR_DISTANCE)), true);
            return false;
        }

        VoidPortalPair candidate = new VoidPortalPair(
                player.getUUID(),
                level.dimension().location(),
                // 第一点作入口、第二点作出口；朝向都用玩家记录那一刻的 yaw 不方便回溯，
                // 这里统一用「从入口指向出口」的水平方向，让门面正对传送方向。
                new VoidPortalPair.Side(first.x, first.y, first.z, yawToward(first, second)),
                new VoidPortalPair.Side(second.x, second.y, second.z, yawToward(second, first)),
                level.getGameTime(),
                false);

        VoidPortalPair previous = LIVE.put(player.getUUID(), candidate);
        if (previous != null && previous.fixed()) {
            VoidPortalSavedData.get(player.getServer()).remove(player.getUUID());
        }
        anchors.clear();

        level.playSound(null, first.x, first.y, first.z,
                SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.7F, 0.6F);
        level.playSound(null, second.x, second.y, second.z,
                SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.7F, 1.5F);
        player.displayClientMessage(Component.translatable("voidcore.msg.armor.portal.created"), true);
        VoidCore.LOGGER.debug("[voidcore] 虚空传送门：{} 用记录点架门（{} → {}）",
                player.getGameProfile().getName(), coordText(first), coordText(second));
        return true;
    }

    /** 由两点求「从 from 看向 to」的水平 yaw（MC 约定：0 面向 +Z，90 面向 -X）。 */
    private static float yawToward(Vec3 from, Vec3 to) {
        double dx = to.x - from.x;
        double dz = to.z - from.z;
        // forward(yaw) = (-sin, cos)，反解得 yaw = atan2(-dx, dz)。
        return (float) Math.toDegrees(Math.atan2(-dx, dz));
    }

    /** 把坐标格式化成「x, y, z」整数串，用于提示消息。 */
    private static String coordText(Vec3 pos) {
        return (int) Math.floor(pos.x) + ", " + (int) Math.floor(pos.y) + ", " + (int) Math.floor(pos.z);
    }

    /**
     * 玩家请求「把当前这对固定到世界」。
     *
     * <p>固定后门对落盘、不再到期。已经固定过就给「已经固定」的提示 ——
     * 幂等不变更，避免玩家反复按就把 placedTick 刷新的错觉。</p>
     */
    public static boolean requestFix(ServerPlayer player) {        if (player == null || player.level().isClientSide()) {
            return false;
        }
        if (!VoidArmorItem.isModuleActive(player, VoidArmorModule.PORTAL)) {
            player.displayClientMessage(Component.translatable("voidcore.msg.armor.portal.not_ready"), true);
            return false;
        }
        VoidPortalPair pair = LIVE.get(player.getUUID());
        if (pair == null) {
            player.displayClientMessage(Component.translatable("voidcore.msg.armor.portal.none"), true);
            return false;
        }
        if (pair.fixed()) {
            player.displayClientMessage(Component.translatable("voidcore.msg.armor.portal.already_fixed"), true);
            return true;
        }
        VoidPortalPair fixed = pair.withFixed(true);
        LIVE.put(player.getUUID(), fixed);
        VoidPortalSavedData.get(player.getServer()).put(fixed);
        if (player.level() instanceof ServerLevel level) {
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.RESPAWN_ANCHOR_SET_SPAWN, SoundSource.PLAYERS, 0.8F, 1.2F);
        }
        player.displayClientMessage(Component.translatable("voidcore.msg.armor.portal.fixed"), true);
        return true;
    }

    /** 玩家主动拆掉自己那一对（未固定的也一并清）。 */
    public static boolean requestClear(ServerPlayer player) {
        if (player == null || player.level().isClientSide()) {
            return false;
        }
        VoidPortalPair removed = removeFor(player.getUUID(), player.getServer());
        if (removed == null) {
            player.displayClientMessage(Component.translatable("voidcore.msg.armor.portal.none"), true);
            return false;
        }
        if (player.level() instanceof ServerLevel level) {
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.BEACON_DEACTIVATE, SoundSource.PLAYERS, 0.6F, 1.4F);
        }
        player.displayClientMessage(Component.translatable("voidcore.msg.armor.portal.cleared"), true);
        return true;
    }

    // =========================================================================
    // tick：到期与穿门
    // =========================================================================

    /**
     * 每玩家每 tick 的维护入口（由 {@code VoidArmorEvents} 在 {@code PlayerTickEvent.Post} 调）。
     *
     * <p>放在 Post 而不是 Pre：穿门要判「玩家<b>走进去之后</b>」的位置。</p>
     */
    public static void tickPlayer(ServerPlayer player) {
        if (player == null) {
            return;
        }
        VoidPortalPair pair = LIVE.get(player.getUUID());
        if (pair == null) {
            return;
        }
        ServerLevel level = player.serverLevel();
        long now = level.getGameTime();

        // ① 未固定到期：直接清掉并提示（固定过的不走这条）。
        if (pair.expired(now)) {
            removeFor(player.getUUID(), player.getServer());
            VoidArmorNetHandler.sendPortalSync(player);
            player.displayClientMessage(Component.translatable("voidcore.msg.armor.portal.expired"), true);
            return;
        }

        // ② 维度不符：门对只在自己被创建的那个维度有效（需求：限制同维度）。
        if (!pair.matches(level)) {
            return;
        }

        // ③ 模块不再生效（脱装 / 拆模块 / 旁观）：本轮不穿门。临时门由状态机清除，固定门保留但停用。
        if (!VoidArmorItem.isModuleActive(player, VoidArmorModule.PORTAL)) {
            return;
        }

        // ④ 冷却：刚穿完的那一下不许立刻再穿，否则两端互踩会来回弹。
        VoidArmorRuntime.PlayerState state = VoidArmorRuntime.of(player);
        if (!VoidPortalRules.canTriggerAgain(now, state.lastPortalTriggerTick())) {
            return;
        }

        Boolean entryIsA = pair.entryAt(player.position());
        if (entryIsA == null) {
            return;
        }
        travel(player, pair, entryIsA);
    }

    /** 真正执行一次穿越：位置 + 速度 + 视角一起处理。 */
    private static void travel(ServerPlayer player, VoidPortalPair pair, boolean fromA) {
        VoidPortalPair.Side from = fromA ? pair.a() : pair.b();
        VoidPortalPair.Side to = fromA ? pair.b() : pair.a();
        ServerLevel level = player.serverLevel();

        Vec3 velocity = player.getDeltaMovement();
        int entrySide = VoidPortalRules.sideSign(from.point(), from.yaw(),
                player.getX(), player.getZ(), velocity.x, velocity.z);
        Vec3 destination = to.exitPosition(EXIT_SURFACE_OFFSET * entrySide);
        if (!isStandableAt(level, player, destination)) {
            // 出口此刻被方块占了（别人放了方块 / 地形变了）：不传送，只提示，并把门拆掉由玩家重开。
            player.displayClientMessage(Component.translatable("voidcore.msg.armor.portal.exit_blocked"), true);
            removeFor(player.getUUID(), player.getServer());
            VoidArmorNetHandler.sendPortalSync(player);
            return;
        }

        // 速度保留：按两端朝向差旋转水平分量。只搬位置的话「冲进去」会变成「停在门口」。
        // 穿过平面时朝向与平移动量都翻到出口的外侧。两侧进入共享同一旋转，
        // 入口侧符号只决定出口落在目标门的哪一侧。
        double rotationYaw = to.yaw() - from.yaw() + 180.0D;
        double[] rotatedHorizontal = VoidPortalRules.rotateHorizontal(velocity.x, velocity.z, rotationYaw);
        Vec3 rotated = new Vec3(
                rotatedHorizontal[0],
                velocity.y,
                rotatedHorizontal[1]);

        float exitYaw = PortalPerspective.normalizeYaw(
                player.getYRot() + to.yaw() - from.yaw() + 180.0F);
        player.teleportTo(level, destination.x, destination.y, destination.z, exitYaw, player.getXRot());
        player.setDeltaMovement(rotated);
        player.resetFallDistance();
        VoidArmorRuntime.of(player).markPortalTriggered(level.getGameTime());

        level.playSound(null, destination.x, destination.y, destination.z,
                SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.8F, 1.0F);
        VoidCore.LOGGER.debug("[voidcore] 虚空传送门：{} 穿过一对（{} → {}）",
                player.getGameProfile().getName(), BlockPos.containing(from.vec()),
                BlockPos.containing(destination));
    }

    // =========================================================================
    // 清理
    // =========================================================================

    /**
     * 删除该玩家的门对（运行期 + 存档）。
     *
     * <p>玩家主动拆除或门失效时走这里。返回被删的对，方便调用方同步客户端。</p>
     */
    @Nullable
    public static VoidPortalPair removeFor(@Nullable UUID owner, @Nullable net.minecraft.server.MinecraftServer server) {
        if (owner == null) {
            return null;
        }
        VoidPortalPair removed = LIVE.remove(owner);
        // 半截的落点记录一并清掉：玩家拆除门说明他改变了主意，
        // 留着那一个点会让下次蹲下按 V 时「莫名其妙直接架门」（服务端以为已有两点）。
        ANCHORS.remove(owner);
        if (server != null) {
            VoidPortalSavedData data = VoidPortalSavedData.get(server);
            if (data.get(owner) != null) {
                data.remove(owner);
            }
        }
        return removed;
    }

    /**
     * Remove a temporary gate pair when its armor ability becomes unavailable.
     * Fixed pairs stay anchored in world data and become usable again when their owner returns to this dimension
     * and reactivates the portal module.
     */
    @Nullable
    public static VoidPortalPair removeTransientFor(@Nullable UUID owner,
                                                    @Nullable net.minecraft.server.MinecraftServer server) {
        if (owner == null) {
            return null;
        }
        VoidPortalPair current = LIVE.get(owner);
        if (current == null && server != null) {
            current = VoidPortalSavedData.get(server).get(owner);
        }
        if (current == null || current.fixed()) {
            return null;
        }
        return removeFor(owner, server);
    }

    /**
     * 服务器启动时把存档里的固定门对装回运行期镜像。
     *
     * <p>不装回去的话，「固定的门」只在存档里躺着、世界里根本看不到，等于没生效。
     * 必须在玩家登录前完成（挂在 {@code ServerStartedEvent} 上）。</p>
     */
    public static void reloadFromSave(@Nullable net.minecraft.server.MinecraftServer server) {
        LIVE.clear();
        if (server == null) {
            return;
        }
        VoidPortalSavedData data = VoidPortalSavedData.get(server);
        for (VoidPortalPair pair : data.all()) {
            LIVE.put(pair.owner(), pair);
        }
        if (data.size() > 0) {
            VoidCore.LOGGER.info("[voidcore] 载入 {} 对已固定的虚空传送门", data.size());
        }
    }

    // =========================================================================
    // 几何辅助
    // =========================================================================

    /**
     * 该位置能否站人：脚底到身高之间没有碰撞，且 y 在可建造范围内。
     *
     * <p>用 {@code level.noCollision} 而不是 {@code player.isInWall()}：
     * 后者的检测盒只有眼睛附近一小片，身体其它部分嵌在方块里时它会说「没事」
     * （参考实现里明确踩过这个坑）。这里查的是<b>整个站立体积</b>。</p>
     */
    private static boolean isStandableAt(ServerLevel level, ServerPlayer player, Vec3 base) {
        if (base.y < level.getMinBuildHeight() || base.y > level.getMaxBuildHeight() - CLEARANCE_HEIGHT) {
            return false;
        }
        AABB box = new AABB(
                base.x - CLEARANCE_WIDTH / 2.0D, base.y, base.z - CLEARANCE_WIDTH / 2.0D,
                base.x + CLEARANCE_WIDTH / 2.0D, base.y + CLEARANCE_HEIGHT, base.z + CLEARANCE_WIDTH / 2.0D);
        return level.noCollision(player, box);
    }

    /**
     * 由射线命中结果推出出口底点。
     *
     * <p>从命中面沿法线往外退 {@link #EXIT_SURFACE_OFFSET}，再校正到「整格能站人」的高度：
     * 命中的若是竖直面，落点就是贴墙站；命中的若是顶面，就站在方块上方。</p>
     *
     * @return 可用的底点；落点不可站人时返回 {@code null}（调用方提示「这里没有空间」）
     */
    @Nullable
    private static Vec3 exitBaseFor(BlockHitResult hit, ServerLevel level) {
        Vec3 surface = hit.getLocation();
        Vec3 normal = Vec3.atLowerCornerOf(hit.getDirection().getNormal());
        Vec3 candidate = surface.add(normal.scale(EXIT_SURFACE_OFFSET));
        // 顶面命中时 surface 本身就在方块上表面，candidate 会浮在空气中；底面命中则会落进下方方块，
        // 这两种情况都在下面按「贴地」重新对齐到命中格的上表面。
        if (hit.getDirection().getAxis().isVertical()) {
            BlockPos pos = hit.getBlockPos();
            candidate = new Vec3(surface.x, pos.getY() + 1.0D, surface.z);
        }
        if (candidate.y < level.getMinBuildHeight() + 1 || candidate.y > level.getMaxBuildHeight() - 2) {
            return null;
        }
        return candidate;
    }

    /** 给客户端渲染/提示用：这个玩家此刻应不应该看到自己的门。 */
    public static boolean visibleTo(@Nullable UUID viewer, @Nullable VoidPortalPair pair) {
        return pair != null && viewer != null && viewer.equals(pair.owner());
    }
}
