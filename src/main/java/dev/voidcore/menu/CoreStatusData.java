package dev.voidcore.menu;

import java.util.function.Supplier;

import org.jetbrains.annotations.Nullable;

import dev.voidcore.blockentity.PowerCoreBlockEntity;
import dev.voidcore.upgrade.UpgradeUnlockEvaluator;
import dev.voidcore.logic.QuantumLinkState;
import dev.voidcore.structure.FormationState;
import dev.voidcore.structure.StructureCheck;
import net.minecraft.core.BlockPos;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * {@link CoreStatus} 的定长数据槽块。服务端每次广播前采样一次（{@link #refresh()}），
 * 客户端只从网络包写入 —— 两个方向共用同一块 {@code int[]}，所以读只有一条路径。
 *
 * <p>原版 {@code broadcastChanges} 只调 {@code DataSlot.get()}，本块背后没有活的 BE，
 * 因此菜单必须在 {@code sendAllDataToRemote()} / {@code broadcastChanges()} 开头先刷新；
 * 少了这步界面会永远停在开窗那一帧。</p>
 *
 * <h2>结构报告怎么压缩成 int</h2>
 * <p>结构检查的结果是 {@link StructureCheck}（状态 + 可能的位置 + 可能期望的方块）。
 * 数据槽只认 int，所以采样时把它摊成 5 个整数：
 * <b>期望方块 state id、世界 x / y / z、状态 id</b>。</p>
 * <ul>
 *   <li><b>期望方块</b>走 {@link Block#getId(BlockState)}；{@code expected == null} 时写 0。
 *       {@code 0} 就是 {@code Block.stateById(0)} 的空气，服务端从不把"期望空气"当成缺块报告，
 *       所以它天然是"这次没有细节"的哨兵，客户端据此跳过细节行。</li>
 *   <li><b>坐标</b>直接写整型原值 —— 世界坐标可以是负数，也可以远超 32767，不做夹取、
 *       不做偏移编码。位置为 {@code null} 时写 0（此时方块 id 也是 0，客户端不会显示坐标）。</li>
 *   <li><b>状态</b>写 {@link FormationState#ordinal()}。枚举的声明顺序<b>就是线协议</b>
 *       （{@code fromId} 亦按同一顺序还原，越界退化成 {@code CHECKING}），
 *       所以两端必须用同一份枚举。这里不写 {@code name()}：字符串无法进 int 槽。</li>
 * </ul>
 *
 * <p><b>量子链接</b>同理：{@link QuantumLinkState#ordinal()} 进一个槽，客户端用
 * {@code QuantumLinkState.fromId(id)} 还原。它是纯 JDK 枚举，没有 MC 依赖，
 * 因此离线测试能直接覆盖它的往返。</p>
 *
 * <p><b>没有有效读数时</b>（{@code core == null}，或核心的检查还没跑过）：
 * 三个报告都写 {@link CoreStatus.FormationReport#EMPTY}（状态 CHECKING、无细节），
 * 链接写 0（{@code EMPTY} = 空槽）。于是界面显示「检测中 / 等待装入」，
 * 而不是把"还没扫过"说成"未建成"、把"没同步"说成"已连接"。</p>
 */
final class CoreStatusData implements ContainerData {

    private final int[] values = new int[CoreStatus.DATA_COUNT];

    /** 仅服务端非 null：每次 {@link #refresh()} 取「此刻」的读数。 */
    @Nullable
    private Supplier<CoreStatus> sampler;

    CoreStatusData() {
        // 默认全 0 == CoreStatus.defaults()（SYNCING + CHECKING + 空链接槽），
        // 这是「首次同步前必须显示同步中」的基础。
    }

    /** 绑定采样器（服务端调；客户端永不绑定，于是 refresh 是空操作）。 */
    void bind(@Nullable Supplier<CoreStatus> sampler) {
        this.sampler = sampler;
    }

    void refresh() {
        Supplier<CoreStatus> s = this.sampler;
        if (s != null) {
            apply(s.get());
        }
    }

    void apply(CoreStatus status) {
        for (int i = 0; i < CoreStatus.DATA_COUNT; i++) {
            this.values[i] = status.dataAt(i);
        }
    }

    CoreStatus snapshot() {
        return CoreStatus.read(this::get);
    }

    @Override
    public int get(int index) {
        return index < 0 || index >= this.values.length ? 0 : this.values[index];
    }

    @Override
    public void set(int index, int value) {
        if (index >= 0 && index < this.values.length) {
            this.values[index] = value;
        }
    }

    @Override
    public int getCount() {
        return CoreStatus.DATA_COUNT;
    }

    /**
     * 从核心 BE 采一份读数 —— 采样规则集中在这里，两个菜单都调它。
     *
     * <p>{@code core == null} 时给「离线 + 全 0 + 检测中 + 空链接槽」：槽数不变、内容清空，
     * 界面据此显示连接状态而不是上一台机器的残余数字（包括残余的结构报告 ——
     * 那会让玩家以为新核心的球体已经建好）。FE 容量取 {@code getMaxEnergyStored()}
     * （实现就是读配置 {@code feBufferCapacity}，可为 0）。</p>
     *
     * <p><b>本轮追加的编织/结晶读数（编织已投入 / 满进度目标 / 结晶返还百分比 / 待入库结晶 /
     * 编织联系度加成）与上面那些在同一帧采样，不做任何本地推算</b>：目标值、返还百分比与
     * 加成量都是服务端按配置与升级算出来的，客户端自己乘一遍就会与核心里的真值分叉。
     * 离线分支走 8 参构造（这些值全 0），所以 {@code weavingTarget()} 在离线时天然是 0 ——
     * 界面据此把「目标未知」与「目标为零」区分开。</p>
     *
     * @param core       服务端核心；{@code null} = 这一帧没有可信的核心
     * @param connection 连接状态（由调用方按自己的判定优先级给出）
     */
    static CoreStatus sample(@Nullable PowerCoreBlockEntity core, CoreStatus.Connection connection) {
        if (core == null) {
            return new CoreStatus(connection, CoreStatus.OutputMode.OFFLINE, 0, 0.0F, 0.0F, 0.0F, 0, 0);
        }
        // 联系度**不再夹到 1000**：时代三身份许可服务端计算 >100% 的真实值，
        // 在这里夹取等于把已解锁的超限读数抹平（界面会永远显示 100.0%）。
        // 越界保护交给展示层（条形填充夹 0..1，数字按像素宽裁剪）。
        // 准入采样实际 double 的共享谓词，千分比只用于展示。
        return new CoreStatus(connection, outputMode(core), core.getContactPermille(),
                rate(core.getAePerTick()), rate(core.getEmaRate()), rate(core.getBandwidth()),
                Math.max(0, core.getFeStored()),
                Math.max(0, core.getFeHandler().getMaxEnergyStored()),
                report(core.getSphereFormation()), report(core.getRingFormation()),
                report(core.getWeavingRingFormation()),
                quantumId(core.getQuantumLinkState()),
                core.weavingInvested(), core.weavingTarget(), core.crystalReturnPercent(),
                core.pendingCrystals(), core.weavingContactBonus(),
                UpgradeUnlockEvaluator.eraThreeContactAdmitted(core.getContact()));
    }

    /**
     * {@link StructureCheck} → 线格式报告。
     *
     * <p>{@code null} 与「没有细节」走同一条路径（都得到 {@link CoreStatus.FormationReport#EMPTY}
     * 或只有状态位）：{@code expected} 为 null 时方块 id 写 0，客户端据此不画细节行。</p>
     */
    static CoreStatus.FormationReport report(@Nullable StructureCheck check) {
        if (check == null) {
            return CoreStatus.FormationReport.EMPTY;
        }
        BlockState expected = check.expected();
        // 0 = 没有期望方块（expected 为 null）。Block.getId 不会返回 0（空气的 id 是
        // 一个正常的全局 id），所以 0 只可能来自这里，作为「无细节」的哨兵是唯一的。
        int blockId = expected == null ? 0 : Block.getId(expected);
        BlockPos pos = check.position();
        if (pos == null) {
            // 有期望方块但没坐标：这种组合目前不会出现（状态码本身已说明原因，
            // 例如 CHUNKS_UNLOADED）。写 0 坐标让客户端不显示一个假位置。
            return CoreStatus.FormationReport.of(stateId(check.state()), blockId, 0, 0, 0);
        }
        return CoreStatus.FormationReport.of(stateId(check.state()), blockId,
                pos.getX(), pos.getY(), pos.getZ());
    }

    /** {@link FormationState} → 线格式状态 id；{@code null} 退化成 CHECKING（0）。 */
    static int stateId(@Nullable FormationState state) {
        return state == null ? FormationState.CHECKING.ordinal() : state.ordinal();
    }

    /** {@link QuantumLinkState} → 线格式状态 id；{@code null} 退化成 EMPTY（0）。 */
    static int quantumId(@Nullable QuantumLinkState state) {
        return state == null ? QuantumLinkState.EMPTY.ordinal() : state.ordinal();
    }

    /** 装兼容卡 → FE（AE 直出停用）；已接网 → AE；否则 OFFLINE。与「是否就绪」无关。 */
    static CoreStatus.OutputMode outputMode(PowerCoreBlockEntity core) {
        if (core.hasCompatCard()) {
            return CoreStatus.OutputMode.FE;
        }
        return core.isOnline() ? CoreStatus.OutputMode.AE : CoreStatus.OutputMode.OFFLINE;
    }

    /** double 速率 → float 线格式；NaN / ±∞ / 负数一律 0（服务端不该把坏值发出去）。 */
    private static float rate(double rate) {
        if (!Double.isFinite(rate) || rate <= 0.0D) {
            return 0.0F;
        }
        return (float) Math.min(rate, Float.MAX_VALUE);
    }
}
