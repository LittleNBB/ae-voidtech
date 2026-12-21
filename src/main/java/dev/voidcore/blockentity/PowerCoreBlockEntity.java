package dev.voidcore.blockentity;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.blockentity.grid.AENetworkedBlockEntity;
import appeng.core.definitions.AEItems;
import dev.voidcore.VoidCore;
import dev.voidcore.VoidCoreConfig;
import dev.voidcore.compat.ae2.CoreQuantumLink;
import dev.voidcore.compat.ae2.MeFeRouting;
import dev.voidcore.compat.ae2.MeItemRouting;
import dev.voidcore.logic.CoreProgression;
import dev.voidcore.logic.CrystalReturn;
import dev.voidcore.logic.ChannelQuotaAllocator;
import dev.voidcore.logic.FeRouting;
import dev.voidcore.logic.CoreMath;
import dev.voidcore.logic.Payments;
import dev.voidcore.logic.QuantumLinkState;
import dev.voidcore.logic.Upgrade;
import dev.voidcore.logic.UpgradeCost;
import dev.voidcore.logic.UpgradeLevels;
import dev.voidcore.logic.NodeIds;
import dev.voidcore.upgrade.UpgradeNode;
import dev.voidcore.upgrade.UpgradePlayerState;
import dev.voidcore.upgrade.UpgradePurchaseGate;
import dev.voidcore.upgrade.UpgradeTreeSnapshot;
import dev.voidcore.upgrade.UpgradeUnlockEvaluator;
import dev.voidcore.upgrade.server.ServerUpgradeAccess;
import dev.voidcore.modifier.CalculationContext;
import dev.voidcore.modifier.FactorContribution;
import dev.voidcore.modifier.ModifierCollector;
import dev.voidcore.registry.ModBlockEntities;
import dev.voidcore.registry.ModBlocks;
import dev.voidcore.registry.ModItems;
import dev.voidcore.structure.CentralSphere;
import dev.voidcore.structure.FormationState;
import dev.voidcore.structure.MatterConversionRing;
import dev.voidcore.structure.StructureBlueprint;
import dev.voidcore.structure.StructureCheck;
import dev.voidcore.structure.StructureConstruction;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.jetbrains.annotations.Nullable;

/**
 * 发电核心方块实体（PLAN §5.2 / §5.3 / §5.6 / §6.1 / §6.2 / §7.2）。
 *
 * <p>继承 AE2 的 {@link AENetworkedBlockEntity}（javap 实测：
 * {@code extends AEBaseBlockEntity implements IGridConnectedBlockEntity}），由此免费得到：</p>
 * <ul>
 *   <li>网格节点生命周期（{@code create/destroy/load/save}）——**不要**自己管（PLAN §6.1A 第 2 条）；</li>
 *   <li>{@code in-world node} 标记与 `"proxy"` 的 NBT 名（基类 {@code createMainNode()} 已设置）；</li>
 *   <li>{@code getMainNode()}（{@code final}），以及 {@code getItemFromBlockEntity()} 依赖
 *       “方块是 {@code AEBaseEntityBlock} 子类”（所以方块侧必须继承 AE 基类）。</li>
 * </ul>
 *
 * <p><b>职责分工</b>：公式在 {@link CoreMath}（纯函数，便于审阅与 M2 单测）；本类只做
 * “读 config → 调公式 → 写字段 → 输出能量 → 存档/同步”。**第 10 步（输出）在这里**，
 * 因为“AE 直出 / FE 缓冲”取决于网格与兼容卡状态（PLAN §5.6 / §6.5）。</p>
 *
 * <p><b>客户端不跑公式</b>：{@link #serverTick} 第一行就挡掉客户端；GUI 只读 ContainerData
 * （S6 由 C 环第二轮接线）。</p>
 */
public class PowerCoreBlockEntity extends AENetworkedBlockEntity {

    // ---- NBT 键（PLAN §7.2，键名固定，M2 迁移依赖它）--------------------------------------
    private static final String NBT_CONTACT = "contact";
    public static final String NBT_CORE_ID = "materialResonanceCoreId";
    public static final String NBT_CORE_ID_STATUS = "materialResonanceCoreIdStatus";
    private static final String CORE_ID_STATUS_INVALID = "invalid";

    public enum MaterialResonanceIdentityStatus {
        NEW,
        VALID,
        MIGRATED,
        INVALID
    }

    /**
     * 自动研究能力位所对应的升级节点 id。
     *
     * <p><b>为什么是一个「节点 id」而不是一个独立开关</b>：自动研究必须是玩家
     * 在升级树上主动买下的能力（见 {@code AutoResearch#isUnlocked}）。
     * 做成配置文件开关会让「谁打开了自动研究」在存档之外漂移 ——
     * 玩家会发现自己没买却已经在自动跑。</p>
     *
     * <h2>2026-12-04 裁决：从 {@code ae_extract} 改为专用节点</h2>
     * <p>此前这里指向 {@code ae_extract}（「虚空抽取：解锁从 ME 网络主动抽取」），
     * 那是一个<b>能力语义错误</b>：玩家花 40 钻石买「抽料」，结果自动研究也一起开了。
     * 他的购买意图与得到的东西不一致，而那条注释当时只写成「临时锚点」，
     * 掩盖了它其实是个产品缺陷。</p>
     *
     * <p>现在 {@code auto_research} 是独立节点（{@code gen_tree.py} 中有定义），
     * 而 {@code ae_extract} 恢复为纯粹的抽料节点 —— 两者互不牵连。</p>
     */
    private static final String AUTO_RESEARCH_NODE_ID = "auto_research";
    private static final String NBT_EMA = "ema";
    private static final String NBT_WASTE = "waste";
    /** 联系度下降的起始 tick；缺失或 -1 表示没有下降在进行（旧存档兼容）。 */
    private static final String NBT_CONTACT_DECAY_START = "contactDecayStart";
    /** 联系度下降的起点值；与 {@link #NBT_CONTACT_DECAY_START} 配对。 */
    private static final String NBT_CONTACT_DECAY_FROM = "contactDecayFrom";
    /**
     * 上一次真正吞噬的 tick（M2-061 的「吞噬间隔」节流用）。
     *
     * <p>{@code -1} = 从未吞噬过（新核心 / 旧存档）→ 下一个 tick 立即允许吞。</p>
     */
    private static final String NBT_LAST_CONSUME_TICK = "lastConsumeTick";
    private static final String NBT_MATTER_QUOTA_ROTATION = "matterQuotaRotation";
    /**
     * 旧格式等级键（M2-006 迁移前）：值是按下标排列的 {@code int[]}。
     *
     * <p>只为了「读旧档」与「写档时原样搬回去」而保留，新档不再产生它
     * （{@code docs/design/SAVE_MIGRATION_CONTRACT.md} §2.5）。新格式的键由 {@link UpgradeLevels} 自己管
     * （{@code "upg2"}），本类刻意不认识它 —— 键名与内层结构都属于那个类的职责。</p>
     */
    private static final String NBT_LEVELS_LEGACY = "upg";
    private static final String NBT_CARD = "card";
    private static final String NBT_FE = "fe";
    private static final String NBT_INPUT = "input";
    /**
     * 量子纠缠奇点槽（与外部 ME 网络配对用）。
     *
     * <p>旧存档没有这个键 → 读成空槽。<b>不要</b>给它一个会被当成「已填」的默认值：
     * 老玩家的核心不该凭空多出一个他们从没放进去的配对奇点。</p>
     */
    private static final String NBT_QUANTUM_SINGULARITY = "quantumSingularity";

    /**
     * 结晶账本的<b>单一复合键</b>（解锁位 / 余数 / 待入库 / 已投入四样都在里面）。
     *
     * <p><b>为什么必须是「一个复合键」而不是四个平铺键</b>：掉落表的
     * {@code minecraft:copy_custom_data} 按<b>路径</b>整块复制，{@code "op": "merge"} 对复合键
     * 是「逐子键并入」，只要这里是一个 CompoundTag，掉落表就只需一条 op。
     * 若四个字段平铺到根上，就得写四条 op，而且以后每加一个字段都要同步改 loot json ——
     * 那是一条只会在「玩家拆了方块发现进度没了」时才暴露的静默失败路径。</p>
     *
     * <p>子键名见 {@link CoreProgression#KEY_UNLOCKED} 等四个常量：
     * {@code unlocked} / {@code residue} / {@code pending} / {@code invested}。</p>
     */
    private static final String NBT_PROGRESSION = "progression";
    private static final String NBT_MATTER_INPUT_CONFIG = "matterInputConfig";
    // 旧存档里的 "pending" 键已废弃：核心不再存物质，读档时直接忽略（缺失/存在都不影响）。
    // M2-005 起 "sides"（六面 I/O 配置）同样废弃：面语义改成固定的「顶面进、四周出」，
    // 玩家不再配置，所以读档时忽略该键（不报错、不迁移、不删除）。

    /** 富矿标签（PLAN §5.2，默认空集，由数据包扩展；判定在 {@link #consumeFromInputSlot}）。 */
    public static final TagKey<Item> RICH_FUEL =
            TagKey.create(Registries.ITEM, VoidCore.id("rich_fuel"));

    /** 每 1 个普通物品折算的喂食单位（PLAN §5.2 的 {@code fuelUnit}；Slice 1 起 1 物品 = 1 单位 = 1 次吞噬）。 */
    private static final double FUEL_UNITS_PER_ITEM = 1.0D;

    /**
     * 富矿倍率（PLAN §5.2）：带 {@link #RICH_FUEL} 标签的物品，1 个折算
     * {@code FUEL_UNITS_PER_ITEM * RICH_FUEL_MULTIPLIER} 个喂食当量。
     *
     * <p><b>倍率只放大「当量」，不放大「吞吐」</b>：吞噬路径先把本 tick 的当量额度换算成
     * 「最多能吃几个物理物品」（{@code budget / unitsPerItem} 向下取整），再动槽里的物品，
     * 所以 {@code consumed} 永远 <= 吞吐上限。若改成「先吃满 budget 个物品再乘倍率」，
     * 富矿就变成绕过 {@code CoreMath.bandwidth} 的产能放大器，吞吐这条平衡红线直接失效。</p>
     */
    private static final double RICH_FUEL_MULTIPLIER = 5.0D;

    /**
     * 流体 / 化学品的换算比例（M2-001-C2，SIDE_CONFIG_DESIGN §2.4 三层输入解锁的结算口径）。
     *
     * <p><b>1 个物品当量 = 100 mB 流体 = 100 化学品单位</b>。选 100 的理由：</p>
     * <ul>
     *   <li>100 mB 是 1/10 桶，与 {@code 1 物品 = 1 单位} 一起凑成十进制整数比，
     *       吞吐上限（个/tick）乘 100 就是 mB/tick，**全程不需要除法取整**，
     *       不会出现「灌进去的流体因为浮点误差永远吞不完」；</li>
     *   <li>Mekanism 的化学品单位也以 100 为常用粒度（1 个富集物品常换 100~200 单位），
     *       100 与流体同数，三者可以用同一张兑换表审查；</li>
     *   <li>初始吞吐 1 个/tick 时，流体槽容量 = 100 mB、化学品槽 = 100 单位，都是很小的口径，
     *       管道灌满即停（§2.5「核心 = 容量等于吞吐上限的箱子」直接复用）。</li>
     * </ul>
     *
     * <p><b>为什么必须共用一份额度</b>：{@code consumed} 是 {@link CoreMath} 唯一的输入口径，
     * 若三条通道各自拿满吞吐，实际消耗就是吞吐的 3 倍，「灌不爆」与
     * 「同吞吐同联系输出一致」（{@code 规划.txt:296}）同时被破坏。</p>
     */
    public static final int MB_PER_ITEM = 100;

    /** “变化显著”阈值：低于这个量不去刷 {@code setChanged()}（PLAN §7，避免每 tick 落盘）。 */
    private static final double SIGNIFICANT = 1.0E-6D;

    /**
     * 一秒的 tick 数（MC 服务端固定 20 TPS）。
     *
     * <p><b>提取动机（P1-B2，纯可读性，值不变）</b>：本类有三处「每 20 tick 做一次」的周期任务
     * —— 孤儿诊断 + 自动研究 + 队列调度（{@link #tickServer()}）、落盘刷盘、诊断日志
     * —— 此前都是裸字面量 {@code 20} / {@code 20L}。三处必须同频是一个真实的设计约束
     * （{@code tickServer()} 的注释写明「与孤儿诊断保持同一频率，让『每 tick 干什么』
     * 只有一种节奏」），而裸字面量让这条约束只存在于注释里：改动其中一处不会有任何编译错误，
     * 也不会让任何测试变红。</p>
     *
     * <p>提取成命名常量后，「它们同频」变成结构事实 —— 想改节奏就必须改这个常量，
     * 从而一次改全三处，而不是留下两个 20 和一个 40。</p>
     *
     * <p><b>为什么不是 config 项</b>：见 {@code docs/research/FACTOR_CONFIGURABILITY_AUDIT.md}
     * §3 第 1 与第 9 条。改它不仅改变三个任务的频率，还会与「基础吞噬间隔
     * {@code ModifierCollector.BASE_INTERVAL_TICKS = 20t}」这个独立概念混淆
     * （后者是「多久吃一次」，属于手感基线）。把两个 20 合并成一个旋钮，正是审计里
     * 明令禁止的「用配置表达设计意图」。</p>
     */
    private static final int TICKS_PER_SECOND = 20;

    // ---- §5.3 状态变量（全部只在服务端写）-------------------------------------------------
    private double contact;
    private double emaRate;
    private double wasteAccum;

    /**
     * 下降进度：本次下降的起始 tick；{@code -1} = 没有下降在进行。
     *
     * <p><b>为什么要存它</b>：联系度下降是「从当前值重启完整 1000 秒的线性下降」，
     * 不是一个固定斜率。不记住起点，每 tick 都会重新以「当前值」为起点、
     * 从 elapsed=0 开始算，结果就是<b>永远降不完</b>（每 tick 只走 1/20000 的一小步，
     * 但起点也在变，二者抵消）。</p>
     *
     * <p>存档地址见 {@code NBT_CONTACT_DECAY_START}。</p>
     */
    private long contactDecayStartTick = -1L;

    /**
     * 上一次真正吞噬的 tick（M2-061）。{@code -1} = 从未吞噬。
     *
     * <p><b>为什么必须存档</b>：不存的话每次退出重进都会让「距离上次吞噬多久」
     * 重置，玩家可以靠反复重进把吞噬钉在最高频（间隔被永久清零）。
     * 这与 {@code contactDecayStartTick} 必须存档是同一类理由。</p>
     */
    private long lastConsumeTick = -1L;
    private int matterQuotaRotation;
    @Nullable
    private UUID materialResonanceCoreId = UUID.randomUUID();
    private MaterialResonanceIdentityStatus materialResonanceIdentityStatus =
            MaterialResonanceIdentityStatus.NEW;
    private boolean materialResonanceIdentityNeedsSave;

    /**
     * 本次下降起始时的联系度。与 {@link #contactDecayStartTick} 配对使用。
     *
     * <p>没有下降时为 0。存它是为了让「下降目标变了」时能<b>从原起点</b>重算，
     * 而不是从当前值重新开始 —— 后者会让频繁波动的供料把衰减永久拖住。</p>
     */
    private double contactDecayFrom;

    /** 本 tick 的目标联系度，仅供 GUI 诊断（不进存档）。 */
    private double lastTargetContact;

    /**
     * FE 缓冲（§5.7 / M2-001-B）。
     *
     * <p><b>内部精度必须是 {@code double}</b>（FE_OUTPUT_DESIGN §5.1 不变式 2）：
     * {@code economy.fePerAe} 可配成 2.5 这类非整数，若用 {@code int} 累加，
     * 每 tick 的小数部分都会被丢弃，缓冲永远攒不起来（2.5 AE→FE 每 tick 只进账 2）。
     * 取整只发生在 {@link FeEnergyHandler} 的 {@code int} 接口边界。</p>
     */
    private double feStored;

    /**
     * FE 缓冲的绝对上限（{@code double} 可表示范围的安全夹取）。
     *
     * <p>它不是玩法上限（那是 {@code economy.feBufferCapacity}），而是「不让坏值变成
     * {@code Infinity} / 溢出」的最后一道防线。见 {@link #setFeStoredExact}。</p>
     */
    private static final double MAX_FE_STORED = 1.0E18D;

    /** FE 能力门面（懒加载，见 {@link #getFeHandler()}）。不参与存档。 */
    private FeEnergyHandler feHandler;

    /**
     * 升级等级：节点 ID → 等级（M2-006：存档迁移，{@code int[] → UpgradeLevels}）。
     *
     * <p><b>为什么不再是数组</b>：旧的 {@code levels[]} 用下标当身份，只能追加在末尾，
     * 一重排节点就会把玩家已买的等级错位到别的节点上（见 {@code docs/design/SAVE_MIGRATION_CONTRACT.md} §1）。
     * 换成按 {@link ResourceLocation} 查表后，节点表怎么排序都不影响已存等级。</p>
     *
     * <p>未解锁的节点**不在表里**（不是存 0）：{@link UpgradeLevels#levelOf} 对缺项回 0，
     * 所以「查不到 = 0 级」是唯一口径。</p>
     */
    private UpgradeLevels levels = UpgradeLevels.empty();

    private MatterInputConfiguration matterInputConfiguration = MatterInputConfiguration.defaults();

    /**
     * 自动升级队列的调度容器（阶段 1 交付的纯 JDK 内核）。
     *
     * <p>它是<b>玩家的待办清单</b>，不含任何 AE2 / MC 类型。
     * 队列存在核心而非终端（{@code AUTO_UPGRADE_QUEUE_DESIGN.md} §8.1）：
     * 终端可能丢失、可能有多把、可能跨维度，而队列属于核心。</p>
     */
    private final dev.voidcore.upgrade.queue.UpgradeQueue upgradeQueue =
            new dev.voidcore.upgrade.queue.UpgradeQueue();

    /**
     * 活动合成单的登记表（阶段 2A 交付）。
     *
     * <p>它是「AE2 那边到底有没有一单在跑」的唯一真相来源，也是
     * 「取消要两段式」的载体。纯 JDK，可测。</p>
     */
    private final dev.voidcore.upgrade.queue.craft.CraftTicketRegistry craftTickets =
            new dev.voidcore.upgrade.queue.craft.CraftTicketRegistry();

    /**
     * 本地持久化产物缓冲区（阶段 2B）。
     *
     * <p>承接 ME 网络没能收下的合成产物。存在理由：AE2 的
     * {@code CraftingCpuLogic#pushItems} 忽略 {@code insertCraftedItems} 的返回值
     * 并照样完成任务，未插入部分会被丢弃且不重试。所以我们必须在那一次调用里接住。</p>
     */
    private final dev.voidcore.upgrade.queue.craft.CraftIngestBuffer ingestBuffer =
            new dev.voidcore.upgrade.queue.craft.CraftIngestBuffer();

    /**
     * AE2 合成请求方（阶段 2A 交付）。
     *
     * <p><b>必须在构造器里创建并 {@code addService} 注册</b>：已核验
     * {@code ManagedGridNode#addService} 在 {@code create()} 之后调用会直接抛
     * {@code IllegalStateException("The node has already been initialized")}
     * （{@code ManagedGridNode.java:316-332}），而 {@code create()} 发生在
     * {@code AENetworkedBlockEntity#onReady()} 里。生产范例
     * {@code ExportBusPart:84-88} / {@code InterfaceLogic:115} 也都在构造器注册。</p>
     *
     * <p>两个 {@code Supplier} 都指向本对象的实例方法，所以必须在构造器末尾
     * （所有字段初始化完之后）才创建它 —— 否则回调可能读到未初始化的字段。</p>
     */
    private final dev.voidcore.upgrade.queue.craft.CoreCraftingRequester craftingRequester;

    // ---- 管理命令的诊断访问器（阶段 2B-C）----------------------------------------------------
    //
    // 为什么给命令开这些「后门」而不是让命令自己去摸字段：
    // 命令必须能在**不改变任何状态**的前提下读到队列、合成单、缓冲区与门禁。
    // 直接暴露可变对象是最简单的写法，但那会让「inspect 是只读的」这条承诺
    // 只能靠纪律维持。这里全部返回**只读视图或纯查询结果**，
    // 且不提供任何 set 方法 —— 让「只读」变成类型层面的事实。
    //
    // 注意：这些方法只给 /voidcore queue 系列命令用。游戏逻辑不该走它们。

    /** 队列只读视图（命令诊断用）。{@link dev.voidcore.upgrade.queue.UpgradeQueue} 自身的方法都是只读或受控的。 */
    public dev.voidcore.upgrade.queue.UpgradeQueue upgradeQueueForDiagnostics() {
        return this.upgradeQueue;
    }

    /** 合成单登记表只读视图（命令诊断用）。 */
    public dev.voidcore.upgrade.queue.craft.CraftTicketRegistry craftTicketsForDiagnostics() {
        return this.craftTickets;
    }

    /** 产物缓冲区只读视图（命令诊断用）。 */
    public dev.voidcore.upgrade.queue.craft.CraftIngestBuffer ingestBufferForDiagnostics() {
        return this.ingestBuffer;
    }

    /**
     * 合成请求方（队列执行器用）。
     *
     * <p><b>为什么需要一个公开入口</b>：{@link dev.voidcore.upgrade.queue.QueueExecutor}
     * 是纯静态类，它拿到的只有 {@code PowerCoreBlockEntity}。真实提交的全部实现
     * （发起计算、复核、提交、退避）都在 requester 里 —— 让执行器自己去碰那些
     * 内部状态会立刻造出第二份真相。</p>
     *
     * <p><b>为什么它<b>不</b>叫 {@code craftingRequesterForDiagnostics}</b>：
     * 那个命名约定是「只读」。本方法返回的对象<b>会被真的用来发起合成</b>，
     * 所以刻意用一个不同的名字，避免有人照着命名习惯误以为它只读。</p>
     */
    public dev.voidcore.upgrade.queue.craft.CoreCraftingRequester craftingRequesterForQueue() {
        return this.craftingRequester;
    }

    /**
     * 合成提交门禁当前<b>是否真的允许提交</b>（命令诊断用）。
     *
     * <p>阶段 3 起这不是一个常量，而是三条真实条件的合取：
     * 没有活动单、产物缓冲区为空、本轮恢复已完成。三者任一不成立就是「不能提交」。</p>
     *
     * <p><b>为什么把「恢复已完成」也算进来</b>：它正是 {@code CraftSubmitGate}
     * 的第 ⑥ 条前置 —— 诊断显示的条件必须与真实判定同源，否则会出现
     * 「inspect 说门禁开着、实际却不提交」这种最难排查的状态。</p>
     */
    public boolean isSubmitGateOpen() {
        return this.craftTickets.canAcceptSubmission(this.ingestBuffer.isEmpty())
                && this.craftTickets.isRecoveryCompleted();
    }

    /**
     * 门禁未开的具体原因（命令诊断用）；全开时返回「已开启」。
     *
     * <p>把三条条件分别报出来：只说「关闭」会让玩家去猜，而这三条的修复动作
     * 完全不同（等回调 / 等缓冲区转存 / 等网格恢复）。</p>
     */
    public String submitGateStatus() {
        var reasons = new java.util.ArrayList<String>();
        if (this.craftTickets.hasActiveTicket()) {
            reasons.add("已有活动合成单");
        }
        if (!this.ingestBuffer.isEmpty()) {
            reasons.add("产物缓冲区非空（" + this.ingestBuffer.describe() + "）");
        }
        if (!this.craftTickets.isRecoveryCompleted()) {
            reasons.add("本轮恢复未完成");
        }
        return reasons.isEmpty() ? "开启" : "关闭（" + String.join(" / ", reasons) + "）";
    }

    /**
     * CraftingService 是否已在本核心的网格上注册（命令诊断用）。
     *
     * <p>它是孤儿诊断的第二条前提。为 true 说明 AE2 已经能通过
     * {@code getRequestedJobs()} 找到我们 —— 那是「恢复确实有机会生效」的前提。</p>
     */
    public boolean isCraftingServiceRegistered() {
        appeng.api.networking.IGrid grid = getMainNode().getGrid();
        if (grid == null) {
            return false;
        }
        try {
            // 能问到 service 且不为 null 即视为已注册。
            // grid.getCraftingService() 是 IGrid 的 default 方法（已核验），不会抛。
            return grid.getCraftingService() != null;
        } catch (RuntimeException e) {
            // 网格正在销毁等竞态：如实回答「没有」。
            return false;
        }
    }

    /**
     * 把某张合成单对应 link 的只读状态交给回调（命令诊断用）。
     *
     * <p>只调 {@code isDone/isCanceled/isStandalone} 三个纯 getter，
     * <b>不触发任何 AE2 状态变更</b> —— {@code inspect} 必须是只读的。</p>
     *
     * <p>若该 craftId 没有 link 对象，回调收到 {@code link=<none>}：
     * 那本身就是重要信息（说明这条单在运行期无数据可探测）。</p>
     */
    public void describeEmptyLinkState(java.util.UUID craftId,
                                       java.util.function.BiConsumer<String, String> sink) {
        if (craftId == null || sink == null) {
            return;
        }
        this.craftingRequester.describeLinkStateForDiagnostics(craftId, sink);
    }

    /**
     * 重新探测合成单状态（{@code /voidcore queue retry-recovery}）。
     *
     * <p>委托给 requester；能力边界全在那边注释里（它是探测，不是恢复）。</p>
     */
    public dev.voidcore.upgrade.queue.craft.RetryResult retryCraftRecovery() {
        return this.craftingRequester.retryRecovery();
    }

    /**
     * 人工解除孤儿隔离（{@code /voidcore queue acknowledge-orphan}）。
     *
     * <p>只做转发，<b>不做任何额外的状态判断</b>：判定必须在命令层
     * （它要给出「为什么拒绝」的具体原因），而真正的状态校验在
     * {@link dev.voidcore.upgrade.queue.craft.CraftTicketRegistry#acknowledgeOrphan}
     * 里再做一次 —— 两道都要有，因为命令层与注册表层之间可能隔了几行代码。</p>
     *
     * @return 被解除的单；不是孤儿 / 不存在时返回 {@code null}
     */
    public dev.voidcore.upgrade.queue.craft.CraftTicket acknowledgeCraftOrphan(java.util.UUID craftId) {
        dev.voidcore.upgrade.queue.craft.CraftTicket removed =
                this.craftTickets.acknowledgeOrphan(craftId);
        if (removed != null) {
            // 摘掉对应 link 对象，避免它继续出现在 getRequestedJobs() 里
            // 被 AE2 重新挂接（那会让一个已被人工放弃的单「复活」）。
            this.craftingRequester.forgetLink(craftId);

            // ---- 队列侧收尾：人工解除孤儿同样要放行被标记的队列项 ----
            //
            // 【为什么这条路径不能漏】玩家删一个正在合成的项 → 我们标记「待移除」
            // → 那张单卡成孤儿 → 玩家用 acknowledge-orphan 确认放弃。
            // 若这里不收尾，队列项会停在「待移除」状态，而活动槽已经空了 ——
            // 于是它既不在合成、也删不掉，只能开存档改 NBT。
            //
            // 【为什么用 confirmRemoval 而不是 remove】
            // 玩家当初的意图是「删掉它」，而它此刻正被标记为待移除；
            // confirmRemoval 正好表达「那条意图现在可以兑现了」。
            // 若玩家从没要求删除，isPendingRemoval 为 false，这里什么都不做。
            if (this.upgradeQueue.isPendingRemoval(removed.nodeId())) {
                this.upgradeQueue.confirmRemoval(removed.nodeId());
                VoidCore.LOGGER.debug(
                        "[voidcore] 孤儿单被人工解除，同时把队列项 {} 移出队列", removed.nodeId());
            }
            setChanged();
        }
        return removed;
    }

    /**
     * 读档时发现旧格式等级（{@code "upg"} 的 {@code int[]}）就原样记下，写档时再搬回去
     * （M2-006，契约 §2.4「迁移后保留旧键不删」）。
     *
     * <p><b>为什么存 {@code int[]} 而不是迁移后的表、也不按迁移结果重写这个键</b>：
     * 契约 §2.5 要求「只写 upg2，不再写 upg（新档不产生旧格式）」。若每次写档都按当前等级
     * 回填 {@code "upg"}，等于让旧格式成为**第二个活的真值来源**，还要把 ID 反查回下标 ——
     * 那正是这次迁移要拆掉的耦合。所以这里只做「字节级保管」：读进来什么样，写回去什么样，
     * 新档（没有旧键）则一个字节都不产生。</p>
     *
     * <p>代价是旧键会停在迁移那一刻的值：玩家迁移后新买的等级不会进旧键。这是刻意的取舍 ——
     * 旧键只是「降级回旧版本别崩、别清零」的兜底，不是权威数据；权威数据只有 {@code "upg2"}。</p>
     *
     * <p>{@code null} = 本存档没有旧格式键，写档时不产生 {@code "upg"}。</p>
     */
    @Nullable
    private int[] legacyLevels;

    // ---- 结晶返还与编织进度（账本四件套 + 一个运行期退避）---------------------------------
    //
    // 这四个字段是**同一个账本的四列**，落盘时整块写进 NBT_PROGRESSION 那个复合键。
    // 之所以拆成四个 Java 字段而不是一直持有 CoreProgression 实例：
    // BE 的字段是「当前真值」，而 CoreProgression 是不可变的中间层 —— 每 tick 构造、
    // 算完再写回。持有实例会让「谁来 set」变成两处真相。

    /** 结晶返还是否已永久解锁（新进度首次达到25%联系度后置真，永不回落）。 */
    private boolean crystalReturnUnlocked;

    /** 「百分之一颗」的余数，{@code [0, 99]}；只在 {@link CoreProgression#withSettlement} 里推进。 */
    private int crystalResidueHundredths;

    /** 已发出但还没进 ME / 还没被玩家领取的结晶数（恒 {@code >= 0}，饱和到 long 上界）。 */
    private long pendingCrystals;

    /** 已投入虚境编织环的结晶数（满进度门槛见 {@link VoidCoreConfig.Params#weavingFullProgressCost}）。 */
    private int weavingInvested;

    /**
     * 下一次尝试把待入库结晶写进 ME 的 game time。
     *
     * <p><b>不落盘</b>：它是纯粹的运行期事实（「我上次打网络是什么时候失败了」）。
     * 落盘会在重启后让核心白等最多一秒才能入库，而那一秒没有任何语义。</p>
     *
     * <p>退避是 20 tick（1 秒）：每 tick 都去撞一个已知装满/离线的网络，
     * 只会把热路径变成 20 次/秒的无效查询。</p>
     */
    private long nextCrystalInsertTick;

    // ---- 只用于显示/同步的派生值（每 tick 刷新，不单独存档）--------------------------------
    private double lastAePerTick;
    private double lastBandwidth;
    private double lastSpeedRatio;
    private long tickCounter;

    // ---- 多方块结构状态（2026-12-05，运行时临时状态，**不存档**）-----------------------------
    //
    // 这一组字段刻意**不进 NBT**：结构是否成型完全由世界里的方块决定，是可重新推导的事实。
    // 把它落盘会制造第二个真相 —— 存档说「成型」而方块已被拆掉时，谁对？这里的选择是
    // 「只知道世界」：读档后一律从 CHECKING 开始，第一次扫描就能收敛。
    //
    // 同理也**不**调 setChanged()/网络同步：本类是 AE2 的 BlockEntity，setChanged 会触发落盘，
    // 而结构状态每 20 tick 变一次、且菜单是自己轮询的（见 PowerCoreMenu 的 ContainerData）。
    // 为一份读档即失效的派生值反复写盘，只会让区块被无谓标脏。

    /**
     * 中央球体的最近一次检查结果。
     *
     * <p>初值 {@link StructureCheck#of(FormationState#CHECKING)}：还没扫过。用 CHECKING 而不是
     * LOCKED/MISSING_BLOCK 作初值，是因为「不知道」与「确定没有」在 UI 上是两句话 ——
     * 前者会在一秒内自解，后者会误导玩家去拆/建方块。</p>
     */
    private StructureCheck sphereCheck = StructureCheck.of(FormationState.CHECKING);

    /**
     * 物质转换环的最近一次检查结果。语义同上。
     *
     * <p>球体未成型时这里存的是 {@link FormationState#NEEDS_SPHERE}（球体是环的前提），
     * 而不是「环没成型」—— 两者对玩家的下一步动作不同。</p>
     */
    private StructureCheck ringCheck = StructureCheck.of(FormationState.CHECKING);

    /**
     * 已发现的物质转化端口坐标（运行时派生值，不存档）。
     *
     * <p>仅在球体与物质转换环都成型时由 {@link #scanRing()} 从蓝图的可选衬板格位里
     * 重新发现首个有效端口并缓存；{@link #hasMatterPort()} 在每次运行时访问前重验
     * 结构、区块与端口方块仍在，任一失效即清空，允许下一次扫环重新发现。
     * 多端口只当一个布尔入口。</p>
     */
    @Nullable
    private BlockPos matterPortPosition;

    /**
     * 虚境编织环的最近一次检查结果。语义同 {@link #ringCheck}。
     *
     * <p>它与物质转换环是<b>两份独立的结论</b>，不是同一条链上的两级：两个环各自整环成立
     * 才各自算数，谁先建好都不影响另一个的判定（共享格位是同一批方块，会被两个蓝图
     * 各自比对一次，任一方拆掉共享格位就双方一起失效 —— 那正是共享硬件应有的语义）。</p>
     *
     * <p>初值 {@link FormationState#CHECKING}：还没扫过。同样<b>不存档</b>（见本组字段的说明）。</p>
     */
    private StructureCheck weavingRingCheck = StructureCheck.of(FormationState.CHECKING);

    /**
     * 最近一次球体检查用的旋转（环的配向由它唯一确定）。
     *
     * <p>{@link Rotation#NONE} 是「还不知道」的占位。存在这里而不是每次从世界读，
     * 是为了让 {@link #getSphereRotation()} 在扫描间隙也返回一致的值，
     * 且保证「环用哪个旋转检查的」与「球体记录的旋转」永远是同一个数。</p>
     */
    private Rotation sphereRotation = Rotation.NONE;

    /** 球心空洞的开场时刻。-1 表示未成型。由结构检测结果派生，仅同步给渲染端。 */
    private long voidApertureOpenedAt = -1L;

    /**
     * 下一次结构扫描的 game time。
     *
     * <p><b>为什么是每个 BE 自己的计数而不是全局的 {@code gameTime % 20}</b>：
     * 若所有核心都在 {@code gameTime % 20 == 0} 那一刻扫描，同 tick 内会叠加 N 次全结构遍历
     * （每个球体约上千方块，环更大）。错峰到「各自每 20 tick 一次」后，单 tick 的峰值
     * 降到 1/N，而每个结构的刷新频率不变。这也是「不增加全局监听器/区块票据」的配套选择。</p>
     *
     * <p>{@code Long.MIN_VALUE} = 从未扫描过 → 首次服务端 tick 立即扫一次。</p>
     */
    private long nextStructureScanTick = Long.MIN_VALUE;

    /**
     * 首轮排期用的相位偏移（{@code 0..19}），由方块坐标决定，只算一次。
     *
     * <p><b>为什么需要它</b>：光有 {@link #nextStructureScanTick} 还不够 ——
     * 「放在同一 tick 加载」的一批核心（例如玩家飞到一片基地区域，一次加载 3 个核心的区块，
     * 或服务器重启时整片区域同 tick 上线）会在同一 game time 上完成首次扫描，
     * 于是之后每 20 tick 仍然<b>一起</b>扫描，错峰完全失效。「每个核心里存一个 next」这件事
     * 只在「首扫时刻本来就不同」时才等于错峰。</p>
     *
     * <p>用坐标散列取相位是刻意的：它把「同时上线」拆成最多 20 个不同的相位槽，
     * 且不需要任何全局注册表（不引入全局状态，也就没有跨存档/跨维度的清理问题）。</p>
     *
     * <p>{@code Integer.MIN_VALUE} = 还没算过（首次扫描时才需要，因为那时 {@code worldPosition}
     * 一定已就绪）。此后固定 20 tick 周期，<b>不再</b>重复加这个偏移 —— 否则周期会变成
     * {@code 20 + phase}，既不是设计值，也会让不同核心以不同频率刷新。</p>
     */
    private int structureScanPhase = Integer.MIN_VALUE;

    /** 兼容卡槽（PLAN §6.5）。**不**注册 {@code Capabilities.ItemHandler} → 外部无法自动化塞卡。 */
    private final ItemStackHandler cardHandler;

    /**
     * 量子纠缠奇点槽（与外部 ME 网络的配对件）。
     *
     * <p><b>不注册任何 capability</b>：这个槽是「玩家亲自把配对件放进核心」这件事的
     * 物质载体，一旦开放给管道/漏斗自动化，任何人（包括敌对玩家）都能远程把别的
     * 频率塞进来，等于抢走核心所在的网络 —— 与兼容卡槽同一个理由。</p>
     *
     * <p>谓词用 {@link PowerCoreBlockEntity#isQuantumSingularity} 而不是就地写物品判断：
     * 判定口径只允许有一个真相，菜单/预览/连接逻辑都从这里取。</p>
     */
    private final ItemStackHandler quantumSingularityHandler;

    /**
     * 与外部 ME 网络的连接（真实连接，非状态展示）。
     *
     * <p>在构造器里、槽之后赋值：它读槽，而内联初始化会在构造器体之前跑完，
     * 那时槽还是 null。</p>
     */
    private final CoreQuantumLink quantumLink;

    /**
     * 多方块建造流程（另一个 worker 的引擎，本类只负责驱动与取消）。
     *
     * <p>引擎需要宿主来读结构状态、标记方块更新，但它不持有 BE 的生命周期 ——
     * 生命周期归本类管（见 {@link #setRemoved()} / {@link #onChunkUnloaded()}）。
     * 行为与输入全在 {@code StructureConstruction} 里，本类不重复实现。</p>
     *
     * <p>构造器里赋值，与 {@link #quantumLink} 同理：宿主对象交给引擎时，
     * 本对象的字段必须已经初始化完毕。</p>
     */
    private final StructureConstruction construction;

    /**
     * 输入槽（Slice 1）：容量 = 当前吞吐上限（整数）。管道推入，核心每 tick 吞掉，物品永久消失。
     *
     * <p>核心**不存物质**（AD 裁决）：这里的槽只是“漏斗口”，不是缓冲；每 tick 开头就被取空，
     * 最多滞留一 tick。塞不进（= 超过吞吐上限）就拒收，由管道改天再来。</p>
     */
    private final ItemStackHandler inputHandler;

    /**
     * 输入槽的**对外只进门面**（M2-001-C1 补漏）：只允许 {@code insertItem}，{@code extractItem} 恒返回空。
     *
     * <p>为什么不能让外部拿到 {@link #inputHandler} 本体：任何接到 INPUT 面的漏斗/管道
     * 都能调 {@code extractItem} 把刚喂进去的燃料吸回来。那既让"投入即献祭"的语义失效，
     * 也能被用来刷物品（喂→涨联系度→吸回来）。核心自身的吞噬走本体，不受此限制。</p>
     */
    private final net.neoforged.neoforge.items.IItemHandler inputView;

    /**
     * 流体输入槽（M2-001-C2 / §2.4 第 2 层）。懒加载：只有 {@code fluid_input} 解锁后
     * 才会被能力 provider 访问；未解锁时连对象都不必建。
     */
    private FluidInputHandler fluidHandler;

    /**
     * 化学品输入槽（M2-001-C2 / §2.4 第 3 层）。类型是**中立端口** {@link ChemicalInputPort}，
     * 真实实现住在 {@code compat.mekanism} 包里，且只有装了 Mekanism 才会被赋值 ——
     * 主代码因此永远不引用 Mekanism 的类（AD-7 类隔离红线）。
     */
    private ChemicalInputPort chemicalPort;

    public PowerCoreBlockEntity(BlockPos pos, BlockState state) {
        // 注意：ModBlockEntities 用的是 2 参构造引用 PowerCoreBlockEntity::new —— 这个签名不要改。
        super(ModBlockEntities.POWER_CORE.get(), pos, state);

        this.cardHandler = new ItemStackHandler(1) {
            @Override
            public boolean isItemValid(int slot, ItemStack stack) {
                return stack.is(ModItems.VOID_COMPAT_CARD.get());
            }

            @Override
            protected void onContentsChanged(int slot) {
                PowerCoreBlockEntity.this.onCardChanged();
            }
        };

        // 量子奇点槽：容量 1（一个核心只对一条外部 ME 网络），且**只**认配对件本身。
        // 「未配对的奇点」也允许放进来：那是玩家手里刚拿到、还没经过末影珍珠爆炸的东西，
        // 核心要能把它收下并显示「未配对」，而不是让它卡在手上无法理解为什么塞不进去。
        // 真正的配对判定在 CoreQuantumLink（要求 ENTANGLED_SINGULARITY_ID > 0）。
        this.quantumSingularityHandler = new ItemStackHandler(1) {
            @Override
            public boolean isItemValid(int slot, ItemStack stack) {
                return isQuantumSingularity(stack);
            }

            /** 频率是物品的身份：限定 1 个，任何堆叠都会把两张不同的配对件抹成一张。 */
            @Override
            public int getSlotLimit(int slot) {
                return 1;
            }

            @Override
            protected void onContentsChanged(int slot) {
                PowerCoreBlockEntity.this.onQuantumSingularityChanged();
            }
        };

        // 两个协作者必须在构造器体里建，不能写成字段内联初始化：
        // 它们都吃 this（连接要读槽、引擎要读结构），而内联初始化跑在构造器体之前，
        // 那时槽与升级等级这些字段还是 null。
        this.quantumLink = new CoreQuantumLink(this);
        this.construction = new StructureConstruction(new StructureConstruction.Host() {
            @Override public BlockPos corePos() { return PowerCoreBlockEntity.this.worldPosition; }
            @Override public net.minecraft.server.level.ServerLevel serverLevel() {
                return PowerCoreBlockEntity.this.level instanceof net.minecraft.server.level.ServerLevel serverLevel
                        && !PowerCoreBlockEntity.this.isRemoved() ? serverLevel : null;
            }
            @Override public int eraRank() { return PowerCoreBlockEntity.this.currentEraRank(); }
            @Override public appeng.api.storage.MEStorage onlineMeStorage() {
                PowerCoreBlockEntity core = PowerCoreBlockEntity.this;
                if (core.isRemoved() || !core.isOnline()) return null;
                appeng.api.networking.IGrid grid = core.getMainNode().getGrid();
                return grid == null ? null : grid.getStorageService().getInventory();
            }
            @Override public StructureCheck sphereFormation() { return PowerCoreBlockEntity.this.getSphereFormation(); }
            @Override public Rotation sphereRotation() { return PowerCoreBlockEntity.this.getSphereRotation(); }
        });

        this.inputHandler = new ItemStackHandler(1) {
            /**
             * 容量 = **单次吞噬批次**（floor，至少 1）。
             *
             * <p>Phase 0 / R3：这里曾经用 {@code throughputPerTick()}（个/tick，默认 1），
             * 而一次结算要吞 {@code batch}（个/次，默认 20）⇒ 槽永远装不满一批，
             * 每次只能吞到 1 个，实际速率恒为设计值的 1/20。
             * 现在按 batch 算，保证「管道能推进来一整批」。</p>
             */
            @Override
            public int getSlotLimit(int slot) {
                if (!PowerCoreBlockEntity.this.matterItemInputOpen()) {
                    return 0;
                }
                return Math.max(1, (int) Math.floor(currentBatch()));
            }

            /** 工具类物品不当燃料（兼容卡）。 */
            @Override
            public boolean isItemValid(int slot, ItemStack stack) {
                int eraRank = PowerCoreBlockEntity.this.matterEraRank();
                return !stack.is(ModItems.VOID_COMPAT_CARD.get())
                        && !stack.is(ModItems.MATTER_CONVERSION_PORT.get())
                        && PowerCoreBlockEntity.this.matterItemStackAllowed(stack, eraRank);
            }

            @Override
            protected void onContentsChanged(int slot) {
                PowerCoreBlockEntity.this.setChanged();
            }
        };

        // 对外只读/只进的门面：管道可以 insertItem，但不能 extractItem 把燃料偷回去。
        // 没有这个包装的话，任何接到 INPUT 面的漏斗/管道都能反抽，玩家可以把喂进去的
        // 燃料再吸出来 —— 既是物品复制隐患（配合"喂养涨联系度"），也让"投入即献祭"
        // 的语义失效。核心内部吞噬走 inputHandler 本体，不受此限制。
        this.inputView = new net.neoforged.neoforge.items.wrapper.ForwardingItemHandler(this.inputHandler) {
            @Override
            public ItemStack extractItem(int slot, int amount, boolean simulate) {
                return ItemStack.EMPTY;   // 外部永远抽不出东西
            }

            @Override
            public int getSlotLimit(int slot) {
                return PowerCoreBlockEntity.this.inputHandler.getSlotLimit(slot);
            }
        };

        // PLAN §6.1A 第 1 条：不自耗电；清空 flag → 不要求频道（发电设备像能量接受器）。
        // 若 D 环编译失败于空参 setFlags()，删除该调用即可（默认即无 flag），行为不变。
        getMainNode().setIdlePowerUsage(0.0D).setFlags();

        // ---- 阶段 2A / 3：注册 AE2 合成请求方 ----
        //
        // 【时机是硬约束，不能挪到 onReady()】
        // ManagedGridNode#addService 在 create() 之后调用会抛 IllegalStateException
        // （ManagedGridNode.java:316-332 的 getInitData() 检查），而 create() 发生在
        // 基类 AENetworkedBlockEntity#onReady() 里。所以只能在这里 —— 构造器末尾。
        //
        // 【阶段 3：全部外部事实收进 CraftEnvironment】
        // 复核（CraftSubmitGate）需要的每个事实都对应 CraftEnvironment 的一个方法，
        // 于是 requester 不必认识本 BE 的任何细节。那些方法都必须在**调用时**
        // 读当下的值（不能缓存），所以这里传的是一个只持有 this 的无状态对象。
        this.craftingRequester = new dev.voidcore.upgrade.queue.craft.CoreCraftingRequester(
                this.craftTickets,
                this.ingestBuffer,
                new PowerCoreCraftEnvironment(this),
                // 合成单到终局 → 队列侧收尾。
                //
                // 这是「执行中删除保护」的第二段：玩家删一个正在合成的项时只能标记
                // 「待移除」，真正能删的时刻是 AE2 给出权威结论的那一刻，即这里。
                //
                // 无条件的 confirmRemoval 是安全的：它对「没被标记的 id」什么都不做
                // （见 UpgradeQueue#confirmRemoval 的注释），所以正常完成的项、
                // 以及玩家根本没删过的项都不会受影响。
                this::onCraftTicketTerminal);
        getMainNode().addService(
                appeng.api.networking.crafting.ICraftingRequester.class, this.craftingRequester);
    }

    /**
     * 合成单到终局时的队列收尾：把玩家此前标记「待移除」的队列项真正删掉。
     *
     * <h2>为什么这个方法只做一件事</h2>
     * <p>它由 AE2 的回调链驱动（{@code jobStateChange} → 本方法），
     * 而那条链上的状态推进已经由 {@code CraftTicketRegistry} 处理完了。
     * 在这里再做任何「顺手」的事（例如改等级、扣料、重排队列）都会让
     * 「一次回调引发多处副作用」，而回调是可能重复送达的。</p>
     *
     * <h2>为什么 confirmRemoval 是无条件调用的</h2>
     * <p>{@code confirmRemoval} 内部只在 {@code pendingRemoval} 含该 id 时才真删
     * （见 {@link dev.voidcore.upgrade.queue.UpgradeQueue#confirmRemoval}），
     * 所以「没被标记」的项绝不受影响。反过来，若在这里先判 {@code isPendingRemoval}
     * 再调，就等于把那条保护抄了第二遍 —— 两份判断迟早不一致。</p>
     *
     * <h2>为什么 nodeId 可能是 null</h2>
     * <p>重复送达的回调、以及「单已被 retire 之后又收到一次」的场景都会查不到 nodeId。
     * 那不是错误，什么都不做即可。</p>
     */
    private void onCraftTicketTerminal(@Nullable String nodeId) {
        if (nodeId == null || nodeId.isBlank()) {
            return;
        }
        if (!this.upgradeQueue.isPendingRemoval(nodeId)) {
            // 绝大多数情况走这里：这一项没人要求删除，正常结束。
            // 不记日志 —— 每次合成完成都刷一行「无需收尾」只是噪音。
            return;
        }
        this.upgradeQueue.confirmRemoval(nodeId);
        // 队列存在 BE 里，删除必须落盘（否则重启后被标记的项会回来）。
        setChanged();
        VoidCore.LOGGER.debug(
                "[voidcore] 合成结束，已按玩家先前的请求把队列项 {} 移出队列", nodeId);
    }

    // ---- tick（§5.3 第 1–9 步 + §5.6 第 10 步）--------------------------------------------

    /**
     * 服务端 ticker（由 {@code AEBaseEntityBlock#setBlockEntity(..., null, PowerCoreBlockEntity::serverTick)}
     * 注入，PLAN §6.1B / §6.2）。签名必须是
     * {@code (Level, BlockPos, BlockState, PowerCoreBlockEntity) -> void}。
     */
    public static void serverTick(Level level, BlockPos pos, BlockState state, PowerCoreBlockEntity core) {
        // 客户端不跑公式（§5.3 状态只在服务端推进）。
        if (level.isClientSide()) {
            return;
        }
        core.tickServer();
    }

    // ---- 多方块结构：检查与缓存（2026-12-05） -------------------------------------------------

    /**
     * 结构扫描的周期（tick）。与 {@link #TICKS_PER_SECOND} 同值但<b>语义不同</b>，
     * 所以单独命名：那是「一秒」这个协议常量，这是「结构多快能反映一次世界变化」。
     */
    private static final int STRUCTURE_SCAN_INTERVAL_TICKS = 20;

    /**
     * 允许检查多方块结构的最低时代等级。
     *
     * <p>时代Ⅱ 的入口节点就是「解锁模块化多方块」的开始节点（ROADMAP D10），
     * 所以结构检测卡在 {@code currentEraRank() >= 2}：时代Ⅰ 的玩家连检测都不跑，
     * 免得为一件他还没解锁的机制付出扫描成本。</p>
     *
     * <p><b>判据是「已购买的入口」而不是「玩家手上有多少个方块」</b>：后者能被
     * 提前摆成一个「假球体」骗出加成。</p>
     */
    private static final int MULTIBLOCK_MIN_ERA_RANK = 2;

    /**
     * 结构检查的入口（每 tick 调一次，内部自己节流）。
     *
     * <h2>顺序：先排期，再查时代，最后才扫</h2>
     * <p>时代不足时直接落到 {@link FormationState#LOCKED} 并<b>不扫描任何方块</b>：
     * 这是「未解锁」与「建错了」的区分。若在未解锁时还去扫，玩家会看到一堆
     * {@code MISSING_BLOCK} —— 那是在催他去补方块，而他其实还买不到那个时代。</p>
     *
     * <h2>错峰</h2>
     * <p>每个核心自己记 {@link #nextStructureScanTick} 与 {@link #structureScanPhase}，
     * 因此不同核心的扫描落在不同 tick 上（见那两个字段的注释）。首次服务端 tick 一定扫一次
     * —— 否则玩家重进世界后要等最多一秒才能看到结构状态，而这一秒里
     * {@link #activeModuleContributions()} 会是空的，表现为「刚重进时产能掉一截又涨回来」。</p>
     */
    private void tickStructure() {
        if (this.level == null) {
            return;
        }
        long now = this.level.getGameTime();

        // ① 节流：未到点就先做「已成型结构的失载检测」，再返回。
        //
        // 为什么失载检测**不能**等到下一次完整扫描：扫描是 20 tick 一次，而区块卸载
        // 之后的 getBlockState 会返回空气/加载中状态，若这段时间里还在按「已成型」发加成，
        // 玩家就能靠把区块挤出去白嫖一秒钟的结构收益。所以每个 tick 都要问一次
        // 「我上次认定的那批区块还在吗」—— 那句问话只看区块票据，不遍历方块。
        if (now < this.nextStructureScanTick) {
            verifyLoadedChunks();
            return;
        }

        // ② 排下一次。**周期恒为 20 tick**，相位只在首扫后的那一次补上：
        //
        //   首扫（phase == MIN_VALUE）：立即扫，并把下一次推到 now + 20 + phase（0..19），
        //     于是同 tick 一起上线的多个核心，之后分别落在不同的 tick 上；
        //   之后：next = now + 20 —— 周期严格 20，相位差从此保持不变。
        //
        // 为什么不把相位每次都加上：那会让周期变成 20 + phase（19 个核心变 39 tick 一次），
        // 刷新频率就不是设计值了。也不做「对齐到 gameTime % 20」——那正是要把它们错开的东西。
        //
        // 排期必须在时代门禁**之前**完成：否则时代未达时 next 永远停在 MIN_VALUE，
        // 每个 tick 都会重算一遍 era（遍历整棵升级树 + 构造等级映射），
        // 而「未解锁」恰恰是最常见、最长久的那个状态。
        int delay = STRUCTURE_SCAN_INTERVAL_TICKS;
        if (this.structureScanPhase == Integer.MIN_VALUE) {
            // 坐标散列取相位：把「同时上线」拆成最多 20 个相位槽，且不需要任何全局注册表。
            this.structureScanPhase = Math.floorMod(
                    this.worldPosition.getX() * 31 + this.worldPosition.getZ(),
                    STRUCTURE_SCAN_INTERVAL_TICKS);
            delay += this.structureScanPhase;
        }
        this.nextStructureScanTick = now + delay;

        // ③ 时代门禁：未达 Era II 一律 LOCKED，且**不扫描任何方块**。
        if (this.currentEraRank() < MULTIBLOCK_MIN_ERA_RANK) {
            this.sphereCheck = StructureCheck.of(FormationState.LOCKED);
            this.ringCheck = StructureCheck.of(FormationState.LOCKED);
            this.weavingRingCheck = StructureCheck.of(FormationState.LOCKED);
            this.sphereRotation = Rotation.NONE;
            return;
        }

        // ④ 完整扫描：球体优先，因为两个环的配向都由球体决定。
        scanSphere();
        // ⑤ 环：只有球体成型时才检查（否则报 NEEDS_SPHERE，且**不**做定点检查）。
        if (this.sphereCheck.formed()) {
            scanRing();
            // ⑥ 虚境编织环：排在**物质转换环之后**，用的仍是球体的配向。
            //    顺序不是随便排的：两者共享 147 格硬件，先判转换环能让「共享格位坏了」
            //    这类问题先在玩家更熟悉的那个环上暴露出来，编织环的结论只描述它自己。
            scanWeavingRing();
        } else {
            this.ringCheck = StructureCheck.of(FormationState.NEEDS_SPHERE);
            this.weavingRingCheck = StructureCheck.of(FormationState.NEEDS_SPHERE);
        }
    }
    /**
     * 检查中央球体。
     *
     * <p>传入的 {@code preferred} 是上一次记录的旋转：球体若已成型，保持同一配向可以避免
     * 「只要有两个对称配向就来回跳」。{@link CentralSphere#inspect} 会在球体本身对称、
     * 多个配向都成立时按这个偏好选一个，从而让结果稳定可复现。</p>
     *
     * <p>结果里的 {@code rotation()} <b>永远</b>写回 {@link #sphereRotation}（即便这次没成型）：
     * 它表达的是「这次检查采用的配向」，环必须用同一个数去算控制器位置。
     * 若只在成型时写，环就会拿上一次的旧旋转去检查一个已经被拆掉的球体。</p>
     */
    private void scanSphere() {
        CentralSphere.Result result = CentralSphere.inspect(
                serverLevel(), this.worldPosition, this.sphereRotation);
        this.sphereCheck = result.check();
        this.sphereRotation = result.rotation();
    }

    /**
     * 检查物质转换环。
     *
     * <p>用 {@link #sphereRotation} 而不是「自己再猜一次配向」：环的控制器位置是
     * {@code corePos + 旋转(固定偏移)}，与球体共用同一个旋转基准。两处各算一次
     * 的结果会在「球体对称、环不对称」时打架 —— 球体说 NONE 成立、环按 90° 找不到控制器，
     * 于是明明搭对了却显示不完整。</p>
     */
    private void scanRing() {
        this.ringCheck = MatterConversionRing.inspect(
                serverLevel(), this.worldPosition, this.sphereRotation);
        if (this.sphereCheck.formed() && this.ringCheck.formed()) {
            this.matterPortPosition = StructureBlueprint.MATTER_CONVERSION_RING.firstOptionalCellWithBlock(
                    serverLevel(), this.worldPosition, this.sphereRotation,
                    ModBlocks.MATTER_CONVERSION_INFILL.get(), ModBlocks.MATTER_CONVERSION_PORT.get());
        } else {
            this.matterPortPosition = null;
        }
    }

    /** 按球体配向检查编织环，控制器和其他设备一起由蓝图校验。 */
    private void scanWeavingRing() {
        this.weavingRingCheck = StructureBlueprint.VOID_WEAVING_RING.inspect(
                serverLevel(), this.worldPosition, this.sphereRotation);
    }

    /**
     * 当前是否装了有效的物质转化端口（阶段 2 的公开入口）。
     *
     * <p>运行时访问前重验：球体与环仍成型、端口坐标所在区块已加载（不强制加载）、
     * 该坐标上仍是端口方块。任一失效即清空缓存并返回 {@code false}，
     * 让下一次 {@link #scanRing()} 重新发现。多端口只当一个布尔入口。</p>
     */
    public boolean hasMatterPort() {
        if (this.matterPortPosition == null) {
            return false;
        }
        if (!this.sphereCheck.formed() || !this.ringCheck.formed()) {
            this.matterPortPosition = null;
            return false;
        }
        if (this.level == null || !this.level.hasChunkAt(this.matterPortPosition)) {
            this.matterPortPosition = null;
            return false;
        }
        if (!this.level.getBlockState(this.matterPortPosition).is(ModBlocks.MATTER_CONVERSION_PORT.get())) {
            this.matterPortPosition = null;
            return false;
        }
        return true;
    }

    /** 物品通道是否接受供料：有效端口 + 已解锁 {@code ae_extract} + 已研究 {@code matter_port_item}。 */
    public boolean acceptsMatterItem() {
        return dev.voidcore.logic.MatterPortGate.channelAccepts(
                dev.voidcore.logic.MatterPortGate.Channel.ITEM, hasMatterPort(),
                isUnlocked(NodeIds.AE_EXTRACT),
                isUnlocked(dev.voidcore.logic.MatterPortGate.NODE_ITEM), true);
    }

    /** 流体通道是否接受供料：有效端口 + 已解锁 {@code fluid_input} + 已研究 {@code matter_port_fluid}。 */
    public boolean acceptsMatterFluid() {
        return dev.voidcore.logic.MatterPortGate.channelAccepts(
                dev.voidcore.logic.MatterPortGate.Channel.FLUID, hasMatterPort(),
                isUnlocked(NodeIds.FLUID_INPUT),
                isUnlocked(dev.voidcore.logic.MatterPortGate.NODE_FLUID), true);
    }

    /** 化学品通道是否接受供料：有效端口 + 已解锁 {@code chemical_input} + 已研究 {@code matter_port_chemical} + Mekanism 可用。 */
    public boolean acceptsMatterChemical() {
        return dev.voidcore.logic.MatterPortGate.channelAccepts(
                dev.voidcore.logic.MatterPortGate.Channel.CHEMICAL, hasMatterPort(),
                isUnlocked(NodeIds.CHEMICAL_INPUT),
                isUnlocked(dev.voidcore.logic.MatterPortGate.NODE_CHEMICAL),
                dev.voidcore.compat.mekanism.MekanismCompat.isAvailable());
    }

    /** 核废料（放射性化学品）是否接受供料：化学品通道成立之外，还需已解锁 {@code nuclear_input}（不另开通道）。 */
    public boolean acceptsMatterNuclearWaste() {
        return dev.voidcore.logic.MatterPortGate.nuclearWasteAccepts(acceptsMatterChemical(),
                isUnlocked(NodeIds.NUCLEAR_INPUT));
    }

    /** 物品输入槽此刻是否放行：时代Ⅰ照旧不设门槛；时代Ⅱ起必须满足 {@link #acceptsMatterItem()}。 */
    public boolean matterItemInputOpen() {
        return matterItemInputOpen(matterEraRank());
    }

    /** 带时代参数的物品门：同一轮吞料结算共用一份时代判定（见 {@link #matterEraRank()}）。 */
    private boolean matterItemInputOpen(int eraRank) {
        return dev.voidcore.logic.MatterPortGate.itemSlotOpen(eraRank,
                dev.voidcore.logic.MatterPortGate.eraEnforcesPort(eraRank) && acceptsMatterItem());
    }

    /** 流体输入此刻是否放行：时代Ⅰ只看 {@code fluid_input} 旧解锁；时代Ⅱ起必须满足 {@link #acceptsMatterFluid()}。 */
    public boolean matterFluidInputOpen() {
        return matterFluidInputOpen(matterEraRank());
    }

    private boolean matterFluidInputOpen(int eraRank) {
        return dev.voidcore.logic.MatterPortGate.fluidChannelOpen(eraRank, isUnlocked(NodeIds.FLUID_INPUT),
                dev.voidcore.logic.MatterPortGate.eraEnforcesPort(eraRank) && acceptsMatterFluid());
    }

    /** 化学品输入此刻是否放行：时代Ⅰ只看 {@code chemical_input} 旧解锁；时代Ⅱ起必须满足 {@link #acceptsMatterChemical()}。 */
    public boolean matterChemicalInputOpen() {
        return matterChemicalInputOpen(matterEraRank());
    }

    private boolean matterChemicalInputOpen(int eraRank) {
        return dev.voidcore.logic.MatterPortGate.chemicalChannelOpen(eraRank, isUnlocked(NodeIds.CHEMICAL_INPUT),
                dev.voidcore.logic.MatterPortGate.eraEnforcesPort(eraRank) && acceptsMatterChemical());
    }

    /** 放射性化学品此刻是否放行：化学品通道放行之外，还需 {@code nuclear_input}。 */
    public boolean matterNuclearWasteInputOpen() {
        return matterNuclearWasteInputOpen(matterEraRank());
    }

    private boolean matterNuclearWasteInputOpen(int eraRank) {
        return dev.voidcore.logic.MatterPortGate.nuclearWasteOpen(eraRank, isUnlocked(NodeIds.CHEMICAL_INPUT),
                isUnlocked(NodeIds.NUCLEAR_INPUT),
                dev.voidcore.logic.MatterPortGate.eraEnforcesPort(eraRank) && acceptsMatterChemical());
    }

    /** AE 旧抽取通道此刻是否放行：时代Ⅰ只看 {@code ae_extract} 旧解锁；时代Ⅱ起必须满足 {@link #acceptsMatterItem()}。 */
    public boolean matterAeExtractOpen() {
        return matterAeExtractOpen(matterEraRank());
    }

    private boolean matterAeExtractOpen(int eraRank) {
        return dev.voidcore.logic.MatterPortGate.aeExtractOpen(eraRank, isUnlocked(NodeIds.AE_EXTRACT),
                dev.voidcore.logic.MatterPortGate.eraEnforcesPort(eraRank) && acceptsMatterItem());
    }

    private boolean matterWhitelistAllows(ChannelQuotaAllocator.Channel channel,
                                          ResourceLocation id, int eraRank) {
        return !dev.voidcore.logic.MatterPortGate.eraEnforcesPort(eraRank)
                || this.matterInputConfiguration.allows(channel, id);
    }

    private boolean matterItemStackAllowed(ItemStack stack, int eraRank) {
        if (stack == null || stack.isEmpty() || !matterItemInputOpen(eraRank)) {
            return false;
        }
        return stack.is(ModItems.VOID_CORE.get())
                || matterWhitelistAllows(ChannelQuotaAllocator.Channel.ITEM,
                net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()), eraRank);
    }

    public boolean matterFluidStackAllowed(ResourceLocation id) {
        int eraRank = matterEraRank();
        return matterFluidInputOpen(eraRank)
                && matterWhitelistAllows(ChannelQuotaAllocator.Channel.FLUID, id, eraRank);
    }

    public boolean matterChemicalStackAllowed(ResourceLocation id, boolean radioactive) {
        int eraRank = matterEraRank();
        return matterChemicalInputOpen(eraRank)
                && matterWhitelistAllows(ChannelQuotaAllocator.Channel.CHEMICAL, id, eraRank)
                && (!radioactive || matterNuclearWasteInputOpen(eraRank));
    }

    /**
     * 物质转化端口门槛使用的时代等级。
     *
     * <p>{@link #currentEraRank()} 在升级树快照缺失时只能回落时代Ⅰ（FIRST_ERA）——
     * 那是新玩家的初值，不是旧存档的权威时代。时代Ⅱ存档在这个窗口会被判回时代Ⅰ，
     * 让 {@code eraEnforcesPort} 的宽松分支重新放行（fail-open）。所以快照不可用
     * （{@link ServerUpgradeAccess#isAvailable()} 为 false，含 snapshot 为 null/空树/致命校验错）
     * 时统一返回 {@link dev.voidcore.logic.MatterPortGate#UNKNOWN_ERA_RANK}：所有时代的
     * 端口门槛对未知时代一律关闭，等快照恢复再放行。它只暂停吞料，不碰任何槽位内容。</p>
     */
    private int matterEraRank() {
        if (!ServerUpgradeAccess.isAvailable()) {
            return dev.voidcore.logic.MatterPortGate.UNKNOWN_ERA_RANK;
        }
        return currentEraRank();
    }

    /**
     * 三个端口研究节点共用的门槛：普通节点恒为 {@code true}；
     * 端口节点要求有效端口，化学品节点另要求 Mekanism。
     */
    public boolean matterPortResearchAllowed(String nodeId) {
        // 普通节点先用纯逻辑短路：绝不为端口检查触发 hasMatterPort() 的世界查询。
        if (!dev.voidcore.logic.MatterPortGate.isResearchNode(nodeId)) {
            return true;
        }
        // 快照不可用时时代/研究状态不可判：端口研究门槛关闭，直到快照恢复。
        if (!ServerUpgradeAccess.isAvailable()) {
            return false;
        }
        // 时代Ⅰ不要求物质转化端口：端口检查对它既不适用，也不该触发 hasMatterPort() 的世界查询。
        if (!dev.voidcore.logic.MatterPortGate.eraEnforcesPort(currentEraRank())) {
            return true;
        }
        return dev.voidcore.logic.MatterPortGate.researchAllowed(nodeId, hasMatterPort(),
                dev.voidcore.compat.mekanism.MekanismCompat.isAvailable());
    }

    /**
     * 「已成型结构所在区块是否还加载着」的廉价检测，<b>每 tick</b> 都跑。
     *
     * <h2>为什么不能只靠定时扫描</h2>
     * <p>区块卸载后 {@code getBlockState} 会给出空气，于是定时扫描本身也能发现「结构没了」；
     * 但那有最多 20 tick 的窗口期，期间加成仍在生效。用区块票据判定把这个窗口关掉：
     * 卸载即刻生效为 {@link FormationState#CHUNKS_UNLOADED}，效果立即停。</p>
     *
     * <h2>为什么只查「已成型」的那一个</h2>
     * <p>只有成型状态才有「正在生效、必须立刻停」的语义。未成型时（MISSING_BLOCK 等）
     * 本来就不发加成，检查只是白花钱。而 {@link FormationState#CHUNKS_UNLOADED} 状态
     * 本身也要继续查：区块重新加载后要能回到成型，那条路径由下一次完整扫描负责，
     * 这里<b>不</b>提前恢复 —— 恢复必须重新逐块比对，不能靠「区块回来了」就假定结构还在。</p>
     *
     * <h2>对应关系</h2>
     * <ul>
     *   <li>球体失载 → 球体 {@code CHUNKS_UNLOADED}，两个环同时降级为 {@code NEEDS_SPHERE}
     *       （球体没了，环的配向就没了依据）；</li>
     *   <li>环失载 → 该环 {@code CHUNKS_UNLOADED}，球体与另一个环不受影响。</li>
     * </ul>
     */
    private void verifyLoadedChunks() {
        if (this.sphereCheck.formed()
                && !chunksLoaded(StructureBlueprint.CENTRAL_SPHERE, this.sphereRotation)) {
            this.sphereCheck = StructureCheck.of(FormationState.CHUNKS_UNLOADED);
            // 球体一旦失载，环的配向基准随之作废 —— 三个状态必须一起降级，
            // 否则环会停在 FORMED 而加成照样发（球体是环的前提）。
            this.ringCheck = StructureCheck.of(FormationState.NEEDS_SPHERE);
            this.weavingRingCheck = StructureCheck.of(FormationState.NEEDS_SPHERE);
            return;
        }
        if (this.ringCheck.formed()
                && !chunksLoaded(StructureBlueprint.MATTER_CONVERSION_RING, this.sphereRotation)) {
            this.ringCheck = StructureCheck.of(FormationState.CHUNKS_UNLOADED);
        }
        if (this.weavingRingCheck.formed()
                && !chunksLoaded(StructureBlueprint.VOID_WEAVING_RING, this.sphereRotation)) {
            this.weavingRingCheck = StructureCheck.of(FormationState.CHUNKS_UNLOADED);
        }
    }

    /**
     * 某个蓝图在当前配向下覆盖的区块是否全部加载。
     *
     * <p>直接转发到 {@link StructureBlueprint#chunksLoaded}，本方法只负责把
     * 「服务端世界 + 球心坐标 + 配向」这三样凑齐。抽成方法是为了让两个调用点
     * 不会各自写错 {@code this.worldPosition} / {@code this.sphereRotation} 的组合。</p>
     */
    private boolean chunksLoaded(StructureBlueprint blueprint, Rotation rotation) {
        return blueprint.chunksLoaded(serverLevel(), this.worldPosition, rotation);
    }

    /**
     * 当前生效的模块贡献（每次调用都从<b>实时</b>结构状态重算）。
     *
     * <p><b>为什么每次都重算而不是缓存一份</b>：缓存需要在「结构变了」「读档」「换维度」
     * 三处都记得失效，漏一处就是永久重复加成或永久无加成。结构状态本来就只存在
     * 这几个字段里，直接读它们的代价是两次布尔判断 —— 远小于维护一份缓存失效逻辑的风险。</p>
     *
     * <p>贡献内容与数值见 {@link ModifierCollector#moduleContributions}；本方法只回答
     * 「现在算不算生效」。</p>
     */
    private List<FactorContribution> activeModuleContributions() {
        // 编织加成按「已投入 / 满额」线性折算（曲线在 CrystalReturn.weavingBonusRatio 里，
        // 这里只负责把三个实时事实凑齐）。
        //
        // 【为什么拆环不丢进度】weavingInvested 存在 BE 里、跟着 progression 走，
        // 与「环此刻是否成型」无关。所以拆掉几块 → 本 Boolean 变假、加成暂停，
        // 但存量原样保留；重搭回去，同一个数立刻恢复满额加成，玩家不需要重新投一遍结晶。
        VoidCoreConfig.Params params = VoidCoreConfig.currentParams();
        return ModifierCollector.moduleContributions(
                this.sphereCheck.formed(), this.ringCheck.formed(),
                this.weavingRingCheck.formed(),
                CrystalReturn.weavingBonusRatio(this.weavingInvested, params.weavingFullProgressCost,
                        params.weavingContactBonus));
    }

    // ---- 编织和结晶读数 ------------------------------------------------------------------

    /** 当前服务器发布快照中的编织加成。 */
    public double weavingContactBonus() {
        return VoidCoreConfig.currentParams().weavingContactBonus;
    }

    /** 已投入虚境编织环的结晶数。 */
    public int weavingInvested() {
        return this.weavingInvested;
    }

    /**
     * 编织环满进度所需的结晶总数。
     *
     * <p><b>恒为配置值</b>：本方法只在<b>服务端 BE</b> 上被调用（界面走的是
     * {@code CoreStatus} 的同步槽，离线/未同步时那个槽是 0，语义是「不知道」而不是「已满」）。
     * 所以这里不做「离线返回 0」的伪装 —— 那会让本类自己也不可信。</p>
     */
    public int weavingTarget() {
        return VoidCoreConfig.currentParams().weavingFullProgressCost;
    }

    /**
     * 当前适用的结晶返还率（百分比整数）：0 = 未解锁，1 = 常态，10 = <b>物质转换环</b>成型。
     *
     * <p>直接由「解锁位 + 物质转换环是否成型」现算，不缓存 —— 拆环/重搭的同一 tick 就生效。</p>
     *
     * <p><b>为什么是物质转换环而不是虚境编织环</b>：编织环的产出是独立联系度加成
     * （见 {@link #activeModuleContributions()}；超限许可由时代身份决定），
     * 它<b>不</b>参与返还率。曾有一版把这里接到编织环上，结果是「拆掉编织环，返还率跟着掉」
     * —— 而玩家拆编织环时并不会预期自己的返还账本被动。</p>
     *
     * <p><b>为什么还要与球体相与</b>：球体是环的前提（{@link #ringCheck} 在球体未成型/失载时
     * 会被写成 {@link FormationState#NEEDS_SPHERE}），正常情况下两者同步；把它们显式相与，
     * 是为了让「球体没了还能按环拿加成」这种状态在表达式层面就不可能成立。</p>
     */
    public int crystalReturnPercent() {
        return CrystalReturn.returnPercent(this.crystalReturnUnlocked,
                this.sphereCheck.formed() && this.ringCheck.formed());
    }

    /** 待入库 / 待领取的结晶数。 */
    public long pendingCrystals() {
        return this.pendingCrystals;
    }

    /**
     * 扣减待入库结晶（玩家从状态页领取时用）。
     *
     * @param amount 想扣的数量（{@code <= 0} 直接返回 0）
     * @return <b>实际扣减量</b>（不会超过当前待入库量）
     */
    public int consumePendingCrystals(int amount) {
        if (amount <= 0) {
            return 0;
        }
        // 先夹再扣：amount 是 int 而 pending 是 long，直接相减在 pending 很大时会绕。
        int taken = (int) Math.min((long) amount, this.pendingCrystals);
        if (taken <= 0) {
            return 0;
        }
        this.pendingCrystals -= taken;
        setChanged();
        return taken;
    }

    /**
     * 把玩家手里（或指定栈里）的结晶投入编织环。
     *
     * <p><b>按「还缺多少」封顶</b>：玩家拿 64 个右键、而只差 3 个时，只扣 3 个，
     * 其余留在手里。这样既不会因为一次点击吞掉一整栈，也不需要玩家自己数着投。</p>
     *
     * <p>未成型 / 已满额 / 旁观 / 客户端 / 空栈 / <b>不是虚空结晶</b>时<b>一格都不扣</b>并返回 0。
     * 权限（{@code mayInteract}）由方块层判 —— BE 只认「成型 + 未满 + 不是旁观者」，
     * 因为权限是「这块地归不归你」的问题，与账本无关。</p>
     *
     * @return 实际投入（并从 {@code held} 里扣掉）的数量；0 = 什么都没发生
     */
    public int investWeavingCrystals(ItemStack held, @Nullable Player player) {
        if (held == null || held.isEmpty()) {
            return 0;
        }
        // 只收虚空结晶本体：别的物品（含玩家手里的工具、方块）一律不扣。
        // 判据放在「余量算 want」之前，这样预览与实际扣款走的是同一个物品身份。
        if (!held.is(ModItems.VOID_CORE.get())) {
            return 0;
        }
        if (this.level == null || this.level.isClientSide()) {
            return 0;   // 客户端只挥手，账本只在服务端动
        }
        if (player != null && player.isSpectator()) {
            return 0;   // 旁观者不参与任何消耗
        }
        if (!this.weavingRingCheck.formed()) {
            return 0;   // 环没搭好：投入会变成「存进一个不存在的进度条」
        }
        // 一次性算出「想投多少」，往后的预览与扣款都用这同一个数，
        // 不再各自去读一遍配置/当前进度 —— 两次读取之间配置被 /reload 改掉，
        // 会出现「预览说投 5 个、实际只扣 3 个」的分叉。
        int want = Math.min(held.getCount(),
                CrystalReturn.remainingToInvest(this.weavingInvested, weavingTarget()));
        if (want <= 0) {
            return 0;   // 已满额（或目标为 0）
        }
        held.shrink(want);
        // 直接 += want：want 已由 remainingToInvest 夹到「还差多少」，不会越过目标值，
        // 所以这里不需要再夹一次（再夹一遍等于把同一个边界判两遍，迟早只改一处）。
        this.weavingInvested += want;
        setChanged();
        return want;
    }

    /**
     * 生产路径的<b>唯一</b> Context 构造点。
     *
     * <h2>为什么必须收敛成一个方法</h2>
     * <p>{@code tickServer}、{@link #currentBatch()}、{@link #throughputPerTick()} 原本各自
     * 调一次 {@code ModifierCollector.collect}。接上模块贡献后若三处各改一遍，
     * 「槽容量按 A 算、实际吞噬按 B 算」那次事故就会以另一种形式回来（症状：
     * 多方块成型后槽能装 25 个，但每 tick 只吃 20 个）。
     * 现在三处共用本方法，结构贡献<b>只有一份来源</b>。</p>
     *
     * <p><b>为什么每次重新取 {@code params} 与 {@code snapshot}</b>：{@code /reload} 会换掉
     * 快照、配置也可能在运行期变化。把它们的读取留在方法内部（而不是由调用方传进来），
     * 是为了让「三个调用点看到的是同一套输入」这件事由结构保证，而不是靠调用方自觉。</p>
     *
     * @param collectTraces 是否构建诊断轨迹（正常 tick 传 {@code false}）
     */
    private CalculationContext buildContext(boolean collectTraces) {
        return ModifierCollector.collect(
                this.levels,
                dev.voidcore.upgrade.UpgradeTreeHolder.current(),
                VoidCoreConfig.currentParams(),
                this.contact, this.emaRate,
                this.contactDecayStartTick, this.contactDecayFrom,
                collectTraces,
                activeModuleContributions());
    }

    /**
     * 结构状态是「服务端事实」，客户端不该有权威副本。
     *
     * <p>本类只挂在服务端 ticker 上（{@link #serverTick} 第一行就挡客户端），因此
     * {@code this.level} 走到这里时一定是 {@code ServerLevel}。抽成本方法是把那句转型
     * 收在一处：{@code inspect} 的签名要求 {@code ServerLevel}，若三处各写一次
     * {@code (ServerLevel) this.level}，将来有人挪动调用点就会漏转型。</p>
     */
    private net.minecraft.server.level.ServerLevel serverLevel() {
        return (net.minecraft.server.level.ServerLevel) this.level;
    }

    /**
     * 中央球体的当前状态（其他工作表读取；例如菜单/面板轮询显示）。
     *
     * <p>{@code CHECKING} = 还没扫过；{@code LOCKED} = 时代未到。调用方应当把这两种
     * 都当成「暂时无法判断」，不要显示成「未建成」。</p>
     */
    public StructureCheck getSphereFormation() {
        return this.sphereCheck;
    }

    /** 缺料合成只读取中央球体缓存，尚无有效事实时等待检测。 */
    public FormationState autoCraftStructureState() {
        StructureCheck check = getSphereFormation();
        return check == null || check.state() == null ? FormationState.CHECKING : check.state();
    }

    public long getVoidApertureOpenedAt() {
        return this.voidApertureOpenedAt;
    }

    private void updateVoidAperture() {
        if (!(this.level instanceof ServerLevel serverLevel) || this.isRemoved()) {
            return;
        }
        boolean formed = this.sphereCheck.formed();
        if (formed == (this.voidApertureOpenedAt >= 0L)) {
            return;
        }

        this.voidApertureOpenedAt = formed ? serverLevel.getGameTime() : -1L;
        BlockState state = this.getBlockState();
        serverLevel.sendBlockUpdated(this.worldPosition, state, state, Block.UPDATE_CLIENTS);
    }

    // AE2 uses the same stream for initial chunk data and later block entity updates.
    @Override
    protected void writeToStream(RegistryFriendlyByteBuf buffer) {
        super.writeToStream(buffer);
        boolean formed = this.voidApertureOpenedAt >= 0L;
        buffer.writeBoolean(formed);
        if (formed) {
            buffer.writeVarLong(this.voidApertureOpenedAt);
        }
    }

    @Override
    protected boolean readFromStream(RegistryFriendlyByteBuf buffer) {
        boolean modelDataChanged = super.readFromStream(buffer);
        this.voidApertureOpenedAt = buffer.isReadable() && buffer.readBoolean() && buffer.isReadable()
                ? buffer.readVarLong() : -1L;
        return modelDataChanged;
    }

    /** 物质转换环的当前状态；球体未成型时为 {@link FormationState#NEEDS_SPHERE}。 */
    public StructureCheck getRingFormation() {
        return this.ringCheck;
    }

    /**
     * 虚境编织环的当前状态；球体未成型时为 {@link FormationState#NEEDS_SPHERE}。
     *
     * <p>与 {@link #getRingFormation()} 并列的第二份结论，<b>不</b>是它的派生值：
     * 两个环各自整环成立才各自为 {@code FORMED}。该状态供界面/服务端展示编织环
     * 成型与投入进度；超限许可由时代身份决定。</p>
     */
    public StructureCheck getWeavingRingFormation() {
        return this.weavingRingCheck;
    }

    /**
     * 最近一次球体检查采用的配向（也是环的配向基准）。
     *
     * <p>返回 {@link Rotation#NONE} 有两种含义：时代未解锁，或球体的规范配向就是 NONE。
     * 需要区分时请一并看 {@link #getSphereFormation()} 的状态。</p>
     */
    public Rotation getSphereRotation() {
        return this.sphereRotation;
    }

    /**
     * 每 20 tick 的孤儿诊断。
     *
     * <p><b>三个前提必须同时成立</b>，否则传 {@code false} 让诊断什么都不做：</p>
     * <ol>
     *   <li>网格可用；</li>
     *   <li>CraftingService 已注册（AE2 已能通过 {@code getRequestedJobs} 找到我们）；</li>
     *   <li>本轮生命周期的恢复已完成。</li>
     * </ol>
     *
     * <p>三前提的分工是刻意的：前两条由本类直接观测，第三条来自
     * {@link dev.voidcore.upgrade.queue.craft.CraftTicketRegistry#isRecoveryCompleted()}。
     * 把它们组合成<b>一个 boolean</b> 再传下去，而不是让 registry 自己去问 ——
     * registry 是纯 JDK 层，它碰不到网格；把组合放在这里，纯逻辑层仍可被穷举测试。</p>
     *
     * <p><b>为什么前提不满足时不能「先判着」</b>：那时「恢复不了」的原因可能是
     * 区块还没加载、网格还没连上，而不是任务真的没了。把「还没轮到」判成孤儿，
     * 会让玩家去做一次并不必要的高风险人工确认。</p>
     */
    private void tickOrphanDiagnosis() {
        boolean gridOk = getMainNode().getGrid() != null;
        boolean serviceOk = gridOk && isCraftingServiceRegistered();
        boolean recoveryOk = this.craftTickets.isRecoveryCompleted();
        boolean preconditionsMet = gridOk && serviceOk && recoveryOk;

        var newly = this.craftTickets.diagnoseOrphans(preconditionsMet);
        if (!newly.isEmpty()) {
            // 孤儿是需要人处理的状态，必须让它出现在日志里 —— 玩家不一定看得到命令输出。
            //
            // 【D18】这里的措辞比旧版更重要：新策略下「转孤儿」是**正常路径**的一部分
            // （等了 20 次仍无结论就会走到这儿），不是异常。所以要：
            //   ① 说清「我们查过了但没结论」，不是「出 bug 了」；
            //   ② 给出明确的两条出路（确认解除 / 去看详情），而不是只甩一个 craftId。
            // 玩家自己会想办法解决 —— 前提是我们把「现在是什么情况」讲清楚。
            int required = this.craftTickets.requiredProbes();
            for (var t : newly) {
                VoidCore.LOGGER.warn(
                        "[voidcore] 合成单需要人工确认：craftId={} 节点={} 物品={}x{}"
                                + "（已连续观测 {} 次仍无结论；前提：网格={} 服务={} 恢复完成={}）。"
                                + "查看详情：/voidcore queue inspect ；"
                                + "确认不再跟踪它：/voidcore queue acknowledge-orphan {} confirm",
                        t.craftId(), t.nodeId(), t.amount(), t.itemId(),
                        required, gridOk, serviceOk, recoveryOk, t.craftId());
            }
            setChanged();
        }
    }

    /**
     * 网格节点已 create 完毕后的钩子。
     *
     * <p><b>为什么标记放这里，而不是 restoreFromTag 里</b>：AE2 的加载时序是
     * {@code loadAdditional(:166)} <b>同步</b>调用 {@code loadTag}（→ 我方
     * {@code restoreFromTag}），而 {@code create()} 要等到
     * {@code clearRemoved → scheduleInit → GridHelper.onFirstTick} 之后的首个 tick 才发生。
     * 所以 restoreFromTag 里读到的 grid 必然是 null，那里置真永远失败。</p>
     *
     * <p>{@code super.onReady()} 内部执行 {@code getMainNode().create(level, pos)}，
     * 该调用<b>同步</b>完成建网与 {@code CraftingService#addNode → getRequestedJobs}
     * 的 link 认领（调用链见 {@code CoreCraftingRequester#onGridReadyAndClaimed} 的 javadoc）。
     * 因此 super 返回之后置真才有依据。</p>
     *
     * <p><b>顺序不能反</b>：先 {@code super} 后标记。反了就是在「还没 create」时置真，
     * 与旧实现的错误同类。</p>
     */
    @Override
    public void onReady() {
        super.onReady();
        // super 已跑完 create()，此刻 AE2 已完成本轮认领。
        this.craftingRequester.onGridReadyAndClaimed();
    }

    /**
     * chunk 卸载：网格节点会被基类 destroy（{@code AENetworkedBlockEntity#onChunkUnloaded}），
     * 这意味着本轮「Grid/服务生命周期」结束 —— 必须作废恢复完成标记。
     *
     * <p>为什么要在这里：那个标记表示「<b>这一轮</b>生命周期内 AE2 已认领过我们的 link」。
     * chunk 卸载后 AE2 会重新 create 节点并再次走 {@code addNode → getRequestedJobs}
     * 重挂 link，旧的「已完成」结论不再有意义。忘一次作废，孤儿诊断就会在一个
     * 其实还没恢复的核上通过前置条件。</p>
     *
     * <p>先调 {@code super} 再作废：基类的 destroy 可能触发回调，
     * 让状态在「已经拆了」的上下文里被读到时应该是「未完成」，
     * 而不是「上一次的完成」。</p>
     */
    @Override
    public void onChunkUnloaded() {
        // 先断量子连接与建造流程，再调 super：基类的 destroy 会拆节点，
        // 而我们的连接以那个节点为一端 —— 在节点已经消失之后再 destroy 连接
        // 会走进 AE2 的「对端已不在」分支（异常被吞，但状态已经不可能修复）。
        // 顺序反过来则只是「先自己收拾干净，再把节点交给 AE2」，两条路径都安全。
        this.quantumLink.clear();
        this.construction.cancel();
        super.onChunkUnloaded();
        this.craftingRequester.invalidateRecovery();
    }

    /**
     * 方块实体被移除：同样意味着生命周期结束。
     *
     * <p>与 {@link #onChunkUnloaded} 的区别是它也会在方块被破坏时触发。
     * 两者都覆写是因为它们并不总是成对出现（例如世界卸载只走 setRemoved）。</p>
     */
    @Override
    public void setRemoved() {
        // 同上：节点还在的时候销毁连接，别把「拆一条半死连接」留给基类。
        this.quantumLink.clear();
        this.construction.cancel();
        super.setRemoved();
        this.craftingRequester.invalidateRecovery();
    }

    /** 队列被改动后标脏，让改动能落盘（队列存在 BE 里）。 */
    public void markQueueChanged() {
        setChanged();
    }

    /** 把「玩家拒绝过的节点」并入阻塞集合，供自动研究统一过滤。 */
    private java.util.Set<String> mergeBlockedWithRejected(java.util.Set<String> blocked) {
        java.util.Set<String> merged = new java.util.LinkedHashSet<>(blocked);
        merged.addAll(this.upgradeQueue.playerRejected());
        return merged;
    }

    /**
     * 自动研究的心跳：把「当前可买且尚未拥有」的节点自动补进队列。
     *
     * <h2>为什么放在 tick 里而不是每次打开界面时算</h2>
     * <p>界面只有一个人在看，而队列是全队共享的状态。若只在开界面时补，
     * 玩家关掉界面后队列就停止生长了 —— 那不是「自动」，是「开界面才自动」。</p>
     *
     * <h2>为什么每 20 tick 而不是每 tick</h2>
     * <p>这个动作要遍历整棵树的候选集合并查等级，每 tick 做没有意义：
     * 节点买下来是秒级事件，20 tick（1 秒）的延迟玩家感知不到。
     * 与孤儿诊断保持同一频率，让「每 tick 干什么」只有一种节奏。</p>
     *
     * <h2>它<b>不</b>做什么</h2>
     * <p>不执行购买、不扣材料、不改等级 —— 只往队列里加条目。
     * 真正的执行仍然由 {@code QueuePlanner} + 玩家可见的队列驱动。
     * 这是「自动研究」与「自动购买」的分界线：前者替玩家省去反复点，
     * 后者会让玩家失去对开销的控制。</p>
     */
    private void tickAutoResearch() {
        // 玩家主动暂停 → 完全不动作（裁决 2026-12-04）。
        //
        // 【为什么这条排在能力位判定之前】
        // 「暂停」是玩家对这个功能的显式关闭，它应当先于「他有没有买这个能力」生效：
        // 买过但暂停了，系统就该安静；而如果先判能力位，一个已买的玩家会看到
        // 「暂停了但日志里还在说能力未解锁」这种自相矛盾的状态。
        //
        // 【它只影响自动填充，不影响手动】
        // /voidcore queue add 与 GUI 的「加入队列」都直接调 addByPlayer，
        // 不经过本方法 —— 暂停期间玩家仍然能自己排项。
        if (this.upgradeQueue.isAutoResearchPaused()) {
            return;
        }

        // 能力未解锁 → 完全不动作。
        // 用一个独立的升级节点当作能力位（见 AutoResearch#isUnlocked 的说明）。
        // 等级表的键是 ResourceLocation（M2 重构后不再用裸字符串），
        // 而配置里写的是裸 id —— 转换统一走 NodeIds.idOf，避免各处各写一套解析。
        if (!dev.voidcore.upgrade.queue.AutoResearch.isUnlocked(
                this.levels.levelOf(NodeIds.idOf(AUTO_RESEARCH_NODE_ID)))) {
            return;
        }

        dev.voidcore.upgrade.UpgradeTreeSnapshot snapshot =
                dev.voidcore.upgrade.UpgradeTreeHolder.current();
        if (snapshot == null || snapshot.isEmpty() || !ServerUpgradeAccess.isAvailable()) {
            return;   // 树还没加载完 / 整体不可用：什么都不做，等下一轮
        }

        // 候选集 = 「判定为可购买」且「尚未拥有」的节点。
        //
        // 用 UpgradeUnlockEvaluator 而不是自己查前置：那是项目里判定
        // 「能不能买」的唯一权威（含隔离 / enabled / 满级 / 前置 AND-OR-NOT）。
        // 自己拼一套条件必然与它漂移，而漂移的后果是「队列认为能买、购买时被拒」。
        dev.voidcore.upgrade.UpgradePlayerState state =
                dev.voidcore.upgrade.UpgradePlayerState.of(
                        stringKeyedLevels(), computeEra(snapshot, state0(stringKeyedLevels())), getContact());
        java.util.List<String> candidates = new java.util.ArrayList<>();
        // 候选的排序依据单独收集：判定器只回答「能不能买」，
        // 而「先买哪个」需要 era/layer 这两个字段（见 AutoResearch.order 的注释）。
        java.util.List<dev.voidcore.upgrade.queue.AutoResearch.Candidate> ranked =
                new java.util.ArrayList<>();
        java.util.Set<String> blocked = new java.util.LinkedHashSet<>();

        // 遍历 validNodes 而非 allNodes：被隔离的节点不在候选里，
        // 它们由下面单独归入 blocked（这样 AutoResearch 的规则仍然只有一处）。
        for (String nodeId : snapshot.quarantined().keySet()) {
            blocked.add(nodeId);
        }
        for (dev.voidcore.upgrade.UpgradeNode node : snapshot.validNodes()) {
            String nodeId = node.id();
            if (this.levels.isUnlocked(NodeIds.idOf(nodeId))) {
                continue;   // 已拥有
            }
            var result = dev.voidcore.upgrade.UpgradeUnlockEvaluator.evaluate(
                    snapshot, state, nodeId);
            // 端口门槛只对三个端口研究节点生效：先 isResearchNode 短路，
            // 普通节点绝不因端口检查触发 matterPortResearchAllowed → hasMatterPort() 的世界查询。
            if (result.canPurchase()
                    && (!dev.voidcore.logic.MatterPortGate.isResearchNode(nodeId)
                            || matterPortResearchAllowed(nodeId))) {
                ranked.add(new dev.voidcore.upgrade.queue.AutoResearch.Candidate(
                        nodeId, node.eraRank(), node.layer()));
            }
        }
        // ---- 按「时代 → 层级 → id」排序（裁决 2026-12-04）----
        //
        // 【为什么必须排】validNodes() 的顺序来自资源加载（ResourceLocation 字典序），
        // 也就是纯字母序 —— `ae_extract` 会排在 `thr_2` 前面，与「先打基础再往上」
        // 完全相反。不排的话，队列顺序（= 执行顺序）就是字母序。
        //
        // 【它只影响首次填充】已入队的项在 alreadyQueued 里，不会进入 plan() 的输出，
        // 所以玩家手动调整过的顺序绝不被推翻。
        for (dev.voidcore.upgrade.queue.AutoResearch.Candidate c
                : dev.voidcore.upgrade.queue.AutoResearch.order(ranked)) {
            candidates.add(c.nodeId());
        }

        java.util.List<String> toAdd = dev.voidcore.upgrade.queue.AutoResearch.plan(
                candidates,
                this.upgradeQueue.entries().stream()
                        .map(dev.voidcore.upgrade.queue.QueueEntry::nodeId)
                        .collect(java.util.stream.Collectors.toCollection(java.util.LinkedHashSet::new)),
                // 玩家拒绝过的节点视为「不可自动加入」，与永久阻塞同一道门。
                // 不这样做的话，玩家 queue remove 掉的项会在 20 tick 后被原样加回来 ——
                // 那会让他以为删除功能坏了。
                mergeBlockedWithRejected(blocked),
                this.upgradeQueue.size(),
                dev.voidcore.upgrade.queue.AutoResearch.DEFAULT_MAX_QUEUE_SIZE);

        if (toAdd.isEmpty()) {
            return;
        }
        // ---- 入队参数（裁决：不修改 ownerChanged 的全局语义）----
        //
        // addedBy = null：自动研究确实没有「点按钮的玩家」，这是审计字段，
        //                 允许为空（见 QueueEntry 的字段分工表）。
        //
        // ownerAtEnqueue = 核心当前所有者：**必须记下来**。
        //   这不是「顺手填一个值」，而是这一项能不能被执行的前提：
        //   QueueContext#ownerChanged 的既有语义是「ownerAtEnqueue == null → 视为已变更」，
        //   若这里也传 null，自动研究加进来的每一项第一轮就会变成
        //   UNREACHABLE / OwnerChanged，永远跑不起来。
        //
        //   但正确的解法是**如实记录当时的所有者**，而不是去放宽
        //   ownerChanged 对 null 的判定 —— 后者会把「不替一个不知道是谁的人花料」
        //   这条所有权保护一起拆掉。
        //
        // 无主核心（所有者读不出来）时仍然传 null：那一项会被判成已变更并阻塞，
        // 这是既有保守规则的正常结果。是否允许无主核心自动研究，是独立的产品规则，
        // 不在本次改动里顺手放开。
        java.util.UUID ownerNow = currentOwnerIdOrNull();
        boolean changed = false;
        for (String nodeId : toAdd) {
            if (this.upgradeQueue.add(nodeId, null, ownerNow)) {
                changed = true;
            }
        }
        if (changed) {
            setChanged();
            VoidCore.LOGGER.debug("[voidcore] 自动研究：补入 {} 个节点 {}", toAdd.size(), toAdd);
        }
    }

    /** 核心当前所有者的 UUID；节点尚未 create 完或读不到时返回 {@code null}。 */
    @Nullable
    private java.util.UUID currentOwnerIdOrNull() {
        var node = getMainNode().getNode();
        if (node == null) {
            return null;
        }
        try {
            return node.getOwningPlayerProfileId();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * 队列调度心跳：算一轮 {@link dev.voidcore.upgrade.queue.QueuePlanner.Plan}，执行那一个动作。
     *
     * <h2>为什么每 20 tick 而不是每 tick</h2>
     * <p>与孤儿诊断、自动研究同一节奏。一次升级操作远慢于 1 秒，20 tick 的延迟
     * 玩家感知不到；而每 tick 求值会带来两个真实代价：</p>
     * <ul>
     *   <li>{@code canAffordNow} / {@code missingFor} 要展开成本表并逐项模拟抽取
     *       （{@code SIMULATE} 不做真实扣减，但仍是一次网络查询）；</li>
     *   <li>{@code Craft} 占位分支会每 tick 刷一行 debug 日志。</li>
     * </ul>
     *
     * <h2>为什么「没有 READY」也必须走到 planner</h2>
     * <p>不能在外面加一道「队列为空就早退」之外的短路：{@link QueueAction.Remove}
     * 正是「已购项出队」的唯一来源，而它是从 planner 的 {@code toRemove} 产出的。
     * 早退规则只留「队列为空」这一条，其余一律交给 planner 判断。</p>
     *
     * <h2>支付主体从哪来</h2>
     * <p>裁决是「必须所有者在线上，离线就等」：所以这里按核心记的所有者 UUID
     * 去玩家列表里找人，找不到就让 {@code payer} 为 {@code null}，
     * 由 {@code CoreQueueContext#globalPause} 返回非 NONE 让整队挂起 ——
     * 而不是在这里写一个「离线就跳过」的静默分支。</p>
     */
    /**
     * 只读地跑一轮队列调度，把结论交给诊断命令。
     *
     * <p><b>为什么这个入口必须存在，而不是让命令自己拼一个上下文</b>：
     * {@code inspect} 显示「为什么这一项没动」，而那个答案只在
     * {@link dev.voidcore.upgrade.queue.QueuePlanner} 的结论里。若命令自己
     * 另拼一个简化上下文（例如只查库存、不看所有者、不算时代），显示出来的原因
     * 就会与真正执行时不同 —— 那比不显示更糟：玩家会照着错误的提示去修东西。</p>
     *
     * <p><b>它与 {@link #tickUpgradeQueue} 共用同一个构造序列</b>（支付主体解析、
     * 快照、等级表转换）。两处若各写一遍，漂移只是时间问题。</p>
     *
     * <p><b>只读</b>：{@code QueueContext} 的实现契约禁止副作用，所以这里
     * 不扣料、不下单、不改队列。诊断命令的唯一代价是查一次库存。</p>
     *
     * @return 本轮结论；队列为空时也返回一个合法的空 Plan（不是 null）
     */
    public dev.voidcore.upgrade.queue.QueuePlanner.Plan planQueueForDiagnostics() {
        return buildQueuePlan();
    }

    /**
     * 构造并求解一轮队列计划（tick 与诊断命令共用）。
     *
     * <p>抽成私有方法是为了让「支付主体怎么找、快照从哪来、等级表怎么转」
     * 只有一份实现 —— 诊断看到的世界必须与调度器看到的一致。</p>
     */
    private dev.voidcore.upgrade.queue.QueuePlanner.Plan buildQueuePlan() {
        Player payer = resolveOwnerPlayer();
        dev.voidcore.upgrade.UpgradeTreeSnapshot snapshot =
                dev.voidcore.upgrade.UpgradeTreeHolder.current();
        dev.voidcore.upgrade.queue.CoreQueueContext ctx =
                new dev.voidcore.upgrade.queue.CoreQueueContext(
                        this, payer, snapshot, stringKeyedLevels());
        return dev.voidcore.upgrade.queue.QueuePlanner.plan(this.upgradeQueue.entries(), ctx);
    }

    private void tickUpgradeQueue() {
        // 队列为空时不做任何事：planner 对空列表只会返回 Wait，
        // 但构造上下文要展开等级表、查快照，全是白做的。
        if (this.upgradeQueue.isEmpty()) {
            return;
        }
        dev.voidcore.upgrade.queue.QueuePlanner.Plan plan = buildQueuePlan();
        dev.voidcore.upgrade.queue.QueueExecutor.apply(this, plan.action(), resolveOwnerPlayer());
    }

    /**
     * 找到核心所有者对应的在线玩家；不在线 / 无主返回 {@code null}。
     *
     * <p>用 UUID 而不是名字查：名字可以改，UUID 不会。AE2 的所有者记的也是 UUID
     * （{@code IGridNode#getOwningPlayerProfileId}）。</p>
     *
     * <p>用 {@code getServer()} 而不是缓存一个 ServerLevel 引用：核心可能在任意维度，
     * 而玩家可能在别的维度。跨维度时仍然可以让他在线付钱 ——
     * 材料走 ME 网络，不需要玩家物理上站在机器旁边（这与 GUI 购买路径不同，
     * 那条路径必须校验距离，因为它接受客户端请求）。</p>
     */
    @Nullable
    private Player resolveOwnerPlayer() {
        java.util.UUID owner = currentOwnerIdOrNull();
        if (owner == null || this.level == null || this.level.getServer() == null) {
            return null;
        }
        return this.level.getServer().getPlayerList().getPlayer(owner);
    }

    /** 核心当前所有者的 UUID；节点尚未 create 完或读不到时返回 {@code null}。 */
    @Nullable
    public java.util.UUID currentOwnerIdOrNullPublic() {
        return currentOwnerIdOrNull();
    }

    /**
     * 支付主体（所有者玩家的在线实体）；所有者不在线 / 无主时返回 {@code null}。
     *
     * <p><b>为什么给合成层开这个入口</b>：合成下单与提交复核都必须用
     * {@code Payments.planForMe} 那条<b>权威</b>的 ME 侧缺口口径（它同时包含
     * 「所有者在线 / 网格存在 / 有权访问」三条前置）。而那条路径需要
     * {@code Player} 实例，本方法就是它的唯一来源 —— 与 {@code tickUpgradeQueue}
     * 用的是同一个 {@link #resolveOwnerPlayer()}，因此两边看到的是同一个人。</p>
     *
     * <p>命名带 {@code ForCraft} 后缀：它是给合成复核用的窄入口，
     * 不是「获取支付玩家」的通用 API（那会让别处也去缓存这个值）。</p>
     */
    @Nullable
    public Player resolveOwnerPlayerForCraft() {
        return resolveOwnerPlayer();
    }

    /**
     * 裸名键的等级表（供构造 {@code CoreQueueContext}）。
     *
     * <p>与 {@code tickUpgradeQueue} / {@code planQueueForDiagnostics} 用的是
     * 同一个 {@link #stringKeyedLevels()}，因此合成复核看到的等级与调度器一致。</p>
     */
    public java.util.Map<String, Integer> bareLevelsForQueue() {
        return stringKeyedLevels();
    }

    /**
     * 这个节点是否已被购买（供队列操作做「已购买不入队」的前置判断）。
     *
     * <p>与 {@code NodeIds.isUnlocked(levels, id)} 等价，抽出来只是为了让网络层
     * 不必自己拼 {@code NodeIds.idOf} —— 那个转换错过一次就会有「已买节点被重复入队」。</p>
     */
    public boolean isPurchasedForQueue(String nodeId) {
        if (nodeId == null) {
            return false;
        }
        return this.levels.isUnlocked(NodeIds.idOf(nodeId));
    }

    /**
     * 玩家把某个节点移出队列的<b>唯一业务逻辑</b>（命令与 GUI 共用）。
     *
     * <h2>为什么必须共用</h2>
     * <p>「活动任务保护」这条规则如果写两遍，迟早出现「命令会保护、GUI 不会」这种缺口 ——
     * 而那一缺口的后果是「玩家在 GUI 里删掉一个正在合成的项，产物回网时找不到归属」。
     * 所以判定只写在这里，{@code /voidcore queue remove} 与网络包都调它。</p>
     *
     * <h2>三种结果</h2>
     * <table border="1">
     *   <caption>返回值含义</caption>
     *   <tr><th>结果</th><th>含义</th><th>调用方该怎么提示</th></tr>
     *   <tr><td>{@code REMOVED}</td><td>已真删，并记入拒绝名单</td><td>「已移除」</td></tr>
     *   <tr><td>{@code MARKED_PENDING}</td><td>正在合成，已标记待移除</td>
     *       <td>「合成中，等 AE2 给出结论后才移除」</td></tr>
     *   <tr><td>{@code NOT_PRESENT}</td><td>队列里本来就没有（但仍记了拒绝）</td>
     *       <td>「本来就不在队列里」</td></tr>
     * </table>
     *
     * @param nodeId   节点 id
     * @param addedBy  执行删除的玩家（可为 {@code null}：命令路径可能不记名）
     * @return 三种结果之一
     */
    public QueueRemoveResult removeFromQueueByPlayer(String nodeId, @Nullable java.util.UUID addedBy) {
        if (nodeId == null || nodeId.isBlank()) {
            return QueueRemoveResult.NOT_PRESENT;
        }
        // ---- 阶段 3：先作废「为这一项进行中的异步计算」 ----
        //
        // 【为什么必须在判定活动单之前】计算期间 AE2 那边还没有单，所以
        // activeTicketFor 查不到任何东西 —— 若不作废，那个后台 Future 完成之后
        // 仍会在复核里通过「队列项还在」以外的条件（因为它真的算完了），
        // 然后为一条已经被删掉的意图下单。这是异步计算引入的最大风险点。
        //
        // 作废是「让结果过期」而不是「取消计算」：见
        // CoreCraftingRequester#abandonPendingCalculation 的说明。
        this.craftingRequester.abandonPendingCalculationFor(nodeId);

        // ---- 活动任务保护（判定依据是 occupiesSlot，不是状态名）----
        //
        // 只判「正在合成」会漏掉 CANCEL_REQUESTED / UNKNOWN / ORPHANED 三种占槽状态，
        // 而那三种恰恰都不能直接删（材料可能还没退、任务可能还在 AE2 那边跑）。
        var activeForNode = this.craftTickets.activeTicketFor(nodeId);
        if (activeForNode != null) {
            // 【顺序是硬要求：先标记，再通知 AE2】
            //
            // 标记必须先落地：终局回调（jobStateChange → onCraftTicketTerminal）可能在
            // cancelActiveCraft 的调用栈里同步到达（AE2 的取消路径存在这种同步完成）。
            // 若那时 pendingRemoval 还没写上，回调会看到「这一项没人要求删除」而直接返回 ——
            // 队列项就永远停在一个已经结束的单上，玩家删不掉、也没有任何提示。
            this.upgradeQueue.markPendingRemoval(nodeId);
            // 队列内容变了（多了待移除标记），必须落盘/可观测：面板靠它显示「取消中」。
            setChanged();
            VoidCore.LOGGER.debug(
                    "[voidcore] 队列项 {} 正在合成（{}），已标记待移除并发出取消请求",
                    nodeId, activeForNode.state());

            // 标记落地之后才通知 AE2 取消。两段式：这里只发请求，
            // 活动槽要等 AE2 的权威回调（jobStateChange）才释放。
            // 不动 registry 状态、不假设退款已到 —— 那些都由回调路径负责。
            this.craftingRequester.cancelActiveCraft(activeForNode.craftId());
            return QueueRemoveResult.MARKED_PENDING;
        }
        boolean removed = this.upgradeQueue.removeByPlayer(nodeId);
        if (removed) {
            // 这一项彻底没了：它的失败退避记录也就没有意义了，顺手清掉 ——
            // 不清的话，玩家删掉再加回来时第一次失败就会带上旧计数
            // （表现为「刚加的项立刻要等 30 秒」）。
            this.craftingRequester.retryThrottle().clearNode(nodeId);
        }
        return removed ? QueueRemoveResult.REMOVED : QueueRemoveResult.NOT_PRESENT;
    }

    /** 显式级联与普通单删共用既有两阶段取消路径。 */
    public QueueCascadeRemoveResult removeFromQueueCascadeByPlayer(
            String nodeId, @Nullable java.util.UUID actor) {
        var snapshot = dev.voidcore.upgrade.server.ServerUpgradeAccess.snapshot();
        if (snapshot == null || !dev.voidcore.upgrade.server.ServerUpgradeAccess.isAvailable()
                || nodeId == null || nodeId.isBlank()) {
            return new QueueCascadeRemoveResult(java.util.List.of(), 0, 0);
        }
        String normalized = nodeId.toLowerCase(java.util.Locale.ROOT);
        if (normalized.startsWith(VoidCore.MODID + ":")) {
            normalized = normalized.substring(VoidCore.MODID.length() + 1);
        }
        String rootId = dev.voidcore.upgrade.server.ServerUpgradeAccess.node(normalized)
                .map(dev.voidcore.upgrade.UpgradeNode::id).orElse(normalized);
        var entries = this.upgradeQueue.entries();
        var selected = dev.voidcore.upgrade.queue.QueueCascadePlanner.plan(snapshot,
                dev.voidcore.upgrade.UpgradePlayerState.of(
                        stringKeyedLevels(), currentEraRank(), getContact()),
                entries, this.upgradeQueue.pendingRemoval(), rootId);
        var present = new java.util.HashSet<String>();
        for (var entry : entries) {
            present.add(entry.nodeId());
        }
        // 所有拒绝必须先于任何 cancel，AE2 可在 cancel 内同步回调。
        for (String id : selected) {
            this.upgradeQueue.rejectByPlayer(id);
        }
        for (String id : selected) {
            removeFromQueueByPlayer(id, actor);
        }
        int removed = 0;
        int pending = 0;
        for (String id : selected) {
            if (present.contains(id)) {
                if (!this.upgradeQueue.contains(id)) {
                    removed++;
                } else if (this.upgradeQueue.isPendingRemoval(id)) {
                    pending++;
                }
            }
        }
        setChanged();
        return new QueueCascadeRemoveResult(selected, removed, pending);
    }

    /** 数量按取消调用完成后的实际队列事实计算。 */
    public record QueueCascadeRemoveResult(java.util.List<String> selectedNodeIds,
                                            int removed, int pending) {
        public QueueCascadeRemoveResult {
            selectedNodeIds = java.util.List.copyOf(selectedNodeIds);
        }
    }

    /** {@link #removeFromQueueByPlayer} 的三种结果。 */
    public enum QueueRemoveResult {
        /** 已真删（并记入「玩家拒绝」名单）。 */
        REMOVED,
        /** 正在合成，已标记待移除，等 AE2 权威结论后才删。 */
        MARKED_PENDING,
        /** 队列里本来就没有这一项（拒绝名单仍然记了）。 */
        NOT_PRESENT
    }

    /**
     * 恢复自动研究 —— <b>命令与 GUI 共用的唯一业务逻辑</b>（裁决 2026-12-04）。
     *
     * <h2>为什么必须共用</h2>
     * <p>「恢复」看起来只有一行 {@code setAutoResearchPaused(false)}，
     * 但它还有两个必须一起做的收尾：标脏（让暂停标志落盘）与重发同步包
     * （让面板上的 ⏸ 消失）。三件事分散在命令层和网络层各写一遍，
     * 迟早出现「命令恢复后面板还在显示暂停」这种缺口。</p>
     *
     * <h2>它<b>只</b>做这三件事</h2>
     * <p>不碰 {@code playerRejected}、不改任何队列项、不改顺序、不扣材料、不碰合成单。
     * 「恢复自动研究」不是「清空我的拒绝记录」，那两件事的意图完全不同。</p>
     *
     * @param player 触发的玩家（用于即时同步；{@code null} 表示只广播）
     * @return {@code true} 表示状态真的从「暂停」变成了「运行」；
     *         {@code false} 表示本来就在运行（幂等，不是错误）
     */
    public boolean resumeAutoResearch(@Nullable net.minecraft.world.entity.player.Player player) {
        boolean changed = this.upgradeQueue.setAutoResearchPaused(false);
        if (!changed) {
            // 本来就在跑：不标脏、不重发。但调用方仍需要知道这一点以便给出正确提示。
            return false;
        }
        // 暂停标志存在 BE 里，改动必须落盘（否则重启后又变回暂停）。
        setChanged();
        // 立刻同步：面板上的 ⏸ 要马上消失，不要等下一轮指纹比对。
        if (player instanceof net.minecraft.server.level.ServerPlayer sp) {
            syncQueueToPlayer(sp);
        }
        VoidCore.LOGGER.debug("[voidcore] 自动研究已恢复");
        return true;
    }

    /**
     * 把一个玩家的队列视图重新同步（队列变化后立刻调用）。
     *
     * <p><b>为什么不广播给所有人</b>：队列属于核心，而能操作它的人是「打开了这个终端的人」。
     * 广播会让同服的其他人收到大量与自己无关的包，而他们根本看不到这个面板。
     * 玩家打开界面时会主动同步一次（覆盖「别人改了队列」这种情况）。</p>
     */
    public void syncQueueToPlayer(net.minecraft.server.level.ServerPlayer player) {
        if (player == null) {
            return;
        }
        try {
            dev.voidcore.upgrade.net.UpgradeTreeSyncSender.sendTo(player);
        } catch (RuntimeException e) {
            // 同步失败不该影响业务操作本身（队列已经改好了）。
            // 玩家下次打开界面会重新同步，所以降级成一条日志即可。
            VoidCore.LOGGER.warn("[voidcore] 队列同步失败（玩家 {}）",
                    player.getGameProfile().getName(), e);
        }
    }

    /**
     * 用本核心的队列视图填充一份同步载荷（供 {@code UpgradeTreeSyncSender} 调用）。
     *
     * <h2>为什么要在这里做，而不是让发送器自己去问队列</h2>
     * <p>队列求值需要：等级表、所有者、快照、活动单、待移除集合 —— 全是本对象的私有状态。
     * 让发送器逐个去摸等于把这些内部结构暴露成公开 API，而它只是要一份「给客户端看的数据」。</p>
     *
     * <h2>只读</h2>
     * <p>{@link #buildQueuePlan()} 是只读求值（{@code QueueContext} 契约禁止副作用），
     * 所以同步路径不会改动任何状态。这一点很重要：同步可能每 20 tick 触发一次，
     * 若它顺手改了队列，就会变成「看一眼就改变世界」。</p>
     *
     * @param base 已构造好的升级树载荷（本方法只填队列字段）
     * @return 填好队列字段的新载荷
     */
    public dev.voidcore.upgrade.net.UpgradeTreeSyncPayload buildSyncPayloadWithQueue(
            dev.voidcore.upgrade.net.UpgradeTreeSyncPayload base) {
        var entries = this.upgradeQueue.entries();
        var plan = entries.isEmpty() ? null : buildQueuePlan();
        var active = this.craftTickets.activeTicket();

        int probesDone = 0;
        int probesRequired = 0;
        if (active != null) {
            // 探测进度只对活动单有意义（其它项没有在等的合成单）。
            probesDone = this.craftTickets.probesOf(active.craftId());
            probesRequired = this.craftTickets.requiredProbes();
        }

        var wire = dev.voidcore.upgrade.net.QueueWireMapper.toWire(
                entries, plan, active, this.upgradeQueue.pendingRemoval(),
                probesDone, probesRequired);

        // 本轮动作的文案：把「后台正在算一棵配方树」这个 planner 看不见的事实一并传进去。
        //
        // 【为什么必须传】计算期间 activeCraft() 仍为 null（AE2 那边还没有单），
        // 于是 planner 每轮都会产出 Craft(同一个缺口)，而实际什么都没发起。
        // 面板照 plan 显示「发起合成 16x 铁锭」会让玩家以为已经下单 ——
        // 而真正的状态是「后台计算中」。这句文案因此优先于 plan.action()。
        String action = dev.voidcore.upgrade.net.QueueWireMapper.describeAction(
                plan, this.craftingRequester.pendingCalculationInfo());
        String pause = dev.voidcore.upgrade.net.QueueWireMapper.describePause(currentPauseCause());

        return dev.voidcore.upgrade.net.UpgradeTreeSyncPayload.of(
                base.generation(), base.nodes(), wire, action, pause,
                dev.voidcore.upgrade.net.QueueWireMapper.queueLimit(),
                // 自动研究暂停状态必须下发：玩家执行 queue clear 之后，
                // 面板要显示「已暂停」。收不到这个标志时界面只会显示「队列为空」，
                // 而玩家会以为系统马上又会填满 —— 那正是他遇到的问题。
                this.upgradeQueue.isAutoResearchPaused());
    }

    /**
     * 此刻的整队暂停原因（供同步与面板显示）。
     *
     * <p>用一个独立查询而不是从 {@code plan.action()} 反推：Tree 的暂停与
     * 「队列为空」是两件事，而 {@code Wait} 同时代表多种含义
     * （暂停 / 冷却 / 全在等材料）。从动作反推会让面板在「全在等材料」时
     * 错误地显示「暂停中」。</p>
     */
    public dev.voidcore.upgrade.queue.PauseCause currentPauseCause() {
        var payer = resolveOwnerPlayer();
        var snapshot = dev.voidcore.upgrade.UpgradeTreeHolder.current();
        // 复用上下文的判定，避免「面板说暂停、调度器说在跑」这种分叉。
        // 构造上下文的代价是几次 map 查找，可以忽略。
        var ctx = new dev.voidcore.upgrade.queue.CoreQueueContext(
                this, payer, snapshot, stringKeyedLevels());
        return ctx.globalPause();
    }

    /**
     * 上一轮同步给客户端的队列指纹（{@code UpgradeTreeSyncPayload#queueFingerprint()}）。
     *
     * <p><b>它解决什么问题</b>：队列状态每 20 tick 重算一次（材料可能自己到齐），
     * 若只在「玩家操作时」同步，面板会一直显示「缺材料」而实际早就够了。
     * 而每 20 tick 无脑发包又会在玩家挂机时持续占流量。</p>
     *
     * <p>所以做法是<b>比对指纹，变了才发</b>。指纹覆盖状态、缺口及数量、阻塞原因、
     * 探测进度、活动状态、本轮动作、暂停原因（见 {@code queueFingerprint} 的实现）。</p>
     *
     * <p><b>不落盘</b>：它是「我上次发了什么」的记忆，重启后客户端会重新同步，
     * 所以恢复成 {@code null}（表示「还没发过」，下一次必定发）。</p>
     *
     * <p><b>按玩家不按核心</b>：这里只记「最后播报的队列状态」，
     * 因为面板内容对同一核心的所有观察者是同一份（队列属于核心）。</p>
     */
    @Nullable
    private String lastSyncedQueueFingerprint;

    /**
     * 把本核心当前队列视图同步给所有正在看着它的玩家 —— <b>仅当内容真的变了</b>。
     *
     * <h2>为什么需要「正在看着它的玩家」这个概念</h2>
     * <p>队列变化时需要推送的范围是「打开了这个终端的人」，而不是全服。
     * 但服务端不记录「谁正开着哪个界面」（那是客户端的视角），
     * 所以这里退一步：<b>给所有在线玩家发</b>，由客户端自己判断要不要用
     * （它只在自己开着升级树界面时消费队列段，否则丢弃）。</p>
     *
     * <p>这个取舍的代价是轻微流量，收益是不需要维护一份「谁在看什么」的服务端状态 ——
     * 而那份状态本身就是个容易失同步的缓存（关界面事件可能丢、断线可能不触发）。</p>
     *
     * <h2>为什么用全量包而不是增量</h2>
     * <p>队列最多几十项，全量包体积可控（实测 < 1 KB），而增量需要序号 + 确认 + 重传，
     * 那是一整套协议。全量 + 指纹去重已经能做到「不发无意义的包」。</p>
     *
     * @param force {@code true} 表示跳过指纹比对强制发送（玩家刚打开界面时用）
     */
    public void syncQueueIfChanged(boolean force) {
        if (this.level == null || this.level.getServer() == null) {
            return;
        }
        var players = this.level.getServer().getPlayerList().getPlayers();
        if (players.isEmpty()) {
            return;
        }
        // 构造一次载荷就够了：面板内容对所有观察者是同一份。
        String fingerprint;
        try {
            var base = dev.voidcore.upgrade.net.UpgradeTreeSyncSender.buildCurrentPayloadPublic();
            fingerprint = buildSyncPayloadWithQueue(base).queueFingerprint();
        } catch (RuntimeException e) {
            VoidCore.LOGGER.warn("[voidcore] 队列指纹计算失败，跳过本轮同步", e);
            return;
        }
        if (!force && fingerprint.equals(this.lastSyncedQueueFingerprint)) {
            return;   // 内容没变：不发包。这是「变了才同步」的实现点。
        }
        this.lastSyncedQueueFingerprint = fingerprint;
        for (var player : players) {
            try {
                dev.voidcore.upgrade.net.UpgradeTreeSyncSender.sendTo(player);
            } catch (RuntimeException e) {
                // 单个玩家发送失败（断线竞态）不该中断对其余玩家的同步。
                VoidCore.LOGGER.debug("[voidcore] 队列同步跳过玩家 {}",
                        player.getGameProfile().getName());
            }
        }
    }

    private void tickServer() {
        if (this.materialResonanceIdentityNeedsSave) {
            this.materialResonanceIdentityNeedsSave = false;
            setChanged();
        }
        // ---- 阶段 2B：产物缓冲区转存 ----
        //
        // 放在 tick 最前面，不是随手选的位置：
        //   ① 缓冲区里的物品属于「已经到手但还没进网」，越早转存越好 ——
        //      它们占着容量，而容量是提交新单的准入门槛（canReserveFor）。
        //   ② 必须在任何可能读取容量的逻辑之前跑，否则「刚转存出去的空间」
        //      会晚一 tick 才被看到。
        //
        // 本方法是幂等的：网络离线时直接返回、不扣账；部分插入时只扣成功的部分。
        // 因此每 tick 调用的代价可控，且不会重复产生物品。
        this.craftingRequester.flushIngestBuffer();

        // 先刷新结构缓存，沿用既有扫描排期，供本 tick 合成和队列读取。
        tickStructure();

        // ---- 阶段 3：推进进行中的合成计算 ----
        //
        // 【为什么每 tick 都要调，而不是只在 20 tick 的心跳里】
        // beginCraftingCalculation 的 Future 在 AE2 的后台线程池里完成，
        // 完成时刻与我们无关。若只在 20 tick 的心跳里轮询，平均会多等 10 tick
        // （0.5 秒）才提交 —— 而玩家在这半秒里看到的是「算完了但没动静」。
        // 本方法在没有进行中计算时只做一次 null 判断就返回，代价可以忽略。
        //
        // 【为什么必须在 submitJob 之前判「世界还在」】
        // 那一判在 CraftSubmitGate 里。这里只负责「什么时候看」。
        if (this.craftingRequester.tickCrafting()) {
            setChanged();
        }

        // ---- 阶段 2B-C：孤儿诊断（唯一会产生 ORPHANED 的地方）----
        //
        // 【为什么必须在这里】在 2B-C 之前，`diagnoseOrphans` 在主代码里**零调用点** ——
        // 它只在注释与测试里出现。于是 ORPHANED 实际只能由「落盘数据里已经是 ORPHANED」
        // 经 restore 保留而出现，而那条路径本身又要求先前已经是孤儿 ——
        // 一个自举不了的环。诊断三前提与标记全都在描述一个从不发生的事。
        //
        // 现在把它接到 tick 里，三前提才真正开始起作用：
        //   ① 网格可用           → getMainNode().getGrid() != null
        //   ② CraftingService 已注册 → isCraftingServiceRegistered()
        //   ③ 本轮恢复已完成      → registry.isRecoveryCompleted()
        // 任一为假 → 传 false，generate 什么都不做（保持 UNKNOWN，绝不据此判孤儿）。
        //
        // 【频率】每 20 tick 一次就够：它只在「状态确实卡住」时才产出结论，
        // 而卡住是一种持续状态，不需要每 tick 精查。放在 flushIngestBuffer 之后，
        // 因为缓冲区转存成功可能让某些项恢复可执行，不该在这一 tick 内被判孤儿。
        if (this.level != null && this.level.getGameTime() % TICKS_PER_SECOND == 0) {
            tickOrphanDiagnosis();
            // 自动研究：把「现在可买且还没买」的节点补进队列。
            //
            // 放在诊断**之后**：诊断可能把某个卡住的单转成孤儿（释放前不需要动作），
            // 而自动研究会读队列状态。先处理异常再生长，语义更清楚 ——
            // 反过来会让「刚补进去的节点」立刻参与这一轮诊断，多一次无意义的遍历。
            tickAutoResearch();
            // 队列调度：算一轮、执行一个动作。
            //
            // 放在自动研究**之后**：同一 tick 里刚补进来的节点可以立刻参与求值，
            // 玩家不必多等一秒。顺序反过来只是让新项晚一轮，但会让
            // 「自动研究加完了却不见动静」看起来像卡住。
            tickUpgradeQueue();
            // 队列状态同步：仅当可见内容真的变了才发包（裁决 1）。
            //
            // 放在调度**之后**：调度可能刚执行了 Execute/Remove 而改变了队列，
            // 同步应当反映执行后的状态，而不是执行前的。
            syncQueueIfChanged(false);
        }

        // 结构缓存已在合成复核与队列心跳前刷新。
        updateVoidAperture();

        // ---- 量子纠缠奇点：与外部 ME 网络的真实连接 ----
        //
        // 排在建造流程**之前**、结构刷新之后：它是本 tick「能量往哪儿走」的拓扑前提，
        // 而建造引擎会依据（包括外部网络在内的）权威状态决定本 tick 要不要推方块／授权。
        // 若反过来，建造流程看到的是上一 tick 的连接结论 —— 一道刚刚失效的 ME 桥
        // 会被当成还在，于是这一 tick 仍然按「已连通」放行。
        //
        // 内部自带 20 tick 节流（槽变化时不受节流约束），每 tick 的代价只是两次
        // locatables 查表 + 一次连接列表比对。**与球体是否成型无关** ——
        // 配对件一放进来就应该能连上，玩家不必先把球形搭完。
        this.quantumLink.tick(this.level);

        // ---- 多方块建造流程：紧跟结构刷新之后 ----
        //
        // 顺序是约定死的：建造引擎要读「刚刚算出来的结构状态」来决定下一步推哪一格，
        // 若排在 tickStructure 之前，它每 tick 都基于上一 tick 的结构结论行动，
        // 表现为「方块补完了却还要多等一拍才继续」。
        // 行为与输入全在 StructureConstruction 里，这里只负责每 tick 驱动一次。
        this.construction.tick();

        // ---- 收集层：玩家等级 + 当前升级树 + 生效模块 → CalculationContext ----
        // 这是「等级 → 因子值」的唯一折算点。CoreMath 只吃 Context，不认识等级。
        // snapshot 为 null（没有可用升级树）时，所有因子取默认值 = 无升级基线。
        //
        // 2026-12-05：改为走 buildContext(...)，让本方法、currentBatch()、
        // throughputPerTick() 三处共用**同一份**模块贡献集合。直接调 collect 会让
        // 「槽容量」与「实际吞噬」拿到不同的 batch（模块成型时差 25%）。
        // 配置快照（currentParams）也随之收进 buildContext，热路径上少一次重复读取。
        dev.voidcore.modifier.CalculationContext ctx = buildContext(false);

        // ---- 统一吞噬结算（防双倍消耗）：所有供给通道共用**同一个**吞吐额度。----
        //
        // M2-061：「吞吐」不再等于「每 tick 能吃多少」，而是拆成
        //     单次吞吐量 batch（每次吃几个） × 吞噬间隔 interval（多久吃一次）
        // 所以本 tick 要么**一口气吃 batch 个**，要么**一个都不吃**（还没到间隔）。
        //
        // ⚠ 平衡红线仍然成立，只是换了形式：
        //   旧：consumed ≤ throughput（每 tick）
        //   新：单次 consumed ≤ batch，且长期平均 = batch/interval ≤ 设计速率
        //   前者由「一次只结算一轮」保证；后者由 batch 与 interval 的因子共同决定。
        long now = this.level.getGameTime();
        double interval = ctx.consumeInterval();
        // 「该吞的 tick」：距上次吞噬已过 interval，或从未吞过（-1）。
        // 用 >= 而不是 ==，避免卡顿/跳 tick 时永久错过（配合 floor 补偿）。
        boolean due = this.lastConsumeTick < 0L
                || (double) (now - this.lastConsumeTick) >= interval;
        int gateEraRank = matterEraRank();
        boolean quotaMode = dev.voidcore.logic.MatterPortGate.eraEnforcesPort(gateEraRank);

        int fromInput = 0;
        int fromFluid = 0;
        int fromChemical = 0;
        int fromAe = 0;
        if (due) {
            // ① 本 tick 的**单次**吞噬额度（个/次）。
            //    ⚠ 旧实现是 `(int) Math.floor(throughput)` —— 带宽 < 1 时吞吐变成 0，
            //    核心一粒料都不吃。现在保留 double，四个通道按 double 额度分配，
            //    各自向下取整到整数物品（物品不能吃半个），多出来的小数额度留给
            //    后面的通道 —— 总额度仍然不超。
            double batch = ctx.throughputBatch();
            if (quotaMode) {
                int itemLimit = this.matterInputConfiguration
                        .forChannel(ChannelQuotaAllocator.Channel.ITEM).manualLimit();
                AeInputSnapshot aeSnapshot = itemLimit == 0 ? null : snapshotAeInput(gateEraRank);
                long itemDemand = saturatingAdd(itemSlotDemand(gateEraRank),
                        aeAvailableUnits(aeSnapshot, gateEraRank));
                ChannelQuotaAllocator.Demand itemRequest = new ChannelQuotaAllocator.Demand(
                        matterItemInputOpen(gateEraRank), itemDemand, itemLimit);
                ChannelQuotaAllocator.Demand fluidRequest = new ChannelQuotaAllocator.Demand(
                        matterFluidInputOpen(gateEraRank), fluidSlotDemand(gateEraRank),
                        this.matterInputConfiguration.forChannel(ChannelQuotaAllocator.Channel.FLUID).manualLimit());
                ChannelQuotaAllocator.Demand chemicalRequest = new ChannelQuotaAllocator.Demand(
                        matterChemicalInputOpen(gateEraRank), chemicalSlotDemand(gateEraRank),
                        this.matterInputConfiguration.forChannel(ChannelQuotaAllocator.Channel.CHEMICAL).manualLimit());
                ChannelQuotaAllocator.Quotas quotas = ChannelQuotaAllocator.allocate(
                        batch, this.matterQuotaRotation, itemRequest, fluidRequest, chemicalRequest);
                if (quotas.total() > 0L) {
                    this.matterQuotaRotation = (this.matterQuotaRotation + 1)
                            % ChannelQuotaAllocator.Channel.values().length;
                    setChanged();
                }

                fromInput = consumeFromInputSlot(quotas.item(), gateEraRank);
                fromAe = extractFromAe(Math.max(0, quotas.item() - fromInput), gateEraRank, aeSnapshot);
                fromFluid = consumeFromFluid(quotas.fluid(), gateEraRank);
                fromChemical = consumeFromChemical(quotas.chemical(), gateEraRank);
            } else {
                fromInput = consumeFromInputSlot((int) Math.floor(batch), gateEraRank);
                double afterItems = Math.max(0.0D, batch - fromInput);
                fromFluid = consumeFromFluid((int) Math.floor(afterItems), gateEraRank);
                double afterFluid = Math.max(0.0D, afterItems - fromFluid);
                fromChemical = consumeFromChemical((int) Math.floor(afterFluid), gateEraRank);
                double afterChemical = Math.max(0.0D, afterFluid - fromChemical);
                fromAe = extractFromAe((int) Math.floor(afterChemical), gateEraRank);
            }

            // 只有真吞到了东西才更新 lastConsumeTick。
            // 若槽是空的，保持不动 → 下个 tick 再试，玩家一放料立刻就能吃。
            long gotAny = (long) fromInput + fromFluid + fromChemical + fromAe;
            if (gotAny > 0) {
                this.lastConsumeTick = now;
            }
        }
        // ④ 合并结算：每条通道拿到的额度都是「前面扣完的剩余量」。
        double consumed = (double) fromInput + fromFluid + fromChemical + fromAe;

        // Context 已带运行期状态（contact / ema / decay 进度），直接用。
        //
        // 过载许可 = 时代身份达到时代三（owner e1017 / item118）：进入时代三后由时代身份
        // 授予超 100% 许可；时代二达到真实 100% 只产生入口购买资格，实际联系度仍由供料、
        // 吞吐与现行追随曲线计算。编织环只按既有独立加成逻辑参与输出，不再决定超限许可。
        // 本 tick 复用同一轮已购入口推导的 gateEraRank（matterEraRank：快照不可用时为
        // UNKNOWN_ERA_RANK=0，条件为 false，保持 fail-closed）。
        // 供料仍须足够 —— effectiveQ 与带宽、contact.qReference 曲线未变，超限只抬上限。
        boolean allowOvercap = gateEraRank >= 3;
        double effectiveBandwidth = quotaMode
                ? ctx.throughputPerTick() * 1.10D : ctx.throughputPerTick();
        CoreMath.Result out = quotaMode
                ? CoreMath.tickWithBandwidthCap(ctx, consumed, this.level.getGameTime(),
                allowOvercap, effectiveBandwidth)
                : CoreMath.tick(ctx, consumed, this.level.getGameTime(), allowOvercap);

        double prevContact = this.contact;

        this.contact = out.contact();
        this.emaRate = out.emaRate();
        this.wasteAccum += out.waste();
        this.lastAePerTick = out.aePerTick();
        this.lastSpeedRatio = out.speedRatio();
        // GUI 显示的「吞吐」按**摊销速率**（个/tick），与联系度映射用的是同一个量。
        // 显示单次量会让玩家误以为「我一次能吃 20 个」而看不到实际速率。
        // ⚠ 注意这与「槽容量」是两个不同的量纲：容量按 batch（个/次），显示按 per-tick。
        // Phase 0 / R3 修复的正是把这两者混为一谈（容量曾按 per-tick 算 ⇒ 差 20 倍）。
        this.lastBandwidth = effectiveBandwidth;
        // 下降进度必须跟着状态走，否则每次 tick 都会「重启 1000 秒」，永远降不完。
        this.contactDecayStartTick = out.decayStartTick();
        this.contactDecayFrom = out.decayFromContact();
        this.lastTargetContact = out.targetContact();

        // 更新实际联系度后结算，本批吞噬也计入刚解锁的里程碑奖励。
        if (!this.crystalReturnUnlocked && CrystalReturn.unlockedAt(this.contact)) {
            this.crystalReturnUnlocked = true;
            setChanged();
        }
        if (this.crystalReturnUnlocked && consumed > 0.0D) {
            CoreProgression before = new CoreProgression(this.crystalReturnUnlocked,
                    this.crystalResidueHundredths, this.pendingCrystals, this.weavingInvested);
            CoreProgression settled = before.withSettlement((long) consumed,
                    this.crystalReturnPercent());
            this.crystalResidueHundredths = settled.residueHundredths();
            this.pendingCrystals = settled.pendingCrystals();
        }
        // ③ 把攒下的结晶推向 ME（唯一写网络的地方，自带退避）。
        flushPendingCrystals(now);

        // ---- 第 10 步：输出（§5.6 / §5.7 / FE_OUTPUT_DESIGN §5.1 互斥矩阵）----
        // 不变式 1（单一能量源）：`ae` 是 CoreMath 给出的唯一产能量，本 tick **只流向一个出口**。
        // 三个分支互斥且穷尽，任何时刻都不存在「AE 出一份 + FE 又攒一份」。
        double ae = out.aePerTick();
        double feBefore = this.feStored;
        if (hasCompatCard()) {
            // 分支 A：插卡 → FE 出口，AE 出口**关闭**（AD-4 切换语义，不是并行）。
            // 插卡时无论有没有网格都走这里（AD-2「独立工作」）。
            // 2026-12-07：**先尝试直存进 ME 网络**，剩下的才进本地缓冲（见 accumulateFe）。
            accumulateFe(ae);
            // 注意：此分支绝不调用 injectPower —— 那才是造电。
        } else {
            // 分支 B：未插卡 → 只能走 AE 出口。不动 feStored（FE 与 AE 是同一份能量）。
            // AD-0 冷启动修复：只看"有没有接上网格"，不看 isActive()。AE2 自家振动室同款门禁
            // （VibrationChamberBlockEntity），因为网络里没电时 isActive() 恒 false，会永久死锁。
            IGrid grid = getMainNode().getGrid();
            if (grid != null) {
                // injectPower 返回"网络吃不下的余量"（javap 实测：double）→ 丢掉并计 waste（§5.6）。
                double leftover = grid.getEnergyService().injectPower(ae, Actionable.MODULATE);
                if (leftover > 0.0D) {
                    this.wasteAccum += leftover;
                }
            }
            // 分支 B 的 else（未插卡 + 无网格）：不输出、不缓存、**不计 waste**（Q-c 裁决：
            // 「没有出口」不等于「浪费」，把它计入 waste 会让 GUI 的浪费统计说谎）。
        }

        this.tickCounter++;
        boolean significant = Math.abs(this.contact - prevContact) > SIGNIFICANT
                || consumed > 0
                || out.waste() > SIGNIFICANT
                // 插卡时 feStored 每 tick 都变（也可能被邻居抽走），必须纳入落盘判定，
                // 否则断电/重载会回档到上一次落盘的缓冲量（玩家看得见的丢电）。
                || Math.abs(this.feStored - feBefore) > SIGNIFICANT;
        // 只在“真的变了”或每 20 tick 刷一次 setChanged()，不做每 tick 落盘（PLAN §7）。
        if (significant || this.tickCounter % TICKS_PER_SECOND == 0L) {
            setChanged();
        }

        if (VoidCoreConfig.currentParams().debugLogEnergyPerSecond
                && this.tickCounter % TICKS_PER_SECOND == 0L) {
            VoidCore.LOGGER.info(
                    "[voidcore] power_core at {}: contact={} ema={}/t bw={} speed={} ae={}/t consumed={} waste={} mode={}",
                    this.getBlockPos(),
                    fmt(this.contact), fmt(this.emaRate), fmt(this.lastBandwidth),
                    fmt(this.lastSpeedRatio), fmt(this.lastAePerTick), consumed,
                    fmt(this.wasteAccum), getModeName());
        }
    }

    /**
     * 把待入库的结晶写进 ME 网络（<b>本类唯一写物品库存的地方</b>）。
     *
     * <h2>按「实际接受量」扣减，而不是「以为会接受多少」</h2>
     * <p>{@code insert} 返回网络真正收下的数量。用实测值扣账，满盘 / 离线 / 权限拒绝时
     * 结晶就<b>原样留在核心里</b>，等下一轮再试 —— 玩家不会因为「网络当时恰好满了」而永久丢货。
     * 反过来若按请求量扣，一次满盘就等于静默销毁了那批结晶。</p>
     *
     * <h2>退避到 1 秒</h2>
     * <p>失败时把下一次尝试推到 {@code now + 20t}。没有这个退避，一个**装满的**网络会让核心
     * 每 tick 都做一次 ME 插入查询（20 次/秒），而那 19 次注定失败 —— 纯热路径浪费，
     * 且在网络大型化后会明显拖慢服务端。成功后同样退避一秒：结晶不是急件，
     * 一秒的粒度玩家感知不到，而每 tick 都撞一次网络没有必要。</p>
     *
     * @param now 本 tick 的 game time
     */
    private void flushPendingCrystals(long now) {
        // 热路径第一道闸：绝大多数核心绝大多数时刻没有待入库的结晶。
        if (this.pendingCrystals <= 0L) {
            return;
        }
        if (now < this.nextCrystalInsertTick) {
            return;   // 上一次失败，还在退避窗口里
        }
        if (!this.crystalReturnUnlocked) {
            // 兜底：未解锁时 pending 恒为 0，正常走不到这里。
            // 但若存档被手改（pending 有值而 unlocked 为假），这一条保证不会把
            // 「本不该存在的结晶」写进玩家网络 —— 宁可留在这颗核心里等审计。
            return;
        }
        long accepted = MeItemRouting.insert(getMainNode().getGrid(), this,
                ModItems.VOID_CORE.get(), this.pendingCrystals);
        if (accepted > 0L) {
            this.pendingCrystals = CrystalReturn.settleInsert(this.pendingCrystals, accepted);
            setChanged();
        }
        // 成功也退避一秒：避免每 tick 都撞一次网络（见方法注释）。
        this.nextCrystalInsertTick = now + TICKS_PER_SECOND;
    }

    /**
     * 分支 A：本 tick 的 {@code ae} 换算成 FE 后，<b>先尝试直存进当前 ME 网络</b>，
     * 没被接受的部分才进本地缓冲。
     *
     * <p>要约量 = {@code floor(既有精确缓冲 + 本 tick 新发)}：缓冲里的存量无条件计入，
     * 所以零发电的 tick 也会把上一轮攒下的电推出去，本地容量配成 0 时同样能直存。
     * 记账规则全在纯 JDK 的 {@link FeRouting#settle} 里（可离线测试），
     * 本方法只负责「读配置 → 调服务 → 写字段 → 记浪费」。</p>
     *
     * <p>小数不丢：要约只取整数部分，{@code feStored} 仍是 {@code double}，残渣留到下次凑整。
     * 拔卡不清空：拔卡后本方法根本不会被调用（分支互斥），旧缓冲自然停止被推送。
     * 只有「网络拒绝 + 本地缓冲也放不下」的新发电量计浪费；无 FE 存储元件
     * （没装 Applied Flux）时网络接受量恒为 0，退化成纯本地缓冲，不会把电算成浪费。</p>
     *
     * @param ae 本 tick 的产能量（AE 单位，{@code >= 0}）
     */
    private void accumulateFe(double ae) {
        VoidCoreConfig.Params params = VoidCoreConfig.currentParams();
        double fePerAe = params.fePerAe;
        // 配置非法（0 / 负 / NaN）时不产出 FE，也不记账 —— 与旧实现同口径。
        double feGain = (ae > 0.0D && fePerAe > 0.0D) ? ae * fePerAe : 0.0D;
        if (Double.isInfinite(feGain) || feGain < 0.0D) {
            feGain = 0.0D;
        }

        // 要约量 = floor(既有精确缓冲 + 本 tick 新发)：零发电的 tick 也会把存量推出去。
        long offered = FeRouting.offered(this.feStored, feGain);
        long accepted = 0L;
        if (offered > 0L && this.level != null) {
            // 只有插卡时才会走到本方法，所以网格存在与否只影响「能不能直存」。
            // registryAccess() 用于给可选的 FE 频道解码 key（HolderLookup.Provider）。
            accepted = MeFeRouting.insert(getMainNode().getGrid(), this,
                    this.level.registryAccess(), offered);
        }

        FeRouting.Result result = FeRouting.settle(
                this.feStored, feGain, accepted, Math.max(0, params.feBufferCapacity));
        this.feStored = result.bufferedAfter();
        if (result.wasted() > 0.0D) {
            // 缓冲满 + 网络不收 = 真的浪费（与 AE 侧「网络吃不下」同一套统计口径）。
            this.wasteAccum += result.wasted();
        }
    }

    /**
     * 从输入槽吞噬，返回本 tick **实际吃进的喂食当量**（不是物品个数）。
     *
     * <p>物品**永久消失**（进虚空），不产生掉落、不退还（PLAN §5.2）。</p>
     *
     * <p><b>富矿计价（{@link #RICH_FUEL} / {@link #RICH_FUEL_MULTIPLIER}）</b>：带标签的物品
     * 1 个算 {@code FUEL_UNITS_PER_ITEM * RICH_FUEL_MULTIPLIER} 个当量。关键在**换算方向**：
     * 先由「当量额度」反推「最多能吃几个物理物品」，而不是先吃满再乘倍率——</p>
     * <ul>
     *   <li>额度是当量单位，所以 {@code maxItems = budget / unitsPerItem}；富矿每吃 1 个要付
     *       {@code unitsPerItem} 份额度，5 倍富矿本 tick 就只吃 1/5 的物品个数；</li>
     *   <li>于是返回值 {@code eaten * unitsPerItem <= budget} 恒成立，外层
     *       {@code consumed <= batch} 的递推不变式原样保留，
     *       {@link #currentBatch()} 不会被倍率突破（吞吐是平衡核心，不能因为倍率漏额度）；</li>
     *   <li>富矿的收益体现在「同样的吞吐额度换来更多当量 → 更高发电」，而不是「同一 tick 多吃物品」。</li>
     * </ul>
     *
     * <p><b>不跨 tick 记账</b>：当额度不足以吃下 1 个富矿物品时（{@code budget < unitsPerItem}），
     * 本 tick 按<b>普通燃料单价</b>降级结算（吃 1 个、只结算 {@code budget} 个当量），
     * 而不是留待下一 tick。理由：初始吞吐 {@code bandwidthBase} 默认就是 1，而富矿倍率是 5，
     * 「留待」这个分支在带宽升级前<b>永远</b>不成立，会把富矿变成塞进去就不动的死物。
     * 降级结算保证：不会死锁、不突破吞吐、不需要跨 tick 小数累积（AD-3 不被破坏）。</p>
     *
     * @param budget 本 tick 分给输入槽的吞吐额度（**喂食当量**个数，外层已按吞吐上限向下取整）
     * @return 实际吃进的喂食当量（{@code 0 <= 返回值 <= max(0, budget)}）
     */
    private int consumeFromInputSlot(int budget, int eraRank) {
        if (!matterItemInputOpen(eraRank)) {
            return 0;
        }
        ItemStack inSlot = this.inputHandler.getStackInSlot(0);
        if (inSlot.isEmpty()) {
            return 0;
        }
        if (inSlot.is(ModItems.MATTER_CONVERSION_PORT.get())) {
            // 已存输入槽的端口也不能当燃料结算（旧存档 / 外部直接写入）：原样留槽，不吞不扣。
            return 0;
        }
        // ---- 【防「把自己返还的结晶烧掉」】结晶不是燃料，先把它转进待入库账本 ----
        //
        // 【为什么会出现在这里】玩家可能手动把结晶丢进输入槽（或管道误接），
        // 而槽的谓词只挡兼容卡。若照普通燃料结算，结晶会被虚空吞掉 ——
        // 玩家攒的返还凭空消失，且没有任何日志。
        //
        // 【为什么是「整栈转入 pending」而不是直接退还/掉落】
        // 这块槽是没有 GUI 入口的漏斗口（对外只进不出），一旦东西卡在里面，
        // 玩家既拿不回来也看不见。转进 pending 等于给它留了两条正经出口：
        // 状态页的领取按钮，以及自动入库 ME。转完返回 0 —— 本 tick 不结算任何当量，
        // 因为结晶本来就不该产生能量（它不是燃料）。
        //
        // 【按实际取出量记账】extractItem 可能少于请求（实现差异 / 并发），
        // 所以先取出、用返回值累加，绝不拿槽里的 count 直接加 —— 那会凭空多给结晶。
        if (inSlot.is(ModItems.VOID_CORE.get())) {
            int count = inSlot.getCount();
            ItemStack taken = this.inputHandler.extractItem(0, count, false);
            int actual = taken.getCount();
            if (actual > 0) {
                this.pendingCrystals = saturatingAdd(this.pendingCrystals, actual);
                setChanged();
            }
            return 0;
        }
        if (!matterWhitelistAllows(ChannelQuotaAllocator.Channel.ITEM,
                net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(inSlot.getItem()), eraRank)) {
            return 0;
        }
        if (budget <= 0) {
            return 0; // 吞吐 < 1 时本 tick 一个都不吞（也保证下面的 min 不会拿到 0/负数）
        }
        // 每 1 个这种物品要付多少当量额度（富矿 > 普通）。用 double 只是为了复用常量精度，
        // 下面一律向下取整，宁可少吃不许多吃。
        double unitsPerItem = FUEL_UNITS_PER_ITEM * richMultiplier(inSlot);
        if (!(unitsPerItem > 0.0D)) {
            return 0; // 配置/常量被改成 0 或负数：本 tick 不结算，避免除零与白送当量
        }
        // 由当量额度反推物理物品数：这一步是吞吐上限不被倍率突破的关键（见方法注释）。
        int maxItems = (int) Math.floor(budget / unitsPerItem);
        if (maxItems <= 0) {
            // 额度不够付 1 个富矿（初始吞吐 1、富矿 5 倍 → 5 > 1，这里会被命中）。
            //
            // **绝不能直接 return 0**：吞吐在点带宽升级前恒为 1，而带宽升级要材料。
            // 一旦这里静默返回，富矿就成了「塞进槽里就永远不动、也没有任何提示」的死物 ——
            // 玩家会以为模组坏了。实测确认：bandwidthBase 默认 1，富矿倍率 5，条件恒不成立。
            //
            // 正确做法是**按剩余额度降级结算**：额度不足时富矿按「普通燃料」的单价吃，
            // 吃 1 个、只结算 budget 个当量（多出的那部分收益放弃，不跨 tick 欠账）。
            // 这样：
            //   ① 玩家永远能喂进去，不会死锁；
            //   ② 仍然 1 个物品换 1 当量，吞吐上限不被突破（返回值 <= budget）；
            //   ③ 不需要任何跨 tick 小数累积变量，AD-3「核心不存物质」不被破坏；
            //   ④ 富矿的额外收益只体现在「带宽够高时才兑现」，符合「升级才变强」的设计。
            // 代价是低带宽时富矿的倍率"浪费"了 —— 但那是可见的、可理解的浪费，
            // 远好于静默卡死。
            int fallbackItems = Math.min(inSlot.getCount(), budget);
            if (fallbackItems <= 0) {
                return 0;
            }
            ItemStack fallbackExtracted = this.inputHandler.extractItem(0, fallbackItems, false);
            return Math.min(fallbackExtracted.getCount(), budget);
        }
        int want = Math.min(inSlot.getCount(), maxItems);
        if (want <= 0) {
            return 0;
        }
        // 真扣：want 已用 min 夹到不超过槽内数量，extractItem 不会返回多于请求的量。
        ItemStack extracted = this.inputHandler.extractItem(0, want, false);
        int eaten = extracted.getCount();
        // 按实际吃进的个数结算当量（extractItem 可能少于请求，不能拿 want 记账）。
        return eaten <= 0 ? 0 : (int) Math.floor(eaten * unitsPerItem);
    }

    /**
     * 该物品的富矿倍率：带 {@link #RICH_FUEL} 标签返回 {@link #RICH_FUEL_MULTIPLIER}，否则 1.0。
     *
     * <p><b>为什么用 {@code is(TagKey)} 而不是查表</b>：标签由数据包提供，只在服务端
     * 且有 {@code Level} 时绑定完毕；{@code ItemStack#is(TagKey)} 走的是当前 registry 的标签集，
     * 天然跟随数据包重载，不需要缓存在本类里（缓存反而会在 {@code /reload} 后过期）。</p>
     *
     * <p>标签内容为空集合时（当前 {@code rich_fuel.json} 就是空 values），本方法恒返回 1.0，
     * 行为与接入前完全一致——数据包作者填进 contents 才生效。</p>
     */
    private static double richMultiplier(ItemStack stack) {
        return stack.is(RICH_FUEL) ? RICH_FUEL_MULTIPLIER : 1.0D;
    }

    /**
     * 结晶数的饱和加法：溢出时夹到 {@link Long#MAX_VALUE}，绝不回绕成负数。
     *
     * <p>与 {@link CoreProgression} 里那份同语义。这里单独留一份是因为
     * 「把输入槽里的结晶挪进 pending」这条路不经过 record（它没有结算语义，
     * 只是搬运），而让 BE 为此构造一个 record 反而绕。</p>
     */
    private static long saturatingAdd(long pending, long delta) {
        if (delta <= 0L) {
            return pending;
        }
        try {
            return Math.addExact(pending, delta);
        } catch (ArithmeticException overflow) {
            return Long.MAX_VALUE;
        }
    }

    /**
     * 从流体槽吞噬（M2-001-C2，§2.4 第 2 层）。
     *
     * <p><b>换算与取整</b>：{@value #MB_PER_ITEM} mB = 1 个物品当量。先按当前额度算「最多能吞
     * 多少 mB = 额度 × 100」，再向下取整到 100 的倍数，得出**整当量个数**；不足 100 mB 的余量
     * 留在槽里等下一 tick 凑整（不做跨 tick 累积变量，避免 AD-3 禁止的缓冲）。
     * 真正的 mB 扣减用 {@code units * MB_PER_ITEM}，所以「扣掉的 mB」与「结算的当量数」
     * 严格成正比，不会出现「账上吞了 1 个但只扣了 30 mB」。</p>
     *
     * <p>未解锁 {@code fluid_input} 时直接返回 0：即便存档/调试把能力塞进来也不会被吞
     * （解锁项是硬门禁，不只是「有没有暴露 capability」）。</p>
     *
     * @param budget 本 tick 分给流体槽的吞吐额度（当量个数，已扣掉物品用量）
     * @return 实际吞噬的当量个数（{@code 0 <= 返回值 <= max(0, budget)}）
     */
    private int consumeFromFluid(int budget, int eraRank) {
        if (budget <= 0) {
            return 0;
        }
        if (!matterFluidInputOpen(eraRank)) {
            return 0;
        }
        FluidInputHandler handler = this.fluidHandler;
        if (handler == null || handler.amountMb() < MB_PER_ITEM) {
            return 0;   // 空槽或不足 1 个当量（余量留待下一 tick）
        }
        ResourceLocation fluidId = net.minecraft.core.registries.BuiltInRegistries.FLUID
                .getKey(handler.getFluidInTank(0).getFluid());
        if (!matterWhitelistAllows(ChannelQuotaAllocator.Channel.FLUID, fluidId, eraRank)) {
            return 0;
        }
        int maxUnits = Math.min(budget, handler.amountMb() / MB_PER_ITEM);
        if (maxUnits <= 0) {
            return 0;
        }
        int consumedMb = handler.consumeInternal(maxUnits * MB_PER_ITEM);
        // 兜底：consumeInternal 已被上限夹过，这里再取整一次，保证两种记账口径永远一致。
        int units = consumedMb / MB_PER_ITEM;
        if (consumedMb > 0 && units > 0) {
            setChanged();
        }
        return units;
    }

    /**
     * 从化学品槽吞噬（M2-001-C2，§2.4 第 3 层）。与 {@link #consumeFromFluid} 完全同构，
     * 只是单位从 mB 换成 Mekanism 的化学品单位（同样是 100 = 1 个物品当量）。
     *
     * <p>两道门禁缺一不可：① {@code chemical_input} 已解锁；② 运行期真的装了 Mekanism
     * （否则 {@link #chemicalPort} 永远是 {@code null}，连实现类都不会被加载）。</p>
     *
     * @param budget 本 tick 分给化学品槽的吞吐额度（当量个数，已扣掉物品 + 流体用量）
     * @return 实际吞噬的当量个数（{@code 0 <= 返回值 <= max(0, budget)}）
     */
    private int consumeFromChemical(int budget, int eraRank) {
        if (budget <= 0) {
            return 0;
        }
        if (!matterChemicalInputOpen(eraRank)) {
            return 0;
        }
        ChemicalInputPort port = chemicalInputPort();
        if (port == null) {
            return 0;   // 没装 Mekanism（或端口未建）：什么也不做
        }
        if (!matterWhitelistAllows(ChannelQuotaAllocator.Channel.CHEMICAL, port.chemicalId(), eraRank)
                || (port.radioactive() && !matterNuclearWasteInputOpen(eraRank))) {
            return 0;
        }
        long perItem = ChemicalInputPort.UNITS_PER_ITEM;
        long stored = port.amountUnits();
        if (stored < perItem) {
            return 0;   // 不足 1 个当量：余量留待下一 tick
        }
        // long → int 前夹取：budget 本来就 <= 吞吐上限（config 上限 100/tick），不会溢出。
        long maxUnits = Math.min((long) budget, stored / perItem);
        if (maxUnits <= 0L) {
            return 0;
        }
        long consumedUnits = port.consumeInternal(maxUnits * perItem);
        int units = (int) Math.min(consumedUnits / perItem, (long) budget);
        if (units > 0) {
            setChanged();
        }
        return units;
    }

    /**
     * AE 网络抽取（{@code ae_extract} 已解锁且已接网时才执行）。
     *
     * <p><b>不经过 inputHandler</b>：抽到的物品直接并入本 tick 的吞噬结算（{@code tickServer}
     * 把返回值与输入槽用量相加后交给 {@link CoreMath}），所以核心内部不会留下物质。</p>
     *
     * <p>AE2 v19.2（1.21.1 分支）源码实测的调用链：</p>
     * <ul>
     *   <li>{@code appeng/api/networking/storage/IStorageService.java:41} → {@code MEStorage getInventory()}</li>
     *   <li>{@code appeng/api/storage/MEStorage.java:86} →
     *       {@code long extract(AEKey what, long amount, Actionable mode, IActionSource source)}</li>
     *   <li>{@code appeng/api/storage/MEStorage.java:108} → {@code KeyCounter getAvailableStacks()}
     *       （每次返回**新建**的 KeyCounter，可安全持有）</li>
     *   <li>{@code appeng/api/stacks/KeyCounter.java:219} → {@code Set<AEKey> keySet()}</li>
     *   <li>{@code appeng/api/networking/security/IActionSource.java:69} →
     *       {@code IActionSource ofMachine(IActionHost)}</li>
     * </ul>
     *
     * <p><b>为什么按 key 一个个抽</b>：{@code MEStorage} 的 javadoc 明确要求实现完全忽略堆叠上限，
     * {@code amount} 就是「最多抽这么多」。所以我们每次只问「剩余额度」，
     * 返回值再夹一次，绝不传 {@code Integer.MAX_VALUE}（PLAN §6.3 第 1 个大坑）。</p>
     *
     * <p>用 {@link IActionSource#ofMachine} 而不是 {@code ofPlayer}：抽料主体是这台机器，
     * 不是某个玩家（与 {@link Payments} 里「玩家终端代扣材料」的语义不同）。</p>
     *
     * @param remainingBudget 本 tick 还剩多少吞吐额度（已扣除输入槽吞噬量）
     * @return 实际从网络抽到的物品数（{@code 0 <= 返回值 <= max(0, remainingBudget)}）
     */
    private record AeInputSnapshot(MEStorage storage, IActionSource source, KeyCounter available,
                                   List<AEKey> keys, AEItemKey crystalKey, AEItemKey matterPortKey) {
    }

    private long itemSlotDemand(int eraRank) {
        if (!matterItemInputOpen(eraRank)) {
            return 0L;
        }
        ItemStack stack = this.inputHandler.getStackInSlot(0);
        if (stack.isEmpty() || stack.is(ModItems.VOID_CORE.get())
                || stack.is(ModItems.MATTER_CONVERSION_PORT.get())
                || stack.is(ModItems.VOID_COMPAT_CARD.get())
                || !matterWhitelistAllows(ChannelQuotaAllocator.Channel.ITEM,
                net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()), eraRank)) {
            return 0L;
        }
        double unitsPerItem = FUEL_UNITS_PER_ITEM * richMultiplier(stack);
        double units = stack.getCount() * unitsPerItem;
        if (!(units > 0.0D)) {
            return 0L;
        }
        if (!Double.isFinite(units) || units >= Long.MAX_VALUE) {
            return Long.MAX_VALUE;
        }
        return (long) Math.floor(units);
    }

    private long fluidSlotDemand(int eraRank) {
        FluidInputHandler handler = this.fluidHandler;
        if (!matterFluidInputOpen(eraRank) || handler == null || handler.amountMb() <= 0) {
            return 0L;
        }
        ResourceLocation id = net.minecraft.core.registries.BuiltInRegistries.FLUID
                .getKey(handler.getFluidInTank(0).getFluid());
        return matterWhitelistAllows(ChannelQuotaAllocator.Channel.FLUID, id, eraRank)
                ? handler.amountMb() / MB_PER_ITEM : 0L;
    }

    private ChemicalInputPort chemicalInputPort() {
        ChemicalInputPort port = this.chemicalPort;
        if (port == null && this.chemicalHandlerCache instanceof ChemicalInputPort cached) {
            this.chemicalPort = cached;
            port = cached;
        }
        return port;
    }

    private long chemicalSlotDemand(int eraRank) {
        if (!matterChemicalInputOpen(eraRank)) {
            return 0L;
        }
        ChemicalInputPort port = chemicalInputPort();
        if (port == null || !matterWhitelistAllows(ChannelQuotaAllocator.Channel.CHEMICAL,
                port.chemicalId(), eraRank)
                || (port.radioactive() && !matterNuclearWasteInputOpen(eraRank))) {
            return 0L;
        }
        return Math.max(0L, port.amountUnits() / ChemicalInputPort.UNITS_PER_ITEM);
    }

    private AeInputSnapshot snapshotAeInput(int eraRank) {
        if (!matterAeExtractOpen(eraRank)) {
            return null;
        }
        IGrid grid = getMainNode().getGrid();
        if (grid == null) {
            return null;
        }
        MEStorage storage = grid.getStorageService().getInventory();
        if (storage == null) {
            return null;
        }
        KeyCounter available = storage.getAvailableStacks();
        List<AEKey> keys = new ArrayList<>(available.keySet());
        return new AeInputSnapshot(storage, IActionSource.ofMachine(this), available, keys,
                AEItemKey.of(new ItemStack(ModItems.VOID_CORE.get())),
                AEItemKey.of(new ItemStack(ModItems.MATTER_CONVERSION_PORT.get())));
    }

    private long aeAvailableUnits(AeInputSnapshot snapshot, int eraRank) {
        if (snapshot == null) {
            return 0L;
        }
        long total = 0L;
        for (AEKey key : snapshot.keys()) {
            if (!(key instanceof AEItemKey itemKey)
                    || key.equals(snapshot.crystalKey()) || key.equals(snapshot.matterPortKey())
                    || itemKey.getItem() == ModItems.VOID_COMPAT_CARD.get()
                    || !matterWhitelistAllows(ChannelQuotaAllocator.Channel.ITEM,
                    net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(itemKey.getItem()), eraRank)) {
                continue;
            }
            long available = snapshot.available().get(key);
            if (available > 0L) {
                total = saturatingAdd(total, available);
            }
        }
        return total;
    }

    private int extractFromAe(int remainingBudget, int eraRank) {
        if (remainingBudget <= 0 || !matterAeExtractOpen(eraRank)) {
            return 0;
        }
        return extractFromAe(remainingBudget, eraRank, snapshotAeInput(eraRank));
    }

    private int extractFromAe(int remainingBudget, int eraRank, AeInputSnapshot snapshot) {
        if (remainingBudget <= 0 || snapshot == null || !matterAeExtractOpen(eraRank)) {
            return 0;
        }
        MEStorage storage = snapshot.storage();
        IActionSource source = snapshot.source();
        KeyCounter available = snapshot.available();
        List<AEKey> keys = snapshot.keys();
        // 【防「自己刚返还的结晶被自己吞掉」】见下面循环里的判据。
        // 用 key 的 equals 判定（AEItemKey#equals 就是 AE2 自己的同一性口径），
        // 而不是自己去比 Item 引用 —— 后者要依赖 AEItemKey 的取 Item API。
        int extracted = 0;
        for (AEKey key : keys) {
            int budgetLeft = remainingBudget - extracted;
            if (budgetLeft <= 0) {
                break; // 额度用完
            }
            // 只抽物品类型：流体 / 能量等非物品 key 不是本核心的燃料。
            if (!(key instanceof AEItemKey itemKey)) {
                continue;
            }
            // ---- 【防「自己刚返还的结晶被自己吞掉」】----
            // 结晶会经由 flushPendingCrystals 写进同一个网络。若这里也把它当燃料抽出来，
            // 就会形成「发出 → 立刻吞掉 → 再发出」的永久循环：玩家永远看不到结晶落袋，
            // 而网络流量与日志全是正常的。
            //
            // 用 key 的 equals 而不是「取 Item 再比引用」：AEItemKey 的同一性口径由 AE2 定义，
            // 自己比 Item 在带组件的栈上会漏（结晶没有组件，但口径只该有一份）。
            if (key.equals(snapshot.crystalKey())) {
                continue;
            }
            if (key.equals(snapshot.matterPortKey())) {
                continue;
            }
            if (itemKey.getItem() == ModItems.VOID_COMPAT_CARD.get()) {
                // 与手动输入槽相同：兼容卡是工具，不是可吞噬物质。
                continue;
            }
            if (!matterWhitelistAllows(ChannelQuotaAllocator.Channel.ITEM,
                    net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(itemKey.getItem()), eraRank)) {
                continue;
            }
            long availableNow = available.get(key);
            if (availableNow <= 0L) {
                continue;
            }
            long want = Math.min((long) budgetLeft, availableNow);
            if (want <= 0L) {
                continue;
            }
            // 5. SIMULATE 探测 → MODULATE 真扣（与 Payments 同一套「先看后扣」纪律）。
            long simulated = storage.extract(key, want, Actionable.SIMULATE, source);
            if (simulated <= 0L) {
                continue;
            }
            long got = storage.extract(key, Math.min(want, simulated), Actionable.MODULATE, source);
            if (got <= 0L) {
                continue;
            }
            // 6. long → int 前夹取：单次额度本来就 <= 吞吐上限（config 上限 100/tick），
            //    这里再夹一次 remainingBudget 差额，保证返回值不会越界。
            int take = (int) Math.min(got, (long) budgetLeft);
            extracted += take;
        }
        // 7. 兜底夹取：即便某个实现返回了大于请求的量，也不会超过本 tick 的额度。
        return Math.min(extracted, remainingBudget);
    }

    /**
     * 当前**单次吞噬批次**（个/次），供输入槽容量与单次结算共用。
     *
     * <h2>Phase 0 / R3：容量必须按 batch，不能按 throughputPerTick()</h2>
     *
     * <p>这是两个<b>不同量纲</b>的量，混淆过一次，后果是吞吐实际低 20 倍：</p>
     * <ul>
     *   <li>{@code ctx.throughputBatch()} = 单次吞噬量（个/次）—— 默认 20；</li>
     *   <li>{@code ctx.throughputPerTick()} = 长期平均速率（个/tick）—— 默认 20/20 = 1。</li>
     * </ul>
     *
     * <p>{@code tickServer} 在「到点的那个 tick」要一口气吞 {@code batch} 个。
     * 若槽容量按 {@code throughputPerTick()} 算，默认只有 1 —— 管道最多推得进 1 个，
     * 而一次结算要 20 个，于是<b>每次都只能吞到 1 个</b>，实际速率永远是设计值的 1/20。
     * 表现为「吞吐升级点了，但喂料速度没变化」。</p>
     *
     * <p>所以容量口径必须是 {@code Capacity >= batch}（用户裁决原文：
     * 「Phase 0 应该让槽容量至少容纳一次完整吞噬批次」）。</p>
     *
     * <p><b>为什么不把容量固化成常量</b>：batch 会随吞吐因子变化（Phase 2 会引入
     * {@code batch_bonus} / {@code batch_ratio}），容量必须跟着<b>真实 batch</b> 走，
     * 否则升级后容量刚好又不够了。这里每次现算。</p>
     *
     * <p><b>为什么不能漏掉模块贡献</b>：槽容量按本方法算，而每次结算的额度来自
     * {@code tickServer} 里的 Context。<b>两者必须用同一份贡献集合</b>，否则多方块成型后
     * 会重演 Phase 0 / R3 那次事故（容量 20、实际一次吃 25 → 槽永远只能装 20，
     * 吞吐实际只有设计值的 80%）。所以这里走 {@link #buildContext(boolean)}。</p>
     */
    public double currentBatch() {
        return buildContext(false).throughputBatch();
    }

    /**
     * 当前吞吐上限（个/tick，摊销值），供 GUI 显示。
     *
     * <p><b>M2-059 Step 3a：与主路径同源</b>。旧实现这里自己造一份
     * {@code currentParams()} 而不经 {@code applyEffects}，与 {@code tickServer}
     * 不同源——当时唯一被折的字段无人读取所以无害，但接通因子消费后会变成
     * 「槽容量按 A 算、实际吞噬按 B 算」（症状：槽能装 N 个却每 tick 只吃 M 个）。
     * 现在两者都走 {@code ModifierCollector}，结构上不可能再分叉。</p>
     *
     * <p><b>⚠ 不要再用它算槽容量</b>（Phase 0 / R3）：它是「个/tick」的摊销速率，
     * 而一次吞噬要「个/次」的 batch。槽容量请用 {@link #currentBatch()}。
     * 本方法现在只服务 GUI 的「喂料速度」显示。</p>
     *
     * <p><b>成本</b>：只在「GUI 显示 / 额度查询」这些非热路径被调用
     * （每 tick 的吞噬额度由 {@code tickServer} 里的 Context 提供，不调它）。
     * 因此这里重新收集一次是可以接受的；若将来它进了热路径，应当在 tick 开头
     * 复用同一份 Context。</p>
     *
     * <p><b>2026-12-05</b>：改走 {@link #buildContext(boolean)}，与 {@code tickServer}、
     * {@link #currentBatch()} 共用同一份模块贡献 —— 否则 GUI 显示的「喂料速度」
     * 会在多方块成型后仍按未加成算，与实际吞吐差 25%（玩家会当成 bug 报上来）。</p>
     */
    private double throughputPerTick() {
        return buildContext(false).bandwidth();
    }

    private static String fmt(double v) {
        return String.format(Locale.ROOT, "%.4f", v);
    }

    // ---- 投料（§5.2）----------------------------------------------------------------------

    /**
     * 投 1 个物品（M1 主通道：手持物品右键发电核心，PLAN §5.2）。
     *
     * <p>Slice 1 起改为“塞输入槽”：{@code true} 表示那 1 个物品已经进槽、随后被吞，
     * 调用方（{@code PowerCoreBlock#useItemOn}）据此 {@code stack.shrink(1)}；塞不下（槽满 = 已到吞吐上限）
     * 就返回 {@code false}，物品留在玩家手里，不做任何记账、不产生 waste。</p>
     *
     * @return {@code true} = 物品已进槽（调用方扣 1 个）；{@code false} = 拒收
     */
    public boolean feed(ItemStack stack, @Nullable Player player) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        if (this.level == null || this.level.isClientSide()) {
            return false;
        }
        if (!matterItemInputOpen()) {
            return false;
        }
        if (stack.is(ModItems.VOID_COMPAT_CARD.get())) {
            // 工具类物品不当燃料：兼容卡要插进卡槽，右键把它烧掉显然不是玩家想要的。
            // （原先这里还挡 void_core_panel，该物品已按用户裁决废弃，判定随之删除。）
            return false;
        }
        if (stack.is(ModItems.MATTER_CONVERSION_PORT.get())) {
            // 物质转化端口是结构方块，不是燃料：右键投喂也不许把它喂进虚空。
            return false;
        }
        if (stack.is(ModItems.VOID_CORE.get())) {
            // 虚空结晶是**返还货币，不是燃料**：它是核心自己吐出来的东西，
            // 潜行右肩把它塞回燃料槽等于玩家亲手销毁自己的返还。
            // 想投入编织环请对控制器右键（那条路不进燃料槽）。
            return false;
        }

        // 只塞 1 个：insertItem 返回放不下的余量，空 = 成功。
        ItemStack remainder = this.inputHandler.insertItem(0, stack.copyWithCount(1), false);
        if (!remainder.isEmpty()) {
            return false;   // 塞不下：槽已满（= 本 tick 吞吐上限已满足）
        }
        setChanged();
        return true;
    }

    // ---- 兼容卡（§6.5 / §7.4）-------------------------------------------------------------

    private void onCardChanged() {
        setChanged();
        invalidateCapabilities();
        if (this.level != null) {
            markForUpdate();
        }
    }

    /** 卡槽处理器（破坏时 {@code addAdditionalDrops} 会把卡掉出来）。 */
    public ItemStackHandler getCardHandler() {
        return this.cardHandler;
    }

    /** 是否装了兼容卡（装了以后 AE 直出停用，改走 FE 缓冲，§6.5）。 */
    public boolean hasCompatCard() {
        return this.cardHandler.getStackInSlot(0).is(ModItems.VOID_COMPAT_CARD.get());
    }

    // ---- 量子纠缠奇点槽（与外部 ME 网络配对）-----------------------------------------------

    /**
     * 判定一个栈是不是 AE2 的「量子纠缠奇异点」。
     *
     * <p>只认 {@code AEItems.QUANTUM_ENTANGLED_SINGULARITY} 本体，不做「同 tag 也算」的放宽：
     * 那个物品的身份就是它的频率组件，任何近似物都进不了这个槽。
     * 用 {@code ItemDefinition#is(ItemStack)} 而不是比 {@code getItem()}：
     * 后者对「物品正确但 NBT/组件被换过」的伪造栈同样返回 true。</p>
     *
     * <p><b>它不检查频率</b>：未配对的奇点也是合法物品，核心要能收下并显示「未配对」。
     * 是否需要真的能连，由 {@link dev.voidcore.compat.ae2.CoreQuantumLink} 判断。</p>
     */
    public static boolean isQuantumSingularity(ItemStack stack) {
        return !stack.isEmpty() && AEItems.QUANTUM_ENTANGLED_SINGULARITY.is(stack);
    }

    /**
     * 奇点槽处理器（容量 1）。
     *
     * <p><b>不</b>注册 {@code Capabilities.ItemHandler}：这是玩家手动放入的配对件，
     * 开放自动化等于允许远程抢占网络（见字段注释）。</p>
     */
    public ItemStackHandler getQuantumSingularityHandler() {
        return this.quantumSingularityHandler;
    }

    /** 当前与外部 ME 网络的连接状态（要么真实连通，要么说明为什么不通）。 */
    public QuantumLinkState getQuantumLinkState() {
        return this.quantumLink.getState();
    }

    /**
     * 奇点槽内容变化：落盘 + 立即重连（不等下一次 tick 节流）。
     *
     * <p>立即处理是刻意的：玩家拔下配对件的同一瞬间，网络就该断开 ——
     * 若等下一个 tick，中间那段时间里核心仍然在给一个「已经不该属于它」的网络供电。</p>
     */
    private void onQuantumSingularityChanged() {
        setChanged();
        if (this.level != null && !this.level.isClientSide()) {
            this.quantumLink.onSlotChanged(this.level);
        }
    }

    /**
     * 多方块建造流程（另一 worker 的引擎）。
     *
     * <p>本类只负责「每 tick 驱动一次」与「生命周期结束时取消」，不实现任何建造行为。</p>
     */
    public StructureConstruction getStructureConstruction() {
        return this.construction;
    }

    /**
     * 破坏时把卡槽里的兼容卡加入掉落（PLAN §7.4）。
     *
     * <p>AE2 的 {@code AEBaseEntityBlock#onRemove} 在移除前调用 BE 的这个钩子，并把列表里的栈
     * 生成成掉落物；方块本体由 {@code data/voidcore/loot_table/blocks/power_core.json} 负责，
     * 所以这里**只**加卡，别再加方块本体（PLAN §10.3 U10：双掉时只保留一处）。</p>
     *
     * <h2>阶段 3：产物缓冲区里的东西也必须掉出来</h2>
     * <p>{@link dev.voidcore.upgrade.queue.craft.CraftIngestBuffer} 里装的是
     * <b>已经由 AE2 交付、但 ME 网络当时收不下</b>的合成产物。它与卡槽、输入槽的性质
     * 完全一样：都是「玩家资产，暂存在这个方块里」。方块被拆时若不掉落，
     * 那些物品就随 BE 一起被丢弃 —— 而且<b>没有任何日志</b>，因为
     * {@code flushIngestBuffer} 再也不会被调用。</p>
     *
     * <p>更糟的是：缓冲区内容会随存档一起消失，而 {@code CraftTicket} 侧
     * 可能已经记录「这一单 DONE」。于是玩家看到「升级没买到、材料也没了」，
     * 且查不出原因。所以这里必须把它们**真的掉落成物品**。</p>
     *
     * <h2>顺序：先掉落，后清空</h2>
     * <p>与上面三个槽一致 —— 先 {@code copy()} 进 drops，再清空内部。
     * 反过来的话，一次 {@code setStackInSlot(EMPTY)} 触发的连带逻辑
     * （{@code onContentsChanged} 等）会让物品在「已经掉出去」和「还在账上」
     * 之间出现一个窗口。</p>
     *
     * <h2>无法解析的物品 id</h2>
     * <p>缓冲区用字符串 id 存物品（零 MC 依赖的代价）。若某个 id 已经解析不出来
     * （整合包换过），那件物品<b>确实救不回来</b> —— 记一条 ERROR 并计入
     * {@code clear()}，绝不静默丢掉：「有一件东西没了」必须留下痕迹。</p>
     */
    @Override
    public void addAdditionalDrops(Level level, BlockPos pos, java.util.List<ItemStack> drops) {
        super.addAdditionalDrops(level, pos, drops);

        // ---- ① 先收拾「合成侧」的两件在途状态 ----
        //
        // 【为什么必须在这里、且在掉落之前】
        // 方块正在被拆：这一颗核心不会再收到 tick，{@code flushIngestBuffer} 也不会再跑。
        // 若此刻还挂着一个后台计算或一张活跃 link，它们会随 BE 一起消失，
        // 而 AE2 那边的 CPU 仍在按那张旧 link 扣料、投料 —— 投到一棵已经不存在的
        // 请求方上，产物直接蒸发，且没有任何日志（因为 jobStateChange 也到不了了）。
        //
        // 顺序：先作废进行中的计算（它可能马上会提交），再取消已提交的单。
        // 反过来说，chunk 卸载<b>不</b>走这里 —— 那时方块还在，重载后 AE2 会重新认领
        // 已提交的单，必须继续保留（见 onChunkUnloaded 与 cancelCraftsOnDestruction 的说明）。
        cancelCraftsOnDestruction();

        // ---- ② 再掉落玩家资产（卡 / 燃料 / 奇点 / 产物缓冲区）----
        ItemStack card = this.cardHandler.getStackInSlot(0);
        if (!card.isEmpty()) {
            drops.add(card.copy());
            this.cardHandler.setStackInSlot(0, ItemStack.EMPTY);
        }
        // 输入槽里还没被吞掉的燃料也不能凭空消失（破坏瞬间最多滞留一 tick 的量）。
        ItemStack input = this.inputHandler.getStackInSlot(0);
        if (!input.isEmpty()) {
            drops.add(input.copy());
            this.inputHandler.setStackInSlot(0, ItemStack.EMPTY);
        }
        // 配对奇点必须掉出来：它是玩家亲手放进来的、带唯一频率的可交易物品，
        // 丢失等于让他的另一座基地网络永久失联。先清空再掉落（只掉一次），
        // 因为 setStackInSlot 会触发 onContentsChanged → 连接随之断开，
        // 这样不会出现「物品已经掉在地上、核心还连着那个网络」的窗口。
        ItemStack singularity = this.quantumSingularityHandler.getStackInSlot(0);
        if (!singularity.isEmpty()) {
            ItemStack dropped = singularity.copy();
            this.quantumSingularityHandler.setStackInSlot(0, ItemStack.EMPTY);
            drops.add(dropped);
        }
        dropIngestBuffer(drops);
    }

    /**
     * 方块真的被拆时收拾合成侧的状态：作废进行中的计算 + 取消当前活动单。
     *
     * <h2>为什么它必须是最先做的</h2>
     * <p>{@link #addAdditionalDrops} 被调用时，这颗 BE 已经不会再 tick 了：
     * {@code flushIngestBuffer} 不再跑、{@code jobStateChange} 若迟到也无处落地。
     * 于是任何「活着时才有意义」的状态都必须在这里清掉，否则它会随着 BE 一起消失，
     * 而外部世界（AE2 的 CPU、合成单存档）还保留着它的影子。</p>
     *
     * <h2>两件事、两个理由</h2>
     * <ol>
     *   <li><b>作废进行中的计算</b>：那个后台 Future 仍在算一棵配方树，而它算完之后
     *       会走 {@code tickCrafting} → {@code submitJob}。方块都没了，那次提交
     *       要么被 {@code CORE_GONE} 拒（白算），要么在竞态边缘真的提交成功 ——
     *       后者会留下一张无人跟踪的合成（材料照扣、产物投给一个不存在的 requester）。
     *       作废（清槽让 token 过期 + {@code cancel(true)}）把这条路彻底堵死。</li>
     *   <li><b>取消当前活动单</b>：那张 link 还挂在 AE2 的 CPU 上，材料已被扣住。
     *       不取消的话它会继续跑完并把产物投给已消失的 requester —— 产物直接丢失且无日志。
     *       取消之后 CPU 会把中间产物 dump 回网络，材料账最终自己平掉。</li>
     * </ol>
     *
     * <h2>为什么<b>不</b>在这里清 registry</h2>
     * <p>活动槽的释放只由 AE2 的权威回调（{@code jobStateChange}）与人工确认两条路负责
     * （见 {@code CraftTicketRegistry} 的裁决）。方块被拆之后那个回调可能到不了，
     * 但那不是「我们应该自己伪造一个终局」的理由 —— 伪造会让「退款是否已到」
     * 这个问题永远失去答案。这里只发取消请求，收尾交给 nexus。
     * 落盘时 {@code saveToTag} 仍会把这张单写进存档，下次恢复时它会被如实读出，
     * 由孤儿诊断流程接手。</p>
     *
     * <h2>与 chunk 卸载的分界</h2>
     * <p>{@code onChunkUnloaded} / {@code setRemoved} <b>不</b>取消已提交的单：
     * 区块卸载时方块依然存在，重载后 AE2 会通过 {@code getRequestedJobs} 重新认领那张 link
     * （见 {@code CoreCraftingRequester#invalidateRecovery} 的说明）。
     * 只有「真的被拆」才会走到本方法，所以本方法才是该放弃旧单的那一处。</p>
     */
    private void cancelCraftsOnDestruction() {
        // ① 作废进行中的计算。它同时清槽（让迟到的结果 token 过期）与 cancel Future。
        //    why 写清场景：这条日志是「为什么那次计算没了」的唯一线索。
        this.craftingRequester.abandonPendingCalculation("核心方块被破坏");

        // ② 取消活动单（两段式：这里只发请求，槽要等 AE2 的权威回调才释放）。
        var active = this.craftTickets.activeTicket();
        if (active == null) {
            return;   // 绝大多数情况：没有单在跑
        }
        boolean requested = this.craftingRequester.cancelActiveCraft(active.craftId());
        VoidCore.LOGGER.info(
                "[voidcore] 核心被破坏，已请求取消活动合成单（craftId={}，{}，请求{}）",
                active.craftId(), active.describe(),
                requested ? "已发出" : "未发出（该单已非活动）");
    }

    /**
     * 把产物缓冲区里的物品加入掉落列表并清空它。
     *
     * <p>抽成独立方法是为了让「破坏了就必须掉出来」这条规则有<b>一个</b>实现点，
     * 也让它能在测试与诊断里被单独说明。调用点只有 {@link #addAdditionalDrops}。</p>
     *
     * @param drops 掉落列表（非 {@code null}）
     */
    private void dropIngestBuffer(java.util.List<ItemStack> drops) {
        if (this.ingestBuffer.isEmpty()) {
            return;   // 绝大多数情况：缓冲区是空的，零成本返回
        }
        for (var entry : this.ingestBuffer.snapshot()) {
            net.minecraft.world.item.Item item = itemOf(entry.itemId());
            if (item == null) {
                // 解析不出来（物品被移除 / id 写错）：这件物品救不回来了。
                // 记 ERROR 而不是静默丢弃 —— 玩家资产少了必须有痕迹。
                VoidCore.LOGGER.error(
                        "[voidcore] 核心被破坏时，产物缓冲区里的 {} x {} 无法解析成物品，"
                                + "这部分已丢失（缓冲区 {}）",
                        entry.amount(), entry.itemId(), this.ingestBuffer.describe());
                continue;
            }
            // 按最大堆叠拆成多个 ItemStack：一条缓冲记录可能是 300 个物品，
            // 直接 new ItemStack(item, 300) 会得到一个非法栈（>64），
            // 而 Platform.spawnDrops 对非法栈的行为不确定（可能只掉一个）。
            int maxStack = Math.max(1, new ItemStack(item).getMaxStackSize());
            long remaining = entry.amount();
            while (remaining > 0L) {
                int chunk = (int) Math.min((long) maxStack, remaining);
                drops.add(new ItemStack(item, chunk));
                remaining -= chunk;
            }
            VoidCore.LOGGER.info("[voidcore] 核心被破坏，产物缓冲区里的 {} x {} 已加入掉落",
                    entry.amount(), entry.itemId());
        }
        // 掉完再清空：清空之后 flushIngestBuffer 不再看到它们，
        // 而它们已经在 drops 里等着被生成成实体。
        this.ingestBuffer.clear();
    }

    /**
     * 物品 id → {@code Item}；非法 id 或 {@code AIR} 返回 {@code null}。
     *
     * <p>与 {@code PowerCoreCraftEnvironment#itemKeyOf} 的口径一致：
     * 空 id / 解析失败 / {@code AIR} 都不该被当成「能掉出来的物品」。</p>
     */
    @Nullable
    private static net.minecraft.world.item.Item itemOf(String itemId) {
        if (itemId == null || itemId.isBlank()) {
            return null;
        }
        var rl = net.minecraft.resources.ResourceLocation.tryParse(itemId);
        if (rl == null) {
            return null;
        }
        net.minecraft.world.item.Item item =
                net.minecraft.core.registries.BuiltInRegistries.ITEM.get(rl);
        if (item == null || item == net.minecraft.world.item.Items.AIR) {
            return null;
        }
        return item;
    }

    // ---- 存档（§7.2）----------------------------------------------------------------------

    /**
     * 追加存档。AE 基类已在这里存节点数据，先调 {@code super} 再写自己的键。
     *
     * <p>**不要**覆写 {@code loadAdditional}：AE 基类把它声明成 {@code final}，
     * 可覆写的读档钩子是 {@link #loadTag(CompoundTag, HolderLookup.Provider)}。</p>
     */
    @Override
    public void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (this.materialResonanceIdentityStatus == MaterialResonanceIdentityStatus.INVALID
                || this.materialResonanceCoreId == null) {
            tag.remove(NBT_CORE_ID);
            tag.putString(NBT_CORE_ID_STATUS, CORE_ID_STATUS_INVALID);
        } else {
            tag.putUUID(NBT_CORE_ID, this.materialResonanceCoreId);
            tag.remove(NBT_CORE_ID_STATUS);
        }
        tag.putDouble(NBT_CONTACT, this.contact);
        tag.putDouble(NBT_EMA, this.emaRate);
        tag.putDouble(NBT_WASTE, this.wasteAccum);
        // 下降进度也要存档：不存的话重进世界会让「进行中的 1000 秒衰减」从头重来，
        // 玩家反复退出重进就能把联系度永久钉高（等于绕过衰减机制）。
        tag.putLong(NBT_CONTACT_DECAY_START, this.contactDecayStartTick);
        tag.putDouble(NBT_CONTACT_DECAY_FROM, this.contactDecayFrom);
        // M2-061：吞噬节流进度也必须存档。不存的话重进世界会让「距上次吞噬多久」
        // 归零（= 立即可吞），玩家反复重进就能把吞噬频率钉在最高 —— 与上面
        // 下降进度同一个理由。
        tag.putLong(NBT_LAST_CONSUME_TICK, this.lastConsumeTick);
        if (this.matterQuotaRotation != 0) {
            tag.putInt(NBT_MATTER_QUOTA_ROTATION, this.matterQuotaRotation);
        }
        // M2-006：存档迁移。只写新格式 "upg2"（契约 §2.5），且**并进** BE 的 tag 而不是覆盖 ——
        // UpgradeLevels.save() 返回的是「只含 upg2 一个键的独立 tag」，直接 tag.put(...) 会
        // 覆盖不了别的键，但这里仍按「逐键并入」的写法，保证 save() 未来多加键时自动跟进。
        CompoundTag savedLevels = this.levels.save();
        for (String key : savedLevels.getAllKeys()) {
            tag.put(key, savedLevels.get(key));
        }
        // M2-006 / 契约 §2.4「迁移后保留旧键不删」：旧格式 "upg"（int[]）在 loadTag 里被暂存，
        // 这里按读进来的原样搬回去 —— 玩家降级回旧版本时旧代码仍能读到等级，不会被静默清零。
        // 没有旧键（新档）就不写，旧格式从此不再产生（§2.5）。
        if (this.legacyLevels != null) {
            tag.putIntArray(NBT_LEVELS_LEGACY, this.legacyLevels);
        }
        if (this.matterInputConfiguration.hasNonDefaultSettings()) {
            tag.put(NBT_MATTER_INPUT_CONFIG, this.matterInputConfiguration.toTag());
        }
        tag.put(NBT_CARD, this.cardHandler.serializeNBT(registries));
        tag.put(NBT_INPUT, this.inputHandler.serializeNBT(registries));
        // 量子奇点：空槽不写键（保持零字节产生，与上面「没有合成单就不写键」同一风格）。
        // 只在有内容时写 → 旧档读回来依旧是空槽，不会因缺失键而产生误补。
        if (!this.quantumSingularityHandler.getStackInSlot(0).isEmpty()) {
            tag.put(NBT_QUANTUM_SINGULARITY,
                    this.quantumSingularityHandler.serializeNBT(registries));
        }
        // M2-001-B：FE 缓冲改 double，必须用 putDouble。旧存档里的同键 INT 值在 loadTag 里升级。
        tag.putDouble(NBT_FE, this.feStored);

        // ---- 结晶账本 ----
        //
        // 【只写一个复合键，且只在有非默认值时才写】
        // ① 「一个复合键」是掉落表的硬依赖：copy_custom_data 的 op 按路径复制，
        //    写成四个平铺键就得四条 op，以后加字段还得同步改 loot json；
        // ② 「有非默认值才写」与上面「空槽不写键」同一风格：新核心零字节产生，
        //    读档侧的「缺键 = 全默认」正好接住。
        //
        // 键名由 CoreProgression 的四个常量给出（unlocked / residue / pending / invested），
        // 掉落表里的路径字符串必须与它们逐字一致 —— 合约测试在
        // PowerCoreLootContractTest 里锁这条。
        if (this.crystalReturnUnlocked || this.crystalResidueHundredths != 0
                || this.pendingCrystals != 0L || this.weavingInvested != 0) {
            tag.put(NBT_PROGRESSION, saveProgression());
        }

        // M2-005：面配置已删除（固定「顶面进、四周出」）。这里**什么都不写**，
        // 旧存档里遗留的 "sides" 键在 loadTag 里被显式忽略（不再读取），
        // 不报错也不迁移 —— 它已经没有任何语义了。

        // ---- 阶段 2A：合成单的 link 与 sidecar ----
        //
        // 只有 link 会被 AE2 用来重建 nexus 关联；sidecar（nodeId/itemId/amount）
        // 是 AE2 完全不认识的「这单是给哪个队列项的」，必须我们记。
        // 没有这张单时不写键（新档 / 从没合成过），保持零字节产生。
        this.craftingRequester.saveToTag(tag);

        // ---- 自动升级队列 ----
        //
        // 队列是**玩家排的计划表**，不属于任何一个终端（终端可能丢失、可能有多把、
        // 可能跨维度），所以它跟核心一起落盘。
        //
        // 【为什么本轮才补】在此之前 upgradeQueue 从未进过 NBT —— 重启即丢。
        // 那等于「每次开服都要重排」，而自动研究与队列调度的全部工作
        // 都会在服务器重启后静默归零。
        //
        // 复用 CoreCraftingRequester 的 CompoundTagNode 适配器（见 wrap 的注释）：
        // 两份 TagNode 实现迟早在「缺键/类型不符」上漂移。
        dev.voidcore.upgrade.queue.UpgradeQueueCodec.encode(
                dev.voidcore.upgrade.queue.craft.CoreCraftingRequester.wrap(tag),
                this.upgradeQueue);
    }

    @Override
    public void loadTag(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadTag(tag, registries);
        if (tag.contains(NBT_CORE_ID_STATUS)) {
            this.materialResonanceCoreId = null;
            this.materialResonanceIdentityStatus = MaterialResonanceIdentityStatus.INVALID;
            this.materialResonanceIdentityNeedsSave = true;
        } else if (!tag.contains(NBT_CORE_ID)) {
            if (this.materialResonanceIdentityStatus != MaterialResonanceIdentityStatus.MIGRATED
                    || this.materialResonanceCoreId == null) {
                this.materialResonanceCoreId = UUID.randomUUID();
            }
            this.materialResonanceIdentityStatus = MaterialResonanceIdentityStatus.MIGRATED;
            this.materialResonanceIdentityNeedsSave = true;
        } else if (tag.hasUUID(NBT_CORE_ID)) {
            UUID loadedCoreId = tag.getUUID(NBT_CORE_ID);
            if (isLegalMaterialResonanceCoreId(loadedCoreId)) {
                this.materialResonanceCoreId = loadedCoreId;
                this.materialResonanceIdentityStatus = MaterialResonanceIdentityStatus.VALID;
            } else {
                this.materialResonanceCoreId = null;
                this.materialResonanceIdentityStatus = MaterialResonanceIdentityStatus.INVALID;
                this.materialResonanceIdentityNeedsSave = true;
            }
        } else {
            this.materialResonanceCoreId = null;
            this.materialResonanceIdentityStatus = MaterialResonanceIdentityStatus.INVALID;
            this.materialResonanceIdentityNeedsSave = true;
        }
        // 损坏/被改过的存档也不能把 NaN 或负值带进公式（CoreMath 的边界假设）。
        this.contact = CoreMath.sanitizeContact(tag.getDouble(NBT_CONTACT));
        // 单靠 Math.max 挡不住损坏存档。ema 一旦是 NaN 会沿 EMA 递推永久污染，
        // 表现为「玩家一直投料但联系度永远停在 0」且不自愈。
        this.emaRate = sanitizeNonNegative(tag.getDouble(NBT_EMA));
        this.wasteAccum = sanitizeNonNegative(tag.getDouble(NBT_WASTE));
        // 联系度下降进度（旧存档没有这两个键 → 读成 -1 / 0，即「没有下降在进行」，
        // 这与旧版的语义一致：旧版没有下降进度这个概念）。
        this.contactDecayStartTick = tag.contains(NBT_CONTACT_DECAY_START)
                ? tag.getLong(NBT_CONTACT_DECAY_START) : -1L;
        // M2-061：吞噬节流进度。旧存档没有这个键 → -1（= 下一个 tick 立即允许吞），
        // 与「新核心」同一路径，不会让老存档卡住。
        this.lastConsumeTick = tag.contains(NBT_LAST_CONSUME_TICK)
                ? tag.getLong(NBT_LAST_CONSUME_TICK) : -1L;
        this.matterQuotaRotation = Math.floorMod(tag.getInt(NBT_MATTER_QUOTA_ROTATION),
                ChannelQuotaAllocator.Channel.values().length);
        this.contactDecayFrom = CoreMath.sanitizeContact(tag.getDouble(NBT_CONTACT_DECAY_FROM));
        // 旧存档里的 "pending" 键已废弃：不读、不报错（getDouble 缺失即 0，这里根本不碰）。
        // M2-001-B：feStored 由 int 升级为 double。旧存档的 "fe" 是 TAG_INT，
        // 而 CompoundTag.getDouble 读 INT 会返回 0（不是抛错），所以必须先探测类型再取，
        // 否则所有老存档的 FE 缓冲会被静默清零（对玩家是"凭空丢电"）。
        double loadedFe = 0.0D;
        if (tag.contains(NBT_FE, Tag.TAG_DOUBLE)) {
            loadedFe = tag.getDouble(NBT_FE);       // 新存档
        } else if (tag.contains(NBT_FE, Tag.TAG_INT)) {
            loadedFe = tag.getInt(NBT_FE);          // 旧存档，无损升级为 double
        }
        // 损坏存档不能把 NaN/负值带进核算（NaN 会污染下面的 min/加法，永远吐不出来）。
        if (Double.isNaN(loadedFe) || Double.isInfinite(loadedFe)) {
            loadedFe = 0.0D;
        }
        this.feStored = Math.max(0.0D, loadedFe);

        // M2-006：存档迁移。等级改由 UpgradeLevels 按节点 ID 存（契约 §2.2 / §2.3）：
        // 它会自己分派三种情况 —— 有 "upg2" 读新格式、只有旧 "upg" 按 §2.4 的迁移表逐下标转换、
        // 两者都没有则返回 empty()。旧实现那套「按下标复制较短前缀」的逻辑（连同它针对
        // 「M1 存档长度 5 → 6」的兼容注释）已整体删除：那种前缀复制正是「节点顺序即身份」的产物，
        // 一旦节点重排就会错位，现在由迁移表（冻结的历史顺序）一次性兜住。
        this.levels = UpgradeLevels.load(tag);
        this.matterInputConfiguration = tag.contains(NBT_MATTER_INPUT_CONFIG, Tag.TAG_COMPOUND)
                ? MatterInputConfiguration.fromTag(tag.getCompound(NBT_MATTER_INPUT_CONFIG))
                : MatterInputConfiguration.defaults();
        // 契约 §2.4「迁移后保留旧键不删」：旧键在**被读的这张 tag** 里，而写档用的是新 tag，
        // 所以先按原样暂存，交给 saveAdditional 搬回去（理由见 legacyLevels 的注释）。
        if (tag.contains(NBT_LEVELS_LEGACY, Tag.TAG_INT_ARRAY)) {
            this.legacyLevels = tag.getIntArray(NBT_LEVELS_LEGACY).clone();
        } else {
            this.legacyLevels = null;   // 新档：没有任何旧键可搬
        }
        if (tag.contains(NBT_CARD)) {
            this.cardHandler.deserializeNBT(registries, tag.getCompound(NBT_CARD));
        }
        if (tag.contains(NBT_INPUT)) {
            this.inputHandler.deserializeNBT(registries, tag.getCompound(NBT_INPUT));
        }
        // 量子奇点：旧存档没有这个键 → 保持构造时的新空槽（不能凭空补一个配对件）。
        // 有键但内容不是配对件（存档被改过/物品被别的模组移除）：handler 的谓词不参与
        // 反序列化，所以这里显式清洗 —— 否则一个非法栈会被当成「有频率」参与连接判定。
        if (tag.contains(NBT_QUANTUM_SINGULARITY)) {
            this.quantumSingularityHandler.deserializeNBT(
                    registries, tag.getCompound(NBT_QUANTUM_SINGULARITY));
            if (!isQuantumSingularity(this.quantumSingularityHandler.getStackInSlot(0))) {
                this.quantumSingularityHandler.setStackInSlot(0, ItemStack.EMPTY);
            }
        }

        // ---- 结晶账本（必须在 this.contact 已被读完之后）----
        //
        CoreProgression loaded = readProgression(tag);
        this.crystalResidueHundredths = loaded.residueHundredths();
        this.pendingCrystals = loaded.pendingCrystals();
        this.weavingInvested = loaded.weavingInvested();
        // 已达门槛的旧核心在载入时解锁，结晶从下一批实际消耗开始结算。
        this.crystalReturnUnlocked = loaded.unlocked() || CrystalReturn.unlockedAt(this.contact);

        // nextCrystalInsertTick 不落盘：运行期事实，重载后立即允许尝试（0 = 现在就可以）。
        this.nextCrystalInsertTick = 0L;

        // M2-005：旧存档里的 "sides" 键已被忽略 —— 面语义改成固定的「顶面进、四周出」，
        // 玩家不再配置，所以这个键读进来也没有去处。刻意**不删**旧键、也不报错：
        // 万一玩家降级回旧版本，旧代码仍能读到它（虽然值已无意义），不会崩。

        // ---- 阶段 2A：恢复合成单（必须先于任何新提交）----
        //
        // 【顺序是硬约束】AUTO_UPGRADE_QUEUE_DESIGN.md 的串行策略要求
        // 「先恢复旧 link，再允许队列提交新任务」。若反了，区块重载后的头几 tick 里
        // 旧任务还没重挂进 AE2 的 nexus，调度器却以为活动槽是空的，
        // 于是提交第二单 —— 两单并行、两笔账改同一份 ME 库存。
        //
        // 恢复出来的单状态一律置 UNKNOWN（盘上的 done/canceled 是保存瞬间的快照，
        // 且 nexus 关联不持久化），但它仍占用活动槽，所以调度器不会重复提交。
        // 真正的结论由 AE2 在网格重连后通过 jobStateChange 给出。
        this.craftingRequester.restoreFromTag(tag);

        // ---- 自动升级队列（放在合成单恢复之后）----
        //
        // 顺序理由：合成单恢复会重建「某个队列项正在合成」这一事实，
        // 而队列恢复决定「还有哪些项待办」。先恢复单、再恢复队列，
        // 让「活动单对应的那一行」在队列里找到位置时已经存在 ——
        // 反过来则会在头几 tick 出现「有一单在跑，但队列里查不到它属于哪一项」。
        //
        // 不恢复 pendingRemoval（运行期事实，见 UpgradeQueue#restore 的注释）。
        java.util.List<String> droppedQueueEntries = new java.util.ArrayList<>();
        int restoredQueue = dev.voidcore.upgrade.queue.UpgradeQueueCodec.decodeInto(
                dev.voidcore.upgrade.queue.craft.CoreCraftingRequester.wrap(tag),
                this.upgradeQueue,
                droppedQueueEntries);
        for (String reason : droppedQueueEntries) {
            VoidCore.LOGGER.warn("[voidcore] {}", reason);
        }
        if (restoredQueue > 0) {
            VoidCore.LOGGER.debug("[voidcore] 队列已恢复 {} 项", restoredQueue);
        }

        // ---- 重启之后「待移除」标记的去向（刻意不重建）----
        //
        // pendingRemoval 不落盘（它是运行期事实）。所以重启后可能出现这种状态：
        // 玩家删过一项 → 标记丢失 → 队列项还在 → 活动单被恢复成 UNKNOWN 占着槽。
        //
        // 【为什么**不**在恢复时把它重建成「待移除」】
        // 那样做看起来更「记得住玩家意图」，但它有一个更坏的失败模式：
        // 若那张单最终被判成 ORPHANED（等人工处理，可能永远等不到），
        // 队列项就会**永久停在待移除**——玩家既删不掉它，也没有任何命令能解开，
        // 只能手动改存档。而 pendingRemoval 一旦存在，remove()/removeByPlayer()
        // 都会被拒绝（那是两段式的核心保护，不能为这种情况开口子）。
        //
        // 正确的恢复方式是**让玩家再说一次**：他再执行一次 queue remove，
        // 命令层会看到活动单仍在，于是重新标记待移除 —— 意图被如实重放，
        // 而不是由一个猜测性重建来代表。
        //
        // 代价是玩家可能发现「我删过的项又回来了」。但那最多是一次重复操作，
        // 而永久卡死的项是不可恢复的。两害相权，选择可重复操作的那一侧。
    }

    /**
     * 把当前四个字段打包成 {@code progression} 复合键（唯一写入口）。
     *
     * <p>走 {@link CoreProgression} 的 {@code toMap()} 而不是手写四个 {@code put}：
     * 存档键名与纯逻辑层用的是同一批常量，掉落表里那三条 op 的路径才有唯一来源。</p>
     */
    private CompoundTag saveProgression() {
        CoreProgression current = new CoreProgression(this.crystalReturnUnlocked,
                this.crystalResidueHundredths, this.pendingCrystals, this.weavingInvested);
        Map<String, Long> map = current.toMap();
        CompoundTag out = new CompoundTag();
        // 用布尔/整数/long 的**原生类型**写，而不是统一写成 long：
        // 这样 NBT 在游戏内调试器里可直接读，且 unlocked 是真正的 TAG_BYTE。
        out.putBoolean(CoreProgression.KEY_UNLOCKED,
                map.getOrDefault(CoreProgression.KEY_UNLOCKED, 0L) != 0L);
        out.putInt(CoreProgression.KEY_RESIDUE,
                toInt(map.getOrDefault(CoreProgression.KEY_RESIDUE, 0L)));
        out.putLong(CoreProgression.KEY_PENDING,
                map.getOrDefault(CoreProgression.KEY_PENDING, 0L));
        out.putInt(CoreProgression.KEY_INVESTED,
                toInt(map.getOrDefault(CoreProgression.KEY_INVESTED, 0L)));
        return out;
    }

    /**
     * 从存档 tag 里读 {@code progression} 复合键（缺键 / 类型不符 → 全默认）。
     *
     * <p>读的时候刻意**不在这里**做漂移的老档引导 —— 那一步需要 {@code this.contact}，
     * 放在 {@code loadTag} 里紧挨着调用点，顺序才不会被人挪乱。</p>
     */
    private static CoreProgression readProgression(CompoundTag tag) {
        if (tag == null || !tag.contains(NBT_PROGRESSION, Tag.TAG_COMPOUND)) {
            return CoreProgression.initial();
        }
        return CoreProgression.fromMap(mapOfProgression(tag.getCompound(NBT_PROGRESSION)));
    }

    /** long → int 的夹取收窄（存档里的值可能被手改成越界）。 */
    private static int toInt(long value) {
        return (int) Math.max((long) Integer.MIN_VALUE, Math.min((long) Integer.MAX_VALUE, value));
    }

    /**
     * 从<b>物品上</b>恢复账本与升级等级（放置核心时调用，见同一个包里的
     * {@code PowerCoreBlock#setPlacedBy}）。
     *
     * <h2>只恢复明确允许随核心物品保留的数据</h2>
     * <p>{@code progression} 是这台机器的「已发生历史」（解锁、余数、待领、编织进度），
     * 等级是玩家花钱买的进度；{@code matterInputConfig} 是输入策略配置；配额轮转游标
     * 用来保持多通道余数平局的长期公平性。
     * 卡槽 / 输入槽 / 奇点 / 产物缓冲区都由 {@code addAdditionalDrops} 掉成物品，
     * AE 节点与队列归属由 AE2 自己的生命周期负责。这里搬它们等于凭空复制资产。</p>
     *
     * <h2>为什么这里不重新判断里程碑</h2>
     * <p>物品上带着的 {@code unlocked} 就是权威：它是从同一台核心的整体账本复制下来的。
     * 若这里再看 {@code this.contact}（新建方块时刻恒为 0），会把一个已解锁核心的
     * 解锁位按「当前无联系度」判成假 —— 玩家会看到拆放核心后返还率回到 0。</p>
     *
     * @param progression 物品 {@code CUSTOM_DATA} 里的 {@code progression} 复合键（可为 {@code null}）
     * @param levelsNew   物品里的 {@code upg2} 复合键（可为 {@code null}）
     * @param legacyLevels 物品里的旧格式 {@code upg} int[]（可为 {@code null}，字节级保管）
     * @param matterInputConfig 物品里的物态输入配置（可为 {@code null}）
     * @param matterQuotaRotation 物品里的额度轮转游标（可为 {@code null}）
     */
    public void restoreFromItem(@Nullable CompoundTag itemData,
                                @Nullable CompoundTag progression,
                                @Nullable CompoundTag levelsNew,
                                @Nullable int[] legacyLevels,
                                @Nullable CompoundTag matterInputConfig,
                                @Nullable Integer matterQuotaRotation) {
        boolean changed = restoreMaterialResonanceIdentity(itemData);

        if (progression != null) {
            // 覆盖当前值：这是同一台核心搬过来的权威账本，不是「与现有值取并集」。
            CoreProgression restored = CoreProgression.fromMap(mapOfProgression(progression));
            this.crystalReturnUnlocked = restored.unlocked();
            this.crystalResidueHundredths = restored.residueHundredths();
            this.pendingCrystals = restored.pendingCrystals();
            this.weavingInvested = restored.weavingInvested();
            changed = true;
        }

        if (levelsNew != null || legacyLevels != null) {
            CompoundTag wrapper = new CompoundTag();
            if (levelsNew != null) {
                wrapper.put(dev.voidcore.logic.UpgradeLevelData.NBT_NEW, levelsNew);
            }
            if (legacyLevels != null) {
                this.legacyLevels = legacyLevels.clone();
                wrapper.putIntArray(NBT_LEVELS_LEGACY, this.legacyLevels);
            }
            this.levels = UpgradeLevels.load(wrapper);
            changed = true;
        }

        if (matterInputConfig != null) {
            this.matterInputConfiguration = MatterInputConfiguration.fromTag(matterInputConfig);
            changed = true;
        }

        if (matterQuotaRotation != null) {
            this.matterQuotaRotation = Math.floorMod(matterQuotaRotation,
                    ChannelQuotaAllocator.Channel.values().length);
            changed = true;
        }

        if (changed) {
            setChanged();
        }
    }

    private boolean restoreMaterialResonanceIdentity(@Nullable CompoundTag itemData) {
        if (itemData == null) {
            return false;
        }
        boolean hasCoreId = itemData.contains(NBT_CORE_ID);
        boolean hasStatus = itemData.contains(NBT_CORE_ID_STATUS);
        if (!hasCoreId && !hasStatus) {
            if (this.materialResonanceIdentityStatus != MaterialResonanceIdentityStatus.MIGRATED
                    || this.materialResonanceCoreId == null) {
                this.materialResonanceCoreId = UUID.randomUUID();
            }
            this.materialResonanceIdentityStatus = MaterialResonanceIdentityStatus.MIGRATED;
            return true;
        }
        if (hasStatus || !itemData.hasUUID(NBT_CORE_ID)) {
            this.materialResonanceCoreId = null;
            this.materialResonanceIdentityStatus = MaterialResonanceIdentityStatus.INVALID;
            return true;
        }
        UUID loadedCoreId = itemData.getUUID(NBT_CORE_ID);
        if (!isLegalMaterialResonanceCoreId(loadedCoreId)) {
            this.materialResonanceCoreId = null;
            this.materialResonanceIdentityStatus = MaterialResonanceIdentityStatus.INVALID;
            return true;
        }
        this.materialResonanceCoreId = loadedCoreId;
        this.materialResonanceIdentityStatus = MaterialResonanceIdentityStatus.VALID;
        return true;
    }

    private static boolean isLegalMaterialResonanceCoreId(UUID coreId) {
        return coreId.getMostSignificantBits() != 0L || coreId.getLeastSignificantBits() != 0L;
    }

    /**
     * 物品 {@code CUSTOM_DATA} 里的 {@code progression} 复合键 → 纯逻辑层的 map。
     *
     * <p>与 {@link #readProgression} 同一套「存在才读」的口径，但入参是<b>已经取出来的</b>
     * 内层 tag（物品上的那个），不是整个 BE 存档根。</p>
     */
    private static Map<String, Long> mapOfProgression(CompoundTag inner) {
        Map<String, Long> map = new java.util.LinkedHashMap<>();
        if (inner.contains(CoreProgression.KEY_UNLOCKED)) {
            map.put(CoreProgression.KEY_UNLOCKED, inner.getBoolean(CoreProgression.KEY_UNLOCKED) ? 1L : 0L);
        }
        if (inner.contains(CoreProgression.KEY_RESIDUE)) {
            map.put(CoreProgression.KEY_RESIDUE, (long) inner.getInt(CoreProgression.KEY_RESIDUE));
        }
        if (inner.contains(CoreProgression.KEY_PENDING)) {
            map.put(CoreProgression.KEY_PENDING, inner.getLong(CoreProgression.KEY_PENDING));
        }
        if (inner.contains(CoreProgression.KEY_INVESTED)) {
            map.put(CoreProgression.KEY_INVESTED, (long) inner.getInt(CoreProgression.KEY_INVESTED));
        }
        return map;
    }

    /**
     * 把存档里读出的 double 清洗成「有限且非负」。
     *
     * <p><b>为什么不能只写 {@code Math.max(0.0D, v)}</b>：按 IEEE 754，{@code Math.max(0.0, NaN)}
     * 返回的是 <b>NaN</b>（任何与 NaN 的比较都为 false，max 的实现会在比较失败时返回 NaN）。
     * 所以单靠 max 挡不住损坏存档：{@code emaRate} 一旦变成 NaN，会沿 EMA 递推
     * {@code ema = ema*(1-k) + consumed*k} 永久传播，表现为「玩家一直投料但联系度永远停在 0」，
     * 而且存档→读档会原样写回，<b>不会自愈</b>。
     *
     * <p>{@code ±Infinity} 同理必须夹掉，否则 {@code speedRatio} 与输出曲线都会失真。
     * 注意 {@code contact} 不需要走这里 —— {@link CoreMath#clamp01} 内部已显式判 NaN。</p>
     */
    private static double sanitizeNonNegative(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value) || value < 0.0D) {
            return 0.0D;
        }
        return value;
    }

    // ---- 读取（GUI / 后续切片）------------------------------------------------------------

    public double getContact() {
        return this.contact;
    }

    @Nullable
    public UUID materialResonanceCoreId() {
        return this.materialResonanceCoreId;
    }

    public MaterialResonanceIdentityStatus materialResonanceIdentityStatus() {
        return this.materialResonanceIdentityStatus;
    }

    public boolean hasUsableMaterialResonanceIdentity() {
        return this.materialResonanceCoreId != null
                && this.materialResonanceIdentityStatus != MaterialResonanceIdentityStatus.INVALID;
    }

    public MatterInputConfiguration matterInputConfiguration() {
        return this.matterInputConfiguration;
    }

    public void setMatterInputConfiguration(MatterInputConfiguration configuration) {
        this.matterInputConfiguration = java.util.Objects.requireNonNull(configuration, "configuration");
        setChanged();
    }

    public double getEmaRate() {
        return this.emaRate;
    }

    public double getWasteAccum() {
        return this.wasteAccum;
    }

    /**
     * 输入槽处理器（Slice 1 起对外暴露 {@code Capabilities.ItemHandler.BLOCK}）。
     *
     * <p>槽容量 = <b>单次吞噬批次</b>（{@link ItemStackHandler#getSlotLimit(int)} 重写），
     * 所以「能塞多少」= 「一次结算要吞多少」。物品进槽后在下一次结算时被吞噬，不留存。</p>
     *
     * <p>⚠ Phase 0 / R3：这里曾经写成「吞吐上限」，而那时的吞吐是「每 tick 几个」；
     * 现在吞吐拆成 batch（个/次）× interval（tick），容量必须跟 batch 走，
     * 否则一次结算需要的量超过槽容量，实际速率被槽容量钉死。</p>
     */
    public net.neoforged.neoforge.items.IItemHandler getInputHandler() {
        // 对外返回只进门面（不可 extractItem），见 inputView 的说明。
        return this.inputView;
    }

    // ---- 流体 / 化学品输入槽（M2-001-C2 / SIDE_CONFIG_DESIGN §2.4）--------------------------

    /**
     * 流体输入槽（懒加载）。
     *
     * <p>只有 {@code fluid_input} 已解锁、且该面是 INPUT 时，{@code ModCapabilities} 才会把它
     * 交给邻居；未解锁时既没有能力也不会有对象，物理上不存在「偷偷灌流体」的路径。</p>
     */
    public FluidInputHandler getFluidHandler() {
        if (this.fluidHandler == null) {
            this.fluidHandler = new FluidInputHandler(this);
        }
        return this.fluidHandler;
    }

    /**
     * 流体槽容量（mB）= **单次吞噬批次** × {@value #MB_PER_ITEM}。
     *
     * <p>与 {@code inputHandler.getSlotLimit()} 同一口径（Phase 0 / R3）：
     * 容量必须容得下<b>一整批</b>，否则「能灌多少」小于「一次要吞多少」，
     * 吞噬事件永远喂不满，实际速率被容量钉死在 batch 的几分之一。</p>
     *
     * <p>⚠ 不要改回 {@code throughputPerTick()}：那是「个/tick」的摊销速率
     * （默认 1），而一次吞的是「个/次」（默认 20），差 20 倍。
     * 见 {@link #currentBatch()} 的说明。</p>
     */
    public int fluidCapacityMb() {
        if (!matterFluidInputOpen()) {
            return 0;
        }
        double batch = currentBatch();
        if (!(batch > 0.0D)) {
            return 0;
        }
        // batch 的 config 范围是 [1, 1e9]，×100 后仍可能大于 int：显式夹取。
        long mb = (long) Math.floor(batch) * (long) MB_PER_ITEM;
        return (int) Math.min(mb, (long) Integer.MAX_VALUE);
    }

    /**
     * 化学品输入端口（{@code null} = 没装 Mekanism）。
     *
     * <p>主代码**只认这个中立接口**：返回值的真实类型是
     * {@code compat.mekanism.MekanismChemicalHandler}，但那是运行期才可能存在的类，
     * 所以这里绝不把它写进签名（AD-7 类隔离）。端口由 {@code MekanismCompat} 在能力注册
     * 通过反射/门面钩子挂上，见 {@link #setChemicalPort(ChemicalInputPort)}。</p>
     */
    @Nullable
    public ChemicalInputPort getChemicalPort() {
        return this.chemicalPort;
    }

    /**
     * 挂上化学品端口（只由 {@code dev.voidcore.compat.mekanism.MekanismCompat} 在确认
     * Mekanism 已加载后调用）。
     *
     * <p>接受 {@code null} 是刻意的：Mekanism 被移除/降级后调用方可以顺手把端口清掉，
     * 这时 {@link #consumeFromChemical} 会因为端口为 {@code null} 而自然停摆。</p>
     */
    public void setChemicalPort(@Nullable ChemicalInputPort port) {
        this.chemicalPort = port;
    }

    /**
     * 化学品槽的**能力实例缓存**（M2-001-C2）。
     *
     * <p>类型是 {@link Object} 而不是 {@code IChemicalHandler}：主代码绝不能出现 Mekanism 类型。
     * 真正的强类型实例由 {@code compat.mekanism.MekanismCapabilityRegistrar} 创建后塞进来，
     * 之后每次 provider 被调用都复用它 —— 否则每次重查都会 new 一个空槽，
     * 灌进去的化学品立刻丢失，表现就是「管道灌不进去」。</p>
     */
    @Nullable
    private Object chemicalHandlerCache;

    /**
     * 取化学品能力实例（{@code null} = 还没建 / 没装 Mekanism）。
     *
     * <p><b>这个方法的调用者只能是 {@code compat.mekanism} 包里的代码。</b>
     * 返回 {@link Object} 是刻意的：把返回值强类型化成 {@code IChemicalHandler} 会把 Mekanism
     * 的类型写进<b>本类（主代码）</b>的常量池，没装 Mekanism 时会 NoClassDefFoundError。
     * 真实实例由 {@link #setChemicalHandler(Object)} 从兼容包里挂进来。</p>
     */
    @Nullable
    public Object getChemicalHandler() {
        return this.chemicalHandlerCache;
    }

    /**
     * 挂上化学品能力实例（只由 {@code compat.mekanism.MekanismCapabilityRegistrar} 调用）。
     *
     * <p>缓存而不是每次新建：capability provider 每 tick 可能被多个邻居调用，
     * 每次 new 一个空槽就等于把玩家刚灌进去的化学品丢掉（表现是「管道灌不进去」）。</p>
     */
    public void setChemicalHandler(@Nullable Object handler) {
        this.chemicalHandlerCache = handler;
    }

    /**
     * 化学品槽容量（化学品单位）= **单次吞噬批次** × {@link ChemicalInputPort#UNITS_PER_ITEM}。
     *
     * <p>Phase 0 / R3：与物品槽、流体槽同一口径（batch，不是 per-tick）。
     * 没装 Mekanism 时端口不存在，容量报 0：GUI/诊断据此显示「不可用」，
     * 而不是显示一个永远装不进去的数字。</p>
     */
    public long chemicalCapacityUnits() {
        if (!matterChemicalInputOpen()) {
            return 0L;
        }
        double batch = currentBatch();
        if (!(batch > 0.0D)) {
            return 0L;
        }
        return (long) Math.floor(batch) * ChemicalInputPort.UNITS_PER_ITEM;
    }

    /** 某一项输入资源类型在当前存档里是否已解锁（GUI / 能力 provider 共用）。 */
    public boolean isUnlocked(String nodeId) {
        return NodeIds.isUnlocked(this.levels, nodeId);
    }

    // ---- 固定面语义（M2-005：用户裁决取代 AD-5 的可配置面）---------------------------------

    /**
     * 输入面：**顶面固定输入物质**。
     *
     * <p>为什么固定而不是配置：用户原话「不用配置了，默认从顶部输入，四周输出电量，
     * 原来的配置界面太突兀了」。可配置面在 GUI 里占了 6 个按钮 + 6 个同步槽 + NBT 键，
     * 玩家还得逐面点一轮才能用；固定成「顶部进、四周出」后一步都不用配。</p>
     *
     * <p>为什么只留顶面：用户原话「输入流体或其他种类时，玩家已经解锁从 ae 抽料的升级了，
     * 前期输入物品完全够用」。即前期管道喂物品只走顶面；等到需要流体/化学品时，
     * {@code ae_extract} 已经把供给转到 ME 网络上了，不需要多个物理输入面。</p>
     */
    private static final Direction INPUT_FACE = Direction.UP;

    /**
     * 该面是否接收物质（物品 / 流体 / 化学品）。
     *
     * <p>{@code side == null} 返回 {@code false}：无面查询（“任意面”）在单一输入面的
     * 语义下没有确定答案，保守地不暴露 —— 避免同一块核心被一个「无面」查询重复计数。</p>
     */
    public static boolean isInputFace(@Nullable Direction side) {
        return side == INPUT_FACE;
    }

    /**
     * 该面是否输出 FE。
     *
     * <p>除顶面以外的五个面全部输出（含 {@code side == null}：FE 是「谁都能抽」的单向出口，
     * 无面查询返回同一个 handler 不会导致重复抽取 —— 抽取实扣 {@code feStored}，
     * 多方同时抽只会更快抽干，不会凭空多出能量）。</p>
     */
    public static boolean isFeOutputFace(@Nullable Direction side) {
        return side != INPUT_FACE;
    }


    /** {@code ae_extract} 是否已解锁（GUI / 诊断可用；等级 ≥ 1 即解锁）。 */
    public boolean isAeExtractUnlocked() {
        return NodeIds.isUnlocked(this.levels, NodeIds.AE_EXTRACT);
    }

    /**
     * FE 缓冲的**内部精确值**（{@code double}）。只给 {@link FeEnergyHandler} 与核算代码用。
     *
     * <p>对外展示/能力接口一律走 {@link FeEnergyHandler#getEnergyStored()} 的向下取整版本，
     * 不要把 {@code double} 直接暴露给 GUI —— 那会让「显示 2.5 FE」与「实际可抽 2 FE」不一致。</p>
     */
    public double getFeStoredExact() {
        return this.feStored;
    }

    /**
     * 写入 FE 缓冲（仅供 {@link FeEnergyHandler#extractEnergy} 与直存结账扣账用）。
     *
     * <p><b>为什么不再夹到 {@code feBufferCapacity}</b>：容量是「还能不能再进」的门槛，
     * 不是「账上最多能有多少」的上限。玩家把 {@code economy.feBufferCapacity} 改小之后，
     * 缓冲里合法存在高于新上限的<b>遗留存量</b>；若在这里夹掉，
     * 下一次任何提取（哪怕只抽 1 FE）都会把超出部分静默没收 —— 玩家看到的是「调小配置就丢电」。
     * 遗留存量应当仍然可被邻居抽走、也可被 ME 直存取走。</p>
     *
     * <p>净增长由 {@link dev.voidcore.logic.FeRouting#settle} 负责（它只把<b>新发电量</b>
     * 夹到剩余空间），所以本方法只做「不信任调用方」的清洗：NaN / 负数归零，{@code +∞} 夹到上限。</p>
     */
    public void setFeStoredExact(double value) {
        if (Double.isNaN(value) || value <= 0.0D) {
            this.feStored = 0.0D;
        } else {
            this.feStored = Math.min(value, MAX_FE_STORED);
        }
        setChanged();
    }

    /** 当前 FE 存量（向下取整，GUI/诊断用；与能力接口口径一致）。 */
    public int getFeStored() {
        double stored = this.feStored;
        if (Double.isNaN(stored) || stored <= 0.0D) {
            return 0;
        }
        return (int) Math.floor(Math.min(stored, (double) Integer.MAX_VALUE));
    }

    /**
     * FE 能力门面（{@code ModCapabilities} 注册 {@code Capabilities.EnergyStorage.BLOCK} 时返回它）。
     *
     * <p>懒加载缓存：能力查询每 tick 可能被多个邻居调用，每次 new 一个只是浪费，
     * 而且 handler 是无状态转发壳（真值在 BE 字段里），所以单例安全。</p>
     */
    public FeEnergyHandler getFeHandler() {
        if (this.feHandler == null) {
            this.feHandler = new FeEnergyHandler(this);
        }
        return this.feHandler;
    }

    /** 本 tick 的输出（AE/tick，含升级加成；CLIENT 侧为最后同步值，M1 不主动同步）。 */
    public double getAePerTick() {
        return this.lastAePerTick;
    }

    /** 本 tick 的带宽上限（单位/tick）。 */
    public double getBandwidth() {
        return this.lastBandwidth;
    }

    /** 投料速度比 ∈ [0,1]（“不看输入量看输入速度”的那个比值）。 */
    public double getSpeedRatio() {
        return this.lastSpeedRatio;
    }

    /**
     * 是否已接入 ME 网格（未接网时不输出，但仍推进联系度）。
     *
     * <p>AD-0：判 {@code getGrid() != null} 而非 {@code isActive()}。后者要求网络里已有电，
     * 发电设备在空网里永远等不到 → GUI 会显示“离线”假象。</p>
     */
    public boolean isOnline() {
        return getMainNode().getGrid() != null;
    }

    /** 模式名（日志用）：{@code ae} / {@code fe} / {@code offline}。 */
    public String getModeName() {
        if (hasCompatCard()) {
            return "fe";
        }
        return isOnline() ? "ae" : "offline";
    }

    /**
     * 升级等级表（M2-006：存档迁移，返回类型由 {@code int[]} 改为 {@link UpgradeLevels}）。
     *
     * <p><b>为什么返回活表而不是快照</b>：GUI 每帧逐节点取值，每次 copy 都是白分配；
     * 只读方（{@code PowerCoreMenu} 的 ContainerData）看一眼就够。
     * <b>调用方不得持有引用，也不允许遍历期间改表</b>——需要留存请显式 {@code copy()}。</p>
     *
     * <p><b>不再有「下标」语义</b>：旧签名 {@code int[] getLevels()} 让消费方用
     * {@code getLevels()[nodeIndex]} 按下标取值，这正是本次迁移要拆掉的耦合。
     * 取某节点等级请用 {@link #getLevel(String)}（按节点 id）；若手里只有下标，
     * 请先用 {@code ServerUpgradeAccess.all().get(i).id()} 换成 id 再查（见 {@code PowerCoreMenu}）。</p>
     */
    public UpgradeLevels getLevels() {
        return this.levels;
    }

    /** 某节点的当前等级；未知 id 返回 0。 */
    public int getLevel(String id) {
        return NodeIds.levelOf(this.levels, id);
    }

    /** 联系度千分比（GUI 用整型，PLAN §7.3）。 */
    public int getContactPermille() {
        return CoreMath.toContactPermille(this.contact);
    }

    /**
     * 服务端升级入口（PLAN §5.5 / §6.3 / §7.5）：{@code menu/PowerCoreMenu#clickMenuButton}
     * 与 {@code upgrade.net.UpgradeBuyRequestHandler} 都调这里，所有判定与扣料都在服务端完成。
     *
     * <h2>五步事务顺序（失败路径上一格材料都不许扣）</h2>
     * <pre>
     * ① 请求校验：player != null、不是客户端侧
     * ② 条件校验：快照可用 → 构造 UpgradePlayerState → {@link UpgradePurchaseGate#check}
     * ③ 支付：{@code Payments.pay} —— <b>必须在 setLevel 之前</b>
     * ④ 写等级：setLevel 恰好一次 + setChanged()
     * ⑤ 同步：markForUpdate()
     * </pre>
     *
     * <p><b>为什么②必须整体委托 {@link UpgradePurchaseGate}</b>：幂等闸门（「请求以为的等级
     * == 核心此刻的等级」）曾写在网络处理器的第⑤步。但升级有两条入口（终端升级树走网络包，
     * 核心菜单走 vanilla 按钮包），把闸门留在网络层就等于「菜单入口天然绕过它」；
     * 两处各写一遍则是本项目禁止的两处真相。所以它下沉到闸门里，本方法作为<b>唯一</b>
     * 扣料点只问一次 —— 两条入口共用同一条判定。</p>
     *
     * <p><b>为什么③在④之前</b>：支付有失败可能（材料不足 / 网络拒绝），而写等级不该有。
     * 反过来的顺序（先写等级再扣料）在支付失败时要么留下一次白送的升级，要么需要退款逻辑；
     * 「先付钱、再交货」把失败路径压成一条：付不成就 return，等级表一格没动。</p>
     *
     * <p><b>为什么④只写一次</b>：历史实现里连续两行 {@code setLevel(levelId, current + 1)}，
     * 写的是同样的内容。第二次是纯冗余 —— 但它会让人怀疑「是不是漏了别的处理」，
     * 也把「写等级只发生一处」这件事变得不显然（而这正是事务顺序的核心保证）。</p>
     *
     * <p><b>{@code NO_SNAPSHOT} 必须拒绝</b>：快照缺失时无法证明这次购买合法，
     * 而 fail-open（跳过校验直接放行）会让「服务端还没加载完数据包」变成一条白嫖通道。
     * 这一条同时写下 LOGGER.warn —— 它意味着服务端数据层出了问题，需要有人看见。</p>
     *
     * <p>消息全部走 {@link Component#translatable}（PLAN §9 红线 2），不发裸字符串。</p>
     *
     * @param id            节点 id（可传裸名 {@code bandwidth} 或完整写法
     *                      {@code voidcore:bandwidth}，两者都会被规范成快照口径）
     * @param player        发起升级的玩家（支付主体 + 消息接收者）
     * @param expectedLevel 请求方以为的当前等级（{@link UpgradePurchaseGate#LEVEL_UNSPECIFIED}
     *                      表示跳过幂等闸门，只供服务端内部路径使用）
     * @return {@code true} = 等级 +1 且材料已扣
     */
    public boolean tryUpgrade(String id, Player player, int expectedLevel) {
        // ---- ① 请求校验 ------------------------------------------------------------------
        if (player == null || this.level == null || this.level.isClientSide()) {
            return false;
        }

        // ---- ② 条件校验（含幂等闸门）------------------------------------------------------
        UpgradeTreeSnapshot snapshot = ServerUpgradeAccess.snapshot();
        if (snapshot == null || !ServerUpgradeAccess.isAvailable()) {
            // fail-closed：没有权威数据就什么都不做，绝不「跳过校验放行」。
            VoidCore.LOGGER.warn("[voidcore] 升级请求被拒：服务端没有可用的升级树快照"
                    + "（node={}, player={}）", id, player.getGameProfile().getName());
            player.displayClientMessage(
                    Component.translatable("voidcore.msg.upgrade.unavailable"), false);
            return false;
        }

        // 等级表 → 纯逻辑状态。**键必须落在快照的 id 口径上**（本命名空间是裸名
        // "bandwidth"，存档键却是完整写法 "voidcore:bandwidth"），所以这里按快照节点
        // 逐个用 {@link UpgradeTree#levelOf} 取值 —— 那个方法内部会走 idOf 完成两种写法的
        // 统一。直接拿 {@code asMap()} 的 {@code ResourceLocation.toString()} 当键会得到
        // "voidcore:bandwidth"，而闸门里的 {@code state.levelOf("bandwidth")} 永远查不到，
        // 表现为「所有节点都是 0 级」：满级拦不住、幂等闸门恒判过期。
        Map<String, Integer> levels = new java.util.LinkedHashMap<>();
        for (UpgradeNode candidate : snapshot.validNodes()) {
            int level = NodeIds.levelOf(this.levels, candidate.id());
            if (level > 0) {
                levels.put(candidate.id(), level);
            }
        }
        // 时代按「只有等级表」的状态推算（era 参数此刻还不该被读，给 FIRST_ERA 只是为了让
        // UpgradePlayerState 的清洗规则只有一份实现，见 state0）。
        UpgradePlayerState state = UpgradePlayerState.of(levels, computeEra(snapshot, state0(levels)), getContact());

        // 节点 id 统一成快照口径（调用方可能传 "voidcore:bandwidth" 完整写法）。
        // 快照里查不到时原样交给闸门，由它返回 NO_NODE（判定只此一处，不在这里预先拒绝）。
        String key = ServerUpgradeAccess.node(id).map(UpgradeNode::id).orElse(id);

        UpgradePurchaseGate.Decision decision =
                UpgradePurchaseGate.check(snapshot, state, key, expectedLevel);
        if (!decision.ok()) {
            rejectUpgrade(player, id, decision);
            return false;
        }

        if (!matterPortResearchAllowed(key)) {
            player.displayClientMessage(
                    Component.translatable("voidcore.msg.upgrade.matter_port_required"), false);
            return false;
        }

        // 闸门通过后仍要重新取节点与成本：判定用的是 state 里的等级，扣料用的是同一次快照，
        // 两者必须来自同一份数据，否则「判定时 1 级、扣料时按 2 级计价」这种事就会发生。
        Upgrade node = ServerUpgradeAccess.byId(key);
        if (node == null || ServerUpgradeAccess.isLocked(node)) {
            // 理论上闸门已拦过（NO_NODE），这里只是不让 null 流进 nextCost。
            player.displayClientMessage(Component.translatable("voidcore.msg.upgrade.locked"), false);
            return false;
        }
        int current = state.levelOf(key);
        UpgradeCost cost = node.nextCost(current);
        if (cost == null) {
            // 满级 / 成本表缺项：闸门已拦满级，这里兜住「成本表比等级上限短」的数据问题。
            player.displayClientMessage(Component.translatable("voidcore.msg.upgrade.max"), false);
            return false;
        }

        // M2-037（修 P0-2）：【先算好 levelId，再扣料】。
        //
        // 原实现是「先 Payments.pay 扣料，再 idOf；idOf 返 null 就 return false」——
        // 那条路径上材料已经扣掉，玩家什么都没得到，且没有退款。
        // idOf 不依赖扣料（它只把 node.id() 转成 ResourceLocation），所以可以提前算：
        // 这条失败路径在支付【之前】就返回，材料根本没动过 —— 漏洞消失，
        // 而不需要写一套退款逻辑。
        ResourceLocation levelId = NodeIds.idOf(node.id());
        if (levelId == null) {
            player.displayClientMessage(Component.translatable("voidcore.msg.upgrade.locked"), false);
            return false;
        }

        // ---- ③ 支付（必须在写等级之前）-----------------------------------------------------
        if (!Payments.pay(player, this, cost)) {
            player.displayClientMessage(Component.translatable("voidcore.msg.upgrade.insufficient"), false);
            return false;
        }

        // ---- ④ 写等级：恰好一次 -----------------------------------------------------------
        this.levels.setLevel(levelId, current + 1);
        setChanged();

        // ---- ⑤ 同步 ----------------------------------------------------------------------
        markForUpdate();

        player.displayClientMessage(Component.translatable("voidcore.msg.upgrade.ok",
                Component.translatable(node.nameKey() + ".name"), current + 1), false);
        return true;
    }

    /**
     * 兼容重载：不带期望等级，等同于「本条请求放弃幂等保护」。
     *
     * <p><b>为什么还留着它</b>：服务端内部路径（{@code PowerCoreMenu#clickMenuButton}）
     * 没有「客户端等级快照」这个概念 —— 按钮 id 只是槽位号，不是等级。
     * 让它显式走这个重载，比在调用点硬编码一个假等级安全：假等级会让
     * 「核心其实已是 1 级」的合法请求被闸门误拒，表现为「界面显示可买、点了没反应」。</p>
     *
     * <p><b>网络路径不允许走这里</b>：{@code UpgradeBuyRequestHandler} 在第一步就拒绝
     * 不带等级的请求（{@code Result.INVALID}），所以「放弃幂等」只存在于服务端自己的调用里，
     * 客户端无法利用它。</p>
     */
    public boolean tryUpgrade(String id, Player player) {
        return tryUpgrade(id, player, UpgradePurchaseGate.LEVEL_UNSPECIFIED);
    }

    /**
     * 时代推算：<b>已解锁的最高时代入口</b>的 {@code eraRank}；没有入口时回落
     * {@link UpgradePlayerState#FIRST_ERA}。
     *
     * <p><b>为什么是「最高已解锁入口」而不是「最高时代的任意节点」</b>：时代是「玩家走过了
     * 哪把钥匙」的汇总结果，不是「买了多少东西」。用入口作口径还有一个实际好处 ——
     * 它让「玩家处在某时代」与「该时代的入口已被购买」互为充要条件，
     * 于是时代门禁的豁免（入口自己不受本时代门禁约束）不会出现缝隙：
     * 只要入口被买了，时代立刻前进；时代前进后，该代的其余节点才解锁。</p>
     *
     * <p><b>与客户端同一口径</b>：{@code UpgradeTreeScreen#approximateEra} 用的是同样的规则，
     * 但那边只用于上色（客户端没有权威数据）。这里是<b>权威判定</b>，
     * 所以两者必须一致 —— 不一致的表现是「界面画成可购买、服务端拒绝」。</p>
     *
     * <p><b>为什么回落 FIRST_ERA 而不是 0</b>：0 是 {@code UpgradePlayerState.empty()} 的
     * 「未初始化」语义，拿它当新玩家会让所有非 root 节点被判定为 {@code EraLocked}
     * （见 {@link UpgradePlayerState#empty()} 的 javadoc）。新玩家/刚放置的核心应当是时代Ⅰ。</p>
     *
     * <p><b>为什么必须遍历快照而不是读节点自身</b>：「哪些节点是入口」只有快照知道
     * （数据包可增删入口），硬编码一个入口表就是第二个真相。</p>
     */
    private int computeEra(UpgradeTreeSnapshot snapshot, UpgradePlayerState levelsOnly) {
        int era = 0;
        for (UpgradeNode node : snapshot.validNodes()) {
            if (node.isEraEntry() && levelsOnly.levelOf(node.id()) >= 1) {
                era = Math.max(era, node.eraRank());
            }
        }
        return era == 0 ? UpgradePlayerState.FIRST_ERA : era;
    }

    /**
     * 当前时代等级（供队列上下文复用<b>同一套</b>推算）。
     *
     * <p><b>为什么必须公开这一个数</b>：{@code CoreQueueContext} 需要包一份
     * {@code UpgradePlayerState} 去问判定器「这个节点能不能买」，而那份状态里的
     * {@code era} 必须与购买时用的完全一致。若让上下文自己再算一遍，
     * 就会出现「队列认为前置/时代都满足、点下去被闸门拒」—— 两份推算迟早漂移。</p>
     *
     * <p>快照缺失时返回 {@link UpgradePlayerState#FIRST_ERA}：那时
     * {@code globalPause()} 已经返回 {@code SNAPSHOT_NOT_READY} 整队挂起，
     * 本值不会被真正使用，给一个保守的初始时代即可。</p>
     *
     * <p><b>不要直接拿它做安全门槛</b>：快照缺失时它返回的时代Ⅰ只是新玩家初值，
     * 不是旧存档的真实时代。需要按时代放行/拦截物资的入口一律走
     * {@link #matterEraRank()}（快照不可用时返回 {@code UNKNOWN_ERA_RANK} 并关闭）。</p>
     */
    public int currentEraRank() {
        UpgradeTreeSnapshot snapshot = ServerUpgradeAccess.snapshot();
        if (snapshot == null) {
            return UpgradePlayerState.FIRST_ERA;
        }
        return computeEra(snapshot, state0(stringKeyedLevels()));
    }

    /**
     * 把「节点 id → 等级」映射包成状态视图，<b>仅用于时代推算</b>（其时参数此刻无意义）。
     *
     * <p>单独抽出来是为了让 {@link #computeEra} 的入参只有一个「能查等级」的东西 ——
     * 若它直接吃 Map，时代推算就会与 {@link UpgradePlayerState} 的清洗规则（≤0 丢弃）
     * 分叉成两套语义。</p>
     */
    private static UpgradePlayerState state0(Map<String, Integer> levels) {
        return UpgradePlayerState.of(levels, UpgradePlayerState.FIRST_ERA);
    }

    /**
     * 把 {@link UpgradeLevels} 的 {@code Map<ResourceLocation, Integer>} 转成
     * {@link UpgradePlayerState} 期望的 {@code Map<String, Integer>}。
     *
     * <p><b>为什么需要这层转换</b>：等级表在 M2 重构后以 {@link ResourceLocation} 为键
     * （这样节点表怎么排序都不影响已存等级），而 {@code UpgradePlayerState}
     * 与 {@code UpgradeUnlockEvaluator} 仍然按裸字符串 id 判定 ——
     * 那是为了让它留在零 MC 依赖的测试源集里。</p>
     *
     * <p><b>为什么用 {@code path()} 而不是 {@code toString()}</b>：
     * {@code NodeIds.idOf} 给裸 id 加的是 {@code voidcore:} 命名空间，
     * 而 {@code UpgradeNode.id()} 是裸 id（如 {@code capbr_1}）。
     * 只取 {@code path()} 才能还原成判定器认得的那个字符串。
     * 用 {@code toString()} 会得到 {@code voidcore:capbr_1}，
     * 判定器会认为「一个节点都没拥有」，于是已经买过的节点被重复入队。</p>
     */
    private Map<String, Integer> stringKeyedLevels() {
        // 转换实现已抽到 CoreQueueContext#toBareKeys —— 队列上下文与自动研究都要用同一份，
        // 两处各写一遍正是「已买节点被重复入队」那类 bug 的来源。
        return dev.voidcore.upgrade.queue.CoreQueueContext.toBareKeys(this.levels);
    }

    /**
     * 按闸门的拒绝原因回一句玩家能看懂的话（<b>不静默失败</b>，PLAN §9）。
     *
     * <p>分档的理由：这几类拒绝对玩家意味着完全不同的下一步 ——
     * 「材料不足」要去凑材料，「条件未满足」要去点别的节点，「时代未到」要回去推进主线，
     * 「请求过期」只要再点一次。合成一句话等于把「该做什么」藏起来。</p>
     *
     * <p>有具体原因（{@code decision.reason()} 非 null）时用它拼
     * {@code voidcore.msg.upgrade.blocked}：那条文案带 {@code %s}，
     * 内容是 {@link UpgradeUnlockEvaluator#describe} 的权威描述，
     * 于是「为什么不能买」的细节不必在这里再写一遍（第二份真相）。</p>
     */
    private void rejectUpgrade(Player player, String id, UpgradePurchaseGate.Decision decision) {
        switch (decision.reject()) {
            case ALREADY_PURCHASED -> player.displayClientMessage(
                    Component.translatable("voidcore.msg.upgrade.max"), false);
            case STALE_STATE -> {
                // 复用 stale 文案：对玩家而言症状就是「界面上的状态不是服务端上的状态」，
                // 与「树被 /reload 换过」的那句话一致，所以不新增 lang 键。
                VoidCore.LOGGER.info("[voidcore] 升级请求被幂等闸门拦下（{} 基于过期状态）", id);
                player.displayClientMessage(
                        Component.translatable("voidcore.msg.upgrade.stale"), true);
            }
            case ERA_LOCKED, PREREQ -> {
                String detail = decision.reason() == null
                        ? "" : UpgradeUnlockEvaluator.describe(decision.reason());
                player.displayClientMessage(
                        Component.translatable("voidcore.msg.upgrade.blocked", detail), false);
            }
            case NO_SNAPSHOT -> {
                // 已在调用点 warn 过（那是数据层故障），这里只补一句玩家可见的提示。
                player.displayClientMessage(
                        Component.translatable("voidcore.msg.upgrade.unavailable"), false);
            }
            default -> player.displayClientMessage(
                    Component.translatable("voidcore.msg.upgrade.locked"), false);
        }
    }
}
