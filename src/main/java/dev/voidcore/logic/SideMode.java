package dev.voidcore.logic;

/**
 * 单个面的 I/O 模式（SIDE_CONFIG_DESIGN §1.1）。
 *
 * <p><b>为什么只有单向</b>：物质流是「进」、能量流是「出」，两者本质不同向，
 * 不设 {@code BOTH} 以避免「一个面既输入物质又输出电力」的语义混乱（§1.1）。
 * AE 能量输出不走面（走 ME 网格 {@code injectPower}），所以面配置只管
 * 「物质输入接口」与「FE 输出接口」。</p>
 *
 * <p><b>索引约定</b>：{@code PowerCoreBlockEntity#sideModes} 用
 * {@link net.minecraft.core.Direction#ordinal()} 定位，<b>不要</b>假设
 * N/S/E/W/U/D 的书写顺序 —— {@code Direction.values()} 的实际顺序是
 * {@code DOWN, UP, NORTH, SOUTH, WEST, EAST}（0..5）。</p>
 *
 * <p><b>NBT 用 {@link #ordinal()}</b>（§1.2：{@code int[]} 存 {@code "sides"}）：
 * 因此<b>枚举常量的顺序是一份存档格式契约</b>，只能在末尾追加，不能重排或删除。</p>
 */
public enum SideMode {

    /** 该面不参与任何 I/O（默认值：插卡/接管道后由玩家自行配置）。 */
    DISABLED,

    /** 该面输入物质：核心在这一面暴露 {@code IItemHandler}，由管道/漏斗主动推入。 */
    INPUT,

    /** 该面输出 FE：核心在这一面暴露 {@code IEnergyStorage}（仍需插兼容卡，§3.2 的 AND 关系）。 */
    FE_OUTPUT;

    /** 默认模式（新方块 / 缺失或损坏的存档键）。 */
    public static final SideMode DEFAULT = DISABLED;

    /**
     * 循环切换 {@code DISABLED → INPUT → FE_OUTPUT → DISABLED}（§4.1）。
     *
     * @return 切换后的模式（永不为 {@code null}）
     */
    public SideMode next() {
        SideMode[] all = values();
        return all[(ordinal() + 1) % all.length];
    }

    /**
     * 按序号反查，越界返回 {@link #DEFAULT}。
     *
     * <p>读存档/读同步值都走这里：旧存档可能没有 {@code "sides"} 键（返回空数组），
     * 也可能带进越界值（手改 NBT / 降级），任何情况下都不允许抛异常或让数组里出现
     * {@code null}（后面的 capability provider 会直接解引用）。</p>
     */
    public static SideMode byOrdinal(int id) {
        SideMode[] all = values();
        return id >= 0 && id < all.length ? all[id] : DEFAULT;
    }
}
