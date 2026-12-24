package dev.voidcore.upgrade.client;

import java.util.List;
import java.util.Objects;
import java.util.function.ToIntFunction;

import dev.voidcore.upgrade.UpgradeNode;
import dev.voidcore.upgrade.UpgradeUnlockEvaluator;
import dev.voidcore.upgrade.UpgradePlayerState;

/**
 * 升级树节点的<b>状态判定</b>（原 {@code UpgradeTreeScreen} 内的一组成员，抽出为纯 JDK 类）。
 *
 * <h2>为什么抽出来（2026-11-30，A 组 P0-A1）</h2>
 * <p>这段判定原先与 1665 行的渲染代码挤在同一个类里，而它<b>一条测试都没有</b>——
 * 「节点显示错误」这类发布后才被发现的问题，全都没有办法在提交前拦住。
 * 抽出来的代价为零：它读的东西本来就只有「某节点几级」和「当前时代」，
 * 渲染层（{@code layout} / {@code menu} / {@code drawOrder}）只是这两件事的来源。</p>
 *
 * <h2>为什么用 {@link ToIntFunction} 而不是传一个宿主对象</h2>
 * <p>被抽出的 {@code stateOf} 里，{@code layout.get(id).slot()} 只是把 nodeId 换成槽位号的中转，
 * 四处字段读取（{@code layout} / {@code menu} / {@code frameEra} / {@code drawOrder}）
 * 最终都归结为同一个查询：<b>nodeId → 等级</b>。
 * 于是这个类只依赖一个函数，而不依赖屏幕、菜单或 MC 的任何 GUI 类型 ——
 * 因此它能在纯 JDK + JUnit 的 test 源集里跑（{@code build.gradle} 的
 * 「test 源集零 Minecraft 依赖」纪律）。</p>
 *
 * <p><b>本类不 import {@code net.minecraft.*}，也不 import {@code dev.voidcore.client.*}。</b>
 * 一旦有人往这里加 GUI 类型，它就会从「可单测」掉回「只能在游戏里跑」。</p>
 *
 * <h2>加锁与状态</h2>
 * <p>全部是静态纯函数：同样的入参必得同样的结果，没有字段、没有缓存。
 * 每帧缓存时代的那点优化留在调用方（{@code UpgradeTreeScreen.frameEra}），
 * 因为「一帧」是渲染层的概念，不是判定层的。</p>
 */
public final class TreeNodeState {

    private TreeNodeState() {
    }

    /**
     * Phase 3：节点一次可买，上限恒为 1（{@code max_level} 已退役）。
     *
     * <p>写成常量而不是从节点读：数据包里仍可能残留旧的 {@code max_level}，
     * 但它的语义已经作废，读了只会让「买过一次就再也买不了」那个形态重新长回来。</p>
     */
    public static final int MAX_LEVEL = 1;

    /**
     * §8.1 的视觉状态（{@code RULE} 只改尺寸，不改颜色，所以不在这里单列）。
     *
     * <h2>⚠ {@code UNLOCKED} 不是「可以买」，但 {@code PURCHASABLE} 也不是「唯一能买的」</h2>
     * <p>这两个状态描述的是<b>同一种可购买资格</b>的两个不同外观：
     * 0 级时用 {@code PURCHASABLE}（边框高亮，提示「还没买过」），
     * 已买过但没满级时用 {@code UNLOCKED}（中亮填充，提示「已经有一点进度」）。
     * 判断「这次点击能不能发包」必须用 {@link #isBuyable}，<b>不能</b>只比
     * {@code == PURCHASABLE}。</p>
     *
     * <p><b>这里踩过一个真实的坑</b>（用户实测：「点击再升级无反应，始终是 1 级」）：
     * 原实现让 1 级直接返回 {@code UNLOCKED}，而 {@code tryBuy} 只认
     * {@code PURCHASABLE}，于是任何 {@code max_level > 1} 的节点买过一次就再也买不了 ——
     * 每次点击都在发包<b>之前</b>就 return 了，服务端连日志都不会有。
     * 表现是「点了没反应」，而不是任何错误提示，所以最难查。
     * 注释写在这里而不是只写在 {@code tryBuy} 里：状态枚举的定义本身就该说明
     * 「它不是购买资格的判据」。</p>
     *
     * <p><b>Phase 3 后这条坑的形态消失</b>：节点一次可买，没有「第二级」要买。
     * 但<b>同类静默失败</b>仍可能发生 —— 客户端以为「没买」而服务端「已买」时，
     * 请求会被幂等闸门拒掉且玩家看不到原因。所以「状态枚举不是购买判据」这条
     * 纪律仍然有效，不要因为「现在只有一次」就把 {@code isBuyable()} 的单一实现拆掉。</p>
     */
    public enum NodeState {
        /** 已满级：最亮填充。不能再买。 */
        MAXED,
        /**
         * 已解锁（≥1 级）但<b>未满级</b>：中亮填充。
         *
         * <p><b>可以继续购买</b> —— 见类注释。它与 {@link #PURCHASABLE} 的差别只是外观：
         * 前者表示「买过一些」，后者表示「一次都没买过」。</p>
         */
        UNLOCKED,
        /** 一次都还没买过、且条件齐全：边框高亮。可以购买。 */
        PURCHASABLE,
        /** 前置未满足：暗淡 + 锁。不能买。 */
        LOCKED,
        /** 不可达成（{@code not} 成立 / {@code enabled=false}）：最暗。不能买。 */
        UNREACHABLE;

        /**
         * 本次点击是否应发购买请求。
         *
         * <p>把这个判断收成方法，是为了让「哪些状态可买」只有<b>一处</b>定义。
         * 散在 {@code tryBuy} 里写 {@code state == PURCHASABLE}，就会重演
         * 「1 级之后再也不能升级」那个 bug —— 而且下一次加新状态时同样会漏。</p>
         */
        public boolean isBuyable() {
            return this == PURCHASABLE || this == UNLOCKED;
        }
    }

    /**
     * 判定节点的视觉状态。
     *
     * <p>顺序与 {@code UpgradeUnlockEvaluator} 保持一致：硬门禁（enabled）→ {@code not}
     * → 满级 → 已解锁 → 时代 → 前置 → 实际联系度准入。顺序错了会出现「一个被 {@code not} 排除的节点
     * 显示成可购买」这种自相矛盾的画面（判定器注释里同一条理由）。</p>
     *
     * <p><b>这个顺序是硬约定，不是实现细节</b>：下面 ⑤ 处的注释记录了一次真实事故 ——
     * 把「{@code level >= 1} 就返回 {@code UNLOCKED}」提到前置判断之前，
     * 结果 1 级节点跳过了前置检查，而且 {@code tryBuy} 当时只认 {@code PURCHASABLE}，
     * 于是任何 {@code max_level > 1} 的节点买过一次就再也买不了。
     * {@code TreeNodeStateTest} 里有专门的用例把这个顺序钉住，改顺序会直接变红。</p>
     *
     * @param node       被判定节点（非 {@code null}）
     * @param levelOf    「nodeId → 等级」；<b>查不到必须返回 0</b>，不得抛异常。
     *                   未知 id（前置不在树里、快照还没到）按 0 级处理，
     *                   与 {@link UpgradePlayerState#levelOf(String)} 的口径一致
     * @param currentEra 当前时代（客户端近似值，见 {@link #approximateEra}）
     */
    public static NodeState stateOf(UpgradeNode node, ToIntFunction<String> levelOf, int currentEra) {
        return stateOf(node, levelOf, currentEra, false);
    }

    /** 使用服务端确认的时代三准入事实。 */
    public static NodeState stateOf(UpgradeNode node, ToIntFunction<String> levelOf, int currentEra,
                                    boolean eraThreeContactAdmitted) {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(levelOf, "levelOf");
        // ① enabled=false：占位 / 未启用。参与拓扑（所以要画、要能当连线端点），
        //    但永不参与购买 —— §5.0.4 明确它**不是**「已完成」，所以按最暗的不可达成态。
        if (!node.enabled()) {
            return NodeState.UNREACHABLE;
        }
        int level = levelOf.applyAsInt(node.id());
        int max = MAX_LEVEL;
        // ② not 排除条件：第一版只表达「该节点已达 1 级」，成立即永久不可满足。
        if (notActive(node, levelOf)) {
            return NodeState.UNREACHABLE;
        }
        if (level >= max) {
            return NodeState.MAXED;
        }
        // ③ 时代门禁必须在条件之前（判定器 §3.3）：否则「跨代但条件齐全」会被画成可买。
        //
        // 例外与判定器一致：**时代入口**是打开这道门的钥匙，不能被自己挡住
        // （era=2 的入口要求 era>=2，而 era 由「已解锁的最高入口」推出 → 死锁）。
        // 只豁免时代这一项：前置与 enabled 照常生效，入口不是免费通行证。
        if (!node.isEraEntry() && currentEra < node.eraRank()) {
            return NodeState.LOCKED;
        }
        // ④ 前置。**这一关对「已买过」的节点同样有效**：升级到 2 级、3 级仍要满足前置，
        //    否则「满足一次就永久满足」会让条件形同虚设。
        if (!prereqsSatisfied(node, levelOf)) {
            return NodeState.LOCKED;
        }
        // ⑤ 保留已购与原有门槛优先级，最后检查时代三准入。
        if (UpgradeUnlockEvaluator.requiresEraThreeContact(node) && !eraThreeContactAdmitted) {
            return NodeState.LOCKED;
        }
        // ⑥ 到这里就是可买的。两个状态只是外观不同：
        //    0 级 = 从没买过（PURCHASABLE，边框高亮）；≥1 级未满 = 买过一些（UNLOCKED，中亮）。
        //
        //    ⚠ 原来这里写的是 `if (level >= 1) return UNLOCKED;` 出现在④**之前**，
        //    于是 1 级节点直接返回 UNLOCKED 并跳过前置判断；更致命的是 tryBuy 当时只认
        //    PURCHASABLE，导致任何 max_level > 1 的节点买过一级就再也买不了。
        //    现在的顺序（先判完所有门槛，最后才决定外观）才是对的。
        return level >= 1 ? NodeState.UNLOCKED : NodeState.PURCHASABLE;
    }

    /**
     * 客户端近似的当前时代：已解锁的时代入口里最大的 {@code era}；没有入口时按 1。
     *
     * <p>与服务端 {@link dev.voidcore.upgrade.UpgradePlayerState#era()} 的口径同源
     * （「已解锁的最高时代入口的 era」），但没有网络兜底，所以<b>只用于上色</b>。
     * 真正的时代门禁在服务端判定器里（{@code UpgradeUnlockEvaluator} 第②层）。</p>
     *
     * <p>入参是<b>全部节点</b>（不要求排序）：函数对每个节点只看
     * 「它是不是时代入口」+「它几级」，取最大 {@code eraRank()}。
     * 遍历成本 O(n)，调用方按帧缓存即可（{@code UpgradeTreeScreen.frameEra}）。</p>
     *
     * @param nodes   全部节点（{@code null} / 空 → 时代Ⅰ）
     * @param levelOf 「nodeId → 等级」，查不到返回 0
     */
    public static int approximateEra(List<UpgradeNode> nodes, ToIntFunction<String> levelOf) {
        Objects.requireNonNull(levelOf, "levelOf");
        int era = 0;
        if (nodes != null) {
            for (UpgradeNode node : nodes) {
                if (node != null && node.isEraEntry() && levelOf.applyAsInt(node.id()) >= 1) {
                    era = Math.max(era, node.eraRank());
                }
            }
        }
        // 没有任何已解锁入口时按时代Ⅰ：与 UpgradePlayerState#fresh() 的初值一致
        // （0 是「未初始化」，用它会让所有非 root 节点被画成锁定态）。
        return era == 0 ? UpgradePlayerState.FIRST_ERA : era;
    }

    /**
     * {@code not} 条件是否成立（只按「引用节点 ≥ 1 级」判定，与判定器的 NOT_FORBIDDEN_LEVEL 同值）。
     *
     * <p>{@code not} 是<b>排除</b>条件而不是前置：它不画连线、不参与拓扑与时代边界判定
     * （{@code docs/design/UPGRADE_TREE_GRAPH_DESIGN.md} §5.0.3）。</p>
     */
    public static boolean notActive(UpgradeNode node, ToIntFunction<String> levelOf) {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(levelOf, "levelOf");
        for (String notId : node.notNodes()) {
            if (levelOf.applyAsInt(notId) >= 1) {
                return true;
            }
        }
        return false;
    }

    /**
     * 前置是否全部满足：走 {@link UpgradeNode#effectiveGroups()} 的 N-of-M 统一逻辑。
     *
     * <p>只有当该组 {@code satisfied >= minRequired} 时才通过；<b>空前置视为满足</b>
     * （{@code docs/design/PREREQUISITE_MODEL.md} §3.1：空前置只表示「没有门槛」，不等于已完成 ——
     * 这里判的是「能不能买」，所以空前置正是可买）。</p>
     *
     * <p>组的遍历顺序与「第一个不满足就返回 false」的短路语义保持不变：
     * 服务端判定器报的也是「第一个不满足的组」，两者对齐才好对照。</p>
     */
    public static boolean prereqsSatisfied(UpgradeNode node, ToIntFunction<String> levelOf) {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(levelOf, "levelOf");
        List<UpgradeNode.PrereqGroup> groups = node.effectiveGroups();
        if (!node.hasAnyPrereq() || groups.isEmpty()) {
            return true;
        }
        for (UpgradeNode.PrereqGroup group : groups) {
            int satisfied = 0;
            for (String candidate : group.nodes()) {
                if (levelOf.applyAsInt(candidate) >= 1) {
                    satisfied++;
                }
            }
            if (satisfied < group.minRequired()) {
                return false;
            }
        }
        return true;
    }
}
