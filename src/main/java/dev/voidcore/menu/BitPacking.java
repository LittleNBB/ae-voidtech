package dev.voidcore.menu;

/**
 * {@code ContainerData} 的位打包工具：把「多个节点的布尔状态」塞进一个 {@code int}。
 *
 * <h2>为什么单独一个纯 JDK 类</h2>
 * <p>{@link UpgradeTreeMenu} 继承了 {@code AbstractContainerMenu}（MC 类型），
 * 而本项目的 {@code test} 源集<b>零 Minecraft 依赖</b>（{@code build.gradle} 的硬约束，
 * 已被踩过两次）。若位运算写在那个类里，测试连编译都过不了
 * —— 实测报错：{@code 找不到 net.minecraft.world.inventory.AbstractContainerMenu 的类文件}。</p>
 *
 * <p>位打包是**纯数学**，与 MC 无关，所以能（也应该）抽出来被 JUnit 直接覆盖。
 * 这类 bug（符号扩展、边界串位）恰恰是最需要测试的：它们只在「节点数 &gt; 31」时暴露。</p>
 *
 * <h2>解决的是什么问题</h2>
 * <p>Node 是一次性购买（状态是布尔），但槽位原本是「一个槽一个节点」：
 * 64 槽 = 64 节点。节点副本化后作者很容易超过，超出部分<b>恒读 0</b>（未购买），
 * 表现为「看得到、点不动」的<b>静默截断</b>，没有任何报错。</p>
 *
 * <p>位打包把密度从 1 位/槽提到 32 位/槽，<b>槽数一个没加</b>。</p>
 *
 * <p><b>为什么不用分页</b>：{@code levelOfSlot} 不只显示用，它还是「前置是否满足」
 * 「N 选 M 计数」「连线颜色」的输入。分页后跨页前置会被读成「未购买」，
 * 画出错误的可购买状态。位打包让全部节点始终在同步范围里。</p>
 */
public final class BitPacking {

    /** 一个 {@code int} 的位数。 */
    public static final int BITS_PER_INT = Integer.SIZE;

    private BitPacking() {
    }

    /**
     * 置位或清位。
     *
     * @param raw 原槽值
     * @param bit 位偏移（0..31）
     * @param on  {@code true} = 置位，{@code false} = 清位
     * @return 新槽值
     */
    public static int pack(int raw, int bit, boolean on) {
        int mask = 1 << checkBit(bit);
        return on ? (raw | mask) : (raw & ~mask);
    }

    /**
     * 读某一位。
     *
     * <p><b>必须用 {@code >>>}（无符号右移）</b>：用 {@code >>} 时，
     * 节点数 &gt; 31 会让最高位的 1 被符号扩展成满屏 1，污染所有低位读数。
     * 那种 bug 只在「节点数超过 31」时才暴露 —— 正好是小存档测不出来的那类。</p>
     *
     * @param raw 槽值
     * @param bit 位偏移（0..31）
     * @return 1 或 0
     */
    public static int unpack(int raw, int bit) {
        return (raw >>> checkBit(bit)) & 1;
    }

    /** 位偏移越界是编程错误：静默夹取会让打包/解包两侧悄悄错位。 */
    private static int checkBit(int bit) {
        if (bit < 0 || bit >= BITS_PER_INT) {
            throw new IllegalArgumentException("bit 必须在 0..31 之间，实际 " + bit);
        }
        return bit;
    }

    /** 节点下标 → 槽号。 */
    public static int slotOf(int nodeIndex) {
        return Math.floorDiv(nodeIndex, BITS_PER_INT);
    }

    /** 节点下标 → 位偏移。 */
    public static int bitOf(int nodeIndex) {
        return Math.floorMod(nodeIndex, BITS_PER_INT);
    }
}
