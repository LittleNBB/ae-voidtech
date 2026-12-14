package dev.voidcore.logic;

import java.util.Set;

/**
 * 物质转化端口的研究门槛与供料通道判定（纯 JDK，无 Minecraft 依赖）。
 *
 * <p>三个时代Ⅱ研究节点 {@code matter_port_item} / {@code matter_port_fluid} /
 * {@code matter_port_chemical} 只有在物质转化环上装了<b>有效端口</b>时才能研究；
 * 化学品通道额外要求运行期装了 Mekanism。本类只做布尔判断，不碰世界、
 * 不读方块、不查询存档，因此可以直接在 test 源集里跑。</p>
 *
 * <p>“有效端口”是否存在由核心侧 {@code PowerCoreBlockEntity#hasMatterPort()}
 * 在运行时重验后给出，本类只接收那个布尔。这样“端口门槛”的规则只有一份，
 * 手购、自动研究、队列规划与执行都调用同一个结论。</p>
 */
public final class MatterPortGate {

    /** 物品通道研究节点 id。 */
    public static final String NODE_ITEM = "matter_port_item";
    /** 流体通道研究节点 id。 */
    public static final String NODE_FLUID = "matter_port_fluid";
    /** 化学品通道研究节点 id。 */
    public static final String NODE_CHEMICAL = "matter_port_chemical";

    /** 队列界面用于表示“缺端口”的前置标识（端口方块的注册路径，不是升级节点）。 */
    public static final String PORT_REQUIREMENT_ID = "matter_conversion_port";

    private static final Set<String> RESEARCH_NODES = Set.of(NODE_ITEM, NODE_FLUID, NODE_CHEMICAL);

    /** 供料通道的三种物态。 */
    public enum Channel {
        ITEM,
        FLUID,
        CHEMICAL
    }

    private MatterPortGate() {
    }

    /** 该节点 id 是否属于三个端口研究节点之一。 */
    public static boolean isResearchNode(String nodeId) {
        return nodeId != null && RESEARCH_NODES.contains(nodeId);
    }

    /**
     * 某个研究节点此刻是否允许研究。
     *
     * <p>普通节点一律允许（不受端口门槛影响）。三个端口节点要求有效端口；
     * 化学品通道另外要求 Mekanism 可用。</p>
     */
    public static boolean researchAllowed(String nodeId, boolean portInstalled, boolean mekanismAvailable) {
        if (!isResearchNode(nodeId)) {
            return true;
        }
        if (!portInstalled) {
            return false;
        }
        return !NODE_CHEMICAL.equals(nodeId) || mekanismAvailable;
    }

    /**
     * 某个物态通道此刻是否接受供料（留给阶段 2 的查询口径）。
     *
     * <p>要求：有效端口、对应旧解锁、对应新研究节点均成立；化学品通道另需 Mekanism。
     * 未知物态（{@code null}）一律关闭。</p>
     */
    public static boolean channelAccepts(Channel channel, boolean portInstalled,
                                         boolean oldUnlocked, boolean newResearched,
                                         boolean mekanismAvailable) {
        if (channel == null || !portInstalled || !oldUnlocked || !newResearched) {
            return false;
        }
        return channel != Channel.CHEMICAL || mekanismAvailable;
    }

    /** 核废料（放射性化学品）是否接受供料：先满足化学品通道，再要 {@code nuclear_input}（不另开通道）。 */
    public static boolean nuclearWasteAccepts(boolean chemicalAccepts, boolean nuclearUnlocked) {
        return chemicalAccepts && nuclearUnlocked;
    }

    /** 自该时代等级起，物质转化端口门槛生效（时代Ⅰ不受影响）。 */
    public static final int PORT_ENFORCED_ERA_RANK = 2;

    /**
     * 时代等级“不可判定”的哨兵：服务端升级树快照不可用时使用。
     *
     * <p>{@code currentEraRank()} 在快照缺失时只能回落时代Ⅰ，那是新玩家的初值，
     * 不是旧存档的真实时代 —— 时代Ⅱ存档会被判回时代Ⅰ，让时代门槛 fail-open。
     * 所有依赖时代判断的门槛收到这个值时必须关闭，等快照恢复再放行。</p>
     */
    public static final int UNKNOWN_ERA_RANK = 0;

    /** 时代等级是否可判定（{@link #UNKNOWN_ERA_RANK} 为不可判定哨兵）。 */
    public static boolean eraStateKnown(int eraRank) {
        return eraRank > UNKNOWN_ERA_RANK;
    }

    /** 该时代等级是否已强制物质转化端口门槛。 */
    public static boolean eraEnforcesPort(int eraRank) {
        return eraRank >= PORT_ENFORCED_ERA_RANK;
    }

    /** 手动物品输入槽（输入槽 / 右键投喂）是否放行：时代Ⅰ无旧解锁门槛，时代Ⅱ起走物品通道门槛。 */
    public static boolean itemSlotOpen(int eraRank, boolean matterItemAccepts) {
        if (!eraStateKnown(eraRank)) {
            return false;
        }
        return !eraEnforcesPort(eraRank) || matterItemAccepts;
    }

    /** AE 旧抽取通道是否放行：时代Ⅰ仍只看 {@code ae_extract} 旧解锁，时代Ⅱ起还要满足物品通道门槛。 */
    public static boolean aeExtractOpen(int eraRank, boolean aeExtractUnlocked, boolean matterItemAccepts) {
        if (!eraStateKnown(eraRank) || !aeExtractUnlocked) {
            return false;
        }
        return !eraEnforcesPort(eraRank) || matterItemAccepts;
    }

    /** 流体通道是否放行：时代Ⅰ只看 {@code fluid_input} 旧解锁，时代Ⅱ起必须过流体通道门槛。 */
    public static boolean fluidChannelOpen(int eraRank, boolean fluidInputUnlocked, boolean matterFluidAccepts) {
        if (!eraStateKnown(eraRank)) {
            return false;
        }
        return eraEnforcesPort(eraRank) ? matterFluidAccepts : fluidInputUnlocked;
    }

    /** 化学品通道是否放行：时代Ⅰ只看 {@code chemical_input} 旧解锁，时代Ⅱ起必须过化学品通道门槛。 */
    public static boolean chemicalChannelOpen(int eraRank, boolean chemicalInputUnlocked, boolean matterChemicalAccepts) {
        if (!eraStateKnown(eraRank)) {
            return false;
        }
        return eraEnforcesPort(eraRank) ? matterChemicalAccepts : chemicalInputUnlocked;
    }

    /** 放射性化学品是否放行：在所属化学品通道放行之上，任何时代都还要 {@code nuclear_input} 旧解锁。 */
    public static boolean nuclearWasteOpen(int eraRank, boolean chemicalInputUnlocked,
                                           boolean nuclearInputUnlocked, boolean matterChemicalAccepts) {
        return chemicalChannelOpen(eraRank, chemicalInputUnlocked, matterChemicalAccepts) && nuclearInputUnlocked;
    }

    /**
     * 该“节点 → 前置”是否属于端口研究节点特意保留的旧解锁前置。
     *
     * <p>三个端口节点都按需求带上对应旧解锁节点（与 era2_entry 同列 all）。这与
     * “时代节点不得直接依赖更早时代节点”的校验规则相冲突，但本节点同时直接依赖
     * era2_entry（并未绕过入口），因此只对这三个节点的旧解锁前置放行。</p>
     */
    public static boolean acceptsLegacyPrerequisite(String nodeId, String prerequisiteId) {
        if (NODE_ITEM.equals(nodeId)) {
            return "ae_extract".equals(prerequisiteId);
        }
        if (NODE_FLUID.equals(nodeId)) {
            return "fluid_input".equals(prerequisiteId);
        }
        if (NODE_CHEMICAL.equals(nodeId)) {
            return "chemical_input".equals(prerequisiteId);
        }
        return false;
    }
}
