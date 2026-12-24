package dev.voidcore.upgrade;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Nullable;

/**
 * 升级解锁判定器：给定「校验后的规则快照 + 玩家状态 + 目标节点」，
 * 回答「这个节点现在能不能买」，不能买时给出<b>唯一</b>具体原因。
 *
 * <p>对应 {@code docs/design/RULE_COMPONENTS_DESIGN.md} §3（组件 ②）。行为基准是
 * {@code docs/design/PREREQUISITE_MODEL.md} §5 的四层职责划分。</p>
 *
 * <p><b>判定顺序（§3.3，顺序不可调换）</b></p>
 * <pre>
 * ① 硬门禁：节点存在 / 未被隔离 / enabled / 未满级
 *       ↓ 通过
 * ② 时代门禁：state.era() &gt;= node.eraRank()（root 的 era 为 null 视为 0）
 *      <b>例外</b>：时代入口节点（node.isEraEntry()）豁免本层 —— 见下
 *       ↓ 通过
 * ③ 前置条件：走 effectiveGroups() 的 N of M 统一逻辑 + not 排除条件
 *       ↓ 通过
 * ④ 实际联系度门禁：仅 {@code node.isEraEntry() && node.eraRank() == 3} 要求
 *    有限 actualContact &gt;= 1.0D；空前置也经过同一出口
 *       ↓ 通过
 * ⑤ 扩展判定：本文件<b>不实现</b>，只留 TODO 标注位置（§4.5）
 *       ↓ 通过
 *    canPurchase = true
 * </pre>
 *
 * <p><b>时代入口豁免（唯一的例外，且只针对②）</b>：入口节点是「进入某个时代的钥匙」，
 * 它不能被自己要打开的那道门挡住 —— 否则 era=2 的入口要求玩家 era&gt;=2，而玩家 era
 * 由「已解锁的最高入口」推出，两者互为前提，形成死锁，时代Ⅱ永远进不去。
 * 注意豁免的边界：入口节点仍然要过①③（enabled、未满级、前置、N of M），
 * 时代入口<b>不是</b>免费通行证；非入口节点（{@code eraEntry == null}）一行不受影响。</p>
 *
 * <p><b>时代三入口额外门槛（④）</b>：只有 {@code node.isEraEntry() && node.eraRank() == 3}
 * 需要通过实际联系度门禁（有限值 {@code actualContact >= 1.0D}）。它排在原有节点、时代、
 * not 与 N of M 判定全部通过之后、最终 {@code canPurchase = true} 之前；空前置入口不再
 * 提前成功，而是经过零次组扫描后接受同一门槛。0.9996 即使千分比展示取整为 1000 仍不达标；
 * 缺失（NaN）与 ±Infinity 一律不达标。</p>
 *
 * <p><b>为什么顺序不能换</b>（§3.3 原话）：
 * 「时代门禁必须在条件判定之前，否则『跨时代绕过入口』会被条件满足掩盖。」
 * 把②挪到③之后，一个前置齐全但时代未到的节点会被报告成「条件已满足、可购买」，
 * 于是外部数据包只要把入口节点塞进 {@code any}，就能跨代提前买光内容 ——
 * 而这在结果里完全看不出来，因为条件判定确实通过了。</p>
 *
 * <p><b>三条硬约束（§3.4）</b></p>
 * <ol>
 *   <li><b>不写玩家状态</b>：本类只调 {@link UpgradePlayerState#levelOf(String)} /
 *       {@link UpgradePlayerState#isUnlocked(String)} / {@link UpgradePlayerState#era()}，
 *       没有任何 set 调用。购买与落盘是另一条路径（§3.4），把两件事混在一个函数里，
 *       就会出现「判定时说可以、扣款后存档失败」这类状态不一致。</li>
 *   <li><b>不检查资源</b>：<b>绝不</b>判断材料/能量够不够。资源与支付由核心独占
 *       （{@code docs/design/PREREQUISITE_MODEL.md} §5.2）。</li>
 *   <li><b>不缓存全局状态</b>：没有 static 可变字段，纯函数，可重入，可并发调用。</li>
 * </ol>
 *
 * <p><b>⚠ 警告：不要把资源检查写进本类</b></p>
 * <p>如果把资源检查放进 Evaluator，第④层的扩展判定就能影响它 ——
 * 而扩展层是<b>外部模组</b>提供的代码（§4.3），于是外部模组只要在扩展里「补充」一个条件、
 * 让资源判定被跳过，就等于<b>让玩家白嫖</b>。这也是为什么 {@code docs/design/PREREQUISITE_MODEL.md} §5.2
 * 把「玩家资源是否足够 / 成本是否已合法支付」列为<b>核心独占</b>项，而不是外放项。
 * 资源检查的正确位置是购买路径（支付阶段），不是这里。</p>
 *
 * <p><b>为什么是「纯静态函数」而不是对象</b>：{@code docs/design/RULE_COMPONENTS_DESIGN.md} §7 要求
 * 规则层不得依赖 GUI / 命令 / 网络 / 数据加载层，验收标准是「能在一个没有 MC 运行时的环境里
 * 跑完」。本类因此零 {@code net.minecraft.*} / {@code net.neoforged.*} 引用，
 * 节点 id 用 {@link String}（与 {@link UpgradeNode} 的同一前提）。</p>
 */
public final class UpgradeUnlockEvaluator {

    /**
     * {@code not} 条件在第一版唯一表达的语义：目标节点<b>达到该等级</b>即视为「已被排除」。
     *
     * <p>{@code UpgradeNode#notNodes()} 是 {@code List<String>}，装不下「达到几级」这个参数
     * （{@code docs/design/UPGRADE_TREE_GRAPH_DESIGN.md} §5.0.3 第一版只允许「该节点未达某等级」）。
     * 所以这里的 {@code 1} 不是随手取的：它等价于「该节点已经拥有」，是数据形状所允许的
     * 唯一不含歧义的解释。等 {@code not} 升级成带等级的表达式时，这个常量会被替换，
     * 而不是被散落的字面量顶替。</p>
     */
    private static final int NOT_FORBIDDEN_LEVEL = 1;

    /** 只有时代三的入口节点受实际联系度门禁约束。 */
    private static final int ERA_THREE_RANK = 3;

    /** 时代三入口需要的实际联系度下限（100%）。 */
    private static final double ERA_THREE_CONTACT_REQUIRED = 1.0D;

    /** 只有时代三入口需要实际联系度准入。 */
    public static boolean requiresEraThreeContact(@Nullable UpgradeNode node) {
        return node != null && node.isEraEntry() && node.eraRank() == ERA_THREE_RANK;
    }

    /** 实际联系度的共享准入谓词，展示取整不参与判定。 */
    public static boolean eraThreeContactAdmitted(double actualContact) {
        return Double.isFinite(actualContact) && actualContact >= ERA_THREE_CONTACT_REQUIRED;
    }

    private UpgradeUnlockEvaluator() {
        // 纯静态工具类：禁止实例化，避免有人以为它可以持有状态或缓存判定结果。
    }

    /**
     * 判定结果。
     *
     * @param canPurchase    最终结论：此刻能否购买（<b>不代表</b>已购买）
     * @param blockedBy      不能买时的唯一原因；能买时为 {@code null}
     * @param satisfiedGroups 每个条件组的进度（见 {@link GroupProgress}）。
     *                        硬门禁阶段就失败时为空列表 —— 那时还没有计算进度，
     *                        返回空比返回「全 0」更诚实（全 0 会让人以为「条件一个都没满足」）。
     */
    public record UnlockResult(
            boolean canPurchase,
            @Nullable BlockReason blockedBy,
            List<GroupProgress> satisfiedGroups) {

        /**
         * 规范化：容器不可变。
         *
         * <p><b>为什么必须拷贝</b>：{@code UnlockResult} 会被 GUI、日志、缓存跨 tick 持有。
         * 若直接把调用方传进来的可变列表存下来，外部一次 {@code add} 就能让「同一份判定结果」
         * 显示出两个不同的进度，而这正是 §5.3 要避免的「UI 与判定不一致」。</p>
         */
        public UnlockResult {
            satisfiedGroups = satisfiedGroups == null ? List.of() : List.copyOf(satisfiedGroups);
        }
    }

    /**
     * 单个条件组（{@code 1 of M} / {@code N of M}）的进度。
     *
     * <p>四个字段刻意都是「原始计数」而不是布尔值：§3.2 要求能显示
     * {@code 3/2} 这种进度（已满足数可能<b>大于</b>要求数），
     * 也要求 UI 能说明「缺哪几个」。只给 {@code true/false} 的话，
     * 玩家看到的是一个点不亮的节点和一句「条件未满足」。</p>
     *
     * @param groupIndex    组序号，与 {@link UpgradeNode#effectiveGroups()} 的顺序一致
     *                      （显式 groups 在前, 然后是 {@code all} 组、{@code any} 组）
     * @param satisfied     组内已解锁的候选数（按 {@link UpgradePlayerState#isUnlocked(String)} 计）
     * @param required      本组的 {@code minRequired}
     * @param satisfiedNodes 组内已解锁的候选 id（保持候选顺序）
     */
    public record GroupProgress(int groupIndex, int satisfied, int required,
                                List<String> satisfiedNodes) {

        public GroupProgress {
            satisfiedNodes = satisfiedNodes == null ? List.of() : List.copyOf(satisfiedNodes);
        }

        /**
         * 本组是否已满足。
         *
         * <p>用方法而不是第五个字段：它是 {@code satisfied >= required} 的派生值，
         * 存进 record 就有两个真相（改一个忘一个）。调用方也不必自己再写一遍比较，
         * 免得某处写成 {@code >} 而这种错误只在「恰好满足」的边界上暴露。</p>
         */
        public boolean isSatisfied() {
            return satisfied >= required;
        }
    }

    /**
     * 不能购买的原因（{@code sealed}）。
     *
     * <p><b>为什么要 sealed 而不是一个 {@code String reason}</b>：调用方（GUI / 命令 / 日志）
     * 需要对原因分类处理 —— 「时代未到」应显示为锁定态，「条件差 1 个」应显示为可推进的进度，
     * 「被隔离」应只在调试里出现。用字符串的话，这些分支就变成对文案做 {@code contains}
     * 的脆弱判断，改一个字就静默失效。</p>
     *
     * <p>sealed 还额外买到一件事：新增一个原因时，所有对该类型做穷尽 switch 的地方
     * （如 {@link #describe(BlockReason)}）会<b>编译失败</b>，而不是悄悄漏掉一种情况。</p>
     */
    public sealed interface BlockReason permits
            BlockReason.NodeNotFound, BlockReason.NodeDisabled, BlockReason.LevelMaxed,
            BlockReason.EraLocked, BlockReason.ActualContactTooLow,
            BlockReason.NotConditionActive,
            BlockReason.GroupNotSatisfied, BlockReason.Quarantined {

        /**
         * 快照里没有这个节点（拼错 id，或数据包提供的定义被覆盖后消失）。
         *
         * <p>与 {@link Quarantined} 分开：不存在是「你查错了」，被隔离是「这条定义有问题」。
         * 合并成一个原因，等于把数据加载层的隔离结论抹掉（§7.3 明确要求能定位到原因）。</p>
         */
        record NodeNotFound(String nodeId) implements BlockReason {
        }

        /**
         * 节点存在但 {@code enabled == false}。
         *
         * <p><b>注意</b>：{@code enabled=false} 不等于「已完成」（{@link UpgradeNode} 的类注释），
         * 这里也绝不给它任何「已拥有」的语义 —— 它只是「不参与实际游戏」。
         */
        record NodeDisabled(String nodeId) implements BlockReason {
        }

        /**
         * 已满级，不能再买。
         *
         * <p>放在第①层而不是条件层：满级是节点自身的属性，与前置、时代都无关；
         * 若放进③，一个满级节点还会顺带报出「条件差几个」，两句话指向同一件事却互相矛盾。</p>
         *
         * <p>边界：{@code maxLevel <= 0} 的数据在字面上就「已满级」（{@code 0 >= 0}），
         * 本类<b>不修正</b>它（§2.4 的不自动修正原则），由数据加载层拒绝这种定义。</p>
         */
        record LevelMaxed(String nodeId, int currentLevel, int maxLevel) implements BlockReason {
        }

        /**
         * 玩家所处时代不足（{@code state.era() < node.eraRank()}）。
         *
         * <p>{@code requiredEra} 用的是 {@link UpgradeNode#eraRank()} 的口径：
         * root 的 {@code era == null} 视为 0，所以 root 永远过得了这一层，
         * 且「只有 root 的树」得到的是 0 而不是 -1（与校验器同一口径）。</p>
         *
         * <p><b>时代入口不会走到这里</b>：入口节点（{@link UpgradeNode#isEraEntry()}）
         * 在第②层被豁免，否则「入口要求玩家已在该时代」与「玩家的时代由已解锁入口推出」
         * 互为前提、形成死锁。所以本原因只描述<b>非入口</b>节点的时代不足。</p>
         */
        record EraLocked(int currentEra, int requiredEra) implements BlockReason {
        }

        /**
         * 时代三入口的实际联系度未达到门槛（有限值 {@code actual < required}）。
         *
         * <p>只有 {@link UpgradeNode#isEraEntry()} 且 {@link UpgradeNode#eraRank()} == 3
         * 的入口会在原有节点/时代/not/N-of-M 判定全部通过后走到这里。非有限值
         * （NaN / ±Infinity）同样视为未达到门槛；{@code actual} 携带状态中的规范化值
         * （非有限统一为 NaN），{@code required} 恒为 {@code 1.0D}（100%）。</p>
         */
        record ActualContactTooLow(double actual, double required) implements BlockReason {
        }

        /**
         * {@code not} 排除条件已成立 —— 这在第一版是<b>永久不可满足</b>，不是「再买几个就行」。
         *
         * <p>{@code currentLevel} 是被引用节点（{@code nodeId}）的当前等级，
         * {@code forbiddenLevel} 是触发排除的等级阈值。</p>
         */
        record NotConditionActive(String nodeId, int currentLevel, int forbiddenLevel)
                implements BlockReason {
        }

        /**
         * 某个 N of M 条件组未满足。
         *
         * <p>只报<b>第一个</b>不满足的组（§3.3 的「第一个」）：组之间是 AND，
         * 同时报多个缺口的列表会让玩家以为「补齐任意一个就行」。
         * 但 {@link UnlockResult#satisfiedGroups()} 仍然装全部组的进度，两者不矛盾 ——
         * 原因给的是<b>下一步该做什么</b>，进度给的是<b>全局处境</b>。</p>
         */
        record GroupNotSatisfied(int groupIndex, int satisfied, int required,
                                 List<String> missingNodes) implements BlockReason {

            public GroupNotSatisfied {
                missingNodes = missingNodes == null ? List.of() : List.copyOf(missingNodes);
            }
        }

        /**
         * 节点在快照的隔离清单里（{@code docs/design/PREREQUISITE_MODEL.md} §7）。
         *
         * <p>被隔离的节点本来就<b>不在</b> {@link UpgradeTreeSnapshot#allNodes()} 里，
         * 所以 {@link UpgradeTreeSnapshot#getNode(String)} 也查不到它。若不单独查隔离表，
         * 玩家与日志会只看到「节点不存在」，而真实原因是「依赖链含错误节点」。</p>
         */
        record Quarantined(String nodeId, String reason) implements BlockReason {
        }
    }

    /**
     * 主入口：按四层顺序判定「此刻能否购买 {@code nodeId}」。
     *
     * <p><b>只读</b>：本方法不调用任何 set 类方法，不修改 {@code snapshot} 与 {@code state}
     * 的任何内容（§3.4 硬约束 1）。</p>
     *
     * @param snapshot 校验后的不可变规则快照
     * @param state    玩家状态（只读）
     * @param nodeId   目标节点 id（可为 {@code null}：返回 {@link BlockReason.NodeNotFound}，
     *                 因为读路径来自 GUI/命令的字符串，容错优于抛异常）
     * @return 判定结果（不可变）
     * @throws NullPointerException {@code snapshot} 或 {@code state} 为 {@code null} 时。
     *                              这不是可恢复的业务情况，而是调用方编程错误 ——
     *                              静默返回「不可购买」会被误当成正常结论而写进日志与 UI。
     */
    public static UnlockResult evaluate(UpgradeTreeSnapshot snapshot,
                                        UpgradePlayerState state,
                                        String nodeId) {
        Objects.requireNonNull(snapshot, "snapshot 不能为空");
        Objects.requireNonNull(state, "state 不能为空");

        // ===================== ① 硬门禁（节点存在 / 隔离 / enabled / 未满级）=====================

        if (nodeId == null) {
            return block(new BlockReason.NodeNotFound("<null>"), List.of());
        }

        // 隔离检查必须在「存在性」之前：快照的 getNode 不返回被隔离节点，
        // 先查存在性就永远走不到隔离分支，隔离原因（§7.3 要求可定位）就丢了。
        String quarantineReason = snapshot.quarantined().get(nodeId);
        if (quarantineReason != null) {
            return block(new BlockReason.Quarantined(nodeId, quarantineReason), List.of());
        }

        Optional<UpgradeNode> found = snapshot.getNode(nodeId);
        if (found.isEmpty()) {
            return block(new BlockReason.NodeNotFound(nodeId), List.of());
        }
        UpgradeNode node = found.get();

        if (!node.enabled()) {
            // 禁用 = 参与拓扑但不参与购买与效果计算；绝不把它当成「已完成」。
            return block(new BlockReason.NodeDisabled(nodeId), List.of());
        }

        int currentLevel = state.levelOf(nodeId);
        // Phase 3：节点一次可买。`max_level` 已退役，"满级"这个概念换成"已购买"。
        // 仍复用 LevelMaxed 这个 BlockReason（它只是"已达上限"的措辞载体），
        // 上限恒为 1 —— 这样 GUI 侧"已满级/已购买"的文案切换只需改 lang 文件。
        if (currentLevel >= 1) {
            return block(new BlockReason.LevelMaxed(nodeId, currentLevel, 1), List.of());
        }

        // ===================== ② 时代门禁（必须在③之前，§3.3）=====================
        //
        // 时代入口是边界的钥匙：它自己不能被自己要打开的那道门挡住。
        // 否则 era=2 的入口要求玩家 era>=2，而玩家 era 由「已解锁的最高入口」推出 → 死锁
        // （入口永远买不到 → era 永远停在 1 → 入口永远不可购买）。
        //
        // 只豁免时代门禁这一层：①硬门禁（存在/隔离/enabled/满级）与③前置条件
        // 对入口节点<em>照常生效</em>。时代入口不是免费通行证 —— 它仍要求
        // 「两条主干达标 / 二选一」这类前置，缺前置时照旧报 GroupNotSatisfied。
        int currentEra = state.era();
        int requiredEra = node.isEraEntry() ? 0 : node.eraRank();
        if (currentEra < requiredEra) {
            // 一律在这里拦下，绝不允许条件满足把「跨代」掩盖掉。
            // 报出的 requiredEra 用节点自报的 eraRank()，不是被豁免后的 0：
            // 走得到这一支就说明它不是入口（入口恒有 requiredEra = 0）。
            return block(new BlockReason.EraLocked(currentEra, node.eraRank()), List.of());
        }

        // ===================== ③ 前置条件 =====================

        // ③-a not 排除条件（docs/design/PREREQUISITE_MODEL.md §2.2：任一成立则永久不可满足）。
        // 之所以放在 N of M 之前：not 一旦成立，继续报「条件差 2 个」会让玩家以为
        // 再买两个前置就能解锁，而实际上这个节点对他永久关闭 —— 报错顺序即误导来源。
        for (String notId : node.notNodes()) {
            int forbiddenLevel = state.levelOf(notId);
            if (forbiddenLevel >= NOT_FORBIDDEN_LEVEL) {
                return block(new BlockReason.NotConditionActive(notId, forbiddenLevel,
                        NOT_FORBIDDEN_LEVEL), List.of());
            }
        }

        // ③-b 空前置不提前成功：组列表为空时自然经过零次组扫描（progress 为空、无失败组），
        // 再与所有节点一样接受后面的实际联系度门禁，最后汇入同一成功出口。
        //（docs/design/PREREQUISITE_MODEL.md §3.1：空前置 ≠ 已拥有；照搬 FTB 的「空子项 = 自动完成」
        // 会让 root 在加载时自动完成，直接破坏购买与存档状态）。
        List<UpgradeNode.PrereqGroup> groups = node.effectiveGroups();

        // ③-c N of M：每个组都要满足（组之间 AND），组内是 satisfied >= minRequired。
        // all / any 已被 effectiveGroups() 展开成同一形状，所以这里只有一条路径
        //（§2.4：两条路径迟早不一致，例如 all 那条忘记检查节点是否存在）。
        List<GroupProgress> progress = new ArrayList<>(groups.size());
        int firstFailingIndex = -1;
        int firstFailingSatisfied = 0;
        int firstFailingRequired = 0;
        List<String> firstFailingMissing = List.of();

        for (int i = 0; i < groups.size(); i++) {
            UpgradeNode.PrereqGroup group = groups.get(i);
            List<String> satisfiedNodes = new ArrayList<>(group.nodes().size());
            List<String> missingNodes = new ArrayList<>(group.nodes().size());
            for (String candidate : group.nodes()) {
                // 只读查询；isUnlocked 的语义是「等级 >= 1」，与 not 条件同一口径。
                if (state.isUnlocked(candidate)) {
                    satisfiedNodes.add(candidate);
                } else {
                    missingNodes.add(candidate);
                }
            }
            int satisfied = satisfiedNodes.size();
            progress.add(new GroupProgress(i, satisfied, group.minRequired(), satisfiedNodes));

            if (firstFailingIndex < 0 && satisfied < group.minRequired()) {
                firstFailingIndex = i;
                firstFailingSatisfied = satisfied;
                firstFailingRequired = group.minRequired();
                firstFailingMissing = List.copyOf(missingNodes);
            }
        }

        // 这里刻意<b>不</b>在第一个不满足的组上提前 return：判定成本可以忽略，
        // 而 GUI 需要「全部组的 3/2 进度」才能解释为什么点不亮。
        // 「第一个不满足的组」只体现在 blockedBy 里，不影响进度表的完整性。
        if (firstFailingIndex >= 0) {
            return new UnlockResult(false,
                    new BlockReason.GroupNotSatisfied(firstFailingIndex, firstFailingSatisfied,
                            firstFailingRequired, firstFailingMissing),
                    progress);
        }

        // ===================== ④ 时代三入口实际联系度门槛 =====================
        //
        // 只有时代三入口需要有限实际联系度 >= 1.0D；放在原有节点/时代/not/前置判定
        // 全部通过之后、最终成功之前，既保持既有错误优先级，也让空前置入口经过同一出口。
        if (requiresEraThreeContact(node)) {
            double actualContact = state.actualContact();
            if (!eraThreeContactAdmitted(actualContact)) {
                return block(new BlockReason.ActualContactTooLow(
                        actualContact, ERA_THREE_CONTACT_REQUIRED), progress);
            }
        }

        // ===================== ⑤ 扩展判定（本文件不实现）=====================
        //
        // TODO(docs/design/RULE_COMPONENTS_DESIGN.md §3.3 第④层 / §4)：扩展闸门的位置就在这里 ——
        // 必须在① ② ③ ④ <b>全部通过之后</b>。届时把 coreResult 与本层的进度一起交给
        // UpgradeUnlockExtension，由它返回 allow / deny / pass。
        //
        // 扩展层能做什么、绝不能做什么（§4.3，边界是冻结的）：
        //   可以：补充额外解锁条件（「装了 X 就视为满足 Y」）、观察结果、（待定）否决；
        //   不可以：写玩家等级、绕过支付校验、跳过时代边界、修改节点定义、直接授予等级。
        // §4.5 明确第一版「只定义接口存在，不实现完整扩展系统」，所以这里只留位置，
        // 不引入任何扩展接口的依赖 —— 也正因如此，本类永远不会因为外部模组的代码
        // 而改变对资源/支付/时代的核心结论（§5.2 核心独占项）。

        return new UnlockResult(true, null, progress);
    }

    /**
     * 把阻塞原因转成一句人类可读说明（日志 / 命令 / GUI tooltip 用）。
     *
     * <p><b>为什么用穷尽 switch 而不是 {@code instanceof} 阶梯</b>：{@link BlockReason} 是 sealed，
     * 这里没有任何 {@code default} 分支 —— 将来新增一种原因，本方法会<b>编译失败</b>，
     * 强制作者补上文案。用 {@code default -> "未知原因"} 的写法则会让新原因在 UI 上
     * 显示为空白，而且要等到玩家截图反馈才会被发现。</p>
     *
     * <p>八个模式匹配分支都用记录模式解构，避免 {@code r.nodeId()} 这类
     * 「拿到变量还得再问它是什么类型」的重复判断。{@code null} 单独一支：
     * 能买的时候 {@link UnlockResult#blockedBy()} 就是 {@code null}。</p>
     */
    public static String describe(@Nullable BlockReason reason) {
        return switch (reason) {
            case null -> "（无阻塞原因：可购买）";
            case BlockReason.NodeNotFound r -> "节点不存在：" + r.nodeId();
            case BlockReason.NodeDisabled r -> "节点已禁用：" + r.nodeId();
            case BlockReason.LevelMaxed r ->
                    "已满级：" + r.nodeId() + "（" + r.currentLevel() + "/" + r.maxLevel() + "）";
            case BlockReason.EraLocked r ->
                    "时代未达：当前时代" + r.currentEra() + "，需要时代" + r.requiredEra();
            case BlockReason.ActualContactTooLow r ->
                    "实际联系度不足：当前 " + r.actual() + "，需要达到 " + r.required()
                            + "（100%）后才能进入时代三";
            case BlockReason.NotConditionActive r ->
                    "排除条件已成立：" + r.nodeId() + " 已达 " + r.currentLevel()
                            + " 级（禁止阈值 " + r.forbiddenLevel() + "），此节点永久不可满足";
            case BlockReason.GroupNotSatisfied r ->
                    "条件组 #" + r.groupIndex() + " 未满足：" + r.satisfied() + "/" + r.required()
                            + "，缺 " + r.missingNodes();
            case BlockReason.Quarantined r ->
                    "节点已被隔离：" + r.nodeId() + "（" + r.reason() + "）";
        };
    }

    /**
     * 构造「不能购买」的结果。
     *
     * <p>硬门禁与时代门禁阶段还没有算条件进度，所以 {@code satisfiedGroups} 是空列表 ——
     * 空列表表示「未计算」，而不是「一个组都不满足」（后者会是若干个 {@code 0/N} 的组）。
     * 这个区别对 GUI 很重要：前者应显示锁定态，后者才该显示进度条。</p>
     */
    private static UnlockResult block(BlockReason reason, List<GroupProgress> satisfiedGroups) {
        return new UnlockResult(false, reason, satisfiedGroups);
    }
}
