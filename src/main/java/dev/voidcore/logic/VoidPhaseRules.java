package dev.voidcore.logic;

import java.util.function.IntPredicate;

/**
 * 相位（穿方块）模块的纯判定与脱困搜索顺序 —— <b>纯 JDK，零 MC / AE 依赖</b>。
 *
 * <h2>为什么单独成类</h2>
 * <p>相位模块真正的状态机有三块：<b>该不该开</b>（齐套、装了模块、旁观、存活）、
 * <b>卡住了没有</b>（脚 / 头是否都被方块占住）、<b>往哪脱困</b>（候选偏移的搜索顺序）。
 * 三者全是布尔与整数运算，却常被直接写在玩家 tick 事件里 —— 那样只能靠"进游戏试试"验证。
 * 抽出来之后：顺序能被 JUnit 钉死，退避能被断言，方块实体/事件处理只负责取状态与执行位移。</p>
 *
 * <h2>为什么脱困候选要「固定顺序」</h2>
 * <p>候选顺序就是玩家的<b>体感</b>。原地先往上抬是最自然的解法（抬头就能出来），
 * 只有上方也被堵死时才需要水平挪动。因此顺序必须稳定、可预测：
 * 先原地竖直上抬，再由近到远逐层水平环，每层先轴向（正东南西）再对角 ——
 * 对角位移同时占用两个水平轴，更容易撞到墙角，所以排在轴向之后。</p>
 *
 * <h2>为什么退避要指数增长、又要有上限</h2>
 * <p>卡在方块里时每 tick 都猛试一次脱困，会在多人服务器上被放大成可观的 CPU 开销，
 * 而这种「每格都堵死」的极端地形本来就极罕见。前两次立即尝试保证正常卡墙时体感零延迟；
 * 之后退避避免持续空转；100 tick（5 秒）上限保证玩家一旦挖开方块，最多等 5 秒就能出来。</p>
 */
public final class VoidPhaseRules {

    /** 脱困搜索水平半径上限（格）。3 格足够越过常见的两格厚墙，再大就变成随机瞬移。 */
    public static final int MAX_ESCAPE_RADIUS = 3;

    /** 单 tick 内最多尝试的候选位置数。防止一格厚的密闭空间把所有候选一次试完造成尖峰。 */
    public static final int MAX_ESCAPE_ATTEMPTS = 8;

    /** 指数退避的起始延迟（tick），从第 3 次尝试（索引 2）开始生效。 */
    private static final long RETRY_BASE_TICKS = 5L;

    /** 退避上限：100 tick = 5 秒。保证玩家挖开方块后不需要等太久。 */
    private static final long RETRY_MAX_TICKS = 100L;

    private VoidPhaseRules() {
    }

    /**
     * 是否应当激活相位：<b>{@code 齐套 && 装了模块 && 非旁观 && 存活}</b>。
     *
     * <p>四个条件缺一不可：齐套是硬件前提；模块是玩家花钱解锁的开关；旁观者不该被方块挤住
     * （原版旁观本身就能穿墙，再开相位毫无意义且会打乱它的飞行手感）；死亡状态由原版重生流程接管，
     * 此时挪动尸体会与死亡掉落冲突。</p>
     */
    public static boolean shouldEngage(boolean fullSet, boolean moduleInstalled,
                                       boolean spectator, boolean alive) {
        return fullSet && moduleInstalled && !spectator && alive;
    }

    /**
     * 是否应当退出相位。
     *
     * <p>与 {@link #shouldEngage} <b>严格互反</b>。单独写成方法不是为了不同逻辑，
     * 而是为了让调用点读起来是「离开的条件」而不是「不是进入的条件」——
     * 退出时机通常还要配套做收尾（清冷却、复原速度），能读懂比能少写一行更重要。</p>
     */
    public static boolean shouldDisengage(boolean fullSet, boolean moduleInstalled,
                                          boolean spectator, boolean alive) {
        return !shouldEngage(fullSet, moduleInstalled, spectator, alive);
    }

    /**
     * 脱困候选偏移列表，{@code int[3]} 的 {@code {dx, dy, dz}}。
     *
     * <p>固定顺序（测试会钉住前四项）：</p>
     * <ol>
     *   <li><b>原地竖直上抬</b>：{@code {0,0,0}, {0,1,0}, {0,2,0}, {0,3,0}}；</li>
     *   <li>半径 1..{@link #MAX_ESCAPE_RADIUS} 的<b>水平环</b>，每层内 {@code y} 偏移 0..MAX，
     *       每个高度上<b>先轴向</b>（{@code (±r,0)}, {@code (0,±r)}）<b>再对角</b>（{@code (±r,±r)}）。</li>
     * </ol>
     *
     * <p>首项一定是 {@code {0,0,0}}：调用方先试「原地不动」这个零代价候选，
     * 很多时候只是判定盒与碰撞盒不同步，根本不需要位移。</p>
     *
     * <p>返回的是可安全修改的新数组（每次调用重新分配），候选表本身很小（几十项），
     * 复用缓存带来的线程安全问题不值得。</p>
     */
    public static int[][] escapeOffsets() {
        int verticalLevels = MAX_ESCAPE_RADIUS + 1;
        int perRadius = MAX_ESCAPE_RADIUS + 1;      // 每个半径覆盖的 y 偏移档数
        int perHeight = 8;                          // 每档 4 个轴向 + 4 个对角
        int[][] offsets = new int[verticalLevels + MAX_ESCAPE_RADIUS * perRadius * perHeight][];

        int index = 0;
        // ① 原地竖直上抬：最自然、代价最小的脱困方向。
        for (int dy = 0; dy <= MAX_ESCAPE_RADIUS; dy++) {
            offsets[index++] = new int[] {0, dy, 0};
        }

        // ② 由近到远逐层水平环。
        for (int radius = 1; radius <= MAX_ESCAPE_RADIUS; radius++) {
            for (int dy = 0; dy <= MAX_ESCAPE_RADIUS; dy++) {
                // 轴向：贴着方块的边挪，成功率高。
                offsets[index++] = new int[] {radius, dy, 0};
                offsets[index++] = new int[] {-radius, dy, 0};
                offsets[index++] = new int[] {0, dy, radius};
                offsets[index++] = new int[] {0, dy, -radius};
                // 对角：同时占用两个水平轴，最容易撞墙角，所以排在轴向之后。
                offsets[index++] = new int[] {radius, dy, radius};
                offsets[index++] = new int[] {radius, dy, -radius};
                offsets[index++] = new int[] {-radius, dy, radius};
                offsets[index++] = new int[] {-radius, dy, -radius};
            }
        }
        return offsets;
    }

    /**
     * 单轮脱困搜索的结果。
     *
     * @param foundIndex 命中的候选索引；本轮未找到安全位置时为 {@code -1}
     * @param nextCursor 命中时为 {@code 0}（搜索结束，下次从头开始）；
     *                   未命中时为预算用尽后的后继索引，供下一 tick 续查
     */
    public record EscapeStep(int foundIndex, int nextCursor) {
    }

    /**
     * 从游标开始执行<b>一轮有界脱困搜索</b>。
     *
     * <p>每轮最多探测 {@link #MAX_ESCAPE_ATTEMPTS} 个候选（候选表不足时只探测全部）。
     * 命中立即返回该索引并把续点清零；本轮全部被堵时返回预算结束后的后继索引，
     * 调用方把它写回玩家状态，下一 tick 即可从断点继续。游标只表示候选表中的位置：
     * 每轮用哪组坐标由调用方按玩家当时的位置与判定盒重新计算，因此这里只做整数
     * 索引运算，不保存任何世界坐标。</p>
     *
     * <p>起点用 {@link Math#floorMod(int, int)} 归一化：负数或越界游标都能安全回绕。
     * 候选数为 0 或负数时不探测任何项，直接返回 {@code (-1, 0)}。</p>
     *
     * @param startCursor    本轮起点（对候选总数取模）
     * @param candidateCount 候选总数
     * @param isFree         候选是否可站立；按索引顺序逐项调用，命中即停
     */
    public static EscapeStep stepEscapeSearch(int startCursor, int candidateCount,
                                              IntPredicate isFree) {
        if (candidateCount <= 0) {
            return new EscapeStep(-1, 0);
        }
        int budget = Math.min(MAX_ESCAPE_ATTEMPTS, candidateCount);
        int index = Math.floorMod(startCursor, candidateCount);
        for (int tried = 0; tried < budget; tried++) {
            if (isFree.test(index)) {
                return new EscapeStep(index, 0);
            }
            // 逐个递增，到末尾回绕到 0。
            index++;
            if (index == candidateCount) {
                index = 0;
            }
        }
        // 循环结束时 index 正好是最后一次探测的后继索引。
        return new EscapeStep(-1, index);
    }

    /**
     * 偏移是否在允许半径内（用于断言候选合法）。
     *
     * <p>用<b>各轴步数</b>而不是欧氏距离：搜索是按整格水平环 + 竖直上抬枚举的，
     * 对角候选 {@code {3,3,3}} 的欧氏长度约 5.2，若按欧氏距离卡 3 就会被误判为非法，
     * 与 {@link #escapeOffsets()} 的枚举口径自相矛盾。</p>
     */
    public static boolean withinRadius(int dx, int dy, int dz) {
        int r = MAX_ESCAPE_RADIUS;
        return Math.abs(dx) <= r && Math.abs(dy) <= r && Math.abs(dz) <= r;
    }

    /**
     * 尝试索引 → 下一次重试延迟（tick）。
     *
     * <p>第 0、1 次（索引 {@code 0/1}）返回 0：正常卡墙时立刻脱困，玩家感觉不到延迟。
     * 之后每次翻倍（5、10、20、40、80、100…），封顶 {@link #RETRY_MAX_TICKS}。
     * 负数索引按 0 处理，避免调用方算出负 attempt 时抛数组越界一类的次生错误。</p>
     */
    public static long retryDelayTicks(int attempt) {
        if (attempt <= 1) {
            return 0L;
        }
        // 位移量按 (attempt - 2) 增长；先夹到一个不会让 long 溢出的档位再移位。
        int shift = Math.min(attempt - 2, 16);
        long delay = RETRY_BASE_TICKS << shift;
        return Math.min(delay, RETRY_MAX_TICKS);
    }

    /**
     * 卡在方块里时是否必须强制脱困：<b>脚部或头部任一处被堵</b>即需要。
     *
     * <p>为什么是「或」不是「与」：只有脚被堵时玩家已经站不住（会被持续上推或滑落），
     * 只有头被堵时玩家无法正常跳跃且视角会被挤压 —— 两种都是要立刻处理的卡顿，
     * 等两处都堵住才动手，玩家会先被挤进方块。</p>
     */
    public static boolean mustEscape(boolean feetBlocked, boolean headBlocked) {
        return feetBlocked || headBlocked;
    }
}
