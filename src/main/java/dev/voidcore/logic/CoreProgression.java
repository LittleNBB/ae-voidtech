package dev.voidcore.logic;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 一个核心的「结晶账本」快照：解锁位 + 余数 + 待入库量 + 已投入编织量 ——
 * <b>纯 JDK，零 Minecraft 依赖</b>。
 *
 * <h2>为什么中间隔一层 {@code Map<String, Long>}</h2>
 * <p>这四件事的真实读写都在方块实体里（NBT 的 {@code progression} 复合键、掉落表的
 * {@code copy_custom_data} 路径、读档时的老档引导）。若把算术也写进 BE，那部分就只能
 * 开游戏才能验证。于是拆成两半：BE 只做「tag ↔ map」的搬运，<b>算术全在这里</b>，
 * 于是一份 {@code src/test} 里的纯 JUnit 就能把「1% 下消耗 1 个做 100 次才发一颗」
 * 这类账目穷举一遍。</p>
 *
 * <h2>为什么待入库量用饱和加法而不是抛异常</h2>
 * <p>待入库量会随长年累月的挂机一直增长，理论上能逼近 {@code Long.MAX_VALUE}；
 * 而它同时来自存档（可能被手改、可能被别的版本写过）。用 {@code Math.addExact}
 * 抛异常会让<b>一个坏档直接把服务器带崩</b>；回绕成负数则更糟——账本变成「倒欠玩家」。
 * 所以按「夹到 {@code Long.MAX_VALUE}」处理：最坏的结果只是多出来的部分不记账，
 * 而核心不会崩、不会倒扣。</p>
 *
 * <h2>不可变</h2>
 * <p>所有 {@code withXxx} 都返回新实例，不就地改。BE 因此可以用
 * {@code settled != prog} 判断「本 tick 有没有账目变化」，而不必自己逐字段比。</p>
 *
 * @param unlocked           结晶返还是否已永久解锁（首次实际联系度 ≥ 10% 后为 {@code true}，永不回落）
 * @param residueHundredths  「百分之一颗」的余数，恒在 {@code [0, 99]}
 * @param pendingCrystals    已发出但还没进 ME / 还没被玩家领取的结晶数，恒 {@code >= 0}
 * @param weavingInvested    已投入虚境编织环的结晶数，恒 {@code >= 0}
 */
public record CoreProgression(boolean unlocked,
                              int residueHundredths,
                              long pendingCrystals,
                              int weavingInvested) {

    /** 账本里的四个键（与 NBT {@code progression} 复合键的子键逐字一致）。 */
    public static final String KEY_UNLOCKED = "unlocked";
    public static final String KEY_RESIDUE = "residue";
    public static final String KEY_PENDING = "pending";
    public static final String KEY_INVESTED = "invested";

    /**
     * 紧凑构造器：<b>所有入口都过一遍清洗</b>（bad NBT、负数、越界余数）。
     *
     * <p>放在这里而不是各 getter 里，是为了让「构造出来的实例永远合法」成为类型层面的事实 ——
     * 后面的算术就可以假定入参已经干净，不必每次再判一遍。</p>
     */
    public CoreProgression {
        residueHundredths = CrystalReturn.sanitizeResidue(residueHundredths);
        pendingCrystals = CrystalReturn.sanitizePending(pendingCrystals);
        // Math.max(0, v) 就够了：int 的下界远不及溢出，这里不会推出 int 上界。
        weavingInvested = Math.max(0, weavingInvested);
    }

    /** 新核心的账本：未解锁、零余数、零待领、零投入。 */
    public static CoreProgression initial() {
        return new CoreProgression(false, 0, 0L, 0);
    }

    /**
     * 按本批实际吞噬量结算返还。
     *
     * <p><b>{@code unlocked} 只做单调化，不再判一次</b>：调用方（BE）已经用
     * {@code CrystalReturn.unlockedAt(...)} 判过本 tick 的解锁，并把结论体现在
     * {@code returnPercent} 上（未解锁时它恒为 0）。若这里再判一遍，就会出现两处真相 ——
     * 而两处判定迟早会在「刚好等于 10%」的边界上分叉。所以这里只保证
     * 「已解锁的不会因为这次 returnPercent 为 0 而回落」。</p>
     *
     * <p><b>余数只在这里推进</b>：不要再另写一份浮点累计。返还是整数账，
     * 余数以「百分之一颗」为单位跨批次保留（见 {@link CrystalReturn#settle}）。</p>
     *
     * @param consumedUnits 本批真正被核心吞掉的当量（入槽不计）
     * @param returnPercent 本批适用的返还率（0 / 1 / 10）
     */
    public CoreProgression withSettlement(long consumedUnits, int returnPercent) {
        boolean stillUnlocked = this.unlocked || returnPercent > 0;
        CrystalReturn.Payout payout =
                CrystalReturn.settle(consumedUnits, returnPercent, this.residueHundredths);
        return new CoreProgression(
                stillUnlocked,
                payout.residueHundredths(),
                saturatedAdd(this.pendingCrystals, payout.crystals()),
                this.weavingInvested);
    }

    /** 按 ME 实际接受量扣减待入库量（接受量为 0 时账本原样不动）。 */
    public CoreProgression withInserted(long accepted) {
        return new CoreProgression(
                this.unlocked,
                this.residueHundredths,
                CrystalReturn.settleInsert(this.pendingCrystals, accepted),
                this.weavingInvested);
    }

    /**
     * 累加投入编织环的结晶数。
     *
     * <p>{@code amount <= 0} 视为 0（不是倒扣）：投入是一个只能变多的量，
     * 负值只可能来自程序错误，静默忽略比让它把进度抹掉安全。</p>
     */
    public CoreProgression withInvested(int amount) {
        long sum = (long) this.weavingInvested + (long) Math.max(0, amount);
        return new CoreProgression(
                this.unlocked,
                this.residueHundredths,
                this.pendingCrystals,
                (int) Math.min((long) Integer.MAX_VALUE, sum));
    }

    /**
     * 转成 BE 写 NBT 用的中间形态（键名见 {@link #KEY_UNLOCKED} 等四个常量）。
     *
     * <p>布尔按 0/1 的 long 表示：这份 map 同时要被 {@link #fromMap} 原样读回，
     * 而「缺键 = 0」的语义在 {@code long} 上只有一种写法。</p>
     */
    public Map<String, Long> toMap() {
        Map<String, Long> map = new LinkedHashMap<>();
        map.put(KEY_UNLOCKED, this.unlocked ? 1L : 0L);
        map.put(KEY_RESIDUE, (long) this.residueHundredths);
        map.put(KEY_PENDING, this.pendingCrystals);
        map.put(KEY_INVESTED, (long) this.weavingInvested);
        return map;
    }

    /**
     * 从中间形态还原。<b>缺键按 0 / false</b>。
     *
     * <p>「缺键」是正常情况，不是错误：老存档根本没有 {@code progression} 键，
     * 掉落恢复时物品上也可能只带了其中一部分。所以这里绝不抛 —— 缺什么就当成默认值，
     * 由 BE 那边再补「老档的 10% 引导」。{@code null} 等同空 map。</p>
     */
    public static CoreProgression fromMap(Map<String, Long> map) {
        if (map == null || map.isEmpty()) {
            return initial();
        }
        return new CoreProgression(
                valueOf(map, KEY_UNLOCKED) != 0L,
                (int) clampToInt(valueOf(map, KEY_RESIDUE)),
                valueOf(map, KEY_PENDING),
                (int) clampToInt(valueOf(map, KEY_INVESTED)));
    }

    /** 取一个键；缺失或 {@code null} 值按 0。 */
    private static long valueOf(Map<String, Long> map, String key) {
        Long v = map.get(key);
        return v == null ? 0L : v;
    }

    /** long → int 的安全收窄：超出范围按边界夹取，不让坏档把 int 绕成负数。 */
    private static long clampToInt(long value) {
        return Math.max((long) Integer.MIN_VALUE, Math.min((long) Integer.MAX_VALUE, value));
    }

    /**
     * 饱和加法：溢出时夹到 {@link Long#MAX_VALUE}，绝不回绕。
     *
     * <p>用 {@code addExact} 捕获而不是先比大小：先比大小的写法要小心 {@code pending}
     * 自身为负（构造器已清洗，但这里不依赖那个前提更稳）。捕获后返回上界，
     * 语义是「多得记不下」，而不是「倒欠玩家一堆结晶」。</p>
     */
    private static long saturatedAdd(long pending, long delta) {
        if (delta <= 0L) {
            return pending;
        }
        try {
            return Math.addExact(pending, delta);
        } catch (ArithmeticException overflow) {
            return Long.MAX_VALUE;
        }
    }
}
