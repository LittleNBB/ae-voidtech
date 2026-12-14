package dev.voidcore.blockentity;

import net.minecraft.resources.ResourceLocation;

/**
 * 化学品输入槽的**中立端口**（M2-001-C2，SIDE_CONFIG_DESIGN §2.4 第 3 层解锁）。
 *
 * <p><b>为什么需要这层接口</b>：化学品的 capability 由 Mekanism 提供，属<b>软依赖</b>
 * （AD-7：没装 Mekanism 时化学品这个概念本身不存在）。主代码绝不能出现
 * {@code import mekanism.*}，否则没装 Mekanism 的环境里类加载就会失败。
 * 所以主代码只认这个接口，真正的实现（实现 Mekanism {@code IChemicalHandler} 的那个类）
 * 关在 {@code dev.voidcore.compat.mekanism} 包里，且只在
 * {@code ModList.get().isLoaded("mekanism")} 为真时才被实例化。</p>
 *
 * <p>语义与 {@link FluidInputHandler} 一致：<b>只进不出</b>，容量 = 当前吞吐上限换算成
 * 化学品单位，每 tick 只吞「整物品当量」的部分，余量留到下一 tick 凑整。</p>
 *
 * <p>单位约定：Mekanism 的化学品量是 {@code long}，{@value #UNITS_PER_ITEM} 单位 = 1 个物品的
 * 喂食当量（与流体的 100 mB、物品的 1 个严格等价，三者共用同一份吞吐额度）。</p>
 */
public interface ChemicalInputPort {

    /** 1 个物品当量折算的化学品单位数（与 {@code MB_PER_ITEM = 100} mB 对等）。 */
    long UNITS_PER_ITEM = 100L;

    /** 当前存量（化学品单位）；空槽返回 0。 */
    long amountUnits();

    /** 槽容量（化学品单位）= 吞吐上限（个/tick）× {@value #UNITS_PER_ITEM}。 */
    long capacityUnits();

    /** 当前化学品的 registry ID；空槽或无法解析时返回 null。 */
    ResourceLocation chemicalId();

    /** 当前化学品是否放射性；空槽返回 false。 */
    boolean radioactive();

    /**
     * **内部专用**消化入口：扣掉 {@code units} 并返回真正扣掉的量。
     *
     * <p>刻意不放进入口接口的「对外」语义里：外部只能 {@code insertChemical}，
     * 抽回（{@code extractChemical}）恒返回空，否则配合「喂养涨联系度」就是无限刷。</p>
     *
     * @param units 想扣掉的化学品单位（调用方已按吞吐额度夹取）
     * @return 实际扣掉的单位数（{@code 0 <= 返回值 <= units}）
     */
    long consumeInternal(long units);
}
