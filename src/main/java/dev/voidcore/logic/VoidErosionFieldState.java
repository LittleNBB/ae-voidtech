package dev.voidcore.logic;

/**
 * 虚空侵蚀领域的<b>状态机</b>（纯 JDK，零 Minecraft 依赖，可单测）。
 *
 * <h2>三阶段</h2>
 *
 * <pre>
 *             R（无领域）                     全部层展开完               R / 缺晶 / 失主
 *   [—] ──────────────────► EXPANDING ──────────────► MAINTAINING ──────────────► RETRACTING
 *                               │                         │                          │
 *                               └── R / 缺晶 / 失主 ───────┘                    全部层收回完
 *                                          │                                          │
 *                                          ▼                                          ▼
 *                                     RETRACTING ───────────────────────────────► FINISHED
 * </pre>
 *
 * <h2>2026-12：从「固定 tick 时间表」改为「预算游标」</h2>
 *
 * <p>旧实现靠 {@code layerStart(r) = 2r} 的<b>绝对 tick 门控</b>：层 r 固定在启动后第 2r tick
 * 处理，一 tick 做完整层。三个问题：① 与格数无关，半径 28 的最外层 9858 格也要一 tick 做完；
 * ② 内层 1 格也要等 2 tick（无谓拖慢）；③ 半径变成变量后 {@code TOTAL_TICKS} 没有意义。</p>
 *
 * <p>新语义：<b>每 tick 至多 2000 格、单层超预算就拆多 tick 续做、每 tick 至多推进一层。</b>
 * 游标本身在 {@link VoidErosionBudget}（可独立单测），本类只负责
 * 「阶段切换 + 归属记账 + 把两个游标拼起来」。</p>
 *
 * <h2>为什么付费仍按 gameTime 去重</h2>
 *
 * <p>规格是「每 tick 1 颗」。若只按「调用了几次 tick」计数，同一 gameTime 被 tick 两次
 * （例如网络意图包与服务器 tick 都在同一 tick 边界上）就会白扣两颗。
 * 所以本类记 {@code paidTick}，判据是 {@code paidTick != gameTime} ——
 * 与 {@code VoidSpaceBlock} 的每 tick 去重同一手法：<b>相等才跳过，下一 tick 必然不等</b>。</p>
 *
 * <p>{@code gameTime} 的新职责就只剩这个<b>付费去重</b>，<b>不再参与节奏</b>。</p>
 *
 * <h2>★ 为什么收回必须能「只重试已扫过的层」</h2>
 *
 * <p>这是需求④「收回瞬间消失」的根因所在：旧实现每 tick <b>无条件</b>扫全部层去重试失败格，
 * 于是收回第 0 步刚处理完最外层，同一 tick 就把所有层的归属格全还掉了 → 整片瞬间消失。</p>
 *
 * <p>正确做法是把重试范围限制在「<b>已经轮到自己那一层、并且被扫过</b>的层」：
 * 收回是外→内，扫过 k 层之后已扫集合是 {@code [最外层, layerCount−k]}。
 * 未扫到的内层<b>不得</b>被重试 —— 它们还有自己的正式步骤，提前还原就是「瞬间消失」本身。
 * 判据由 {@link #retractSweptFloor()} 给出，{@code VoidErosionPulse.retryPending} 用它限定区间。</p>
 *
 * <h2>为什么不能让「失败格」阻塞层推进</h2>
 *
 * <p>「等这一层全还完再收下一层」看着更严谨，实际会<b>死锁</b>：外层格的原件可能依赖内层格
 * 提供支撑（火把/铁轨要下方或侧面有方块、砂砾要下方有支撑）。若外层那个火把因为内层还是虚空而
 * {@code canSurvive} 失败，游标就永远停在外层 —— 内层那条支撑永远轮不到还原，外层因此
 * <b>永远</b>还不上，球永久留在世界里。所以推进是硬的：<b>每层到点就处理、处理完就前进</b>，
 * 失败格留在归属位图里由重试兜底。</p>
 */
public final class VoidErosionFieldState {

    /** 领域所处的阶段。{@code FINISHED} 表示可以出队了。 */
    public enum Stage {
        /** 从内到外逐层扩张（预算游标）。 */
        EXPANDING,
        /** 已完整展开，半径保持，每 tick 扣晶体。 */
        MAINTAINING,
        /** 从最外层往中心逐层收回（预算游标）。 */
        RETRACTING,
        /** 全部收回完成。 */
        FINISHED
    }

    /** 一次 presence 巡检的切片（扁平下标区间 {@code [from, to)}）。 */
    public record Slice(int from, int to) {
        public int size() {
            return this.to - this.from;
        }
    }

    private final VoidSphereGeometry geometry;

    private final long startedAt;

    private Stage stage = Stage.EXPANDING;

    /** 扩张游标（内→外）。 */
    private final VoidErosionBudget expandCursor;

    /** 收回游标（外→内）。{@code beginRetract} 之前不会被推进。 */
    private final VoidErosionBudget retractCursor;

    /** 收回开始的那一 tick（{@code -1} 表示尚未开始收回）。 */
    private long retractStartedAt = -1L;

    /**
     * 最后一次成功付费的 gameTime。
     *
     * <p>初值 {@link Long#MIN_VALUE}：构造后第一 tick 一定需要付费；
     * 启动时那 1 颗由服务端在创建瞬间扣掉，创建方随后调用 {@link #markPaid(long)}
     * 把启动 tick 记为已付，避免同一 tick 扣两次。</p>
     */
    private long paidTick = Long.MIN_VALUE;

    /** 本领域亲手转化的格（包围盒扁平位，见 {@link VoidSphereGeometry#ownershipIndex}）。 */
    private final java.util.BitSet ownership;
    private final java.util.BitSet released = new java.util.BitSet();

    /** 维持期 presence 巡检的扁平游标。 */
    private int reconcileCursor;

    /** 本领域累计转化的格数（诊断/日志用）。 */
    private int converted;

    /** 本领域累计还原的格数（诊断/日志用）。 */
    private int restored;

    /** 因不再可还而放弃归属的格数（诊断/日志用）。 */
    private int abandoned;

    /**
     * @param geometry 几何（由侵蚀模块数量推导，见 {@link VoidSphereGeometry#ofLevel(int)}）
     * @param startedAt 领域启动的 gameTime
     */
    public VoidErosionFieldState(VoidSphereGeometry geometry, long startedAt) {
        if (geometry == null) {
            throw new IllegalArgumentException("voidcore: geometry 不能为 null");
        }
        this.geometry = geometry;
        this.startedAt = startedAt;
        this.expandCursor = VoidErosionBudget.expanding(geometry);
        this.retractCursor = VoidErosionBudget.retracting(geometry);
        this.ownership = new java.util.BitSet(geometry.boxCells());
    }

    /** 本领域的几何（半径的唯一来源）。 */
    public VoidSphereGeometry geometry() {
        return this.geometry;
    }

    public Stage stage() {
        return this.stage;
    }

    public int activeLayers() {
        if (finished()) return 0;
        return retracting() ? this.retractCursor.layer() + 1
                : this.expandCursor.doneSteps() + (this.expandCursor.cursor() > 0 ? 1 : 0);
    }

    public boolean convertedAt(int dx, int dy, int dz) {
        return VoidErosionExposure.covers(activeLayers(), dx, dy, dz)
                && !this.released.get(this.geometry.ownershipIndex(dx, dy, dz));
    }

    public boolean release(int dx, int dy, int dz) {
        if (!convertedAt(dx, dy, dz)) return false;
        if (owns(dx, dy, dz)) markRestored(dx, dy, dz);
        this.released.set(this.geometry.ownershipIndex(dx, dy, dz));
        return true;
    }

    public int[] releasedCells() {
        return this.released.isEmpty() ? new int[0] : this.released.stream().toArray();
    }

    public static java.util.BitSet decodeReleased(VoidSphereGeometry sphere, int[] cells) {
        java.util.BitSet result = new java.util.BitSet();
        for (int cell : cells) {
            if (cell < 0 || cell >= sphere.boxCells()) throw new IllegalArgumentException("Invalid released cell");
            result.set(cell);
        }
        return result;
    }

    public long startedAt() {
        return this.startedAt;
    }

    public long retractStartedAt() {
        return this.retractStartedAt;
    }

    public boolean finished() {
        return this.stage == Stage.FINISHED;
    }

    /** 是否处于需要每 tick 付费的阶段（扩张 + 维持）。 */
    public boolean paying() {
        return this.stage == Stage.EXPANDING || this.stage == Stage.MAINTAINING;
    }

    /** 是否正在收回（此时本领域拥有的格要抑制冻结/伤害，否则实体占位会挡住还原）。 */
    public boolean retracting() {
        return this.stage == Stage.RETRACTING;
    }

    /** 本 tick 是否需要扣 1 颗晶体（同一 gameTime 只扣一次）。 */
    public boolean needsPayment(long gameTime) {
        return paying() && this.paidTick != gameTime;
    }

    /** 记「这一 gameTime 已付费」。 */
    public void markPaid(long gameTime) {
        this.paidTick = gameTime;
    }

    // =====================================================================
    // 游标（新 API）
    // =====================================================================

    /** 扩张当前层；{@code -1} = 已全部展开。 */
    public int currentExpandLayer() {
        return this.expandCursor.layer();
    }

    /** 收回当前层；{@code -1} = <b>尚未开始收回</b>或已全部收回。 */
    public int currentRetractLayer() {
        // 收回游标在构造器里就初始化到最外层，但「尚未开始收回」时对外必须报 -1 ——
        // 否则调用方会把「还没开始」误读成「正在收最外层」，进而提前碰方块。
        if (this.stage != Stage.RETRACTING && this.stage != Stage.FINISHED) {
            return -1;
        }
        return this.retractCursor.layer();
    }

    /** 扩张/收回的层内游标（按当前阶段取）。 */
    public int layerCursor() {
        return switch (this.stage) {
            case EXPANDING -> this.expandCursor.cursor();
            case RETRACTING -> this.retractCursor.cursor();
            default -> 0;
        };
    }

    /**
     * 本 tick 扩张可处理多少格（预算授予量）。
     *
     * <p>{@code EXPANDING} 以外的阶段返回 0 —— 调用方据此跳过整个扩张分支。</p>
     */
    public int expandBudget() {
        return this.stage == Stage.EXPANDING ? this.expandCursor.budgetThisTick() : 0;
    }

    /** 本 tick 收回可处理多少格。非 {@code RETRACTING} 返回 0。 */
    public int retractBudget() {
        return this.stage == Stage.RETRACTING ? this.retractCursor.budgetThisTick() : 0;
    }

    /** 本 tick 剩余预算（诊断；扩张与收回各自上限 2000）。 */
    public int budgetLeft() {
        return this.stage == Stage.RETRACTING ? this.retractCursor.budgetThisTick()
                : this.expandCursor.budgetThisTick();
    }

    /** 扩张层内本次的起始下标（收回/非扩张期返回 -1）。 */
    public int expandStartIndex() {
        return this.stage == Stage.EXPANDING ? this.expandCursor.startIndex() : -1;
    }

    /** 收回层内本次的起始下标（非收回期返回 -1）。 */
    public int retractStartIndex() {
        return this.stage == Stage.RETRACTING ? this.retractCursor.startIndex() : -1;
    }

    /**
     * 记「扩张这一 tick 处理完 {@code cells} 格」。
     *
     * @return 该层是否因此完成（完成后本 tick 必须结束，见 {@code VoidErosionBudget} 的 I1）
     */
    public boolean advanceExpand(int cells) {
        if (this.stage != Stage.EXPANDING) {
            return false;
        }
        boolean layerDone = this.expandCursor.advance(cells);
        if (layerDone && this.expandCursor.finished()) {
            // 全部层展开完：进入维持期并保持半径（不再「展开完就从 ACTIVE 移除」）。
            this.stage = Stage.MAINTAINING;
            this.reconcileCursor = 0;
        }
        return layerDone;
    }

    /** 记「收回这一 tick 处理完 {@code cells} 格」。 */
    public boolean advanceRetract(int cells) {
        if (this.stage != Stage.RETRACTING) {
            return false;
        }
        return this.retractCursor.advance(cells);
    }

    /**
     * 已扫过的最内层（含）——【重试范围的唯一下界】。
     *
     * <p>收回是外→内：已扫层的层号区间是 {@code [retractSweptFloor(), layerCount−1]}。
     * 一层都没扫过时返回 {@code layerCount}（即空区间，什么都不重试）。</p>
     *
     * <p>★ 这是「收回瞬间消失」的修复核心：{@code retryPending} 只允许在这个区间内扫，
     * 未扫到的内层必须留到它自己的正式步骤。</p>
     */
    public int retractSweptFloor() {
        if (this.stage != Stage.RETRACTING) {
            // 未进入收回：已扫层数按「已完成的收回层数」算（0 时返回 layerCount）。
            return this.geometry.layerCount() - this.retractCursor.doneSteps();
        }
        int current = this.retractCursor.layer();
        if (current < 0) {
            // 已全部扫完：整个区间都可重试（收尾阶段的补扫）。
            return 0;
        }
        int sweptSteps = this.geometry.layerCount() - 1 - current;
        return this.retractCursor.sweptFloor(sweptSteps);
    }

    /** 已扫过的层数（诊断用）。 */
    public int retractSweptSteps() {
        return this.retractCursor.doneSteps();
    }

    /**
     * 所有层是否都已扫过（仍可能有格在等重试）。
     *
     * <p>收回游标走完后 {@code layer() == -1}。注意这<b>不等于</b>收回完成 ——
     * 还要等 {@link #tryFinishRetract()} 确认「已无待还格」。</p>
     */
    public boolean allRetractStepsDone() {
        return this.retractCursor.finished();
    }

    /**
     * 重置本 tick 的预算（<b>预留接口，供将来改成「全服共享预算」</b>）。
     *
     * <p>当前口径是<b>每领域独立 2000</b>（用户裁决 Q1），游标内部自己维护预算，
     * 所以本方法在现口径下是<b>幂等空操作</b>。留着它是因为：真要改成共享预算
     * （8 个领域均分 2000），唯一需要改的地方就是 {@code VoidErosionService}
     * 每 tick 算好份额后逐个调它 —— 那时游标得接受外部预算注入，
     * 而现在提前留出方法名，可避免那次改动波及其他调用点。</p>
     */
    public void resetBudget(int budget) {
        // 现口径（每领域独立 2000）：预算由 VoidErosionBudget 自身维护，这里不做任何事。
        // 不要在这里"顺手"改游标预算 —— 那会让「每领域独立」变成「最后一个领域独吞」。
    }

    /**
     * 开始收回（幂等）。
     *
     * <p>已经从内到外展开的部分都要收回，所以游标从<b>最外层</b>起。
     * 收回一旦开始就不可中断、不可重启 —— 再按 R 也只会保持 {@code RETRACTING}。</p>
     *
     * @return 本次调用是否真的把状态切到了收回
     */
    public boolean beginRetract(long gameTime) {
        if (this.stage == Stage.RETRACTING || this.stage == Stage.FINISHED) {
            return false;
        }
        int reached = activeLayers();
        this.stage = Stage.RETRACTING;
        this.retractStartedAt = gameTime;
        this.retractCursor.reset();
        while (this.retractCursor.layer() >= reached) {
            this.retractCursor.advance(this.retractCursor.remainingInLayer());
        }
        this.reconcileCursor = 0;
        return true;
    }

    /**
     * 尝试收尾：<b>所有层扫完 且 已无待还格</b>才真正 FINISHED。
     *
     * <p>这一步必须与「层扫完」分开：层扫完只说明「都尝试过了」，只要还有格还原失败
     * （实体占位、原件暂不可放置），领域就得继续留在 RETRACTING 里重试，
     * 绝不能出队 —— 出队就等于那些格永久留成虚空洞。</p>
     */
    public boolean tryFinishRetract() {
        if (this.stage != Stage.RETRACTING) {
            return false;
        }
        if (!this.allRetractStepsDone() || this.ownedCount() > 0) {
            return false;
        }
        this.stage = Stage.FINISHED;
        return true;
    }

    // =====================================================================
    // 归属位图
    // =====================================================================

    /** 该格是否由本领域亲手转化（坐标须在包围盒内）。 */
    public boolean owns(int dx, int dy, int dz) {
        int index = this.geometry.ownershipIndex(dx, dy, dz);
        return index >= 0 && this.ownership.get(index);
    }

    public boolean recordRestore(int dx, int dy, int dz, VoidErosionRules.RestoreDecision decision) {
        if (!owns(dx, dy, dz)) return true;
        switch (decision) {
            case DONE -> markRestored(dx, dy, dz);
            case ABANDON -> abandonOwnership(dx, dy, dz);
            case RETRY, SKIP -> { return false; }
        }
        return true;
    }

    /** 记「这格由本领域转化」。 */
    public void markOwned(int dx, int dy, int dz) {
        int index = this.geometry.ownershipIndex(dx, dy, dz);
        if (index < 0 || this.released.get(index) || this.ownership.get(index)) return;
        this.ownership.set(index);
        this.converted++;
    }

    /** 记「这格已由本领域还原」。 */
    public void markRestored(int dx, int dy, int dz) {
        int index = this.geometry.ownershipIndex(dx, dy, dz);
        if (index >= 0) {
            this.ownership.clear(index);
        }
        this.restored++;
    }

    /**
     * 放弃对某格的归属（该格已不是虚空块，或坐标永远出界）。
     *
     * <p>不计入 {@link #restored()}：本领域并没有还它，只是没东西可还了。
     * 但必须从归属位图里去掉，否则收回永远等不到「全部还完」。</p>
     */
    public void abandonOwnership(int dx, int dy, int dz) {
        int index = this.geometry.ownershipIndex(dx, dy, dz);
        if (index >= 0) {
            this.ownership.clear(index);
        }
        this.abandoned++;
    }

    /** 因不再可还而放弃归属的格数（诊断用）。 */
    public int abandoned() {
        return this.abandoned;
    }

    /** 仍属于本领域（尚未还原）的格数。 */
    public int ownedCount() {
        return this.ownership.cardinality();
    }

    /** 本领域累计转化的格数。 */
    public int converted() {
        return this.converted;
    }

    /** 本领域累计还原的格数。 */
    public int restored() {
        return this.restored;
    }

    // =====================================================================
    // presence 巡检（预算随半径缩放）
    // =====================================================================

    /**
     * 下一个 presence 巡检切片（按扁平下标轮扫，每 tick 只扫 {@code budget} 格）。
     *
     * <p><b>不做全服/全球扫描</b>：范围就是本领域自己的球内格数，游标跨 tick 推进。
     * 预算由几何按半径缩放（{@link VoidSphereGeometry#reconcileBudget()}），
     * 使一轮恒约 128 tick（6.4 秒），与半径无关。</p>
     */
    public Slice nextReconcileSlice(int budget) {
        int total = this.geometry.cellCount();
        int width = Math.max(1, budget);
        int from = Math.min(this.reconcileCursor, total);
        int to = Math.min(total, from + width);
        return new Slice(from, to);
    }

    /** 推进巡检游标；走到末尾自动回到 0（下一轮从头开始）。 */
    public void advanceReconcile(int to) {
        int total = this.geometry.cellCount();
        this.reconcileCursor = to >= total ? 0 : Math.max(0, to);
    }

    public int estimatedTicks() {
        return this.geometry.totalTickCost();
    }

    /** 停服/异常兜底：把状态直接收尾，不再尝试任何方块操作。 */
    public void forceFinish() {
        this.stage = Stage.FINISHED;
    }

    @Override
    public String toString() {
        return "VoidErosionFieldState{" + this.stage
                + ", expand=" + this.expandCursor.doneSteps() + "/" + this.geometry.layerCount()
                + ", retract=" + this.retractCursor.doneSteps() + "/" + this.geometry.layerCount()
                + ", owned=" + this.ownedCount()
                + ", converted=" + this.converted + ", restored=" + this.restored + "}";
    }
}
