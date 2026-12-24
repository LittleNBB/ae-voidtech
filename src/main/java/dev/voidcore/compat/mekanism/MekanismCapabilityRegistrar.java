package dev.voidcore.compat.mekanism;

import dev.voidcore.blockentity.PowerCoreBlockEntity;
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
 * <p><b>能力处理器懒创建、缓存即权威引用</b>：{@link MekanismChemicalHandler} 是每个核心一份的
 * 有状态槽，而 capability provider 只拿到 {@code be}。首次通过门禁查询时创建处理器并缓存在
 * BE 上；{@link PowerCoreBlockEntity#getChemicalPort()} 直接从该权威引用派生
 * {@link dev.voidcore.blockentity.ChemicalInputPort} 视图，不再另存一份端口，
 * 因此主代码的 tick 结算只认中立端口，永远不碰 Mekanism，也不会因清空端口后旧缓存回写而复活。</p>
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
                    if (!be.matterChemicalInputOpen()) {
                        return null;
                    }
                    // 处理器缓存是唯一权威引用；中立端口视图由 BE 从它派生（零 Mekanism import）。
                    return handlerOf(be);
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
