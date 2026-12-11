package dev.voidcore.armor;

import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import net.minecraft.network.VarInt;
import net.minecraft.network.codec.StreamCodec;

/**
 * 已装在虚空装甲上的模块（<b>不可变</b>快照，数据组件载体）。
 *
 * <h2>2026-12 起：从「字符串列表」改成「按名计数映射」</h2>
 *
 * <p>形状照 {@code VoidWandPlugins}（{@code Map<Enum, Integer>} + 枚举 {@code maxCount}
 * + 紧凑构造器夹取）。原因是侵蚀模块要能堆叠：1/2/3/4 个 → 有效半径 16/20/24/28 格，
 * 第 5 个装不进去。旧的「每种最多 1 个」的集合表达不下这个语义。</p>
 *
 * <p>三条不变的设计纪律：</p>
 * <ul>
 *   <li><b>不可变</b>：所有修改方法返回<b>新实例</b>（{@link #with} / {@link #without}）。
 *       这样 {@code ItemStack#set} 赋的是新对象，不存在「改了组件但物品签名没变、
 *       客户端不刷新」的坑。</li>
 *   <li><b>有序</b>：内部用 {@link EnumMap}，迭代顺序按枚举序号固定，编码结果可复现，
 *       {@code equals} 天然可靠。</li>
 *   <li><b>空集不落盘</b>：{@link #EMPTY} 存在，但调用方在剥到空集时应当
 *       {@code ItemStack#remove} 掉整个组件（见 {@code VoidArmorItem#writeModules}）。</li>
 * </ul>
 *
 * <h2>★ 旧存档兼容（改动会静默丢模块，必须看）</h2>
 *
 * <p>旧持久化形态是 <b>{@code ListTag}（字符串数组，每种一次）</b>，
 * 新形态是 <b>{@code CompoundTag}（名→数量）</b>。两者在同一个 {@code DynamicOps}
 * （NBT）树里可以靠「解码失败即回退」区分，所以 {@link #CODEC} 用
 * {@code withAlternative} 串起来：</p>
 *
 * <ul>
 *   <li><b>编码永远走 {@link #COUNT_CODEC}</b> —— {@code withAlternative} 的编码侧只用主 codec，
 *       所以新存档一律是新格式；</li>
 *   <li><b>解码先试新格式，失败回退旧格式</b>，旧的 {@code ListTag} 每项自动读成计数 1。</li>
 * </ul>
 *
 * <p>⚠ <b>UNVERIFIED</b>：{@code Codec#withAlternative} 的「解码失败回退」精确边界
 * （例如「部分字段成功」算不算失败）未在 1.21.1 运行期验证。
 * 本项目的缓解措施是把纯数据变换抽成 {@link #fromList} / {@link #toFlatList}
 * 两个<b>不碰 Codec</b> 的方法，让纯 JDK 单测覆盖那部分；
 * Codec 层的回退行为移交<b>实机存档验证</b>（用改造前的 jar 造带模块头盔 → 换新 jar 读 →
 * 确认模块还在且计数 = 1）。若实机发现旧档模块丢失，正确的兜底是
 * 在 {@code VoidArmorItem.readModules} 里显式再试一次旧格式，而不是改回单 codec。</p>
 *
 * <h2>线格式不兼容变更</h2>
 *
 * <p>{@link #STREAM_CODEC} 从「{@code VarInt 数量 + 每项 VarInt ordinal}」改成
 * 「{@code VarInt 种类数 + 每项 (VarInt ordinal, VarInt 计数)}」。
 * {@code VOID_ARMOR_MODULES} 组件的 {@code networkSynchronized} 用的就是它，
 * 旧客户端会按旧格式解析新数据 → 模块错位。所以
 * {@code VoidPortalActionPayload.PROTOCOL_VERSION} 从 {@code "1"} 升到 {@code "2"}，
 * 让版本不一致的连接在握手期被 NeoForge 断开。</p>
 */
public record VoidArmorModules(Map<VoidArmorModule, Integer> counts) {

    /** 空模块集（不可变、可共享）。 */
    public static final VoidArmorModules EMPTY = new VoidArmorModules(Map.of());

    /**
     * 新格式：名 → 数量（{@code CompoundTag}）。
     *
     * <p>用<b>名字</b>而不是序号落盘：以后在枚举中间插入常量时，按序号存的旧存档会整体错位，
     * 而名字不会（序号只用于网络层，两端版本一致）。</p>
     */
    public static final Codec<VoidArmorModules> COUNT_CODEC =
            Codec.unboundedMap(VoidArmorModule.CODEC, Codec.INT)
                    .xmap(VoidArmorModules::new, VoidArmorModules::counts);

    /**
     * 旧格式（<b>只读不写</b>）：字符串列表，每项视为计数 1。
     *
     * <p>编码侧仍然给了 {@link #toFlatList}（拆成计数个重复项），但它永远不会被使用 ——
     * {@code withAlternative} 的编码只走主 codec。给它是为了让这个 codec 自洽、
     * 也为了让单测可以验证「旧格式能往返成计数 1」。重复项多于 {@code maxCount} 时
     * 由紧凑构造器夹取，不会溢出。</p>
     */
    public static final Codec<VoidArmorModules> LEGACY_LIST_CODEC =
            VoidArmorModule.CODEC.listOf()
                    .xmap(VoidArmorModules::fromList, VoidArmorModules::toFlatList);

    /**
     * 持久化编码：先试新格式，失败回退旧格式。
     *
     * <p>编码永远走 {@link #COUNT_CODEC}（{@code withAlternative} 的编码侧只用主 codec），
     * 所以新存档一律是新格式，旧格式只用于读。</p>
     *
     * <p><b>它是静态方法</b>（{@code Codec.withAlternative(primary, alternative)}），
     * 不是实例方法 —— 这一点容易写错，已按 1.21.1 的 {@code Codec} 编译签名核实。</p>
     */
    public static final Codec<VoidArmorModules> CODEC =
            Codec.withAlternative(COUNT_CODEC, LEGACY_LIST_CODEC);

    /**
     * 网络编码：{@code VarInt 种类数 + 每项 (VarInt ordinal, VarInt 计数)}。
     *
     * <p>与 {@code VoidWandPlugins.STREAM_CODEC} 同构。解码时 {@code count} 超出
     * 枚举长度就抛 {@code DecoderException} 直接失败 —— 宁可报错也不要静默错位：
     * 「读够再丢弃」的写法在一个被写坏的数量面前会把剩下的包体全当序号吞掉，
     * 最终表现为一堆无关字段错位，比报错难排查得多。</p>
     */
    public static final StreamCodec<ByteBuf, VoidArmorModules> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public VoidArmorModules decode(ByteBuf buf) {
                    int size = VarInt.read(buf);
                    int max = VoidArmorModule.values().length;
                    if (size < 0 || size > max) {
                        throw new DecoderException("void_armor_modules: illegal entry count " + size
                                + " (max " + max + ")");
                    }
                    if (size == 0) {
                        return EMPTY;
                    }
                    EnumMap<VoidArmorModule, Integer> read = new EnumMap<>(VoidArmorModule.class);
                    for (int i = 0; i < size; i++) {
                        VoidArmorModule module = VoidArmorModule.byOrdinal(VarInt.read(buf));
                        int count = VarInt.read(buf);
                        read.put(module, count);
                    }
                    return new VoidArmorModules(read);
                }

                @Override
                public void encode(ByteBuf buf, VoidArmorModules value) {
                    Map<VoidArmorModule, Integer> counts = value == null ? Map.of() : value.counts();
                    VarInt.write(buf, counts.size());
                    for (Map.Entry<VoidArmorModule, Integer> entry : counts.entrySet()) {
                        VarInt.write(buf, entry.getKey().ordinal());
                        VarInt.write(buf, entry.getValue());
                    }
                }
            };

    /**
     * 规范化构造：丢 {@code null} 键、把数量夹到 {@code [0, maxCount]}、丢掉 0。
     *
     * <p>与 {@code VoidWandPlugins} 的紧凑构造器逐条同构。内部先过滤再夹取，
     * 保证后续每一个 {@code count/with/without} 都不必各自防一遍。
     * <b>夹取而不是抛错</b>：旧存档里侵蚀模块最多 1 个，读到 1 是正常的；
     * 而一个被改坏的数据读到 99 应当落成 4，不该让整件装备失效。</p>
     */
    public VoidArmorModules {
        EnumMap<VoidArmorModule, Integer> normalized = new EnumMap<>(VoidArmorModule.class);
        if (counts != null) {
            for (Map.Entry<VoidArmorModule, Integer> entry : counts.entrySet()) {
                VoidArmorModule module = entry.getKey();
                Integer amount = entry.getValue();
                if (module == null || amount == null) {
                    continue;
                }
                int clamped = Math.clamp(amount, 0, module.maxCount());
                if (clamped > 0) {
                    normalized.put(module, clamped);
                }
            }
        }
        counts = Collections.unmodifiableMap(normalized);
    }

    // =====================================================================
    // 纯数据变换（不碰 Codec，因此可以被纯 JDK 单测覆盖）
    // =====================================================================

    /**
     * 旧格式 → 计数映射：把重复出现的模块折成计数。
     *
     * <p><b>这是旧存档兼容的核心，故意不碰 Codec</b> —— 项目 test 源集零 MC 依赖
     * （见 {@code build.gradle} 的长注释），所以只能测这条路。
     * 例：{@code [EROSION, EROSION, PORTAL]} → {@code {EROSION=2, PORTAL=1}}。</p>
     */
    public static VoidArmorModules fromList(List<VoidArmorModule> modules) {
        if (modules == null || modules.isEmpty()) {
            return EMPTY;
        }
        EnumMap<VoidArmorModule, Integer> counts = new EnumMap<>(VoidArmorModule.class);
        for (VoidArmorModule module : modules) {
            if (module != null) {
                counts.merge(module, 1, Integer::sum);
            }
        }
        return new VoidArmorModules(counts);
    }

    /**
     * 计数映射 → 旧格式的平铺列表（每颗一项）。
     *
     * <p>只用于让 {@link #LEGACY_LIST_CODEC} 自洽与可测；<b>真实编码永远走新格式</b>，
     * 所以这个方法在实际存档路径上不会被调用。</p>
     */
    public List<VoidArmorModule> toFlatList() {
        List<VoidArmorModule> flat = new ArrayList<>();
        for (Map.Entry<VoidArmorModule, Integer> entry : this.counts.entrySet()) {
            for (int i = 0; i < entry.getValue(); i++) {
                flat.add(entry.getKey());
            }
        }
        return List.copyOf(flat);
    }

    // =====================================================================
    // 读数与不可变更新
    // =====================================================================

    /** 这种模块装了几颗；0 表示没装。 */
    public int count(VoidArmorModule module) {
        return module == null ? 0 : this.counts.getOrDefault(module, 0);
    }

    /** 是否装有该模块（{@code count > 0}）。 */
    public boolean contains(VoidArmorModule module) {
        return count(module) > 0;
    }

    public boolean isEmpty() {
        return this.counts.isEmpty();
    }

    /** <b>种类数</b>（不是总颗数）。 */
    public int size() {
        return this.counts.size();
    }

    /** <b>总颗数</b>（tooltip 用）。 */
    public int totalCount() {
        int total = 0;
        for (int amount : this.counts.values()) {
            total += amount;
        }
        return total;
    }

    /**
     * 装上一颗该模块（+1，夹到 {@code maxCount}）。
     *
     * <p>已经满了则原样返回 {@code this}（保持不可变语义，不产生多余对象）。</p>
     */
    public VoidArmorModules with(VoidArmorModule module) {
        if (module == null) {
            return this;
        }
        int current = count(module);
        if (current >= module.maxCount()) {
            return this;
        }
        EnumMap<VoidArmorModule, Integer> next = new EnumMap<>(VoidArmorModule.class);
        next.putAll(this.counts);
        next.put(module, current + 1);
        return new VoidArmorModules(next);
    }

    /** 拆下一颗该模块（−1）；已经是 0 则原样返回 {@code this}。 */
    public VoidArmorModules without(VoidArmorModule module) {
        if (module == null) {
            return this;
        }
        int current = count(module);
        if (current <= 0) {
            return this;
        }
        EnumMap<VoidArmorModule, Integer> next = new EnumMap<>(VoidArmorModule.class);
        next.putAll(this.counts);
        if (current - 1 <= 0) {
            next.remove(module);
        } else {
            next.put(module, current - 1);
        }
        return new VoidArmorModules(next);
    }

    /** 把该模块全部拆掉（清零）。 */
    public VoidArmorModules withoutAll(VoidArmorModule module) {
        if (module == null || count(module) <= 0) {
            return this;
        }
        EnumMap<VoidArmorModule, Integer> next = new EnumMap<>(VoidArmorModule.class);
        next.putAll(this.counts);
        next.remove(module);
        return new VoidArmorModules(next);
    }

    /** 已装模块的种类（按枚举序号，顺序稳定）。 */
    public List<VoidArmorModule> modules() {
        return List.copyOf(this.counts.keySet());
    }
}
