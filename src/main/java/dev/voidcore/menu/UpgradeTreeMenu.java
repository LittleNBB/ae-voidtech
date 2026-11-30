package dev.voidcore.menu;

import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.IntUnaryOperator;

import org.jetbrains.annotations.Nullable;

import dev.voidcore.blockentity.PowerCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * 虚空升级终端的<b>升级树</b>容器（docs/design/TERMINAL_ARCHITECTURE.md §4「C. 树 UI」）。
 *
 * <p>职责只有两件：① 把「终端是否接网 / 核心是否在线 / 每个节点的等级」同步给客户端；
 * ② 持有终端坐标用于 {@link #stillValid}。树的绘制、视图变换、连线全部在
 * {@code client/UpgradeTreeScreen}，本类不含任何渲染代码。</p>
 *
 * <h2>为什么没有 Slot，也没有玩家背包</h2>
 * <p>升级树是一块整幅画布（可拖动 / 缩放），放 36 格背包会把视口高度吃掉一半，
 * 而终端本身不收纳任何物品 —— 成本由核心从 ME 网络 / 背包扣除（{@code Payments}），
 * 不经过本菜单。所以 {@link #SLOT_COUNT} = 0。
 *
 * <p>零槽位的直接好处：{@code docs/design/UI_LAYOUT_CONTRACT.md} §7.2 里最危险的那类 bug
 * （客户端与服务端槽位数量不等 → 点击包 {@code IndexOutOfBoundsException}）
 * 在本菜单里<b>不存在</b>，因为两边都确定是 0。{@link #quickMoveStack} 因此只有一个返回值。
 *
 * <h2>数据槽布局（客户端/服务端<b>必须</b>一致，因此是固定长度）</h2>
 * <pre>
 * index 0        : DATA_TERMINAL_ONLINE  终端是否接入 ME 网络（1/0）
 * index 1        : DATA_CORE_ONLINE      核心是否在线（1/0）
 * index 2 .. 65  : DATA_LEVEL_0 + i      第 i 个节点的等级（按 id 排序后的下标）
 * 共 66 个（DATA_COUNT）
 * </pre>
 *
 * <p><b>为什么等级槽是固定 64 个而不是「节点数」个</b>：长度随数据包变化会让
 * 客户端 {@link SimpleContainerData} 与服务端的长度不同，而 vanilla 的
 * {@code ClientboundContainerSetDataPacket} 按<b>下标</b>写入，越界就是
 * {@code IndexOutOfBoundsException}（与槽位数量不等是同一类事故）。
 * 固定长度后，「节点比槽多」只会表现为末尾节点读 0 级，而不是崩客户端。
 * 64 远大于任何现实中的节点数（当前数据包 8 个）。</p>
 *
 * <h2>等级的排序口径（关键）</h2>
 * <p>第 i 个节点 = 快照 {@code validNodes()} 按 {@code id} 字典序排序后的第 i 个。
 * 服务端 {@code ServerUpgradeAccess.all()} 与客户端 {@code ClientTreeState.snapshot().nodes()}
 * 用的是同一份 {@code validNodes()}，只要两边都按 id 排序，下标就一致
 * （与 {@code PowerCoreMenu} / {@code PowerCoreScreen} 的「槽位号」口径同款）。</p>
 *
 * <p><b>不一致时不会崩，只会显示旧等级</b>：这是刻意的取舍 —— 节点身份不是下标，
 * 真正的购买走 {@code UpgradeBuyRequestPayload}（带 {@code ResourceLocation} 身份 +
 * {@code generation}），服务端按身份重新校验。所以「等级显示错一格」不是安全问题，
 * 而是「界面过期」的可见症状。</p>
 *
 * <h2>与终端 Part 的接缝（已落地，不再是 TODO）</h2>
 * <p>本类<b>不引用任何 AE2 类型</b>（{@code appeng.*} 一个都没有）：终端是 AE2 的
 * <b>Part</b>（{@code VoidTerminalPart}，挂在 {@code IPartHost} 线缆上），不是方块实体。
 * 它需要的东西由调用方注入，本类只负责「怎么问」，不需要知道「问的是什么」：</p>
 * <ul>
 *   <li>{@code isConnected()} / {@code isCoreOnline()} / 按槽位取等级 —— 走
 *       {@link #liveData(BooleanSupplier, BooleanSupplier, IntUnaryOperator)}；</li>
 *   <li>「终端 Part 是否还活着」—— 走 {@link #stillValid} 用到的 {@code bindingValid}
 *       注入（实现仍在 {@code VoidTerminalPart#isAttached}，因为只有它认识 AE2 类型）；</li>
 *   <li>核心以 MC 侧的 {@code PowerCoreBlockEntity} 出现，{@code side} 用
 *       {@code net.minecraft.core.Direction} —— 都是非 AE2 类型。</li>
 * </ul>
 *
 * <p>于是「菜单类型从哪来」完全由调用方传（{@code ModMenus.UPGRADE_TREE.get()}），
 * 本类不写死任何注册表条目，终端侧的改动不会波及这里。</p>
 */
public class UpgradeTreeMenu extends AbstractContainerMenu {

    // ---- 数据槽（客户端/服务端必须一致：全部是固定下标）------------------------------------

    /** 终端是否接入 ME 网络。1 = 已接入；0 = 未接入（此时整棵树不绘制）。 */
    public static final int DATA_TERMINAL_ONLINE = 0;

    /** 核心是否在线（来自终端 Part 的 {@code isCoreOnline()}，由调用方注入）。 */
    public static final int DATA_CORE_ONLINE = 1;

    /** 第一个购买状态槽；第 i 个节点用 {@code DATA_LEVEL_0 + i / 32}。 */
    public static final int DATA_LEVEL_0 = 2;

    /**
     * 购买状态槽容量（固定 64 个 int 槽）。
     *
     * <p>不随节点数变化，理由见类注释：长度可变会让「客户端与服务端数据槽数量不等」
     * 变成一次下标越界。</p>
     */
    public static final int LEVEL_CAPACITY = 64;

    /**
     * 每个槽打包多少位（一个 int = 32 位）。
     *
     * <h2>Phase 4：从「1 节点/槽」改成「32 节点/槽」</h2>
     * <p>Phase 3 之前节点可以多级，槽里存的是 {@code level}（0..maxLevel），
     * 一个槽只能放一个节点，于是 64 个槽 = <b>64 个节点的上限</b>。
     * 节点副本化之后，作者可能把同一效果复制很多份，64 很快就装不下 ——
     * 超出的节点读到 0（「未购买」），表现为<b>看得到、点不动</b>的静默截断。</p>
     *
     * <p><b>为什么用位打包而不是加页</b>：{@code levelOfSlot} 不只用于显示，
     * 它还是「前置是否满足」「N 选 M 计数」「连线颜色」的输入。
     * 分页后跨页的前置会被读成「未购买」，画出错误的可购买状态。
     * 位打包让<b>全部节点始终在同步范围里</b>，不存在跨页问题。</p>
     *
     * <p><b>为什么不是「盲目放大单个 ContainerData」</b>：槽的数量一个没加，
     * 只是把每槽的利用率从 1/32 提到 32/32。64 槽 × 32 位 = <b>2048 个节点</b>，
     * 是 {@code UpgradeTreeSyncPayload.MAX_NODES}（760）的 2.7 倍 —— 网络层先拦，
     * 这一层永远够用。</p>
     *
     * <p>Phase 3 起节点的状态是布尔（买过/没买过），所以 1 位刚好够用。
     * 如果将来重新引入「等级」，这里要改成每节点 2 位或更多，届时
     * {@link #BITS_PER_NODE} 与 {@link #MAX_SYNCED_NODES} 会一起变。</p>
     */
    public static final int BITS_PER_NODE = 1;

    /** 每个 int 槽能容纳的节点数（= 32 / BITS_PER_NODE）。 */
    public static final int NODES_PER_SLOT = Integer.SIZE / BITS_PER_NODE;

    /** 位打包后能同步的节点总数 = 64 × 32 = 2048。 */
    public static final int MAX_SYNCED_NODES = LEVEL_CAPACITY * NODES_PER_SLOT;

    /** 数据槽总数 = 2 + 64 = 66（**不随可同步节点数变化**）。 */
    public static final int DATA_COUNT = DATA_LEVEL_0 + LEVEL_CAPACITY;

    /** 槽位数量 = 0（树是画布，终端不收纳物品）。 */
    public static final int SLOT_COUNT = 0;

    /**
     * 交互距离平方 = 8 格。
     *
     * <p>与核心的 {@code link.maxDistance} 不是同一个概念：那个是「面板 ↔ 核心」的绑定距离，
     * 这个是「玩家离终端多远还能操作」。取 8 格与原版容器（箱子/熔炉）同期量级；
     * 若将来要配置化，加进 {@code VoidCoreConfig} 即可（当前先不新增配置键，
     * 避免引入一个只有本类使用的配置项 —— 距离是「原版手感」而不是「玩家可调策略」）。</p>
     */
    public static final double MAX_DISTANCE_SQ = 64.0D;

    private final BlockPos terminalPos;
    private final ContainerData data;

    /**
     * 服务端开窗时绑定的核心；客户端（从 buffer 构造）恒为 {@code null}。
     *
     * <p><b>为什么客户端没有核心是对的</b>：客户端没有 BE，也不可能拿到一个可信的 BE 引用。
     * 若这里允许客户端持有核心，那 {@code getCoreForPurchase()} 就成了「客户端说了算」的入口。
     * 现在 core 只在服务端 {@code openMenu} 的那次 lambda 里被赋值，客户端那条构造路径
     * 传 {@code null} —— 于是同一个方法在客户端恒返回 {@code null}，购买请求在服务端
     * 走 {@code UpgradeTreeMenu#getCoreForPurchase} 拿到真核心，在客户端拿不到任何东西。
     * 这不是「忘了给客户端赋值」，<b>这就是设计</b>。</p>
     */
    @Nullable
    private final PowerCoreBlockEntity core;

    /**
     * 终端附着在线缆宿主的哪一面；客户端从 buffer 读回，服务端直接拿 {@code getSide()}。
     *
     * <p>与 {@link #terminalPos} 一起构成「哪一个 Part」的完整身份：同一根线缆的六个面
     * 可以各挂一个终端，只靠坐标无法区分。null 表示线缆中心（本 Part 不会出现，保留给线格式）。
     *
     * <p>类型是 MC 的 {@link Direction} 而不是 AE 的任何类型：本类<b>刻意不 import 任何 AE2 类</b>
     * （见类注释），核心也只以 MC 侧的 {@code PowerCoreBlockEntity} 出现。</p>
     */
    @Nullable
    private final Direction side;

    /**
     * 「终端 Part 是否仍在这个位置/这一面」的判定函数；{@code null} = 本实例不具备该信息。
     *
     * <p>由服务端开窗时注入（{@code VoidTerminalPart#openUpgradeMenu} 传
     * {@code () -> VoidTerminalPart.isAttached(...)}）。<b>为什么是注入而不是本类自己查</b>：
     * 查 Part 要引用 {@code appeng.api.parts.IPartHost}，而本类禁止出现任何 AE2 类型。
     * 用一个 {@link BooleanSupplier} 把 AE2 相关的那一小段留在 {@code VoidTerminalPart} 里，
     * 本类就只需要知道「怎么问」，不需要知道「问的是什么」—— 与 {@link #liveData} 同款解法。</p>
     *
     * <p><b>为什么不用 {@code this::method} 直接抓一个 Part 实例</b>：Part 实例会随线缆被拆、
     * 区块卸载而失效；抓实例意味着判定永远基于一个可能已经 {@code removed} 的对象。
     * 因此注入的闭包应当<b>每次重新查世界</b>（坐标 + 朝向 → 现在的 Part），
     * 这样「拆了线缆」会立刻反映成 {@code false}。</p>
     */
    @Nullable
    private final BooleanSupplier bindingValid;

    // ---- 构造 -----------------------------------------------------------------------------

    /**
     * 客户端构造：由 {@code IMenuTypeExtension.create(...)} 的工厂调用。
     *
     * <p>只从 buffer 读终端坐标与朝向；数据槽用空实现占位，随后由
     * {@code ClientboundContainerSetDataPacket} 逐个灌入。</p>
     *
     * <p><b>读取顺序必须与服务端写手逐字段一致</b>：服务端写的是
     * {@code writeBlockPos → writeBoolean(side != null) → writeByte(side.ordinal())}
     * （见 {@code VoidTerminalPart#openUpgradeMenu}，照抄 AE2 {@code PartLocator} 的惯例）。
     * 少读一个 boolean 或多读一个 byte，后面所有字段都会错位成垃圾值 ——
     * 而且不会在编译期暴露，只在开窗时表现为「朝向乱掉 / 终端被判定为不存在」。</p>
     *
     * <p>core 显式传 {@code null}：客户端没有 BE，也<b>不该</b>有（见 {@link #core} 的注释）。
     * bindingValid 也传 {@code null}：客户端没有服务端 Part 可查，见 {@link #stillValid}。</p>
     */
    public UpgradeTreeMenu(@Nullable MenuType<?> menuType, int containerId,
                           Inventory playerInventory, FriendlyByteBuf buf) {
        this(menuType, containerId, playerInventory, buf.readBlockPos(),
                new SimpleContainerData(DATA_COUNT),
                // 客户端恒 null：购买请求的权威判定在服务端（见字段注释）。
                null,
                readSide(buf),
                null);
    }

    /**
     * 从 buffer 读朝向，写法与 {@code appeng/menu/locator/PartLocator#readFromPacket} 对称。
     *
     * <p>单独抽成一个方法而不是内联进构造器：{@code this(...)} 必须是构造器的第一条语句，
     * 没法在它前面写「先读 bool」这种逻辑。静态辅助方法解决了这个语法限制，
     * 同时把「有无朝向」与「朝向本体」这两步放在同一处，避免顺序被改错。</p>
     */
    @Nullable
    private static Direction readSide(FriendlyByteBuf buf) {
        if (!buf.readBoolean()) {
            return null;
        }
        // 越界保护：ordinal 来自网络，理论上只有 0..5，但收到 200 时
        // Direction.values()[200] 会抛 ArrayIndexOutOfBoundsException ——
        // 那是「一个坏包崩一次客户端」。这里退化成 null（= 中心），让后面的
        // stillValid / rebind 自然拒绝，而不是崩。
        int ordinal = buf.readByte();
        Direction[] values = Direction.values();
        if (ordinal < 0 || ordinal >= values.length) {
            return null;
        }
        return values[ordinal];
    }

    /**
     * 服务端构造（也可客户端构造，见上）：<b>旧签名</b>，保留为兼容重载。
     *
     * <p>转调新签名并给 {@code core = null}、{@code side = null}。这意味着用这个构造器
     * 建出来的菜单<b>拿不到核心</b>，{@link #getCoreForPurchase()} 恒返回 {@code null}，
     * 购买请求会被服务端拒绝（{@code INVALID}）。</p>
     *
     * <p><b>为什么还要留着它</b>：它是有意义的「无核心菜单」语义（例如未来做只读树预览），
     * 而且保留重载不会破坏任何现有调用点 —— 删掉它反而可能让某处编译不过，
     * 那种改动应该是一次看得见的重构，不是顺手清理。新代码请用带 core 的那个。</p>
     *
     * @param menuType  菜单类型；注册完成后应传 {@code ModMenus.UPGRADE_TREE.get()}。
     * @param data      数据源；长度必须恰好 {@value #DATA_COUNT}
     */
    public UpgradeTreeMenu(@Nullable MenuType<?> menuType, int containerId,
                           Inventory playerInventory, BlockPos terminalPos, ContainerData data) {
        this(menuType, containerId, playerInventory, terminalPos, data, null, null, null);
    }

    /**
     * 服务端构造（权威版本）：带上「这次开窗绑定的核心」与「终端朝向」。
     *
     * <p>不带 {@code bindingValid} 的重载 —— 用于「不需要 Part 存活校验」的场景
     * （例如测试或未来的只读预览）。{@link #stillValid} 在它为 null 时只判距离，
     * 见该方法的注释。</p>
     *
     * @param menuType  菜单类型；必须非 null（{@code ServerPlayer#initMenu} 要用它的
     *                  注册表 id 才能发开窗包）
     * @param data      数据源；长度必须恰好 {@value #DATA_COUNT}
     * @param core      本终端所在 ME 网格上找到的核心；服务端非 null，客户端恒 null
     * @param side      终端附着在宿主线缆的哪一面；可为 null（= 中心）
     */
    public UpgradeTreeMenu(@Nullable MenuType<?> menuType, int containerId,
                           Inventory playerInventory, BlockPos terminalPos, ContainerData data,
                           @Nullable PowerCoreBlockEntity core, @Nullable Direction side) {
        this(menuType, containerId, playerInventory, terminalPos, data, core, side, null);
    }

    /**
     * 服务端构造（最完整版本）：额外注入「终端 Part 是否还活着」的判定。
     *
     * @param bindingValid 终端存活判定；{@code null} = 本实例不具备该信息（见 {@link #stillValid}）
     */
    public UpgradeTreeMenu(@Nullable MenuType<?> menuType, int containerId,
                           Inventory playerInventory, BlockPos terminalPos, ContainerData data,
                           @Nullable PowerCoreBlockEntity core, @Nullable Direction side,
                           @Nullable BooleanSupplier bindingValid) {
        super(menuType, containerId);
        this.terminalPos = Objects.requireNonNull(terminalPos, "terminalPos");
        Objects.requireNonNull(data, "data");
        if (data.getCount() != DATA_COUNT) {
            // 数据槽数量与下标是硬契约：长度不足会让「等级」错位到状态位上，
            // 表现为核心明明在线、界面却显示「核心未连接」。宁可开菜单时立刻报错。
            throw new IllegalStateException("UpgradeTreeMenu 数据槽数量 " + data.getCount()
                    + " != " + DATA_COUNT + "（客户端的 SimpleContainerData 与服务端必须同长，"
                    + "见 UpgradeTreeMenu 类注释）");
        }
        this.data = data;
        this.core = core;
        this.side = side;
        this.bindingValid = bindingValid;
        if (this.slots.size() != SLOT_COUNT) {
            throw new IllegalStateException("UpgradeTreeMenu 槽位数 " + this.slots.size()
                    + " != " + SLOT_COUNT + "（本菜单零槽位，见类注释）");
        }
        // 数据槽一次性全部登记：vanilla 按 data.getCount() 建 DataSlot，
        // 我们已断言它等于 DATA_COUNT，所以客户端的下标与服务端逐一对应。
        this.addDataSlots(data);

        // ---- 阶段 2B-C：记录「玩家最近一次有效操作的核心」 ----
        //
        // 为什么在这里记：这是**唯一**同时握有 core + terminalPos + side + 玩家 的地方，
        // 且它只在服务端跑（客户端构造器传 core = null）。管理命令需要这份绑定，
        // 但它们执行时菜单通常已经关了 —— 所以记录之后不在关窗时清除。
        //
        // 只在 core 与 side 都非 null 时记：缺任一项说明这次开窗本来就没建立完整绑定，
        // 记下来会让命令拿到一个"看起来有、实际不可校验"的核心。
        if (this.core != null && this.side != null && playerInventory != null
                && playerInventory.player instanceof net.minecraft.server.level.ServerPlayer sp
                && sp.level() != null) {
            dev.voidcore.upgrade.queue.craft.CoreAccessService.get().record(
                    sp, this.core, this.terminalPos, this.side,
                    sp.level().getGameTime());
        }
    }

    // ---- 数据访问（GUI 用）----------------------------------------------------------------

    /** 读原始数据槽（只读，越界返回 0，不抛）。 */
    public int getData(int index) {
        return index < 0 || index >= DATA_COUNT ? 0 : this.data.get(index);
    }

    /** 终端是否接入 ME 网络。未同步时是 {@code false}（界面显示「终端未接入网络」）。 */
    public boolean isTerminalOnline() {
        return getData(DATA_TERMINAL_ONLINE) != 0;
    }

    /** 核心是否在线。未同步时是 {@code false}（界面显示「核心未连接网络」）。 */
    public boolean isCoreOnline() {
        return getData(DATA_CORE_ONLINE) != 0;
    }

    /**
     * 第 {@code slot} 个节点（按 id 排序后的下标）的购买状态：1 = 已购买，0 = 未购买。
     *
     * <p>越界或未同步返回 0。0 与「查不到」等价，与
     * {@code UpgradePlayerState#levelOf} 的口径一致。</p>
     *
     * <h2>Phase 4：从「一个槽一个节点」改成「一个槽装 32 个节点」</h2>
     * <p>{@code slot} 仍然是「id 排序后的第几个节点」，<b>调用方完全不用改</b> ——
     * 位打包是这个方法内部的实现细节。槽号 = {@code slot / 32}，
     * 位偏移 = {@code slot % 32}。</p>
     */
    public int levelOfSlot(int slot) {
        if (slot < 0 || slot >= MAX_SYNCED_NODES) {
            return 0;
        }
        int raw = this.data.get(DATA_LEVEL_0 + BitPacking.slotOf(slot));
        return BitPacking.unpack(raw, BitPacking.bitOf(slot));
    }

    /** 终端方块坐标（客户端也用它做渲染无关的诊断）。 */
    public BlockPos getTerminalPos() {
        return this.terminalPos;
    }

    /**
     * 终端附着在宿主线缆的哪一面；{@code null} = 中心 / 客户端未知。
     *
     * <p>客户端据此（配合 {@link #getTerminalPos()}）就能在生产环境下定位到同一个 Part，
     * 而不需要再发一个「Part 身份」包。</p>
     */
    @Nullable
    public Direction getSide() {
        return this.side;
    }

    /**
     * 供购买请求处理器取「这次开窗绑定的核心」。
     *
     * <p><b>为什么从菜单取而不是从包里传坐标</b>：包里的坐标是客户端可控的，那等于允许
     * 远程升级任意方块实体。这里返回的 {@code core} 只在服务端 {@code openMenu} 时被赋过值，
     * 客户端无法伪造。</p>
     *
     * <p><b>客户端恒返回 {@code null}</b>：客户端构造传的就是 null（见字段注释）。
     * 所以「客户端菜单拿到核心」这件事在类型层面就不可能，而不是靠某个 if 挡住的。</p>
     *
     * <p><b>为什么要判 {@code isRemoved()}</b>：核心可能在界面开着的时候被拆掉。
     * 已移除的 BE 仍然持有等级表与 {@code level} 引用，但它的 {@code level} 可能已被
     * 置空、网格节点已 destroy —— 拿它去 {@code tryUpgrade} 是在操作一个已经不属于
     * 这个世界的对象。宁可让请求以 INVALID 失败，也不要写进一个即将被回收的 BE。</p>
     *
     * @return 服务端菜单对应的核心；客户端菜单、核心已被移除时返回 {@code null}
     */
    @Nullable
    public PowerCoreBlockEntity getCoreForPurchase() {
        if (this.core == null || this.core.isRemoved()) {
            return null;
        }
        return this.core;
    }

    // ---- 数据源适配器（终端只需要提供三个取值）--------------------------------------------

    /**
     * 构造一个「实时读 BE」的数据源：每次 {@code get(index)} 都现读，不缓存。
     *
     * <p>为什么必须实时：{@code ContainerData} 由服务端每 tick 轮询后下发，
     * 若在这里缓存一份，玩家接上网络 / 核心被拆掉之后界面会停在旧状态
     * （「核心未连接」永远不消失，或反过来永远显示在线）。</p>
     *
     * <p>三个参数都是函数式接口，所以本类<b>零</b>对 {@code VoidTerminalPart} 的依赖 ——
     * 它的两个方法（{@code isConnected()} / {@code isCoreOnline()}）通过
     * {@code part::isCoreOnline} 这样的方法引用传进来即可，本类不需要认识它。</p>
     *
     * @param terminalOnline 终端是否接入 ME 网络
     * @param coreOnline     核心是否在线（就是 {@code VoidTerminalPart#isCoreOnline()}）
     * @param purchasedByNode 第 i 个节点（id 排序后）是否已购买；越界调用方自行返回 0
     */
    public static ContainerData liveData(BooleanSupplier terminalOnline,
                                         BooleanSupplier coreOnline,
                                         IntUnaryOperator purchasedByNode) {
        Objects.requireNonNull(terminalOnline, "terminalOnline");
        Objects.requireNonNull(coreOnline, "coreOnline");
        Objects.requireNonNull(purchasedByNode, "purchasedByNode");
        return new ContainerData() {

            @Override
            public int get(int index) {
                if (index == DATA_TERMINAL_ONLINE) {
                    return terminalOnline.getAsBoolean() ? 1 : 0;
                }
                if (index == DATA_CORE_ONLINE) {
                    return coreOnline.getAsBoolean() ? 1 : 0;
                }
                int slotIndex = index - DATA_LEVEL_0;
                if (slotIndex < 0 || slotIndex >= LEVEL_CAPACITY) {
                    return 0;
                }
                // Phase 4：把这个槽负责的 32 个节点打包成一个 int。
                //
                // 逐个现读而不是缓存：与改位打包之前的行为一致 ——
                // 核心可能在这一 tick 内被拆掉/换掉，缓存会把 A 核心的状态
                // 显示在 B 核心的界面上（见 VoidTerminalPart#buildMenuData 的注释）。
                int base = slotIndex * NODES_PER_SLOT;
                int packed = 0;
                for (int bit = 0; bit < NODES_PER_SLOT; bit++) {
                    int nodeIndex = base + bit;
                    if (nodeIndex >= MAX_SYNCED_NODES) {
                        break;
                    }
                    if (purchasedByNode.applyAsInt(nodeIndex) > 0) {
                        packed = BitPacking.pack(packed, bit, true);
                    }
                }
                return packed;
            }

            @Override
            public void set(int index, int value) {
                // 客户端回包方向：状态只由服务端写，这里刻意什么都不做。
            }

            @Override
            public int getCount() {
                return DATA_COUNT;
            }
        };
    }

    // ---- AbstractContainerMenu ------------------------------------------------------------

    /**
     * 容器有效性：玩家存活 + 距终端 ≤ 8 格 + <b>终端 Part 仍然在那个位置/那一面</b>。
     *
     * <p><b>为什么必须补身份校验，不能只判距离</b>（这是原注释里那条 TODO 的落地）：
     * 只判距离时，玩家拆掉线缆再跑远跑近，界面会一直开着 —— 而它依附的工位已经不存在，
     * 界面上的「终端在线 / 核心在线」全是上一个世界状态的回声。更糟的是购买请求：
     * 只要菜单还有效，服务端就会继续拿「开窗时那个核心」办事，即使终端早被拆了。</p>
     *
     * <p><b>为什么身份校验走注入的 {@link BooleanSupplier}，而不是在本类里查方块/Part</b>：
     * 终端是 AE2 的 <b>Part</b>（挂在 {@code IPartHost} 线缆上），不是方块 —— 要判断它还在不在，
     * 就必须引用 {@code appeng.api.parts.IPartHost} 与 {@code IPart}。而本类的硬约束是
     * <b>零 AE2 类型</b>（见类注释：核心只以 MC 侧 {@code PowerCoreBlockEntity} 出现）。
     * 两件事都做不到「同时满足」，所以把判定<b>作为函数注入</b>：需要 AE2 的那段代码留在
     * {@code VoidTerminalPart} 里，本类只调用一个 {@code boolean getAsBoolean()}。
     * 这招与 {@link #liveData} 的思路同源 —— 本类不知道终端是什么，只知道怎么问它。</p>
     *
     * <p><b>为什么 {@code bindingValid} 为 null 时放行</b>：只有两条路径会是 null ——
     * 客户端构造（客户端根本没有服务端 Part）与本类的旧五参构造（无核心、无朝向的
     * 纯预览菜单）。它们本来就没有「终端身份」可言，用一条自己也不成立的规则去判，
     * 只会让界面一开就关。权威拒绝仍由服务端那条（非 null 的）校验负责。</p>
     *
     * <p>刻意<b>不</b>在这里校验「核心还在」：那是 {@link #getCoreForPurchase()} 的职责
     * （判 {@code isRemoved()}），两处都写会让「核心被拆时到底关不关窗」变成两套口径。</p>
     */
    @Override
    public boolean stillValid(Player player) {
        if (player == null || !player.isAlive()) {
            return false;
        }
        Level level = player.level();
        if (level == null) {
            return false;
        }
        if (player.distanceToSqr(Vec3.atCenterOf(this.terminalPos)) > MAX_DISTANCE_SQ) {
            return false;
        }
        if (this.bindingValid != null && !this.bindingValid.getAsBoolean()) {
            // 宿主线缆被拆 / 那一面换成了别的 Part：界面依附的东西没了。
            return false;
        }
        return true;
    }

    /**
     * Shift+点击搬运：本菜单零槽位，所以永远「搬不动」。
     *
     * <p>返回 {@link ItemStack#EMPTY} 而不是原栈：原栈会让 vanilla 认为搬运成功，
     * 玩家手里的物品可能被静默复制或丢失（与 {@code PowerCoreMenu} 的同类判定同款）。</p>
     */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }
}
