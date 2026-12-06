package dev.voidcore.structure;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;

import org.jetbrains.annotations.Nullable;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.storage.MEStorage;
import dev.voidcore.blockentity.PowerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;

/**
 * 多方块建造引擎（服务端专用）：把蓝图缺的格位逐个「付款 → 放置」，可暂停后继续。
 *
 * <h2>只在服务端跑</h2>
 * <p>所有世界写入与物品扣减都在服务端线程上按 tick 顺序执行。客户端看不到本类，
 * 只通过 {@link Progress} 的读数显示进度。</p>
 *
 * <h2>不预扣材料、一次一个格位</h2>
 * <p>没有 escrow：材料在「这一格真的要放」的那一刻才扣一个。任何一步失败（被挡、没料、
 * 没权限、玩家压在这一格、区块没了）都<b>停在那一格</b>并把 {@link Progress#position()} /
 * {@link Progress#expected()} 指向它。已经放下的方块永远不回滚。</p>
 *
 * <h2>续建靠重扫，不靠存档</h2>
 * <p>没有作业持久化：暂停/取消只保留已经放下的方块。下次点击重新做一遍完整预检，
 * 只把<b>缺的</b>格位列进作业表，所以「继续」天然等于「只补缺口」，且进度不会重复计数。</p>
 */
public final class StructureConstruction {

    /** 建造目标。序数不进线格式（菜单用 1/2 显式编码）。 */
    public enum Target {
        SPHERE,
        RING,
        /** 虚境编织环：第二个环，与 {@link #RING} 共用球心与配向。 */
        WEAVING_RING;

        /**
         * 该目标是否是「环」——即以球体成型为前置、并使用球体配向的那一类。
         *
         * <p>抽成一个方法而不是在每个判定点写 {@code target == RING || target == WEAVING_RING}：
         * 环的前提只有一处定义，将来再加环也不会漏掉某一条检查（漏掉的表现是
         * 「球体被拆了编织环却继续搭」，很难看出来）。</p>
         */
        public boolean isRing() {
            return this != SPHERE;
        }
    }

    /** 建造状态。{@code IDLE} 之外的所有值都表示「此刻没有在放置」。 */
    public enum Phase {
        IDLE,
        RUNNING,
        COMPLETE,
        LOCKED,
        NEEDS_SPHERE,
        PLAYERS_INSIDE,
        CHUNKS_UNLOADED,
        OBSTRUCTED,
        NO_MATERIAL,
        DENIED,
        BLUEPRINT_UNAVAILABLE,
        PAUSED
    }

    /**
     * 对外读数（菜单同步 8 个 int 到客户端）。
     *
     * @param target    本次目标；还没开始过为 {@code null}
     * @param phase     当前状态
     * @param completed 已就位格位数（开工前就符合的 + 本次放置的）
     * @param total     蓝图必需格位总数
     * @param position  出问题的坐标；无具体坐标时为 {@code null}
     * @param expected  该坐标应有的方块状态；无具体坐标时为 {@code null}
     */
    public record Progress(@Nullable Target target, Phase phase, int completed, int total,
                           @Nullable BlockPos position, @Nullable BlockState expected) {
    }

    /** 剩余格位对一种物品的需求量与缺口。创造模式的缺口为 0。 */
    public record Material(Item item, int required, int missing) {
        public Material {
            Objects.requireNonNull(item, "item");
            if (required <= 0 || missing < 0 || missing > required) {
                throw new IllegalArgumentException("材料需求或缺口超出范围");
            }
        }
    }

    /**
     * 绑定核心的材料预检快照。{@link Phase#IDLE} 带剩余材料，{@link Phase#COMPLETE}
     * 表示已经齐全，其余相位带首个可定位的障碍。
     */
    public record MaterialPreview(Target target, Phase phase, BlockPos corePos,
                                  ResourceLocation dimension, int completed, int total,
                                  @Nullable BlockPos position, @Nullable BlockState expected,
                                  List<Material> materials) {

        public MaterialPreview {
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(phase, "phase");
            Objects.requireNonNull(corePos, "corePos");
            Objects.requireNonNull(dimension, "dimension");
            materials = List.copyOf(materials);
        }
    }

    /** 每 tick 最多放置的格位数。 */
    private static final int PLACE_PER_TICK = 32;

    /**
     * 每 tick 最多<b>查看</b>的格位数（含「已经符合，跳过」的）。
     *
     * <p>只限放置数是不够的：一整片已经由别人补好的区域会以「跳过」的形式在一 tick 内走完，
     * 那仍是一次不受限的遍历。有这个上限，单 tick 的成本与图纸大小无关。</p>
     */
    private static final int MAX_VISITS_PER_TICK = 512;

    /** 允许建造的最低时代（时代Ⅱ 入口 = 解锁模块化多方块）。 */
    private static final int MIN_ERA_RANK = 2;

    /** 球体禁区半径（格）。 */
    private static final double SPHERE_RADIUS = 25.5D;
    private static final double SPHERE_RADIUS_SQ = SPHERE_RADIUS * SPHERE_RADIUS;

    private final PowerCoreBlockEntity core;

    /** 对外读数；初值 = 未开始。 */
    private Progress progress = new Progress(null, Phase.IDLE, 0, 0, null, null);

    /** 当前作业；{@code null} = 没有在跑（每台核心同时只允许一个）。 */
    @Nullable
    private Job job;

    public StructureConstruction(PowerCoreBlockEntity core) {
        this.core = core;
    }

    // ---- 对外 ---------------------------------------------------------------------------

    public Progress progress() {
        return this.progress;
    }

    /**
     * 开始（或续建）一次建造。已有正在跑的作业时是空操作。
     *
     * @param stillAuthorized 绑定是否仍然有效（终端还开着、核心还是同一台）；每 tick 复查一次
     */
    public void start(ServerPlayer player, Target target, BooleanSupplier stillAuthorized) {
        if (player == null || target == null) {
            return;
        }
        if (this.job != null) {
            // 一核一作业：重复点击是空操作，绝不打断正在进行的那个作业。
            return;
        }
        // 预检：时代 / 权限 / 环前提 / 玩家在内 / 区块 / 挡路，全部只读。
        Preflight preflight = preflight(player, target);
        if (preflight.blocked()) {
            fail(target, preflight.blockPhase(), preflight.completed(), preflight.total(),
                    preflight.blocker());
            return;
        }
        if (preflight.missing().isEmpty()) {
            // 一次都没放就已经齐全：直接 COMPLETE，不建作业。
            this.progress = new Progress(target, Phase.COMPLETE,
                    preflight.total(), preflight.total(), null, null);
            return;
        }
        this.job = new Job(target, preflight.blueprint(), preflight.rotation(), player,
                stillAuthorized, preflight.missing(), preflight.completed(), preflight.total());
        this.progress = new Progress(target, Phase.RUNNING,
                preflight.completed(), preflight.total(), null, null);
    }

    /**
     * 只读预演：如果现在开工会花掉哪些材料、还差多少。
     *
     * <p><b>它不碰任何状态</b>：不创建 / 不取消作业、不改 {@link #progress}、
     * 不动背包与世界、不加载区块。所有判定都走 {@link #preflight} —— 与
     * {@link #start} 同一份逻辑，所以「预览说能建」与「开工真的能建」不会给出两个答案。</p>
     *
     * <p><b>不代替开工时的检查</b>：{@code start} 与 {@code tick} 仍然各自独立做完整校验
     * 与退料 —— 预览只是让玩家提前看到代价，绝不是授权或缓存决策。</p>
     *
     * @param player 发起预演的玩家（创造模式免料）
     * @param target 预演目标
     * @return 永远非 {@code null}；失败时 {@code phase} 是既有失败原因之一，
     *         {@code materials} 允许为空表
     */
    public MaterialPreview preview(ServerPlayer player, Target target) {
        ServerLevel level = serverLevel();
        BlockPos corePos = this.core.getBlockPos();
        // 维度取核心所在维度；核心没有世界时退回 Overworld 只为让记录可构造 ——
        // 那种情况下面 preflight 必然先返回 DENIED，不会有人拿它当真。
        ResourceLocation dimension = level != null
                ? level.dimension().location()
                : Level.OVERWORLD.location();
        if (player == null || target == null) {
            return new MaterialPreview(Target.SPHERE, Phase.DENIED, corePos, dimension,
                    0, 0, null, null, List.of());
        }
        Preflight preflight = preflight(player, target);
        if (preflight.blocked()) {
            return new MaterialPreview(target, preflight.blockPhase(), corePos, dimension,
                    preflight.completed(), preflight.total(),
                    preflight.blocker() == null ? null : preflight.blocker().position(),
                    preflight.blocker() == null ? null : preflight.blocker().expected(),
                    List.of());
        }
        if (preflight.missing().isEmpty()) {
            // 一格都不缺：与 start 直接判 COMPLETE 是同一结论，没有材料要报。
            return new MaterialPreview(target, Phase.COMPLETE, corePos, dimension,
                    preflight.total(), preflight.total(), null, null, List.of());
        }
        MaterialPlan plan = planMaterials(player, preflight.missing());
        if (plan.noItemAt() != null) {
            // 有方块没有对应物品 —— 与 withdraw 的结论一致：那一格永远扣不到料。
            // 保守地按挡路上报，绝不假装它「材料够」。
            StructureBlueprint.Placement gap = plan.noItemAt();
            return new MaterialPreview(target, Phase.NO_MATERIAL, corePos, dimension,
                    preflight.completed(), preflight.total(), gap.position(), gap.expected(),
                    List.of());
        }
        return new MaterialPreview(target, Phase.IDLE, corePos, dimension,
                preflight.completed(), preflight.total(), null, null, plan.materials());
    }

    /**
     * 开工与预演共用的<b>只读</b>预检。
     *
     * <h2>为什么不许两份逻辑</h2>
     * <p>「能不能建」与「要花多少」必须基于同一份结论：若预览自己再走一遍判定，
     * 迟早出现「预览说能建、开工却说被挡住」。所以判定收在这里，两个入口都调它。</p>
     *
     * <p><b>它仍然只是预检</b>：{@code start} 拿到结论后照旧建作业，{@code tick} 每 tick
     * 仍独立复查绑定 / 区块 / 玩家占位 / 权限并按需退料 —— 预检通过不等于后续一定成功。</p>
     *
     * <p>顺序是刻意的：时代 → 权限 → 环前提 → 玩家在内 → 区块 → 逐格扫。
     * 便宜的判定排在昂贵的扫描之前，且区块预检必须在读方块之前（读未加载区块会触发同步加载）。</p>
     *
     * @return 永远非 {@code null}；{@link Preflight#blocked()} 为 {@code true} 时
     *         {@code blockPhase} 就是对外要报的失败原因
     */
    private Preflight preflight(ServerPlayer player, Target target) {
        ServerLevel level = serverLevel();
        if (level == null) {
            return Preflight.blocked(Phase.DENIED, 0, 0, null);
        }
        // 时代门禁：时代Ⅱ 之前连蓝图都不查。
        if (this.core.currentEraRank() < MIN_ERA_RANK) {
            return Preflight.blocked(Phase.LOCKED, 0, 0, null);
        }
        if (!isUsableOwner(player)) {
            return Preflight.blocked(Phase.DENIED, 0, 0, null);
        }
        // 环以球体为前提；配向沿用核心记录的那一个（还没建造记录时是 NONE）。
        if (target.isRing() && !sphereFormed()) {
            return Preflight.blocked(Phase.NEEDS_SPHERE, 0, 0, null);
        }
        Rotation rotation = this.core.getSphereRotation();
        if (rotation == null) {
            rotation = Rotation.NONE;
        }
        StructureBlueprint blueprint = blueprintOf(target);
        BlockPos corePos = this.core.getBlockPos();

        // 半径内有人时一律不建：球体会把人封在里面（发起者自己在里面也走这条）。
        if (anyPlayerInside(level, Vec3.atCenterOf(corePos))) {
            return Preflight.blocked(Phase.PLAYERS_INSIDE, 0, 0, null);
        }
        // 区块预检在扫描之前：只读已加载区块，不加载、不申请票据。
        if (!blueprint.chunksLoaded(level, corePos, rotation)) {
            return Preflight.blocked(Phase.CHUNKS_UNLOADED, 0, 0, null);
        }
        List<StructureBlueprint.Placement> placements = blueprint.placements(level, corePos, rotation);
        if (placements.isEmpty()) {
            return Preflight.blocked(Phase.BLUEPRINT_UNAVAILABLE, 0, 0, null);
        }

        // 完整预检：只读世界，世界一格都不改。作业表只装「缺的」格位，
        // 已经符合的计入 completed —— 这样每个格位要么记在 completed 里，要么在作业表里，
        // 永远不会被数两次。
        int total = placements.size();
        List<StructureBlueprint.Placement> missing = new ArrayList<>(Math.min(total, 1024));
        int completed = 0;
        for (StructureBlueprint.Placement placement : placements) {
            BlockState live = level.getBlockState(placement.position());
            if (matches(live, placement.expected())) {
                completed++;
                continue;
            }
            if (placement.decorative() && !live.isAir()) {
                // 可选装饰格位：玩家已经在那儿放了任何方块 → 一律算「完成」，绝不覆盖、绝不改。
                // 这条必须在 OBSTRUCTED 判定**之前**：装饰格的语义是「补缺口」，不是「必须是我这个方块」，
                // 玩家用别的方块填了那条缝，视觉目的已经达到。
                completed++;
                continue;
            }
            if (!level.isInWorldBounds(placement.position())) {
                return Preflight.blocked(Phase.OBSTRUCTED, completed, total, placement);
            }
            if (!level.mayInteract(player, placement.position())) {
                return Preflight.blocked(Phase.DENIED, completed, total, placement);
            }
            if (!live.isAir()) {
                // 只接受空气格位：非空气又不匹配 = 挡路，绝不覆盖别人的方块。
                return Preflight.blocked(Phase.OBSTRUCTED, completed, total, placement);
            }
            missing.add(placement);
        }
        return new Preflight(null, completed, total, missing, null, blueprint, rotation);
    }

    /**
     * 预检结论。
     *
     * <p>{@code blockPhase != null} = 被挡住；否则 {@code missing} 是仍需放置的格位表
     * （顺序与蓝图一致，<b>不排序</b>），{@code completed} 是开工前就符合的格位数。</p>
     */
    private record Preflight(@Nullable Phase blockPhase, int completed, int total,
                             List<StructureBlueprint.Placement> missing,
                             @Nullable StructureBlueprint.Placement blocker,
                             @Nullable StructureBlueprint blueprint,
                             @Nullable Rotation rotation) {

        static Preflight blocked(Phase phase, int completed, int total,
                                 @Nullable StructureBlueprint.Placement at) {
            return new Preflight(phase, completed, total, List.of(), at, null, null);
        }

        boolean blocked() {
            return blockPhase != null;
        }
    }

    /**
     * 材料计划：每个物品要几个、还差几个。
     *
     * <p>{@code noItemAt} 非 {@code null} 表示遇到了没有对应物品的方块 —— 那时整份数字都不可信，
     * 调用方按「扣不到料」处理。</p>
     */
    private record MaterialPlan(List<Material> materials,
                                @Nullable StructureBlueprint.Placement noItemAt) {
    }

    /**
     * 按<b>格位遍历顺序</b>聚合材料需求，再逐项算缺口。
     *
     * <h2>顺序为什么不排序</h2>
     * <p>清单用 {@link LinkedHashMap} 按「首次遇到的物品」排序 —— 也就是蓝图自己的
     * y→x→z 顺序。对材料清单再排一次序会让界面里的行序与「第一处障碍」的坐标脱节，
     * 玩家按清单找缺口时就对不上位置。稳定由插入顺序保证，不依赖任何排序规则。</p>
     *
     * <h2>可用量 = 背包 + ME</h2>
     * <p>建造的扣料通道是<b>逐格混用</b>的（{@link #withdraw} 先试 ME、再试背包），
     * 所以这里的可用量是两者<b>相加</b>；升级支付那边是「取较高的一条」，两者不同不是笔误。</p>
     */
    private MaterialPlan planMaterials(ServerPlayer player, List<StructureBlueprint.Placement> missing) {
        boolean creative = player.getAbilities().instabuild;
        Map<Item, Integer> required = new LinkedHashMap<>();
        for (StructureBlueprint.Placement placement : missing) {
            Item item = placement.expected().getBlock().asItem();
            if (item == Items.AIR) {
                // 方块没有对应物品：无法计价，按「扣不到料」上报（与 withdraw 同结论）。
                return new MaterialPlan(List.of(), placement);
            }
            required.merge(item, 1, Integer::sum);
        }
        List<Material> materials = new ArrayList<>(required.size());
        for (Map.Entry<Item, Integer> entry : required.entrySet()) {
            Item item = entry.getKey();
            int need = entry.getValue();
            // 创造模式：材料不用凑，但「这一下要动多少方块」照实报。
            int gap = creative ? 0 : missingAmount(player, item, need);
            materials.add(new Material(item, need, gap));
        }
        return new MaterialPlan(List.copyOf(materials), null);
    }

    /**
     * 还差多少个：背包主区（0..35，与 {@link #withdraw} 同一范围）加上 ME 里可提取的量。
     *
     * <p><b>只问「需求没被背包满足的那一段」</b>：先算背包里有多少，再把差额拿去问 ME，
     * 所以既不会「接受超过需求」的返回，也不会让 ME 的数字把已经够了的项撑大。</p>
     *
     * <p>ME 侧与 {@link #withdraw} 用<b>同一个键</b>（{@code AEItemKey.of(单位栈)}）、
     * <b>同一个来源</b>（{@code IActionSource.ofPlayer}）、并且只
     * {@link Actionable#SIMULATE} —— 预览绝不真的扣走任何东西。</p>
     */
    private int missingAmount(ServerPlayer player, Item item, int need) {
        long fromInventory = 0L;
        Inventory inventory = player.getInventory();
        for (int slot = 0; slot < Inventory.INVENTORY_SIZE; slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (!stack.isEmpty() && stack.is(item)) {
                fromInventory += stack.getCount();
            }
        }
        if (fromInventory >= need) {
            return 0;   // 背包就够：连 ME 都不用问
        }
        long remaining = need - fromInventory;
        AEItemKey key = AEItemKey.of(new ItemStack(item, 1));
        MEStorage storage = meStorage();
        if (key != null && storage != null) {
            long extractable = storage.extract(key, remaining, Actionable.SIMULATE,
                    IActionSource.ofPlayer(player));
            remaining -= Math.max(0L, extractable);
        }
        return (int) Math.max(0L, remaining);
    }


    /** 每 tick 由核心驱动一次。 */
    public void tick() {
        Job job = this.job;
        if (job == null) {
            return;
        }
        ServerLevel level = serverLevel();
        if (level == null) {
            pause(job, Phase.DENIED, null);
            return;
        }
        // 绑定每 tick 至少复查一次：终端关了、核心换了、玩家没了就停。
        if (!job.stillAuthorized.getAsBoolean() || !isUsableOwner(job.owner)) {
            pause(job, Phase.PAUSED, null);
            return;
        }
        // 环的配向来自球体：球体一失去成型（拆了一块 / 失载），环必须立刻停。
        if (job.target.isRing() && !sphereFormed()) {
            pause(job, Phase.NEEDS_SPHERE, null);
            return;
        }
        // 配向也是环的前提：球体还在、但重新判定出了另一个规范配向（玩家重搭了球体）时，
        // 本作业用的是旧配向，继续放下去只会得到一个错位的环。
        if (job.target.isRing() && this.core.getSphereRotation() != job.rotation) {
            pause(job, Phase.NEEDS_SPHERE, null);
            return;
        }
        BlockPos corePos = this.core.getBlockPos();
        if (job.target == Target.SPHERE && anyPlayerInside(level, Vec3.atCenterOf(corePos))) {
            pause(job, Phase.PLAYERS_INSIDE, null);
            return;
        }
        if (!job.blueprint.chunksLoaded(level, corePos, job.rotation)) {
            pause(job, Phase.CHUNKS_UNLOADED, null);
            return;
        }

        int placed = 0;
        int visited = 0;
        while (job.next < job.placements.size()
                && placed < PLACE_PER_TICK && visited < MAX_VISITS_PER_TICK) {
            StructureBlueprint.Placement placement = job.placements.get(job.next);
            BlockPos pos = placement.position();
            // 逐格复查区块：作业表可能是上一 tick 建的，期间区块可能已经卸载。
            // getBlockState 对未加载区块会触发同步加载，所以必须先问 isLoaded。
            if (!level.isLoaded(pos)) {
                pause(job, Phase.CHUNKS_UNLOADED, placement);
                return;
            }
            visited++;
            BlockState expected = placement.expected();
            BlockState live = level.getBlockState(pos);
            if (matches(live, expected)) {
                // 别人已经补好了：跳过、不扣料、只计一次进度。
                job.completed++;
                job.next++;
                continue;
            }
            if (placement.decorative() && !live.isAir()) {
                // 可选装饰格位已被玩家用任何方块填上：算完成、不扣料、绝不覆盖。
                job.completed++;
                job.next++;
                continue;
            }
            if (!level.isInWorldBounds(pos)) {
                pause(job, Phase.OBSTRUCTED, placement);
                return;
            }
            if (!level.mayInteract(job.owner, pos)) {
                pause(job, Phase.DENIED, placement);
                return;
            }
            if (!live.isAir()) {
                pause(job, Phase.OBSTRUCTED, placement);
                return;
            }
            if (anyPlayerInCell(level, pos)) {
                pause(job, Phase.PLAYERS_INSIDE, placement);
                return;
            }
            boolean creative = job.owner.getAbilities().instabuild;
            Receipt receipt = creative ? null : withdraw(job.owner, expected);
            if (!creative && receipt == null) {
                // 没料：停在这一格，材料一点没扣。
                pause(job, Phase.NO_MATERIAL, placement);
                return;
            }
            PlacementResult result = placeBlock(level, job.owner, pos, expected);
            if (result != PlacementResult.PLACED && result != PlacementResult.KEPT && receipt != null) {
                // 退料只发生在「我方方块确实不在那一格」时。KEPT = 回滚失败、方块还占着那格，
                // 退料等于白送一个方块。
                refund(job.owner, receipt);
            }
            if (result != PlacementResult.PLACED) {
                // 事件否决（含回滚后仍留下）归 DENIED；写失败 / 状态被换掉归 OBSTRUCTED
                // （世界已经不是我们期望的样子，重试要看现场）。
                pause(job, result == PlacementResult.LOST ? Phase.OBSTRUCTED : Phase.DENIED, placement);
                return;
            }
            placed++;
            job.completed++;
            job.next++;
        }

        if (job.next >= job.placements.size()) {
            // 每个缺的格位都处理过。<b>但「放完最后一块」不等于「结构成立」</b>：
            // 开工时就符合的那些方块，可能在这一轮建造期间被玩家拆掉/换掉。
            // 所以收尾必须做<b>一次</b>完整复检（不是每 tick 一次的全量扫描），
            // 只有 inspect 说 formed() 才算完成。
            finish(job, level, corePos);
        } else {
            this.progress = new Progress(job.target, Phase.RUNNING, job.completed, job.total, null, null);
        }
    }

    /**
     * 作业表走完后的收尾：时代复查 + 一次最终的世界复检。
     *
     * <p>{@code job.completed} 只增不减，描述的是「我们做过什么」而不是「世界现在什么样」——
     * 途中被拆掉的开局方块不会让它变小，所以只有 {@code inspect().formed()} 才算完成（全量扫描，
     * 代价随图纸格位线性增长，故只在收尾跑一次）。判不了的情况原样上报
     * （{@code CHUNKS_UNLOADED} / {@code BLUEPRINT_UNAVAILABLE}），其余不匹配归
     * {@link Phase#OBSTRUCTED} 并带上 {@code position} / {@code expected}，玩家修好那一格再点一次
     * 就是续建。</p>
     */
    private void finish(Job job, ServerLevel level, BlockPos corePos) {
        // 时代门禁在收尾再查一次：开工时是时代Ⅱ，建造途中存档被换/快照重读回时代Ⅰ 的话，
        // 这台核心的结构就不该再被判成「已建成」。
        if (this.core.currentEraRank() < MIN_ERA_RANK) {
            fail(job.target, Phase.LOCKED, job.completed, job.total, null);
            return;
        }
        StructureCheck check = job.blueprint.inspect(level, corePos, job.rotation);
        if (check.formed()) {
            this.job = null;
            this.progress = new Progress(job.target, Phase.COMPLETE, job.completed, job.total, null, null);
            return;
        }
        Phase phase = switch (check.state()) {
            case CHUNKS_UNLOADED -> Phase.CHUNKS_UNLOADED;
            case BLUEPRINT_UNAVAILABLE -> Phase.BLUEPRINT_UNAVAILABLE;
            // 剩下的只有 MISSING_BLOCK / WRONG_STATE（加上任何将来新增的「世界不对」结论）：
            // 一律算挡路，让玩家按坐标去修。
            default -> Phase.OBSTRUCTED;
        };
        this.job = null;
        this.progress = new Progress(job.target, phase, job.completed, job.total,
                check.position(), check.expected());
    }

    /** 停止（生命周期结束 / 区块卸载 / 拆方块）：已放的方块保留。 */
    public void cancel() {
        Job job = this.job;
        if (job == null) {
            return;
        }
        this.job = null;
        this.progress = new Progress(job.target, Phase.PAUSED, job.completed, job.total, null, null);
    }

    /** 玩家主动停止：只有该作业的发起者能停，别人点了是空操作。 */
    public void cancel(@Nullable ServerPlayer player) {
        if (player != null && !isOwnedBy(player)) {
            return;
        }
        cancel();
    }

    /** 该玩家是否是当前作业的发起者。 */
    public boolean isOwnedBy(@Nullable ServerPlayer player) {
        Job job = this.job;
        return job != null && player != null && job.owner.getUUID().equals(player.getUUID());
    }

    // ---- 放置 ---------------------------------------------------------------------------

    /** 放置结果；是否需要退料由它区分。 */
    private enum PlacementResult {
        /** 放好且仍是期望状态。 */
        PLACED,
        /** 事件否决但已成功还原：世界回到原位，退料。 */
        DENIED_ROLLED_BACK,
        /** 事件否决且没能还原（方块还占着）：不退料。 */
        KEPT,
        /** 写失败 / 事件或邻居把这一格换掉：世界没有我方方块，退料。 */
        LOST
    }

    /**
     * 放一格：抓快照 → 写方块 → 发标准放置事件 → 通过才通知邻居。
     *
     * <h2>三种失败的区别（决定要不要退料）</h2>
     * <ul>
     *   <li><b>事件否决、还原成功</b>：那一格已经不是我们的了 → 退料；</li>
     *   <li><b>事件否决、还原失败</b>（还原前我方方块已被换掉，或还原后仍是期望状态）：
     *       方块留在世界里，<b>不退料</b>，否则等于白送方块；</li>
     *   <li><b>事件通过但状态被改</b>（别的监听器替换了那一格）：不覆盖别人的方块，
     *       退料后失败。</li>
     * </ul>
     */
    private PlacementResult placeBlock(ServerLevel level, ServerPlayer player, BlockPos pos,
                                       BlockState expected) {
        BlockSnapshot snapshot = BlockSnapshot.create(level.dimension(), level, pos);
        if (!level.setBlock(pos, expected, Block.UPDATE_CLIENTS)) {
            return PlacementResult.LOST;   // 世界没变：材料照退
        }
        if (EventHooks.onBlockPlace(player, snapshot, Direction.UP)) {
            // 只在我方方块仍占着这一格时回滚 —— 否则会把别人的方块写回原位。
            if (expected.equals(level.getBlockState(pos))) {
                snapshot.restore(Block.UPDATE_CLIENTS);
            }
            // 回滚后重新读：还留着期望状态 = 回滚没成功，方块是我们的，不能退料。
            return expected.equals(level.getBlockState(pos))
                    ? PlacementResult.KEPT
                    : PlacementResult.DENIED_ROLLED_BACK;
        }
        level.updateNeighborsAt(pos, expected.getBlock());
        // 事件通过后（含邻居更新）仍必须是期望状态：被换掉就退料失败，绝不复原、绝不覆盖。
        return matches(level.getBlockState(pos), expected) ? PlacementResult.PLACED : PlacementResult.LOST;
    }

    // ---- 付款 / 退款 ---------------------------------------------------------------------

    /**
     * 一次扣料凭据。
     *
     * @param storage ME 存储（背包通道为 {@code null}）
     * @param key     ME 物品键（背包通道为 {@code null}）
     * @param source  扣料时用的同一个来源（退款必须沿用它）
     * @param stack   实际扣到的实物栈（含组件），退款原样还它
     */
    private record Receipt(@Nullable MEStorage storage, @Nullable AEItemKey key,
                           @Nullable IActionSource source, ItemStack stack) {
    }

    /**
     * 扣一格的材料：创造模式免费；否则先试本核心的 ME 网络，再试玩家主背包（0..35）。
     *
     * <p>每次都只扣<b>一个</b>：不预扣、不做整单预检，失败时这一格的材料一点没动。</p>
     *
     * @return 凭据；扣不到返回 {@code null}
     */
    @Nullable
    private Receipt withdraw(ServerPlayer player, BlockState expected) {
        ItemStack unit = new ItemStack(expected.getBlock().asItem(), 1);
        if (unit.isEmpty()) {
            return null;   // 方块没有对应物品：无法计价，按「没料」处理
        }
        AEItemKey key = AEItemKey.of(unit);
        MEStorage storage = meStorage();
        if (key != null && storage != null) {
            IActionSource source = IActionSource.ofPlayer(player);
            if (storage.extract(key, 1L, Actionable.MODULATE, source) >= 1L) {
                return new Receipt(storage, key, source, unit);
            }
        }
        Inventory inventory = player.getInventory();
        for (int slot = 0; slot < Inventory.INVENTORY_SIZE; slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack.isEmpty() || !stack.is(unit.getItem())) {
                continue;
            }
            // 用 removeItem 的返回值而不是自己造的 unit：玩家那一格可能带组件/附魔，
            // 退款必须还原成「扣下的那一份」，不能换成默认栈。
            ItemStack taken = inventory.removeItem(slot, 1);
            inventory.setChanged();
            if (taken.isEmpty()) {
                continue;   // 竞态（槽位在这一行之前被改动）：换下一格继续找
            }
            return new Receipt(null, null, null, taken);
        }
        return null;
    }

    /** 退回一格材料：先回 ME，回不去再回背包，仍有剩余才丢在玩家脚下。 */
    private void refund(ServerPlayer player, Receipt receipt) {
        if (receipt.storage() != null && receipt.key() != null && receipt.source() != null) {
            long accepted = receipt.storage().insert(receipt.key(), 1L, Actionable.MODULATE, receipt.source());
            if (accepted >= 1L) {
                return;
            }
        }
        ItemStack remainder = receipt.stack().copy();
        // Inventory#add 会把没塞下的部分留在传入的栈里，所以退完判断「还有没有剩」。
        player.getInventory().add(remainder);
        player.getInventory().setChanged();
        if (!remainder.isEmpty()) {
            player.drop(remainder, false);
        }
    }

    /** 本核心所在网络的 ME 存储；未接网返回 {@code null}（走背包通道）。 */
    @Nullable
    private MEStorage meStorage() {
        if (!this.core.isOnline()) {
            return null;
        }
        IGrid grid = this.core.getMainNode().getGrid();
        if (grid == null) {
            return null;
        }
        return grid.getStorageService().getInventory();
    }

    // ---- 工具 ---------------------------------------------------------------------------

    @Nullable
    private ServerLevel serverLevel() {
        if (this.core.isRemoved()) {
            return null;
        }
        return this.core.getLevel() instanceof ServerLevel serverLevel ? serverLevel : null;
    }

    /** 球体是否已成型（读核心缓存的结构结论，每 20 tick 刷新一次）。 */
    private boolean sphereFormed() {
        StructureCheck sphere = this.core.getSphereFormation();
        return sphere != null && sphere.formed();
    }

    private static boolean isUsableOwner(@Nullable ServerPlayer player) {
        return player != null && player.isAlive() && !player.isSpectator() && player.mayBuild();
    }

    private static StructureBlueprint blueprintOf(Target target) {
        return switch (target) {
            case SPHERE -> StructureBlueprint.CENTRAL_SPHERE;
            case RING -> StructureBlueprint.MATTER_CONVERSION_RING;
            case WEAVING_RING -> StructureBlueprint.VOID_WEAVING_RING;
        };
    }

    /** 只比身份与朝向（{@code FACING} / {@code AXIS}）：球体方块没有这两类属性。 */
    private static boolean matches(BlockState actual, BlockState expected) {
        if (actual == expected) {
            return true;
        }
        if (!actual.is(expected.getBlock())) {
            return false;
        }
        if (expected.hasProperty(BlockStateProperties.FACING)
                && actual.getValue(BlockStateProperties.FACING)
                        != expected.getValue(BlockStateProperties.FACING)) {
            return false;
        }
        if (expected.hasProperty(BlockStateProperties.AXIS)
                && actual.getValue(BlockStateProperties.AXIS)
                        != expected.getValue(BlockStateProperties.AXIS)) {
            return false;
        }
        return true;
    }

    /** 是否有存活非旁观玩家在球体半径内（会把人封进球壳）。 */
    private static boolean anyPlayerInside(ServerLevel level, Vec3 center) {
        for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
            if (player.level() != level || !player.isAlive() || player.isSpectator()) {
                continue;
            }
            if (player.position().distanceToSqr(center) <= SPHERE_RADIUS_SQ) {
                return true;
            }
        }
        return false;
    }

    /** 是否有存活非旁观玩家的碰撞箱压在这一格上。 */
    private static boolean anyPlayerInCell(ServerLevel level, BlockPos pos) {
        AABB cell = new AABB(pos);
        for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
            if (player.level() != level || !player.isAlive() || player.isSpectator()) {
                continue;
            }
            if (player.getBoundingBox().intersects(cell)) {
                return true;
            }
        }
        return false;
    }

    /** 记下失败读数并清掉作业（下次点击重建、重扫、只补缺口）。 */
    private void fail(Target target, Phase phase, int completed, int total,
                      @Nullable StructureBlueprint.Placement at) {
        this.job = null;
        this.progress = new Progress(target, phase, completed, total,
                at == null ? null : at.position(), at == null ? null : at.expected());
    }

    private void pause(Job job, Phase phase, @Nullable StructureBlueprint.Placement at) {
        fail(job.target, phase, job.completed, job.total, at);
    }

    /** 一个进行中的作业。可变字段只由服务端 tick 推进。 */
    private static final class Job {

        private final Target target;
        private final StructureBlueprint blueprint;
        private final Rotation rotation;
        private final ServerPlayer owner;
        private final BooleanSupplier stillAuthorized;
        /** 只装缺的格位：开工前就符合的不在里面。 */
        private final List<StructureBlueprint.Placement> placements;
        private final int total;
        /** 下一个待处理的格位下标（每格只访问一次）。 */
        private int next;
        /** 已就位格位数（开工前符合的 + 本次补上的）。 */
        private int completed;

        private Job(Target target, StructureBlueprint blueprint, Rotation rotation, ServerPlayer owner,
                    BooleanSupplier stillAuthorized, List<StructureBlueprint.Placement> placements,
                    int completed, int total) {
            this.target = target;
            this.blueprint = blueprint;
            this.rotation = rotation;
            this.owner = owner;
            this.stillAuthorized = stillAuthorized;
            this.placements = placements;
            this.completed = completed;
            this.total = total;
        }
    }
}
