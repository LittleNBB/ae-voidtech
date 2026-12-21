package dev.voidcore.upgrade.queue;

import dev.voidcore.structure.FormationState;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.jetbrains.annotations.Nullable;

/**
 * 自动升级队列的调度内核：给定「玩家排的队列表」+「此刻世界的样子」，算出这一轮
 * <b>每一项的状态</b>、<b>哪些项该出队</b>、以及<b>这一个动作</b>该怎么走。
 *
 * <h2>为什么需要这个类</h2>
 * <p>{@code docs/design/AUTO_UPGRADE_QUEUE_DESIGN.md} 要解决的核心难点只有一句话：
 * 「某个节点卡住时，不能干等着让整条队列停摆，也不能错误地连带卡死本来能跑的节点」。
 * 这两条要求在一段代码里是互相拉扯的 —— 想省事就会做「冻结」或者「沿图传播阻塞」，
 * 那都违反第二条；想稳妥就会每轮把所有检查都跑一遍然后什么都不做，那违反第一条。
 * 本类就是那个平衡点，而且它只有一个实现（不是分散在 BE、GUI、网络层各写一份）。</p>
 *
 * <h2>不维护「冻结集合」（三条理由）</h2>
 * <p>「冻结集合」指：某项因故阻塞时给它打一个标记，之后不再重算，直到有人显式解冻。
 * 这条路被明确否决（{@code docs/design/AUTO_UPGRADE_QUEUE_DESIGN.md} §2.1），理由有三条：</p>
 * <ol>
 *   <li><b>状态会与真实情况脱节</b>。冻结标记是一份<b>缓存</b>，而它的真值来自库存、前置、
 *       所有者、网络状态 —— 这四个都能在两次 tick 之间改变。缓存一旦落后，
 *       调度器就在按一个不存在的世界做决定（典型表现：材料早就到齐了，项还是「缺材料」，
 *       因为没人去刷新那个标记）。</li>
 *   <li><b>显式解冻漏一处就永久卡死</b>。解冻需要一个「什么时候该解冻」的判断，
 *       而那个判断本质上就是「重新求值」—— 既然无论如何都要重新求值才能知道该不该解冻，
 *       那缓存里存的那份结论就没有任何价值，只剩漏判的风险。而「永久卡死」是最坏的失败模式：
 *       玩家没有任何办法自救，只能删队列。</li>
 *   <li><b>OR 条件根本无法表达</b>。这是最硬的一条：冻结是<b>逐项</b>的布尔的，
 *       而 {@code any} 组要求的是「在若干条路径里至少一条通」。当 A 阻塞、C 已满足时，
 *       B 完全应该跑 —— 但「A 冻结 → 以 A 为前置的都冻结」这条规则会把 B 一起冻掉。
 *       要修就得在冻结时判断每条路径，那等于把求值逻辑再实现一遍（还可能实现得不一样）。</li>
 * </ol>
 * <p>本类因此<b>无状态</b>：每次调用都从入参重新推导，不读缓存、不写缓存。
 * 同一个 {@code (entries, ctx)} 在同一次调用里必然得到同一个结论（幂等），
 * 而结论会随 {@code ctx} 的变化自动跟上。</p>
 *
 * <h2>OR 语义天然成立（不需要任何特殊处理）</h2>
 * <p>因为本类只看 {@link QueueContext#firstUnmetPrerequisite(String)} 的返回值，
 * 而那个接口的语义是「该节点<b>自身</b>的前置组里第一个未满足的项」，<b>不</b>包含
 * 「某个前置自己是否被阻塞」。于是：</p>
 * <pre>
 * 节点图：  A ──┐
 *               ├─→ B 的 any 组 = [A, C]
 *           C ──┘
 *
 * 第 1 轮：A 缺材料（BLOCKED_MATERIALS）；C 已买下 → 已购项出队
 * 第 2 轮：B 的前置组里 C 已满足 → firstUnmetPrerequisite(B) == null → B 是 READY
 *          A 的状态完全不影响 B
 * </pre>
 * <p><b>绝不把阻塞传播给图后裔</b>。这条规则不是优化，而是正确性：
 * 传播会让「任意一个叶子缺料 → 整棵树停摆」，而那正是本设计要避免的失败模式。
 * 反过来，若 {@code any} 组里一条都不满足，B 就老老实实是
 * {@link QueueStatus#WAITING_PREREQUISITE} —— 那时它确实缺前置，不是被牵连。</p>
 *
 * <h2>活动任务优先级（为什么它在普通推导之前）</h2>
 * <p>活动任务（{@link ActiveCraft}）是<b>外部事实</b>：AE2 那边真的有一单在跑，
 * 材料真的已经被扣住、CPU 真的被占着。这个事实<b>不能</b>被本地重算覆盖 ——
 * 若先做普通推导，「前置刚好被数据包改了」或「节点刚好被禁用了」就会让这一项变成
 * {@code WAITING_PREREQUISITE} / {@code UNREACHABLE}，而调度器随后会认为
 * 「没有活动任务」，于是一边有一单在跑、一边又去下单或扣料。</p>
 * <p>所以顺序是：<b>先承认外部事实，再考虑本地条件</b>。活动项哪怕前置已经不满足、
 * 所有者已经变了，它这一轮仍然只是「正在合成」（或「取消中」），不做任何前置/材料/所有者推导。
 * 等 AE2 回调把它清掉，下一轮它自然会按新条件重新求值 —— 这就是「不缓存」的另一半好处：
 * 不需要在活动期间把这些条件存下来，也不需要决定「条件变过时该怎么办」。</p>
 *
 * <h2>本类的求值顺序（代码就是规格，任何调换都要重审）</h2>
 * <pre>
 * ① 全局暂停：{@code globalPause() != NONE}
 *        → 每一项都 PAUSED_GLOBAL + GlobalPause(cause)
 *        → toRemove = []、action = Paused(cause)、直接返回
 *        （不清空、不重排、不清理已购项：暂停时「已购买」的结论往往也不可信）
 *
 * ② 按 entries 原序逐项求值（绝不排序、绝不重排 —— 队列顺序就是玩家意图顺序）
 *    a. 已购且不是活动项 → 进 toRemove，outcome 占位 READY/null（不参与动作决策）
 *    b. 是活动项        → CRAFTING / CANCEL_REQUESTED，reason = null，到此为止
 *    c. 其余：nodeState → ownerChanged → permanentlyBlocked
 *            → firstUnmetPrerequisite → actualContactTooLow → missingMatterPort
 *            → canAffordNow → missingFor → autoCraftStructureState（命中即停）
 *
 * ③ 决策（全部求值完成后）：
 *    toRemove 非空        → Remove(toRemove)      ← 只改本地队列，可先做
 *    有活动任务            → Wait                  ← 占着槽，Execute / Craft 全都不做
 *                                                    （Execute 也会扣 ME 材料，见 ③-2 的修正说明）
 *    否则第一个 READY     → Execute(nodeId)       ← 不占 AE2 的 CPU，所以排在 CPU 闸门之前
 *    否则逐个 BLOCKED_MATERIALS 项尝试下合成单：
 *         缺口取「下单口径」（{@code craftGapsFor}：只算 ME 侧），不是展示口径
 *         退避中的缺口（{@code craftRetryReady == false}）直接跳过，继续扫后续缺口/项
 *         有可合成缺口 + 有空闲 CPU → Craft(该项, 第一个可合成缺口)，状态保持 BLOCKED_MATERIALS
 *         有可合成缺口 + 无空闲 CPU → 该项状态改写为 WAITING_CPU，展示缺口原样保留
 *         全部缺口都不可合成 → 该项状态改写为 BLOCKED_RECIPE + MissingRecipe(第一个不可合成缺口)
 *         该缺口清单为空 / 全在退避（理论不可达或暂时性失败）→ 跳过
 *    以上都没产出非 Wait 的结论 → Wait
 * </pre>
 *
 * <h2>为什么「该造多少」用另一份缺口清单（{@code craftGapsFor}）</h2>
 * <p>{@link QueueContext#missingFor(String)} 回答的是「这一项买得起吗」，
 * 它的口径是「背包通道与 ME 通道各算一份，取总缺口更小的那条」—— 那是<b>展示</b>口径，
 * 玩家看到的「还差 4 个」确实是对的。但合成单只能消耗 ME 网络里的材料，
 * <b>背包里的东西不会被合成单用掉</b>。拿展示口径去下单会双向出错：</p>
 * <ul>
 *   <li>某件材料背包里已有 → 展示口径说「不缺」→ <b>永远不下合成单</b>，而 ME 侧其实缺；</li>
 *   <li>某件材料 ME 侧缺口比展示口径更大 → 下的单<b>造不够</b>，下一轮再来一次。</li>
 * </ul>
 * <p>所以决策阶段向上下文要第二份清单（{@link QueueContext#craftGapsFor}），
 * 而<b>状态与 UI 仍然用展示口径</b>：玩家看到的是他真实的处境，不是 AE2 的内部口径。</p>
 * </pre>
 *
 * <h2>为什么 BLOCKED_RECIPE 不能因单个缺口「判死」整项</h2>
 * <p>一个节点可能同时缺 <i>铁锭 ×16</i> 与 <i>某种只能在特定机器里做的锭 ×2</i>。
 * 铁锭能在 ME 网络里合成出来，于是这一项<b>确实有出路</b> —— 先把铁锭造出来，
 * 材料就少了一半，下一轮再处理另一个。若因为「有一个缺口不可合成」就把整项标成
 * {@link QueueStatus#BLOCKED_RECIPE} 并停止重试，玩家会看到「缺配方」，
 * 然后去查一个根本不存在的样板问题，而实际上系统只要把铁锭造出来就能推进。</p>
 * <p>所以判据是「<b>全部</b>缺口都不可合成」才算 {@code BLOCKED_RECIPE}；
 * 只要还有<b>一个</b>可合成的缺口，就为它下单一 —— 缺口清单是<b>逐项</b>可行动的，
 * 状态却是<b>整项</b>的，两者粒度不同，这个差异必须显式处理。</p>
 *
 * <p><b>为什么一轮只下一个合成单</b>：{@link ActiveCraft} 唯一（一台核心最多一单），
 * 同时下多个单会立刻违反那条并发策略。剩下的缺口不用排队记录 ——
 * 下一轮 {@code missingFor} 会自然少掉已造出来的那部分（如果造出来了的话）。
 * 队列不缓存结论，所以也不需要「记住还有哪些缺口待造」。</p>
 *
 * <p><b>为什么 ③ 里要改写 outcome</b>：{@link QueueStatus#BLOCKED_RECIPE} 只在决策阶段才知道
 * （求值阶段只问「库存够不够」，不问「造不造得出来」）。而 {@code Plan#outcomes} 要在同一轮里
 * 就告诉 UI 真相，否则面板会先显示「缺材料」、下一轮才变「缺配方」，玩家看到一次闪烁。
 * 因此内部用可变的 {@code ArrayList} 构建，在 ③ 里就地替换，最后统一 {@code List.copyOf} 出口。</p>
 *
 * <h2>纯函数 · 零 Minecraft 依赖</h2>
 * <p>本类不持有任何字段，不读时钟、不读静态状态，只调用 {@link QueueContext}。
 * 所有 MC/AE2 的东西都在那个接口的实现侧，所以本类可以在零 MC 的 test 源集里被 JUnit 直接跑到
 * （见 {@link QueueStatus} 类注释末段）。</p>
 *
 * <p><b>线程模型</b>：服务端主线程调用；本类无共享可变状态，可重入。但
 * {@link QueueContext} 的实现方未必线程安全，所以调用方仍需保证「同一次 plan 调用不与世界修改并发」。</p>
 */
public final class QueuePlanner {

    private QueuePlanner() {
        // 纯静态工具类：不允许实例化。判定无状态，每次调用都从入参重新推导 ——
        // 这样「同一份输入判两次」永远得到同一个答案，也是「不维护冻结集合」能成立的前提。
    }

    /**
     * 单个队列项的求值结论。
     *
     * @param nodeId 该项的节点 id（与 {@link QueueEntry#nodeId()} 相同，
     *               冗余带出来是为了让 UI 不必再拿 index 回查队列 —— 队列在同一轮里可能被清理）
     * @param status 状态；取值含义见 {@link QueueStatus}
     * @param reason 结构化阻塞原因；{@link QueueStatus#READY}、
     *               {@link QueueStatus#CRAFTING}、{@link QueueStatus#CANCEL_REQUESTED}
     *               时为 {@code null}（这些状态没有「阻塞原因」可言，编一个只会让 UI 说假话）
     */
    public record EntryOutcome(String nodeId, QueueStatus status,
                              @Nullable QueueBlockReason reason) {
    }

    /**
     * 一轮调度的完整结论。
     *
     * <p>三个字段都是<b>不可变副本</b>：本对象会被 UI 跨 tick 持有（面板每帧读它），
     * 若把内部可变列表直接暴露出去，一次 {@code add} 就能让同一份结论显示出两个不同的内容 ——
     * 这与 {@code UpgradeUnlockEvaluator.UnlockResult} 的规范化理由相同。</p>
     *
     * @param outcomes 每一项的结论，<b>与入参 entries 同序、同长度</b>（包括那些即将被移除的项 ——
     *                 UI 要能显示「这一项已购买，正在出队」）。空队列时为空列表
     * @param toRemove 本轮该移出队列的节点 id（保持队列原序）。
     *                 <b>非空时</b> {@link #action()} 一定是 {@link QueueAction.Remove}：
     *                 「先清理再干活」是刻意的优先级，见 {@link QueuePlanner} 类注释 ③
     * @param action   本轮唯一的动作，<b>非 {@code null}</b>；每轮恰好一个的理由见
     *                 {@link QueueAction} 类注释
     */
    public record Plan(List<EntryOutcome> outcomes, List<String> toRemove, QueueAction action) {

        /**
         * 规范化：两个列表转不可变副本，{@code action} 必须非空。
         *
         * <p>列表的 {@code null} 被规范化成空列表（调用方手写 {@code new Plan(...)} 时的手滑，
         * 语义上等价于「没有」），但 {@code action} 用 {@link Objects#requireNonNull} 拒绝：
         * 一个 {@code null} 的 action 会让调用方的穷尽 {@code switch} 抛 NPE，
         * 而那个 NPE 会发生在 tick 里、堆栈指不到任何有用的地方。
         * 宁可让构造在这里失败（编程错误），也不要让调度循环在半夜崩掉。</p>
         */
        public Plan {
            outcomes = outcomes == null ? List.of() : List.copyOf(outcomes);
            toRemove = toRemove == null ? List.of() : List.copyOf(toRemove);
            Objects.requireNonNull(action, "action 不能为空（没有动作时用 QueueAction.Wait）");
        }
    }

    /**
     * 算这一轮。
     *
     * <p><b>只读</b>：不调用任何会改世界的上下文方法（接口本身也禁止副作用），
     * 不修改 {@code entries}。执行动作是调用方的事。</p>
     *
     * <p><b>入参顺序即语义</b>：{@code entries} 必须按 {@code sequence} 升序
     * （{@link UpgradeQueue#entries()} 已保证）。本方法<b>绝不排序</b> ——
     * 排序会把「玩家排的顺序」换成「某个字段决定的顺序」，而两者不同时，
     * 玩家会看到自己排的队莫名被重排（{@code docs/design/AUTO_UPGRADE_QUEUE_DESIGN.md} §2.2）。</p>
     *
     * @param entries 队列（有序、不可变；调用方保证按 sequence 升序）
     * @param ctx     世界状态查询接口（只读）
     * @return 不可变结论（outcomes / toRemove / action）
     * @throws NullPointerException {@code entries} 或 {@code ctx} 为 {@code null}。这是调用方的
     *                              编程错误，不是可恢复的业务情况：静默返回一个空 Plan 会被
     *                              当成「队列已清空」，进而删掉玩家的排队。反过来说，
     *                              <b>上下文实现方返回的非法数据</b>（如 {@code null} 的
     *                              {@code missingFor} / {@code nodeStateOf}）<b>不会</b>抛异常，
     *                              而是按各处注释里写明的保守方向降级 —— 一个实现方的疏忽
     *                              不该让整个调度循环崩在 tick 里。
     */
    public static Plan plan(List<QueueEntry> entries, QueueContext ctx) {
        Objects.requireNonNull(entries, "entries 不能为空");
        Objects.requireNonNull(ctx, "ctx 不能为空");

        // 防御性拷贝：本方法是长循环，若调用方传的是可变列表并在别处改动，
        // 会在中途抛 ConcurrentModificationException 或读到半新半旧的内容。
        // 拷贝的代价是每轮一次数组复制，可以忽略。
        List<QueueEntry> ordered = List.copyOf(entries);
        int size = ordered.size();

        // ===================== ① 全局暂停优先 =====================
        //
        // 放第一位，且一旦命中就整轮返回：暂停期间不做任何支付、不做任何清理、不重排。
        // 「暂停不清理」看似可以放宽（清理是本地操作），但暂停的原因常常是「读不到权威数据」
        // （PauseCause.SNAPSHOT_NOT_READY），此时的「已购买」结论本身不可信。
        PauseCause cause = ctx.globalPause();
        if (cause == null) {
            // 接口约定不允许返回 null（见 QueueContext#globalPause 的注释）。
            // 这里按 NONE 处理而不是抛异常：一个实现方的疏忽不该让整个调度循环崩在 tick 里，
            // 而「当成没暂停」在语义上是最接近的猜测（它的后果只是照常求值，不会误删数据）。
            cause = PauseCause.NONE;
        }
        if (cause != PauseCause.NONE) {
            // ---- 暂停期间「已提交任务的生命周期」不受影响（2026-12-02 修正）----
            //
            // 全局暂停的语义被收紧为：**只禁止新的执行与提交，不冻结已提交任务的管理**。
            // 所以活动槽里那一项必须保留它真实的状态标签（CRAFTING / CANCEL_REQUESTED），
            // 而不是被一律涂成 PAUSED_GLOBAL。
            //
            // 为什么这不是「显示细节」而是正确性：
            //   · 网络或快照暂停时，AE2 那边可能仍有一单在跑、
            //     材料已被扣住、甚至取消请求还在等权威回调。把它显示成「暂停」会让玩家
            //     以为「什么都没发生」，进而重复操作或误判材料去向。
            //   · 玩家在暂停期间发起的取消**不会**被暂停挡住（取消走 UpgradeQueue 容器
            //     与阶段 2 的回调，不经过本方法）。若状态标签被暂停覆盖，玩家就看不到
            //     自己那次取消是否还在等待，这直接违反「取消中必须可见」的两段式语义。
            //
            // 这一步**不改变任何动作**：动作仍是 Paused(cause)，仍然不 Execute / 不 Craft /
            // 不 Remove，toRemove 仍为空，活动槽也**不**被释放。改的只是每项的状态标签，
            // 让「外部事实」在暂停期间依然如实呈现 —— 这与 ② 里「活动任务优先于普通推导」
            // 是同一条原则在暂停分支上的延续。
            ActiveCraft pausedActive = ctx.activeCraft();
            List<EntryOutcome> pausedOutcomes = new ArrayList<>(size);
            QueueBlockReason.GlobalPause pauseReason = new QueueBlockReason.GlobalPause(cause);
            for (QueueEntry entry : ordered) {
                // 只有「确实是活动槽里那一项」才保留活动标签。其余一律 PAUSED_GLOBAL。
                boolean isActive = pausedActive != null && pausedActive.nodeId().equals(entry.nodeId());
                if (isActive) {
                    QueueStatus activeStatus = pausedActive.cancelRequested()
                            ? QueueStatus.CANCEL_REQUESTED
                            : QueueStatus.CRAFTING;
                    // reason 留 null：这一项的「阻塞原因」不是暂停，它正被外部事实占据。
                    // 填一个 GlobalPause 会让 UI 同时显示「暂停」与「合成中」两条互相矛盾的信息。
                    pausedOutcomes.add(new EntryOutcome(entry.nodeId(), activeStatus, null));
                } else {
                    pausedOutcomes.add(new EntryOutcome(entry.nodeId(), QueueStatus.PAUSED_GLOBAL, pauseReason));
                }
            }
            return new Plan(pausedOutcomes, List.of(), new QueueAction.Paused(cause));
        }

        // ===================== ② 逐项求值 =====================
        //
        // 活动任务只取一次：它在一次 plan 调用里是常量（本次调用的输入快照），
        // 反复问上下文既浪费，也可能在实现方不小心有副作用时读出两个不同的值。
        ActiveCraft active = ctx.activeCraft();

        List<EntryOutcome> outcomes = new ArrayList<>(size);
        List<String> toRemove = new ArrayList<>();
        // 记录「占位 READY」的下标：它们不参与 ③ 的 Execute 决策。
        // 用 boolean[] 而不是在 ③ 里判「nodeId 在 toRemove 里」——
        // 后者在重复 nodeId 的异常数据下会误伤（虽然 UpgradeQueue 不允许重复，但 plan 是公开 API）。
        boolean[] removedPlaceholder = new boolean[size];

        for (int i = 0; i < size; i++) {
            QueueEntry entry = ordered.get(i);
            String nodeId = entry.nodeId();
            // 显式带上 active != null：不依赖「activeNodeId 非空 ⇒ active 非空」这条隐含推理。
            // 这样编译器与读者都能一眼确认下面的 active.cancelRequested() 不会 NPE。
            boolean isActive = active != null && active.nodeId().equals(nodeId);

            // ---- a. 已购且不是活动项：出队 ----
            //
            // 活动项即使已经「已购买」也不能在这里出队：那说明这一单刚结算完、回调还没清槽，
            // 此时删掉队列项会让随后的回调找不到它对应的那一行（无处可报「完成了」）。
            if (!isActive && ctx.isPurchased(nodeId)) {
                toRemove.add(nodeId);
                removedPlaceholder[i] = true;
                // 状态用 READY + null 占位：它确实「没有阻塞原因」，这句话是成立的。
                // 但它不代表可执行 —— 见 removedPlaceholder 与 QueueStatus.READY 的注释。
                outcomes.add(new EntryOutcome(nodeId, QueueStatus.READY, null));
                continue;
            }

            // ---- b. 活动任务优先（必须在普通推导之前）----
            //
            // 外部事实优先：AE2 那边真有一单在跑，不能被「前置刚好变了」这类本地重算覆盖。
            // 走到这里就结束，不再问 nodeState / ownerChanged / 材料 —— 见类注释。
            if (isActive) {
                QueueStatus status = active.cancelRequested()
                        ? QueueStatus.CANCEL_REQUESTED
                        : QueueStatus.CRAFTING;
                outcomes.add(new EntryOutcome(nodeId, status, null));
                continue;
            }

            // ---- c. 普通状态推导（命中即停）----
            outcomes.add(evaluateOne(entry, ctx));
        }

        // ===================== ③ 决策 =====================

        // ③-1 先清理。清理优先于执行：已购项继续留在队列里会让「第一个 READY」指向一个
        // 已经买过的节点（虽然它们被标成占位 READY，但一旦有人按 status 过滤就会踩到），
        // 而且「先删再买」在 UI 上是一个更可解释的顺序（玩家看到自己的清单变短）。
        if (!toRemove.isEmpty()) {
            return new Plan(outcomes, toRemove, new QueueAction.Remove(toRemove));
        }

        // ③-2 有活动任务（含 CANCEL_REQUESTED）：等。绝不执行任何会动 ME 材料的动作。
        //
        // ⚠ 【顺序修正 2026-12-01】这一支必须排在 ③-3 的「第一个 READY → Execute」<b>之前</b>。
        //
        // 曾经排在后面，后果是：A 的合成单正在取消中、B 恰好材料够，planner 会返回
        // {@code Execute(B)} —— 而 {@code Execute} 的含义是「扣 ME 网络的料并写等级」
        // （见 {@link QueueAction.Execute}）。于是同一个 tick 里：
        //   · AE2 正在为 A 的取消退还材料（中间产物由 CPU 的 storeItems 稍后 dump 回网）；
        //   · 我们同时在按 B 的成本从同一个网络扣料。
        // 两条账同时改同一份库存，扣减/退还的先后顺序不确定，玩家会看到「取消 A 之后
        // 材料对不上」。这正是 {@code AUTO_UPGRADE_QUEUE_DESIGN.md} §5.4 的串行策略
        // （「上一单完成/失败/取消且退款确认后，才发起下一单」）要避免的情况。
        //
        // 所以语义收紧为：<b>活动槽被占用期间，调度器不做任何动作，只等</b>。
        // {@code Execute} 虽然不占 AE2 的 CPU，但它会动 ME 材料，因此同样要等。
        // 这不引入「永久卡死」风险：取消是两段式的，权威回调（{@code jobStateChange}）
        // 一定会到达并清空活动槽，下一轮 B 自然可以被执行。
        //
        // 清理（③-1）仍然优先：移除队列项只改本地队列，不碰 ME 材料，与活动任务无冲突。
        if (active != null) {
            return new Plan(outcomes, toRemove, new QueueAction.Wait());
        }

        // ③-3 第一个 READY → 执行。只看第一个：队列顺序就是玩家意图顺序（§2.2 顺延）。
        for (int i = 0; i < outcomes.size(); i++) {
            if (removedPlaceholder[i]) {
                continue;
            }
            EntryOutcome outcome = outcomes.get(i);
            if (outcome.status() == QueueStatus.READY) {
                return new Plan(outcomes, toRemove, new QueueAction.Execute(outcome.nodeId()));
            }
        }

        // ③-4 CPU 闸门：全局的「有没有一台能被自动选中的空闲 CPU」。
        //
        // 【它仍然排在 ③-3 之后】READY 项的 Execute 会扣 ME 材料，但它<b>不占 AE2 的 CPU</b>，
        // 所以「没有空闲 CPU」不该拖住一次本来就能完成的购买。这条与 ③-2 的串行规则不冲突：
        // 那里等的是「已经有一单在跑」，这里等的是「没有 CPU 可接新单」。
        //
        // 【它不再是「直接 return Wait」】闸门关着时仍要扫一遍缺口，因为
        // 「这一项在等 CPU」与「这一项缺配方」是两种完全不同的处境（前者等一等就好，
        // 后者必须去装样板）。一律返回 Wait 会让面板把它们显示成同一种。
        Boolean cpuCooling = null;

        // ③-5 为缺口下合成单（CPU 空闲时才真的下）。
        //
        // 遍历所有 BLOCKED_MATERIALS 项（不是只看第一个）：第一个的缺口可能全都造不出来，
        // 而后面某一项的缺口是能造的。若只看第一个就 Wait，等于让「缺配方」的项
        // 拖住整条队列 —— 正是 §4.1 要避免的「统一显示 A 卡住了」。
        //
        // 对每个不可合成的项仍然要改写它的 outcome（BLOCKED_RECIPE）：
        // 「这一项的全部缺口都造不出来」是关于该项的真实论断，与最终动作无关。
        for (int i = 0; i < outcomes.size(); i++) {
            EntryOutcome outcome = outcomes.get(i);
            if (outcome.status() != QueueStatus.BLOCKED_MATERIALS) {
                continue;
            }
            // 本轮首次遇到可进入合成规则的缺料项时，才读取一次 CPU 事实。
            if (cpuCooling == null) {
                cpuCooling = ctx.cpuCoolingDown();
            }
            String nodeId = outcome.nodeId();
            // 展示口径：求值阶段已经算好，UI 显示的就是它。
            List<ItemRequirement> displayGaps = gapsOf(outcome);
            // 下单口径：合成单只能吃掉 ME 网络里的材料，所以「该造多少」要由上下文
            // 单独回答（默认实现原样返回 displayGaps，见 QueueContext#craftGapsFor）。
            List<ItemRequirement> craftGaps = ctx.craftGapsFor(nodeId, displayGaps);
            if (craftGaps == null) {
                // 实现方用 null 表示「此刻判不出 ME 侧缺口」（离线 / 无权访问 / 网格销毁）。
                // 按「没有可行动的缺口」处理：这一项保持 BLOCKED_MATERIALS，继续看后面的项。
                craftGaps = List.of();
            }

            List<ItemRequirement> craftable = new ArrayList<>();
            List<ItemRequirement> notCraftable = new ArrayList<>();
            for (ItemRequirement gap : craftGaps) {
                // 退避中的缺口<b>不算任何一种结论</b>：它既不是「现在能造」（那会为它
                // 反复发起注定被拒的计算），也不是「造不出来」（那会误报缺配方）。
                // 跳过它继续扫后面的缺口 / 后面的项 —— 这正是「别误报无配方」的实现点。
                if (!ctx.craftRetryReady(nodeId, gap)) {
                    continue;
                }
                if (ctx.canCraft(gap)) {
                    craftable.add(gap);
                } else {
                    notCraftable.add(gap);
                }
            }

            if (!craftable.isEmpty()) {
                if (!cpuCooling) {
                    // 有出路：先为第一个可合成缺口下单。该项状态保持 BLOCKED_MATERIALS ——
                    // 材料还没到手，只是「正在造」。标成 CRAFTING 是错的（那属于 ActiveCraft）。
                    return new Plan(outcomes, toRemove,
                            new QueueAction.Craft(nodeId, craftable.get(0)));
                }
                // 有可合成的缺口，但没有空闲 CPU 能接它。用 WAITING_CPU 如实标出来，
                // 并把<b>展示口径</b>的缺口原样保留在 reason 里 —— 面板因此既能显示
                // 「在等 CPU」，又能继续显示玩家真正缺什么。
                // 不改成 BLOCKED_MATERIALS 以外的原因：缺口是真实存在的事实，没有消失。
                outcomes.set(i, new EntryOutcome(nodeId, QueueStatus.WAITING_CPU,
                        new QueueBlockReason.MissingMaterials(displayGaps)));
                continue;
            }

            if (!notCraftable.isEmpty()) {
                // 全部缺口都造不出来 → 改写该项为 BLOCKED_RECIPE。
                // 只改这一个 outcome，不动别的项、不动队列顺序。
                outcomes.set(i, new EntryOutcome(nodeId, QueueStatus.BLOCKED_RECIPE,
                        new QueueBlockReason.MissingRecipe(notCraftable.get(0).itemId())));
                // 继续找下一项：这一项已经没救了，但别的项可能还能下合成单。
                continue;
            }
            // 走到这里有两种情况，两者都只能等：
            //   · gaps 为空：状态说「材料不足」却拿不到任何缺口 —— 这是上下文实现
            //     与 canAffordNow 自相矛盾（见 QueueContext#missingFor 的注释）；
            //   · 缺口全在退避中：为它们再发一次计算只会重复同一次失败，且<b>绝不能</b>
            //     因此把它们读成「造不出来」（那是缺配方，玩家会去查一个不存在的样板问题）。
            // 不抛异常、也不改写状态。跳过这一项，让后面的项有机会；
            // 最终若什么都没产出就落到 Wait（安全，什么都不做）。
        }

        // ③-6 兜底：全在等（材料/前置/人工干预/空缺口的不一致）。
        // 注意这不是「队列已空」—— 队列可能满着，只是此刻谁也动不了。
        return new Plan(outcomes, toRemove, new QueueAction.Wait());
    }

    /**
     * 对单个队列项做「普通状态推导」：节点形态 → 所有者 → 永久阻塞 → 前置 → 实际联系度 → 缺端口 → 支付能力 → 缺口。
     *
     * <p><b>顺序不可调换</b>，理由分散在每一段的注释里。共同的原则是：
     * 越「便宜且越根本」的检查越靠前 —— 一个定义都不存在的节点，去算它的材料缺口是没有意义的
     * （算出来的结论看起来合理，实际毫无根据，还会被展示给玩家）。</p>
     *
     * @param entry 队列项
     * @param ctx   上下文
     * @return 该项的结论（非 {@code null}）
     */
    private static EntryOutcome evaluateOne(QueueEntry entry, QueueContext ctx) {
        String nodeId = entry.nodeId();

        // ---- 节点形态 ----
        //
        // 三种失败态（缺失/隔离/禁用）必须分开报告：它们看起来都是「节点用不了」，
        // 但修复动作完全不同（补定义 / 修依赖链 / 打开开关），而 MissingRecipe
        // （AE 里没样板）是第四件完全不同的事 —— 混用会让玩家去查错地方。
        NodeState state = ctx.nodeStateOf(nodeId);
        if (state == null) {
            // 同上，接口不允许返回 null；保守按 ABSENT 处理（结论是「节点不存在」，
            // 可自愈——修好定义/重新加载后下一轮就正常，且不会造成任何扣料）。
            state = NodeState.ABSENT;
        }
        switch (state) {
            case ABSENT:
                return new EntryOutcome(nodeId, QueueStatus.UNREACHABLE,
                        new QueueBlockReason.InvalidNode(nodeId));
            case QUARANTINED:
                // why 用空串：QueueContext 没有暴露隔离原因（那是加载器的信息，
                // 加一个只为了文案的方法会让这个「最小边界接口」膨胀）。
                // 空串在 UI 上自然退化成只显示「已被隔离」，不撒谎。也不要填「未知原因」。
                return new EntryOutcome(nodeId, QueueStatus.UNREACHABLE,
                        new QueueBlockReason.QuarantinedNode(nodeId, ""));
            case DISABLED:
                return new EntryOutcome(nodeId, QueueStatus.UNREACHABLE,
                        new QueueBlockReason.DisabledNode(nodeId));
            case VALID:
                break; // 继续往下
            default:
                // 未来新增形态：保守按「不可达」处理，而不是当 VALID 放行。
                // 放行的代价是「在不确定的情况下扣玩家的料」，那是不可接受的；
                // 而这个分支在 sealed 化之前只可能来自新增的枚举值。
                return new EntryOutcome(nodeId, QueueStatus.UNREACHABLE,
                        new QueueBlockReason.InvalidNode(nodeId));
        }

        // ---- 所有者变更 ----
        //
        // 放在材料之前：这是「能不能替这个人花料」的资格问题，比「有没有料」更根本。
        // 比较的是 entry.ownerAtEnqueue()，不是 addedBy —— 有权限的玩家 ≠ 所有者。
        // 详细例子见 QueueEntry 的类注释（那段是被评审纠正后写下的）。
        if (ctx.ownerChanged(entry)) {
            // QueueContext 只回答布尔、不暴露「当前所有者是谁」，所以 currentOwner 只能留 null。
            // queuedBy 填 addedBy：那一列确实是「谁提交的」，作为审计信息是准确的（不会误导）。
            // 绝不能把 addedBy 填进 currentOwner —— 它根本不是所有者（见 QueueBlockReason.OwnerChanged）。
            String queuedBy = entry.addedBy() == null ? null : entry.addedBy().toString();
            return new EntryOutcome(nodeId, QueueStatus.UNREACHABLE,
                    new QueueBlockReason.OwnerChanged(queuedBy, null));
        }

        // ---- not 排除条件（永久不可满足）----
        //
        // 必须在「前置」之前：not 的成立与前置满不满足无关，而它一旦成立就是永久的。
        // 若放在前置之后，一个「前置也没满足、not 也成立」的节点会被报成
        // WAITING_PREREQUISITE —— 玩家会去补前置，而补完了仍然买不了。
        if (ctx.permanentlyBlocked(nodeId)) {
            return new EntryOutcome(nodeId, QueueStatus.UNREACHABLE,
                    new QueueBlockReason.UnreachableNotCondition(nodeId));
        }

        // ---- 前置 ----
        //
        // 只看该节点自身的前置组，不含「前置自己是否被阻塞」—— 这是 OR 语义成立的全部原因，
        // 例子见类注释。绝不在这里递归判断可达性。
        String unmet = ctx.firstUnmetPrerequisite(nodeId);
        if (unmet != null) {
            return new EntryOutcome(nodeId, QueueStatus.WAITING_PREREQUISITE,
                    new QueueBlockReason.WaitingPrerequisite(unmet));
        }

        // ---- 实际联系度（时代三入口门槛，排在普通前置之后、支付/缺料/合成之前）----
        //
        // 只在 evaluator 明确返回 ActualContactTooLow 时成立（时代三入口且实际联系度
        // 未达到有限 >= 1.0）。状态与前置未满足同归 WAITING_PREREQUISITE（可自愈的等待，
        // 不下合成单也不执行），但原因独立成 ActualContactTooLow(nodeId)，避免 UI 把
        // 「等 100% 联系度」显示成「等某个可购买的升级节点」。
        if (ctx.actualContactTooLow(nodeId)) {
            return new EntryOutcome(nodeId, QueueStatus.WAITING_PREREQUISITE,
                    new QueueBlockReason.ActualContactTooLow(nodeId));
        }

        // ---- 物质转化端口（独立于升级前置，只在该节点本可购买时成立）----
        //
        // 缺端口不是「升级前置未满足」：matter_conversion_port 是方块不是节点（快照里没有定义、
        // 也买不到），把它当 nodeId 塞进 WaitingPrerequisite 会让 UI 显示一条无法执行的购买提示。
        // 所以它单独成一条 MissingMatterPort 原因，状态仍归 WAITING_PREREQUISITE
        // （两者语义都是「等一个外部条件恢复，别下合成单、别执行」）。
        //
        // 上下文只在「升级 evaluator 本身允许购买、且端口研究门槛单独阻挡」时返回 true；
        // EraLocked / NodeDisabled / GroupNotSatisfied 等已由上面的分支处理，不会被误报成缺端口。
        if (ctx.missingMatterPort(nodeId)) {
            return new EntryOutcome(nodeId, QueueStatus.WAITING_PREREQUISITE,
                    new QueueBlockReason.MissingMatterPort(nodeId));
        }

        // ---- 支付能力（先问够不够，再问缺多少）----
        //
        // 两次询问而不是一次：canAffordNow 是便宜的布尔判断，missingFor 要展开成本表、
        // 逐项模拟抽取。只有真的不够时才付第二个代价。
        if (ctx.canAffordNow(nodeId)) {
            return new EntryOutcome(nodeId, QueueStatus.READY, null);
        }

        List<ItemRequirement> gaps = ctx.missingFor(nodeId);
        if (gaps == null) {
            // 接口不允许返回 null（见 QueueContext#missingFor）。这里不抛异常：
            // 抛了会让整轮崩在 tick 里，而「材料不足但没有细节」是一个可以接受的降级
            // （该类项在 ③ 里因为 gaps 为空而跳过，最终落到 Wait —— 安全，什么都不做）。
            gaps = List.of();
        }
        FormationState structure = ctx.autoCraftStructureState();
        if (structure != FormationState.FORMED) {
            return new EntryOutcome(nodeId, QueueStatus.WAITING_STRUCTURE,
                    new QueueBlockReason.StructureNotFormed(gaps, structure));
        }
        return new EntryOutcome(nodeId, QueueStatus.BLOCKED_MATERIALS,
                new QueueBlockReason.MissingMaterials(gaps));
    }

    /**
     * 从 outcome 里取缺口清单。
     *
     * <p>只在 {@link QueueStatus#BLOCKED_MATERIALS} 上调用；若 reason 不是
     * {@link QueueBlockReason.MissingMaterials}（理论上不该发生），返回空列表而不是抛异常 ——
     * 一个不一致的 outcome 应该降级成「这项没法行动」，而不是让整轮崩掉。</p>
     *
     * <p><b>为什么不重新调用 {@code ctx.missingFor(nodeId)}</b>：那会多一次可能与求值阶段不同的读取
     * （两次读取之间库存可能变了），于是「判定时说要 16 个」与「下单时说 8 个」就会不一致。
     * 决策必须基于求值时的同一份数据。</p>
     */
    private static List<ItemRequirement> gapsOf(EntryOutcome outcome) {
        if (outcome.reason() instanceof QueueBlockReason.MissingMaterials missing) {
            return missing.gaps();
        }
        return List.of();
    }
}
