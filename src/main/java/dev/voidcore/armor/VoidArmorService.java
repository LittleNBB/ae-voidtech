package dev.voidcore.armor;

import dev.voidcore.armor.portal.VoidPortalService;
import dev.voidcore.armor.state.VoidArmorRuntime;
import dev.voidcore.armor.net.VoidArmorNetHandler;
import java.util.EnumSet;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;

/**
 * 虚空装甲的<b>模块生效状态机</b>（服务端，每 tick 一次）。
 *
 * <h2>为什么把「模块生效集」做成显式状态</h2>
 *
 * <p>模块是否生效是<b>每 tick 都能重算</b>的装备事实（{@link VoidArmorItem#isModuleActive}）——
 * 既然是纯函数，最直觉的写法是「每 tick 都按现在的判定去执行一遍副作用」。
 * 那样会带来三个实际问题：</p>
 * <ul>
 *   <li><b>每 tick 删门。</b>临时传送门的清理会去 {@code LIVE} 与存档里删门对，
 *       每 tick 重复调用是纯浪费，而且会让日志被刷满；</li>
 *   <li><b>每 tick 重跑脱困搜索。</b>相位的退出流程包含几十个候选的 {@code noCollision} 查询，
 *       这是本模组最贵的一段代码，绝不能挂在无条件路径上；</li>
 *   <li><b>丢失「刚才还生效、现在没了」这个信息。</b>副作用天然需要的是<b>边沿</b>（变化），
 *       而不是电平（当前值）。每 tick 重跑等于把边沿信息扔掉。</li>
 * </ul>
 *
 * <p>所以把「上一次判定为生效的集合」显式存在 {@link VoidArmorRuntime.PlayerState} 里，
 * 每 tick 与本次判定比对，<b>只有 {@code replaceActiveModules} 报告变化时才执行退出清理</b>。
 * 这不是缓存优化，而是把「进入 / 退出」这两种事件变成一等公民 —— 相位与传送的退出逻辑
 * 都依赖它。</p>
 *
 * <h2>为什么会话状态必须跟着服务器走</h2>
 *
 * <p>{@code VoidArmorRuntime} 是纯内存 Map。服务器停止时不清空，下一次启动的「同一个 UUID」
 * 就会带着上一次世界的 {@code phaseEngaged = true} 回来，而那个 noPhysics 从没被真正设置过 ——
 * 表现为「一进服就穿墙且不落地」。清理点挂在 {@code ServerStoppedEvent}，
 * 见 {@code VoidCore} 构造函数的注册行。</p>
 */
public final class VoidArmorService {

    private VoidArmorService() {
    }

    /**
     * 每个服务端玩家每 tick 的模块状态机（由 {@code VoidArmorEvents} 在
     * {@code PlayerTickEvent.Pre} 调用，且必须<b>早于</b>相位服务）。
     */
    public static void tickServer(ServerPlayer player) {
        if (player == null || player.level().isClientSide()) {
            return;
        }
        VoidArmorRuntime.PlayerState state = VoidArmorRuntime.of(player);

        // ① 本 tick 应生效的集合。遍历枚举而不是逐个手写 if：
        // 以后加模块只需要在这里加一个条目，不会漏掉「忘记参与状态机」。
        EnumSet<VoidArmorModule> next = EnumSet.noneOf(VoidArmorModule.class);
        for (VoidArmorModule module : VoidArmorModule.values()) {
            if (VoidArmorItem.isModuleActive(player, module)) {
                next.add(module);
            }
        }

        // ② 与上一次比对。返回值是「有没有变化」，也就是这一 tick 的边沿。
        boolean changed = state.replaceActiveModules(next);
        if (changed) {
            // ③ 只清理<b>退出</b>的模块。进入侧不需要动作：相位由 VoidPhaseService 每 tick
            // 按 shouldEngage 自行施加，传送门没有「进入」这一说（门由玩家主动开）。
            UUID playerId = player.getUUID();
            if (!next.contains(VoidArmorModule.PORTAL)) {
                // 模块退出时拆掉临时门。已固定的门保留在世界存档里，但模块未激活时不可穿越。
                if (VoidPortalService.removeTransientFor(playerId, player.getServer()) != null) {
                    VoidArmorNetHandler.sendPortalSync(player);
                }
            }
            // 相位不做任何事：它的退出必须「先脱困再关状态」，那套时序只有
            // VoidPhaseService 知道（它拿得到实体，能 teleportTo），在这里重复判断
            // 会出现两份会各自漂移的脱困实现。
        }

        // ④ 门对维护（到期 / 穿门）每 tick 都要跑：它自己内部先做 null 判定，
        // 没有门对时是一次 Map 查询就返回，代价可忽略。
        VoidPortalService.tickPlayer(player);
    }
}
