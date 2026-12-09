package dev.voidcore.armor.erosion;

import dev.voidcore.logic.VoidErosionFieldState;
import dev.voidcore.logic.VoidErosionRules;
import dev.voidcore.logic.VoidErosionSphere;
import dev.voidcore.registry.ModBlocks;
import dev.voidcore.world.VoidTerrain;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

/**
 * 一个虚空侵蚀领域的<b>服务端状态</b>（只允许服务端主线程访问）。
 *
 * <h2>从「一次性脉冲」升级为「可持续维持的领域」</h2>
 *
 * <p>旧语义是「16 tick 打完即出队，地形永久留成虚空」。新语义是三阶段领域：</p>
 * <ol>
 *   <li>{@code EXPANDING} —— 从内到外，<b>半径每 2 tick 加 1 格</b>，半径 8 共 16 tick；</li>
 *   <li>{@code MAINTAINING} —— 球体完整展开后<b>保持半径 8</b>，每 tick 扣 1 颗虚空结晶。
 *       <b>不</b>在展开完成时出队；</li>
 *   <li>{@code RETRACTING} —— 再按 R、或本 tick 付不出晶体时，<b>从最外层往中心</b>
 *       每 2 tick 收回一层，调用 {@link VoidTerrain#restore(ServerLevel, BlockPos, boolean)}
 *       恢复原始快照；全部收回完成才从 ACTIVE 出队。</li>
 * </ol>
 *
 * <p>所有「该哪一 tick 做哪一层」「该不该扣费」的判断都在
 * {@link VoidErosionFieldState}（纯 JDK、可单测），本类只负责<b>读写方块</b>与
 * <b>找在线玩家</b>。这样时间表一旦被改坏，JUnit 先红，不必上机试。</p>
 *
 * <h2>为什么每 tick 至多一层</h2>
 *
 * <p>与旧实现一致：即使服务端卡顿导致 gameTime 一次跳过多 tick，本 tick 也只做<b>当前</b>
 * 那层，下一层仍然要等它自己的 tick 窗口。扩张与收回都遵守这条，
 * 所以视觉节奏（每 2 tick 一格）永不被卡顿压扁。</p>
 *
 * <h2>归属位图：为什么必须有</h2>
 *
 * <p>{@link VoidTerrain#convert} 会把目标格的原方块状态写进区块的
 * {@code ModAttachments.VOID_TERRAIN} 快照。若对一个<b>已经是 {@code void_space}</b>
 * 的格再调一次 convert，写进快照的「原件」就是虚空块本身 —— 那一格
 * <b>永久不可还原</b>。这是整个特性里唯一会造成不可逆世界损坏的路径。
 * 现有扩张靠「每格恰好碰一次」侥幸避开，但维持期巡检、领域重叠、球覆盖手杖造的虚空
 * 这三种情况都会破掉这个前提。对策是两条：</p>
 * <ul>
 *   <li>convert 之前先判「已是 void_space」→ 跳过（{@link VoidErosionRules#shouldSkipConvert}）；</li>
 *   <li>用一个 {@code BitSet}（包围盒 17³ = 4913 位 ≈ 614 字节）记录<b>本领域亲手转化的格</b>，
 *       收回时只还自己那批，绝不还手杖/其他领域造的虚空。</li>
 * </ul>
 *
 * <h2>为什么球心在构造时定死、玩家只用 UUID</h2>
 *
 * <p>球心取「服务端按下按键那一刻读到的 {@code blockPosition()}」，之后不跟随玩家；
 * 而维持期需要每 tick 找玩家扣费，所以只存 {@link UUID} 并在每 tick
 * {@code server.getPlayerList().getPlayer(uuid)} <b>现查</b>：
 * 死亡走 {@code PlayerEvent.Clone} 会换实体、换维度会重建实体，
 * 任何缓存的 {@code ServerPlayer} 都会失效，而「向失效实体扣物品」不报错、
 * 只是静默扣不到。
 */
public final class VoidErosionPulse {

    /**
     * 维持期每个 tick 的 presence 巡检预算（格）。
     *
     * <p>一次巡检只扫球内 2109 格中的一段，约 12 tick 走完一轮 ——
     * <b>不做全服/全球扫描</b>，也不为领域申请区块强制加载票据。</p>
     */
    private static final int RECONCILE_BUDGET = 192;

    /** 「收回受阻」告警的最小间隔（tick）：既能让运维看到，又不至于每 tick 刷屏。 */
    private static final long BLOCKED_WARN_TICKS = 100L;

    private final UUID owner;
    private final ResourceKey<Level> dimension;
    private final BlockPos center;

    /** 纯逻辑状态机（阶段 / 层游标 / 归属位图 / 付费 tick 标记）。 */
    private final VoidErosionFieldState state;

    /** 越界坐标计数（诊断用）。 */
    private int skipped;

    /** 巡检发现「应是虚空却不是虚空」并补回的格数（诊断用）。 */
    private int healed;

    /** 上一次收回步骤里等重试的格数（诊断用）。 */
    private int deferredThisStep;

    /** 上一次「收回受阻」告警的 gameTime（{@code -1} 表示当前没有受阻）。 */
    private long blockedSince = -1L;

    /** 发起者已离线/已死/换维：领域不再能维持，交由 tick 转入收回。 */
    private boolean ownerDetached;

    /**
     * 收回的<b>起因</b>（只影响提示文案，不影响状态机）。
     *
     * <p>四种起因走<b>同一条</b>收回路径 —— 「缺晶」「失主」「停服」都不写第二套出队分支，
     * 否则迟早漂移成「缺晶了就静默丢状态、半个洞留在世界里」。</p>
     */
    public enum RetractCause {
        /** 玩家又按了一次 R。 */
        PLAYER,
        /** 本 tick 付不出虚空结晶。 */
        OUT_OF_CRYSTAL,
        /** 发起者离线 / 死亡 / 换维度 / 卸下头盔（整套失效）。 */
        OWNER_GONE,
        /** 服务器停止，尽力一次性收完。 */
        SHUTDOWN
    }

    private RetractCause retractCause = RetractCause.PLAYER;

    public VoidErosionPulse(UUID owner, ResourceKey<Level> dimension, BlockPos center, long gameTime) {
        this.owner = owner;
        this.dimension = dimension;
        this.center = center.immutable();
        this.state = new VoidErosionFieldState(gameTime);
    }

    public UUID owner() {
        return this.owner;
    }

    public ResourceKey<Level> dimension() {
        return this.dimension;
    }

    public BlockPos center() {
        return this.center;
    }

    public VoidErosionFieldState state() {
        return this.state;
    }

    public VoidErosionFieldState.Stage stage() {
        return this.state.stage();
    }

    /** 已完成的层数（{@link VoidErosionSphere#LAYER_COUNT} 表示全部展开）。 */
    public int layer() {
        return this.state.nextExpandLayer();
    }

    public boolean finished() {
        return this.state.finished();
    }

    public boolean isMaintaining() {
        return this.state.stage() == VoidErosionFieldState.Stage.MAINTAINING;
    }

    public boolean isRetracting() {
        return this.state.stage() == VoidErosionFieldState.Stage.RETRACTING;
    }

    public int converted() {
        return this.state.converted();
    }

    public int restored() {
        return this.state.restored();
    }

    /** 仍属于本领域、尚未还原的格数。 */
    public int ownedCount() {
        return this.state.ownedCount();
    }

    public int skipped() {
        return this.skipped;
    }

    public int healed() {
        return this.healed;
    }

    /** 上一次收回步骤里等重试（被占位/暂不可还）的格数。 */
    public int deferredThisStep() {
        return this.deferredThisStep;
    }

    /** 因不再可还而放弃归属的格数。 */
    public int abandoned() {
        return this.state.abandoned();
    }

    /**
     * 请求开始收回（按 R / 生命周期清理都走这条）。
     *
     * @param cause 收回起因（只影响提示文案）
     * @return 本次调用是否真的把状态切到了收回
     */
    public boolean requestRetract(long gameTime, RetractCause cause) {
        boolean switched = this.state.beginRetract(gameTime);
        if (switched) {
            this.retractCause = cause;
        }
        return switched;
    }

    /** 收回起因（诊断/提示文案用）。 */
    public RetractCause retractCause() {
        return this.retractCause;
    }

    /** 标记发起者已不可用（离线/死亡/换维/卸下头盔）：下一 tick 起不再维持。 */
    public void detachOwner() {
        this.ownerDetached = true;
    }

    public boolean ownerDetached() {
        return this.ownerDetached;
    }

    /**
     * 推进一个 tick：<b>至多处理一层</b>，且整层在本次调用内做完。
     *
     * <p>顺序刻意是「先转阶段、再付费、最后动方块」：</p>
     * <ol>
     *   <li>失主（离线/死亡/换维/卸装备）→ 立刻转收回，本 tick 不动方块；</li>
     *   <li>扩张/维持 → 付不出 1 颗结晶 → 转收回（与主动收回同一条路径，
     *       不写第二套「缺晶即出队」的分支）；</li>
     *   <li>按阶段推进：扩张一层 / 维持（巡检巡检切片）/ 收回一层。</li>
     * </ol>
     *
     * @param level  领域所属维度；必须与构造时的 {@link #dimension} 一致
     * @param purse  付费来源（创造免耗由 {@link VoidErosionRules#pay} 统一处理）；
     *               {@code null} 表示付不出
     * @param gameTime 当前游戏时刻
     * @return 本次调用是否让领域结束（全部收回完成，可以出队）
     */
    public boolean tick(ServerLevel level, long gameTime, @Nullable VoidErosionRules.Purse purse) {
        if (this.state.finished()) {
            return true;
        }
        if (!level.dimension().equals(this.dimension)) {
            // 维度对不上（换维后没清掉的残留）：不在错误的世界里改方块，直接收尾。
            this.state.forceFinish();
            return true;
        }

        // ① 失主：领域还能还原，但不能再维持。先切收回，本 tick 不动方块。
        if (this.ownerDetached && this.state.paying()) {
            this.requestRetract(gameTime, RetractCause.OWNER_GONE);
        }

        switch (this.state.stage()) {
            case EXPANDING, MAINTAINING -> {
                // ② 每 tick 一颗（扩张与维持都算）：付不出就转收回。
                if (this.state.needsPayment(gameTime)) {
                    if (VoidErosionRules.pay(purse)) {
                        this.state.markPaid(gameTime);
                    } else if (VoidErosionRules.mustRetractOnPaymentFailure()) {
                        this.requestRetract(gameTime, RetractCause.OUT_OF_CRYSTAL);
                        return false;
                    }
                }
                if (this.state.stage() == VoidErosionFieldState.Stage.EXPANDING) {
                    this.tickExpand(level, gameTime);
                } else {
                    this.tickMaintain(level, gameTime);
                }
            }
            case RETRACTING -> this.tickRetract(level, gameTime);
            case FINISHED -> {
                return true;
            }
        }
        return this.state.finished();
    }

    /** 扩张：本 tick 若轮到某层，就把整层做完（并显式跳过非本方/已是虚空的格）。 */
    private void tickExpand(ServerLevel level, long gameTime) {
        int layer = this.state.pendingExpandLayer(gameTime);
        if (layer < 0) {
            return;
        }
        int size = VoidErosionSphere.layerSize(layer);
        for (int index = 0; index < size; index++) {
            int dx = VoidErosionSphere.offsetX(layer, index);
            int dy = VoidErosionSphere.offsetY(layer, index);
            int dz = VoidErosionSphere.offsetZ(layer, index);
            BlockPos targetPos = this.center.offset(dx, dy, dz);

            // 超出世界高度的坐标略过：不进 convert，也不计入转化数。
            if (!level.isInWorldBounds(targetPos)) {
                this.skipped++;
                continue;
            }
            this.convertIfSafe(level, targetPos, dx, dy, dz);
        }
        this.state.completeExpandLayer();
    }

    /**
     * 维持：半径保持 8，做一次 presence 巡检切片。
     *
     * <p>半径<b>不</b>再扩张也不再缩小，所以这里只处理两种格：</p>
     * <ul>
     *   <li>已经是虚空 → 什么都不做。尤其<b>绝不能</b>再走 {@code convert}
     *       （会把虚空本身写进快照，那格永久不可还原）；</li>
     *   <li>本领域<b>拥有</b>但已不是虚空（被玩家填回去、被爆炸替换、被水冲走）→
     *       用 {@link VoidTerrain#reinstateVoid} 补回虚空。它<b>只写方块、不碰快照</b>，
     *       所以原件记录仍是最初那一份，收回时能正确还原。</li>
     * </ul>
     *
     * <p><b>为什么不能用 {@link #convertIfSafe}</b>：它的第一道判定就是
     * {@code shouldSkipConvert(..., owned=true)} —— 对「自己拥有」的格必然返回跳过。
     * 那条规则是为<b>扩张</b>期设计的（扩张时自己拥有 = 已经转化过，不必重转），
     * 但维持期巡检要的正好相反：补回被人填掉的自家格。
     * 借用扩张的判定会让巡检变成纯空转（healed 恒不增加）。</p>
     *
     * <p>不属于本领域的格一律不碰 —— 那是别人的地形，抢过来就是覆盖别人的快照。</p>
     *
     * <p>中心区块未加载时静默空转是常态（玩家走远），不申请强制加载票据；
     * 扣费依旧发生，这是「维持」的直接语义。</p>
     */
    private void tickMaintain(ServerLevel level, long gameTime) {
        VoidErosionFieldState.Slice slice = this.state.nextReconcileSlice(RECONCILE_BUDGET);
        for (int flat = slice.from(); flat < slice.to(); flat++) {
            int dx = VoidErosionSphere.cellX(flat);
            int dy = VoidErosionSphere.cellY(flat);
            int dz = VoidErosionSphere.cellZ(flat);
            BlockPos pos = this.center.offset(dx, dy, dz);
            if (!level.isInWorldBounds(pos)) {
                continue;
            }
            // 已经是虚空 → 什么都不做（尤其不能再 convert，快照会被覆盖成虚空）。
            if (level.getBlockState(pos).is(ModBlocks.VOID_SPACE.get())) {
                continue;
            }
            if (!this.state.owns(dx, dy, dz)) {
                // 不是自己的格：别人的地形不动（也不抢归属）。
                continue;
            }
            // 自己的格被填掉了 → 补回虚空，且保留最初的原件快照。
            if (VoidTerrain.reinstateVoid(level, pos)) {
                this.healed++;
            }
        }
        this.state.advanceReconcile(slice.to());
    }

    /**
     * 收回：从最外层到中心，每 2 tick 一层。
     *
     * <p>层号由 {@link VoidErosionFieldState#pendingRetractLayer} 给出（{@code RADIUS → 0}），
     * 层内<b>反向遍历</b> {@link VoidErosionSphere#offsetX} 等：填装顺序是 x→y→z 升序，
     * 反向遍历正好得到「自上而下」还原。若自下而上，砂砾、铁轨、火把这类
     * 需支撑/受重力的方块会在还原瞬间崩塌或 {@code canSurvive} 失败，留下无法还原的洞。</p>
     *
     * <h2>还原失败的格必须重试，不能当收完</h2>
     *
     * <p>{@code VoidTerrain.restore} 在格内有实体（{@code !isUnobstructed}）、
     * 或原方块此刻 {@code !canSurvive} 时拒绝还原，而它只返回一个 {@code boolean}。
     * 若「失败就当收完」，那些格会被永久留在虚空里 —— 正是本特性最严重的后果。
     * 所以这里用 {@link VoidErosionRules#decideRestore} 分四类记账：</p>
     * <ul>
     *   <li>{@code SKIP} —— 不是本领域的格，不碰；</li>
     *   <li>{@code ABANDON} —— 已不是虚空块，本领域无物可还，放弃归属；</li>
     *   <li>{@code RETRY} —— <b>留在待收回集合里</b>，每 tick 再试；</li>
     *   <li>{@code DONE} —— 核销归属。</li>
     * </ul>
     *
     * <h2>为什么失败也要让游标前进（否则会死锁）</h2>
     *
     * <p>外层格的原件可能<b>依赖内层格提供支撑</b>：火把/铁轨要下方或侧面有方块、
     * 砂砾要下方有支撑。外层那个火把因内层还是虚空而 {@code canSurvive} 失败时，
     * 若游标停在原地等它成功，内层那条支撑就永远轮不到还原 —— 外层因此<b>永远</b>还不上。
     * 收回彻底卡死，整个球永久留在世界里。</p>
     *
     * <p>所以时间表是硬的：<b>每个 shell 到点就处理，处理完就前进</b>（不论这一步有没有
     * 失败格）。失败的格继续留在归属位图里、继续享受冻结/伤害抑制，
     * 由 {@link #retryPending} 每 tick 重试。九步走完后仍停在 RETRACTING，
     * 直到 {@link VoidErosionFieldState#tryFinishRetract()} 确认
     * <b>已无待还格</b>才 FINISHED 出队。</p>
     */
    private void tickRetract(ServerLevel level, long gameTime) {
        int layer = this.state.pendingRetractLayer(gameTime);
        if (layer >= 0) {
            int size = VoidErosionSphere.layerSize(layer);
            int deferred = 0;
            for (int index = size - 1; index >= 0; index--) {
                int dx = VoidErosionSphere.offsetX(layer, index);
                int dy = VoidErosionSphere.offsetY(layer, index);
                int dz = VoidErosionSphere.offsetZ(layer, index);

                // 只还自己转化的格：手杖与其他领域造的虚空一律不碰。
                if (!this.state.owns(dx, dy, dz)) {
                    continue;
                }
                BlockPos pos = this.center.offset(dx, dy, dz);
                if (!level.isInWorldBounds(pos)) {
                    this.skipped++;
                    // 界外坐标永远还不成：放弃归属，否则领域永远收不完。
                    this.state.abandonOwnership(dx, dy, dz);
                    continue;
                }
                if (this.restoreOne(level, pos, dx, dy, dz)
                        == VoidErosionRules.RestoreDecision.RETRY) {
                    deferred++;
                }
            }
            // ★ 无条件推进：本步处理完就轮到下一层（外→内），不因失败格停摆。
            this.state.completeRetractStep();
            this.deferredThisStep = deferred;
            if (deferred > 0) {
                this.noteBlocked(gameTime, deferred);
            }
        }

        // 每个 tick 都重试所有等还原的格（含还在等自己那一层的、以及已处理过但失败的）。
        // 每 tick 一次而不是每 2 tick：占位实体一走开就能立刻补上。
        this.retryPending(level);

        // 九步走完且已无待还格 → 才允许收尾（出队）。否则继续留在 ACTIVE 里重试。
        if (this.state.ownedCount() == 0) {
            this.blockedSince = -1L;
        }
        this.state.tryFinishRetract();
    }

    /**
     * 长时无法还原的<b>节流告警</b>（一次，不刷屏）。
     *
     * <p>重试是必须的（放弃就等于留洞），但「一直还不上」必须能被运维看到：
     * 典型原因是某个需支撑方块的原件此刻 {@code canSurvive} 失败、
     * 或实体长期站在格内。这里每 {@link #BLOCKED_WARN_TICKS} tick 最多记一条，
     * 并带上卡住的格数与领域摘要。</p>
     */
    private void noteBlocked(long gameTime, int deferred) {
        if (this.blockedSince < 0L) {
            this.blockedSince = gameTime;
            return;
        }
        if (gameTime - this.blockedSince < BLOCKED_WARN_TICKS) {
            return;
        }
        this.blockedSince = gameTime;
        dev.voidcore.VoidCore.LOGGER.warn(
                "[voidcore] 侵蚀领域收回受阻已达 {} tick：{} 格仍无法还原（实体占位或原方块暂不可放置），继续重试：{}",
                BLOCKED_WARN_TICKS, deferred, this);
    }

    /**
     * 重试所有「等还原」的格。
     *
     * <p>待收回格就是归属位图里仍为 {@code true} 的格 —— 它天然只包含
     * 「本领域转化过、且还没还原成功」的格，不需要第二份队列。</p>
     *
     * <h2>为什么从最内层往外扫</h2>
     *
     * <p>这是解除「外层依赖内层支撑」那类失败的关键顺序。外层一个火把／铁轨的原件
     * 需要下方或侧面的方块存在才能 {@code canSurvive}；那条支撑在内层，
     * 而且它自己也还没还原。若本轮重试仍从外层开始，火把先试一次 → 照样失败，
     * 支撑才在后半段被还上，于是这个火把要再等一整轮。</p>
     *
     * <p>从球心往外扫，同一轮里内层支撑先归位、外层依赖者后尝试，一次就成。
     * 顺序只影响「多久还原好」，不影响正确性（每格都独立判定）。</p>
     */
    private void retryPending(ServerLevel level) {
        if (this.state.ownedCount() == 0) {
            return;
        }
        // 只在收回阶段重试；扩张/维持期没有待还格。
        if (!this.state.retracting()) {
            return;
        }
        // 内层 → 外层：层 0 起，层内索引正序（与 fill 顺序一致）。
        for (int layer = 0; layer < VoidErosionSphere.LAYER_COUNT; layer++) {
            int size = VoidErosionSphere.layerSize(layer);
            for (int index = 0; index < size; index++) {
                int dx = VoidErosionSphere.offsetX(layer, index);
                int dy = VoidErosionSphere.offsetY(layer, index);
                int dz = VoidErosionSphere.offsetZ(layer, index);
                if (!this.state.owns(dx, dy, dz)) {
                    continue;
                }
                BlockPos pos = this.center.offset(dx, dy, dz);
                if (!level.isInWorldBounds(pos)) {
                    this.state.abandonOwnership(dx, dy, dz);
                    continue;
                }
                this.restoreOne(level, pos, dx, dy, dz);
            }
        }
    }

    /** 还原一格并按其结论记账。 */
    private VoidErosionRules.RestoreDecision restoreOne(ServerLevel level, BlockPos pos,
                                                        int dx, int dy, int dz) {
        boolean stillVoid = level.getBlockState(pos).is(ModBlocks.VOID_SPACE.get());
        boolean restored = stillVoid && VoidTerrain.restore(level, pos, false);
        VoidErosionRules.RestoreDecision decision =
                VoidErosionRules.decideRestore(true, stillVoid, restored);
        switch (decision) {
            case DONE -> this.state.markRestored(dx, dy, dz);
            case ABANDON -> this.state.abandonOwnership(dx, dy, dz);
            case RETRY, SKIP -> {
                // RETRY：留在待收回集合里，下一 tick 再来。
                // SKIP：调用方已保证只处理自己的格，这里不会出现。
            }
        }
        return decision;
    }

    /**
     * 安全转化一格：<b>已是虚空就跳过</b>（否则 convert 会把虚空本身写进快照，
     * 那一格永久不可还原），成功则记归属。
     */
    private void convertIfSafe(ServerLevel level, BlockPos pos, int dx, int dy, int dz) {
        boolean alreadyVoid = level.getBlockState(pos).is(ModBlocks.VOID_SPACE.get());
        if (VoidErosionRules.shouldSkipConvert(alreadyVoid, this.state.owns(dx, dy, dz))) {
            return;
        }
        if (VoidTerrain.convert(level, pos)) {
            this.state.markOwned(dx, dy, dz);
        }
    }

    /**
     * 停服<b>前</b>的尽力一次性收回：忽略「每 2 tick 一层」的节奏，从最外层到中心一次走完。
     *
     * <p><b>调用者必须在 {@code ServerStoppingEvent} 里调它</b>（世界仍可用、随后的
     * {@code saveAllChunks} 会把还原落盘），不能在 {@code ServerStoppedEvent} 里调 ——
     * 那时 {@code ServerLevel} 已 close，写入不会被保存，而且访问已关闭的 level
     * 属于未定义行为。详见 {@code VoidErosionEvents} 的类注释。</p>
     *
     * <p>停服后没有「未来 tick」可以推进，所以节奏在这里必须让位于「别留洞」。
     * 仍然是外→内、仍然只还自己转化的格；走完后再补<b>两轮内→外</b>重扫，
     * 让「外层依赖内层支撑」的那批格（火把/铁轨/砂砾）在支撑归位后能补上。
     * 仍还不成的格如实记账，交回调用方。</p>
     *
     * @return 收不回来的格数（0 表示全部还原）
     */
    public int retractImmediately(ServerLevel level) {
        if (this.state.finished()) {
            return this.state.ownedCount();
        }
        if (!level.dimension().equals(this.dimension)) {
            this.state.forceFinish();
            return this.state.ownedCount();
        }
        this.requestRetract(level.getGameTime(), RetractCause.SHUTDOWN);

        for (int step = 0; step < VoidErosionSphere.retractSteps(); step++) {
            int layer = VoidErosionSphere.retractLayerAt(step);
            int size = VoidErosionSphere.layerSize(layer);
            for (int index = size - 1; index >= 0; index--) {
                int dx = VoidErosionSphere.offsetX(layer, index);
                int dy = VoidErosionSphere.offsetY(layer, index);
                int dz = VoidErosionSphere.offsetZ(layer, index);
                if (!this.state.owns(dx, dy, dz)) {
                    continue;
                }
                BlockPos pos = this.center.offset(dx, dy, dz);
                if (!level.isInWorldBounds(pos)) {
                    this.state.abandonOwnership(dx, dy, dz);
                    continue;
                }
                this.restoreOne(level, pos, dx, dy, dz);
            }
        }
        // 内层 → 外层再扫两轮：外层的支撑型原件此时才可能 canSurvive。
        for (int pass = 0; pass < 2; pass++) {
            this.retryPending(level);
        }
        // 停服时没有更多 tick 可重试：把仍等还原的格数如实交回调用方记账。
        this.state.forceFinish();
        return this.state.ownedCount();
    }

    /** 是否由该玩家发起。 */
    public boolean belongsTo(@Nullable UUID playerId) {
        return this.owner.equals(playerId);
    }

    /**
     * 这个绝对坐标是否属于「本领域正在收回、因而要抑制冻结/伤害」的格。
     *
     * <p>供 {@code VoidSpaceBlock#entityInside} 每 tick 判定用。判定链：</p>
     * <ol>
     *   <li><b>维度必须一致</b>（{@link ResourceKey} 相等）—— 见下方「为什么必须带维度」；</li>
     *   <li>本领域必须已进入收回（扩张/维持期照旧冻结与伤害）；</li>
     *   <li>坐标必须落在本领域的球心包围盒内（先做便宜的 AABB 短路，
     *       避免每个被踩到的虚空格都去查位图）；</li>
     *   <li>该格必须<b>由本领域亲手转化</b>（手杖/其他领域造的虚空不放开）。</li>
     * </ol>
     *
     * <h2>为什么必须带维度（不能只比坐标）</h2>
     *
     * <p>方块坐标是<b>每维度独立</b>的：主世界和新世界的 {@code (100, 64, 100)} 是两个
     * 完全不同的位置，{@code BlockPos} 本身<b>不含维度信息</b>。若只按坐标匹配，
     * 一个在 Nether {@code (100,64,100)} 收回中的领域，会让主世界同一坐标的虚空格
     * 也解除冻结与伤害 —— 那是另一名玩家正在正常使用的杀伤区，
     * 于是出现「同一坐标偶发失效」这种极难复现的 bug（取决于另一维度有没有人在收领域）。</p>
     *
     * <p>所以两个入口都必须带维度：脉冲侧收 {@link ResourceKey}，服务端侧收
     * {@code ServerLevel}（调用方 {@code entityInside} 手里本来就有）。</p>
     *
     * @param dimension 调用方所在维度
     * @param pos       待判定的方块坐标
     */
    public boolean suppressesEffectAt(ResourceKey<Level> dimension, BlockPos pos) {
        boolean sameDimension = this.dimension.equals(dimension);
        // 先做两个便宜的短路（阶段 + 维度），再算坐标差与位图。
        if (!this.state.retracting() || !sameDimension) {
            return false;
        }
        int dx = pos.getX() - this.center.getX();
        int dy = pos.getY() - this.center.getY();
        int dz = pos.getZ() - this.center.getZ();
        boolean inBox = dx >= -VoidErosionSphere.RADIUS && dx <= VoidErosionSphere.RADIUS
                && dy >= -VoidErosionSphere.RADIUS && dy <= VoidErosionSphere.RADIUS
                && dz >= -VoidErosionSphere.RADIUS && dz <= VoidErosionSphere.RADIUS;
        boolean owned = inBox && this.state.owns(dx, dy, dz);
        // 判定口径的唯一真相在 VoidErosionRules（纯逻辑、可单测）。
        return VoidErosionRules.suppressEffect(this.state.retracting(), sameDimension, owned);
    }

    /** 供诊断：领域半径。 */
    public static int radius() {
        return VoidErosionSphere.RADIUS;
    }

    /** 供诊断：本领域要处理的总格数（半径 8 球的整数格数）。 */
    public static int totalBlocks() {
        return VoidErosionSphere.TOTAL_BLOCKS;
    }

    /** 供诊断：扩张完成所需的总 tick 数（16）。 */
    public static int totalTicks() {
        return VoidErosionSphere.TOTAL_TICKS;
    }

    /** 供诊断：每 tick 的维持费用（1 颗虚空结晶，口径固定）。 */
    public static int crystalsPerTick() {
        return VoidErosionRules.CRYSTALS_PER_TICK;
    }

    @Override
    public String toString() {
        return "VoidErosionPulse{" + this.owner + " @ " + this.center + " in " + this.dimension.location()
                + ", " + this.state
                + ", healed=" + this.healed + ", skipped=" + this.skipped
                + ", detached=" + this.ownerDetached + "}";
    }
}
