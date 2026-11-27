package dev.voidcore.blockentity;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.blockentity.grid.AENetworkedBlockEntity;
import dev.voidcore.VoidCore;
import dev.voidcore.VoidCoreConfig;
import dev.voidcore.logic.CoreMath;
import dev.voidcore.logic.Payments;
import dev.voidcore.logic.Upgrade;
import dev.voidcore.logic.UpgradeCost;
import dev.voidcore.logic.UpgradeTree;
import dev.voidcore.registry.ModBlockEntities;
import dev.voidcore.registry.ModItems;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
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
    private static final String NBT_LEVELS = "upg";
    private static final String NBT_CARD = "card";
    private static final String NBT_FE = "fe";
    private static final String NBT_INPUT = "input";
    // 旧存档里的 "pending" 键已废弃：核心不再存物质，读档时直接忽略（缺失/存在都不影响）。

    /** 富矿标签（PLAN §5.2，默认空集，由数据包扩展）。 */
    public static final TagKey<Item> RICH_FUEL =
            TagKey.create(Registries.ITEM, VoidCore.id("rich_fuel"));

    /** 每 1 个普通物品折算的喂食单位（PLAN §5.2 的 {@code fuelUnit}；Slice 1 起 1 物品 = 1 单位 = 1 次吞噬）。 */
    private static final double FUEL_UNITS_PER_ITEM = 1.0D;

    /** 富矿倍率（PLAN §5.2）。Slice 1 暂未接入吞噬路径，保留常量给后续分层计价。 */
    private static final double RICH_FUEL_MULTIPLIER = 5.0D;

    /** “变化显著”阈值：低于这个量不去刷 {@code setChanged()}（PLAN §7，避免每 tick 落盘）。 */
    private static final double SIGNIFICANT = 1.0E-6D;

    // ---- §5.3 状态变量（全部只在服务端写）-------------------------------------------------
    private double contact;
    private double emaRate;
    private double wasteAccum;

    /** FE 缓冲（§5.7 / M2）。M1 只存档，不参与计算。 */
    private int feStored;

    /** 升级等级，长度 = {@link UpgradeTree#size()}，下标顺序即节点顺序。 */
    private int[] levels = UpgradeTree.newLevels();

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
            /** 容量 = 吞吐上限（向下取整，至少 1），所以“槽容量”天然就是每 tick 的最大吞噬量。 */
            @Override
            public int getSlotLimit(int slot) {
                return Math.max(1, (int) throughputPerTick());
            }

            /** 工具类物品不当燃料（面板、兼容卡）。 */
            @Override
            public boolean isItemValid(int slot, ItemStack stack) {
                return !stack.is(ModItems.VOID_COMPAT_CARD.get())
                        && !stack.is(ModItems.VOID_CORE_PANEL.get());
            }

            @Override
            protected void onContentsChanged(int slot) {
                PowerCoreBlockEntity.this.setChanged();
            }
        };

        // PLAN §6.1A 第 1 条：不自耗电；清空 flag → 不要求频道（发电设备像能量接受器）。
        // 若 D 环编译失败于空参 setFlags()，删除该调用即可（默认即无 flag），行为不变。
        getMainNode().setIdlePowerUsage(0.0D).setFlags();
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
        // 每 tick 取一次 config 快照；contact 升级等级在这里折进 contactGainPerUnit（§5.5 分工）。
        VoidCoreConfig.Params params =
                UpgradeTree.applyEffects(this.levels, VoidCoreConfig.Params.fromConfig());

        int bandwidthLevel = UpgradeTree.levelOf(this.levels, UpgradeTree.BANDWIDTH);
        int outputLevel = UpgradeTree.levelOf(this.levels, UpgradeTree.OUTPUT);

        // ---- 先吞噬：从输入槽取 min(吞吐上限, 槽内数量)，物品永久消失（进虚空）。----
        int consumed = consumeFromInputSlot();

        CoreMath.Result out = CoreMath.tick(
                new CoreMath.State(this.contact, this.emaRate, bandwidthLevel, outputLevel),
                consumed,
                params);

        double prevContact = this.contact;

        this.contact = out.contact();
        this.emaRate = out.emaRate();
        this.wasteAccum += out.waste();
        this.lastAePerTick = out.aePerTick();
        this.lastSpeedRatio = out.speedRatio();
        this.lastBandwidth = CoreMath.bandwidth(params, bandwidthLevel);

        // ---- 第 10 步：输出（§5.6 只直出、不缓存；§6.5 装卡后不注入 AE）----
        // 兼容卡模式 = 能量转 FE（§5.7）。M1 不做 FE 缓冲（§6.5 归 M2），所以装卡时既不注入也不记账。
        double ae = out.aePerTick();
        // AD-0 冷启动修复：只看“有没有接上网格”，不看 isActive()。AE2 自家振动室同款门禁
        // （VibrationChamberBlockEntity），因为网络里没电时 isActive() 恒 false，会永久死锁。
        if (!hasCompatCard() && getMainNode().getGrid() != null) {
            IGrid grid = getMainNode().getGrid();
            if (grid != null) {
                // injectPower 返回“网络吃不下的余量”（javap 实测：double）→ 丢掉并计 waste（§5.6）。
                double leftover = grid.getEnergyService().injectPower(ae, Actionable.MODULATE);
                if (leftover > 0.0D) {
                    this.wasteAccum += leftover;
                }
            }
        }
        // 未接网：不发、不存（核心不缓存 AE）。

        this.tickCounter++;
        boolean significant = Math.abs(this.contact - prevContact) > SIGNIFICANT
                || consumed > 0
                || out.waste() > SIGNIFICANT;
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
     * 从输入槽吞噬：取 {@code min(吞吐上限, 槽内数量)} 个，返回实际吞噬量。
     *
     * <p>物品**永久消失**（进虚空），不产生掉落、不退还（PLAN §5.2）。</p>
     */
    private int consumeFromInputSlot() {
        ItemStack inSlot = this.inputHandler.getStackInSlot(0);
        if (inSlot.isEmpty()) {
            return 0;
        }
        int want = Math.min(inSlot.getCount(), (int) Math.floor(throughputPerTick()));
        if (want <= 0) {
            return 0;
        }
        // 真扣：want 已用 min 夹到不超过槽内数量，extractItem 不会返回多于请求的量。
        ItemStack extracted = this.inputHandler.extractItem(0, want, false);
        return extracted.getCount();
    }

    /** 当前吞吐上限（个/tick），供输入槽容量与吞噬量共用。 */
    private double throughputPerTick() {
        return CoreMath.bandwidth(
                VoidCoreConfig.Params.fromConfig(),
                UpgradeTree.levelOf(this.levels, UpgradeTree.BANDWIDTH));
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
        if (stack.is(ModItems.VOID_COMPAT_CARD.get()) || stack.is(ModItems.VOID_CORE_PANEL.get())) {
            // 工具类物品不当燃料：面板在方块层已拦截，兼容卡 M1 还没有插入途径（M2 才做卡槽交互），
            // 这里兜底，避免右键把卡直接烧掉。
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
        tag.putIntArray(NBT_LEVELS, this.levels);
        tag.put(NBT_CARD, this.cardHandler.serializeNBT(registries));
        tag.put(NBT_INPUT, this.inputHandler.serializeNBT(registries));
        tag.putInt(NBT_FE, this.feStored);
    }

    @Override
    public void loadTag(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadTag(tag, registries);
        // 损坏/被改过的存档也不能把 NaN 或负值带进公式（CoreMath 的边界假设）。
        this.contact = CoreMath.clamp01(tag.getDouble(NBT_CONTACT));
        this.emaRate = Math.max(0.0D, tag.getDouble(NBT_EMA));
        // 旧存档里的 "pending" 键已废弃：不读、不报错（getDouble 缺失即 0，这里根本不碰）。
        this.wasteAccum = Math.max(0.0D, tag.getDouble(NBT_WASTE));
        this.feStored = Math.max(0, tag.getInt(NBT_FE));

        int[] loaded = tag.getIntArray(NBT_LEVELS);
        if (loaded.length == this.levels.length) {
            for (int i = 0; i < loaded.length; i++) {
                this.levels[i] = Math.max(0, loaded[i]);
            }
        }
        if (tag.contains(NBT_CARD)) {
            this.cardHandler.deserializeNBT(registries, tag.getCompound(NBT_CARD));
        }
        if (tag.contains(NBT_INPUT)) {
            this.inputHandler.deserializeNBT(registries, tag.getCompound(NBT_INPUT));
        }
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
     * <p>槽容量 = 吞吐上限（{@link ItemStackHandler#getSlotLimit(int)} 重写），所以“能塞多少”
     * 与“每 tick 吞多少”是同一个数。物品进槽后下一 tick 就被吞噬，不留存。</p>
     */
    public ItemStackHandler getInputHandler() {
        return this.inputHandler;
    }

    public int getFeStored() {
        return this.feStored;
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

    /** 等级数组（长度 = {@link UpgradeTree#size()}；不要缓存在调用方）。 */
    public int[] getLevels() {
        return this.levels;
    }

    /** 某节点的当前等级；未知 id 返回 0。 */
    public int getLevel(String id) {
        return UpgradeTree.levelOf(this.levels, id);
    }

    /** 联系度千分比（GUI 用整型，PLAN §7.3）。 */
    public int getContactPermille() {
        return (int) Math.round(CoreMath.clamp01(this.contact) * 1000.0D);
    }

    /**
     * 服务端升级入口（PLAN §5.5 / §6.3 / §7.5）：{@code menu/PowerCoreMenu#clickMenuButton}
     * 只把「节点下标」转成 {@code id} 后调这里，所有判定与扣料都在服务端完成。
     *
     * <p>流程：节点不存在或 M1 锁定 → 满级 → 取本档成本 → {@link Payments#pay} →
     * 成功则 {@code levels[idx]++} + {@code setChanged()} + {@code markForUpdate()}。</p>
     *
     * <p>消息全部走 {@link Component#translatable}（PLAN §9 红线 2），不发裸字符串。</p>
     *
     * @param id     节点 id（{@code bandwidth} / {@code contact} / {@code output} / ...）
     * @param player 发起升级的玩家（支付主体 + 消息接收者）
     * @return {@code true} = 等级 +1 且材料已扣
     */
    public boolean tryUpgrade(String id, Player player) {
        if (player == null || this.level == null || this.level.isClientSide()) {
            return false;
        }
        Upgrade node = UpgradeTree.byId(id);
        // 未知 id 与 M2 预留节点（idle / module）在 M1 都是「未解锁」。
        if (node == null || UpgradeTree.isLocked(node)) {
            player.displayClientMessage(Component.translatable("voidcore.msg.upgrade.locked"), false);
            return false;
        }
        int index = UpgradeTree.indexOf(node.id());
        if (index < 0 || index >= this.levels.length) {
            player.displayClientMessage(Component.translatable("voidcore.msg.upgrade.locked"), false);
            return false;
        }
        int current = this.levels[index];
        UpgradeCost cost = UpgradeTree.costAt(node, current);
        if (cost == null) {
            // nextCost 在 current >= maxLevel 时返回 null → 已满级。
            player.displayClientMessage(Component.translatable("voidcore.msg.upgrade.max"), false);
            return false;
        }
        // 双通道支付：ME 优先、失败回退背包；两通道都要求整单成功（Payments 内部保证不部分扣）。
        if (!Payments.pay(player, this, cost)) {
            player.displayClientMessage(Component.translatable("voidcore.msg.upgrade.insufficient"), false);
            return false;
        }
        this.levels[index] = current + 1;
        setChanged();
        markForUpdate();
        player.displayClientMessage(Component.translatable("voidcore.msg.upgrade.ok",
                Component.translatable(node.nameKey() + ".name"), this.levels[index]), false);
        return true;
    }
}
