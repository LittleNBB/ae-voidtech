package dev.voidcore.logic;

/**
 * 虚空侵蚀领域的<b>状态机</b>（纯 JDK，零 Minecraft 依赖，可单测）。
 *
 * <h2>三阶段</h2>
 *
 * <pre>
 *             R（无领域）                    层 8 完成                  R / 缺晶 / 失主
 *   [—] ──────────────────► EXPANDING ──────────────► MAINTAINING ──────────────► RETRACTING
 *                               │                         │                          │
 *                               └── R / 缺晶 / 失主 ───────┘                     层 0 收回完
 *                                          │                                          │
 *                                          ▼                                          ▼
 *                                     RETRACTING ───────────────────────────────► FINISHED
 * </pre>
 *
 * <h2>为什么状态机要独立成一个纯类</h2>
 *
 * <p>{@code VoidErosionPulse} 里真正与 Minecraft 相关的只有「读写方块」和「找玩家」，
 * 而「哪一 tick 该处理哪一层」「这一 tick 该不该扣晶体」「收回从哪层开始」这些
 * <b>可被规格钉死的判断</b>全部与本类有关。把它们留在 MC 类里，就必须靠上机试才能验证；
 * 抽出来之后是纯 JUnit 契约，改动一违反规格就立刻红。</p>
 *
 * <h2>三个时间口径（唯一真相）</h2>
 * <ul>
 *   <li><b>扩张</b>：第 {@code layer} 层在启动后第 {@code 2 * layer} tick 处理；
 *       半径 8 共 16 tick 走完 9 层（{@link VoidErosionSphere#layerStart}）。</li>
 *   <li><b>维持</b>：不加任何时间表 —— 每个服务器 tick 都扣 1 颗虚空结晶
 *       （{@link VoidErosionRules#CRYSTALS_PER_TICK}），直到玩家收回或缺晶。
 *       这里不做「几秒一颗」的折算，也不加独立 interval。</li>
 *   <li><b>收回</b>：第 {@code step} 步处理层 {@code RADIUS - step}，同样是每 2 tick 一步
 *       （{@link VoidErosionSphere#retractLayerStart}），因此外→内共 9 步。</li>
 * </ul>
 *
 * <h2>为什么付费按 gameTime 去重</h2>
 *
 * <p>规格是「每 tick 1 颗」。若只按「调用了几次 tick」计数，同一 gameTime 被 tick 两次
 * （例如网络意图包与服务器 tick 都在同一 tick 边界上）就会白扣两颗。
 * 所以本类记 {@code paidTick}，判据是 {@code paidTick != gameTime} —— 与
 * {@code VoidSpaceBlock} 的每 tick 去重同一手法：<b>相等才跳过，下一 tick 必然不等</b>。</p>
 */
public final class VoidErosionFieldState {

    /** 领域所处的阶段。{@code FINISHED} 表示可以出队了。 */
    public enum Stage {
        /** 从内到外扩张，每 2 tick 一层。 */
        EXPANDING,
        /** 半径 8 已完整展开，半径保持，每 tick 扣晶体。 */
        MAINTAINING,
        /** 从最外层往中心收回，每 2 tick 一层。 */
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

    private final long startedAt;

    private Stage stage = Stage.EXPANDING;

    /** 下一个待扩张的层；{@code >= LAYER_COUNT} 表示已全部展开。 */
    private int nextExpandLayer;

    /** 收回已完成的步数。 */
    private int nextRetractStep;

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

    /** 本领域亲手转化的格（包围盒扁平位，见 {@link VoidErosionSphere#ownershipIndex}）。 */
    private java.util.BitSet ownership = new java.util.BitSet(VoidErosionSphere.BOX_CELLS);

    /** 维持期 presence 巡检的扁平游标。 */
    private int reconcileCursor;

    /** 本领域累计转化的格数（诊断/日志用）。 */
    private int converted;

    /** 本领域累计还原的格数（诊断/日志用）。 */
    private int restored;

    /** 因不再可还而放弃归属的格数（诊断/日志用）。 */
    private int abandoned;

    public VoidErosionFieldState(long startedAt) {
        this.startedAt = startedAt;
    }

    public Stage stage() {
        return this.stage;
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

    /** 已扩张到的层号；扩张刚开始时为 {@code -1}，维持/收回期为 {@link VoidErosionSphere#RADIUS}。 */
    public int reachedLayer() {
        return switch (this.stage) {
            case EXPANDING -> this.nextExpandLayer - 1;
            case MAINTAINING, RETRACTING -> VoidErosionSphere.RADIUS;
            case FINISHED -> this.nextExpandLayer - 1;
        };
    }

    /** 下一个待扩张的层号（{@code LAYER_COUNT} 表示已展开完）。 */
    public int nextExpandLayer() {
        return this.nextExpandLayer;
    }

    /** 收回已完成步数。 */
    public int nextRetractStep() {
        return this.nextRetractStep;
    }

    /**
     * 这一 tick 该扩张哪一层。
     *
     * @return 层号；{@code -1} 表示本 tick 还轮不到（节奏尚未到，或已不是扩张阶段）
     */
    public int pendingExpandLayer(long gameTime) {
        if (this.stage != Stage.EXPANDING || this.nextExpandLayer >= VoidErosionSphere.LAYER_COUNT) {
            return -1;
        }
        long elapsed = Math.max(0L, gameTime - this.startedAt);
        if (elapsed < VoidErosionSphere.layerStart(this.nextExpandLayer)) {
            return -1;
        }
        return this.nextExpandLayer;
    }

    /**
     * 记「当前这一层已扩张完成」。
     *
     * @return 是否因此进入维持期（最后一层刚做完）
     */
    public boolean completeExpandLayer() {
        if (this.stage != Stage.EXPANDING) {
            return false;
        }
        this.nextExpandLayer++;
        if (this.nextExpandLayer >= VoidErosionSphere.LAYER_COUNT) {
            // 半径 8 已完整展开：进入维持期并保持半径，不再「展开完就从 ACTIVE 移除」。
            this.stage = Stage.MAINTAINING;
            this.reconcileCursor = 0;
            return true;
        }
        return false;
    }

    /**
     * 开始收回（幂等）。
     *
     * <p>已经从内到外展开的部分都要收回，所以游标从<b>最外层</b>起：
     * 第 0 步就是层 {@link VoidErosionSphere#RADIUS}。收回一旦开始就不可中断、不可重启 ——
     * 再按 R 也只会保持 {@code RETRACTING}。</p>
     *
     * @return 本次调用是否真的把状态切到了收回
     */
    public boolean beginRetract(long gameTime) {
        if (this.stage == Stage.RETRACTING || this.stage == Stage.FINISHED) {
            return false;
        }
        this.stage = Stage.RETRACTING;
        this.retractStartedAt = gameTime;
        this.nextRetractStep = 0;
        this.reconcileCursor = 0;
        return true;
    }

    /**
     * 这一 tick 该收回哪一层。
     *
     * @return 层号（从 {@code RADIUS} 递减到 0）；{@code -1} 表示本 tick 还轮不到
     */
    public int pendingRetractLayer(long gameTime) {
        if (this.stage != Stage.RETRACTING || this.nextRetractStep >= VoidErosionSphere.LAYER_COUNT) {
            return -1;
        }
        long elapsed = Math.max(0L, gameTime - this.retractStartedAt);
        if (elapsed < VoidErosionSphere.retractLayerStart(this.nextRetractStep)) {
            return -1;
        }
        return VoidErosionSphere.retractLayerAt(this.nextRetractStep);
    }

    /**
     * 记「当前这一步已收回完成」，<b>并总是让游标前进</b>。
     *
     * <h2>为什么一步里有格还原失败也必须前进</h2>
     *
     * <p>「等这一层全还完再收下一层」看着更严谨，实际会<b>死锁</b>：外层格的原件可能
     * 依赖内层格提供支撑（火把/铁轨要下方或侧面有方块、砂砾要下方有支撑）。若外层那个
     * 火把因为内层还是虚空而 {@code canSurvive} 失败，游标就永远停在外层 ——
     * 内层那条支撑永远轮不到还原，外层因此永远还不上。收回彻底卡死，球永久留在世界里。</p>
     *
     * <p>所以时间表是硬的：<b>每个 shell 到点就处理、处理完就前进</b>，
     * 失败格继续留在归属位图里（连同冻结/伤害抑制一起），由
     * {@code retryPending} 每 tick 重试。内存里的顺序只是「谁先被尝试」，
     * 不是「谁必须先成功」。</p>
     *
     * @return 9 个 shell 是否都已被处理过（<b>不等于</b>收回完成，见 {@link #tryFinishRetract()}）
     */
    public boolean completeRetractStep() {
        if (this.stage != Stage.RETRACTING) {
            return false;
        }
        if (this.nextRetractStep < VoidErosionSphere.LAYER_COUNT) {
            this.nextRetractStep++;
        }
        return this.nextRetractStep >= VoidErosionSphere.LAYER_COUNT;
    }

    /** 9 个 shell 是否都已处理过（仍可能有格在等重试）。 */
    public boolean allRetractStepsDone() {
        return this.nextRetractStep >= VoidErosionSphere.LAYER_COUNT;
    }

    /**
     * 尝试收尾：<b>九步走完 且 已无待还格</b>才真正 FINISHED。
     *
     * <p>这一步必须与 {@link #completeRetractStep()} 分开：shell 走完只说明
     * 「都尝试过了」，只要还有格还原失败（实体占位、原件暂不可放置），
     * 领域就得继续留在 RETRACTING 里重试，绝不能出队 ——
     * 出队就等于那些格永久留成虚空洞。</p>
     *
     * @return 是否因此收尾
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

    /** 该格是否由本领域亲手转化。 */
    public boolean owns(int dx, int dy, int dz) {
        int index = VoidErosionSphere.ownershipIndex(dx, dy, dz);
        return index >= 0 && index < VoidErosionSphere.BOX_CELLS && this.ownership.get(index);
    }

    /** 记「这格由本领域转化」。 */
    public void markOwned(int dx, int dy, int dz) {
        int index = VoidErosionSphere.ownershipIndex(dx, dy, dz);
        if (index >= 0 && index < VoidErosionSphere.BOX_CELLS) {
            this.ownership.set(index);
        }
        this.converted++;
    }

    /** 记「这格已由本领域还原」。 */
    public void markRestored(int dx, int dy, int dz) {
        int index = VoidErosionSphere.ownershipIndex(dx, dy, dz);
        if (index >= 0 && index < VoidErosionSphere.BOX_CELLS) {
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
        int index = VoidErosionSphere.ownershipIndex(dx, dy, dz);
        if (index >= 0 && index < VoidErosionSphere.BOX_CELLS) {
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

    /**
     * 下一个 presence 巡检切片（按扁平下标轮扫，每 tick 只扫 {@code budget} 格）。
     *
     * <p><b>不做全服/全球扫描</b>：范围就是本领域自己的球内 2109 格，游标跨 tick 推进，
     * 一轮约 {@code ceil(2109 / budget)} tick。</p>
     */
    public Slice nextReconcileSlice(int budget) {
        int total = VoidErosionSphere.cellCount();
        int width = Math.max(1, budget);
        int from = Math.min(this.reconcileCursor, total);
        int to = Math.min(total, from + width);
        return new Slice(from, to);
    }

    /** 推进巡检游标；走到末尾自动回到 0（下一轮从头开始）。 */
    public void advanceReconcile(int to) {
        int total = VoidErosionSphere.cellCount();
        this.reconcileCursor = to >= total ? 0 : Math.max(0, to);
    }

    /** 停服/异常兜底：把状态直接收尾，不再尝试任何方块操作。 */
    public void forceFinish() {
        this.stage = Stage.FINISHED;
    }

    @Override
    public String toString() {
        return "VoidErosionFieldState{" + this.stage
                + ", expand=" + this.nextExpandLayer + "/" + VoidErosionSphere.LAYER_COUNT
                + ", retract=" + this.nextRetractStep + "/" + VoidErosionSphere.LAYER_COUNT
                + ", owned=" + this.ownedCount()
                + ", converted=" + this.converted + ", restored=" + this.restored + "}";
    }
}
