package dev.voidcore.logic;

/**
 * 插卡（FE 模式）时「能量往哪里去」的纯核算内核 —— <b>纯 JDK，零 MC / AE 依赖</b>。
 *
 * <h2>它解决的问题</h2>
 * <p>插卡后能量有两个去处：<b>直接进 ME 网络</b>（Applied Flux 的 FE 存储元件），
 * 与<b>进本地 FE 缓冲</b>（供四面抽取）。两者共用同一份能量，所以顺序与取整必须只有一处定义。</p>
 *
 * <h2>顺序（每个服务端 tick，插卡时）</h2>
 * <ol>
 *   <li><b>先算要约量</b>：{@link #offered(double, double)} = {@code floor(既有精确缓冲 + 本 tick 新发)}。
 *       既有缓冲无条件计入，所以零发电的 tick 也会把上一轮攒下的 FE 推出去。</li>
 *   <li><b>真送</b>：调用方拿这个量去 {@code MEStorage.insert(..., MODULATE, ...)}，
 *       得到<b>实际接受量</b> {@code accepted}。</li>
 *   <li><b>再结账</b>：{@link #settle(double, double, long, int)} 先从既有精确存量里扣
 *       （{@code drainedFromBuffer}，可以是小数），剩余接受量再扣新发电；
 *       新发电剩下的部分才允许落进本地缓冲，放不下的计浪费。</li>
 * </ol>
 *
 * <h2>三条必须守住的性质</h2>
 * <ul>
 *   <li><b>小数不被取整吞掉</b>：缓冲是 {@code double}（{@code fePerAe} 可配 2.5），
 *       要约只取整数部分，小数残渣留在缓冲里等下次凑整 —— 与 {@code FeEnergyHandler} 的对外口径一致。</li>
 *   <li><b>本地容量可以比存量小</b>：配置被改小后缓冲里可能残留高于新上限的值。
 *       这种「遗留超额」<b>不被夹掉</b>，此时本地空余按 0 算，但既有存量仍可被 ME 抽走、
 *       也可被邻居抽走。</li>
 *   <li><b>本地容量为 0 时仍能直存</b>：{@code capacity == 0} 意味着「不要本地缓冲」，
 *       而不是「不要输出」。ME 接受的部分照常出去，只有 ME 也吃不下的才计浪费。</li>
 * </ul>
 *
 * <h2>浪费（{@code waste}）的口径</h2>
 * <p>只有<b>真正无处可去</b>的新发电量计入浪费：ME 拒绝 + 本地缓冲也放不下。
 * 缓冲里的存量被推出去不算浪费（它是转移，不是损耗），小数残渣也不算（它还在账上）。</p>
 */
public final class FeRouting {

    private FeRouting() {
    }

    /**
     * 一次结账的结果。
     *
     * @param offered           本 tick 向 ME 要约的整数 FE
     * @param drainedFromBuffer 其中由<b>既有缓冲</b>承担的量（精确值，可含小数）
     * @param bufferedAfter     结账后缓冲里的精确值（可能仍高于容量，见「遗留超额」）
     * @param storedLocally     本 tick 新发电量中真正落进本地缓冲的部分
     * @param wasted            本 tick 新发电量中既没进 ME 也没进本地缓冲的部分（计浪费）
     */
    public record Result(long offered, double drainedFromBuffer, double bufferedAfter,
                         double storedLocally, double wasted) {
    }

    /**
     * 本 tick 应向 ME 要约多少整数 FE。
     *
     * <p><b>先加后取整</b>：两个来源合并成一个量再向下取整，所以 {@code 12.7 + 0.9} 要约 13 ——
     * 存量的小数部分可以补足新发电的零头，两者本来就是同一份能量的账。
     * 既有缓冲无条件计入，这是「零发电也要把存量推出去」的唯一实现点。</p>
     *
     * @param buffered 结账前的缓冲精确值（可为 0；高于容量也算正常遗留）
     * @param gained   本 tick 新发电换算出的 FE（{@code ae * fePerAe}，可为 0）
     */
    public static long offered(double buffered, double gained) {
        double sum = sanitize(buffered) + sanitize(gained);
        // 有限数保护：坏存档带来的巨值只夹到 long 可表示范围，不让它绕成负数。
        return (long) Math.floor(Math.min(sum, (double) Long.MAX_VALUE));
    }

    /**
     * 按 ME 的实际接受量结账（见类注释的「顺序」）。
     *
     * @param buffered 结账前的缓冲精确值
     * @param gained   本 tick 新发电换算出的 FE
     * @param accepted ME 真正接受的数量（{@code MEStorage.insert} 的返回值；超出要约量的部分被忽略）
     * @param capacity 本地缓冲上限（{@code economy.feBufferCapacity}，可为 0）
     */
    public static Result settle(double buffered, double gained, long accepted, int capacity) {
        double before = sanitize(buffered);
        double gain = sanitize(gained);
        long offered = offered(before, gain);
        // 1. 防御：外部实现返回超过要约量的值（或负数）时只认要约量。
        long took = Math.max(0L, Math.min(accepted, offered));

        // 2. 先记在既有存量头上：存量优先出门，按精确值扣除（小数残渣留在账上）。
        double drained = Math.min((double) took, before);
        double afterDrain = before - drained;
        // 剩余接受量归新发电，最多只能是新发电的全部（要约量已保证不会超出）。
        double takenFromGain = Math.min(Math.max(0.0D, (double) took - drained), gain);

        // 3. 新发电里 ME 没要的部分，才允许落进本地缓冲。
        double leftover = Math.max(0.0D, gain - takenFromGain);
        // 遗留超额（afterDrain > capacity）时空余按 0 算：不夹掉存量，但也不再往里塞。
        double free = Math.max(0.0D, (double) Math.max(0, capacity) - afterDrain);
        double storedLocally = Math.min(leftover, free);
        double wasted = leftover - storedLocally;

        return new Result(offered, drained, afterDrain + storedLocally, storedLocally, wasted);
    }

    /** 把外部传入的 double 清洗成「有限且非负」（NaN / 负数一律 0，+∞ 夹到最大值）。 */
    private static double sanitize(double value) {
        if (Double.isNaN(value) || value <= 0.0D) {
            return 0.0D;
        }
        return Math.min(value, (double) Long.MAX_VALUE);
    }
}
