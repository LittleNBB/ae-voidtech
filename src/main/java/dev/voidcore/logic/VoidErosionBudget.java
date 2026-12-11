package dev.voidcore.logic;

/**
 * 侵蚀领域的<b>预算游标</b>（纯 JDK，零 Minecraft 依赖，可单测）。
 *
 * <h2>从「固定 tick 时间表」改为「按格数摊平」</h2>
 *
 * <p>旧节奏是 {@code layerStart(r) = 2 * r}：不管一层有几格，都在它自己的那一 tick
 * 一次做完。两个问题：</p>
 * <ul>
 *   <li>半径 28 的最外层有 <b>9858 格</b>，一 tick 做完服务器必掉刻；</li>
 *   <li>内层第 0 层只有 <b>1 格</b>，也要等 2 tick —— 无谓拖慢。</li>
 * </ul>
 *
 * <p>新口径（用户已裁决 Q1/Q2）：<b>每领域独立 2000 格/tick，单层超预算就拆多 tick 续做，
 * 每 tick 至多推进一层。</b>于是内层（≤1970 格）恒 1 tick 一层，外层自然摊成 2~5 tick ——
 * 这就是「内层快、外层慢」。收回用<b>同一套</b>游标，只是方向相反（不另设 2 tick 下限）。</p>
 *
 * <h2>四条不变式（测试逐条钉死）</h2>
 *
 * <ul>
 *   <li><b>I1 每 tick 至多推进一层。</b>一层做完就<b>无条件</b>结束本 tick ——
 *       即使本层只用了 1 格预算、还剩 1999 点，也绝不跨层合并。</li>
 *   <li><b>I2 预算按「访问格数」计</b>，不按「成功写入格数」计。跳过（已是虚空 /
 *       未加载 / 界外）同样耗预算 —— 否则「跳过一堆」的 tick 会无限拉长。</li>
 *   <li><b>I3 内层恒 1 tick 一层。</b>{@code layerSize ≤ 2000} 时本层在预算内做完。</li>
 *   <li><b>I4 外层自然摊平。</b>{@code ceil(layerSize / 2000)} 就是该层所需 tick 数。</li>
 * </ul>
 *
 * <h2>实测总 tick 数（预算 2000，逐层求和）</h2>
 *
 * <pre>
 * 模块 1 个（有效半径 16）→ 21 tick
 * 模块 2 个（有效半径 20）→ 32 tick
 * 模块 3 个（有效半径 24）→ 47 tick
 * 模块 4 个（有效半径 28）→ 67 tick
 * </pre>
 *
 * <p>13 个 1-tick 层恒为层 0..12（层 12 = 1970 ≤ 2000，层 13 = 2366 > 2000）。
 * 对比改造前：半径 8 固定 16 tick，其中内层 13 层要花 26 tick；
 * 新方案内层 13 层只花 13 tick —— <b>内层快了一倍</b>。</p>
 *
 * <h2>为什么两个方向共用一个类</h2>
 *
 * <p>收回是「外→内」：层号从 {@code layerCount−1} 递减到 0。唯一差别是方向，
 * 所以用 {@link #retracting} 布尔表达，两种阶段共用一份实现 ——
 * 写两套几乎相同的游标，迟早会漂移成两套时间表（旧类注释专门警告过这件事）。</p>
 *
 * <h2>层内下标方向：扩张正序、收回反序</h2>
 *
 * <p>扩张从层内下标 0 走到 {@code size−1}；收回从 {@code size−1} 走回 0
 * （{@link #startIndex()}）。这不是随意选择：填装顺序是 x→y→z 升序，
 * 反向遍历正好得到「自上而下」还原。若自下而上，砂砾、铁轨、火把这类需支撑/受重力的
 * 方块会在还原瞬间崩塌或 {@code canSurvive} 失败，留下无法还原的洞。</p>
 */
public final class VoidErosionBudget {

    /**
     * 默认每 tick 方块访问预算（用户口径「约 2000」）。
     *
     * <p>口径是<b>每领域独立</b>（用户裁决 Q1）：8 个领域并发最坏 16000 格/tick，
     * 用户明确接受该风险。<b>不要</b>在本类里引入全服共享池 —— 那需要所有领域共用
     * 一个可变状态，与「每个领域一个游标」的结构互斥；真要改共享，正确的位置是调用方
     * （{@code VoidErosionService} 每 tick 统一分配一份预算再逐个构造），本类不用动。</p>
     */
    public static final int DEFAULT_BLOCKS_PER_TICK = 2000;

    private final VoidSphereGeometry geometry;
    private final int blocksPerTick;
    private final boolean expanding;

    /** 当前层；完成后为 {@code -1}。 */
    private int layer;

    /** 当前层内已处理到的位置（扩张：已做格数；收回：剩余格数）。 */
    private int cursor;

    /** 已完整做完的层数。 */
    private int doneSteps;

    /** 该方向是否已全部完成。 */
    private boolean finished;

    /**
     * @param geometry     几何（提供每层格数）
     * @param blocksPerTick 每 tick 预算（≤0 会被夹到 1，避免死循环）
     * @param expanding     {@code true} 扩张（内→外）；{@code false} 收回（外→内）
     */
    public VoidErosionBudget(VoidSphereGeometry geometry, int blocksPerTick, boolean expanding) {
        if (geometry == null) {
            throw new IllegalArgumentException("voidcore: geometry 不能为 null");
        }
        this.geometry = geometry;
        // 夹到 1 而不是允许 0：预算 0 会让游标永远不动，表现为「领域卡死不推进」，
        // 比「慢一点」严重得多。
        this.blocksPerTick = Math.max(1, blocksPerTick);
        this.expanding = expanding;
        this.reset();
    }

    /** 扩张游标（内→外，层 0 起）。 */
    public static VoidErosionBudget expanding(VoidSphereGeometry geometry) {
        return new VoidErosionBudget(geometry, DEFAULT_BLOCKS_PER_TICK, true);
    }

    /** 收回游标（外→内，最外层起）。 */
    public static VoidErosionBudget retracting(VoidSphereGeometry geometry) {
        return new VoidErosionBudget(geometry, DEFAULT_BLOCKS_PER_TICK, false);
    }

    /** 回到起点（扩张从层 0 起，收回从最外层起）。 */
    public void reset() {
        this.finished = false;
        this.doneSteps = 0;
        this.layer = this.expanding ? 0 : this.geometry.layerCount() - 1;
        // 收回的层内下标从**末尾**开始（反向遍历，避免需支撑方块崩塌）。
        this.cursor = this.expanding ? 0 : this.geometry.layerSize(this.layer);
    }

    /** 每 tick 预算。 */
    public int blocksPerTick() {
        return this.blocksPerTick;
    }

    /** 是否扩张方向。 */
    public boolean isExpanding() {
        return this.expanding;
    }

    /** 当前层；已完成时返回 {@code -1}。 */
    public int layer() {
        return this.finished ? -1 : this.layer;
    }

    /** 当前层的格数；已完成时返回 0。 */
    public int currentLayerSize() {
        return this.finished ? 0 : this.geometry.layerSize(this.layer);
    }

    /** 当前层内还剩多少格没处理。 */
    public int remainingInLayer() {
        if (this.finished) {
            return 0;
        }
        int size = this.geometry.layerSize(this.layer);
        return this.expanding ? size - this.cursor : this.cursor;
    }

    /**
     * 本 tick 应授予的格数（≤ {@link #blocksPerTick()}，且不超过本层剩余量）。
     *
     * <p>这就是 {@link #DEFAULT_BLOCKS_PER_TICK} 与「内层 1 tick 做完」的接口：
     * 本层剩余量小于预算时，返回的正好是整层格数，于是本层一次做完。</p>
     */
    public int budgetThisTick() {
        if (this.finished) {
            return 0;
        }
        return Math.min(this.blocksPerTick, remainingInLayer());
    }

    /**
     * 当前层内本次从哪个下标开始（扩张正序 / 收回反序）。
     *
     * <p>已完成时返回 {@code -1}（调用方据此跳过整个 tick）。</p>
     */
    public int startIndex() {
        if (this.finished) {
            return -1;
        }
        return this.expanding ? this.cursor : this.cursor - 1;
    }

    /** 层内游标（扩张 = 已做格数；收回 = 剩余格数）。 */
    public int cursor() {
        return this.cursor;
    }

    /** 已完整做完的层数。 */
    public int doneSteps() {
        return this.doneSteps;
    }

    /** 该方向是否已全部完成。 */
    public boolean finished() {
        return this.finished;
    }

    /**
     * 推进一次（<b>一个 tick 只应调一次</b>，否则 I1 失效）。
     *
     * <p>参数是「本次实际处理的格数」。调用方通常直接传 {@link #budgetThisTick()}
     * （即「按预算全额处理」），也可以传更小的值（例如本层提前处理完）。
     * 传入超过本层剩余量的值会被<b>夹到剩余量</b> —— 一次 {@code advance} 最多做完
     * <b>一层</b>，绝不能一路推到底（那是 I1 的核心）。</p>
     *
     * @return 本次是否让当前层完成
     */
    public boolean advance(int cells) {
        if (this.finished) {
            return false;
        }
        int size = this.geometry.layerSize(this.layer);
        int remaining = this.expanding ? size - this.cursor : this.cursor;
        int consumed = Math.clamp(cells, 0, remaining);
        this.cursor = this.expanding ? this.cursor + consumed : this.cursor - consumed;

        boolean layerDone = this.expanding ? this.cursor >= size : this.cursor <= 0;
        if (!layerDone) {
            // 本层没做完：本 tick 到此为止，下一 tick 续做同一层（外层摊平）。
            return false;
        }
        // ★ 本层完成：无条件结束本 tick（I1）—— 即使还剩很多预算也不跨层。
        this.doneSteps++;
        if (this.expanding) {
            this.layer++;
            if (this.layer >= this.geometry.layerCount()) {
                this.finished = true;
                this.cursor = 0;
            } else {
                this.cursor = 0;
            }
        } else {
            this.layer--;
            if (this.layer < 0) {
                this.finished = true;
                this.cursor = 0;
            } else {
                this.cursor = this.geometry.layerSize(this.layer);
            }
        }
        return true;
    }

    /**
     * 完整走完需要多少个 tick（<b>不修改自身状态</b>，纯诊断）。
     *
     * <p>等价于 {@link #totalTicks(VoidSphereGeometry, int)}：每层
     * {@code ceil(layerSize / budget)} 个 tick 再求和。测试用它交叉验证干跑结果。</p>
     */
    public int dryRunTicks() {
        int ticks = 0;
        int guard = 0;
        // 用一份独立的小状态干跑，避免影响 this 的游标。
        int atLayer = this.finished ? -1 : this.layer;
        int atCursor = this.cursor;
        boolean atFinished = this.finished;
        try {
            this.finished = false;
            this.layer = this.expanding ? 0 : this.geometry.layerCount() - 1;
            this.cursor = this.expanding ? 0 : this.geometry.layerSize(this.layer);
            while (!this.finished && guard++ < 1_000_000) {
                this.advance(this.budgetThisTick());
                ticks++;
            }
            return ticks;
        } finally {
            this.finished = atFinished;
            this.layer = atLayer;
            this.cursor = atCursor;
        }
    }

    /**
     * 理论总 tick 数 = {@code Σ ceil(layerSize / budget)}（静态、无副作用）。
     *
     * <p>与 {@link #dryRunTicks()} 必须恒等 —— 测试在多个预算下交叉验证这一条，
     * 顺带证明游标实现没有偷偷跨层。</p>
     */
    public static int totalTicks(VoidSphereGeometry geometry, int blocksPerTick) {
        int width = Math.max(1, blocksPerTick);
        int ticks = 0;
        for (int layer = 0; layer < geometry.layerCount(); layer++) {
            int size = geometry.layerSize(layer);
            ticks += (size + width - 1) / width;
        }
        return ticks;
    }

    /**
     * 已扫过的层数对应的「最内层」下界（收回期的重试范围）。
     *
     * <h2>为什么需要它（需求④「收回瞬间消失」的根因）</h2>
     *
     * <p>旧实现每 tick <b>无条件</b>扫全部层去重试失败格。收回第 0 步刚处理完最外层，
     * 同一 tick 的重试就把全部层的归属格还掉了 → 整片在一个 tick 内消失。</p>
     *
     * <p>正确做法是把重试范围限制在<b>已经轮到自己那一层、并且被扫过</b>的层：
     * 收回是外→内，扫过 k 层之后已扫层的层号区间是
     * {@code [layerCount − k, layerCount − 1]}，其中最内层就是本方法的结果。
     * 未扫到的内层<b>不得</b>被重试 —— 它们还有自己的正式步骤，提前还原就是「瞬间消失」本身。</p>
     *
     * <p>★ 也必须<b>保留内层→外层的扫描顺序</b>：外层火把/铁轨的原件依赖内层支撑，
     * 反过来扫会让它们每轮都失败一次。</p>
     *
     * @param sweptSteps 已扫过的层数（0..layerCount）
     * @return 已扫过的最内层（含）；一层都没扫过时返回 {@code layerCount}（即空区间）
     */
    public int sweptFloor(int sweptSteps) {
        int swept = Math.clamp(sweptSteps, 0, this.geometry.layerCount());
        return this.geometry.layerCount() - swept;
    }

    @Override
    public String toString() {
        return "VoidErosionBudget{" + (this.expanding ? "扩张" : "收回")
                + ", layer=" + this.layer() + "/" + this.geometry.layerCount()
                + ", cursor=" + this.cursor + ", 已做层=" + this.doneSteps
                + ", 预算=" + this.blocksPerTick + (this.finished ? ", 已完成" : "") + "}";
    }
}
