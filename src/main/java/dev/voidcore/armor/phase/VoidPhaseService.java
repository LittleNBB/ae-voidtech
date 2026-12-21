package dev.voidcore.armor.phase;

import dev.voidcore.armor.VoidArmorItem;
import dev.voidcore.armor.VoidArmorModule;
import dev.voidcore.armor.net.VoidArmorNetHandler;
import dev.voidcore.armor.state.VoidArmorRuntime;
import dev.voidcore.logic.VoidPhaseRules;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 相位（穿方块）模块的<b>服务端唯一权威</b>：该不该开、开的时候怎么走、关的时候怎么脱困。
 *
 * <h2>激活条件（四个条件缺一不可）</h2>
 *
 * <p>只有<b>齐套 + 胸甲装了相位模块 + 非旁观 + 存活</b>，并且<b>玩家自己没关意图</b>时才激活。
 * 前四条由 {@link VoidPhaseRules#shouldEngage} 统一判定（纯函数，单测钉住了顺序与语义），
 * 最后一条来自 {@link VoidArmorRuntime.PlayerState#phaseWanted()} —— 这是有意的分层：
 * 「能力」是装备事实，「意图」是玩家事实，两者分开存才可能出现「模块装了但玩家暂时不想穿墙」。</p>
 *
 * <h2>为什么「写入 noPhysics」的生效点不在本类</h2>
 *
 * <p>{@code Player#tick} 每 tick 都会执行 {@code this.noPhysics = this.isSpectator();}，
 * 而且这句就在 {@code PlayerTickEvent.Pre} 的<b>同一个方法体内、紧接着</b>。
 * 所以本类在 Pre 里写的 {@code true} 会被下一行覆盖 —— <b>本类不是真正的生效点</b>。</p>
 *
 * <p>真正的生效点是 {@code PlayerPhaseMixin}：它注入在那一句重置<b>之后</b>、
 * {@code super.tick()}（真正做移动与碰撞）之前，按 {@link VoidPhaseFlags#forced} 重新置 true。
 * 本类仍然每 tick 写一次，只是为了「同一 tick 内更早的读取」（其它 mod 的 Pre 处理器、
 * 本 mod 的传送与碰撞查询）看到正确的值，属于兜底而非主路径。</p>
 *
 * <p>「激活」因此不是一次性动作，而是<b>每 tick 的持续状态</b>：真值（{@code phaseEngaged}）
 * 记在运行时状态里，效果每 tick 由 mixin 重新施加，客户端的同一值靠边沿同步下发
 * （见 {@link #syncIfChanged}）。</p>
 *
 * <h2>为什么退出时必须先脱困、再关状态</h2>
 *
 * <p>玩家在相位状态下是「嵌在方块里」的：此刻直接把 {@code noPhysics} 改成
 * {@code isSpectator()}（false），原版碰撞立刻生效 —— 玩家会被方块挤住、窒息、甚至被推出边界。
 * 所以退出流程<b>顺序不可换</b>：</p>
 * <ol>
 *   <li>先判是否真的嵌在方块里（{@code level.noCollision(player, boundingBox)} 为 false）；</li>
 *   <li>重叠就按 {@link VoidPhaseRules#escapeOffsets()} 的固定顺序分批搜索可站立位置并
 *       {@code teleportTo}；每 tick 最多探测 {@link VoidPhaseRules#MAX_ESCAPE_ATTEMPTS} 项，
 *       搜索续点记在运行时状态里；</li>
 *   <li>本轮预算内一个都找不到就保持 noPhysics 一 tick，下 tick 从续点继续 ——
 *       宁可多穿几帧，也绝不把玩家留在方块里窒息。</li>
 * </ol>
 *
 * <h2>为什么退出搜索要分批并记住游标</h2>
 *
 * <p>只有 {@code phaseEngaged != shouldEngage} 且需要退出时才执行脱困搜索。
 * 「模块生效集」的变化同样体现在这个比较里 —— 因为 {@code shouldEngage} 每 tick 都由
 * 装备事实重算，脱装/拆模块会立刻让它变 false。这样正常游走时每 tick 只做几次布尔运算。</p>
 *
 * <p>候选表较长：单 tick 全量探测会在密闭空间里形成尖峰，只反复查固定前几项又会让
 * 后面的候选永远轮不到。因此每 tick 通过 {@link VoidPhaseRules#stepEscapeSearch} 只推进
 * 一批，并把 {@code nextCursor} 写回 {@link VoidArmorRuntime.PlayerState}。状态里只存
 * 候选索引，每批碰撞盒都用本轮读取的 {@code player.position()} 与
 * {@code player.getBoundingBox()} 重新生成，玩家被移动后搜索自然从新位置继续；
 * 命中或任何相位状态切换都会清零游标。</p>
 */
public final class VoidPhaseService {

    private VoidPhaseService() {
    }

    /**
     * 每个服务端玩家的相位维护入口（由 {@code VoidArmorEvents} 在 {@code PlayerTickEvent.Pre} 调用）。
     *
     * <p>时序要求：必须在「模块生效状态机」（{@code VoidArmorService}）<b>之后</b>跑，
     * 否则本 tick 的 shouldEngage 可能还用的是上一次的装备判定结果。</p>
     */
    public static void tickServer(ServerPlayer player) {
        if (player == null) {
            return;
        }
        VoidArmorRuntime.PlayerState state = VoidArmorRuntime.of(player);

        boolean fullSet = VoidArmorItem.isFullSet(player);
        // isModuleActive 内部已含 isFullSet，这里仍显式传两个参数：shouldEngage 的语义
        // 是「齐套 && 装了模块」，拆开传入才能在日志/单测里看出是哪一条不满足。
        boolean moduleInstalled = VoidArmorItem.isModuleActive(player, VoidArmorModule.PHASE);
        boolean spectator = player.isSpectator();
        boolean alive = player.isAlive();

        boolean shouldEngage = VoidPhaseRules.shouldEngage(fullSet, moduleInstalled, spectator, alive)
                && state.phaseWanted();
        // 边沿检测的基准：本 tick 动手之前的权威状态。必须在 engage/release 改它之前读。
        boolean before = state.phaseEngaged();

        if (shouldEngage) {
            engage(player, state);
            syncIfChanged(player, before, state.phaseEngaged());
            return;
        }
        if (!before) {
            // 既不该开、也没开着：无事可做（绝大多数玩家的每 tick 路径）。
            return;
        }
        // 原来是 engaged 现在不该 engaged：先脱困，成功后才关状态。
        if (tryEscape(player, state)) {
            release(player, state);
            syncIfChanged(player, before, state.phaseEngaged());
        }
        // 脱困失败：保持当前 noPhysics（此前已由 engage 设为 true），下 tick 重试。
        // 注意此时状态仍是 engaged，边沿没有发生，因此不发包 —— 客户端继续按「能穿」预测，
        // 与服务端「仍保持无碰撞」是一致的。
    }

    /**
     * 只在 {@code phaseEngaged} 真正发生边沿时把新值同步给该玩家。
     *
     * <p><b>为什么必须同步</b>：客户端的碰撞预测只认服务端下发的那一位
     * （见 {@link VoidPhaseFlags#forced}）。不同步的话，服务端已经关掉碰撞而客户端还在按
     * 原版碰撞预测，表现为贴墙抖动或「明明开了却撞墙」。</p>
     *
     * <p><b>为什么只在边沿发</b>：本方法被每 tick 调用，若无条件发就是每秒 20 个包/玩家 ——
     * 纯浪费带宽，而且网络层的积压会把真正的边沿包挤到后面（延迟更大）。
     * 状态不变时两端本来就一致，没有任何新信息可发。</p>
     */
    private static void syncIfChanged(ServerPlayer player, boolean before, boolean after) {
        if (before != after) {
            // 发的是"新的生效值"而不是意图：客户端要拿来直接当 noPhysics 用。
            VoidArmorNetHandler.sendPhaseState(player, after);
        }
    }

    /**
     * 进入（或维持）相位：每 tick 重新施加，因为 Player#tick 会重置 noPhysics。
     *
     * <p><b>这里的写入只是兜底，不是真正的生效点</b>：{@code Player#tick} 开头紧接着就会
     * 执行 {@code this.noPhysics = this.isSpectator();}，把本方法写的值冲掉。
     * 真正让相位在移动判定上生效的是 {@code PlayerPhaseMixin} —— 它注入在那一句重置
     * <b>之后</b>、{@code super.tick()} 之前重新置 true。</p>
     *
     * <p>那为什么还要在这里写一次？为了让<b>同一 tick 内更早的读取</b>看到正确的值
     * （例如其它 mod 挂在 {@code PlayerTickEvent.Pre} 上的处理器、或本 mod 自己的
     * 传送/碰撞查询）。先写一次，这些调用方读到的就不是上一 tick 的陈旧 false。</p>
     */
    private static void engage(ServerPlayer player, VoidArmorRuntime.PlayerState state) {
        player.noPhysics = true;
        player.setNoGravity(true);
        // 关掉「在地面上」：否则原版会在玩家脚下判一次落地，触发落地音效/粒子，
        // 并在某些版本里直接把 noPhysics 的位移结果按地面摩擦吃掉。
        player.setOnGround(false);
        // 相位期间可能整段下坠；把累积高度清零，退出时才不会立刻吃一次摔落伤害。
        player.resetFallDistance();
        state.setPhaseEngaged(true);
    }

    /**
     * 退出相位：先尝试脱困，返回值表示<b>能否安全地把碰撞还回去</b>。
     *
     * <p>{@code true} 表示玩家此刻不在方块里（或已挪到安全位置），调用方可以放心关状态；
     * {@code false} 表示本轮预算内未找到安全位置，必须再等一 tick 从续点继续。</p>
     */
    private static boolean tryEscape(ServerPlayer player, VoidArmorRuntime.PlayerState state) {
        // 不重叠：最理想的情况，直接还碰撞（首项 {0,0,0} 就是这个判定）。
        if (player.level().noCollision(player, player.getBoundingBox())) {
            state.setPhaseEscapeCursor(0);
            return true;
        }

        // 嵌在方块里：按固定顺序分批试候选，每批最多 MAX_ESCAPE_ATTEMPTS 个。
        // 每批的碰撞查询都从本轮当前位置与判定盒重新生成：状态里只存候选索引，
        // 玩家被其它力量挪动后，续点仍按新位置继续，不会瞬移回旧坐标。
        int[][] offsets = VoidPhaseRules.escapeOffsets();
        Vec3 base = player.position();
        AABB boundingBox = player.getBoundingBox();
        VoidPhaseRules.EscapeStep step = VoidPhaseRules.stepEscapeSearch(
                state.phaseEscapeCursor(), offsets.length, index -> {
                    int[] offset = offsets[index];
                    if (offset == null || offset.length < 3) {
                        return false;
                    }
                    // 候选盒 = 当前判定盒平移。玩家 boundingBox 的 minY 就是脚部 y，
                    // 所以「平移判定盒」与「把偏移加到脚部坐标再重算盒」是同一个结果，
                    // 但前者不用重建 AABB。
                    AABB candidate = boundingBox.move(offset[0], offset[1], offset[2]);
                    return player.level().noCollision(player, candidate);
                });
        // 命中时 nextCursor 已是 0（成功清零）；未命中时是下一 tick 的续点。
        state.setPhaseEscapeCursor(step.nextCursor());
        int found = step.foundIndex();
        if (found < 0) {
            return false;
        }
        int[] offset = offsets[found];
        player.teleportTo(base.x + offset[0], base.y + offset[1], base.z + offset[2]);
        // 脱困是「往上/往旁边挪」，可能自带高度差，清零避免退出瞬间吃摔落伤害。
        player.resetFallDistance();
        return true;
    }

    /** 真正关掉相位状态：碰撞与重力都交回原版（旁观者本来就该是无碰撞 + 无重力）。 */
    private static void release(ServerPlayer player, VoidArmorRuntime.PlayerState state) {
        boolean spectator = player.isSpectator();
        player.noPhysics = spectator;
        player.setNoGravity(spectator);
        player.resetFallDistance();
        state.setPhaseEngaged(false);
    }

    /**
     * 无条件清相位（死亡 / 断线 / 换维度 / 服务器停止）。
     *
     * <p><b>刻意不脱困</b>：这些时机玩家已经不在世界里（或即将被重建），
     * {@code teleportTo} 要么无效、要么把尸体挪到别处导致掉落物位置诡异。
     * 此时只需要保证「状态与碰撞标记不放出去」—— 新实体由原版按正常规则生成。</p>
     */
    public static void onPlayerRemoved(ServerPlayer player) {
        if (player == null) {
            return;
        }
        // 只在"原本真的开着"时才补发一次关闭包：这是边沿的最后一站 ——
        // 退出流程走不到 tickServer（断线/换维度/死亡），若这里不发，客户端会带着
        // "正在穿墙"留在内存里，重进世界后表现为刚进服就能穿方块、且毫无服务端授权。
        VoidArmorRuntime.PlayerState state = VoidArmorRuntime.peek(player.getUUID());
        if (state != null && state.phaseEngaged()) {
            // 发包前不判 player.connection：sendPhaseState 内部走 PacketDistributor，
            // 它自己会处理"连接已失效"的情况（断开时安静丢弃），这里再判一次是多余的。
            // 顺序上先发包、后清状态：先清的话客户端拿到的就是一条"关闭"以外的旧值。
            VoidArmorNetHandler.sendPhaseState(player, false);
        }
        boolean spectator = player.isSpectator();
        player.noPhysics = spectator;
        player.setNoGravity(spectator);
        if (state != null) {
            state.setPhaseEngaged(false);
        }
    }

    /**
     * 翻转玩家的相位意图（按键入口）。
     *
     * <p>能力不满足时<b>返回 false 且不翻转</b>：否则玩家会看到「按了没反应但提示已开启」，
     * 或者带着 {@code phaseWanted=false} 去修装备，修好之后莫名其妙穿不了墙。
     * 返回新值是为了让网络层知道要不要回一条提示。</p>
     */
    public static boolean toggle(ServerPlayer player) {
        if (player == null || player.level().isClientSide()) {
            return false;
        }
        // 注意此处<b>不</b>看 phaseWanted：意图本身就是要被翻转的那个值。
        boolean capable = VoidPhaseRules.shouldEngage(
                VoidArmorItem.isFullSet(player),
                VoidArmorItem.isModuleActive(player, VoidArmorModule.PHASE),
                player.isSpectator(),
                player.isAlive());
        if (!capable) {
            return false;
        }
        return VoidArmorRuntime.of(player).togglePhaseWanted();
    }
}
