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
 * 所以本包同时携带两样东西：</p>
 * <ul>
 *   <li>{@link #nodeId()}：稳定的节点身份（{@code ResourceLocation}），不是位置；</li>
 *   <li>{@link #expectedGeneration()}：客户端看到的快照版本，用于识别过期界面。</li>
 * </ul>
 *
 * <h2>服务端的处理顺序（缺一不可）</h2>
 * <ol>
 *   <li>先比 generation：不等就是过期请求，直接拒（并让客户端刷新）；</li>
 *   <li>再按 {@code nodeId} 在<b>当前快照</b>里查找 —— 查不到说明节点被删/被隔离；</li>
 *   <li>最后交给 BE 用当下数据重新验证购买条件与计价。</li>
 * </ol>
 *
 * <p>顺序不能反：先查节点再比版本，会让「旧界面 + 恰好存在的节点」通过校验。</p>
 */
public record UpgradeBuyRequestPayload(
        int expectedGeneration,
        ResourceLocation nodeId) implements CustomPacketPayload {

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
     */
    public static final String PROTOCOL_VERSION = "1";

    /** 编解码：{@code VarInt generation + ResourceLocation nodeId}。 */
    public static final StreamCodec<RegistryFriendlyByteBuf, UpgradeBuyRequestPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT, UpgradeBuyRequestPayload::expectedGeneration,
                    ResourceLocation.STREAM_CODEC, UpgradeBuyRequestPayload::nodeId,
                    UpgradeBuyRequestPayload::new);

    public UpgradeBuyRequestPayload {
        if (nodeId == null) {
            throw new IllegalArgumentException("nodeId 不能为空");
        }
    }

    @Override
    public CustomPacketPayload.Type<UpgradeBuyRequestPayload> type() {
        return TYPE;
    }

    /** 供调试/日志：{@code voidcore:bandwidth@gen3} 形式。 */
    public String describe() {
        return nodeId + "@gen" + expectedGeneration;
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
