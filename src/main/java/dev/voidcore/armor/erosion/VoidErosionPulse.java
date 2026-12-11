package dev.voidcore.armor.erosion;

import dev.voidcore.VoidCore;
import dev.voidcore.block.VoidSpaceBlock;
import dev.voidcore.logic.VoidErosionBudget;
import dev.voidcore.logic.VoidErosionExposure;
import dev.voidcore.logic.VoidErosionFieldState;
import dev.voidcore.logic.VoidErosionRules;
import dev.voidcore.logic.VoidSphereGeometry;
import dev.voidcore.registry.ModBlocks;
import dev.voidcore.world.VoidTerrain;
import java.util.BitSet;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 一个虚空侵蚀领域的<b>服务端状态</b>（只允许服务端主线程访问）。
 *
 * <h2>三阶段 + 预算游标（2026-12 改造）</h2>
 *
 * <ol>
 *   <li>{@code EXPANDING} —— 从内到外逐层转化。<b>每 tick 至多 2000 格、至多一层</b>，
 *       内层（≤1970 格）恒 1 tick 完成，外层摊成 2~5 tick；</li>
 *   <li>{@code MAINTAINING} —— 球体完整展开后保持半径，每 tick 扣 1 颗虚空结晶；</li>
 *   <li>{@code RETRACTING} —— 外→内逐层收回，用<b>同一套</b>游标（不另设 2 tick 下限）。</li>
 * </ol>
 *
 * <p>「该哪一 tick 做哪一层」「该不该扣费」全部在 {@link VoidErosionFieldState} 与
 * {@link VoidErosionBudget}（纯 JDK、可单测）里，本类只负责<b>读写方块</b>与<b>找在线玩家</b>。</p>
 *
 * <h2>★ 需求①「表面可站立」：原始实心度快照</h2>
 *
 * <p>只转化「六邻域全实心」的格，于是暴露的地面/墙面/天花板全部保留，玩家站得住。
 * 但如果对着<b>当前世界状态</b>判，会踩一个必然发生的死锁：</p>
 *
 * <ol>
 *   <li>扩张是<b>内→外</b>的；</li>
 *   <li>处理层 3 时，它的内邻（层 2）<b>已经被我们转成 {@code void_space}</b>；</li>
 *   <li>而 {@code void_space} 的 {@code canOcclude()} 是 {@code false}；</li>
 *   <li>于是层 3 的每一格都「有一个面暴露」→ 整层保留 → <b>球永远挖不出东西</b>。</li>
 * </ol>
 *
 * <p>解法：维护两个 {@link BitSet}（{@code solidKnown} / {@code solidValue}），
 * <b>任何格在被转化之前，先把它的实心度写进快照，此后永不重读</b>。
 * 内层格在自己的 tick 里已经写过，所以外层读到的永远是转化<b>之前</b>的原始值 ——
 * 顺序不变量成立。</p>
 *
 * <p>成本：每格只在「首次被自己或邻格看到」时读一次，均摊 ≈ 1.0–1.2 次
 * {@code getBlockState} / 格；不是 7 次。半径 28 全程约 11 万次读取，
 * 摊到 67 tick 里每 tick ~1700 次，远低于预算上限。</p>
 *
 * <h2>★ 需求④「收回瞬间消失」：重试范围限定在已扫层</h2>
 *
 * <p>旧实现每 tick <b>无条件</b>调 {@code retryPending}，而它扫<b>全部层</b>。
 * 于是收回第 0 步刚处理完最外层，同一 tick 就把层 0..N 的归属格全还掉 → 整片瞬间消失。</p>
 *
 * <p>修复：{@code retryPending(level, floor, top)} 只重试
 * {@code [state.retractSweptFloor(), layerCount−1]} 区间内的层，且<b>保持内层→外层的扫描顺序</b>
 * （外层火把/铁轨的原件依赖内层支撑，反过来扫会让它们每轮都失败）。
 * 唯一允许全量重试的调用点是 {@link #retractImmediately}（停服，那里没有未来 tick）。</p>
 *
 * <h2>为什么球心在构造时定死、玩家只用 UUID</h2>
 *
 * <p>球心取「服务端按下按键那一刻读到的 {@code blockPosition()}」，之后不跟随玩家；
 * 而维持期需要每 tick 找玩家扣费，所以只存 {@link UUID} 并在每 tick
 * {@code server.getPlayerList().getPlayer(uuid)} <b>现查</b>：
 * 死亡走 {@code PlayerEvent.Clone} 会换实体、换维度会重建实体，
 * 任何缓存的 {@code ServerPlayer} 都会失效，而「向失效实体扣物品」不报错、只是静默扣不到。</p>
 */
public final class VoidErosionPulse {

    /** 「收回受阻」告警的最小间隔（tick）：既能让运维看到，又不至于每 tick 刷屏。 */
    private static final long BLOCKED_WARN_TICKS = 100L;

    /**
     * 六邻域方向表（顺序固定：负X、正X、负Y、正Y、负Z、正Z）。
     *
     * <p>与 {@link VoidErosionExposure#isEnclosed} 的六个参数<b>逐位对应</b>，
     * 顺序写错会让「地板/天花板」判反 —— 这里用 {@link Direction} 常量而不是裸偏移，
     * 免得手算 {@code (±1,0,0)} 写错一个符号。</p>
     */
    private static final Direction[] NEIGHBOURS = {
            Direction.WEST, Direction.EAST,
            Direction.DOWN, Direction.UP,
            Direction.NORTH, Direction.SOUTH
    };

    private final UUID owner;
    private final ResourceKey<Level> dimension;
    private final BlockPos center;

    /** 纯逻辑状态机（阶段 / 两个游标 / 归属位图 / 付费 tick 标记）。 */
    private final VoidErosionFieldState state;

    /**
     * ★ 原始实心度快照：这一格的实心度是否<b>已读过</b>。
     *
     * <p>与 {@link #solidValue} 配对使用，位宽 = 包围盒格数（最大 205379 位 ≈ 25.1 KB）。
     * 一旦写入永不重读 —— 这正是「内层已变虚空、外层仍读到原始实心」的关键。</p>
     */
    private final BitSet solidKnown;

    /** ★ 原始实心度快照的值（与 {@link #solidKnown} 同下标）。 */
    private final BitSet solidValue;

    /** 因区块未加载而跳过的格数（诊断；<b>不记 owned</b>，记了也还不了）。 */
    private int skippedUnloaded;

    /** 因越界而跳过的格数（诊断）。 */
    private int skippedOutOfWorld;

    /** 因区块未加载而无法收回、留给下一 tick 重试的格数（诊断）。 */
    private int skippedRetract;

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

    /**
     * @param owner     发起者
     * @param dimension 领域所属维度
     * @param center    球心（服务端读到的玩家位置）
     * @param geometry  几何（由头盔上的侵蚀模块数量推导）
     * @param gameTime  启动的 gameTime
     */
    public VoidErosionPulse(UUID owner, ResourceKey<Level> dimension, BlockPos center,
                            VoidSphereGeometry geometry, long gameTime) {
        this.owner = owner;
        this.dimension = dimension;
        this.center = center.immutable();
        this.state = new VoidErosionFieldState(geometry, gameTime);
        this.solidKnown = new BitSet(geometry.boxCells());
        this.solidValue = new BitSet(geometry.boxCells());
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

    /** 本领域的几何（半径的唯一来源）。 */
    public VoidSphereGeometry geometry() {
        return this.state.geometry();
    }

    /** 有效半径（16/20/24/28）——玩家感受到的半径，雾距也用它。 */
    public int effectiveRadius() {
        return this.state.geometry().radius();
    }

    /** 参数半径（17/21/25/29）——枚举几何用的半径。 */
    public int parameterRadius() {
        return this.state.geometry().parameterRadius();
    }

    /** 已完成的扩张层数。 */
    public int layer() {
        return this.state.geometry().layerCount() - this.state.currentExpandLayer();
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

    /** 因区块未加载而跳过的转化格数（诊断）。 */
    public int skippedUnloaded() {
        return this.skippedUnloaded;
    }

    /** 因越界而跳过的格数（诊断）。 */
    public int skippedOutOfWorld() {
        return this.skippedOutOfWorld;
    }

    /** 因区块未加载而暂缓收回的格数（诊断）。 */
    public int skippedRetract() {
        return this.skippedRetract;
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
     * 推进一个 tick：<b>至多一层、至多 2000 格</b>。
     *
     * <p>顺序刻意是「先转阶段、再付费、最后动方块」：</p>
     * <ol>
     *   <li>失主（离线/死亡/换维/卸装备）→ 立刻转收回，本 tick 不动方块；</li>
     *   <li>扩张/维持 → 付不出 1 颗结晶 → 转收回（与主动收回同一条路径）；</li>
     *   <li>按阶段推进：扩张一层（可能跨 tick）/ 维持巡检 / 收回一层（可能跨 tick）。</li>
     * </ol>
     *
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
                    this.tickExpand(level);
                } else {
                    this.tickMaintain(level);
                }
            }
            case RETRACTING -> this.tickRetract(level, gameTime);
            case FINISHED -> {
                return true;
            }
        }
        return this.state.finished();
    }

    // =====================================================================
    // 扩张
    // =====================================================================

    /**
     * 扩张：本 tick 处理当前层的 {@code [from, to)} 区间。
     *
     * <p>预算与「每 tick 至多一层」由 {@link VoidErosionBudget} 保证：
     * 层内没做完就下一 tick 续做同一层，做完就整 tick 结束（绝不跨层）。</p>
     */
    private void tickExpand(ServerLevel level) {
        if (this.state.stage() != VoidErosionFieldState.Stage.EXPANDING) {
            return;
        }
        VoidSphereGeometry geometry = this.state.geometry();
        int layer = this.state.currentExpandLayer();
        if (layer < 0) {
            return;
        }
        int budget = this.state.expandBudget();
        if (budget <= 0) {
            return;
        }
        int from = this.state.expandStartIndex();
        int to = from + budget;
        int size = geometry.layerSize(layer);
        int processed = 0;
        for (int index = from; index < to && index < size; index++) {
            int dx = geometry.offsetX(layer, index);
            int dy = geometry.offsetY(layer, index);
            int dz = geometry.offsetZ(layer, index);
            processExpandCell(level, geometry, dx, dy, dz);
            // ★ 预算按「访问格数」计（I2）：跳过也耗一点 —— 否则「跳过一堆」的 tick
            // 会无限拉长，而进度条（层游标）看起来像卡住。
            processed++;
        }
        this.state.advanceExpand(processed);
    }

    /** 处理扩张中的一格：判属于球内 + 实心度快照 + 六邻域包裹 → 转化并记归属。 */
    private void processExpandCell(ServerLevel level, VoidSphereGeometry geometry,
                                   int dx, int dy, int dz) {
        BlockPos pos = this.center.offset(dx, dy, dz);

        // ① 越界：永远不会有方块，跳过（不记 owned，也绝不读世界）。
        if (!level.isInWorldBounds(pos)) {
            this.skippedOutOfWorld++;
            return;
        }
        // ② 不属于保留球体（参数半径的边角）：跳过。
        if (!geometry.inside(dx, dy, dz)) {
            return;
        }

        // ③ ★ 先把本格实心度写进快照（若尚未写过），此后永不重读。
        boolean selfSolid = ensureSolid(level, geometry, dx, dy, dz);

        // ④ 已是虚空 / 已归本领域：跳过（否则 convert 会把虚空写进快照，那格永久不可还原）。
        BlockState current = level.getBlockState(pos);
        boolean alreadyVoid = isAnyVoid(current);
        boolean owned = this.state.owns(dx, dy, dz);

        // ⑤ 分类：地表层（可站立）/ 内部层（普通虚空）/ 跳过。
        //
        // ★ 上下邻域必须走快照：扩张是内→外，内层刚被转成虚空后 canOcclude() 就是 false，
        //    实时读会让外层误判「下方不再实心」，于是地表分类随扩张进度漂移。
        boolean aboveSolid = neighbourSolid(level, geometry, dx, dy, dz, Direction.UP);
        boolean belowSolid = neighbourSolid(level, geometry, dx, dy, dz, Direction.DOWN);
        VoidErosionExposure.Kind kind = VoidErosionExposure.classify(
                true, alreadyVoid, owned, selfSolid, aboveSolid, belowSolid);
        if (!VoidErosionExposure.needsWrite(kind)) {
            return;
        }

        // ⑥ 转化。地表层写可站立变体（保留碰撞箱，玩家站得住），其余写普通虚空。
        BlockState target = kind == VoidErosionExposure.Kind.STANDABLE
                ? ModBlocks.VOID_SPACE_STANDABLE.get().defaultBlockState()
                : ModBlocks.VOID_SPACE.get().defaultBlockState();
        if (VoidTerrain.convertTo(level, pos, target)) {
            this.state.markOwned(dx, dy, dz);
        } else {
            // 未加载不记 owned（记了也还不了）。其它失败（免疫方块）同样不记。
            this.skippedUnloaded++;
        }
    }

    /** 该方块状态是否是<b>任一</b>虚空变体（普通或可站立）。 */
    private static boolean isAnyVoid(BlockState state) {
        return state.is(ModBlocks.VOID_SPACE.get())
                || state.is(ModBlocks.VOID_SPACE_STANDABLE.get());
    }

    /**
     * 读一格邻域的<b>原始</b>实心度。
     *
     * <p>落在包围盒内的邻格走快照（保证读到的是转化前的值）；盒外邻格本领域永不转化，
     * 实时读是安全的（见方案 §4.2 的伪代码）。</p>
     */
    private boolean neighbourSolid(ServerLevel level, VoidSphereGeometry geometry,
                                   int dx, int dy, int dz, Direction direction) {
        int nx = dx + direction.getStepX();
        int ny = dy + direction.getStepY();
        int nz = dz + direction.getStepZ();
        // 盒内：走快照（这是「外层读到转化前值」的关键）。
        if (geometry.inBox(nx, ny, nz)) {
            return ensureSolid(level, geometry, nx, ny, nz);
        }
        // 盒外：本领域永不转化它，实时读安全。
        BlockPos neighbour = this.center.offset(nx, ny, nz);
        if (!level.isInWorldBounds(neighbour)) {
            // 越界 ⇒ 视为不实心 ⇒ 该格保留（宁可少挖，不可多挖）。
            return false;
        }
        return isSolid(level.getBlockState(neighbour));
    }

    /**
     * ★ 取某格的<b>原始</b>实心度：未读过则读一次并写入快照，此后永不重读。
     *
     * <p>这是需求①正确性的全部依赖：内层格在自己的那一步已经写过快照，
     * 所以外层读到的永远是它被转化成 {@code void_space} <b>之前</b>的值。
     * 若这里改成实时读，球会在第二层开始就整层保留（挖不动）。</p>
     */
    private boolean ensureSolid(ServerLevel level, VoidSphereGeometry geometry,
                                int dx, int dy, int dz) {
        int index = geometry.ownershipIndex(dx, dy, dz);
        if (index < 0) {
            // 不在包围盒内：无快照位可用，实时读（此时它一定是盒外邻格）。
            BlockPos pos = this.center.offset(dx, dy, dz);
            return level.isInWorldBounds(pos) && isSolid(level.getBlockState(pos));
        }
        if (this.solidKnown.get(index)) {
            return this.solidValue.get(index);
        }
        BlockPos pos = this.center.offset(dx, dy, dz);
        boolean solid = level.isInWorldBounds(pos) && isSolid(level.getBlockState(pos));
        this.solidValue.set(index, solid);
        this.solidKnown.set(index);
        return solid;
    }

    /**
     * 「这一格是否实心」的<b>唯一判据</b>。
     *
     * <p>用 {@code canOcclude()}：它是 {@code BlockStateBase} 的<b>字段缓存</b>
     * （由 {@code BlockProperties} 期算好），<b>零世界查询、零形状计算</b>。
     * 而 {@code isSolidRender} / {@code isFaceSturdy} / {@code isCollisionShapeFullBlock}
     * 都要传 {@code BlockGetter} + {@code BlockPos} 做形状求值 ——
     * 在半径 28 的近 10 万格遍历里是数量级的差别。</p>
     *
     * <p>语义正好是「这一格是否会挡住相邻格」：石头/泥土/深板岩 {@code true}；
     * 空气/水/火把/活板门 {@code false}；玻璃因 {@code noOcclusion()} 为 {@code false}
     * （玻璃后的方块看得见，不该被挖掉，符合直觉）。</p>
     *
     * <p>⚠ <b>UNVERIFIED（需实机抽验一次）</b>：{@code canOcclude()} 对
     * {@code glass / leaves / slab / water / ladder} 的实际取值未逐一方块核实。
     * 本判据刻意做成<b>单一方法</b>，实测不符时只改这一处 ——
     * 判据与调用点都不用动（这也是把 {@link VoidErosionExposure.Solidity} 抽象出来的原因）。</p>
     */
    private static boolean isSolid(BlockState state) {
        return state.canOcclude();
    }

    // =====================================================================
    // 维持
    // =====================================================================

    /**
     * 维持：半径保持，做一次 presence 巡检切片。
     *
     * <p>只处理两种格：</p>
     * <ul>
     *   <li>已经是虚空 → 什么都不做。尤其<b>绝不能</b>再走 {@code convert}
     *       （会把虚空本身写进快照，那格永久不可还原）；</li>
     *   <li>本领域<b>拥有</b>但已不是虚空（被玩家填回/被爆炸替换/被水冲走）→
     *       用 {@link VoidTerrain#reinstateVoid} 补回虚空。它<b>只写方块、不碰快照</b>，
     *       所以原件记录仍是最初那一份，收回时能正确还原。</li>
     * </ul>
     *
     * <p>不属于本领域的格一律不碰 —— 那是别人的地形，抢过来就是覆盖别人的快照。</p>
     */
    private void tickMaintain(ServerLevel level) {
        VoidSphereGeometry geometry = this.state.geometry();
        int budget = geometry.reconcileBudget();
        VoidErosionFieldState.Slice slice = this.state.nextReconcileSlice(budget);
        for (int flat = slice.from(); flat < slice.to(); flat++) {
            int dx = geometry.cellX(flat);
            int dy = geometry.cellY(flat);
            int dz = geometry.cellZ(flat);
            BlockPos pos = this.center.offset(dx, dy, dz);
            if (!level.isInWorldBounds(pos)) {
                continue;
            }
            // 已经是虚空 → 什么都不做（尤其不能再 convert，快照会被覆盖成虚空）。
            if (VoidSpaceBlock.isVoid(level.getBlockState(pos))) {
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

    // =====================================================================
    // 收回
    // =====================================================================

    /**
     * 收回：外→内逐层，用与扩张同一套预算游标。
     *
     * <h2>★ 重试范围必须限定在「已扫过的层」</h2>
     *
     * <p>旧实现每 tick 无条件扫全部层重试，导致收回第 0 步就把整片还掉（瞬间消失）。
     * 现在 {@code retryPending} 只碰 {@code [retractSweptFloor(), layerCount−1]}：
     * 未扫到的内层还有自己的正式步骤，提前还原就是 bug 本身。</p>
     *
     * <h2>为什么层内反向遍历</h2>
     *
     * <p>填装顺序是 x→y→z 升序，{@code retractStartIndex()} 从层内末尾递减正好得到
     * 「自上而下」还原。若自下而上，砂砾、铁轨、火把这类需支撑/受重力的方块会在还原瞬间
     * 崩塌或 {@code canSurvive} 失败，留下无法还原的洞。</p>
     */
    private void tickRetract(ServerLevel level, long gameTime) {
        if (this.state.stage() != VoidErosionFieldState.Stage.RETRACTING) {
            return;
        }
        VoidSphereGeometry geometry = this.state.geometry();
        int layer = this.state.currentRetractLayer();
        int budget = this.state.retractBudget();

        if (layer >= 0 && budget > 0) {
            int start = this.state.retractStartIndex();
            int to = start - budget;
            int size = geometry.layerSize(layer);
            int processed = 0;
            int deferred = 0;
            for (int index = start; index > to && index >= 0 && index < size; index--) {
                int dx = geometry.offsetX(layer, index);
                int dy = geometry.offsetY(layer, index);
                int dz = geometry.offsetZ(layer, index);
                if (!this.state.owns(dx, dy, dz)) {
                    // 不是本领域转化的格：不碰（手杖与其他领域造的虚空一律不动）。
                    processed++;
                    continue;
                }
                BlockPos pos = this.center.offset(dx, dy, dz);
                if (!level.isInWorldBounds(pos)) {
                    // 界外坐标永远还不成：放弃归属，否则领域永远收不完。
                    this.skippedOutOfWorld++;
                    this.state.abandonOwnership(dx, dy, dz);
                    processed++;
                    continue;
                }
                if (this.restoreOne(level, pos, dx, dy, dz)
                        == VoidErosionRules.RestoreDecision.RETRY) {
                    deferred++;
                }
                processed++;
            }
            // ★ 无条件推进（按访问格数）：本层处理完就轮到下一层（外→内），不因失败格停摆。
            this.state.advanceRetract(processed);
            this.deferredThisStep = deferred;
            if (deferred > 0) {
                this.noteBlocked(gameTime, deferred);
            }
        }

        // ★ 只重试「已扫过」的层：未扫到的内层必须留到它自己的正式步骤。
        // 顺序仍是内层→外层（保留「外层火把依赖内层支撑」的修复理由）。
        int floor = this.state.retractSweptFloor();
        this.retryPending(level, floor, geometry.layerCount() - 1);

        // 收尾判定：已无待还格才允许出队。
        if (this.state.ownedCount() == 0) {
            this.blockedSince = -1L;
        }
        this.state.tryFinishRetract();
    }

    /**
     * 长时无法还原的<b>节流告警</b>（一次，不刷屏）。
     *
     * <p>重试是必须的（放弃就等于留洞），但「一直还不上」必须能被运维看到：
     * 典型原因是某个需支撑方块的原件此刻 {@code canSurvive} 失败、或实体长期站在格内。</p>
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
        VoidCore.LOGGER.warn(
                "[voidcore] 侵蚀领域收回受阻已达 {} tick：{} 格仍无法还原（实体占位或原方块暂不可放置），继续重试：{}",
                BLOCKED_WARN_TICKS, deferred, this);
    }

    /**
     * 只重试 {@code [floor, top]} 区间内的层，<b>内层→外层</b>。
     *
     * <h2>为什么必须 retain 内层→外层的顺序</h2>
     *
     * <p>外层一个火把／铁轨的原件需要下方或侧面的方块存在才能 {@code canSurvive}；
     * 那条支撑在内层，而且它自己也还没还原。若本轮重试仍从外层开始，火把先试一次 →
     * 照样失败，支撑才在后半段被还上，于是这个火把要再等一整轮。从球心往外扫，
     * 同一轮里内层支撑先归位、外层依赖者后尝试，一次就成。
     * <b>顺序只影响「多久还原好」，不影响正确性</b>（每格都独立判定）。</p>
     *
     * <h2>★ 为什么必须有 {@code floor} 上界</h2>
     *
     * <p>没有它就是需求④那个 bug：收回第 0 步刚处理完最外层，本方法会把
     * <b>全部层</b>的归属格还掉 → 整片瞬间消失。{@code floor} 由
     * {@link VoidErosionFieldState#retractSweptFloor()} 给出，只覆盖「已轮到自己那一层」。
     * <b>唯一允许传 {@code floor = 0}（全量重试）的调用点是
     * {@link #retractImmediately}</b>（停服）—— 那里没有未来 tick，必须一次扫完。</p>
     */
    private void retryPending(ServerLevel level, int floor, int top) {
        if (this.state.ownedCount() == 0) {
            return;
        }
        if (!this.state.retracting()) {
            return;
        }
        VoidSphereGeometry geometry = this.state.geometry();
        int from = Math.max(0, floor);
        for (int layer = from; layer <= top; layer++) {
            int size = geometry.layerSize(layer);
            for (int index = 0; index < size; index++) {
                int dx = geometry.offsetX(layer, index);
                int dy = geometry.offsetY(layer, index);
                int dz = geometry.offsetZ(layer, index);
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
        // 两种虚空变体都算「仍是虚空」，收回时都要还原。
        boolean stillVoid = VoidSpaceBlock.isVoid(level.getBlockState(pos));
        boolean restored = stillVoid && VoidTerrain.restore(level, pos, false);
        VoidErosionRules.RestoreDecision decision =
                VoidErosionRules.decideRestore(true, stillVoid, restored);
        switch (decision) {
            case DONE -> this.state.markRestored(dx, dy, dz);
            case ABANDON -> this.state.abandonOwnership(dx, dy, dz);
            case RETRY, SKIP -> {
                // RETRY：留在待收回集合里，下一 tick 再来（绝不因区块没加载就放弃归属 —— 那会永久留洞）。
                // SKIP：调用方已保证只处理自己的格，这里不会出现。
            }
        }
        return decision;
    }

    /**
     * 停服<b>前</b>的尽力一次性收回：忽略预算与节奏，从最外层到中心一次走完。
     *
     * <p><b>调用者必须在 {@code ServerStoppingEvent} 里调它</b>（世界仍可用、随后的
     * {@code saveAllChunks} 会把还原落盘），不能在 {@code ServerStoppedEvent} 里调。</p>
     *
     * <p>停服后没有「未来 tick」可以推进，所以节奏在这里必须让位于「别留洞」。
     * 走完后再补<b>两轮内→外</b>重扫，让「外层依赖内层支撑」的那批格在支撑归位后能补上。</p>
     *
     * <p>★ <b>这是唯一允许全量重试（{@code floor = 0}）的调用点</b> ——
     * 因为没有未来 tick，必须一次扫完。正常 tick 路径绝不允许这么做（会瞬间消失）。</p>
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
        VoidSphereGeometry geometry = this.state.geometry();

        // 外→内一次性扫完全部层与全部格（不耗预算）。
        for (int layer = geometry.layerCount() - 1; layer >= 0; layer--) {
            int size = geometry.layerSize(layer);
            for (int index = size - 1; index >= 0; index--) {
                int dx = geometry.offsetX(layer, index);
                int dy = geometry.offsetY(layer, index);
                int dz = geometry.offsetZ(layer, index);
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
            this.retryPending(level, 0, geometry.layerCount() - 1);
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
     * <p>供 {@code VoidSpaceBlock#entityInside} 每 tick 判定用。判定链：
     * 维度一致 → 本领域已进入收回 → 落在包围盒内 → 该格由本领域亲手转化。</p>
     *
     * <h2>为什么必须带维度（不能只比坐标）</h2>
     *
     * <p>方块坐标是<b>每维度独立</b>的：主世界和新世界的 {@code (100, 64, 100)} 是两个
     * 完全不同的位置，{@code BlockPos} 本身<b>不含维度信息</b>。若只按坐标匹配，
     * 一个在 Nether 收回中的领域会让主世界同一坐标的虚空格也解除冻结与伤害 ——
     * 那是另一名玩家正在正常使用的杀伤区。</p>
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
        boolean owned = this.state.geometry().inBox(dx, dy, dz) && this.state.owns(dx, dy, dz);
        // 判定口径的唯一真相在 VoidErosionRules（纯逻辑、可单测）。
        return VoidErosionRules.suppressEffect(this.state.retracting(), sameDimension, owned);
    }

    /** 供诊断：本领域要处理的总格数（随半径变化）。 */
    public int totalBlocks() {
        return this.state.geometry().totalBlocks();
    }

    /** 供诊断：扩张完成预计需要的 tick 数（21/32/47/67）。 */
    public int estimatedTicks() {
        return this.state.estimatedTicks();
    }

    /** 供诊断：每 tick 的维持费用（1 颗虚空结晶，口径固定）。 */
    public static int crystalsPerTick() {
        return VoidErosionRules.CRYSTALS_PER_TICK;
    }

    /** 供诊断：本 tick 的方块预算（每领域独立 2000）。 */
    public static int blocksPerTickBudget() {
        return VoidErosionBudget.DEFAULT_BLOCKS_PER_TICK;
    }

    @Override
    public String toString() {
        return "VoidErosionPulse{" + this.owner + " @ " + this.center + " in " + this.dimension.location()
                + ", r=" + this.effectiveRadius() + ", " + this.state
                + ", healed=" + this.healed
                + ", skippedUnloaded=" + this.skippedUnloaded
                + ", skippedOutOfWorld=" + this.skippedOutOfWorld
                + ", detached=" + this.ownerDetached + "}";
    }
}
