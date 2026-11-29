package dev.voidcore.logic;

import net.minecraft.resources.ResourceLocation;

import dev.voidcore.VoidCore;

/**
 * 节点 id 的解析与存档查询工具。
 *
 * <h2>为什么单独一个类（取代 {@code UpgradeTree} 的对应部分）</h2>
 * <p>旧 {@code UpgradeTree} 同时承担了三件事：**硬编码节点表**、id 解析、存档查询。
 * 前两者里，硬编码节点表已被数据驱动升级树取代（{@code data/voidcore/voidcore/upgrade_node/*.json}），
 * 彻底删除；但另两件事仍被生产路径需要：</p>
 * <ul>
 *   <li>{@link #idOf(String)}：把裸名 {@code "fluid_input"} 或完整写法
 *       {@code "othermod:foo"} 统一成 {@link ResourceLocation}。存档按它做键；</li>
 *   <li>{@link #levelOf} / {@link #isUnlocked}：按 id 查玩家的购买状态。</li>
 * </ul>
 * <p>本类<b>不认识任何具体节点</b> —— 没有任何硬编码 id 表。节点有哪些完全由数据包决定。</p>
 *
 * <h2>为什么还保留几个 id 常量</h2>
 * <p>{@link #AE_EXTRACT} / {@link #FLUID_INPUT} / {@link #CHEMICAL_INPUT} / {@link #NUCLEAR_INPUT}
 * 是**机制节点**的 id —— 它们的「买没买」直接驱动能力注册（流体槽、化学品端口、AE 抽取）。
 * 这些是代码与数据包之间的契约锚点：数据包必须用这些文件名，代码才知道去哪查。
 * 这与「数值节点」不同 —— 后者纯数据，代码完全不需要知道它们存在。</p>
 *
 * <p>⚠ 这些常量<b>不保证</b>对应节点一定存在（数据包作者可能删掉它们）。
 * 判定必须能容忍「节点不存在」= 未解锁，见 {@link #isUnlocked}。</p>
 */
public final class NodeIds {

    /** 机制节点：AE 网络主动抽取。 */
    public static final String AE_EXTRACT = "ae_extract";
    /** 机制节点：流体输入。 */
    public static final String FLUID_INPUT = "fluid_input";
    /** 机制节点：化学品输入。 */
    public static final String CHEMICAL_INPUT = "chemical_input";
    /** 机制节点：核废料（辐射）输入。 */
    public static final String NUCLEAR_INPUT = "nuclear_input";

    private NodeIds() {
    }

    /**
     * 把节点 id 解析成 {@link ResourceLocation}。
     *
     * <p>两种写法都接受：裸名（{@code "fluid_input"}，本模组的约定）会按
     * {@code Locale.ROOT} 小写后补 {@code voidcore:} 前缀；已带命名空间的
     * （{@code "othermod:foo"}）原样交给解析器。</p>
     *
     * @return 无法构成合法 id 时返回 {@code null}（调用方按「0 级」处理）
     */
    public static ResourceLocation idOf(String id) {
        if (id == null) {
            return null;
        }
        String path = id.toLowerCase(java.util.Locale.ROOT);
        return ResourceLocation.tryParse(
                path.indexOf(':') >= 0 ? path : VoidCore.MODID + ":" + path);
    }

    /**
     * 取某节点的购买状态（0 = 未购买，&gt;=1 = 已购买）。
     *
     * <p>Phase 3 起节点是一次性购买，所以返回值只有 0 / 1 两种有意义的取值；
     * 旧存档里可能残留 2/3，一律按「已购买」处理。</p>
     */
    public static int levelOf(UpgradeLevels levels, String id) {
        if (levels == null) {
            return 0;
        }
        ResourceLocation rl = idOf(id);
        return rl == null ? 0 : levels.levelOf(rl);
    }

    /**
     * 该节点是否已购买。
     *
     * <p><b>节点不存在时返回 {@code false}</b>：数据包作者删掉某个机制节点后，
     * 对应能力就应该保持关闭，而不是因为「查不到」而意外打开。</p>
     */
    public static boolean isUnlocked(UpgradeLevels levels, String id) {
        return levelOf(levels, id) >= 1;
    }
}
