package dev.voidcore.upgrade;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 玩家升级状态的<b>只读视图</b>：判定器（{@code UpgradeUnlockEvaluator}）唯一需要的那点信息。
 *
 * <p>对应 {@code docs/design/RULE_COMPONENTS_DESIGN.md} §3.2：判定器的输入是
 * 「规则快照 + 玩家状态 + 目标节点」，而玩家状态在这个接口里被压到最小 ——
 * 「某节点几级」「当前处于哪个时代」以及可选的「实际联系度」。</p>
 *
 * <p><b>为什么是接口而不是一个 record：</b>同一份状态在不同场景有不同来源 ——
 * 服务端从方块实体里的 {@code UpgradeLevels} 读、单测里从一张 Map 造、将来可能还有
 * 一个「全局/团队共享」的实现。判定器只该依赖「能查等级」这个能力，
 * 不该为了拿一个等级而把存档层、方块实体甚至 MC 运行时拖进依赖图。</p>
 *
 * <p><b>零 Minecraft 依赖，这是硬要求</b>：{@code docs/design/RULE_COMPONENTS_DESIGN.md} §7 规定
 * 「规则层 ← 只依赖 状态层」，且状态层<b>不依赖任何东西</b>；§9 验收标准 3 要求
 * 校验与判定能离线跑。本接口因此只出现 {@link String} / {@code int} / {@code double} / {@link Map}。</p>
 *
 * <p><b>与既有类的关系（不要改它们）</b>：</p>
 * <ul>
 *   <li>{@code dev.voidcore.logic.UpgradeLevels} 是<b>可写的、带 MC 依赖</b>的存档实现
 *       （NBT 编解码用 {@code CompoundTag} / {@code ResourceLocation}）。
 *       它属于状态层的 MC 适配部分，<b>不</b>被本接口引用 —— 引用它就会让判定器
 *       连带依赖 MC，§7 的依赖方向立刻被破坏。</li>
 *   <li>{@code dev.voidcore.logic.UpgradeLevelData} 是同一个存档的<b>纯数据</b>内核
 *       （零 MC 依赖）。若某个实现想复用它的清洗与查询逻辑，可以在自己的构造里
 *       用 {@code UpgradeLevelData.fromRawMap(raw)} 转一次，然后在 {@link #levelOf(String)}
 *       里委托给它 —— 但那是<b>实现方</b>的选择，本接口刻意不声明这种依赖，
 *       以免状态层被固定成一个具体实现。实现方须自行保证「等级 ≤ 0 视为不存在」，
 *       与 {@code UpgradeLevelData} 的不变式一致。</li>
 * </ul>
 *
 * <p><b>线程模型：</b>实现必须是不可变或至少是「构造后只读」的。判定器会被 GUI 刷新、
 * 网络包处理与 tick 逻辑反复调用（§4.4 要求判定结果缓存、不每帧重算），
 * 一个可变的状态对象会让「判定结果与状态版本对不上」变成一个偶发 bug。
 * 需要可变状态的场景请在调用前用 {@link #of(Map, int)} 或
 * {@link #of(Map, int, double)} 拍一份快照。</p>
 */
public interface UpgradePlayerState {

    /**
     * 某节点的当前等级；<b>不存在返回 0</b>。
     *
     * <p>返回 0 而不是 {@link java.util.OptionalInt}：等级 0 与「没有这条记录」在语义上
     * 完全等价（{@code SAVE_MIGRATION_CONTRACT} §2.1 的不变式是「存档里只存 ≥ 1 的等级」），
     * 区分两者只会让判定器多一层分支。{@code null} id 同样返回 0 ——
     * 读路径容错优先，写路径才该严格。</p>
     */
    int levelOf(String nodeId);

    /**
     * 是否已解锁：{@code levelOf(nodeId) >= 1}。
     *
     * <p>刻意用默认方法而不是让每个实现各写一遍：解锁的判定口径只该有一处，
     * 否则迟早出现「某个实现把 null 当已解锁」这种只在一条路径上出现的偏差。</p>
     */
    default boolean isUnlocked(String nodeId) {
        return levelOf(nodeId) >= 1;
    }

    /**
     * 当前时代，{@code 0} 表示「未进入任何时代」。
     *
     * <p>与 {@link UpgradeNode#eraRank()} 的口径一致（root 的时代也按 0 计），
     * 这样判定器的时代门禁 {@code playerEra >= node.eraRank()} 对 root 恒成立 ——
     * root 是所有人都能到的起点，不该要求玩家先「进入时代」。</p>
     *
     * <p><b>由谁维护</b>：本接口只读不写。时代是玩家进度的汇总结果，
     * 由服务端在状态变更时算好后灌进来（例如「已解锁的最高时代入口的 era」）；
     * 让判定器自己从等级表推导会把一条业务规则藏进读取路径。</p>
     */
    int era();

    /**
     * 核心<b>实际联系度</b>（运行事实）。
     *
     * <p><b>默认实现表达「缺少该运行事实」</b>：返回 {@link Double#NaN}。
     * 只有确实持有该事实的实现（例如 {@link #of(Map, int, double)}）才返回有限值；
     * 判定器把任何非有限值都视为未达到时代三入口门槛，而不是自行猜测补 0 或补 1。</p>
     */
    default double actualContact() {
        return Double.NaN;
    }

    /**
     * 空状态：所有节点 0 级、**时代 0**。
     *
     * <p><b>这是「未初始化」，不是「新玩家」</b>。两者的区别很实际：</p>
     *
     * <table border="1">
     *   <caption>era 语义</caption>
     *   <tr><th>取值</th><th>含义</th><th>能买什么</th></tr>
     *   <tr><td>0</td><td>还没进入任何时代（未初始化 / 存档缺失）</td>
     *       <td>只有 {@code era == null} 的 root</td></tr>
     *   <tr><td>1</td><td>已站在时代Ⅰ起点（**新玩家与刚放置的核心**）</td>
     *       <td>时代Ⅰ的全部节点（含 root）</td></tr>
     * </table>
     *
     * <p><b>为什么不能把 0 当成新玩家</b>：最基础的节点（如 {@code bandwidth}）属于
     * {@code era = 1}，若新玩家是 {@code era = 0}，那么 {@code 0 < 1} 会让判定器对
     * <b>所有</b>非 root 节点返回 {@code EraLocked} —— 玩家开局连投料升级都点不了。
     * 这不是判定器的问题，是状态初值给错了。</p>
     *
     * <p>所以：<b>存档读不到 era 键、或 era &lt; 1 时，调用方应传入 1</b>，
     * 而不是用 {@code empty()}。{@code empty()} 保留 {@code era = 0} 是为了
     * 「检测到未初始化」这件事本身可被断言（例如加载器自检）。</p>
     */
    static UpgradePlayerState empty() {
        return EmptyState.INSTANCE;
    }

    /**
     * **新玩家 / 刚放置的核心**：所有节点 0 级、时代Ⅰ。
     *
     * <p>与 {@link #empty()} 的区别只在 {@code era()}：这里返回 {@link #FIRST_ERA}，
     * 于是时代Ⅰ的全部节点立刻可判定（前置仍按规则检查）。</p>
     *
     * <p>这是绝大多数调用方想要的初值：{@code PowerCoreBlockEntity} 首次读取等级表时、
     * 测试构造「该玩家还没买任何东西」时，都应该用它而不是 {@code empty()}。</p>
     */
    static UpgradePlayerState fresh() {
        return of(Map.of(), FIRST_ERA);
    }

    /** 时代Ⅰ的编号。{@code era} 从 1 起（0 留给「未初始化」）。 */
    int FIRST_ERA = 1;

    /**
     * 从「节点 id → 等级」的映射构造不可变实现。
     *
     * <p>清洗规则（与 {@code UpgradeLevelData.fromRawMap} 保持同一套语义，
     * 但这里不引用它，理由见类注释）：</p>
     * <ul>
     *   <li>{@code null} 键 → 丢弃（读路径容错，不抛）</li>
     *   <li>等级为 {@code null} 或 {@code <= 0} → 丢弃（表的不变式是「只含 ≥ 1」）</li>
     * </ul>
     *
     * <p><b>为什么在这里清洗而不是信任调用方</b>：损坏的旧存档会写出 0 或负等级
     * （{@code UpgradeLevelData.migrateLegacy} 的注释里明确提到了这种情况）。
     * 若让负值流进状态，「未满级」判断就会算错 —— 而这种错误在实机上表现为
     * 「某个升级怎么点都是灰的」，极难定位。</p>
     *
     * <p>拷贝而非持有引用：调用方之后修改原 Map 不应影响已经交出去的判定输入（见类注释的线程模型）。</p>
     *
     * @param levels 原始映射（{@code null} 视为空表）
     * @param era    当前时代；{@code <= 0} 归一化为 0（「未进入任何时代」）
     * @return 不可变的状态视图；缺少实际联系度运行事实（{@link #actualContact()} 为 NaN）
     */
    static UpgradePlayerState of(Map<String, Integer> levels, int era) {
        return of(levels, era, Double.NaN);
    }

    /**
     * 从「节点 id → 等级」映射、时代与<b>实际联系度</b>构造不可变实现。
     *
     * <p>实际联系度是「此刻核心的真实联系度」这一运行事实：非有限值（NaN / ±Infinity）
     * 统一规范化为 {@link Double#NaN}，既避免 Infinity 被误当成「远超门槛」，也让不同
     * 非有限值具有同一 equals/hashCode 口径。有限值原样保存（包括 0、负值或大于 1 的值）——
     * 是否达到门槛由 {@link UpgradeUnlockEvaluator} 单点裁定，不在状态层夹取。</p>
     *
     * @param levels        原始映射（{@code null} 视为空表）
     * @param era           当前时代；{@code <= 0} 归一化为 0（「未进入任何时代」）
     * @param actualContact 实际联系度；非有限值规范化为 {@link Double#NaN}
     * @return 不可变的状态视图
     */
    static UpgradePlayerState of(Map<String, Integer> levels, int era, double actualContact) {
        Map<String, Integer> clean = new LinkedHashMap<>();
        if (levels != null) {
            for (Map.Entry<String, Integer> entry : levels.entrySet()) {
                String id = entry.getKey();
                Integer level = entry.getValue();
                if (id == null || level == null || level <= 0) {
                    continue;
                }
                clean.put(id, level);
            }
        }
        return new ImmutableState(Collections.unmodifiableMap(clean), Math.max(0, era), actualContact);
    }

    /**
     * 空状态实现。单例 + 零字段，天然线程安全。
     *
     * <p>写成嵌套类而不是 {@code empty()} 里返回 lambda：接口有多个方法，
     * lambda 只能实现抽象方法、默认方法也会被算进去，可读性立刻变差。</p>
     */
    final class EmptyState implements UpgradePlayerState {

        private static final EmptyState INSTANCE = new EmptyState();

        private EmptyState() {
        }

        @Override
        public int levelOf(String nodeId) {
            return 0;
        }

        @Override
        public int era() {
            return 0;
        }

        @Override
        public String toString() {
            return "UpgradePlayerState{empty}";
        }
    }

    /**
     * {@link #of(Map, int, double)} 的实现：构造后只读。
     *
     * <p>等级表用不可变副本持有（构造期已清洗），因此 {@link #levelOf(String)} 可以
     * 无锁地被多个线程同时调用 —— 这正是判定结果缓存（§4.4）能安全复用的前提：
     * 缓存键是「状态指纹」，而状态本身不会在背后变化。</p>
     */
    final class ImmutableState implements UpgradePlayerState {

        private final Map<String, Integer> levels;
        private final int era;
        private final double actualContact;

        ImmutableState(Map<String, Integer> levels, int era) {
            this(levels, era, Double.NaN);
        }

        ImmutableState(Map<String, Integer> levels, int era, double actualContact) {
            this.levels = Objects.requireNonNull(levels, "levels");
            this.era = era;
            // 非有限值统一成 NaN：NaN 与 ±Infinity 都表示「没有可用的实际联系度事实」。
            this.actualContact = Double.isFinite(actualContact) ? actualContact : Double.NaN;
        }

        @Override
        public int levelOf(String nodeId) {
            if (nodeId == null) {
                return 0;
            }
            Integer level = this.levels.get(nodeId);
            return level == null ? 0 : level;
        }

        @Override
        public int era() {
            return this.era;
        }

        @Override
        public double actualContact() {
            return this.actualContact;
        }

        /** 只读视图，供调试与 GUI 展示「我一共买了哪些」；不可变。 */
        public Map<String, Integer> levels() {
            return this.levels;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof ImmutableState that)) {
                return false;
            }
            return this.era == that.era
                    && Double.compare(this.actualContact, that.actualContact) == 0
                    && this.levels.equals(that.levels);
        }

        @Override
        public int hashCode() {
            int result = this.levels.hashCode();
            result = 31 * result + this.era;
            result = 31 * result + Double.hashCode(this.actualContact);
            return result;
        }

        @Override
        public String toString() {
            return "UpgradePlayerState{era=" + this.era + ", levels=" + this.levels
                    + ", actualContact=" + this.actualContact + '}';
        }
    }
}
