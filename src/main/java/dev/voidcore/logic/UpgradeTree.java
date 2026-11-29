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
import net.minecraft.world.item.Items;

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
 *
 * <p><b>M2-006：存档迁移，int[] → UpgradeLevels。</b>等级不再按下标存在 BE 的 {@code int[]} 里，
 * 而是按节点 ID 存在 {@link UpgradeLevels}（{@code Map<ResourceLocation, Integer>}，见
 * {@code SAVE_MIGRATION_CONTRACT.md} §2）。因此本类里所有「下标即节点顺序、只能追加在末尾」的
 * 存档约束<b>已经失效</b>：{@link #createNodes} 的节点顺序从此只影响 GUI 按钮 id 与显示顺序，
 * 不再影响任何存档的兼容性（{@link #indexOf} 是过渡期的兼容桥，见其注释）。</p>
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
        // 结构保持不变——costs.get(level) = 升下一级的材料。
        // M2-006：节点顺序不再等于存档下标（等级按 ID 存进 UpgradeLevels），
        // 这里的排列现在只决定 GUI 显示顺序与 indexOf() 的过渡期按钮 id。
        return List.of(
                new Upgrade(BANDWIDTH, 3, placeholderCosts(3)),
                new Upgrade(CONTACT, 3, placeholderCosts(3)),
                new Upgrade(OUTPUT, 3, placeholderCosts(3)),
                // M2 预留：M1 只登记 id 与 maxLevel（locked）。
                new Upgrade(IDLE, 2, placeholderCosts(2)),
                new Upgrade(MODULE, 1, placeholderCosts(1)),
                // M2 系统级解锁（**可升级**，不在 isLocked 里）：1 级开启 AE 网络主动抽取。
                // M2-006：等级按 ID 存进 UpgradeLevels，所以插入位置不再影响旧存档的等级对应。
                new Upgrade(AE_EXTRACT, 1, placeholderCosts(1)),
                // M2-001-C2：三层输入解锁的第 2 / 3 层（SIDE_CONFIG_DESIGN §2.4）。
                // 这两个是「系统级解锁」（maxLevel = 1），所以不在 isLocked 里，可正常升级。
                new Upgrade(FLUID_INPUT, 1, placeholderCosts(1)),
                // M2-001-C2 的第 4 层：辐射化学品（普通化学品是上一个节点，这里再加一档核废料）。
                // 用户裁决：核废料前期无法处理，点了相应升级才能处理。
                new Upgrade(CHEMICAL_INPUT, 1, placeholderCosts(1)),
                // 核废料闸门。M2-006 之前它必须**追加在末尾**（旧存档下标即节点顺序）；
                // 迁到 UpgradeLevels 后这条约束已解除，保留在末尾只是不改动现有显示顺序。
                // 同样 maxLevel = 1 系统级解锁，不在 isLocked 里。
                new Upgrade(NUCLEAR_INPUT, 1, placeholderCosts(1)));
    }

    /**
     * 生成 {@code maxLevel} 级占位成本：每一级都是同一份 1× 打火石，逐级独立的 {@link ItemStack}。
     *
     * <p>占位期间 {@link #costAt} 对任何未满级节点都返回非 {@code null}，满级仍返回
     * {@code null}，所以 {@code tryUpgrade} 的 max / insufficient 分支都能被真实触发。</p>
     */
    /**
     * 占位成本表的**过渡期**公开入口（M2-020 第 5 步迁移）。
     *
     * <p>成本尚未数据化，而节点存在性已经由数据包决定。业务层需要的是
     * 「这个节点升到下一级要什么材料」，那份材料表目前只有这里能提供。
     *
     * <p><b>这是过渡形态，不是终点</b>：等 {@code UpgradeCost} 纳入数据包
     * （需要 {@code RegistryOps} + {@code ItemStack.CODEC}），本方法应当删除，
     * 改由数据包提供 {@code costs}。</p>
     */
    public static List<UpgradeCost> placeholderCostsForMigration(int maxLevel) {
        return placeholderCosts(maxLevel);
    }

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

    /**
     * 构造一个成本物品。
     *
     * <p><b>解析失败时抛异常，绝不返回 ItemStack.EMPTY</b>（M2-035，修 P0-1）。</p>
     *
     * <h3>为什么必须这样</h3>
     * 原本这里返回 {@code ItemStack.EMPTY} 并打一条 warn，而 {@code Payments} 对空栈
     * 一律 {@code continue} 跳过（ME 与背包四条路径都如此）。两者叠加的后果是：
     *
     * <pre>
     * 一个物品 id 写错 → 该成本项被跳过 → 所有项都被跳过
     *                  → canPay() 返回 true → pay() 返回 true
     *                  → 【玩家免费获得升级】
     * </pre>
     *
     * <p>整个经济系统静默失效，且玩家看不到任何提示。当前占位成本用的是
     * {@code minecraft:flint}（真实物品）所以不会触发，但一旦成本来自数据包，
     * 作者写错一个 id 就会触发。</p>
     *
     * <p>抛异常会让加载/构造阶段直接失败，比「静默变免费」安全得多 —— 
     * 前者是立刻可见的开发错误，后者是上线后才被玩家发现的漏洞。</p>
     */
    private static ItemStack stack(String id, int count) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl == null) {
            throw new IllegalStateException(
                    "升级成本里的物品 id 非法：" + id + "（无法解析为 ResourceLocation）");
        }
        Item item = BuiltInRegistries.ITEM.get(rl);
        if (item == null || item == Items.AIR) {
            throw new IllegalStateException(
                    "升级成本里的物品不存在：" + id
                    + "（若它来自其它模组，说明那个模组未加载）");
        }
        if (count <= 0) {
            throw new IllegalStateException(
                    "升级成本的数量必须 > 0：" + id + " x " + count);
        }
        return new ItemStack(item, count);
    }

    // ---- 查询 ---------------------------------------------------------------------------

    /** 全部节点（含 M2 预留），顺序即 GUI 显示顺序（M2-006 起与存档无关）。 */
    // ===================== 已废弃：数据相关查询（M2-020 第 5 步迁移）=====================
    //
    // 下面 6 个方法读的是 createNodes() 的**硬编码表**，已不是运行时真相：
    // 真正的有效升级树在 UpgradeTreeHolder 里（服务端）与 ClientTreeState（客户端）。
    //
    // 用户裁决：「保留旧 createNodes() 一段时间作为删除前的对照依据，
    //          但不能让它继续成为运行时回退路径。」
    // 所以：保留实现（对照/回归测试用），全体标 @Deprecated，且**已无生产调用方**
    // （2026-11-28 全局搜索确认 all/byId/size/indexOf/isLocked 的实际调用数均为 0）。
    //
    // 业务代码请改用：
    //   服务端 → dev.voidcore.upgrade.server.ServerUpgradeAccess
    //   客户端 → dev.voidcore.upgrade.client.ClientTreeState
    // =====================================================================================

    @Deprecated(since = "0.1.0", forRemoval = true)
    public static List<Upgrade> all() {
        return nodes();
    }

    /** 节点数量（GUI 列表规模；M2-006 起不再等于任何存档数组的长度）。 */
    @Deprecated(since = "0.1.0", forRemoval = true)
    public static int size() {
        return nodes().size();
    }

    /**
     * 节点 ID 的正式写法（{@code voidcore:xxx}），供存档与数据驱动层使用。
     *
     * <p>M2-006 新增：等级存档以这个完整 {@link ResourceLocation} 为键（见
     * {@code SAVE_MIGRATION_CONTRACT.md} §2.2），契约要求键写成 {@code namespace:path}。</p>
     *
     * <p>与 {@code VoidCore.id(String)} 用的是同一个命名空间（{@code VoidCore.MODID}），但这里走
     * {@code ResourceLocation.tryParse}，非法写法返回 {@code null} 而不是抛异常——本类多处把它当
     * 「查表键」用，抛异常会把「未知节点」这种正常输入变成崩溃。</p>
     *
     * <p>两种入参写法都接受：裸节点 id（{@code "bandwidth"}，也就是本类常量与 {@code Upgrade#id()}
     * 的形态，会先按 {@code Locale.ROOT} 小写再拼 {@code voidcore:}）；以及已带命名空间的正式写法
     * （{@code "voidcore:bandwidth"}，原样交给 {@code ResourceLocation.tryParse}）。
     * 无法构成合法 {@link ResourceLocation} 时（{@code null}、空串、路径含非法字符等）返回
     * {@code null}，调用方据此判空——本类内部的 {@link #levelOf} 与
     * {@link #isUnlocked(UpgradeLevels, String)} 都把 {@code null} 视作「0 级」。</p>
     */
    public static ResourceLocation idOf(String id) {
        if (id == null) {
            return null;
        }
        // 节点 id 在本类里一律小写无命名空间（"bandwidth" 等）；已带 namespace 的原样旁路，
        // 方便未来数据驱动层直接传 "voidcore:bandwidth" 这种正式写法。
        String path = id.toLowerCase(Locale.ROOT);
        return ResourceLocation.tryParse(path.indexOf(':') >= 0 ? path : VoidCore.MODID + ":" + path);
    }

    /** 按 id 查节点；未知 id 返回 {@code null}。 */
    @Deprecated(since = "0.1.0", forRemoval = true)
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

    /**
     * 节点下标（GUI 按钮 id 的过渡期定位）；未知 id 返回 -1。
     *
     * <p><b>过渡期桥</b>：M2-006 把存档从「下标」迁到「按 ID」（{@link UpgradeLevels}），
     * 但 GUI 按钮 id 仍在用下标。等数据驱动改造完成、按钮 id 换成 {@link #idOf} 的正式 ID 之后，
     * <b>本方法应删除</b>，改用 {@link #idOf(String)}——
     * 下标与节点顺序的耦合正是这次迁移要拆掉的东西。</p>
     */
    @Deprecated(since = "0.1.0", forRemoval = true)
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
    @Deprecated(since = "0.1.0", forRemoval = true)
    public static boolean isLocked(Upgrade upgrade) {
        if (upgrade == null) {
            return true;
        }
        return IDLE.equals(upgrade.id()) || MODULE.equals(upgrade.id());
    }

    /**
     * 该节点是否已解锁（= 等级 ≥ 1）；未知节点或等级不足返回 {@code false}。
     *
     * <p>M2-006：存档迁移，{@code int[] → UpgradeLevels}。</p>
     */
    public static boolean isUnlocked(UpgradeLevels levels, String id) {
        return levelOf(levels, id) >= 1;
    }

    /** 按 id 判锁定；未知 id 也视为锁定（升级入口不必先查节点表）。 */
    @Deprecated(since = "0.1.0", forRemoval = true)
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
     * <p>M2-006：存档迁移，{@code int[] → UpgradeLevels}。行为与旧数组版<b>逐字节等价</b>：
     * 旧版 {@code levels[idx]} 在数组为 {@code null} / 下标越界时取 0，新版 {@code levelOf} 在表为
     * {@code null} 或表里没有该 ID 时同样取 0——都是「查不到 = 0 级」，
     * 所以缺档、旧档迁移漏项、未知节点都不会让折算结果发生变化。</p>
     *
     * @param levels BE 的等级表（缺项即 0 级，可传 {@code null}）
     * @param base   原始 config 快照
     * @return 折算后的新 Params（不可变）
     */
    public static VoidCoreConfig.Params applyEffects(UpgradeLevels levels, VoidCoreConfig.Params base) {
        if (levels == null || base == null) {
            return base;
        }
        int contactLevel = levelOf(levels, CONTACT);
        if (contactLevel == 0) {
            // 没有 contact 等级：原样返回，连对象都不用新建。
            return base;
        }
        // ⚠ 这里曾经是「用 9 参兼容构造器逐字段重建 Params」，于是 2026-11-29 新增的
        // 6 个联系度参数（qReference / logBend / contactMax / riseMin / riseTicks / decayTicks）
        // 在买了 contact 升级之后【静默退回默认值】——编译器不报警，因为那个重载看起来完全合法。
        //
        // 现在用 derive：只写要改的那一个字段，其余自动带过去。
        // 「漏传」在结构上不可能再发生，以后加任何新参数也不用动本方法。
        final double gain = base.contactGainPerUnit * Math.pow(1.5D, contactLevel);
        return VoidCoreConfig.Params.derive(base, p -> p.contactGainPerUnit = gain);
    }

    /**
     * 取某节点的当前等级；表里没有该 ID（或 ID 非法 / 未知节点）返回 0。
     *
     * <p>M2-006：存档迁移，{@code int[] → UpgradeLevels}。旧版是「按下标取数组元素」，
     * 新版是「按 {@link #idOf} 转出的 {@link ResourceLocation} 查表」——等级与节点顺序解耦，
     * 这也是这次迁移的目的（{@code SAVE_MIGRATION_CONTRACT.md} §1）。</p>
     */
    public static int levelOf(UpgradeLevels levels, String id) {
        if (levels == null) {
            return 0;
        }
        ResourceLocation rl = idOf(id);
        if (rl == null) {
            return 0;
        }
        return levels.levelOf(rl);
    }
}
