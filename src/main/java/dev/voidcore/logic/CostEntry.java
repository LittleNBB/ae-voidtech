package dev.voidcore.logic;

import java.util.List;
import java.util.Optional;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.handler.codec.DecoderException;
import org.jetbrains.annotations.Nullable;

import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * 一条成本项：**具体物品** 或 **物品标签** + 数量。
 *
 * <h2>为什么不用 {@link ItemStack} 直接做数据格式</h2>
 * <ol>
 *   <li><b>{@code ItemStack.CODEC} 的 count 上限是 99</b>（硬编码
 *       {@code ExtraCodecs.intRange(1, 99)}，见 {@code ItemStack.java:107}），
 *       而成本需要支持更大的数量。</li>
 *   <li>它带 {@code components} 字段，而本项目的两条支付通道
 *       （ME 按 {@code AEKey}、背包按 {@code stack.is()}）**都不认组件**，
 *       带了会让两者匹配语义分裂。</li>
 *   <li>它无法表达「标签」。</li>
 * </ol>
 *
 * <h2>为什么只存 {@link ResourceLocation} 纯值</h2>
 * 加载器用的是裸 {@code JsonOps}（{@code UpgradeNodeLoader:92}），
 * **拿不到 {@code RegistryAccess}**。所以解析阶段不能查注册表，
 * 只能存 id；真正的 {@link Item} 与 {@code TagKey} 在**支付时**再解析
 * （那时一定在服务端运行时，注册表可用）。
 *
 * <h2>JSON 形状</h2>
 * <pre>{@code
 * { "item": "minecraft:flint", "count": 8 }
 * { "tag":  "c:ingots/copper", "count": 16 }
 * }</pre>
 *
 * 用两个字段名区分而不是靠 {@code #} 前缀：成本是给整合包作者看的，
 * 显式比紧凑重要。
 */
public record CostEntry(
        @Nullable ResourceLocation item,
        @Nullable ResourceLocation tag,
        int count) {

    /** 数量上限：约一个背包的量级，超过应改用更高级材料。 */
    public static final int MAX_COUNT = 2304;

    public CostEntry {
        // 四条校验规则中的三条（互斥 / 非空 / 正数）在这里当场保证，
        // 第四条（标签存在性）只能等到运行时解析。
        if ((item == null) == (tag == null)) {
            throw new IllegalArgumentException(
                    "成本项必须【恰好】是 item 或 tag 之一：item=" + item + ", tag=" + tag);
        }
        if (count <= 0) {
            throw new IllegalArgumentException("成本项数量必须 > 0，实际 " + count);
        }
        if (count > MAX_COUNT) {
            throw new IllegalArgumentException(
                    "成本项数量 " + count + " 超过上限 " + MAX_COUNT
                    + "（需要更多时请改用更高级的材料）");
        }
    }

    /** 具体物品形式。 */
    public static CostEntry ofItem(ResourceLocation item, int count) {
        return new CostEntry(item, null, count);
    }

    /** 标签形式。 */
    public static CostEntry ofTag(ResourceLocation tag, int count) {
        return new CostEntry(null, tag, count);
    }

    public boolean isTag() {
        return tag != null;
    }

    /**
     * 解析成标签键。
     *
     * <p>只在运行期调用（{@code Item} 注册表可用时）。
     * 加载期调用会拿到一个「键已构造但内容可能为空」的对象。</p>
     */
    public TagKey<Item> tagKey() {
        return tag == null ? null : TagKey.create(Registries.ITEM, tag);
    }

    /**
     * 展开成实际物品列表。
     *
     * <p><b>标签展开后可能为空</b>（标签未定义或没有任何物品加进去）。
     * 调用方必须处理这种情况 —— 空展开意味着这个成本项<b>无法支付</b>，
     * 不能当成「免费」。</p>
     *
     * @param lookup 标签查询器（运行期提供）
     * @return 每个物品一条 {@link ItemStack}，数量均为本项的 {@link #count()}
     */
    public List<ItemStack> expand(java.util.function.Function<TagKey<Item>, List<Item>> lookup) {
        if (!isTag()) {
            Item concrete = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(item);
            if (concrete == null || concrete == net.minecraft.world.item.Items.AIR) {
                throw new IllegalStateException("成本项引用了不存在的物品：" + item);
            }
            return List.of(new ItemStack(concrete, count));
        }
        List<Item> members = lookup.apply(tagKey());
        if (members == null || members.isEmpty()) {
            // 空标签无法支付。返回空列表，由调用方判定为「不可支付」而不是「免费」。
            return List.of();
        }
        return members.stream()
                .map(i -> new ItemStack(i, count))
                .toList();
    }

    /** 供日志/提示：{@code 8x minecraft:flint} 或 {@code 16x #c:ingots/copper}。 */
    public String describe() {
        return count + "x " + (isTag() ? "#" + tag : String.valueOf(item));
    }

    // -----------------------------------------------------------------------
    // Codec
    // -----------------------------------------------------------------------

    /**
     * 解析中间态：只负责从 JSON 里**捞字段**，不做任何合法性判断。
     *
     * <p>为什么要这个中间类型：{@code RecordCodecBuilder.apply} 里的 lambda
     * 抛出的 {@link IllegalArgumentException} 会**原样穿过 Codec 框架**
     * （{@code DataResult} 只捕 {@code Codec} 自己产生的错误，不捕匿名函数里的异常），
     * 于是坏 JSON 会以异常形式炸掉整个 reload，而不是变成一条可诊断的解析错误。
     * 所以先落成纯数据，再用 {@link Codec#flatXmap} 在「返回 {@link DataResult}」
     * 的阶段做校验 —— 那样错误会带上字段路径与消息。</p>
     */
    private record RawCost(
            Optional<ResourceLocation> item,
            Optional<ResourceLocation> tag,
            int count) {

        /**
         * 唯一的合法性入口：把「恰好给一个」与「数量范围」翻译成
         * {@link DataResult} 的成功/失败，**绝不抛异常**。
         */
        DataResult<CostEntry> toEntry() {
            if (item.isPresent() && tag.isPresent()) {
                return DataResult.error(() -> "成本项不能同时给 item 与 tag："
                        + item.get() + " / " + tag.get());
            }
            if (item.isEmpty() && tag.isEmpty()) {
                return DataResult.error(() -> "成本项必须给 item 或 tag 之一");
            }
            if (count <= 0) {
                return DataResult.error(() -> "成本项数量必须 > 0，实际 " + count);
            }
            if (count > MAX_COUNT) {
                return DataResult.error(() -> "成本项数量 " + count + " 超过上限 " + MAX_COUNT
                        + "（需要更多时请改用更高级的材料）");
            }
            return DataResult.success(item.isPresent()
                    ? CostEntry.ofItem(item.get(), count)
                    : CostEntry.ofTag(tag.get(), count));
        }
    }

    /** 只做字段形状解析，不做语义校验（`count` 的上下界留给 {@link #CODEC} 的 flatXmap）。 */
    private static final Codec<RawCost> RAW_CODEC = RecordCodecBuilder.<RawCost>create(inst -> inst.group(
            ResourceLocation.CODEC.optionalFieldOf("item").forGetter(RawCost::item),
            ResourceLocation.CODEC.optionalFieldOf("tag").forGetter(RawCost::tag),
            Codec.INT.fieldOf("count").forGetter(RawCost::count)
    ).apply(inst, RawCost::new));

    /**
     * JSON Codec。
     *
     * <p>形状：{@code {"item": "minecraft:flint", "count": 8}} 或
     * {@code {"tag": "c:ingots/copper", "count": 16}}。
     * <b>必须恰好给一个</b>，两个都给 / 都不给 / {@code count} 越界都返回
     * {@link DataResult#error}，不会让异常逃出解析流程。</p>
     *
     * <p><b>只解析 {@link ResourceLocation}，不查注册表</b>：加载期用的是裸
     * {@code JsonOps}（{@code UpgradeNodeLoader:92}），拿不到 {@code RegistryAccess}。
     * 物品是否存在、标签内容是什么，都推迟到支付时。</p>
     */
    public static final Codec<CostEntry> CODEC = RAW_CODEC.flatXmap(
            RawCost::toEntry,
            entry -> DataResult.success(new RawCost(
                    Optional.ofNullable(entry.item()),
                    Optional.ofNullable(entry.tag()),
                    entry.count())));

    /**
     * {@link #CODEC} 的别名。
     *
     * <p>保留这个名字是因为最初的骨架把它当作「带诊断的版本」单独存在。
     * 现在 {@code CODEC} 本身已经是「错误即 {@code DataResult}」的，
     * 两者语义完全重合，故直接复用同一个实例，避免两份校验逻辑漂移。</p>
     */
    public static final Codec<CostEntry> VALIDATED_CODEC = CODEC;

    /**
     * 网络同步用 StreamCodec。
     *
     * <p>按 {@code item?} / {@code tag?} / {@code count} 三部分手写：
     * 两个 {@code boolean} 标记字段是否存在（互斥由构造器在解码时兜底），
     * 数量用 {@code writeVarInt}（同 {@code CountedIngredient} 的做法，省带宽）。</p>
     *
     * <p>解码侧把构造器的 {@link IllegalArgumentException} 翻成
     * {@link DecoderException} —— 网络包内容损坏时断开连接，
     * 而不是让异常以不受控的形式穿过 netty 管线。</p>
     */
    /**
     * 裸 {@link ByteBuf} 编解码（M2-043）。
     *
     * <p><b>为什么需要两份</b>：项目里有两处手写线格式 ——
     * {@code UpgradeNodeCodec.STREAM_CODEC} 用 {@code RegistryFriendlyByteBuf}，
     * {@code UpgradeTreeSyncPayload.NODE_CODEC} 用裸 {@code ByteBuf}。
     * 两者字段顺序必须一致，否则两端字节错位、整包解析失败。</p>
     *
     * <p>把「写/读一个成本项」的字节布局统一到本方法，两处只调它，
     * 就不会出现「只改了一处」的事故。</p>
     *
     * <p><b>字节布局</b>：
     * {@code [hasItem:bool][item:rl?][hasTag:bool][tag:rl?][count:varint]}</p>
     */
    public static void writeTo(net.minecraft.network.FriendlyByteBuf buf, CostEntry entry) {
        buf.writeBoolean(entry.item() != null);
        if (entry.item() != null) {
            writeResourceLocation(buf, entry.item());
        }
        buf.writeBoolean(entry.tag() != null);
        if (entry.tag() != null) {
            writeResourceLocation(buf, entry.tag());
        }
        buf.writeVarInt(entry.count());
    }

    private static void writeResourceLocation(net.minecraft.network.FriendlyByteBuf buf,
            ResourceLocation id) {
        buf.writeUtf(id.toString());
    }

    private static ResourceLocation readResourceLocation(net.minecraft.network.FriendlyByteBuf buf) {
        return ResourceLocation.parse(buf.readUtf());
    }
    /** 与 {@link #writeTo} 严格配对的读取。 */
    public static CostEntry readFrom(net.minecraft.network.FriendlyByteBuf buf) {
        ResourceLocation itemId = buf.readBoolean() ? readResourceLocation(buf) : null;
        ResourceLocation tagId = buf.readBoolean() ? readResourceLocation(buf) : null;
        int count = buf.readVarInt();
        try {
            return new CostEntry(itemId, tagId, count);
        } catch (IllegalArgumentException e) {
            throw new DecoderException("voidcore: 非法的成本项: " + e.getMessage(), e);
        }
    }

    /** 成本项列表的字节编解码（先写长度）。 */
    public static void writeList(net.minecraft.network.FriendlyByteBuf buf, java.util.List<CostEntry> list) {
        buf.writeVarInt(list.size());
        for (CostEntry e : list) {
            writeTo(buf, e);
        }
    }

    public static java.util.List<CostEntry> readList(net.minecraft.network.FriendlyByteBuf buf) {
        int n = buf.readVarInt();
        java.util.List<CostEntry> out = new java.util.ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            out.add(readFrom(buf));
        }
        return java.util.List.copyOf(out);
    }

    /** 带注册表上下文的 StreamCodec（网络同步用）。 */
    public static final StreamCodec<RegistryFriendlyByteBuf, CostEntry> STREAM_CODEC =
            new StreamCodec<RegistryFriendlyByteBuf, CostEntry>() {

                @Override
                public CostEntry decode(RegistryFriendlyByteBuf buf) {
                    ResourceLocation itemId = buf.readBoolean()
                            ? ResourceLocation.STREAM_CODEC.decode(buf) : null;
                    ResourceLocation tagId = buf.readBoolean()
                            ? ResourceLocation.STREAM_CODEC.decode(buf) : null;
                    int count = buf.readVarInt();
                    try {
                        return new CostEntry(itemId, tagId, count);
                    } catch (IllegalArgumentException e) {
                        throw new DecoderException("voidcore: 非法的成本项: " + e.getMessage(), e);
                    }
                }

                @Override
                public void encode(RegistryFriendlyByteBuf buf, CostEntry entry) {
                    buf.writeBoolean(entry.item() != null);
                    if (entry.item() != null) {
                        ResourceLocation.STREAM_CODEC.encode(buf, entry.item());
                    }
                    buf.writeBoolean(entry.tag() != null);
                    if (entry.tag() != null) {
                        ResourceLocation.STREAM_CODEC.encode(buf, entry.tag());
                    }
                    buf.writeVarInt(entry.count());
                }
            };
}
