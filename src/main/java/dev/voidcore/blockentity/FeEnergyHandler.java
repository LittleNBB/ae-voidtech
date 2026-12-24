package dev.voidcore.blockentity;

import dev.voidcore.VoidCoreConfig;
import net.neoforged.neoforge.energy.IEnergyStorage;

/**
 * 发电核心的 FE 门面（M2-001-B，FE_OUTPUT_DESIGN §5.1「能量核算规格」）。
 *
 * <p><b>方向是单向的</b>：核心是发电方，只允许被抽取，硬禁输入。</p>
 * <ul>
 *   <li>{@link #receiveEnergy(int, boolean)} 恒返回 0 —— 否则外部可以先灌 FE 再抽出来，
 *       或者把 FE 灌进缓冲绕过 {@code CoreMath}，形成永动机/双重计价。</li>
 *   <li>{@link #canReceive()} 恒 false —— 让 Flux 一类「主动推送方」在 {@code canSendTo}
 *       阶段就跳过我们（见 FE_OUTPUT_DESIGN §1.2）。</li>
 *   <li>{@link #canExtract()} 跟随兼容卡：拔卡立刻停止对外供能，但<b>不动</b>
 *       {@code feStored}（不变式 3）。</li>
 * </ul>
 *
 * <p><b>取整只在这里发生</b>：内部 {@code feStored} 是 {@code double}（{@code fePerAe}
 * 可配成 2.5 这类非整数，用 {@code int} 累加每 tick 丢小数就永远攒不起来），
 * 对外 {@code int} 接口一律向下取整。</p>
 *
 * <p><b>模拟绝不改真实值</b>：{@code simulate = true} 只算不扣，否则 Flux 的两阶段
 * 生命周期（先 SIMULATE 探需求、再 MODULATE 真结算）会双倍扣我们的缓冲。</p>
 */
public final class FeEnergyHandler implements IEnergyStorage {

    /**
     * 浮点回算的容差：{@code fe / fePerAe * fePerAe} 在二进制浮点下可能得到
     * {@code 2.9999999999999996}，直接 {@code Math.floor} 会白扣调用方 1 FE。
     * 加这个 epsilon 再取整，只吸收噪声，不放行真实的非整数余量。
     */
    private static final double ROUND_EPS = 1.0E-9D;

    private final PowerCoreBlockEntity core;

    public FeEnergyHandler(PowerCoreBlockEntity core) {
        this.core = core;
    }

    /**
     * 硬禁能量输入。**永**返回 0，无论 {@code simulate} 与否。
     *
     * <p>不要「好心」实现成真实接收：那会给玩家一条「先用外部电源灌满缓冲、
     * 再抽出来当作本模组发电」的路径，等于凭空造电。</p>
     */
    @Override
    public int receiveEnergy(int maxReceive, boolean simulate) {
        return 0;
    }

    /** 恒 false：核心不接受任何外部 FE（与 {@link #receiveEnergy} 保持一致）。 */
    @Override
    public boolean canReceive() {
        return false;
    }

    /** 插卡才对外供能；拔卡立刻关闭抽取，但保留缓冲（不变式 3，防「插卡攒满→拔卡→再插卡」刷电）。 */
    @Override
    public boolean canExtract() {
        return this.core.hasCompatCard();
    }

    /**
     * 当前可用 FE：只读，向下取整（不足 1 FE 的部分不显示、也不给）。
     *
     * <p>额外夹到 {@code getMaxEnergyStored()}：配置项可在运行期被改小，
     * 此时缓冲里可能残留高于新上限的值；返回 {@code stored > max} 会让部分调用方
     * （按 {@code stored/max} 算填充率的 Flux 一类）算出 >100% 的诡异读数。</p>
     */
    @Override
    public int getEnergyStored() {
        double stored = this.core.getFeStoredExact();
        if (Double.isNaN(stored) || stored <= 0.0D) {
            return 0;
        }
        double ceiling = Math.min((double) Integer.MAX_VALUE, (double) getMaxEnergyStored());
        return (int) Math.floor(Math.min(stored, ceiling));
    }

    /** 缓冲上限（{@code economy.feBufferCapacity}，默认 100000；读服务器线程发布的快照）。 */
    @Override
    public int getMaxEnergyStored() {
        return Math.max(0, VoidCoreConfig.currentParams().feBufferCapacity);
    }

    /**
     * 对外供能（FE_OUTPUT_DESIGN §5.1「取整与提取」）。
     *
     * <p>顺序不可调换：<b>能力门禁 → 请求量门禁 → 按整数存量夹取 → 往返取整 → 才扣</b>。
     * 任何一步提前写 {@code feStored}，都会在 {@code simulate} 分支上漏水。</p>
     *
     * @param maxExtract 调用方最多想要多少（FE，{@code <= 0} 视为无效请求）
     * @param simulate    {@code true} = 只回答「能给多少」，**绝不**修改 {@code feStored}
     * @return 实际给出的 FE（{@code 0 <= 返回值 <= maxExtract}）
     */
    @Override
    public int extractEnergy(int maxExtract, boolean simulate) {
        // 1. 无卡不输出 FE（AE 与 FE 是互斥出口，见 BE 的 tick）。
        if (!canExtract()) {
            return 0;
        }
        if (maxExtract <= 0) {
            return 0;
        }

        double stored = this.core.getFeStoredExact();
        if (Double.isNaN(stored) || stored <= 0.0D) {
            return 0;
        }

        // 2. 只给整数：不足 1 FE 的残渣留在池里，等下次凑整（不变式 2）。
        int available = (int) Math.floor(Math.min(stored, (double) Integer.MAX_VALUE));
        int toGive = Math.min(maxExtract, available);
        if (toGive <= 0) {
            return 0;
        }

        // 3. AD-4c 往返夹取：宁可少给，绝不白送。
        toGive = roundTripClamp(toGive);
        if (toGive <= 0) {
            return 0;
        }
        // 4. 兜底：往返可能放过 1 个单位，这里再夹一次真实存量。
        toGive = Math.min(toGive, available);

        // 5. simulate 分支必须在扣账之前返回 —— 这是「模拟不扣」的唯一保证点。
        if (!simulate) {
            this.core.setFeStoredExact(Math.max(0.0D, stored - toGive));
        }
        return toGive;
    }

    /**
     * 把 FE 量夹取到调用方实际能收到的最小整数单位。
     *
     * <p>参考 Mekanism 的 {@code convertToAndBack} 思路（FE_OUTPUT_DESIGN §5.1），
     * 但**不引入 Mekanism 依赖**：本模组只借它的换算纪律，不借它的类。核心原则：
     * 先 FE→AE、再 AE→FE 走一遍，向下取整，永远不给出比实际可表示量更多的 FE。</p>
     *
     * <p>{@code fePerAe = 2.0}（默认）时该函数等价恒等；只有配置成 2.5 之类非整数比时
     * 才真正削掉零头。必须保留，因为配置可改（{@code economy.fePerAe} ∈ [0.01, 100]）。</p>
     */
    private static int roundTripClamp(int fe) {
        double fePerAe = VoidCoreConfig.currentParams().fePerAe;
        if (fePerAe <= 0.0D) {
            return 0;
        }
        double ae = fe / fePerAe;          // FE → AE
        double backToFe = ae * fePerAe;    // AE → FE（往返）
        double floored = Math.floor(backToFe + ROUND_EPS);
        if (floored <= 0.0D) {
            return 0;
        }
        // 往返只会因浮点噪声动 ±1，这里双向夹死，保证 0 <= 返回值 <= fe。
        return (int) Math.min(floored, (double) fe);
    }
}
