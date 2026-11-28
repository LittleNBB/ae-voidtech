package dev.voidcore.compat.mekanism;

import dev.voidcore.blockentity.PowerCoreBlockEntity;
import dev.voidcore.logic.UpgradeTree;
import mekanism.common.capabilities.Capabilities;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;

/**
 * 化学品能力的**注册器**（M2-001-C2 / SIDE_CONFIG_DESIGN §2.4 第 3 层）。
 *
 * <p>本类是「Mekanism 类真正被引用」的第一层，只能从
 * {@link MekanismCompat#registerChemical} 的<b>方法体内</b>进入（那里已先确认 Mekanism 已加载）。
 * 分包出去而不是塞进 {@link MekanismCompat} 的原因：门面的公开签名必须零 Mekanism 类型，
 * 而注册 lambda 必然要写 {@code Capabilities.CHEMICAL}（Mekanism 的类型），
 * 两者放在同一个类里就无法避免「类加载即解析」。</p>
 *
 * <p><b>先绑定端口、再注册能力</b>：{@link MekanismChemicalHandler} 是每个核心一份的有状态槽，
 * 而 capability provider 只拿到 {@code be}。所以 provider 在返回 handler 时顺手调
 * {@link PowerCoreBlockEntity#setChemicalPort}，把「中立端口」挂到 BE 上，
 * 这样主代码的 tick 结算（{@code consumeFromChemical}）只需要认
 * {@link dev.voidcore.blockentity.ChemicalInputPort}，永远不碰 Mekanism。</p>
 */
final class MekanismCapabilityRegistrar {

    private MekanismCapabilityRegistrar() {
    }

    static void register(RegisterCapabilitiesEvent event, BlockEntityType<PowerCoreBlockEntity> type) {
        // 化学品：INPUT 面 + chemical_input 已解锁 → 暴露 IChemicalHandler。
        // 与物品/流体同一套门禁（§2.1 / §2.4）：side == null 不暴露、非 INPUT 面不暴露、未解锁不暴露。
        //
        // handler 实例缓存在 BE 上（getChemicalHandler），因为一个核心只有一个化学品槽：
        // 每次 provider 调用都 new 一个的话，灌进去的化学品会随 provider 重查而丢失。
        event.registerBlockEntity(
                Capabilities.CHEMICAL.block(),
                type,
                (be, side) -> {
                    // M2-005：输入面固定为顶面（用户裁决取代 AD-5 的按面配置）。
                    if (!PowerCoreBlockEntity.isInputFace(side)) {
                        return null;
                    }
                    if (!be.isUnlocked(UpgradeTree.CHEMICAL_INPUT)) {
                        return null;
                    }
                    MekanismChemicalHandler handler = handlerOf(be);
                    // 把中立端口挂回 BE：主代码的 tick 结算只认这个接口（零 Mekanism import）。
                    be.setChemicalPort(handler);
                    return handler;
                });
    }

    /**
     * 取（首次为建）该核心的化学品槽实例。
     *
     * <p>BE 那边只有一个 {@code Object} 缓存（主代码不能出现 Mekanism 类型），
     * 强转与构造都发生在本类 —— 也就是只在装了 Mekanism 时才会被加载的类。</p>
     */
    private static MekanismChemicalHandler handlerOf(PowerCoreBlockEntity be) {
        Object cached = be.getChemicalHandler();
        if (cached instanceof MekanismChemicalHandler existing) {
            return existing;
        }
        MekanismChemicalHandler created = new MekanismChemicalHandler(be);
        be.setChemicalHandler(created);
        return created;
    }
}
