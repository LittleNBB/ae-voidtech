package dev.voidcore.upgrade;

import java.util.Optional;

import org.jetbrains.annotations.Nullable;

/**
 * 购买闸门：把「这一次购买请求允许不允许执行」收敛成<b>唯一</b>一处判定。
 *
 * <h2>为什么需要这个类（而不是把判定留在网络层或核心层）</h2>
 * <p>幂等闸门（「客户端以为的等级 == 服务端此刻的等级」）最初写在
 * {@code UpgradeBuyRequestHandler#process} 第⑤步。但升级有<b>两条</b>入口：
 * 虚空终端的升级树（网络包）与发电核心菜单的 {@code clickMenuButton}（vanilla 按钮包）。
 * 若只在网络层判，则菜单那条入口天然绕过它；若两处各写一遍，就是本项目明令禁止的
 * 「两处真相」—— 第二个入口迟早与第一个不一致，而这种不一致只会在「连点被扣两次料」
 * 这种偶发场景里暴露。</p>
 *
 * <p>所以判定下沉到这里：<b>核心（{@code PowerCoreBlockEntity#tryUpgrade}）在扣料之前
 * 调用一次</b>，两条入口共用同一条结论。网络层不再自己比较等级，只负责把「我是按几级发的」
 * 如实带上线。</p>
 *
 * <h2>判定顺序（不可调换）</h2>
 * <pre>
 * ① snapshot / state 缺失        → NO_SNAPSHOT（fail-closed：证明不了合法就拒绝）
 * ② 快照里没有这个节点            → NO_NODE
 * ③ 节点存在但 enabled = false    → DISABLED
 * ④ 等级不一致（幂等闸门）        → STALE_LEVEL
 * ⑤ 已满级                       → MAXED
 * ⑥ 其余全部委托 {@link UpgradeUnlockEvaluator} → ERA_LOCKED / PREREQ / OK
 * </pre>
 *
 * <p><b>为什么④在⑤之前</b>：一次双击的第二个包，其语义是「我以为还是 N 级」，
 * 而此刻节点可能已经满级。先报 STALE_LEVEL 才说得清「你这条请求基于过期状态」；
 * 先报 MAXED 会让日志里分不清「玩家真的点满了」与「重复包被拦」。
 * 反过来，③（disabled）在④之前：禁用是数据层属性，与请求新鲜度无关。</p>
 *
 * <p><b>为什么⑥委托而不是把四层条件抄一遍</b>：{@link UpgradeUnlockEvaluator} 已经拥有
 * 「时代门禁 → not 排除 → N of M」这条顺序（且顺序本身就是契约）。抄一份意味着
 * 时代门禁的豁免规则（时代入口）、not 的优先级、空前置语义全都要维护两份 ——
 * 两份判定迟早给出两个答案，而玩家看到的是「界面说能买、点了说不能」。
 * 本类只做一件事：把 evaluator 的结论<b>归类</b>成调用方需要区别对待的几种拒绝。</p>
 *
 * <p><b>零 Minecraft 依赖</b>：{@code docs/design/RULE_COMPONENTS_DESIGN.md} §7 要求规则层能离线跑完，
 * 因此本类只碰 {@link String} / {@code int} 与三个纯逻辑类型。这也是它自己持有一份
 * {@link #LEVEL_UNSPECIFIED} 常量的原因（见该常量的注释）。</p>
 *
 * <p><b>线程模型</b>：纯静态函数 + 不可变入参，无状态、可重入；调用方（服务端主线程）
 * 在扣料前调用一次即可。判定本身<b>不写</b>任何状态 —— 支付与写等级是核心的职责。</p>
 */
public final class UpgradePurchaseGate {

    /**
     * {@code expectedLevel} 的「未指定」哨兵值（{@code -1}）。
     *
     * <p><b>为什么这里再放一份，而不是直接引用
     * {@code UpgradeBuyRequestPayload.LEVEL_UNSPECIFIED}</b>：本类零 Minecraft 依赖，
     * 而 {@code ...upgrade.net.UpgradeBuyRequestPayload} 是网络载荷，它 import 了
     * {@code net.minecraft.network.*}。让规则层反向依赖 net 包，等于把
     * 「判定能离线跑」这条约束拆掉 —— 反过来（net 包引用规则层）才是正确的依赖方向，
     * 所以常量在这里定义、由 net 包那一侧<em>不</em>引用本类（两个值同值时也无需引用）。</p>
     *
     * <p><b>两处取值必须一致</b>（当前都是 {@code -1}）：它们通过「网络层的
     * {@code hasExpectedLevel()} 只放行 {@code >= 0}，未指定才用哨兵」这一条约定对齐。
     * 改动任一处都要同步另一处，否则哨兵会变成一个真实等级（{@code 0}）而被当成
     * 「客户端以为它是 0 级」。用 {@code -1} 而不是 {@code 0}：{@code 0} 是合法的
     * 真实等级（没买过），拿它当哨兵会让「本来就是 0 级」的请求看起来像「没带等级」。</p>
     */
    public static final int LEVEL_UNSPECIFIED = -1;

    private UpgradePurchaseGate() {
        // 纯静态工具类：不允许实例化。判定无状态，每次调用都从入参重新推导，
        // 这样「同一个请求判两次」永远得到同一个答案（幂等的另一半）。
    }

    /**
     * 拒绝原因。<b>调用方据此选择提示文案</b>，所以每个值对应一种「玩家该怎么做」。
     */
    public enum Reject {
        /** 通过：可以继续到支付阶段。 */
        OK,
        /**
         * 判定输入缺失（服务端没有可用快照，或调用方没给玩家状态）。
         *
         * <p>这是 <b>fail-closed 的落点</b>：证明不了这次购买合法就拒绝，
         * 绝不允许「快照缺失 → 跳过校验直接放行」。</p>
         */
        NO_SNAPSHOT,
        /** 当前快照里没有这个节点（拼错 / 被隔离 / 数据包换了一版）。 */
        NO_NODE,
        /** 节点存在但 {@code enabled = false}：参与拓扑，不参与购买。 */
        DISABLED,
        /**
         * 已购买（Phase 3：节点一次可买，买过就不能再买）。
         *
         * <p>旧名 {@code MAXED}（「已满级」）。语义变更：等级概念已退役，
         * 现在只有「买过 / 没买过」两态。</p>
         */
        ALREADY_PURCHASED,
        /**
         * 幂等闸门：请求携带的状态与核心当前状态不符（重复包 / 连点 / 旧界面）。
         *
         * <p>它与「快照版本不符」（网络层的 generation）是两件事：同一版数据下重复提交
         * 也会触发它，而这种场景对日志诊断最有价值。</p>
         */
        STALE_STATE,
        /** 时代未到（含 {@code not} 排除条件已成立 —— 见 {@link #check} 的映射说明）。 */
        ERA_LOCKED,
        /** 前置条件（N of M）未满足。 */
        PREREQ
    }

    /**
     * 判定结论。
     *
     * @param reject 拒绝原因；{@link Reject#OK} 表示允许购买
     * @param reason 具体的阻塞细节（{@code null} 表示「没有可描述的阻塞原因」：
     *               通过时没有原因；幂等闸门这类「与规则无关」的拒绝也不去伪造一个
     *               {@link UpgradeUnlockEvaluator.BlockReason} —— 编造一个
     *               {@code NodeDisabled} 之类的假原因只会让日志说谎）。
     *               存在时调用方可以直接用 {@link UpgradeUnlockEvaluator#describe} 生成文案。
     */
    public record Decision(Reject reject, @Nullable UpgradeUnlockEvaluator.BlockReason reason) {

        /**
         * 是否放行。用方法而不是让每个调用方写 {@code reject == Reject.OK}：
         * 这个比较会出现在核心与网络层两处，写成方法就只有一处可改。
         */
        public boolean ok() {
            return reject == Reject.OK;
        }
    }

    /**
     * 判定「这次购买请求能否执行」。
     *
     * <p><b>只读</b>：不调用任何 set 方法，不修改 {@code snapshot} / {@code state}。
     * 支付与写等级由调用方在 {@link Decision#ok()} 为 {@code true} 之后执行。</p>
     *
     * @param snapshot      服务端当前快照（可为 {@code null}：返回 {@link Reject#NO_SNAPSHOT}）
     * @param state         玩家状态（等级表 + 时代）。{@code null} 归入
     *                      {@link Reject#NO_SNAPSHOT}：两者都是「判定输入缺失」，
     *                      都是调用方的编程错误，都必须 fail-closed。这里刻意不为它新增
     *                      一个枚举值 —— 对玩家而言「服务端没有可用数据」是同一句话，
     *                      而多一个只在 bug 时出现的分支只会增加穷尽 switch 的维护成本。
     * @param nodeId        目标节点 id（快照口径：本命名空间为裸名）
     * @param expectedLevel 请求方以为的当前等级；{@link #LEVEL_UNSPECIFIED} 表示跳过闸门
     *                      （只供服务端内部路径使用，网络路径一律被 handler 拒绝）
     * @return 不可变结论
     */
    public static Decision check(UpgradeTreeSnapshot snapshot, UpgradePlayerState state,
                                 String nodeId, int expectedLevel) {
        // ① 输入缺失 → fail-closed。
        if (snapshot == null || state == null) {
            return new Decision(Reject.NO_SNAPSHOT, null);
        }

        // ② 节点是否存在。快照的 getNode 不返回被隔离节点，所以「被隔离」也落到这一支。
        // 这里仍然问一次 evaluator 只是为了拿到**准确原因**（Quarantined / NodeNotFound），
        // 而不是自己判隔离 —— 否则隔离清单的读法就有了第二份实现。
        Optional<UpgradeNode> found = snapshot.getNode(nodeId);
        if (found.isEmpty()) {
            UpgradeUnlockEvaluator.UnlockResult probe =
                    UpgradeUnlockEvaluator.evaluate(snapshot, state, nodeId);
            return new Decision(Reject.NO_NODE, probe.blockedBy());
        }
        UpgradeNode node = found.get();

        // ③ 禁用：数据层属性，先于请求新鲜度判断。
        if (!node.enabled()) {
            return new Decision(Reject.DISABLED,
                    new UpgradeUnlockEvaluator.BlockReason.NodeDisabled(node.id()));
        }

        int current = state.levelOf(nodeId);

        // ④ 幂等闸门：必须是「精确相等」而不是「≥」—— 用 ≥ 就退化成「客户端说什么都信」。
        // expectedLevel 落后（重放包）与超前（旧界面看到的状态不同）都拦：两者都属于
        // 「这条请求基于一个不存在的状态」，放过去就会多扣一份料。
        if (expectedLevel != LEVEL_UNSPECIFIED && expectedLevel != current) {
            return new Decision(Reject.STALE_STATE, null);
        }

        // ⑤ 已购买（Phase 3：一次可买）。放在④之后：重复包应先被识别成「过期请求」，
        // 那比「已购买」更有诊断价值 —— 前者说明客户端状态不同步，后者只是正常拒绝。
        if (current >= 1) {
            return new Decision(Reject.ALREADY_PURCHASED,
                    new UpgradeUnlockEvaluator.BlockReason.LevelMaxed(
                            node.id(), current, 1));
        }

        // ⑥ 其余（时代门禁 / not 排除 / N of M / 空前置）全部委托 evaluator，绝不复制。
        UpgradeUnlockEvaluator.UnlockResult result =
                UpgradeUnlockEvaluator.evaluate(snapshot, state, nodeId);
        if (result.canPurchase()) {
            return new Decision(Reject.OK, null);
        }
        UpgradeUnlockEvaluator.BlockReason reason = result.blockedBy();
        // 归类口径：玩家能理解成「还差一个时代」的两种原因合成 ERA_LOCKED ——
        // EraLocked 是「时代未到」，NotConditionActive 是「排除条件已成立（永久不可满足）」，
        // 后者按设计属于跨代/越界语义（not 用来禁止跨代组合）。其余（组未满足、节点消失等）
        // 一律 PREREQ，界面表现为「条件未满足」。
        boolean eraLike = reason instanceof UpgradeUnlockEvaluator.BlockReason.EraLocked
                || reason instanceof UpgradeUnlockEvaluator.BlockReason.NotConditionActive;
        return new Decision(eraLike ? Reject.ERA_LOCKED : Reject.PREREQ, reason);
    }
}
