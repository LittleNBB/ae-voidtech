package dev.voidcore.logic;

import dev.voidcore.VoidCore;
import dev.voidcore.VoidCoreConfig;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * 升级树的静态节点表与查询（PLAN §5.5）。
 *
 * <p>M1 生效节点：{@code bandwidth} / {@code contact} / {@code output}；M2 预留 {@code idle} /
 * {@code module}（M1 只登记 id 与 maxLevel，标 {@code locked}）。</p>
 *
 * <p>材料用字符串 id 懒解析成 {@link ItemStack}：本环不引用任何 AE2 类（AE2 只是 compileOnly），
 * 只在注册表冻结后按 id 查 {@link BuiltInRegistries#ITEM}。未安装 AE2 时解析结果退化成空气，
 * 但那时 mod 根本不会被加载（toml 里是硬依赖）。<b>M1 只搭框架</b>：成本表暂用统一占位
 * （1× 打火石），真实 AE2 材料表在数值阶段替换，接口与结构不变。</p>
 */
public final class UpgradeTree {

    public static final String BANDWIDTH = "bandwidth";
    public static final String CONTACT = "contact";
    public static final String OUTPUT = "output";
    public static final String IDLE = "idle";
    public static final String MODULE = "module";

    /**
     * M2 系统级解锁节点：AE 网络主动抽取（PLAN_V2 T2-1 / §1.5 吞吐驱动）。
     *
     * <p>它不是 M2 预留的 locked 节点：1 级即可开启「发电核心每 tick 从所在 ME 网络
     * 直接抽取物品吞噬」这条供给通道，抽到的物品**不经过输入槽**，直接进吞噬结算
     * （见 {@code PowerCoreBlockEntity#extractFromAe(int)}）。</p>
     */
    public static final String AE_EXTRACT = "ae_extract";

    /**
     * M2-001-C2 第 2 层输入解锁：流体输入（{@code IFluidHandler}，NeoForge 内置）。
     *
     * <p>1 级一次性解锁（{@code maxLevel = 1}）：解锁后 INPUT 面额外暴露
     * {@code Capabilities.FluidHandler.BLOCK}，管道可把流体灌进核心，与物品共用同一份吞吐额度
     * （{@code 1 物品当量 = 100 mB}，见 {@code PowerCoreBlockEntity} 的结算注释）。</p>
     *
     * <p><b>不可升级</b>的是数值节点（bandwidth/contact/output），这两个是「系统级解锁」，
     * 所以<b>不</b>进 {@link #isLocked}。</p>
     */
    public static final String FLUID_INPUT = "fluid_input";

    /**
     * M2-001-C2 第 3 层输入解锁：化学品 / 核废料输入（Mekanism 的 {@code IChemicalHandler}）。
     *
     * <p>与 {@link #FLUID_INPUT} 同构，但药水能力由 <b>Mekanism</b> 提供，属软依赖：
     * 未安装 Mekanism 时该节点在 GUI 里不出现、能力也永不注册（见 {@code compat.mekanism}）。</p>
     */
    public static final String CHEMICAL_INPUT = "chemical_input";

    /**
     * M2 第 4 层输入解锁：<b>辐射化学品 / 核废料</b>输入（Mekanism 的 {@code IChemicalHandler}）。
     *
     * <p><b>为什么单独一层</b>（用户裁决 2026-11-27，「核废料前期无法处理，依旧是点了相应升级可以处理」）：
     * {@link #CHEMICAL_INPUT} 解锁的是<b>普通化学品</b>；核废料（放射性化学品）另有门槛，
     * 必须再点这一级才收。所以化学品能力在 {@code chemical_input} 就注册了，
     * 辐射品的拒绝<b>不能</b>靠「不注册能力」表达（那会把普通化学品一起挡掉），
     * 只能落在 {@code IChemicalHandler#isValid} 上 —— 见
     * {@code compat.mekanism.MekanismChemicalHandler}。</p>
     *
     * <p>为什么过滤放 {@code isValid} 而不是 {@code insertChemical}：
     * {@code isValid} 是能力契约里「给自动化预检用」的那一半，Mekanism 管道/机器在插入前会先调它，
     * 放在这里管道不会白跑一趟；{@code insertChemical} 只管收。</p>
     *
     * <p><b>{@code maxLevel = 1}</b>：一次性开关，与 {@link #FLUID_INPUT} / {@link #CHEMICAL_INPUT}
     * 同构，所以<b>不在</b> {@link #isLocked} 里。</p>
     */
    public static final String NUCLEAR_INPUT = "nuclear_input";

    /** M1 占位成本物品 id：真实成本表（PLAN §5.5）留到数值阶段再填。 */
    private static final String PLACEHOLDER_COST_ITEM = "minecraft:flint";

    private UpgradeTree() {
    }

    /**
     * 懒初始化：节点表要在物品注册表冻结之后才能解析 ItemStack，
     * 所以不能在 {@code UpgradeTree} 类初始化时就构建。
     */
    private static final class Holder {
        private static final List<Upgrade> NODES = createNodes();
    }

    private static List<Upgrade> nodes() {
        return Holder.NODES;
    }

    private static List<Upgrade> createNodes() {
        // M1 只搭框架：真实成本表（PLAN §5.5 的 fluix / 处理器 / 奇点曲线）留到数值阶段再填。
        // 结构保持不变——costs.get(level) = 升下一级的材料，节点顺序 = BE levels[] 下标顺序。
        return List.of(
                new Upgrade(BANDWIDTH, 3, placeholderCosts(3)),
                new Upgrade(CONTACT, 3, placeholderCosts(3)),
                new Upgrade(OUTPUT, 3, placeholderCosts(3)),
                // M2 预留：M1 只登记 id 与 maxLevel（locked）。
                new Upgrade(IDLE, 2, placeholderCosts(2)),
                new Upgrade(MODULE, 1, placeholderCosts(1)),
                // M2 系统级解锁（**可升级**，不在 isLocked 里）：1 级开启 AE 网络主动抽取。
                // 只能**追加在末尾**：levels[] 的下标即节点顺序，插在中间会错位旧存档的等级。
                new Upgrade(AE_EXTRACT, 1, placeholderCosts(1)),
                // M2-001-C2：三层输入解锁的第 2 / 3 层（SIDE_CONFIG_DESIGN §2.4）。
                // 同样**只能追加在末尾**：下标 6 / 7，前 6 个节点的下标与语义一律不动。
                // 这两个也是「系统级解锁」（maxLevel = 1），所以不在 isLocked 里，可正常升级。
                new Upgrade(FLUID_INPUT, 1, placeholderCosts(1)),
                // M2-001-C2 的第 4 层：辐射化学品（下标 7 是普通化学品，这里再加一档核废料）。
                // 用户裁决：核废料前期无法处理，点了相应升级才能处理。
                new Upgrade(CHEMICAL_INPUT, 1, placeholderCosts(1)),
                // 下标 **8**：核废料闸门。**只能追加在末尾** —— levels[] 的下标即节点顺序，
                // 插在 CHEMICAL_INPUT 之前会把所有旧存档的 chemical_input 等级错位到 nuclear_input 上。
                // 同样 maxLevel = 1 系统级解锁，不在 isLocked 里。
                new Upgrade(NUCLEAR_INPUT, 1, placeholderCosts(1)));
    }

    /**
     * 生成 {@code maxLevel} 级占位成本：每一级都是同一份 1× 打火石，逐级独立的 {@link ItemStack}。
     *
     * <p>占位期间 {@link #costAt} 对任何未满级节点都返回非 {@code null}，满级仍返回
     * {@code null}，所以 {@code tryUpgrade} 的 max / insufficient 分支都能被真实触发。</p>
     */
    private static List<UpgradeCost> placeholderCosts(int maxLevel) {
        List<UpgradeCost> costs = new ArrayList<>(Math.max(0, maxLevel));
        for (int i = 0; i < maxLevel; i++) {
            costs.add(cost(stack(PLACEHOLDER_COST_ITEM, 1)));
        }
        return List.copyOf(costs);
    }

    private static UpgradeCost cost(ItemStack... items) {
        return new UpgradeCost(List.of(items));
    }

    private static ItemStack stack(String id, int count) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        Item item = rl == null ? null : BuiltInRegistries.ITEM.get(rl);
        if (item == null) {
            VoidCore.LOGGER.warn("Unknown item id '{}' while building the upgrade tree", id);
            return ItemStack.EMPTY;
        }
        return new ItemStack(item, count);
    }

    // ---- 查询 ---------------------------------------------------------------------------

    /** 全部节点（含 M2 预留），顺序即 BE {@code levels[]} 的下标顺序。 */
    public static List<Upgrade> all() {
        return nodes();
    }

    /** 节点数量 = BE {@code int[] levels} 的长度。 */
    public static int size() {
        return nodes().size();
    }

    /** 按 id 查节点；未知 id 返回 {@code null}。 */
    public static Upgrade byId(String id) {
        if (id == null) {
            return null;
        }
        String key = id.toLowerCase(Locale.ROOT);
        for (Upgrade u : nodes()) {
            if (u.id().equals(key)) {
                return u;
            }
        }
        return null;
    }

    /** 节点下标（用于 GUI 按钮 id 与 {@code levels[]} 定位）；未知 id 返回 -1。 */
    public static int indexOf(String id) {
        List<Upgrade> list = nodes();
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id().equals(id)) {
                return i;
            }
        }
        return -1;
    }

    /** 从 {@code currentLevel} 升到下一级的材料；满级返回 {@code null}。 */
    public static UpgradeCost costAt(Upgrade u, int currentLevel) {
        return u == null ? null : u.nextCost(currentLevel);
    }

    /**
     * 该节点在**本阶段**是否锁定（PLAN §5.5 的 M2+ 预留）。
     *
     * <p>{@code bandwidth} / {@code contact} / {@code output} 与 M2 的 {@code ae_extract}
     * 都生效；只有 {@code idle} / {@code module} 仅登记 id 与 maxLevel，视为 locked
     * （升级入口据此回 {@code voidcore.msg.upgrade.locked}）。</p>
     *
     * <p><b>{@code ae_extract} 故意不在这里</b>：它是可升级的系统解锁节点，
     * 而不是等实现的占位节点。</p>
     *
     * <p><b>{@code fluid_input} / {@code chemical_input} / {@code nuclear_input} 同样不在这里</b>
     * （M2-001-C2）：它们是四层输入解锁的第 2 / 3 / 4 层，点出来就该生效，不是占位。是否真能出现
     * 化学品节点（含 {@code nuclear_input}）取决于运行期有没有装 Mekanism
     * （见 {@code compat.mekanism.MekanismCompat#isAvailable()}），那是「能力是否注册 + 节点是否显示」
     * 的判断，不是「节点是否锁定」。</p>
     *
     * <p><b>{@code nuclear_input} 与 {@code chemical_input} 的分工</b>：前者只是<b>收不收辐射品</b>的
     * 运行期闸门（判在 {@code IChemicalHandler#isValid} 里），不是能力注册的开关——
     * 化学品能力由 {@code chemical_input} 决定，两者不能互相替代。</p>
     */
    public static boolean isLocked(Upgrade upgrade) {
        if (upgrade == null) {
            return true;
        }
        return IDLE.equals(upgrade.id()) || MODULE.equals(upgrade.id());
    }

    /** 该节点是否已解锁（= 等级 ≥ 1）；未知节点或等级不足返回 {@code false}。 */
    public static boolean isUnlocked(int[] levels, String id) {
        return levelOf(levels, id) >= 1;
    }

    /** 按 id 判锁定；未知 id 也视为锁定（升级入口不必先查节点表）。 */
    public static boolean isLocked(String id) {
        return isLocked(byId(id));
    }

    /**
     * 把等级折算进 {@link VoidCoreConfig.Params}（PLAN §5.5 的 {@code applyEffects}）。
     *
     * <p>只折 {@code contact}（{@code contactGainPerUnit *= 1.5^lvl.contact}）：带宽与输出加成
     * 在 {@link CoreMath} 的公式里已经自带等级项（§5.3 第 1 / 8 步），在这里再折一次会翻倍。
     * 所以本方法与 {@code CoreMath} 的职责分工必须保持不变。</p>
     *
     * @param levels BE 的等级数组（长度 = {@link #size()}，可直接短于或长于节点数）
     * @param base   原始 config 快照
     * @return 折算后的新 Params（record 不可变）
     */
    public static VoidCoreConfig.Params applyEffects(int[] levels, VoidCoreConfig.Params base) {
        if (levels == null || base == null) {
            return base;
        }
        int contactLevel = levelOf(levels, CONTACT);
        double contactGain = base.contactGainPerUnit() * Math.pow(1.5D, contactLevel);
        return new VoidCoreConfig.Params(
                base.baseAePerTick(),
                base.maxAePerTick(),
                base.contactCurveExp(),
                base.outputBonusPerLevel(),
                base.bandwidthBase(),
                base.bandwidthPerLevel(),
                contactGain,
                base.contactDecayPerTick(),
                base.emaWindowTicks());
    }

    /** 取某节点的当前等级（下标由节点顺序决定，越界返回 0）。 */
    public static int levelOf(int[] levels, String id) {
        int idx = indexOf(id);
        if (levels == null || idx < 0 || idx >= levels.length) {
            return 0;
        }
        return levels[idx];
    }

    /** 新建全 0 的等级数组（长度 = 节点数）。 */
    public static int[] newLevels() {
        return new int[size()];
    }
}
