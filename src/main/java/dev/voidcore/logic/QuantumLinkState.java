package dev.voidcore.logic;

/**
 * 核心「量子纠缠奇异点」槽与外部 ME 网络的连接状态（纯 JDK，不依赖 Minecraft/AE2）。
 *
 * <p>分成六态而不是一个 boolean，是因为玩家要看到的差别不是「连上 / 没连上」，
 * 而是「为什么没连上」：槽里空着、槽里的东西根本用不了（例如创造模式刷出来的
 * <b>未配对</b>单件）、已配对但对端还不存在/没加载、对端已经被别人的量子桥占了、
 * 已经是我自己的连接、以及两端本来就在同一个网格里。</p>
 *
 * <p><b>顺序即语义梯度</b>：越靠后表示「离真正连通越近」。序号会进存档/网络包
 * （由菜单那边决定怎么用），所以<b>不要重排</b>；新增态只能加在末尾。</p>
 */
public enum QuantumLinkState {
    /** 槽里没有物品。 */
    EMPTY,
    /** 槽里不是纠缠奇点，或者是未配对（无频率组件）的奇点 —— 等多久都不会好。 */
    INVALID,
    /** 已配对，但对端暂时不可用（不存在 / 未成型 / 区块未加载 / 频率不符），下一 tick 还会重试。 */
    WAITING,
    /** 对端已经有非世界连接，或同频存在两个不同的原生量子簇 —— 不抢、不并第三个端点。 */
    BUSY,
    /** 我们自己的连接已经建立，并且两端都还列着它。 */
    LINKED,
    /** 没有我们的连接，但两端已经在同一个网格里 —— 不需要也不应该再连一次。 */
    SAME_GRID;

    private static final QuantumLinkState[] VALUES = values();

    /** 安全反序列化：任何越界/负值都退化成 {@link #EMPTY}，绝不抛异常。 */
    public static QuantumLinkState fromId(int id) {
        if (id < 0 || id >= VALUES.length) {
            return EMPTY;
        }
        return VALUES[id];
    }

    /** 稳定序号（写盘/发包用）。 */
    public int id() {
        return ordinal();
    }
}
