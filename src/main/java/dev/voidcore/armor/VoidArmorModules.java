package dev.voidcore.armor;

import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.network.VarInt;
import net.minecraft.network.codec.StreamCodec;

/**
 * 已装在虚空装甲上的模块集合（<b>不可变</b>快照，数据组件载体）。
 *
 * <p>设计要点（对应需求「已装模块存持久化且网络同步的不可变数据组件」）：</p>
 * <ul>
 *   <li><b>不可变</b>：{@code modules} 是 {@link List} 的不可变副本，所有修改方法都返回
 *       <b>新实例</b>（{@link #with} / {@link #without}）。这样 {@code ItemStack#set} 赋的是
 *       新对象，不存在「改了组件但物品签名没变、客户端不刷新」的坑。</li>
 *   <li><b>去重 + 有序</b>：每种模块最多 1 个（与「每种最多 1 个」的规则同构），
 *       顺序按枚举序号稳定，因此 {@code equals} 天然可靠 —— 无重复就无法用数量绕过上限。</li>
 *   <li><b>空集不落盘</b>：{@link #EMPTY} 存在，但调用方在剥到空集时应当
 *       {@code ItemStack#remove} 掉整个组件（见 {@link VoidArmorItem#writeModules}），
 *       避免背包里的每件胸甲都存一个空组件。</li>
 * </ul>
 */
public record VoidArmorModules(List<VoidArmorModule> modules) {

    /** 空模块集（不可变、可共享）。 */
    public static final VoidArmorModules EMPTY = new VoidArmorModules(List.of());

    /**
     * 持久化编码：按名字的字符串列表。
     *
     * <p>用名字而不是序号落盘：以后在枚举中间插入常量时，按序号存的旧存档会整体错位，
     * 而名字不会（序号只用于网络层，两端版本一致）。</p>
     */
    public static final Codec<VoidArmorModules> CODEC =
            VoidArmorModule.CODEC.listOf().xmap(VoidArmorModules::of, VoidArmorModules::modules);

    /**
     * 网络编码：{@code VarInt 数量 + 每项 VarInt 序号}。
     *
     * <p>手写而不用 {@code ByteBufCodecs.collection}：后者要经过
     * {@code Collection} 泛型中转，而本文档对外暴露的是 {@code List}；
     * 这里只有两种模块，手写更直白。</p>
     *
     * <p>编码侧最多写 {@code values().length} 个（{@link #of} 已去重），所以解码时
     * {@code count} 超出这个上界就只可能是码流损坏。用 {@code DecoderException} 直接失败
     * 而不是「读够再丢弃」：那种写法在一个被写坏的数量面前会把剩下的包体全当序号吞掉，
     * 最终表现为一堆无关字段错位 —— 报错比静默错位好排查得多。</p>
     */
    public static final StreamCodec<ByteBuf, VoidArmorModules> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public VoidArmorModules decode(ByteBuf buf) {
                    int count = VarInt.read(buf);
                    int max = VoidArmorModule.values().length;
                    if (count < 0 || count > max) {
                        throw new DecoderException("void_armor_modules: illegal module count " + count
                                + " (max " + max + ")");
                    }
                    if (count == 0) {
                        return EMPTY;
                    }
                    List<VoidArmorModule> read = new ArrayList<>(count);
                    for (int i = 0; i < count; i++) {
                        read.add(VoidArmorModule.byOrdinal(VarInt.read(buf)));
                    }
                    return VoidArmorModules.of(read);
                }

                @Override
                public void encode(ByteBuf buf, VoidArmorModules value) {
                    List<VoidArmorModule> items = value == null ? List.of() : value.modules();
                    VarInt.write(buf, items.size());
                    for (VoidArmorModule module : items) {
                        VarInt.write(buf, module.ordinal());
                    }
                }
            };

    /**
     * 规范化构造：去重并按枚举序号排序。
     *
     * <p>紧凑构造器里过滤 {@code null}（解码时可能出现），保证内部状态永远干净 ——
     * 否则后面每一个 {@code contains/with} 都要各自防一遍。</p>
     */
    public VoidArmorModules {
        Set<VoidArmorModule> unique = new LinkedHashSet<>();
        if (modules != null) {
            for (VoidArmorModule module : modules) {
                if (module != null) {
                    unique.add(module);
                }
            }
        }
        List<VoidArmorModule> sorted = new ArrayList<>(unique);
        sorted.sort((a, b) -> Integer.compare(a.ordinal(), b.ordinal()));
        modules = List.copyOf(sorted);
    }

    /** 从任意集合构造（自动去重排序）。 */
    public static VoidArmorModules of(List<VoidArmorModule> modules) {
        return modules == null || modules.isEmpty() ? EMPTY : new VoidArmorModules(modules);
    }

    public boolean isEmpty() {
        return this.modules.isEmpty();
    }

    public int size() {
        return this.modules.size();
    }

    /** 是否装有该模块。 */
    public boolean contains(VoidArmorModule module) {
        return module != null && this.modules.contains(module);
    }

    /** 装上该模块；已装则原样返回 {@code this}（保持不可变语义，不产生多余对象）。 */
    public VoidArmorModules with(VoidArmorModule module) {
        if (module == null || contains(module)) {
            return this;
        }
        List<VoidArmorModule> next = new ArrayList<>(this.modules);
        next.add(module);
        return new VoidArmorModules(next);
    }

    /** 拆下该模块；没装则原样返回 {@code this}。 */
    public VoidArmorModules without(VoidArmorModule module) {
        if (!contains(module)) {
            return this;
        }
        List<VoidArmorModule> next = new ArrayList<>(this.modules);
        next.remove(module);
        return new VoidArmorModules(next);
    }

    /**
     * 最后一个模块（拆卸时优先拿出它）；空集返回 {@code null}。
     *
     * <p>「最后一个」= 枚举序号最大者。定死这个规则，拆模块才是确定性的 ——
     * 否则玩家无法预测装了两个模块的胸甲会先拆出哪一个。</p>
     */
    public VoidArmorModule last() {
        return this.modules.isEmpty() ? null : this.modules.get(this.modules.size() - 1);
    }
}
