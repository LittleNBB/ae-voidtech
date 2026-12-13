package dev.voidcore.logic;

/** 虚空结晶返还与编织进度的整数记账。余数以百分之一颗结晶为单位跨批次累计。 */
public final class CrystalReturn {

    /** 实际联系度首次达到 25% 时永久解锁。 */
    public static final double UNLOCK_CONTACT = 0.25D;

    /** 未形成<b>物质转换环</b>时的返还率（百分比整数）。 */
    public static final int PERCENT_NORMAL = 1;

    /** 物质转换环成型后的返还率。 */
    public static final int PERCENT_MATTER_RING = 10;

    /** 余数的分母：余数以「百分之一颗结晶」计，取值 {@code [0, HUNDREDTHS - 1]}。 */
    public static final int HUNDREDTHS = 100;

    private CrystalReturn() {
    }

    /**
     * 一次结算的结果。
     *
     * @param crystals         本次可以发出的整颗结晶数（可能为 0）
     * @param residueHundredths 结算后剩余的「百分之一颗」数量，恒在 {@code [0, 99]}
     */
    public record Payout(long crystals, int residueHundredths) {

        /** 本次是否真的发出了结晶（调用方据此决定要不要写盘 / 播放动画）。 */
        public boolean paid() {
            return this.crystals > 0L;
        }
    }

    /** 用未舍入的实际联系度判定里程碑，核心会保存达成状态。 */
    public static boolean unlockedAt(double actualContact) {
        return actualContact >= UNLOCK_CONTACT;
    }

    /** 解锁前返还率为 0，解锁后由物质转换环的成型状态决定。 */
    public static int returnPercent(boolean unlocked, boolean matterRingFormed) {
        if (!unlocked) {
            return 0;
        }
        return matterRingFormed ? PERCENT_MATTER_RING : PERCENT_NORMAL;
    }

    /**
     * 一次结算：把「消耗量 × 返还率」折算成整颗结晶 + 新的余数。
     *
     * <p>余数以「百分之一颗」为单位跨批次保留，所以 1% 下消耗 1 个做 99 次一颗都不发，
     * 第 100 次恰好发一颗 —— 既不会因取整丢料，也不会重复发。
     * 返还率在 1% / 10% 之间切换时余数原样带走（它和返还率存在同一份状态里）。</p>
     *
     * @param consumedUnits     本批消耗的结晶数（{@code <0} 视为 0：坏存档不该变成倒扣）
     * @param returnPercent     返还率整数（{@code <=0} 视为 0）
     * @param residueHundredths 上一批留下的余数，{@code [0,99]}（读档时先过
     *                          {@link #sanitizeResidue(int)}）
     */
    public static Payout settle(long consumedUnits, int returnPercent, int residueHundredths) {
        // 入参余数先夹：读档路径可能给 500 或负数，而下面的进位算术假定它在 [0,99]。
        // 「空结算」分支也夹，是为了让「余数恒在 [0,99]」这条不变式没有例外。
        long residue = sanitizeResidue(residueHundredths);
        if (consumedUnits <= 0L || returnPercent <= 0) {
            // 无事发生：余数原样带回去，否则一次空结算就会把零头吞掉。
            return new Payout(0L, (int) residue);
        }
        // 溢出保护：消耗量 × 返还率超出 long 时按上界饱和。回绕得到的是负数，
        // 表现是「返还把结晶倒扣了」——比少发严重得多。
        long total;
        if (consumedUnits > (Long.MAX_VALUE - residue) / returnPercent) {
            total = Long.MAX_VALUE;
        } else {
            total = consumedUnits * returnPercent + residue;
        }
        return new Payout(total / HUNDREDTHS, (int) (total % HUNDREDTHS));
    }

    /**
     * 把任意余数夹到 {@code [0,99]}。
     *
     * <p>坏存档 / 手改 NBT 可能给出 500 甚至负数。夹取放在读档路径上，
     * 让结算里的算术可以假定入参合法。</p>
     */
    public static int sanitizeResidue(int residue) {
        if (residue <= 0) {
            return 0;
        }
        return Math.min(residue, HUNDREDTHS - 1);
    }

    /**
     * 虚境编织环的加成比例：{@code fullBonus × clamp(invested / target, 0, 1)}。
     *
     * <p>线性、封顶，没有曲线也没有门槛 —— 投入多少给多少，投满给满额，多投不再涨。
     * 之所以不在这里夹 {@code fullBonus} 的上界：那属于因子层（{@code FactorDef}）的
     * 职责，两处各夹一遍迟早分叉。</p>
     *
     * @return 加成量（正数）；目标无效、全额加成非正、或任一入参非有限时返回 0
     */
    public static double weavingBonusRatio(int invested, int target, double fullBonus) {
        if (target <= 0 || !Double.isFinite(fullBonus) || fullBonus <= 0.0D) {
            return 0.0D;
        }
        double progress = (double) invested / (double) target;
        double clamped = Math.max(0.0D, Math.min(1.0D, progress));
        return fullBonus * clamped;
    }

    /**
     * 距离满进度还差多少投入。
     *
     * <p>{@code target<=0} 表示「没有编织环目标」，返回 0 而不是负数，
     * 免得界面上出现「还差 -1000」。</p>
     */
    public static int remainingToInvest(int invested, int target) {
        if (target <= 0) {
            return 0;
        }
        int safeInvested = Math.max(0, invested);
        return Math.max(0, target - safeInvested);
    }

    /**
     * 是否已投入满进度 —— <b>「满进度」唯一的推导口径</b>。
     *
     * <p>{@code target<=0} 永远不算满：没有目标时「已满」会让界面显示一个
     * 从未被投入过的 100%。</p>
     */
    public static boolean isWeavingComplete(int invested, int target) {
        return target > 0 && invested >= target;
    }

    /** 待入库数量的清洗：负数归 0（坏存档不该让待领数变成「倒欠玩家」）。 */
    public static long sanitizePending(long pending) {
        return Math.max(0L, pending);
    }

    /**
     * 按 ME 实际接受量扣减待入库数量。
     *
     * <p>扣减以<b>接受量</b>为准而不是「以为会接受多少」：AE2 的 insert 只吃一部分是常态
     * （网络满了、格子塞了）。用 clamp 而不是直接相减，保证坏入参也不会让待领数反弹成负数。</p>
     *
     * @param pending  当前待入库数量
     * @param accepted ME 实际接受的数量（负值 / 超过待入库量都按边界处理）
     */
    public static long settleInsert(long pending, long accepted) {
        if (pending <= 0L) {
            return 0L;
        }
        long taken = Math.max(0L, Math.min(accepted, pending));
        return pending - taken;
    }

    /**
     * 一次领取多少（最多一个物品栈）。
     *
     * <p>全程在 long 上算再收窄到 int：待入库量可能是几十亿，先转 int 会变成负数，
     * 表现是「点领取拿到 0 个 而不是一栈」。</p>
     */
    public static int claimAmount(long pending, int maxStackSize) {
        long wanted = Math.max(0L, pending);
        long perStack = Math.max(0, maxStackSize);
        return (int) Math.min(wanted, perStack);
    }

    // =====================================================================================
    // 64 位 → 两个 int 槽（数据槽只认 int，待入库量是 long）
    // =====================================================================================

    /** 64 位值的高 32 位。 */
    public static int highOf(long value) {
        return (int) (value >>> 32);
    }

    /** 64 位值的低 32 位（原样截断，负值在往返时靠 {@link #join} 还原）。 */
    public static int lowOf(long value) {
        return (int) value;
    }

    /**
     * 两个 int 拼回 64 位。
     *
     * <p>低半部先 {@code & 0xFFFFFFFFL} 再按位或：低 32 位为负时（低半部最高位是 1），
     * 直接 {@code |} 会把符号位扩散到高半部，值变成完全不同的东西。</p>
     */
    public static long join(int high, int low) {
        return ((long) high << 32) | (low & 0xFFFFFFFFL);
    }
}
