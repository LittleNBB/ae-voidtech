package dev.voidcore.structure;

import dev.voidcore.registry.ModBlocks;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * 结构蓝图的共享实现：中央球体与物质转换环共用同一套「稀疏模板 → 必需格位」的判定逻辑。
 *
 * <h2>为什么用原版结构模板而不是手写坐标表</h2>
 * <p>模板资源（{@code data/voidcore/structure/*.nbt}）是权威数据源：资产侧改形状时，
 * Java 侧不需要跟着改一行。我们用 {@link StructureTemplate#filterBlocks} 只捞出「我方方块」的位置，
 * 忽略空气与任何装饰方块 —— 模板是稀疏的，没有空气条目，所以「必需格位」正好等于
 * 按方块类型过滤出来的集合。</p>
 *
 * <h2>缓存策略（为什么以模板对象为键）</h2>
 * <p>{@link StructureTemplateManager} 在资源重载时会 {@code structureRepository.clear()}，
 * 之后 {@link net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager#get}
 * 返回的是<b>新对象</b>。因此缓存以 {@link StructureTemplate} 的<b>实例身份</b>为键、
 * 用 {@link WeakHashMap} 做弱键表：模板被重载替换后，旧键只被弱引用持有，可被回收，
 * 不会把上一个存档/上一次重载的模板永久钉在内存里。</p>
 *
 * <p><b>值不得反向持有键</b>：{@link Pattern} 只保存从模板里抽出来的坐标与方块状态数组，
 * 不保存 {@code StructureTemplate} 引用；否则弱键表会因为「值强引用键」而永远不回收。</p>
 *
 * <h2>不做的三件事</h2>
 * <ul>
 *   <li>不加载区块、不申请 chunk ticket：只读已加载的区块，判定前先做区块预检；</li>
 *   <li>不写世界：本类纯读，搭建/拆除由上层用 {@link #placements} 自己执行；</li>
 *   <li>不做拓扑调整（除了球体那一处经批准的线缆馈通例外）。</li>
 * </ul>
 */
public enum StructureBlueprint {

    /**
     * 中央球体：49³ 立方模板，核心在模板坐标 (24,24,24)，共 7,672 个必需格位。
     *
     * <p>只校验四种方块的身份，<b>不</b>校验朝向/轴向（它们没有这些属性）。
     * {@code void_dome_panel} 不参与判定 —— 它是纯外观片，允许玩家自由替换。</p>
     */
    CENTRAL_SPHERE(
            ResourceLocation.fromNamespaceAndPath("voidcore", "void_core_sphere"),
            new Vec3i(24, 24, 24),
            new Vec3i(49, 49, 49)),

    /**
     * 物质转换环：69×64×52 模板，核心在模板坐标 (33,32,27)，共 2,684 个必需格位。
     *
     * <p>六个方块全部参与判定，且控制器/透镜额外校验 {@code FACING}、导轨/线圈额外校验
     * {@code AXIS}：环是倾斜的，朝向错了就是装错了，必须报 {@link FormationState#WRONG_STATE}。</p>
     */
    MATTER_CONVERSION_RING(
            ResourceLocation.fromNamespaceAndPath("voidcore", "matter_conversion_ring"),
            new Vec3i(33, 32, 27),
            new Vec3i(69, 64, 52)),

    /**
     * 虚境编织环的 4,272 个必需格位，包括与物质转换环共用的 147 格导轨和锚块。
     * 设备校验朝向，线束和导轨校验轴向。
     */
    VOID_WEAVING_RING(
            ResourceLocation.fromNamespaceAndPath("voidcore", "void_weaving_ring"),
            new Vec3i(16, 35, 36),
            new Vec3i(36, 71, 72));

    /**
     * 单个蓝图对外的格位描述：世界坐标 + 该位置应有的方块状态（已旋转）。
     *
     * @param decorative {@code true} = 该格位是<b>可选装饰</b>：不参与成型判定，
     *                   只作为搭建目标；玩家在那一格放了任何方块都算「已完成」，绝不覆盖。
     *                   所有构造点都必须显式给出它 —— 没有「默认当结构格位」的便捷重载，
     *                   因为漏传一次就会把一个可选格位变成成型必需，那种错误只在
     *                   「蓝图缺一块永远不成立」时才显形。
     */
    public record Placement(BlockPos position, BlockState expected, boolean decorative) {
        public Placement {
            if (position == null || expected == null) {
                throw new IllegalArgumentException("Placement 的坐标与期望状态都不能为 null");
            }
        }
    }

    /** 模板资源位置。 */
    private final ResourceLocation resource;
    /** 模板坐标里的核心位置（= 旋转与比较的原点）。 */
    private final Vec3i pivot;
    /** 资产侧声明的模板尺寸；模板缺失时用它做区块/高度预检，不依赖资源是否可读。 */
    private final Vec3i size;

    /**
     * 每个枚举各自持有缓存：同一份模板会被两个蓝图各缓存一次，
     * 因为必需格位集合与要过滤的方块类型不同。
     */
    private final Map<StructureTemplate, Pattern> cache = new WeakHashMap<>();

    StructureBlueprint(ResourceLocation resource, Vec3i pivot, Vec3i size) {
        this.resource = resource;
        this.pivot = pivot;
        this.size = size;
    }

    /** 模板资源 id，供日志与资源契约测试使用。 */
    public ResourceLocation resource() {
        return this.resource;
    }

    /** 核心在模板坐标里的位置（旋转原点）。 */
    public Vec3i pivot() {
        return this.pivot;
    }

    /**
     * 必需格位总数；蓝图不可用时为 0。
     *
     * <p>界面拿它和 {@link StructureCheck#matched()} 拼「进度 1234/7672」。</p>
     *
     * <p><b>只数结构格位</b>：可选装饰格位不计入 —— 否则「进度满了」与「环能用了」
     * 会变成两件事，玩家会在结构已经成立的情况下看到 90% 的进度条。</p>
     */
    public int requiredCells(ServerLevel level) {
        Pattern pattern = this.pattern(level);
        return pattern == null || !pattern.valid ? 0 : pattern.requiredCount();
    }

    // =====================================================================
    // 检测
    // =====================================================================

    /**
     * 在给定旋转下检测蓝图是否成立。
     *
     * <p>顺序是刻意的：<b>先取模板、再预检区块/高度、最后才读方块</b>。区块没加载时读
     * {@code getBlockState} 会触发同步加载（卡服），所以这条顺序既是性能要求也是安全要求。</p>
     *
     * <p>遇到第一个不匹配就返回：返回的 {@code matched} 是「不匹配之前连续匹配的格数」
     * （格位已按 y→x→z 排序，所以这个前缀数稳定可复现，能用于多候选方向择优），
     * 并带上该格位的世界坐标与期望状态。</p>
     */
    public StructureCheck inspect(ServerLevel level, BlockPos corePos, Rotation rotation) {
        Pattern pattern = this.pattern(level);
        if (pattern == null || !pattern.valid) {
            // 模板缺失、为空、或必需格位自相矛盾 —— 永远不成立，绝不「碰巧通过」。
            return StructureCheck.of(FormationState.BLUEPRINT_UNAVAILABLE);
        }

        Vec3i actualSize = this.templateSize(level);
        if (!this.footprintLoaded(level, corePos, rotation, actualSize)) {
            return StructureCheck.of(FormationState.CHUNKS_UNLOADED);
        }

        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int matched = 0;
        // 只遍历**必需**段：可选装饰格位不参与成型判定（缺了环照样成立）。
        int required = pattern.requiredCount();
        for (int i = 0; i < required; i++) {
            int wx = corePos.getX() + pattern.rotatedX(i, rotation);
            int wy = corePos.getY() + pattern.y(i);
            int wz = corePos.getZ() + pattern.rotatedZ(i, rotation);
            BlockState expected = pattern.state(i).rotate(rotation);
            BlockState actual = level.getBlockState(cursor.set(wx, wy, wz));

            if (!actual.is(expected.getBlock())) {
                return StructureCheck.mismatch(FormationState.MISSING_BLOCK,
                        new BlockPos(wx, wy, wz), expected, matched);
            }
            if (!sameOrientation(actual, expected)) {
                return StructureCheck.mismatch(FormationState.WRONG_STATE,
                        new BlockPos(wx, wy, wz), expected, matched);
            }
            matched++;
        }
        return StructureCheck.of(FormationState.FORMED, matched);
    }

    /**
     * 旋转后的水平占位区块是否全部已加载（不强制加载、不申请 ticket）。
     *
     * <p>只看「已加载到 FULL 状态的区块」，{@code hasChunk} 走的是可见区块表，
     * 不会触发任何加载或生成，因此可以安全地按轮询节奏调用。</p>
     */
    public boolean chunksLoaded(ServerLevel level, BlockPos corePos, Rotation rotation) {
        return this.footprintLoaded(level, corePos, rotation, this.templateSize(level));
    }

    // =====================================================================
    // 搭建用电位表（新增 API 缝：给安全搭建方使用）
    // =====================================================================

    /**
     * 列出全部<b>搭建</b>格位的世界坐标与应有状态：先结构格位、后可选装饰格位。
     *
     * <p>本方法<b>只读缓存</b>：命中缓存时零扫描、零世界读取、零写入，也没有区块加载。
     * 缓存未命中会构建一次模式（读模板、不读世界），这与 {@link #inspect} 用的是同一份
     * 缓存条目 —— 因此搭建用的格位表与判定用的格位表<b>必然一致</b>，不会出现
     * 「判定通过但搭建位置不同」的错位。</p>
     *
     * <p><b>两段顺序</b>：结构格位在前（y→x→z 升序，自下而上），可选装饰格位在后
     * （同样 y→x→z）。结构搭完环就能用，装饰是随后补的 —— 顺序即优先级，搭建方按返回值
     * 顺序放就能得到这个效果，不需要它自己判断哪一格是结构、哪一格是装饰。</p>
     *
     * <p>可选格位<b>不参与</b> {@link #inspect}，也不计入 {@link #requiredCells}：
     * 缺了它们环照样成立（旧模板里根本没有这些方块）。</p>
     *
     * @return 不可变列表；蓝图缺失、为空或无效时返回空列表（调用方不得据此认为结构成立）
     */
    public List<Placement> placements(ServerLevel level, BlockPos corePos, Rotation rotation) {
        Pattern pattern = this.pattern(level);
        if (pattern == null || !pattern.valid) {
            return List.of();
        }
        int required = pattern.requiredCount();
        List<Placement> result = new ArrayList<>(pattern.size());
        for (int i = 0; i < pattern.size(); i++) {
            int wx = corePos.getX() + pattern.rotatedX(i, rotation);
            int wy = corePos.getY() + pattern.y(i);
            int wz = corePos.getZ() + pattern.rotatedZ(i, rotation);
            result.add(new Placement(new BlockPos(wx, wy, wz),
                    pattern.state(i).rotate(rotation), i >= required));
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * 在可选装饰格位里查找第一个「模板期望为 {@code expectedBlock}、且世界坐标上实际为
     * {@code actualBlock}」的格位，返回其世界坐标；没有则 {@code null}。
     *
     * <p>只遍历 {@code requiredCount .. size} 的可选段、只读已构建的 Pattern 缓存
     * （不构建整张 placements、不遍历必需格位、不强制加载区块）。用于判定物质转化环的
     * 衬板位上是否装了物质转化端口。</p>
     */
    @Nullable
    public BlockPos firstOptionalCellWithBlock(ServerLevel level, BlockPos corePos, Rotation rotation,
                                               Block expectedBlock, Block actualBlock) {
        Pattern pattern = this.pattern(level);
        if (pattern == null || !pattern.valid || expectedBlock == null || actualBlock == null) {
            return null;
        }
        for (int index = pattern.requiredCount(); index < pattern.size(); index++) {
            if (pattern.state(index).getBlock() != expectedBlock) {
                continue;
            }
            int worldX = corePos.getX() + pattern.rotatedX(index, rotation);
            int worldY = corePos.getY() + pattern.y(index);
            int worldZ = corePos.getZ() + pattern.rotatedZ(index, rotation);
            BlockPos candidate = new BlockPos(worldX, worldY, worldZ);
            if (!level.hasChunkAt(candidate)) {
                continue;
            }
            if (level.getBlockState(candidate).is(actualBlock)) {
                return candidate;
            }
        }
        return null;
    }

    // =====================================================================
    // 模式构建与缓存
    // =====================================================================

    /**
     * 取（必要时构建）本蓝图在当前模板对象上的模式。
     *
     * <p>{@code synchronized} 保护的是弱键表本身（{@link WeakHashMap} 不是线程安全的），
     * 而不是重活：模式的构建也在锁内，因为两个线程同时构建同一份 7,672 格位属于纯浪费，
     * 而构建只需要读一次模板、耗时远低于一次区块遍历。</p>
     */
    @Nullable
    private Pattern pattern(ServerLevel level) {
        StructureTemplate template = level.getStructureManager().get(this.resource).orElse(null);
        if (template == null) {
            return null;
        }
        synchronized (this.cache) {
            Pattern cached = this.cache.get(template);
            if (cached != null) {
                return cached;
            }
            Pattern built = this.build(template);
            this.cache.put(template, built);
            return built;
        }
    }

    private Pattern build(StructureTemplate template) {
        // 尺寸即契约：模板尺寸必须与枚举里声明的资产尺寸逐轴相等。
        // 这条挡住的是「拿一个超大模板去覆盖扫描」的写法 —— 判定必须是对着图纸找方块，
        // 不是把一大片世界当成结构；尺寸不符一律判不可用，绝不退化成扫描。
        Vec3i declared = template.getSize();
        if (!declared.equals(this.size)) {
            return Pattern.invalid();
        }

        Set<Long> excluded = this.excludedOffsets();

        // 先按「每个必需方块出现了几次」验存在性：某个方块一个都没有，说明模板与代码脱节。
        Map<Block, Integer> seenPerBlock = new LinkedHashMap<>();
        List<Supplier<Block>> requiredBlocks = this.requiredBlockSuppliers();
        Map<Long, BlockState> cells = new HashMap<>();

        for (Supplier<Block> block : requiredBlocks) {
            Block required = block.get();
            if (required == null) {
                // 方块没注册（资源包/模组装配异常）：模板校验不得不出结论，直接判不可用。
                return Pattern.invalid();
            }
            // filterBlocks 返回模板坐标（position=ZERO、无镜像、无旋转），
            // 其中 state 是模板里的原始状态；旋转统一留到判定/搭建时做。
            //
            // 无论重复坐标来自多 palette 还是同类型重复条目，一律被下面「重复坐标即无效」
            // 拒掉：多 palette 的随机变体不属于本功能的语义，宁可判不可用，
            // 也不要每 tick 抽一次分支、让判定结果随轮询漂移。
            List<StructureTemplate.StructureBlockInfo> infos =
                    template.filterBlocks(BlockPos.ZERO, samplingSettings(), required);
            int found = 0;
            for (StructureTemplate.StructureBlockInfo info : infos) {
                BlockPos templatePos = info.pos();
                if (templatePos.getX() < 0 || templatePos.getY() < 0 || templatePos.getZ() < 0
                        || templatePos.getX() >= declared.getX()
                        || templatePos.getY() >= declared.getY()
                        || templatePos.getZ() >= declared.getZ()) {
                    // 落在模板包围盒外的条目 —— 模板自身损坏，不能拿来判定。
                    return Pattern.invalid();
                }
                if (templatePos.equals(this.pivot)) {
                    // 核心格位属于原版锚定核心（它由方块实体自己占着，既不建也不拆）。
                    // 蓝图一旦在这里要求方块，就会把核心本身判成「错的」，所以直接判不可用。
                    return Pattern.invalid();
                }
                BlockPos relative = templatePos.subtract(this.pivot);
                long key = relative.asLong();
                if (excluded.contains(key)) {
                    // 经批准的馈通例外：这个格位不参与判定（球体允许线缆穿过那一块界膜）。
                    continue;
                }
                if (cells.put(key, info.state()) != null) {
                    // 同一坐标被要求两次（两个方块类型重叠，或同类型重复）：模板自相矛盾。
                    return Pattern.invalid();
                }
                found++;
            }
            seenPerBlock.put(required, found);
        }

        for (Map.Entry<Block, Integer> entry : seenPerBlock.entrySet()) {
            if (entry.getValue() == 0) {
                // 必需方块在模板里完全不存在：模板缺失/资源没打进去/方块的模组没装。
                return Pattern.invalid();
            }
        }
        if (cells.isEmpty()) {
            return Pattern.invalid();
        }

        // 可选装饰格位：与必需格位同一套位置/重复校验，但**不要求存在**——
        // 旧模板（或玩家自定义模板）里没有这些方块是合法状态，那时本段就是空表。
        // 与必需格位的 key 集合相斥：同一坐标既要求成立又允许装饰会让判定与搭建互相打架，
        // 直接判模板自相矛盾。
        Map<Long, BlockState> optionalCells = new HashMap<>();
        for (Supplier<Block> block : this.optionalBlockSuppliers()) {
            Block optional = block.get();
            if (optional == null) {
                // 可选方块没注册（模组装配异常）：装饰只是装饰，跳过即可，不该让整份蓝图失效。
                continue;
            }
            List<StructureTemplate.StructureBlockInfo> infos =
                    template.filterBlocks(BlockPos.ZERO, samplingSettings(), optional);
            for (StructureTemplate.StructureBlockInfo info : infos) {
                BlockPos templatePos = info.pos();
                if (templatePos.getX() < 0 || templatePos.getY() < 0 || templatePos.getZ() < 0
                        || templatePos.getX() >= declared.getX()
                        || templatePos.getY() >= declared.getY()
                        || templatePos.getZ() >= declared.getZ()) {
                    return Pattern.invalid();
                }
                if (templatePos.equals(this.pivot)) {
                    return Pattern.invalid();
                }
                BlockPos relative = templatePos.subtract(this.pivot);
                long key = relative.asLong();
                if (excluded.contains(key)) {
                    continue;
                }
                if (cells.containsKey(key)) {
                    // 同一个坐标既被要求成立、又被声明为可选装饰：模板自相矛盾。
                    return Pattern.invalid();
                }
                if (optionalCells.put(key, info.state()) != null) {
                    return Pattern.invalid();
                }
            }
        }

        // 排序：两段各自 y→x→z（与原版 StructureTemplate 的排序一致），保证遍历顺序稳定。
        List<Long> requiredKeys = sorted(cells.keySet());
        List<Long> optionalKeys = sorted(optionalCells.keySet());
        int requiredCount = requiredKeys.size();
        int count = requiredCount + optionalKeys.size();
        int[] xs = new int[count];
        int[] ys = new int[count];
        int[] zs = new int[count];
        BlockState[] states = new BlockState[count];
        for (int i = 0; i < count; i++) {
            boolean isRequired = i < requiredCount;
            long key = isRequired ? requiredKeys.get(i) : optionalKeys.get(i - requiredCount);
            xs[i] = BlockPos.getX(key);
            ys[i] = BlockPos.getY(key);
            zs[i] = BlockPos.getZ(key);
            states[i] = isRequired ? cells.get(key) : optionalCells.get(key);
        }
        return new Pattern(xs, ys, zs, states, requiredCount, true);
    }

    /** 把一组相对偏移按 y→x→z 升序排好（判定顺序与搭建顺序共用同一个规则）。 */
    private static List<Long> sorted(Set<Long> keys) {
        List<Long> result = new ArrayList<>(keys);
        result.sort((a, b) -> {
            int ya = BlockPos.getY(a);
            int yb = BlockPos.getY(b);
            if (ya != yb) {
                return Integer.compare(ya, yb);
            }
            int xa = BlockPos.getX(a);
            int xb = BlockPos.getX(b);
            if (xa != xb) {
                return Integer.compare(xa, xb);
            }
            return Integer.compare(BlockPos.getZ(a), BlockPos.getZ(b));
        });
        return result;
    }

    /**
     * 模板坐标下的取样设置：无镜像、无旋转、无包围盒裁剪。
     *
     * <p>不设随机源也不设 palette：#1.21 的 {@code filterBlocks} 会遍历模板的<b>所有</b> palette，
     * 我们在 {@link #build} 里用「同一坐标不得出现两次」把多 palette 模板判为不可用 ——
     * 抽随机 palette 会让判定结果随轮询变化，那正是要避免的不确定性。</p>
     */
    private static StructurePlaceSettings samplingSettings() {
        return new StructurePlaceSettings();
    }

    /** 本蓝图要求校验的方块类型。取 {@code Supplier} 而不是 {@code Block}，避免过早触发注册表解析。 */
    private List<Supplier<Block>> requiredBlockSuppliers() {
        return switch (this) {
            case CENTRAL_SPHERE -> List.of(
                    ModBlocks.VOID_MEMBRANE::get,
                    ModBlocks.VOID_LATTICE::get,
                    ModBlocks.VOID_STABILIZER::get,
                    ModBlocks.VOID_CONVERGENCE_NODE::get);
            case MATTER_CONVERSION_RING -> List.of(
                    ModBlocks.MATTER_CONVERSION_CONTROLLER::get,
                    ModBlocks.MATTER_CONVERSION_RAIL::get,
                    ModBlocks.MATTER_CONVERSION_COIL::get,
                    ModBlocks.MATTER_CONVERSION_LENS::get,
                    ModBlocks.MATTER_CONVERSION_JUNCTION::get,
                    ModBlocks.MATTER_CONVERSION_ANCHOR::get);
            // 编织环：两种自有硬件 + 与转换环共享的导轨/锚块 + 本轮新增的三个模块。
            // 共享格位必须在这里列出，否则 filterBlocks 会漏掉那 147 格 —— 它们既不计入
            // 必需格位、也不会被判定，等于凭空少掉一块结构。
            case VOID_WEAVING_RING -> List.of(
                    ModBlocks.VOID_WEAVING_FRAME::get,
                    ModBlocks.VOID_WEAVING_FILAMENT::get,
                    ModBlocks.MATTER_CONVERSION_RAIL::get,
                    ModBlocks.MATTER_CONVERSION_ANCHOR::get,
                    ModBlocks.VOID_WEAVING_COUPLER::get,
                    ModBlocks.VOID_WEAVING_PHASE_ALIGNER::get,
                    ModBlocks.VOID_WEAVING_CONTROLLER::get);
        };
    }

    /**
     * 本蓝图的<b>可选装饰</b>方块类型：只作为搭建目标，不参与成型判定，也不要求模板里存在。
     *
     * <p>物质转换环的 {@code matter_conversion_infill} 用来在视觉上填掉导轨之间的长缺口
     * （854 格）。它们<b>不</b>属于原六个结构类型，{@link #requiredCells} 与
     * {@link #inspect} 一个都不数 —— 旧模板里没有这些方块时，这里返回空表，
     * 本蓝图的行为与加入该特性之前完全一致。</p>
     *
     * <p>取 {@code Supplier} 的理由与 {@link #requiredBlockSuppliers} 相同：避免过早触发
     * 注册表解析。</p>
     */
    private List<Supplier<Block>> optionalBlockSuppliers() {
        return switch (this) {
            case MATTER_CONVERSION_RING -> List.of(ModBlocks.MATTER_CONVERSION_INFILL::get);
            case CENTRAL_SPHERE, VOID_WEAVING_RING -> List.of();
        };
    }

    /**
     * 被豁免的规范相对偏移（模板坐标减 pivot，<b>旋转前</b>的坐标系）。
     *
     * <p>球体豁免 {(0,-2,24)}，即模板坐标 (24,22,48) 的那一块界膜：成型后允许线缆从这里穿过，
     * 所以它不计入必需格位。豁免在旋转之前生效，因此四个旋转方向都自动一致。</p>
     */
    private Set<Long> excludedOffsets() {
        return switch (this) {
            case CENTRAL_SPHERE -> Set.of(BlockPos.asLong(0, -2, 24));
            case MATTER_CONVERSION_RING -> Set.of();
            // 编织环不豁免任何格位：与转换环共享的那 147 格是真实的结构格位，
            // 豁免它们等于让「拆掉共享导轨」不产生任何结论。
            case VOID_WEAVING_RING -> Set.of();
        };
    }

    /**
     * 尺寸预检用的模板尺寸：<b>就是资产侧声明的尺寸</b>。
     *
     * <p>模板的真实尺寸在 {@link #build} 里已经参与契约校验（必须与声明值逐轴相等，否则判不可用），
     * 所以这里再查一次模板只会多一次 manager 查找、还得为「不符时用哪个」编一套规则。
     * 直接用声明值：蓝图不可用时反正会先返回 {@code BLUEPRINT_UNAVAILABLE}，走不到这里。</p>
     */
    private Vec3i templateSize(ServerLevel level) {
        return this.size;
    }

    /**
     * 旋转后的占位（水平区块 + 建筑高度）是否都在可安全读取的范围内。
     *
     * <p>高度越界时 {@code getBlockState} 只会返回 {@code VOID_AIR}（那是假的不匹配，
     * 不是玩家的错），所以越界也必须归入 {@link FormationState#CHUNKS_UNLOADED}：
     * 「现在判不了」，而不是「你搭错了」。</p>
     */
    private boolean footprintLoaded(ServerLevel level, BlockPos corePos, Rotation rotation, Vec3i templateSize) {
        int minCanonicalX = -this.pivot.getX();
        int maxCanonicalX = templateSize.getX() - 1 - this.pivot.getX();
        int minCanonicalZ = -this.pivot.getZ();
        int maxCanonicalZ = templateSize.getZ() - 1 - this.pivot.getZ();
        int minOffsetY = -this.pivot.getY();
        int maxOffsetY = templateSize.getY() - 1 - this.pivot.getY();

        int minY = corePos.getY() + minOffsetY;
        int maxY = corePos.getY() + maxOffsetY;
        if (minY < level.getMinBuildHeight() || maxY >= level.getMaxBuildHeight()) {
            return false;
        }

        // 水平包围盒：把四个角点各自旋转后取极值（90°/270° 会把 x/z 尺寸互换）。
        int minX = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (int cx : new int[]{minCanonicalX, maxCanonicalX}) {
            for (int cz : new int[]{minCanonicalZ, maxCanonicalZ}) {
                int rx = rotatedOffsetX(rotation, cx, cz);
                int rz = rotatedOffsetZ(rotation, cx, cz);
                minX = Math.min(minX, rx);
                maxX = Math.max(maxX, rx);
                minZ = Math.min(minZ, rz);
                maxZ = Math.max(maxZ, rz);
            }
        }

        int minChunkX = SectionPos.blockToSectionCoord(corePos.getX() + minX);
        int maxChunkX = SectionPos.blockToSectionCoord(corePos.getX() + maxX);
        int minChunkZ = SectionPos.blockToSectionCoord(corePos.getZ() + minZ);
        int maxChunkZ = SectionPos.blockToSectionCoord(corePos.getZ() + maxZ);
        for (int cx = minChunkX; cx <= maxChunkX; cx++) {
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                if (!level.hasChunk(cx, cz)) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * 与 {@link BlockPos#rotate(Rotation)} 完全一致的偏移旋转（x 分量）。
     *
     * <p>这里自己算而不是 {@code new BlockPos(x, 0, z).rotate(r).getX()}：预检每次检测都跑，
     * 而每格位都分配对象是没必要的开销。顺序/正负号必须与原版逐字对齐，否则预检会漏掉区块。</p>
     */
    private static int rotatedOffsetX(Rotation rotation, int x, int z) {
        return switch (rotation) {
            case CLOCKWISE_90 -> -z;
            case CLOCKWISE_180 -> -x;
            case COUNTERCLOCKWISE_90 -> z;
            default -> x;
        };
    }

    /** 与 {@link BlockPos#rotate(Rotation)} 完全一致的偏移旋转（z 分量）。 */
    private static int rotatedOffsetZ(Rotation rotation, int x, int z) {
        return switch (rotation) {
            case CLOCKWISE_90 -> x;
            case CLOCKWISE_180 -> -z;
            case COUNTERCLOCKWISE_90 -> -x;
            default -> z;
        };
    }

    /**
     * 朝向是否一致：只比 {@code FACING} 与 {@code AXIS} 两个属性。
     *
     * <p>不做整状态相等比较是有意的：球体方块没有这些属性（恒等），而环硬件可能带
     * 水logged 之类的无关属性，玩家用桶点一下就「不合格」是不合理的手感。</p>
     */
    private static boolean sameOrientation(BlockState actual, BlockState expected) {
        if (expected.hasProperty(BlockStateProperties.FACING)) {
            if (!actual.hasProperty(BlockStateProperties.FACING)) {
                return false;
            }
            Direction wanted = expected.getValue(BlockStateProperties.FACING);
            if (actual.getValue(BlockStateProperties.FACING) != wanted) {
                return false;
            }
        }
        if (expected.hasProperty(BlockStateProperties.AXIS)) {
            if (!actual.hasProperty(BlockStateProperties.AXIS)) {
                return false;
            }
            Direction.Axis wanted = expected.getValue(BlockStateProperties.AXIS);
            if (actual.getValue(BlockStateProperties.AXIS) != wanted) {
                return false;
            }
        }
        return true;
    }

    /**
     * 从一份模板抽出来的必需格位（不可变）。
     *
     * <p><b>刻意不持有 {@link StructureTemplate} 引用</b>：它是 {@link WeakHashMap} 的键，
     * 值若反持键，弱引用永远清不掉，缓存会随资源重载无限增长。</p>
     */
    private static final class Pattern {

        private final int[] xs;
        private final int[] ys;
        private final int[] zs;
        private final BlockState[] states;
        /**
         * 必需格位数：数组前 {@code requiredCount} 项是结构格位（参与判定），
         * 之后是可选装饰格位（只作为搭建目标）。
         */
        private final int requiredCount;
        private final boolean valid;

        private Pattern(int[] xs, int[] ys, int[] zs, BlockState[] states,
                        int requiredCount, boolean valid) {
            this.xs = xs;
            this.ys = ys;
            this.zs = zs;
            this.states = states;
            this.requiredCount = requiredCount;
            this.valid = valid;
        }

        static Pattern invalid() {
            return new Pattern(new int[0], new int[0], new int[0], new BlockState[0], 0, false);
        }

        int size() {
            return this.xs.length;
        }

        /** 必需格位数（判定与进度用这个，不是 {@link #size()}）。 */
        int requiredCount() {
            return this.requiredCount;
        }

        int y(int i) {
            return this.ys[i];
        }

        BlockState state(int i) {
            return this.states[i];
        }

        /** 旋转后的 x 偏移（不分配对象，热路径每格位调用一次）。 */
        int rotatedX(int i, Rotation rotation) {
            int x = this.xs[i];
            int z = this.zs[i];
            return switch (rotation) {
                case CLOCKWISE_90 -> -z;
                case CLOCKWISE_180 -> -x;
                case COUNTERCLOCKWISE_90 -> z;
                default -> x;
            };
        }

        /** 旋转后的 z 偏移。 */
        int rotatedZ(int i, Rotation rotation) {
            int x = this.xs[i];
            int z = this.zs[i];
            return switch (rotation) {
                case CLOCKWISE_90 -> x;
                case CLOCKWISE_180 -> -z;
                case COUNTERCLOCKWISE_90 -> -x;
                default -> z;
            };
        }
    }
}
