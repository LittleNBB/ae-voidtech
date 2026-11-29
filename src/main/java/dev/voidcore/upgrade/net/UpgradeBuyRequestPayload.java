package dev.voidcore.upgrade.net;

import java.util.List;

import dev.voidcore.upgrade.UpgradeNode;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 客户端 → 服务端的**购买请求**。
 *
 * <h2>为什么不用 {@code clickMenuButton(int)}</h2>
 * 那个通道只有<b>一个 int</b>，装不下「节点身份 + 快照版本」两样东西。而只靠槽位号有真实的
 * 并发漏洞（用户审查 §1）：
 *
 * <pre>
 * 客户端 generation 1:   槽位 2 → node_c
 * 服务端 /reload 后 gen 2: 槽位 2 → node_b      ← 排序变了
 * 客户端还没收到新快照就点了槽位 2
 *   → 服务端解析出 node_b 并「重新验证通过」→ 玩家买到了他不想要的东西
 * </pre>
 *
 * <p>「服务端重新验证」只能证明「这个节点现在是可买的」，<b>证明不了「玩家想买的就是它」</b>。
 * 所以本包同时携带三样东西：</p>
 * <ul>
 *   <li>{@link #nodeId()}：稳定的节点身份（{@code ResourceLocation}），不是位置；</li>
 *   <li>{@link #expectedGeneration()}：客户端看到的快照版本，用于识别过期界面；</li>
 *   <li>{@link #expectedLevel()}：客户端看到的该节点等级，用作<b>幂等闸门</b>（见下）。</li>
 * </ul>
 *
 * <h2>{@code expectedGeneration} 与 {@code expectedLevel} 是两个不同概念</h2>
 * <ul>
 *   <li><b>generation</b>=「升级<b>树</b>是第几版」。它变，说明节点集合/顺序/成本定义被
 *       {@code /reload} 换过。它挡的是「旧界面点的槽位在新快照里指向另一个节点」。</li>
 *   <li><b>expectedLevel</b>=「我<b>以为</b>这个节点现在是几级」。它挡的是
 *       「同一份数据下重复提交同一个请求」—— 双击、连点、网络重发、以及客户端和服务端
 *       对同一帧的两次点击。这不是版本问题，<b>generation 完全相等时它依然可能不匹配</b>。</li>
 * </ul>
 *
 * <p><b>为什么必须有这道闸门</b>：{@code tryUpgrade} 的正确定义是「验证通过就升一级并扣料」，
 * 它没有「请求唯一性」。两次内容完全相同的合法包会让玩家<b>连升两级、扣两份料</b>——
 * 对玩家是误扣，对服务端是「一次点击变成两次购买」。把「我以为当前是 N 级」带上线，
 * 服务端就能发现「这条请求是给 N 级世界发的，可它已经是 N+1 级了」并直接拒掉。</p>
 *
 * <p>它是<b>幂等性</b>闸门，不是安全闸门：伪造 {@code -1} 只能跳过这道闸门，
 * 拿不到任何越权能力 —— 真正的权威判定仍然在服务端（generation、节点存在性与
 * 是否可买、BE 重新验证与扣料）。</p>
 *
 * <h2>服务端的处理顺序（缺一不可）</h2>
 * <ol>
 *   <li>先比 generation：不等就是过期请求，直接拒（并让客户端刷新）；</li>
 *   <li>再按 {@code nodeId} 在<b>当前快照</b>里查找 —— 查不到说明节点被删/被隔离；</li>
 *   <li>最后交给 BE 用当下数据重新验证购买条件与计价。</li>
 * </ol>
 *
 * <p>顺序不能反：先查节点再比版本，会让「旧界面 + 恰好存在的节点」通过校验。
 * 幂等闸门要读「核心上这个节点现在的等级」，所以它排在「拿到核心之后、真正升级之前」。</p>
 */
public record UpgradeBuyRequestPayload(
        int expectedGeneration,
        ResourceLocation nodeId,
        int expectedLevel) implements CustomPacketPayload {

    /** Payload 类型：{@code voidcore:upgrade_buy_request}。 */
    public static final CustomPacketPayload.Type<UpgradeBuyRequestPayload> TYPE =
            new CustomPacketPayload.Type<>(
                    ResourceLocation.fromNamespaceAndPath(
                            dev.voidcore.VoidCore.MODID, "upgrade_buy_request"));

    /**
     * 协议版本。
     *
     * <p>与 {@code expectedGeneration} 是两个概念：后者是「数据第几版」，
     * 本值是「请求格式第几版」。</p>
     *
     * <p><b>为什么从 {@code "1"} 升到 {@code "2"}</b>：线格式加了第三个字段
     * {@code expectedLevel}。NeoForge 的 {@code NetworkComponentNegotiator} 只拒绝
     * <b>版本字符串不同</b>的连接，不看 codec 内容 —— 所以版本号是「两端 codec 布局是否一致」
     * 的唯一契约。1 代客户端配 2 代服务端时，服务端会按 3 个字段去解 2 字段的包，
     * 读到的是下一条消息的字节（垃圾值）。升版本号让这种连接在握手阶段就被明确拒绝，
     * 而不是变成「偶发的随机购买失败」。</p>
     */
    public static final String PROTOCOL_VERSION = "2";

    /**
     * {@code expectedLevel} 的「未指定」哨兵值。
     *
     * <p>用 {@code -1} 而不是 {@code 0}：{@code 0} 是合法的真实等级（没买过），
     * 拿它当哨兵会让「本来就是 0 级」的请求看起来像「没带等级」。
     * 负数在等级空间里不可能出现，所以能无歧义地区分。</p>
     *
     * <p><b>网络路径不允许出现这个值</b>（见二参构造的 javadoc 与
     * {@code UpgradeBuyRequestHandler#process} 第⓪步）：它只供服务端内部的
     * {@code clickMenuButton} 路径使用。</p>
     */
    public static final int LEVEL_UNSPECIFIED = -1;

    /** 编解码：{@code VarInt generation + ResourceLocation nodeId + VarInt expectedLevel}。 */
    public static final StreamCodec<RegistryFriendlyByteBuf, UpgradeBuyRequestPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT, UpgradeBuyRequestPayload::expectedGeneration,
                    ResourceLocation.STREAM_CODEC, UpgradeBuyRequestPayload::nodeId,
                    ByteBufCodecs.VAR_INT, UpgradeBuyRequestPayload::expectedLevel,
                    UpgradeBuyRequestPayload::new);

    public UpgradeBuyRequestPayload {
        if (nodeId == null) {
            throw new IllegalArgumentException("nodeId 不能为空");
        }
    }

    /**
     * 二参便利构造：{@code expectedLevel = }{@link #LEVEL_UNSPECIFIED}（未指定）。
     *
     * <p><b>⚠ 它只供服务端内部路径使用，网络路径一律被 handler 拒绝</b>。
     *
     * <p>早期的语义是「本条请求自愿放弃幂等保护」，保留它是为了让 {@code PowerCoreScreen}
     * 的旧购买入口继续能编译。那条理由现在不成立了 —— 一个合法的「放弃幂等」选项
     * 在<b>网络边界</b>上等价于一条绕过闸门的免费通道：双击被拦下时，客户端只要把
     * expectedLevel 填成 {@code -1} 就能让第二次购买通过。闸门要求「每条请求都必须声明
     * 自己基于哪个等级」，所以 {@code UpgradeBuyRequestHandler#process} 在第一步
     * （generation 检查之前）就把不带等级的包拒成 {@code Result.INVALID}。</p>
     *
     * <p>它仍有<b>一个</b>正当用途：服务端内部调用
     * {@code PowerCoreBlockEntity#tryUpgrade(id, player)} 时，走的就是这个重载 ——
     * 那条路径（{@code PowerCoreMenu#clickMenuButton}）里没有「客户端看到的等级」这个概念，
     * 按钮 id 只是槽位号，所以只能声明「未指定」。它不经网络，伪造无从谈起。</p>
     *
     * <p>新代码（客户端发包）一律用三参构造并传真实等级：
     * {@code UpgradeTreeScreen#tryBuy} 与 {@code PowerCoreScreen#onUpgradeClick} 都是。
     * 这两处的等级都取自菜单同步值（{@code DATA_LEVEL_0 + slot}），不是本地猜测。</p>
     */
    public UpgradeBuyRequestPayload(int expectedGeneration, ResourceLocation nodeId) {
        this(expectedGeneration, nodeId, LEVEL_UNSPECIFIED);
    }

    /** 本条请求是否带了幂等闸门（{@code false} = 服务端跳过等级比对）。 */
    public boolean hasExpectedLevel() {
        return expectedLevel >= 0;
    }

    @Override
    public CustomPacketPayload.Type<UpgradeBuyRequestPayload> type() {
        return TYPE;
    }

    /**
     * 供调试/日志：{@code voidcore:bandwidth@gen3/lv0} 形式。
     *
     * <p>把 level 也写进日志，是因为「购买被拒」有两类完全不同的原因，只看
     * {@code nodeId + generation} 无法区分：版本过期（{@link Result#STALE_GENERATION}）
     * 与重复提交（{@link Result#STALE_LEVEL}）。带上 lv 后，日志里一眼能看出
     * 「客户端以为 2 级、服务端已是 3 级」这种连点特征。</p>
     *
     * <p>未指定等级时打 {@code lv?} 而不是 {@code lv-1}：日志里出现负数容易被误读成
     * 「等级涨成负的了」。</p>
     */
    public String describe() {
        return nodeId + "@gen" + expectedGeneration
                + (hasExpectedLevel() ? "/lv" + expectedLevel : "/lv?");
    }

    // -----------------------------------------------------------------------
    // 服务端处理结果
    // -----------------------------------------------------------------------

    /**
     * 处理结果。
     *
     * <p>把「失败原因」做成枚举而不是 boolean，是为了让服务端能给出<b>可诊断</b>的拒绝理由
     * （用户审查：超限/过期时不能静默）。客户端也可据此决定是否提示「请稍候，数据正在更新」。</p>
     */
    public enum Result {
        /** 已成功升级。 */
        OK,
        /** generation 不匹配：界面已过期，需要重新同步。 */
        STALE_GENERATION,
        /**
         * 幂等闸门拦住：客户端以为的等级与核心当前等级不符（重复/连点/重发包）。
         *
         * <p>与 {@link #STALE_GENERATION} 分开而不是共用 EXISTING 枚举值：两者的
         * 诊断含义完全不同 —— 前者是「树换了一版（/reload）」，后者是「同一版数据里
         * 重复提交」。合并会让日志失去区分能力，而这正是排查「明明点了一次却扣两次料」时的
         * 唯一线索。</p>
         *
         * <p><b>现在不再由本 handler 产出</b>：幂等判定已下沉到 {@code UpgradePurchaseGate}
         * （由核心在扣料前调用一次），本包总是返回 {@link #NOT_PURCHASABLE}。
         * 保留这个枚举值是因为它是「日志诊断词汇」的一部分 —— 闸门的拒绝原因会以
         * {@code Reject.STALE_LEVEL} 出现在核心的日志里，两个名字必须能对上，
         * 否则读日志的人会以为这是两件不同的事。</p>
         */
        STALE_LEVEL,
        /** 当前快照里没有这个节点（被删 / 被隔离 / id 拼错）。 */
        NODE_NOT_FOUND,
        /** 节点存在但不可购买（数据包标了 enabled=false，或前置/资源不满足）。 */
        NOT_PURCHASABLE,
        /** 请求本身不合法（null 玩家、BE 已移除等）。 */
        INVALID
    }

    /** 一组合法的节点 id 示例，仅用于文档；实际不参与运行。 */
    static List<String> exampleIds() {
        return List.of("voidcore:bandwidth", "voidcore:contact");
    }

    /** 便于测试构造（避免测试里直接摸 MC 类型）。 */
    static UpgradeNode unusedAnchor() {
        throw new UnsupportedOperationException("仅用于占用泛型，不应调用");
    }
}
