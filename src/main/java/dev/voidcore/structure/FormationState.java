package dev.voidcore.structure;

import java.util.Locale;

/**
 * 多方块结构的成型判定结果（纯 JDK 枚举，不依赖任何 Minecraft 类型）。
 *
 * <p><b>顺序即协议</b>：{@link #ordinal()} 会被网络层当作稳定的整数 id 传输，
 * 客户端与界面用它重建同一个结果。因此<b>只在末尾追加</b>，绝不重排或删除中间项，
 * 否则旧客户端会把它解释成别的状态。</p>
 *
 * <p>各状态的含义分工（谁产出、谁消费）：</p>
 * <ul>
 *   <li>{@link #CHECKING} —— 尚未判定完成（也是 {@link #fromId(int)} 的兜底值）；</li>
 *   <li>{@link #LOCKED} —— 结构已成立且被锁定，不再重复检测；</li>
 *   <li>{@link #MISSING_BLOCK} —— 骨架位置上的方块不对（身份不符）；</li>
 *   <li>{@link #WRONG_STATE} —— 方块身份对，但朝向 / 轴向不对；</li>
 *   <li>{@link #CHUNKS_UNLOADED} —— 脚底下的区块没加载（或超出建筑高度），本轮<b>无法判定</b>，
 *       不代表结构有错；</li>
 *   <li>{@link #FORMED} —— 全部必需位置都对上；</li>
 *   <li>{@link #NEEDS_SPHERE} —— 环结构需要先有中央球体；</li>
 *   <li>{@link #NO_CONTROLLER} —— 找不到控制器（例如没有 power_core 方块实体）；</li>
 *   <li>{@link #BLUEPRINT_UNAVAILABLE} —— 结构模板缺失、为空或不满足契约，<b>永不成立</b>。</li>
 * </ul>
 *
 * <p>本枚举只描述「判定结论」，不含世界坐标、方块状态等细节 —— 那些在
 * {@link StructureCheck} 里，且可达客户端。</p>
 */
public enum FormationState {

    CHECKING,
    LOCKED,
    MISSING_BLOCK,
    WRONG_STATE,
    CHUNKS_UNLOADED,
    FORMED,
    NEEDS_SPHERE,
    NO_CONTROLLER,
    BLUEPRINT_UNAVAILABLE;

    /**
     * 按 ordinal 缓存的取值表。
     *
     * <p>静态字段在枚举常量之后初始化，所以这里读到的是完整的 {@code values()}；
     * 用它避免 {@link #fromId(int)} 每次调用都复制一次数组（轮询每 tick 都会走这条路径）。</p>
     */
    private static final FormationState[] VALUES = values();

    /** 网络 / 存档使用的稳定整数 id，等于 {@link #ordinal()}。 */
    public int id() {
        return this.ordinal();
    }

    /**
     * 语言键，与 {@link StructureCheck#statusMessage()} 共用同一份拼接规则。
     *
     * <p>{@code Locale.ROOT} 是必须的：默认区域设置会把 {@code MISSING_BLOCK}
     * 转成土耳其语等区域的异常大小写，导致键对不上。</p>
     */
    public String translationKey() {
        return "gui.voidcore.structure.state." + this.name().toLowerCase(Locale.ROOT);
    }

    /**
     * 安全反序列化：任何越界（负数、旧客户端传来的更大 id、损坏数据）都回落到
     * {@link #CHECKING}，让界面临时显示「检测中」，而不会抛异常打断渲染。
     */
    public static FormationState fromId(int id) {
        return id >= 0 && id < VALUES.length ? VALUES[id] : CHECKING;
    }
}
