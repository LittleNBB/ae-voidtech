package dev.voidcore.client;

import dev.voidcore.VoidCore;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;

/**
 * 虚空护甲按键的<b>注册点</b>（mod 事件总线）。
 *
 * <h2>为什么单独一个类</h2>
 *
 * <p>{@link RegisterKeyMappingsEvent} 实现了 {@code IModBusEvent}，只能在 mod 总线收到；
 * 而 {@link VoidArmorKeys} 上的 tick 处理必须在游戏总线。一个类只能标一个
 * {@code @EventBusSubscriber}，硬要合在一起就得有一个方法永远收不到事件 —— 那比多一个类更糟：
 * 它<b>编译通过、运行不报错、按键却不出现在设置里</b>，是最难查的一类「静默失效」。</p>
 *
 * <p>拆开之后职责也清楚了：本类只做注册，不放任何状态、不读玩家、不发包。</p>
 *
 * <p>为什么不用 {@code ClientSetup} 注册（同时也就少一个类）：
 * 不往已有文件里塞新逻辑就不必重新审阅那个文件，也避免两个阶段的改动在同一文件里互相冲突。
 * 两个类都用 {@code @EventBusSubscriber} 自动发现，不需要任何显式注册代码。</p>
 *
 * <p>本类是全项目<b>唯一</b>的按键登记点。若将来确实需要再加一条登记路径，务必先确认它
 * 不会与这里重复 register 同一批 {@link VoidArmorKeys} 实例 —— 同一个 {@code KeyMapping}
 * 被登记两次会让它在「控制」界面里出现两行，而且两行的键值不同步（改一个、另一个仍是旧键），
 * 表现为「同一功能两个键位、只有一个能用」。</p>
 */
@EventBusSubscriber(modid = VoidCore.MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class VoidArmorKeyRegistration {

    private VoidArmorKeyRegistration() {
    }

    /**
     * 把四个按键登记进原版「控制」界面。
     *
     * <p>必须逐个 {@code register}：{@code KeyMapping} 的构造器只是把自己放进静态表，
     * 只有经过本事件登记，它才会进入 {@code Options.keyMappings} 并在设置界面里可选、
     * 被存档保存。漏掉哪一个，那个键就永远停在默认值且改不了。</p>
     *
     * @param event 按键注册事件
     */
    @SubscribeEvent
    public static void onRegisterKeys(RegisterKeyMappingsEvent event) {
        // 转发到 VoidArmorKeys.register：注册实现只留一份，且它内部有一次性闸门。
        // 若将来有人再加一条注册路径（例如又往 ClientSetup 里塞一次转发），
        // 重复项会被闸门挡掉，按键不会在「控制」界面里出现两次。
        VoidArmorKeys.register(event);
    }
}
