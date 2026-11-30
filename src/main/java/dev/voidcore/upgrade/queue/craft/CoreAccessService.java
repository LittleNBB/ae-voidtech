package dev.voidcore.upgrade.queue.craft;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

import dev.voidcore.VoidCore;
import dev.voidcore.blockentity.PowerCoreBlockEntity;
import dev.voidcore.parts.VoidTerminalPart;

/**
 * 服务端的「玩家 → 最近一次有效操作的核心」会话绑定。
 *
 * <h2>为什么需要它</h2>
 * <p>管理命令（尤其是 {@code acknowledge-orphan} —— 它正是处理异常状态的出口）
 * 不能在「玩家必须开着 GUI」的前提下执行，否则最需要它的时候用不了。
 * 而现有的 {@code UpgradeBuyRequestHandler.resolveCore(player)} 完全依赖
 * {@code player.containerMenu}，命令执行时菜单通常是关着的。</p>
 *
 * <p><b>按裁决：不为此重构购买处理器。</b>购买路径继续用它的菜单上下文；
 * 本类是<b>独立的服务端定位机制</b>，只给命令用。避免为了复用而扩大改动面。</p>
 *
 * <h2>生命周期（按裁决）</h2>
 * <ul>
 *   <li>打开有效核心界面 → 写入 / 更新</li>
 *   <li><b>关闭菜单 → 不清除</b>（否则又退化成「必须开着 GUI」）</li>
 *   <li>打开另一个核心 → 更新</li>
 *   <li>断线 → 清除</li>
 *   <li>死亡 / 换维度 → <b>不自行扩大清理规则</b>，靠执行时重新校验</li>
 * </ul>
 *
 * <h2>绝不接受客户端坐标</h2>
 * <p>绑定的写入只发生在服务端（开窗时的菜单构造里）。命令不接受任何坐标参数 ——
 * 这与 {@code UpgradeBuyRequestHandler} 的既有纪律一致：客户端指定坐标等于远程伪造。</p>
 *
 * <h2>线程模型</h2>
 * <p>写入在服务端主线程（开窗 / 断线事件），读取也在主线程（命令）。
 * 用 {@link ConcurrentHashMap} 不是因为它需要并发，而是因为
 * 「万一将来有人在别的线程读到」时不该崩 —— 代价可忽略。</p>
 */
public final class CoreAccessService {

    /** 单例：它是服务端会话状态，不属于任何一个方块实体。 */
    private static final CoreAccessService INSTANCE = new CoreAccessService();

    private final Map<String, CoreBinding> bindings = new ConcurrentHashMap<>();

    private CoreAccessService() {
    }

    public static CoreAccessService get() {
        return INSTANCE;
    }

    // ---------------------------------------------------------------------------------------
    // 写入 / 清理
    // ---------------------------------------------------------------------------------------

    /**
     * 记录「玩家最近一次有效操作的核心」。
     *
     * <p><b>只应在开窗成功、且核心与终端都已确认有效之后调用。</b>
     * 传进来的坐标会被原样信任 —— 所以调用点必须是服务端可验证的地方。</p>
     */
    public void record(ServerPlayer player, PowerCoreBlockEntity core, BlockPos terminalPos,
                       Direction terminalSide, long gameTime) {
        if (player == null || core == null || terminalPos == null || terminalSide == null) {
            return;
        }
        BlockPos corePos = core.getBlockPos();
        ResourceKey<Level> coreDim = core.getLevel() == null ? null : core.getLevel().dimension();
        ResourceKey<Level> termDim = player.level().dimension();
        if (coreDim == null) {
            return;   // 核心不在任何世界里：不该发生，拒绝记录
        }
        CoreBinding binding = new CoreBinding(
                coreDim.location().toString(), corePos.getX(), corePos.getY(), corePos.getZ(),
                termDim.location().toString(), terminalPos.getX(), terminalPos.getY(), terminalPos.getZ(),
                terminalSide.get3DDataValue(), gameTime);
        CoreBinding previous = bindings.put(CoreBinding.keyOf(player.getUUID()), binding);
        if (previous == null || !binding.sameCore(previous)) {
            VoidCore.LOGGER.debug("[voidcore] 记录核心绑定：{}（{}）",
                    player.getGameProfile().getName(), binding.describe());
        }
    }

    /** 断线时清除。 */
    public void clear(UUID playerId) {
        if (playerId == null) {
            return;
        }
        if (bindings.remove(CoreBinding.keyOf(playerId)) != null) {
            VoidCore.LOGGER.debug("[voidcore] 清除核心绑定：{}", playerId);
        }
    }

    /** 服务器停止 / 世界卸载时清空。 */
    public void clearAll() {
        bindings.clear();
    }

    /** 供诊断命令：玩家当前的绑定（原始记录，未校验）。 */
    @Nullable
    public CoreBinding rawBinding(UUID playerId) {
        return playerId == null ? null : bindings.get(CoreBinding.keyOf(playerId));
    }

    /** 当前绑定数（供 {@code inspect} 展示与测试）。 */
    public int size() {
        return bindings.size();
    }

    // ---------------------------------------------------------------------------------------
    // 解析（五重校验）
    // ---------------------------------------------------------------------------------------

    /**
     * 解析结果：成功得到核心，或一个明确的失败原因。
     *
     * <p>失败原因必须是<b>可操作的</b>（玩家看了知道下一步做什么），
     * 而不是「绑定无效」这种无从下手的措辞。</p>
     */
    public sealed interface Resolved permits Ok, Failed {
    }

    /** 成功。 */
    public record Ok(PowerCoreBlockEntity core, CoreBinding binding) implements Resolved {
    }

    /** 失败（原因直接给玩家看）。 */
    public record Failed(String reason) implements Resolved {
        public Failed {
            java.util.Objects.requireNonNull(reason, "reason 不能为空");
        }
    }

    /**
     * 按五重校验解析玩家绑定的核心。
     *
     * <p>任何一项不成立都拒绝并给出明确原因（按裁决逐条）：</p>
     * <ol>
     *   <li>玩家是否存在有效会话绑定；</li>
     *   <li>记录的核心是否仍然存在且类型正确；</li>
     *   <li>terminal 是否仍然存在（宿主是线缆、那一面仍是我们的终端）；</li>
     *   <li>terminal 的对应 side 是否仍然连接到该核心；</li>
     *   <li>核心是否处于可操作状态（未 removed）。</li>
     * </ol>
     *
     * <p>第 3、4 步<b>复用</b> {@link VoidTerminalPart#rebind} ——
     * 它已经实现了这套语义（宿主是不是线缆、那一面的 Part 是不是终端、
     * 网格上的核心有没有换人）。不新写一套平行的判定。</p>
     */
    public Resolved resolve(ServerPlayer player) {
        if (player == null) {
            return new Failed("该命令必须由玩家执行；控制台没有核心绑定记录。");
        }
        CoreBinding binding = rawBinding(player.getUUID());
        if (binding == null) {
            return new Failed("没有核心绑定记录。请先打开一次核心的升级界面，再执行本命令。");
        }

        // ---- ① 绑定记录必须与玩家当前维度一致 ----
        //
        // 这里同时校验 terminalDim **与** coreDim：早先只校验了 terminalDim，
        // 然后用 player.level() 去找核心方块 —— 那在跨维度绑定存在时会在
        // **错误维度**里取方块，结果是「核心已不存在」，或者更坏：
        // 打到同坐标的另一个方块。
        //
        // 而 CoreBinding.sameCore() 明确把 coreDim 当作身份的一部分，
        // record() 里 coreDim 来自 core.getLevel()、terminalDim 来自 player.level()，
        // 两者来源不同，理论上确实可能不同。
        //
        // 跨维度时不去「找回」：核心可能仍在那个维度，但玩家已经在别处，
        // 远程操作一个不在现场的机器不是本命令该做的事。
        String playerDim = player.level().dimension().location().toString();
        if (!playerDim.equals(binding.terminalDim()) || !playerDim.equals(binding.coreDim())) {
            return new Failed("绑定记录来自另一个维度（终端 " + binding.terminalDim()
                    + " / 核心 " + binding.coreDim() + "），你当前在 " + playerDim
                    + "。请回到该维度重新打开一次界面。");
        }

        // ---- ② 核心仍存在且类型正确 ----
        BlockPos corePos = new BlockPos(binding.coreX(), binding.coreY(), binding.coreZ());
        if (!player.level().hasChunkAt(corePos)) {
            return new Failed("绑定的核心所在区块尚未加载，请靠近之后再试。");
        }
        BlockEntity be = player.level().getBlockEntity(corePos);
        if (!(be instanceof PowerCoreBlockEntity core)) {
            return new Failed("绑定的核心已不存在（" + binding.corePosText()
                    + " 处不再是发电核心）。");
        }

        // ---- ③④ 终端仍存在、且那个朝向仍连到同一个核心 ----
        //
        // 复用 rebind：它内部会重新问网格「这个终端现在找到的核心是谁」，
        // 并与传入的 cached 做坐标比对 —— 核心换人时返回 null。
        BlockPos terminalPos = new BlockPos(
                binding.terminalX(), binding.terminalY(), binding.terminalZ());
        Direction side = Direction.from3DDataValue(binding.terminalSide());
        PowerCoreBlockEntity rebound = VoidTerminalPart.rebind(
                player.level(), terminalPos, side, core);
        if (rebound == null) {
            return new Failed("终端绑定已失效：终端被移除、所在朝向已不是本终端，"
                    + "或网格上的核心已更换。请重新打开升级界面以刷新绑定。");
        }

        // ---- ⑤ 核心可操作 ----
        if (rebound.isRemoved()) {
            return new Failed("绑定的核心正处于移除过程中。");
        }

        return new Ok(rebound, binding);
    }
}
