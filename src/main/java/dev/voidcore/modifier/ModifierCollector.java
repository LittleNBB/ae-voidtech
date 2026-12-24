package dev.voidcore.modifier;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.jetbrains.annotations.Nullable;

import dev.voidcore.VoidCoreConfig;

/**
 * 收集层：把「玩家买了哪些升级节点、各多少级」折算成一份不可变的
 * {@link CalculationContext}。
 *
 * <h2>为什么需要它</h2>
 * <p>M2-057 的分层设计里，这一层是唯一知道「哪个节点买了、效果是什么」的地方
 * （`docs/design/MODIFIER_ARCHITECTURE.md` §2.1 的「收集层」）。它把</p>
 * <pre>
 *   UpgradeLevels（节点 id → 等级）
 *        ↓ 查节点定义的 effects
 *   List&lt;FactorContribution&gt;
 *        ↓ FactorMerger 按每个因子的 allowedOps 合并
 *   CalculationContext（不可变，CoreMath 的唯一入参）
 * </pre>
 * <p>三者的职责严格分开：{@code CoreMath} 不认识节点与等级；本类不做数学;
 * {@link FactorMerger} 只做合并。</p>
 *
 * <h2>来源不限于升级节点</h2>
 * <p>{@link FactorContribution#sourceId()} 是通用的 String，约定：</p>
 * <ul>
 *   <li>升级节点：{@code upgrade:<nodeId>}</li>
 *   <li>模块（未来）：{@code module:<moduleId>}</li>
 * </ul>
 * <p>用户裁决「模块可以向任意多个因子提供贡献，不存在单一全局 moduleMultiplier」。
 * 本类因此<b>不假设来源只有节点</b>：它接受一个「已收集好的贡献列表」，
 * 节点收集只是一个便利重载。</p>
 *
 * <h2>为什么它不是静态单例状态</h2>
 * <p>本类<b>没有可变静态字段</b>。所有方法都是纯函数：给定相同的
 * (levels, snapshot, params, state)，永远返回逐位相同的 Context。
 * 这是「计算结果确定性」测试的前提。</p>
 */
public final class ModifierCollector {

    private ModifierCollector() {
    }

    /**
     * 「物质转换环」模块在因子诊断里的来源标识。
     *
     * <p>模块来源的约定格式是 {@code module:<id>}（见类注释 §来源不限于升级节点）。
     * 模块与升级节点共用同一条 {@link FactorContribution} 管道，因此诊断轨迹里
     * 一眼能分辨「这条 +25% 是玩家买的节点给的，还是多方块结构给的」。</p>
     */
    public static final String MODULE_MATTER_CONVERSION_RING = "module:matter_conversion_ring";
    public static final double RING_BATCH_RATIO_BONUS = 0.25D;
    public static final double RING_EFFICIENCY_BONUS = 0.10D;

    /**
     * 「虚境编织环」模块在因子诊断里的来源标识。
     *
     * <p>第二条模块来源，与 {@link #MODULE_MATTER_CONVERSION_RING} 并列：
     * 两个环给的是不同因子（一个是吞吐+效率，一个是联系度加成），
     * 诊断轨迹里必须能分辨「这个 +25% 是哪个环给的」。</p>
     */
    public static final String MODULE_VOID_WEAVING_RING = "module:void_weaving_ring";

    /**
     * 物质转换环模块的贡献集合（<b>不可变、2 条</b>）。
     *
     * <h2>数值与合并语义（初始试玩平衡，2026-12-05）</h2>
     * <ul>
     *   <li>{@code throughput.batch_ratio} + {@code ADD} {@code 0.25}：
     *       批次系数是 {@code (1 + Σratio)}，加 25 个百分点 ⇒ {@code ×1.25}。
     *       选 ADD 而不是 MULTIPLY 与既有口径一致（两个 +10% 得 1.20，不是 1.21）；</li>
     *   <li>{@code output.efficiency} + {@code MULTIPLY} {@code 0.10}：
     *       {@link MergeRule#MULTIPLY} 的实现是 {@code current × (1 + v)}，
     *       所以写 0.10 表示 η 提高 10%（不是 0.10 倍）。</li>
     * </ul>
     *
     * <p>两个因子的范围夹取（ratio 下界 -0.99、η 上界 4.0）由
     * {@link FactorDef} 在 {@link FactorMerger} 里执行，本表不做二次夹取 ——
     * 两处各夹一遍迟早分叉。</p>
     *
     * <p><b>为什么是静态常量而不是每 tick new</b>：本条贡献没有随状态变化的字段，
     * 内容恒定；写成不可变常量后，热路径上「有没有模块」退化成一次引用比较/长度判断，
     * 零分配。调用方也拿不到可变视图去改它（{@code List.of} 不可变）。</p>
     */
    private static final List<FactorContribution> RING_MODULE_CONTRIBUTIONS = List.of(
            new FactorContribution(FactorRegistry.THROUGHPUT_BATCH_RATIO,
                    MergeRule.ADD, RING_BATCH_RATIO_BONUS, MODULE_MATTER_CONVERSION_RING),
            new FactorContribution(FactorRegistry.OUTPUT_EFFICIENCY,
                    MergeRule.MULTIPLY, RING_EFFICIENCY_BONUS, MODULE_MATTER_CONVERSION_RING));

    /**
     * 物质转换环模块的贡献：<b>只有球体与环同时成型</b>才给。
     *
     * <p>两个条件缺一不可，理由写在 {@code MatterConversionRing#inspect} 的调用前提里：
     * 环的配向由球体成型后的球心+旋转唯一确定，没有球体就没有「已匹配的旋转」，
     * 此时谈「环生效」没有意义。所以这里不做「球体或环」的或运算。</p>
     *
     * <p><b>每次判定都从实时结构状态重算</b>：本方法只吃两个布尔，不缓存、不落盘。
     * 于是「读档」「换维度」「拆一块」都不会留下重复加成 —— 没有可被污染的状态，
     * 也就没有需要清理的残留。</p>
     *
     * @param sphereFormed 中央球体当前是否成型（来自 {@code FormationState.FORMED}）
     * @param ringFormed   物质转换环当前是否成型
     * @return 生效时返回 2 条不可变贡献；否则返回空列表
     * @see #moduleContributions(boolean, boolean, boolean, double) 需要计入虚境编织环时用四参版本
     */
    public static List<FactorContribution> moduleContributions(boolean sphereFormed,
                                                             boolean ringFormed) {
        // 桥接重载：不传编织环参数 = 「编织环没成型 / 零加成」，行为与改造前逐位相同。
        return moduleContributions(sphereFormed, ringFormed, false, 0.0D);
    }

    /**
     * 两个多方块模块的贡献：物质转换环（2 条）+ 虚境编织环（0 或 1 条）。
     *
     * <p>物质转换环那 2 条的生效条件<b>一个字都没改</b>（仍是
     * {@code sphereFormed && ringFormed}），编织环是<b>追加</b>的独立来源：
     * 它只贡献 {@code output.contact_bonus} 一条，加多少由
     * {@code CrystalReturn.weavingBonusRatio} 按投入进度给出。</p>
     *
     * <p><b>只有成型时才加，拆环即停</b>：本方法只看两个布尔与一个比例，不缓存；
     * 而「已投入多少」存在核心 BE 里，所以拆掉环再建回来，进度不会丢、
     * 加成也不会重复叠加。</p>
     *
     * <p><b>这里不做范围夹取</b>：{@code contact_bonus} 的上下界由 {@link FactorDef}
     * 在 {@link FactorMerger} 里执行 —— 两处各夹一遍迟早分叉。</p>
     *
     * @param sphereFormed       中央球体当前是否成型
     * @param ringFormed         物质转换环当前是否成型
     * @param weavingRingFormed  虚境编织环当前是否成型
     * @param weavingBonusRatio  编织环按进度折算出的加成量（{@code <=0} 或非有限 = 不加）
     * @return 不可变列表；两条来源都没生效时返回 {@code List.of()}
     */
    public static List<FactorContribution> moduleContributions(boolean sphereFormed,
                                                             boolean ringFormed,
                                                             boolean weavingRingFormed,
                                                             double weavingBonusRatio) {
        boolean matterRing = sphereFormed && ringFormed;
        // 非有限值也当「没有加成」：NaN 一旦进 FactorMerger 会污染整个因子的合并结果
        // （NaN 参与任何算术都是 NaN），表现为「放了环之后产量显示 NaN」。
        boolean weaveRing = weavingRingFormed
                && Double.isFinite(weavingBonusRatio) && weavingBonusRatio > 0.0D;

        if (!matterRing && !weaveRing) {
            return List.of();
        }
        if (matterRing && !weaveRing) {
            return RING_MODULE_CONTRIBUTIONS;   // 常见路径：零分配
        }
        if (!matterRing) {
            return List.of(new FactorContribution(FactorRegistry.OUTPUT_CONTACT_BONUS,
                    MergeRule.ADD, weavingBonusRatio, MODULE_VOID_WEAVING_RING));
        }
        // 两个环同时成型：物质转换环的 2 条 + 编织环的 1 条（不可变，调用方拿不到可变视图）。
        return List.of(
                new FactorContribution(FactorRegistry.THROUGHPUT_BATCH_RATIO,
                        MergeRule.ADD, RING_BATCH_RATIO_BONUS, MODULE_MATTER_CONVERSION_RING),
                new FactorContribution(FactorRegistry.OUTPUT_EFFICIENCY,
                        MergeRule.MULTIPLY, RING_EFFICIENCY_BONUS, MODULE_MATTER_CONVERSION_RING),
                new FactorContribution(FactorRegistry.OUTPUT_CONTACT_BONUS,
                        MergeRule.ADD, weavingBonusRatio, MODULE_VOID_WEAVING_RING));
    }

    /**
     * 从升级等级收集全部因子贡献。
     *
     * <p><b>隔离节点不贡献</b>：{@code snapshot.quarantined()} 里的节点即使有等级
     * 也不参与——它们的效果在加载期就已被判为非法，让它们生效等于绕过校验。
     * 这与 {@code UpgradePurchaseGate} 的 fail-closed 口径一致。</p>
     *
     * <p><b>禁用节点不贡献</b>：{@code enabled=false} 的节点参与拓扑校验，但不进
     * 购买与效果计算（{@code UpgradeNode} 的语义约定）。即使存档里保留了它们的等级，
     * 也在收集边界跳过，不改写存档数据。</p>
     *
     * <p><b>未知节点静默跳过</b>：等级表里可能有历史遗留的 id（节点被删了、
     * 改名了）。那不该报错——玩家存档里留着一个不存在的节点是正常的，
     * 只是它不产生贡献。真正的数据错误（未知因子、非法 op）已经在加载期
     * 被 {@code UpgradeTreeValidator} 隔离掉了。</p>
     *
     * @param levels   节点 id → 等级（{@code null} 视为全 0 级）
     * @param snapshot 当前升级树快照（可为 {@code null}：没有树就没有贡献）
     * @return 贡献列表（不可变；顺序按节点在快照中的定义顺序，保证确定性）
     */
    public static List<FactorContribution> collectContributions(
            @Nullable dev.voidcore.logic.UpgradeLevels levels,
            @Nullable dev.voidcore.upgrade.UpgradeTreeSnapshot snapshot) {

        if (levels == null || snapshot == null) {
            return List.of();
        }
        // 委托给纯 JDK 核心（可测的那一份），避免两处各写一遍遍历逻辑。
        return collectContributionsWith(
                nodeId -> levelOf(levels, nodeId),
                snapshot.validNodes(),
                snapshot.quarantined().keySet());
    }

    /**
     * 取某节点在某存档里的等级。
     *
     * <p><b>为什么不用 {@code UpgradeTree.levelOf}</b>：那是旧硬编码表路径
     * （{@code ResourceLocation} 转换 + 裸名/带命名空间两种写法兼容）。
     * 数据驱动的节点 id 是 {@code snapshot} 里的字符串，直接按字符串查更直接。</p>
     *
     * <p><b>注意本方法触碰 MC 类型</b>（{@code ResourceLocation}），所以本类整体
     * 不能出现在 {@code test} 源集的依赖链上。可测的部分被抽到
     * {@link #collectContributionsWith(LevelSource, List, java.util.Set)}——
     * 那里只吃一个 {@code (String) → int} 的函数，纯 JDK。</p>
     */
    private static int levelOf(dev.voidcore.logic.UpgradeLevels levels, String nodeId) {
        if (levels == null || nodeId == null) {
            return 0;
        }
        // 先按 UpgradeTree 的规范化路径查（它处理了裸名 → voidcore: 的转换）
        int viaTree = dev.voidcore.logic.NodeIds.levelOf(levels, nodeId);
        if (viaTree != 0) {
            return viaTree;
        }
        // 回退：数据包节点的 id 可能带命名空间（"othermod:foo"），
        // UpgradeTree.levelOf 的 idOf() 只对已知裸名做前缀补全，其余原样旁路。
        // 所以这里再试一次直接解析。
        var rl = net.minecraft.resources.ResourceLocation.tryParse(nodeId);
        if (rl == null) {
            rl = net.minecraft.resources.ResourceLocation.tryParse(
                    dev.voidcore.VoidCore.MODID + ":" + nodeId);
        }
        return rl == null ? 0 : levels.levelOf(rl);
    }

    /**
     * 「节点 id → 等级」的查询函数。
     *
     * <p>抽成函数式接口是为了让收集逻辑<b>可以在纯 JUnit 下测试</b>——
     * 真实的实现要碰 MC 存档类型，而测试只需要一个 Map。</p>
     */
    @FunctionalInterface
    public interface LevelSource {
        int levelOf(String nodeId);
    }

    /**
     * 收集逻辑的<b>纯 JDK 核心</b>：不碰 MC 类型，可在 {@code test} 源集直接测。
     *
     * @param levelSource 节点 id → 等级
     * @param nodes       已验证的节点（{@code snapshot.validNodes()}）
     * @param quarantined 被隔离的节点 id 集合（这些即使有等级也不贡献）
     */
    public static List<FactorContribution> collectContributionsWith(
            LevelSource levelSource,
            List<dev.voidcore.upgrade.UpgradeNode> nodes,
            java.util.Set<String> quarantined) {

        if (levelSource == null || nodes == null) {
            return List.of();
        }
        java.util.Set<String> skip = quarantined == null ? java.util.Set.of() : quarantined;

        List<FactorContribution> out = new ArrayList<>();
        // 按节点的定义顺序遍历，而不是按等级表的顺序 ——
        // 等级表的顺序取决于玩家购买历史，用它会让「同样的存档内容、不同的购买顺序」
        // 产生不同的合并中间态（虽然结果相同，但诊断轨迹会漂移）。
        for (dev.voidcore.upgrade.UpgradeNode node : nodes) {
            if (node == null || !node.enabled() || skip.contains(node.id())) {
                continue;   // 非隔离且启用的节点才贡献
            }
            int level = levelSource.levelOf(node.id());
            if (level <= 0) {
                continue;
            }
            List<NodeEffect> effects = node.effects();
            if (effects == null || effects.isEmpty()) {
                continue;
            }
            for (NodeEffect effect : effects) {
                if (effect == null) {
                    continue;
                }
                NodeEffect.Validation v = effect.validate();
                FactorContribution c = effect.toContribution(level, node.id(), v);
                if (c != null) {
                    out.add(c);
                }
                // c == null 有两种原因：未购买（这里已排除）或校验失败。
                // 校验失败的节点在加载期已被隔离，理论上到不了这里；
                // 若真到了，静默跳过比抛异常更安全（不让一个坏节点崩掉整个核心）。
            }
        }
        return List.copyOf(out);
    }

    /**
     * 把贡献合并成最终的因子值表（含诊断轨迹）。
     *
     * @param contributions 来自任意来源的贡献
     * @param collectTraces 是否构建诊断轨迹（正常 tick 传 {@code false} 省分配）
     */
    public static FactorMerger.Result merge(List<FactorContribution> contributions,
                                            boolean collectTraces) {
        return FactorMerger.merge(contributions == null ? List.of() : contributions,
                collectTraces);
    }

    /**
     * 生产路径的<b>唯一入口</b>：等级 + 快照 + 配置 + 运行期状态 → {@link CalculationContext}。
     *
     * <h2>运算顺序（不可调换）</h2>
     * <ol>
     *   <li>从 {@code params} 取配置基线（联系度映射、追随、吞吐）；</li>
     *   <li>合并升级与模块贡献，计算吞吐、联系衰减时长和六个输出因子；</li>
     *   <li>两者合成 Context，再把运行期状态塞进去。</li>
     * </ol>
     *
     * <p><b>为什么输出侧不能也读 params</b>：那会让旧字段（{@code maxAePerTick}、
     * {@code outputBonusPerLevel}、{@code contactCurveExp}）留在生产路径上，
     * 形成「新旧两套真相」。用户裁决明确：不保留新旧公式并行或隐式回退。</p>
     *
     * @param levels       玩家升级等级表
     * @param snapshot     当前升级树快照
     * @param params       配置快照（只取非输出侧字段）
     * @param currentContact 上一 tick 的联系度
     * @param emaRate      上一 tick 的平滑吞吐
     * @param decayStart   下降起始 tick（-1 = 不在下降）
     * @param decayFrom    下降起点联系度
     * @param collectTraces 是否构建诊断轨迹
     */
    public static CalculationContext collect(
            @Nullable dev.voidcore.logic.UpgradeLevels levels,
            @Nullable dev.voidcore.upgrade.UpgradeTreeSnapshot snapshot,
            VoidCoreConfig.Params params,
            double currentContact, double emaRate,
            long decayStart, double decayFrom,
            boolean collectTraces) {
        return collect(levels, snapshot, params, currentContact, emaRate,
                decayStart, decayFrom, collectTraces, List.of());
    }

    /**
     * 生产路径的<b>完整入口</b>：在升级节点贡献之外，再并入一组<b>模块贡献</b>。
     *
     * <h2>为什么不另开一条合并链</h2>
     * <p>模块与节点走的是同一条 {@link FactorContribution} 管道、同一个
     * {@link FactorMerger}。若为模块单独算一遍再「叠加」到结果上，
     * 就会出现两次夹取与两套执行顺序（{@code ADD → MULTIPLY → MIN → MAX → OVERRIDE}），
     * 而 {@link MergeRule#OVERRIDE} 与 {@code MIN} 的语义在「先各自合并再叠加」下是错的
     * —— 后者需要看到全部来源，才能决定谁最终胜出。所以这里只是<b>往同一个列表里追加</b>。</p>
     *
     * <h2>不修改入参</h2>
     * <p>{@link #moduleContributions} 返回的是 {@code List.of(...)} 的不可变实例，
     * {@link #collectContributions} 返回的也是 {@code List.copyOf} 的结果。
     * 因此本方法<b>必须</b>新建一个 {@code ArrayList} 再追加：直接
     * {@code nodeContributions.addAll(...)} 会抛 {@code UnsupportedOperationException}，
     * 表现为「放了多方块结构就崩服」。</p>
     *
     * <h2>顺序为什么是「节点在前、模块在后」</h2>
     * <p>{@link FactorMerger} 按 {@link MergeRule#executionOrder()} 分轮合并，
     * 同一轮内各来源的值满足交换律（ADD 是加法、MULTIPLY 是连乘、MIN/MAX 是取极值），
     * 所以顺序不影响最终数值。固定成「节点在前」只为让诊断轨迹稳定可读
     * （先看到玩家的升级，再看到结构的加成）。</p>
     *
     * @param collectTraces        是否构建诊断轨迹（正常 tick 传 {@code false}）
     * @param moduleContributions  模块贡献（可空 = 无模块生效；不会被本方法修改）
     */
    public static CalculationContext collect(
            @Nullable dev.voidcore.logic.UpgradeLevels levels,
            @Nullable dev.voidcore.upgrade.UpgradeTreeSnapshot snapshot,
            VoidCoreConfig.Params params,
            double currentContact, double emaRate,
            long decayStart, double decayFrom,
            boolean collectTraces,
            @Nullable List<FactorContribution> moduleContributions) {

        java.util.Objects.requireNonNull(params, "params");

        List<FactorContribution> nodeContributions = collectContributions(levels, snapshot);
        // 合并两份来源，但**不**改动其中任何一个（两个都是不可变列表）。
        List<FactorContribution> contributions;
        if (moduleContributions == null || moduleContributions.isEmpty()) {
            contributions = nodeContributions;
        } else {
            List<FactorContribution> combined =
                    new ArrayList<>(nodeContributions.size() + moduleContributions.size());
            combined.addAll(nodeContributions);
            combined.addAll(moduleContributions);
            contributions = List.copyOf(combined);
        }
        FactorMerger.Result merged = merge(contributions, collectTraces);

        return new CalculationContext(
                // ---- 联系度目标映射：来自配置（不是因子）----
                params.contactQReference,
                params.contactLogBend,
                0.0D,                       // capBonus：暂无节点声明，默认 0
                1.0D,                       // capBase：默认 1.0
                params.contactMax,          // capLimit：旧 contactMax 作为外部限制
                // ---- 联系度追随：上升来自配置，下降时长叠加节点贡献 ----
                params.contactRiseMinPerTick,
                params.contactRiseTicksMax,
                contactDecayTicksOf(merged, params.contactDecayTicks),
                // ---- 吞吐（Phase 2 三维结构）----
                //   单次吞吐量 = (throughput.base + Σ batch_bonus) × (1 + Σ batch_ratio)
                //   吞噬间隔   = 20t × Π interval_remaining
                // 这两个值在收集层算好，CoreMath 只认「单次量」与「间隔」两个标量。
                batchOf(merged),
                intervalOf(merged),
                // ---- 输出：六个因子，全部来自 FactorMerger ----
                merged.get(FactorRegistry.OUTPUT_BASE_AE),
                merged.get(FactorRegistry.OUTPUT_MAX_VOID_ENERGY),
                merged.get(FactorRegistry.OUTPUT_CONTACT_BONUS),
                merged.get(FactorRegistry.OUTPUT_MULTIPLIER_BONUS),
                merged.get(FactorRegistry.OUTPUT_EFFICIENCY),
                merged.get(FactorRegistry.OUTPUT_CONTACT_CURVE_K),
                // ---- 运行期状态 ----
                params.emaWindowTicks,
                currentContact,
                emaRate,
                decayStart,
                decayFrom,
                collectTraces ? merged.traces() : null);
    }

    /**
     * 单次吞吐量（个/次）：{@code (throughput.base + Σ batch_bonus) × (1 + Σ batch_ratio)}。
     *
     * <h2>Phase 2：撤销了「配置基线 × 20」的兼容乘数</h2>
     * <p>旧实现里写的是 {@code params.bandwidthBase * 20.0}，理由是把「每 tick 吃几个」
     * 折算成「每 20t 一次吃几个」。但那个折算<b>把「间隔 = 20」硬编码进了批次计算</b>：
     * 一旦 {@code interval_remaining} 让间隔不是 20，批次量就跟着错，两处同时乘以 20，
     * 速率会偏 20 倍。现在批次量完全由因子决定，配置里的 {@code bandwidthBase}
     * <b>不再参与</b>（旧字段仍保留以兼容存档与 GUI，但不影响吞吐）。</p>
     *
     * <h2>Phase 2：Σ比例 用 ADD 而不是 MULTIPLY</h2>
     * <p>用户裁决：「两个节点各 +10% 应当得到 1.20，不是 1.21」。
     * {@code batch_ratio} 用 ADD 累计 Σ，再统一 {@code (1 + Σ)}。
     * 若用 MULTIPLY 会变成复利 {@code (1+0.1)×(1+0.1) = 1.21}，多出 0.01。</p>
     *
     * <p><b>夹取</b>：结果为负一律归 0（损坏数据不该让核心倒吐物品）。</p>
     */
    public static double batchOf(FactorMerger.Result merged) {
        double base = merged.get(FactorRegistry.THROUGHPUT_BASE);
        double bonus = merged.get(FactorRegistry.THROUGHPUT_BATCH_BONUS);
        double ratio = merged.get(FactorRegistry.THROUGHPUT_BATCH_RATIO);
        double value = (base + bonus) * (1.0D + ratio);
        return Math.max(0.0D, value);
    }

    /**
     * 吞噬间隔（tick）= {@code 基础间隔 20t × throughput.interval_remaining}，已夹到 {@code >= 1}。
     *
     * <h2>Phase 2：语义从「绝对 tick 数」改成「剩余比例」</h2>
     * <p>旧因子 {@code throughput.interval} 直接存 tick 数（默认 20），降幅要写成负值
     * {@code -0.05}；新因子 {@code interval_remaining} 存**剩余比例**（默认 1.0），
     * 降幅直接写 {@code 0.9}。配合 {@link MergeRule#MULTIPLY_RAW}，
     * 「两个节点各 −10%」得到 {@code 0.9 × 0.9 = 0.81}，间隔 {@code 20 × 0.81 = 16.2t}。</p>
     *
     * <p><b>为什么基础间隔是常量 20 而不是因子</b>：它是「一秒一次」这个手感基线，
     * 属于 B 档配置（改它等于改整个手感），不该被数据包随手调。
     * 时代 / 模块若要改它，将来加一个 {@code throughput.base_interval} 因子，
     * 而不是让节点直接写绝对 tick 数 —— 那会让「比例」与「绝对值」两个真相并存。</p>
     */
    public static double intervalOf(FactorMerger.Result merged) {
        double remaining = merged.get(FactorRegistry.THROUGHPUT_INTERVAL_REMAINING);
        // 先夹 remaining 到正数（损坏数据不该产生 0 或负间隔），再乘基础间隔，最后夹 >= 1。
        double safeRemaining = Math.max(1.0E-6D, remaining);
        return Math.max(1.0D, BASE_INTERVAL_TICKS * safeRemaining);
    }

    private static int contactDecayTicksOf(FactorMerger.Result merged, int configuredBaseTicks) {
        double addedTicks = merged.get(FactorRegistry.CONTACT_DECAY_TICKS);
        double totalTicks = Math.max(200.0D, configuredBaseTicks + addedTicks);
        return (int) Math.min(200000.0D, Math.round(totalTicks));
    }

    /**
     * 基础吞噬间隔（tick）。20t = 1 秒一次。
     *
     * <p>它是<b>手感基线</b>而不是因子：改它等于改整个吞料节奏，属于 B 档配置。
     * 节点只能通过 {@code interval_remaining} 表达「剩几成」，不能直接写绝对 tick 数。</p>
     */
    public static final double BASE_INTERVAL_TICKS = 20.0D;

    /**
     * 便捷：不收集轨迹（正常 tick 路径）。 */
    public static CalculationContext collect(
            @Nullable dev.voidcore.logic.UpgradeLevels levels,
            @Nullable dev.voidcore.upgrade.UpgradeTreeSnapshot snapshot,
            VoidCoreConfig.Params params,
            double currentContact, double emaRate,
            long decayStart, double decayFrom) {
        return collect(levels, snapshot, params, currentContact, emaRate,
                decayStart, decayFrom, false);
    }

    /**
     * 合并错误（诊断用）。
     *
     * <p>{@link FactorMerger} 会把非法贡献丢弃并记录原因。生产路径通常忽略它
     * （加载期已隔离），但调试命令与测试应当能看到。</p>
     */
    public static List<String> collectErrors(
            @Nullable dev.voidcore.logic.UpgradeLevels levels,
            @Nullable dev.voidcore.upgrade.UpgradeTreeSnapshot snapshot) {
        return merge(collectContributions(levels, snapshot), false).errors();
    }

    /** 便捷：把合并结果转成「因子 id → 值」的只读视图（诊断用）。 */
    public static Map<String, Double> snapshotValues(FactorMerger.Result merged) {
        return merged == null ? Map.of() : merged.values();
    }
}
