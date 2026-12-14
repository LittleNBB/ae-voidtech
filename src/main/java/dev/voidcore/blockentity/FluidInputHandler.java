package dev.voidcore.blockentity;

import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

/**
 * 发电核心的**流体输入槽**（M2-001-C2，SIDE_CONFIG_DESIGN §2.4 第 2 层解锁）。
 *
 * <p>与物品输入槽（{@code ItemStackHandler}）同构，只做「漏斗口」：容量 = 当前吞吐上限换算成
 * mB，管道灌满即停；核心每 tick 吞掉整数当量，余量（&lt; {@value PowerCoreBlockEntity#MB_PER_ITEM} mB）
 * 留在槽里等下一 tick 凑整。核心内部仍然**不存物质**（AD-3），这里的残留最多一 tick。</p>
 *
 * <p><b>只进不出</b>（与 {@code inputView} 的 {@code extractItem} 恒空同一纪律）：
 * 两个 {@code drain} 重载恒返回 {@link FluidStack#EMPTY}。否则任何接着 INPUT 面的流体管道
 * 都能把刚灌进去的燃料抽回来 —— 配合「喂养涨联系度」就是无限刷联系度。</p>
 *
 * <p><b>换算比例</b>：{@code PowerCoreBlockEntity.MB_PER_ITEM} = 100，即 100 mB = 1 个物品的
 * 喂食当量。于是「吞吐 1 个/tick」=「100 mB/tick」，容量与吞噬上限天然同一个数
 * （§2.5 的模型直接复用）。真实消化由 {@code PowerCoreBlockEntity#consumeFromFluid(int)} 调
 * {@link #consumeInternal(int)} 完成，不走本类的 {@code drain}。</p>
 *
 * <p><b>为什么 {@code FluidAction} 不加 import</b>：1.21.1 的 NeoForge 把它声明成
 * {@code IFluidHandler} 的**嵌套枚举**（{@code IFluidHandler.FluidAction}），不是独立顶层类。
 * 本类已 implements 该接口，所以可以直接写 {@code FluidAction}，无需 import
 * （写成 {@code import net.neoforged.neoforge.fluids.FluidAction} 会编译失败）。</p>
 *
 * <p><b>不落盘</b>：槽内容量最多 {@code floor(吞吐) × }{@value PowerCoreBlockEntity#MB_PER_ITEM} mB
 * （带宽满级 4 → 400 mB），与「投入即献祭」的语义一致。这样也就不必碰 {@code FluidStack} 的 NBT
 * 编解码 API（1.20.5+ 版本间差异大），代价是区块卸载/破坏瞬间槽里的那点流体蒸发。</p>
 *
 * <p><b>⚠️ 订正（M2-003）：槽内容<b>不是</b>「最多存活一 tick」</b>。旧的注释这么写，是因为
 * 假设流体每 tick 都能领到额度；但 {@code tickServer} 的阶梯是
 * <b>物品 → 流体 → 化学品 → AE</b>（{@code PowerCoreBlockEntity.java:278-286}），
 * 物品通道吃满吞吐后，流体拿到的 {@code afterItems} 恒为 0
 * （{@code afterItems = max(0, throughput - fromInput)}）。所以只要输入槽持续满料，
 * 流体槽就会<b>无限期滞留</b>，而不是一 tick。</p>
 *
 * <p>这<b>不改变</b>「不落盘」的结论：判断的支柱是<b>存量上限</b>（最多 400 mB = 4 个物品当量），
 * 与时长无关。为这点量引入会随版本漂移的 codec 仍然不划算。但保留错误前提会误导后来者，
 * 所以在此订正。玩家可观察到的后果：把流体灌进 INPUT 面、同时往物品槽塞满料，
 * 流体就一直躺着不动 —— 这是设计内的优先级行为，不是 bug。</p>
 */
public final class FluidInputHandler implements IFluidHandler {

    /** 唯一一个槽（对应 {@code ItemStackHandler(1)} 的 0 号槽）。 */
    private static final int TANK = 0;

    private final PowerCoreBlockEntity core;

    /** 当前内容；空槽用 {@link FluidStack#EMPTY}（不可变，绝不原地改）。 */
    private FluidStack tank = FluidStack.EMPTY;

    public FluidInputHandler(PowerCoreBlockEntity core) {
        this.core = core;
    }

    /** 槽容量（mB）= 吞吐上限（个/tick）× {@code MB_PER_ITEM}。 */
    public int capacityMb() {
        return this.core.fluidCapacityMb();
    }

    /** 当前存量（mB）；空槽返回 0。 */
    public int amountMb() {
        return this.tank.isEmpty() ? 0 : this.tank.getAmount();
    }

    @Override
    public int getTanks() {
        return 1;
    }

    /** 当前内容。返回的 {@link FluidStack} 从不原地修改，所以可以直接交出去。 */
    @Override
    public FluidStack getFluidInTank(int tank) {
        return tank == TANK ? this.tank : FluidStack.EMPTY;
    }

    @Override
    public int getTankCapacity(int tank) {
        return tank == TANK ? capacityMb() : 0;
    }

    /** 接受通过当前物态门槛与白名单的流体；槽里已有别的流体则拒收。 */
    @Override
    public boolean isFluidValid(int tank, FluidStack stack) {
        if (tank != TANK || stack == null || stack.isEmpty()) {
            return false;
        }
        net.minecraft.resources.ResourceLocation fluidId = net.minecraft.core.registries.BuiltInRegistries.FLUID
                .getKey(stack.getFluid());
        if (!this.core.matterFluidStackAllowed(fluidId)) {
            return false;
        }
        return this.tank.isEmpty() || this.tank.getFluid() == stack.getFluid();
    }

    /**
     * 接收推送（管道/漏斗）：只装得下 {@code capacity - stored} 那么多。
     *
     * <p>{@code simulate} 分支只算不写 —— 管道普遍先 SIMULATE 探容量再 MODULATE 真灌，
     * 模拟阶段改真实值会双倍灌入。</p>
     */
    @Override
    public int fill(FluidStack resource, FluidAction action) {
        if (resource == null || resource.isEmpty() || !isFluidValid(TANK, resource)) {
            return 0;
        }
        int stored = amountMb();
        int free = capacityMb() - stored;
        if (free <= 0) {
            return 0;
        }
        int accepted = Math.min(free, resource.getAmount());
        if (accepted <= 0) {
            return 0;
        }
        if (action.execute()) {
            this.tank = new FluidStack(resource.getFluid(), stored + accepted);
            this.core.setChanged();
        }
        return accepted;
    }

    /**
     * 恒空：外部抽不出任何流体（只进不出）。
     *
     * @param resource 对方想抽什么（忽略）
     * @param action   模拟/执行（都返回空）
     */
    @Override
    public FluidStack drain(FluidStack resource, FluidAction action) {
        return FluidStack.EMPTY;
    }

    /** 恒空：外部抽不出任何流体（只进不出）。 */
    @Override
    public FluidStack drain(int maxDrain, FluidAction action) {
        return FluidStack.EMPTY;
    }

    /**
     * 内部专用消化入口：扣掉 {@code mb} 毫桶并返回真正扣掉的量。
     *
     * <p>刻意不是 {@code IFluidHandler} 的方法：对外接口一律只进不出（{@link #drain} 恒空），
     * 只有核心自己的 tick 结算能调用它（{@code PowerCoreBlockEntity#consumeFromFluid}）。</p>
     *
     * @param mb 想扣掉的毫桶数（调用方已按吞吐额度夹取）
     * @return 实际扣掉的毫桶数（{@code 0 <= 返回值 <= mb}）
     */
    int consumeInternal(int mb) {
        if (this.tank.isEmpty() || !this.core.matterFluidStackAllowed(
                net.minecraft.core.registries.BuiltInRegistries.FLUID.getKey(this.tank.getFluid()))) {
            return 0;
        }
        int stored = amountMb();
        if (mb <= 0 || stored <= 0) {
            return 0;
        }
        int taken = Math.min(mb, stored);
        int left = stored - taken;
        this.tank = left <= 0 ? FluidStack.EMPTY : new FluidStack(this.tank.getFluid(), left);
        return taken;
    }
}
