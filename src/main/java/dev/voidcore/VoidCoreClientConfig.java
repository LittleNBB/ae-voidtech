package dev.voidcore;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * 客户端视觉偏好（CLIENT）：保存到 {@code config/voidcore-client.toml}，每位玩家独立。
 *
 * <p>本 Spec 只放「只影响本机画面」的开关；结构形成状态、供料与能源结算仍由服务端权威数据决定。
 * 当前唯一键是 {@code visual.voidApertureAnimation}：默认 {@code true}，
 * 由 {@code VoidApertureRenderer} 在每个渲染帧读取，因此保存后从后续帧生效。</p>
 *
 * <p>Client-only visual preferences, saved to {@code config/voidcore-client.toml} per player.
 * The only key today is {@code visual.voidApertureAnimation}. The aperture renderer reads it
 * every frame, so a saved change applies from the next rendered frame.</p>
 */
public final class VoidCoreClientConfig {

    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    public static final ModConfigSpec.BooleanValue VOID_APERTURE_ANIMATION;

    public static final ModConfigSpec SPEC;

    static {
        BUILDER.comment(
                "Client-only visual preferences; saved to config/voidcore-client.toml.",
                "仅客户端视觉偏好，保存至 config/voidcore-client.toml。")
                .push("visual");
        BUILDER.comment(
                "多方块孔径动画：控制球体孔径的展开、持续漂移、边缘脉冲与内落束。",
                "关闭后，已形成的孔径显示完全展开的静态壳体与边缘，几何和透明度固定，内落束关闭。",
                "仅影响本机画面；保存后从后续渲染帧生效，再次开启按服务端实际形成时间恢复阶段。",
                "Multiblock aperture animation: drives the sphere aperture's opening, drift, rim pulses",
                "and infall beam. When disabled, a formed aperture stays fully opened with a static",
                "shell and rim (fixed geometry and opacity) and no infall beam. Client-side only;",
                "a saved change applies from the next rendered frame. Re-enabling resumes the stage",
                "derived from the server-synced formation time.");
        VOID_APERTURE_ANIMATION = BUILDER.define("voidApertureAnimation", true);
        BUILDER.pop();
        SPEC = BUILDER.build();
    }

    private VoidCoreClientConfig() {
    }

    /** {@code visual.voidApertureAnimation}：是否播放多方块孔径动画（本地偏好，默认 true）。 */
    public static boolean voidApertureAnimation() {
        return VOID_APERTURE_ANIMATION.get();
    }
}
