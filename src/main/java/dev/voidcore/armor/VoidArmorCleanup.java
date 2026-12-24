package dev.voidcore.armor;

import dev.voidcore.VoidCore;
import dev.voidcore.armor.erosion.VoidErosionService;
import dev.voidcore.armor.net.VoidArmorNetHandler;
import dev.voidcore.armor.phase.VoidPhaseService;
import dev.voidcore.armor.portal.VoidPortalService;
import dev.voidcore.armor.state.VoidArmorRuntime;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingEquipmentChangeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * 虚空装甲的<b>会话清理入口</b>（游戏总线，全部服务端）。
 *
 * <h2>为什么清理必须独立成一个类</h2>
 *
 * <p>{@link VoidArmorEvents} 负责的是「穿着套装时每 tick 有什么效果」，语义是<b>持续状态</b>；
 * 本类负责的是「什么时候必须把状态全部丢掉」，语义是<b>生命周期边沿</b>。两者混在一起时，
 * 读代码的人很容易以为「脱装备不用管，下一 tick 判定自己会停」—— 但相位与传送都持有
 * <b>不能自动失效</b>的东西：{@code noPhysics}（不主动还原，玩家会一直穿方块）
 * 和世界里的门对（不主动删，门会留在原地成为垃圾）。</p>
 *
 * <h2>为什么第一行都是服务端守卫</h2>
 *
 * <p>客户端物品栏只是同步副本：客户端上的「脱装备」事件可能是网络延迟造成的中间态，
 * 在那里做清理会误删服务端的门对与相位状态。反过来，服务端的判定永远是正确的 ——
 * 所以这里每个处理器第一行要么 {@code instanceof ServerPlayer}，要么显式
 * {@code isClientSide()} 守卫。</p>
 *
 * <h2>六个时机</h2>
 * <ol>
 *   <li><b>登录</b> —— 把权威初值推给客户端，覆盖它可能残留的旧标志；</li>
 *   <li><b>装备变化</b> —— 侵蚀领域在这一步<b>只脱钩不丢状态</b>，由领域自己在随后
 *       tick 里无晶体收回；PORTAL 模块失效时拆临时门对。相位不在这里直接改状态：
 *       四槽资格由正常玩家 tick 读取实际装备后走安全脱困，成功才恢复碰撞；</li>
 *   <li><b>死亡</b> —— 状态与传送门遍历状态不跨死亡保留；</li>
 *   <li><b>断线</b> —— 运行时 Map 与遍历状态里的条目不能留给下一个登录会话；</li>
 *   <li><b>重生（Clone）</b> —— 旧实体被新实体替换，旧 UUID 的相位与遍历状态必须清除；</li>
 *    <li><b>换维度</b> —— 临时门对清除、固定门在原维度保留，相位状态与遍历状态重置。</li>
 * </ol>
 */
@EventBusSubscriber(modid = VoidCore.MODID)
public final class VoidArmorCleanup {

    private VoidArmorCleanup() {
    }

    /**
     * 登录：把权威初始值推一次给客户端。
     *
     * <p><b>为什么需要这一推</b>：{@code VoidPhaseFlags.clientActive} 是客户端进程级的静态字段，
     * 与「当前连接」无关。客户端可能残留上一个世界 / 上一次会话的标志（例如异常退出没走到
     * 登出事件）。残留为 true 时，客户端 {@code PlayerPhaseMixin} 会每 tick 把 {@code noPhysics}
     * 置 true —— 玩家刚进服就能穿方块，而且<b>服务端完全没有授权</b>，于是每 tick 被位置纠正
     * 拉回去。登录时无条件推一次 {@code false}，就是把客户端拉回与服务端一致的起点。</p>
     *
     * <p>推 {@code false} 而不是推当前 {@code phaseEngaged()}：登录瞬间玩家还没 tick 过，
     * 服务端此刻的相位必然未激活（{@code VoidArmorRuntime} 里可能是上一次的残留，
     * 而 {@code PlayerLoggedOutEvent} 已经清过；即便某条异常路径没清，也应当以"未激活"
     * 作为安全初值 —— 少穿一 tick 只是慢一点，多穿一 tick 是穿墙 bug）。</p>
     *
     * <p>用 {@code PlayerLoggedInEvent} 而不是在包里带初始值：登录事件在服务端主线程、
     * 玩家实体已就绪，是唯一能确定"该往谁发"的时机。</p>
     */
    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) {
            return;
        }
        // 登录时把权威初始值推一次：客户端可能残留上一个世界/上一次会话的标志。
        VoidArmorNetHandler.sendPhaseState(sp, false);
        VoidArmorNetHandler.sendPortalSync(sp);
        // 侵蚀领域的雾状态同样要清：VoidErosionClientState 是客户端进程级静态字段，
        // 与「当前连接」无关，不清会让玩家一进服就带着上一次会话的雾。
        VoidErosionService.sync(sp);
    }

    /**
     * 装备变化：只做「模块退出」侧的清理，不在装备事件里直接改相位。
     *
     * <p>侵蚀领域先于胸甲槽过滤判定：模块装在头盔上，但整套拆散也可能从其它槽位开始，
     * 一旦不再生效就立刻 {@code cancelFor}（只脱钩不丢状态，由领域随后 tick 无晶体收回）。</p>
     *
     * <p>胸甲槽之后只处理 PORTAL 模块退出：拆掉临时门对，固定门对留在世界中。
     * {@code isModuleActive} 已含齐套判定，所以脱掉头盔等「整套拆散」也会走到这里。
     * 相位不在此处直接还原碰撞：四槽资格由正常 tick 读取实际装备重新判定，
     * 退出时由 {@link VoidPhaseService} 先安全脱困，成功后才恢复碰撞并同步客户端，
     * 避免装备事件绕过脱困流程或额外触发相位 tick。</p>
     */
    @SubscribeEvent
    public static void onEquipmentChange(LivingEquipmentChangeEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.level().isClientSide()) {
            return;
        }

        // 侵蚀领域只关心「头盔」这一个槽（EROSION 模块在 HEAD 上），
        // 但「整套拆散」也可能从胸甲/靴子/护腿开始，所以先做领域判定。
        // 一旦头盔被摘或整套失效，领域立刻失去维持资格 → 走无晶体收回（不直接丢状态）。
        if (!VoidArmorItem.isModuleActive(player, VoidArmorModule.EROSION)) {
            VoidErosionService.cancelFor(player.getUUID());
        }

        if (event.getSlot() != EquipmentSlot.CHEST) {
            return;
        }
        // 模块退出：临时门对移除；已固定的门仍留在原维度，等待主人重新启用模块。
        if (!VoidArmorItem.isModuleActive(player, VoidArmorModule.PORTAL)
                && VoidPortalService.removeTransientFor(player.getUUID(), player.getServer()) != null) {
            VoidArmorNetHandler.sendPortalSync(player);
        }
    }

    /**
     * 死亡：相位还原 + 临时门对删除 + 传送门遍历状态清除 + 运行时状态丢弃。
     *
     * <p>四件事都要做，缺一不可：只还原碰撞会留临时门对等玩家复活后意外穿越；
     * 只删门会留着 {@code phaseEngaged = true}，玩家重生后服务端以为他正穿着墙；
     * 不清遍历状态会把旧会话的采样与穿门冷却带到复活后。{@code VoidArmorRuntime.forget}
     * 放在最后，因为它把上面装甲侧的「记忆」也一并清掉。</p>
     */
    @SubscribeEvent
    public static void onLivingDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.level().isClientSide()) {
            return;
        }
        VoidPhaseService.onPlayerRemoved(player);
        if (VoidPortalService.removeTransientFor(player.getUUID(), player.getServer()) != null) {
            VoidArmorNetHandler.sendPortalSync(player);
        }
        VoidPortalService.clearTraversalFor(player.getUUID());
        // 侵蚀领域：施法状态不跨死亡保留，但**不能直接丢状态** ——
        // 直接丢会让半个球永久留在世界里。cancelFor 只做「脱钩」，领域随后
        // 因付不出晶体自动转收回，由服务器时钟逐层还原（见 VoidErosionService）。
        VoidErosionService.cancelFor(player.getUUID());
        VoidArmorRuntime.forget(player.getUUID());
    }

    /**
     * 断线：清理临时门对与遍历状态，固定门对保留在存档里。
     *
     * <p>运行时 Map 是纯内存的，不清就会一直增长（长期开服的隐性泄漏），
     * 更要紧的是：玩家重新登录时拿到的是<b>新实体</b>，旧状态里的
     * {@code phaseEngaged = true} 会让服务端以为他先前的碰撞从未还原。</p>
     */
    @SubscribeEvent
    public static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.level().isClientSide()) {
            return;
        }
        VoidPhaseService.onPlayerRemoved(player);
        VoidPortalService.clearAnchorsFor(player.getUUID());
        VoidPortalService.clearTraversalFor(player.getUUID());
        VoidPortalService.removeTransientFor(player.getUUID(), player.getServer());
        VoidErosionService.cancelFor(player.getUUID());
        VoidArmorRuntime.forget(player.getUUID());
    }

    /**
     * 重生复制（{@code PlayerEvent.Clone}）。
     *
     * <p>{@code getOriginal()} 是<b>旧实体</b>，它的 UUID 与新的相同（原版保留 UUID），
     * 但旧实体已经不再 tick —— 相位状态如果留在它的名下，新实体永远看不到清理动作。
     * 所以这里对旧实体做一次收尾，再由 {@code forget} 把整条记录丢掉，
     * 让新实体从干净的初值开始（意图复位为 true，见 {@code PlayerState#reset}）。</p>
     *
     * <p>注意 {@code getOriginal()} 的静态类型是 {@link Player}，必须自己判
     * {@code ServerPlayer}：客户端也会触发 Clone，那里没有服务器、也不该碰状态。</p>
     */
    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone event) {
        if (!(event.getOriginal() instanceof ServerPlayer original) || original.level().isClientSide()) {
            return;
        }
        // 旧实体的世界已经是即将被替换的旧世界，这里不做脱困（onPlayerRemoved 有意如此）。
        VoidPhaseService.onPlayerRemoved(original);
        VoidPortalService.clearTraversalFor(original.getUUID());
        VoidArmorRuntime.forget(original.getUUID());
    }

    /**
     * 换维度：门对只在其所属维度可见/使用（两端仍位于同一维度），
     * 相位状态也要重置 —— 换维度时原版会重建实体并重新定位，此前累积的
     * {@code noPhysics} 语义在新维度里没有意义，留着会让玩家在新维度里自由穿方块。
     */
    @SubscribeEvent
    public static void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.level().isClientSide()) {
            return;
        }
        VoidPhaseService.onPlayerRemoved(player);
        VoidPortalService.removeTransientFor(player.getUUID(), player.getServer());
        VoidPortalService.clearTraversalFor(player.getUUID());
        VoidArmorNetHandler.sendPortalSync(player);
        // 换维度：施法状态不跟着走（规格明确）。领域本体留在原维度，
        // 因「玩家不在本维度」而付不出维持费 → 自动逐层收回，不会丢下半个洞。
        VoidErosionService.cancelFor(player.getUUID());
        // reset() 而不是 forget()：玩家仍然在线，运行时条目留着（省一次分配），
        // 但模块生效集/相位意图全部回到初值，避免旧维度的事实泄漏到新维度。
        // 传送门遍历状态已由 clearTraversalFor 显式清除，采样与冷却不会跨维度延续。
        VoidErosionService.sync(player);
        VoidArmorRuntime.of(player).reset();
    }
}
