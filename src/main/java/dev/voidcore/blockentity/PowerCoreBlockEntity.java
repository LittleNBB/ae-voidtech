package dev.voidcore.blockentity;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.blockentity.grid.AENetworkedBlockEntity;
import dev.voidcore.VoidCore;
import dev.voidcore.VoidCoreConfig;
import dev.voidcore.logic.CoreMath;
import dev.voidcore.logic.Payments;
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
import dev.voidcore.registry.ModBlockEntities;
import dev.voidcore.registry.ModItems;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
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

    // ---- 只用于显示/同步的派生值（每 tick 刷新，不单独存档）--------------------------------
    private double lastAePerTick;
    private double lastBandwidth;
    private double lastSpeedRatio;
    private long tickCounter;

    /** 兼容卡槽（PLAN §6.5）。**不**注册 {@code Capabilities.ItemHandler} → 外部无法自动化塞卡。 */
    private final ItemStackHandler cardHandler;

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
                return Math.max(1, (int) Math.floor(currentBatch()));
            }

            /** 工具类物品不当燃料（兼容卡）。 */
            @Override
            public boolean isItemValid(int slot, ItemStack stack) {
                return !stack.is(ModItems.VOID_COMPAT_CARD.get());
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

        // ---- 阶段 2A：注册 AE2 合成请求方 ----
        //
        // 【时机是硬约束，不能挪到 onReady()】
        // ManagedGridNode#addService 在 create() 之后调用会抛 IllegalStateException
        // （ManagedGridNode.java:316-332 的 getInitData() 检查），而 create() 发生在
        // 基类 AENetworkedBlockEntity#onReady() 里。所以只能在这里 —— 构造器末尾。
        //
        // 三个 Supplier 都指向本对象的实例方法，此时 levels / craftTickets 等字段
        // 已初始化完毕，可以安全读取。
        this.craftingRequester = new dev.voidcore.upgrade.queue.craft.CoreCraftingRequester(
                this.craftTickets,
                this.ingestBuffer,
                () -> getMainNode().getGrid(),
                () -> appeng.api.networking.security.IActionSource.ofMachine(this),
                this::getActionableNode);
        getMainNode().addService(
                appeng.api.networking.crafting.ICraftingRequester.class, this.craftingRequester);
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

    private void tickServer() {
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

        // 每 tick 取一次 config 快照（只取非输出侧字段：联系度映射、追随、吞吐基线）。
        // M2-059 Step 3a：不再经 applyEffects 折算——输出侧全部由因子承载。
        VoidCoreConfig.Params params = VoidCoreConfig.Params.fromConfig();

        // ---- 收集层：玩家等级 + 当前升级树 → CalculationContext ----
        // 这是「等级 → 因子值」的唯一折算点。CoreMath 只吃 Context，不认识等级。
        // snapshot 为 null（没有可用升级树）时，所有因子取默认值 = 无升级基线。
        dev.voidcore.upgrade.UpgradeTreeSnapshot snapshot =
                dev.voidcore.upgrade.UpgradeTreeHolder.current();
        dev.voidcore.modifier.CalculationContext ctx = dev.voidcore.modifier.ModifierCollector.collect(
                this.levels, snapshot, params,
                this.contact, this.emaRate,
                this.contactDecayStartTick, this.contactDecayFrom);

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
            // ② 先从输入槽吞噬（外部管道推送 + 玩家右键进来的）。
            fromInput = consumeFromInputSlot((int) Math.floor(batch));
            // ③ M2-001-C2：流体与化学品各自排队领取**剩余**额度，按固定优先级串行扣减：
            //    物品 → 流体 → 化学品 → AE。阶梯式扣减保证 Σ 用量 <= batch。
            double afterItems = Math.max(0.0D, batch - fromInput);
            fromFluid = consumeFromFluid((int) Math.floor(afterItems));
            double afterFluid = Math.max(0.0D, afterItems - fromFluid);
            fromChemical = consumeFromChemical((int) Math.floor(afterFluid));
            double afterChemical = Math.max(0.0D, afterFluid - fromChemical);
            fromAe = extractFromAe((int) Math.floor(afterChemical));

            // 只有真吞到了东西才更新 lastConsumeTick。
            // 若槽是空的，保持不动 → 下个 tick 再试，玩家一放料立刻就能吃。
            int gotAny = fromInput + fromFluid + fromChemical + fromAe;
            if (gotAny > 0) {
                this.lastConsumeTick = now;
            }
        }
        // ④ 合并结算：每条通道拿到的额度都是「前面扣完的剩余量」。
        double consumed = fromInput + fromFluid + fromChemical + fromAe;

        // Context 已带运行期状态（contact / ema / decay 进度），直接用。
        CoreMath.Result out = CoreMath.tick(ctx, consumed, this.level.getGameTime());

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
        this.lastBandwidth = ctx.throughputPerTick();
        // 下降进度必须跟着状态走，否则每次 tick 都会「重启 1000 秒」，永远降不完。
        this.contactDecayStartTick = out.decayStartTick();
        this.contactDecayFrom = out.decayFromContact();
        this.lastTargetContact = out.targetContact();

        // ---- 第 10 步：输出（§5.6 / §5.7 / FE_OUTPUT_DESIGN §5.1 互斥矩阵）----
        // 不变式 1（单一能量源）：`ae` 是 CoreMath 给出的唯一产能量，本 tick **只流向一个出口**。
        // 三个分支互斥且穷尽，任何时刻都不存在「AE 出一份 + FE 又攒一份」。
        double ae = out.aePerTick();
        double feBefore = this.feStored;
        if (hasCompatCard()) {
            // 分支 A：插卡 → FE 出口，AE 出口**关闭**（AD-4 切换语义，不是并行）。
            // 插卡时无论有没有网格都走这里（AD-2「独立工作」）。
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
        if (significant || this.tickCounter % 20L == 0L) {
            setChanged();
        }

        if (VoidCoreConfig.DEBUG_LOG_ENERGY_PER_SECOND.get() && this.tickCounter % 20L == 0L) {
            VoidCore.LOGGER.info(
                    "[voidcore] power_core at {}: contact={} ema={}/t bw={} speed={} ae={}/t consumed={} waste={} mode={}",
                    this.getBlockPos(),
                    fmt(this.contact), fmt(this.emaRate), fmt(this.lastBandwidth),
                    fmt(this.lastSpeedRatio), fmt(this.lastAePerTick), consumed,
                    fmt(this.wasteAccum), getModeName());
        }
    }

    /**
     * 分支 A：把本 tick 的 {@code ae} 换算成 FE 存入缓冲（FE_OUTPUT_DESIGN §5.1）。
     *
     * <p><b>这是本 tick 该能量的唯一去向</b>：调用本方法的分支里绝不会同时调
     * {@code injectPower}，所以不存在双重记账。</p>
     *
     * <p>缓冲满时的溢出计 {@code wasteAccum}（与 AE 侧「网络吃不下」同一套统计口径，
     * GUI 可显示）。注意累加的必须是**真正装进去的差额**，不能用
     * {@code feGain - (cap - oldStored)} 反推：后者在 {@code cap == 0} 或浮点边界上会给出负数。</p>
     *
     * @param ae 本 tick 的产能量（AE 单位，{@code >= 0}）
     */
    private void accumulateFe(double ae) {
        if (!(ae > 0.0D)) {
            return; // 含 NaN 防护：!(ae > 0) 同时挡掉 NaN 与负值
        }
        double fePerAe = VoidCoreConfig.fePerAe();
        if (!(fePerAe > 0.0D)) {
            return; // 配置被改成 0 或非法：本 tick 不产出 FE，也不记账（不当作浪费）
        }
        double feGain = ae * fePerAe;
        if (!(feGain > 0.0D) || Double.isInfinite(feGain)) {
            return;
        }

        double capacity = Math.max(0.0D, (double) VoidCoreConfig.feBufferCapacity());
        double free = Math.max(0.0D, capacity - this.feStored);
        double accepted = Math.min(feGain, free);
        if (accepted > 0.0D) {
            this.feStored += accepted;
        }
        // 缓冲满的溢出 = 本可以产出但没地方放的那部分（不计入 AE 侧，两边互斥）。
        double overflow = feGain - accepted;
        if (overflow > 0.0D) {
            this.wasteAccum += overflow;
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
    private int consumeFromInputSlot(int budget) {
        if (budget <= 0) {
            return 0; // 吞吐 < 1 时本 tick 一个都不吞（也保证下面的 min 不会拿到 0/负数）
        }
        ItemStack inSlot = this.inputHandler.getStackInSlot(0);
        if (inSlot.isEmpty()) {
            return 0;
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
    private int consumeFromFluid(int budget) {
        if (budget <= 0) {
            return 0;
        }
        if (!NodeIds.isUnlocked(this.levels, NodeIds.FLUID_INPUT)) {
            return 0;   // 未解锁：连槽都不碰
        }
        FluidInputHandler handler = this.fluidHandler;
        if (handler == null || handler.amountMb() < MB_PER_ITEM) {
            return 0;   // 空槽或不足 1 个当量（余量留待下一 tick）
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
    private int consumeFromChemical(int budget) {
        if (budget <= 0) {
            return 0;
        }
        if (!NodeIds.isUnlocked(this.levels, NodeIds.CHEMICAL_INPUT)) {
            return 0;
        }
        ChemicalInputPort port = this.chemicalPort;
        if (port == null) {
            // 兜底：端口只会在「邻居查询过能力」之后才挂上（provider 里 setChemicalPort）。
            // 若管道缓存了 capability、之后再没重查，这里的 cache 仍然是同一实例，
            // 强转成本接口即可继续结算 —— 关键是不引用任何 Mekanism 类型。
            if (this.chemicalHandlerCache instanceof ChemicalInputPort cached) {
                this.chemicalPort = cached;
                port = cached;
            }
        }
        if (port == null) {
            return 0;   // 没装 Mekanism（或端口未建）：什么也不做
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
    private int extractFromAe(int remainingBudget) {
        // 1. 预算 <= 0 → 不抽。未解锁时也直接返回：连网格都不查，绝不动网络。
        if (remainingBudget <= 0) {
            return 0;
        }
        if (!NodeIds.isUnlocked(this.levels, NodeIds.AE_EXTRACT)) {
            return 0;
        }
        // 2. 网格：AD-0 同款门禁，只看「有没有接上网格」，不看 isActive()——
        //    网络里没电时 isActive() 恒 false，而本核心可能正是网络唯一的电源（会永久死锁）。
        IGrid grid = getMainNode().getGrid();
        if (grid == null) {
            return 0;
        }
        // 3. 网络库存。getCachedInventory() 只读且每 tick 至多刷新一次，**不能**用于扣减；
        //    真正扣料必须用 getInventory() 拿到的可写视图（PLAN §6.3 第 2 个大坑）。
        MEStorage storage = grid.getStorageService().getInventory();
        if (storage == null) {
            return 0;
        }

        IActionSource source = IActionSource.ofMachine(this);

        // 4. 先取一份快照再遍历：MODULATE 会改网络内层 map，边迭代边改不安全。
        KeyCounter available = storage.getAvailableStacks();
        List<AEKey> keys = new ArrayList<>(available.keySet());
        int extracted = 0;
        for (AEKey key : keys) {
            int budgetLeft = remainingBudget - extracted;
            if (budgetLeft <= 0) {
                break; // 额度用完
            }
            // 只抽物品类型：流体 / 能量等非物品 key 不是本核心的燃料。
            if (!(key instanceof AEItemKey)) {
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
     * <p><b>成本</b>：与旧 {@link #throughputPerTick()} 一致，只在「槽容量 / GUI 显示 /
     * 额度查询」这些非热路径被调用（每 tick 的结算额度由 {@code tickServer} 里的
     * Context 直接提供）。</p>
     */
    public double currentBatch() {
        dev.voidcore.modifier.CalculationContext ctx = dev.voidcore.modifier.ModifierCollector.collect(
                this.levels,
                dev.voidcore.upgrade.UpgradeTreeHolder.current(),
                VoidCoreConfig.Params.fromConfig(),
                this.contact, this.emaRate,
                this.contactDecayStartTick, this.contactDecayFrom);
        return ctx.throughputBatch();
    }

    /**
     * 当前吞吐上限（个/tick，摊销值），供 GUI 显示。
     *
     * <p><b>M2-059 Step 3a：与主路径同源</b>。旧实现这里自己造一份
     * {@code Params.fromConfig()} 而不经 {@code applyEffects}，与 {@code tickServer}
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
     */
    private double throughputPerTick() {
        dev.voidcore.modifier.CalculationContext ctx = dev.voidcore.modifier.ModifierCollector.collect(
                this.levels,
                dev.voidcore.upgrade.UpgradeTreeHolder.current(),
                VoidCoreConfig.Params.fromConfig(),
                this.contact, this.emaRate,
                this.contactDecayStartTick, this.contactDecayFrom);
        return ctx.bandwidth();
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
        if (stack.is(ModItems.VOID_COMPAT_CARD.get())) {
            // 工具类物品不当燃料：兼容卡要插进卡槽，右键把它烧掉显然不是玩家想要的。
            // （原先这里还挡 void_core_panel，该物品已按用户裁决废弃，判定随之删除。）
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

    /**
     * 破坏时把卡槽里的兼容卡加入掉落（PLAN §7.4）。
     *
     * <p>AE2 的 {@code AEBaseEntityBlock#onRemove} 在移除前调用 BE 的这个钩子，并把列表里的栈
     * 生成成掉落物；方块本体由 {@code data/voidcore/loot_table/blocks/power_core.json} 负责，
     * 所以这里**只**加卡，别再加方块本体（PLAN §10.3 U10：双掉时只保留一处）。</p>
     */
    @Override
    public void addAdditionalDrops(Level level, BlockPos pos, java.util.List<ItemStack> drops) {
        super.addAdditionalDrops(level, pos, drops);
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
        tag.put(NBT_CARD, this.cardHandler.serializeNBT(registries));
        tag.put(NBT_INPUT, this.inputHandler.serializeNBT(registries));
        // M2-001-B：FE 缓冲改 double，必须用 putDouble。旧存档里的同键 INT 值在 loadTag 里升级。
        tag.putDouble(NBT_FE, this.feStored);

        // M2-005：面配置已删除（固定「顶面进、四周出」）。这里**什么都不写**，
        // 旧存档里遗留的 "sides" 键在 loadTag 里被显式忽略（不再读取），
        // 不报错也不迁移 —— 它已经没有任何语义了。

        // ---- 阶段 2A：合成单的 link 与 sidecar ----
        //
        // 只有 link 会被 AE2 用来重建 nexus 关联；sidecar（nodeId/itemId/amount）
        // 是 AE2 完全不认识的「这单是给哪个队列项的」，必须我们记。
        // 没有这张单时不写键（新档 / 从没合成过），保持零字节产生。
        this.craftingRequester.saveToTag(tag);
    }

    @Override
    public void loadTag(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadTag(tag, registries);
        // 损坏/被改过的存档也不能把 NaN 或负值带进公式（CoreMath 的边界假设）。
        this.contact = CoreMath.clamp01(tag.getDouble(NBT_CONTACT));        // NaN 清洗必须显式判 isNaN：Math.max(0.0, NaN) 返回的是 NaN 而不是 0（IEEE 754），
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
        this.contactDecayFrom = CoreMath.clamp01(tag.getDouble(NBT_CONTACT_DECAY_FROM));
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
     * 写入 FE 缓冲（仅供 {@link FeEnergyHandler#extractEnergy} 扣账用）。
     *
     * <p>夹到 {@code [0, feBufferCapacity]}：不信任调用方传入的数值，防止 NaN/负数破坏核算。
     * <b>不要</b>在拔卡时调它清零（不变式 3）。</p>
     */
    public void setFeStoredExact(double value) {
        if (Double.isNaN(value) || value <= 0.0D) {
            this.feStored = 0.0D;
        } else {
            double capacity = Math.max(0.0D, (double) VoidCoreConfig.feBufferCapacity());
            this.feStored = Math.min(value, capacity);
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
        return (int) Math.round(CoreMath.clamp01(this.contact) * 1000.0D);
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
        UpgradePlayerState state = UpgradePlayerState.of(levels, computeEra(snapshot, state0(levels)));

        // 节点 id 统一成快照口径（调用方可能传 "voidcore:bandwidth" 完整写法）。
        // 快照里查不到时原样交给闸门，由它返回 NO_NODE（判定只此一处，不在这里预先拒绝）。
        String key = ServerUpgradeAccess.node(id).map(UpgradeNode::id).orElse(id);

        UpgradePurchaseGate.Decision decision =
                UpgradePurchaseGate.check(snapshot, state, key, expectedLevel);
        if (!decision.ok()) {
            rejectUpgrade(player, id, decision);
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
