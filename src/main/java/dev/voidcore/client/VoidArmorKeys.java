package dev.voidcore.client;

import com.mojang.blaze3d.platform.InputConstants;

import dev.voidcore.VoidCore;
import dev.voidcore.armor.net.VoidErosionPayload;
import dev.voidcore.armor.net.VoidPhaseTogglePayload;
import dev.voidcore.armor.net.VoidPortalActionPayload;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * 虚空装甲的客户端按键：生成门对 / 固定 / 拆除，以及相位翻转。
 *
 * <h2>本类挂在游戏总线上</h2>
 *
 * <p>{@code @EventBusSubscriber(value = Dist.CLIENT)} 不写 {@code bus} 时走的是
 * <b>游戏总线</b>（{@code NeoForge.EVENT_BUS}），{@link ClientTickEvent.Post} 恰好在这条总线上。
 * 而按键的<b>注册</b>发生在 <b>mod 总线</b>（{@code RegisterKeyMappingsEvent} 实现
 * {@code IModBusEvent}）。一个类只能标一个 {@link EventBusSubscriber}，所以 mod 总线的注册入口
 * 放在 {@link VoidArmorKeyRegistration}（{@code bus = MOD}），由唯一注册入口调用本类的
 * {@link #register}。</p>
 *
 * <p>若把注册方法也写在外层（只挂游戏总线），表现是<b>静默失效</b>：四个键永远不会出现在
 * 「控制」设置里，{@code consumeClick()} 永远返回 false，玩家按 V 什么都不发生，
 * 而且日志里一条错都没有。这类缺陷只能上机试，所以两条总线必须分开。</p>
 *
 * <h2>客户端只发意图，不发坐标</h2>
 *
 * <p>四个键里没有一个把位置、朝向、维度塞进包里：{@link VoidPortalActionPayload} 只带一个
 * {@code Action} 枚举，{@link VoidPhaseTogglePayload} 是空 record。落点与相位判定
 * <b>全部由服务端</b>按玩家此刻的真实位置、真实视线、真实世界方块重算。</p>
 *
 * <p>这不是为了省事，而是安全边界：包里只要出现坐标字段，改过的客户端就能把
 * 「我要开一对门」变成「把我送到任意坐标」，而服务端从结构上<b>无法分辨坐标来路</b>。
 * 少一个字段，就少一条滥用路径 —— <b>加字段之前请先想清楚这一点</b>。</p>
 *
 * <h2>为什么 {@code screen != null} 就要直接返回</h2>
 *
 * <p>{@code consumeClick()} 只排空<b>队列</b>，不判断当前有没有界面。若玩家开着背包按了一下
 * V（{@code KeyConflictContext.IN_GAME} 只约束「按键是否激活」，管不到<b>已经排进队列</b>的点击），
 * 那个点击会一直留着，等关掉界面的第一次 tick 被 {@code while} 一次性吐出去 ——
 * 表现是「我关了背包，门自己冒出来了」。所以这里必须有守卫，且返回的是<b>整个方法</b>：
 * 界面开着时四个键一个都不该发。</p>
 *
 * <h2>为什么用 while 而不是 if</h2>
 *
 * <p>{@code consumeClick()} 每次只吐一个排队的点击。一 tick 内排队多个（连按、卡顿时合并输入）时，
 * {@code if} 会丢掉多余的点击，玩家会觉得「按了两下只生效一次」。{@code while} 把它们逐个转成包，
 * 服务端每条都过自己的前置校验，多余的会被自然拒绝（例如没有门时 CLEAR 是空操作）。</p>
 */
@EventBusSubscriber(modid = VoidCore.MODID, value = Dist.CLIENT)
public final class VoidArmorKeys {

    /** 按键分类（lang: {@code key.categories.voidcore}）。 */
    private static final String CATEGORY = "key.categories.voidcore";

    /** 在身前与准星所指处生成一对虚空门（{@code V}）。 */
    public static final KeyMapping PORTAL_CREATE = new KeyMapping(
            "key.voidcore.portal_create",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_V,
            CATEGORY);

    /** 把当前这对门固定到世界，固定后不再到期（{@code B}）。 */
    public static final KeyMapping PORTAL_FIX = new KeyMapping(
            "key.voidcore.portal_fix",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_B,
            CATEGORY);

    /** 拆掉当前这对门（{@code N}）。 */
    public static final KeyMapping PORTAL_CLEAR = new KeyMapping(
            "key.voidcore.portal_clear",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_N,
            CATEGORY);

    /** 翻转相位（穿方块）意图（{@code P}）。 */
    public static final KeyMapping PHASE_TOGGLE = new KeyMapping(
            "key.voidcore.phase_toggle",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_P,
            CATEGORY);

    /**
     * 启动虚空侵蚀脉冲（{@code R}）。
     *
     * <p>默认键选 {@code R}：{@code V}/{@code B}/{@code N} 已被传送门三个动作占用、
     * {@code P} 是相位，而 {@code R} 在原版默认绑定里没有主用途（{@code F3+R} 之类是组合键，
     * 不冲突）。玩家仍可在「控制」里改。</p>
     *
     * <p>与其它四个键一样：<b>只发意图，不发坐标</b>。球心由服务端读玩家真实位置。</p>
     */
    public static final KeyMapping EROSION_PULSE = new KeyMapping(
            "key.voidcore.erosion_pulse",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_R,
            CATEGORY);

    private VoidArmorKeys() {
    }

    /**
     * 把四个按键登记进原版「控制」界面。
     *
     * <p>{@link KeyMapping} 的构造器只是创建了实例；只有经过 {@link RegisterKeyMappingsEvent}
     * 登记，它才会进入 {@code Options.keyMappings}、在设置界面里可选、并随存档保存。
     * 漏掉任何一个，那个键就永远停在默认值且改不了。</p>
     *
     * @param event mod 总线上的按键注册事件
     */
    public static void register(RegisterKeyMappingsEvent event) {
        event.register(PORTAL_CREATE);
        event.register(PORTAL_FIX);
        event.register(PORTAL_CLEAR);
        event.register(PHASE_TOGGLE);
        event.register(EROSION_PULSE);
    }

    /**
     * 每 tick 把排队的按键点击转成上行意图包。
     *
     * <p>挂在 {@link ClientTickEvent.Post}：本 tick 的客户端工作已全部做完，玩家位置与视角
     * 已是定稿值。服务端本来就会重算落点，但选「已定稿」的时点也能避免有人误以为
     * 可以拿本地坐标凑答案。</p>
     */
    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.screen != null) {
            // 没有玩家 = 没进世界；有界面 = 见类注释，四个键一个都不发。
            return;
        }

        while (PORTAL_CREATE.consumeClick()) {
            // 同一个 V 键承载两种意图，按「是否蹲下」区分：
            //   蹲下 → ANCHOR：记录脚下为一个落点（第二个可反复覆盖）
            //   站立 → CREATE：若已有两个落点则用它们架门，否则走准星开门
            //
            // 于是完整操作是「蹲+V 记起点 → 走到目的地蹲+V 记终点 → 按 V 架门」，
            // 不需要第三个按键。记错终点时在想去的正确位置再蹲+V 覆盖即可；
            // 记错起点时按 V 先架一次门（会清空记录）再重记。
            //
            // 用 isShiftKeyDown() 而不是 isCrouching()：后者在飞行、骑乘、
            // 或刚松开蹲键的那一 tick 会短暂为 false，导致玩家按了却被当成站立。
            boolean recording = minecraft.player != null && minecraft.player.isShiftKeyDown();
            PacketDistributor.sendToServer(new VoidPortalActionPayload(
                    recording ? VoidPortalActionPayload.Action.ANCHOR
                              : VoidPortalActionPayload.Action.CREATE));
        }

        while (PORTAL_FIX.consumeClick()) {
            PacketDistributor.sendToServer(
                    new VoidPortalActionPayload(VoidPortalActionPayload.Action.FIX));
        }

        while (PORTAL_CLEAR.consumeClick()) {
            PacketDistributor.sendToServer(
                    new VoidPortalActionPayload(VoidPortalActionPayload.Action.CLEAR));
        }

        while (PHASE_TOGGLE.consumeClick()) {
            // 空包：只能表达「按了一下」，最终状态由服务端能力判定决定。
            PacketDistributor.sendToServer(new VoidPhaseTogglePayload());
        }

        while (EROSION_PULSE.consumeClick()) {
            // 空包：球心与全部前置校验都在服务端，客户端只说「我按了」。
            PacketDistributor.sendToServer(new VoidErosionPayload());
        }
    }
}
