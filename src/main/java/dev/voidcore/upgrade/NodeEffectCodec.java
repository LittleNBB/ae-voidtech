package dev.voidcore.upgrade;

import java.util.Optional;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import dev.voidcore.modifier.NodeEffect;

/**
 * {@link NodeEffect} 的 JSON Codec。
 *
 * <h2>为什么 Codec 单独放在这里，而不是挂在 {@code NodeEffect} 上</h2>
 * <p>{@code Codec} 来自 DataFixerUpper（{@code com.mojang.serialization}），
 * 而 <b>{@code test} 源集没有 DFU</b>（{@code build.gradle} 的硬约束：
 * test 只有 JUnit）。把 Codec 放进 {@code NodeEffect} 会让整个 modifier 包
 * 在纯 JUnit 下 {@code NoClassDefFoundError: com/mojang/datafixers/kinds/App} ——
 * 这不是理论风险，是实测撞到的。</p>
 *
 * <p>所以按能力切分：</p>
 * <ul>
 *   <li>{@code dev.voidcore.modifier} 包 = <b>纯逻辑</b>（合并规则、因子表、校验），
 *       零 MC / 零 DFU，可在纯 JUnit 下跑；</li>
 *   <li>本类 = <b>序列化适配</b>，只被加载层（{@code UpgradeNodeCodec}）引用，
 *       永远不会出现在 test 源集的依赖链上。</li>
 * </ul>
 *
 * <p><b>网络线格式不在这里</b>：那是 {@code NodeEffect.writeList/readList}，
 * 只用 Netty 的 {@code FriendlyByteBuf}，不碰 DFU。</p>
 */
public final class NodeEffectCodec {

    private NodeEffectCodec() {
    }

    /**
     * {@code { "factor": "...", "op": "...", "value": 1.0 }}。
     *
     * <p>{@code op} 是 optional：省略时按该因子的默认规则（数据包的常规写法）。
     * 写了一个无法识别的 op <b>不会</b>在这里失败 —— 它被原样保留成字符串，
     * 由 {@link NodeEffect#validate()} 给出可定位的诊断（「你写的是 x，允许的是 y」）。
     * 若在 Codec 层就失败，作者只能看到「解析失败」，不知道错在哪。</p>
     *
     * <p>只用 {@code Codec}（不需要 {@code RegistryOps}）：三个字段都是纯标量，
     * 裸 {@code JsonOps} 下也能工作 —— 加载期
     * （{@code AddReloadListenerEvent}）没有 {@code RegistryAccess}，这是硬约束。</p>
     */
    public static final Codec<NodeEffect> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING
                    .fieldOf("factor").forGetter(NodeEffect::factorId),
            Codec.STRING
                    .optionalFieldOf("op").forGetter(e -> Optional.ofNullable(e.op())),
            Codec.DOUBLE
                    .fieldOf("value").forGetter(NodeEffect::value)
    ).apply(instance, (factor, op, value) ->
            new NodeEffect(factor, op.orElse(null), value)));

    /** 列表 Codec（节点 JSON 里的 {@code effects} 字段用）。 */
    public static final Codec<java.util.List<NodeEffect>> LIST_CODEC =
            CODEC.listOf();
}
