package dev.voidcore.menu;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * {@link CoreStatus} 数据槽往返 —— 纯 JDK（test 源集零 MC 依赖）。
 *
 * <h2>为什么必须在离线覆盖</h2>
 * <p>读数块的编码一旦写错，症状全在实机里：FE 显示 0、数值溢出成负数、界面永远停在
 * 「同步中」。而这些错误在编译期完全看不出来 —— 一个下标写反就是把 float 位当成整型读。
 * 本类把「写进去再读出来必须一模一样」钉死。</p>
 *
 * <h2>为什么特别测 &gt; 32767</h2>
 * <p>原版 {@code ClientboundContainerSetDataPacket} 的字段是 {@code short}，
 * FE 存量 100000 会被截断成 34464 这种垃圾值。NeoForge 的
 * {@code AdvancedContainerSetDataPayload} 用 {@code VAR_INT} 传值（已核实源码），
 * 所以本块可以（也必须）用完整 32 位。<b>这条测试守的就是「不要再用定点缩放」</b>。</p>
 *
 * <h2>本轮新增：结构报告与量子链接</h2>
 * <p>两个多方块结构报告各占 5 个槽（期望方块 state id + xyz + 状态 id），
 * 外加 1 个量子链接槽。它们最容易错的地方不是位运算，而是<b>坐标</b>：
 * 世界坐标可以是负数（远西 / 基岩层以下），也可以远超 short 与 16 位定点范围。
 * 旧实现在别处用过「坐标 + 偏移再塞 short」的写法，那种编码在 y = -64 就开始失真。
 * 所以这里专门跑负数、INT 边界与「同一坐标的球体与环」。</p>
 */
class CoreStatusDataTest {

    /** 极简的 int[] 后端，模拟 ContainerData 的读写（不引入 MC 类型）。 */
    private static final class Slots {
        private final int[] values = new int[CoreStatus.DATA_COUNT];

        void write(CoreStatus status) {
            for (int i = 0; i < CoreStatus.DATA_COUNT; i++) {
                this.values[i] = status.dataAt(i);
            }
        }

        CoreStatus read() {
            return CoreStatus.read(index -> this.values[index]);
        }
    }

    /** 一份「全字段都非默认」的读数，避免「只有默认值恰好往返成功」的假阳性。 */
    private static CoreStatus sample(CoreStatus.Connection connection,
                                     CoreStatus.FormationReport sphere,
                                     CoreStatus.FormationReport ring, int quantum) {
        return sample(connection, sphere, ring, CoreStatus.FormationReport.EMPTY, quantum);
    }

    /** 同上，带第三份结构报告（虚境编织环）。 */
    private static CoreStatus sample(CoreStatus.Connection connection,
                                     CoreStatus.FormationReport sphere,
                                     CoreStatus.FormationReport ring,
                                     CoreStatus.FormationReport weavingRing, int quantum) {
        return new CoreStatus(connection, CoreStatus.OutputMode.FE, 777, 12.5F, 3.25F, 64.0F,
                4200, 100000, sphere, ring, weavingRing, quantum);
    }

    @Test
    void admissionRoundTripMissingInvalidAndRefresh() {
        assertFalse(CoreStatus.defaults().eraThreeContactAdmitted());
        assertFalse(new Slots().read().eraThreeContactAdmitted());
        for (CoreStatus.Connection connection : CoreStatus.Connection.values()) {
            for (boolean admitted : new boolean[] {false, true}) {
                CoreStatus source = new CoreStatus(connection, CoreStatus.OutputMode.FE, 1000,
                        0, 0, 0, 0, 0, CoreStatus.FormationReport.EMPTY,
                        CoreStatus.FormationReport.EMPTY, CoreStatus.FormationReport.EMPTY,
                        0, 0, 0, 0, 0L, 0.0D, admitted);
                Slots slots = new Slots();
                slots.write(source);
                assertEquals(admitted ? 1 : 0, slots.values[CoreStatus.ERA_THREE_CONTACT_ADMITTED_SLOT]);
                assertEquals(source, slots.read());
                assertEquals(admitted && connection.hasReadings(), slots.read().eraThreeContactAdmitted());
            }
        }
        Slots slots = new Slots();
        slots.values[CoreStatus.CONNECTION_SLOT] = CoreStatus.Connection.READY.ordinal();
        for (int value : new int[] {0, 1, 0, -1, 2, Integer.MAX_VALUE}) {
            slots.values[CoreStatus.ERA_THREE_CONTACT_ADMITTED_SLOT] = value;
            assertEquals(value == 1, slots.read().eraThreeContactAdmitted());
        }
    }

    @Nested
    @DisplayName("1. 槽位往返")
    class RoundTrip {

        @Test
        @DisplayName("完整读数写→读一致（含三种浮点、六态连接、三结构报告与量子态）")
        void fullRoundTrip() {
            CoreStatus.FormationReport sphere =
                    CoreStatus.FormationReport.of(5, 1234, 100, 64, -30);
            CoreStatus.FormationReport ring =
                    CoreStatus.FormationReport.of(2, 99, -7, -64, 8);
            CoreStatus.FormationReport weaving =
                    CoreStatus.FormationReport.of(6, 4242, -1, 65, 12);
            for (CoreStatus.Connection connection : CoreStatus.Connection.values()) {
                for (CoreStatus.OutputMode mode : CoreStatus.OutputMode.values()) {
                    CoreStatus source = new CoreStatus(connection, mode, 777, 12.5F, 3.25F, 64.0F,
                            4200, 100000, sphere, ring, weaving, 4);
                    Slots slots = new Slots();
                    slots.write(source);
                    assertEquals(source, slots.read(),
                            "写进去再读出来必须一模一样（" + connection + "/" + mode + "）");
                }
            }
        }

        @Test
        @DisplayName("槽数与连接状态槽的位置是硬契约（32 槽 / 最后一位）")
        void slotLayout() {
            assertEquals(32, CoreStatus.DATA_COUNT, "客户端与服务端必须同长");
            assertEquals(31, CoreStatus.CONNECTION_SLOT, "连接状态必须是最后一位");
            assertEquals(CoreStatus.DATA_COUNT - 1, CoreStatus.CONNECTION_SLOT);
            assertEquals(5, CoreStatus.REPORT_SLOTS, "一份结构报告 = 方块 + xyz + 状态");
            assertEquals(7, CoreStatus.SPHERE_SLOT, "球体报告下标是既有契约，不许漂");
            assertEquals(CoreStatus.SPHERE_SLOT + CoreStatus.REPORT_SLOTS, CoreStatus.RING_SLOT,
                    "两个报告必须紧邻，中间不留洞");
            assertEquals(17, CoreStatus.QUANTUM_SLOT, "量子链接槽下标是既有契约，不许漂");
            assertEquals(CoreStatus.QUANTUM_SLOT + 1, CoreStatus.WEAVING_RING_SLOT,
                    "编织环报告追加在量子链接之后（不动既有下标）");
            assertEquals(18, CoreStatus.WEAVING_RING_SLOT);
            // 本轮新顺序：编织环报告之后紧接四个编织/结晶读数，最后才是连接状态。
            assertEquals(CoreStatus.WEAVING_RING_SLOT + CoreStatus.REPORT_SLOTS,
                    CoreStatus.WEAVING_INVESTED_SLOT,
                    "编织环报告之后必须正好是「已投入」槽（没有洞）");
            assertEquals(CoreStatus.WEAVING_INVESTED_SLOT + 1, CoreStatus.WEAVING_TARGET_SLOT,
                    "四个新读数必须依次相邻");
            assertEquals(CoreStatus.WEAVING_TARGET_SLOT + 1, CoreStatus.CRYSTAL_RETURN_SLOT);
            assertEquals(CoreStatus.CRYSTAL_RETURN_SLOT + 1, CoreStatus.PENDING_HIGH_SLOT);
            assertEquals(CoreStatus.PENDING_HIGH_SLOT + 1, CoreStatus.PENDING_LOW_SLOT);
            assertEquals(CoreStatus.PENDING_LOW_SLOT + 1, CoreStatus.WEAVING_CONTACT_BONUS_HIGH_SLOT,
                    "编织联系度加成追加在待入库结晶之后");
            assertEquals(CoreStatus.WEAVING_CONTACT_BONUS_HIGH_SLOT + 1,
                    CoreStatus.WEAVING_CONTACT_BONUS_LOW_SLOT,
                    "double 位编码必须占相邻高/低两个槽");
            assertEquals(23, CoreStatus.WEAVING_INVESTED_SLOT, "已投入槽下标");
            assertEquals(24, CoreStatus.WEAVING_TARGET_SLOT, "满进度目标槽下标");
            assertEquals(25, CoreStatus.CRYSTAL_RETURN_SLOT, "结晶返还百分比槽下标");
            assertEquals(26, CoreStatus.PENDING_HIGH_SLOT, "待入库结晶高 32 位槽下标");
            assertEquals(27, CoreStatus.PENDING_LOW_SLOT, "待入库结晶低 32 位槽下标");
            assertEquals(28, CoreStatus.WEAVING_CONTACT_BONUS_HIGH_SLOT,
                    "编织联系度加成高 32 位槽下标");
            assertEquals(29, CoreStatus.WEAVING_CONTACT_BONUS_LOW_SLOT,
                    "编织联系度加成低 32 位槽下标");
            assertEquals(CoreStatus.WEAVING_CONTACT_BONUS_LOW_SLOT + 1, CoreStatus.ERA_THREE_CONTACT_ADMITTED_SLOT);
            assertEquals(30, CoreStatus.ERA_THREE_CONTACT_ADMITTED_SLOT);
            assertEquals(CoreStatus.ERA_THREE_CONTACT_ADMITTED_SLOT + 1, CoreStatus.CONNECTION_SLOT,
                    "连接状态必须紧跟在最后一个数据槽之后");
            assertEquals(CoreStatus.DATA_COUNT - 1, CoreStatus.CONNECTION_SLOT,
                    "连接状态永远是最后一位");
        }

        @Test
        @DisplayName("旧 8 参构造 = 三个空报告 + 空链接槽，且与新 record 的 equals 互通")
        void legacyConstructorIsAnEmptyReport() {
            CoreStatus legacy = new CoreStatus(CoreStatus.Connection.READY,
                    CoreStatus.OutputMode.AE, 500, 2.0F, 1.5F, 8.0F, 0, 0);
            CoreStatus explicit = new CoreStatus(CoreStatus.Connection.READY,
                    CoreStatus.OutputMode.AE, 500, 2.0F, 1.5F, 8.0F, 0, 0,
                    CoreStatus.FormationReport.EMPTY, CoreStatus.FormationReport.EMPTY,
                    CoreStatus.FormationReport.EMPTY, 0);
            assertEquals(explicit, legacy, "8 参便捷构造必须等价于「三报告为空 + 链接为 0」");
            assertEquals(0, legacy.sphere().stateId(), "空报告的状态 id = 0（CHECKING）");
            assertEquals(CoreStatus.FormationReport.EMPTY, legacy.sphere());
            assertEquals(CoreStatus.FormationReport.EMPTY, legacy.weavingRing());
            assertFalse(legacy.sphere().hasDetail(), "空报告没有细节");
        }

        @Test
        @DisplayName("三个报告互不串位：改动其中一个不影响另外两个与量子链接")
        void reportsDoNotBleed() {
            CoreStatus base = sample(CoreStatus.Connection.READY,
                    CoreStatus.FormationReport.EMPTY, CoreStatus.FormationReport.EMPTY, 0);
            CoreStatus withSphere = sample(CoreStatus.Connection.READY,
                    CoreStatus.FormationReport.of(5, 1234, 1, 2, 3),
                    CoreStatus.FormationReport.EMPTY, 0);
            Slots slots = new Slots();
            slots.write(withSphere);
            CoreStatus back = slots.read();
            assertEquals(withSphere.sphere(), back.sphere());
            assertEquals(base.ring(), back.ring(), "写球体不该动到环的槽");
            assertEquals(base.weavingRing(), back.weavingRing(), "写球体不该动到编织环的槽");
            assertEquals(0, back.quantumLinkState());
        }

        @Test
        @DisplayName("只写编织环：球体与环保持空、量子链接保持原值（下标不重叠）")
        void weavingRingIsItsOwnSlots() {
            CoreStatus.FormationReport weaving = CoreStatus.FormationReport.of(5, 4242, -9, 71, 300);
            Slots slots = new Slots();
            slots.write(sample(CoreStatus.Connection.READY,
                    CoreStatus.FormationReport.EMPTY, CoreStatus.FormationReport.EMPTY, weaving, 4));
            CoreStatus back = slots.read();
            assertEquals(weaving, back.weavingRing());
            assertEquals(CoreStatus.FormationReport.EMPTY, back.sphere());
            assertEquals(CoreStatus.FormationReport.EMPTY, back.ring());
            assertEquals(4, back.quantumLinkState(), "编织环的槽不许压到量子链接槽");
        }

        // ---- 本轮新增：编织进度 / 结晶返还 / 待入库结晶的往返 ---------------------------

        /**
         * 四个新读数全非默认时写→读必须完全一致。
         *
         * <p>这里的值刻意各不相同（640 / 1000 / 10 / 1234567890123）：
         * 若有人把相邻两个槽的读取写反，「已投入」与「目标」立刻不等，
         * 而如果都用同一个数就发现不了。{@code pendingCrystals} 取 &gt; 32 位的值，
         * 顺带守住「不能只写低 32 位」。</p>
         */
        @Test
        @DisplayName("编织/结晶/联系度加成读数全非默认时往返一致（含 > 32 位的 pendingCrystals）")
        void weavingAndCrystalRoundTrip() {
            CoreStatus source = new CoreStatus(CoreStatus.Connection.READY,
                    CoreStatus.OutputMode.AE, 777, 12.5F, 3.25F, 64.0F, 4200, 100000,
                    CoreStatus.FormationReport.EMPTY, CoreStatus.FormationReport.EMPTY,
                    CoreStatus.FormationReport.EMPTY, 4,
                    640, 1000, 10, 1234567890123L, 2.75D);
            Slots slots = new Slots();
            slots.write(source);
            CoreStatus back = slots.read();
            assertEquals(640, back.weavingInvested());
            assertEquals(1000, back.weavingTarget());
            assertEquals(10, back.crystalReturnPercent());
            assertEquals(1234567890123L, back.pendingCrystals(),
                    "待入库结晶必须精确 64 位往返（只读低 32 位会得到 1912276171）");
            assertEquals(2.75D, back.weavingContactBonus(), 0.0D,
                    "编织联系度加成必须按 double 位编码原样往返");
            assertEquals(source, back, "整份读数必须等价");
        }

        @Test
        @DisplayName("weavingContactBonus 的 double 位编码边界：0 / 0.25 / 10 / 极小值")
        void weavingContactBonusRoundTrip() {
            double[] values = {0.0D, 0.25D, 10.0D, 1.0E-12D, -0.0D};
            for (double bonus : values) {
                Slots slots = new Slots();
                slots.write(new CoreStatus(CoreStatus.Connection.READY, CoreStatus.OutputMode.AE,
                        0, 0.0F, 0.0F, 0.0F, 0, 0,
                        CoreStatus.FormationReport.EMPTY, CoreStatus.FormationReport.EMPTY,
                        CoreStatus.FormationReport.EMPTY, 0, 0, 0, 0, 0L, bonus));
                assertEquals(Double.doubleToLongBits(bonus),
                        Double.doubleToLongBits(slots.read().weavingContactBonus()),
                        "weavingContactBonus 必须逐位往返：" + bonus);
            }
        }

        /**
         * {@code pendingCrystals} 的边界值。
         *
         * <p><b>为什么专门测「只在高 32 位有值」</b>：这是「只写了一半」这类错误唯一的
         * 探针 —— 如果实现只写了低槽（或读的时候只读低槽），{@code 0x1_0000_0000}
         * 会读回 0，而 1234567890123 这种高低都有值的数却可能在别的巧合下蒙混过关。</p>
         *
         * <p>{@code -1L} 是坏包场景：数据槽没有校验，必须原样带过去，
         * 由 UI 决定怎么显示（而不是在传输层被静默改写成一个假的正数）。</p>
         */
        @Test
        @DisplayName("pendingCrystals 边界：0 / 1 / MAX / -1 / 只在高 32 位有值")
        void pendingCrystalsBoundaries() {
            long[] values = {0L, 1L, Long.MAX_VALUE, -1L, 0x0000_0001_0000_0000L};
            for (long pending : values) {
                Slots slots = new Slots();
                slots.write(new CoreStatus(CoreStatus.Connection.READY, CoreStatus.OutputMode.AE,
                        0, 0.0F, 0.0F, 0.0F, 0, 0,
                        CoreStatus.FormationReport.EMPTY, CoreStatus.FormationReport.EMPTY,
                        CoreStatus.FormationReport.EMPTY, 0, 0, 0, 0, pending));
                assertEquals(pending, slots.read().pendingCrystals(),
                        "pendingCrystals 必须原样往返：" + pending);
            }
        }

        @Test
        @DisplayName("crystalReturnPercent 0 = 未解锁，1 与 10 = 已解锁")
        void crystalReturnUnlockWindow() {
            assertFalse(withWeaving(0, 0, 0, 0L).crystalReturnUnlocked(), "0 = 未解锁");
            assertTrue(withWeaving(0, 0, 1, 0L).crystalReturnUnlocked(), "1% = 已解锁");
            assertTrue(withWeaving(0, 0, 10, 0L).crystalReturnUnlocked(), "10% = 已解锁");
        }

        @Test
        @DisplayName("weavingComplete：未满/刚好/超出/目标 0 四种边界")
        void weavingCompleteBoundaries() {
            assertFalse(withWeaving(999, 1000, 0, 0L).weavingComplete(), "差一个不算满");
            assertTrue(withWeaving(1000, 1000, 0, 0L).weavingComplete(), "刚好满算满");
            assertTrue(withWeaving(2000, 1000, 0, 0L).weavingComplete(), "超出也算满");
            assertFalse(withWeaving(0, 0, 0, 0L).weavingComplete(),
                    "目标 0 = 离线/未同步，绝不能算满");
        }

        @Test
        @DisplayName("满进度与「已投入 > 0 但目标未知」必须区分开")
        void weavingCompleteDoesNotConfuseUnknownTarget() {
            // 老存档/刚读档：投入量已经攒了一部分，但这一帧还没同步到目标值。
            // 若把 target == 0 当成「已达 0」，界面会在那一帧显示「已满」，下一帧又跳回去。
            assertFalse(withWeaving(500, 0, 0, 0L).weavingComplete(),
                    "有投入但没有目标 = 状态未知，不是满");
        }

        /** 一份只关心四个新读数的读数（其余字段固定，避免用例之间互相牵连）。 */
        private static CoreStatus withWeaving(int invested, int target, int percent, long pending) {
            return new CoreStatus(CoreStatus.Connection.READY, CoreStatus.OutputMode.AE,
                    0, 0.0F, 0.0F, 0.0F, 0, 0,
                    CoreStatus.FormationReport.EMPTY, CoreStatus.FormationReport.EMPTY,
                    CoreStatus.FormationReport.EMPTY, 0, invested, target, percent, pending);
        }
    }

    @Nested
    @DisplayName("2. 超过 short 上限的值")
    class WideValues {

        @Test
        @DisplayName("FE 存量 100000 / Integer.MAX_VALUE 原样往返（不被 short 截断）")
        void feAboveShortRange() {
            for (int stored : new int[] {32767, 32768, 100000, Integer.MAX_VALUE}) {
                Slots slots = new Slots();
                slots.write(new CoreStatus(CoreStatus.Connection.READY, CoreStatus.OutputMode.FE,
                        0, 0.0F, 0.0F, 0.0F, stored, Integer.MAX_VALUE));
                CoreStatus back = slots.read();
                assertEquals(stored, back.storedFe(), "FE 存量必须完整 32 位往返：" + stored);
                assertEquals(Integer.MAX_VALUE, back.capacityFe(), "FE 容量必须完整 32 位往返");
            }
        }

        @Test
        @DisplayName("负数不被 altered（配置/坏包可能给负容量，界面自己判）")
        void negativeSurvives() {
            Slots slots = new Slots();
            slots.write(new CoreStatus(CoreStatus.Connection.READY, CoreStatus.OutputMode.FE,
                    0, 0.0F, 0.0F, 0.0F, -5, -100));
            CoreStatus back = slots.read();
            assertEquals(-5, back.storedFe());
            assertEquals(-100, back.capacityFe());
        }

        @Test
        @DisplayName("结构坐标可为负、可到 INT 边界（不做偏移/定点编码）")
        void structureCoordinatesAreSignedInts() {
            int max = Integer.MAX_VALUE;
            int min = Integer.MIN_VALUE;
            for (int[] xyz : new int[][] {
                    {-1, -64, -1},                // 基岩层 / 世界原点西北
                    {-30000000, 320, 30000000},   // 世界边界
                    {max, min, 0},                // 整型两端（坏包也不该截断）
                    {0, 0, 0}}) {
                CoreStatus.FormationReport report = CoreStatus.FormationReport.of(4, 777,
                        xyz[0], xyz[1], xyz[2]);
                Slots slots = new Slots();
                slots.write(sample(CoreStatus.Connection.READY, report,
                        CoreStatus.FormationReport.EMPTY, 0));
                CoreStatus.FormationReport back = slots.read().sphere();
                assertEquals(report, back, "坐标必须原样往返：" + xyz[0] + "," + xyz[1] + "," + xyz[2]);
                assertEquals(xyz[0], back.x());
                assertEquals(xyz[1], back.y());
                assertEquals(xyz[2], back.z());
            }
        }

        @Test
        @DisplayName("最大状态 id（BLUEPRINT_UNAVAILABLE）不被符号位吃掉")
        void maxFormationStateIdSurvives() {
            // 结构枚举当前有 9 个成员 → 最大 ordinal 8；这里直接用 8 与一个「远大于枚举」的
            // 值各测一次：后者是坏包场景，槽位必须原样带过去（由客户端的 fromId 退化成
            // CHECKING，而不是在传输层被改写）。
            for (int stateId : new int[] {8, 12345}) {
                Slots slots = new Slots();
                slots.write(sample(CoreStatus.Connection.READY,
                        CoreStatus.FormationReport.of(stateId, 1, 0, 0, 0),
                        CoreStatus.FormationReport.EMPTY, 0));
                assertEquals(stateId, slots.read().sphere().stateId());
            }
        }
    }

    @Nested
    @DisplayName("3. 默认加载 = SYNCING / CHECKING / 空槽")
    class Defaults {

        @Test
        @DisplayName("全 0 的槽读出 SYNCING，且与 defaults() 完全相等")
        void zeroMeansSyncing() {
            CoreStatus fromZero = new Slots().read();
            assertEquals(CoreStatus.defaults(), fromZero,
                    "客户端 SimpleContainerData 默认全 0，必须与 defaults() 等价");
            assertEquals(CoreStatus.Connection.SYNCING, fromZero.connection(),
                    "全 0 必须是「同步中」而不是「就绪」");
            assertFalse(fromZero.isReady(), "同步中不能算就绪");
            assertFalse(fromZero.hasReadings(), "同步中不能把全 0 当真实读数");
        }

        @Test
        @DisplayName("全 0 的结构报告 = CHECKING 且无细节（不能让界面显示「缺少方块」）")
        void zeroStructureIsChecking() {
            CoreStatus fromZero = new Slots().read();
            assertEquals(0, fromZero.sphere().stateId(), "状态 id 0 = CHECKING");
            assertEquals(0, fromZero.ring().stateId());
            assertEquals(0, fromZero.weavingRing().stateId(), "第三份报告默认也是 CHECKING");
            assertFalse(fromZero.sphere().hasDetail(),
                    "方块 id 0 = 没有细节：界面据此不显示「期望方块 @ x,y,z」");
            assertFalse(fromZero.weavingRing().hasDetail(), "编织环默认没有细节");
            assertEquals(0, fromZero.quantumLinkState(), "0 = EMPTY = 空槽");
        }

        @Test
        @DisplayName("全 0 槽块已占满 32 槽：越界下标读到 0 而不是崩溃")
        void everyDeclaredSlotIsZeroOrMore() {
            Slots slots = new Slots();
            for (int i = 0; i < CoreStatus.DATA_COUNT; i++) {
                assertEquals(0, slots.values[i], "第 " + i + " 槽的初始值必须是 0");
            }
            assertEquals(CoreStatus.DATA_COUNT, slots.values.length,
                    "槽块长度必须等于 DATA_COUNT");
        }

        @Test
        @DisplayName("全 0 的编织/加成读数是 0：目标 0 = 未同步（而不是「已满」）")
        void zeroWeavingReadings() {
            CoreStatus fromZero = new Slots().read();
            assertEquals(0, fromZero.weavingInvested(), "全 0 槽 → 已投入 0");
            assertEquals(0, fromZero.weavingTarget(), "全 0 槽 → 目标 0 = 未同步/离线");
            assertEquals(0, fromZero.crystalReturnPercent(), "全 0 槽 → 未解锁");
            assertEquals(0L, fromZero.pendingCrystals(), "全 0 槽 → 没有待领取结晶");
            assertEquals(0.0D, fromZero.weavingContactBonus(), 0.0D,
                    "全 0 槽 → 编织联系度加成 0（未同步）");
            assertFalse(fromZero.weavingComplete(), "目标 0 绝不能算满");
            assertFalse(fromZero.crystalReturnUnlocked(), "0 = 未解锁");
            // defaults() 与「全 0 槽读回」必须仍然等价（客户端 SimpleContainerData 的默认态）。
            assertEquals(CoreStatus.defaults(), fromZero,
                    "defaults() 必须与全 0 槽读回完全相等（新读数也填 0）");
        }

        @Test
        @DisplayName("越界的连接状态值退化成 SYNCING（坏包不崩客户端）")
        void outOfRangeConnectionFallsBack() {
            Slots slots = new Slots();
            slots.values[CoreStatus.CONNECTION_SLOT] = 999;
            assertEquals(CoreStatus.Connection.SYNCING, slots.read().connection());

            slots.values[CoreStatus.CONNECTION_SLOT] = -1;
            assertEquals(CoreStatus.Connection.SYNCING, slots.read().connection());
        }

        @Test
        @DisplayName("六态的 hasReadings 只有 CORE_NOT_READY / READY 为真")
        void readingsAvailability() {
            assertFalse(CoreStatus.Connection.SYNCING.hasReadings());
            assertFalse(CoreStatus.Connection.TERMINAL_DISCONNECTED.hasReadings());
            assertFalse(CoreStatus.Connection.CORE_NOT_FOUND.hasReadings());
            assertFalse(CoreStatus.Connection.CORE_DISCONNECTED.hasReadings());
            assertTrue(CoreStatus.Connection.CORE_NOT_READY.hasReadings(),
                    "核心在、读数真实，只是没通电 —— 读数必须保留");
            assertTrue(CoreStatus.Connection.READY.hasReadings());
        }
    }

    @Nested
    @DisplayName("4. 每秒换算与 FE 零容量")
    class Presentation {

        @Test
        @DisplayName("线上是 /tick，展示是 /second（×20）")
        void perSecondConversion() {
            CoreStatus status = new CoreStatus(CoreStatus.Connection.READY, CoreStatus.OutputMode.AE,
                    500, 2.0F, 1.5F, 8.0F, 0, 0);
            assertEquals(30.0D, status.actualPerSecond(), 1e-6D, "1.5/t × 20 = 30/s");
            assertEquals(160.0D, status.limitPerSecond(), 1e-6D, "8/t × 20 = 160/s");
        }

        @Test
        @DisplayName("FE 容量 0 时填充比例是 0，不产生 NaN")
        void zeroCapacityIsSafe() {
            CoreStatus status = new CoreStatus(CoreStatus.Connection.READY, CoreStatus.OutputMode.FE,
                    0, 0.0F, 0.0F, 0.0F, 500, 0);
            assertFalse(status.hasFeCapacity(), "容量 0 = 配置把缓冲关了");
            assertEquals(0.0D, status.feFill(), 0.0D, "零容量不能除出 NaN / Infinity");
            assertFalse(Double.isNaN(status.feFill()));
        }

        @Test
        @DisplayName("填充比例夹到 [0,1]：坏包给的超量不该画出面板外")
        void fillIsClamped() {
            assertEquals(0.5D, new CoreStatus(CoreStatus.Connection.READY, CoreStatus.OutputMode.FE,
                    0, 0, 0, 0, 50, 100).feFill(), 1e-9D);
            assertEquals(1.0D, new CoreStatus(CoreStatus.Connection.READY, CoreStatus.OutputMode.FE,
                    0, 0, 0, 0, 500, 100).feFill(), 1e-9D, "超过容量夹到 1");
            assertEquals(0.0D, new CoreStatus(CoreStatus.Connection.READY, CoreStatus.OutputMode.FE,
                    0, 0, 0, 0, -50, 100).feFill(), 1e-9D, "负存量夹到 0");
        }

        @Test
        @DisplayName("CORE_NOT_READY 保留真实 FE 读数（界面要显示「有电但没通电」）")
        void notReadyKeepsReadings() {
            CoreStatus status = new CoreStatus(CoreStatus.Connection.CORE_NOT_READY,
                    CoreStatus.OutputMode.FE, 320, 1.0F, 0.5F, 4.0F, 1200, 100000);
            assertTrue(status.hasReadings());
            assertFalse(status.isReady(), "未就绪不能算就绪");
            assertEquals(1200, status.storedFe(), "未就绪时 FE 读数必须仍然是真的");
        }
    }

    @Nested
    @DisplayName("5. 结构/量子状态枚举的线协议")
    class WireEnums {

        /**
         * 反射取枚举，而不是 {@code import dev.voidcore.structure.FormationState}。
         *
         * <p><b>为什么必须反射</b>：test 源集是<b>零 MC 依赖</b>的（build.gradle 里写死了这条线）。
         * {@code FormationState} 可能是纯 JDK，但它的邻居 {@code StructureCheck} 带着
         * {@code BlockPos} / {@code BlockState}；一旦有人在 {@code FormationState} 上顺手加一个
         * 返回 {@code Component} 的方法，直接 import 会让<b>整个 test 源集编译失败</b> ——
         * 连与本类无关的用例都跑不了。反射让「枚举顺序是线协议」这条断言与它的依赖面解耦。</p>
         *
         * <p>只读 {@code values()} 与 {@code fromId(int)}，不碰任何可能带 MC 类型的成员。</p>
         */
        private static Object[] enumValues(String className) {
            try {
                Class<?> type = Class.forName(className);
                assertTrue(type.isEnum(), className + " 必须是枚举");
                return type.getEnumConstants();
            } catch (ClassNotFoundException e) {
                throw new AssertionError("找不到 " + className
                        + "：线协议的另一端还没落地，本用例无法验证", e);
            }
        }

        private static Object fromId(String className, int id) {
            try {
                Class<?> type = Class.forName(className);
                return type.getMethod("fromId", int.class).invoke(null, id);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(className + ".fromId(int) 不可调用", e);
            }
        }

        @Test
        @DisplayName("FormationState 的 ordinal 是线协议：声明顺序一个字都不能改")
        void formationStateOrderIsTheWireProtocol() {
            // 这段硬编码就是「线协议」本身。改动 FormationState 的声明顺序会让这里失败 ——
            // 那正是它存在的意义：宣告式地把那次改动暴露在编译/测试期，而不是等到
            // 旧客户端把 WRONG_STATE 显示成 MISSING_BLOCK。
            String[] expected = {"CHECKING", "LOCKED", "MISSING_BLOCK", "WRONG_STATE",
                    "CHUNKS_UNLOADED", "FORMED", "NEEDS_SPHERE", "NO_CONTROLLER",
                    "BLUEPRINT_UNAVAILABLE"};
            Object[] values = enumValues("dev.voidcore.structure.FormationState");
            assertEquals(expected.length, values.length, "枚举成员数变了：线协议必须重新评估");
            for (int i = 0; i < expected.length; i++) {
                assertEquals(expected[i], ((Enum<?>) values[i]).name(),
                        "第 " + i + " 个成员必须仍是 " + expected[i]);
                assertEquals(i, ((Enum<?>) values[i]).ordinal());
                assertEquals(values[i], fromId("dev.voidcore.structure.FormationState", i),
                        "fromId(" + i + ") 必须还原成 " + expected[i]);
            }
        }

        @Test
        @DisplayName("FormationState.fromId 越界退化成 CHECKING（坏包不抛、不显示不存在的状态）")
        void formationStateFromIdFallsBack() {
            Object checking = enumValues("dev.voidcore.structure.FormationState")[0];
            assertEquals(checking, fromId("dev.voidcore.structure.FormationState", -1));
            assertEquals(checking, fromId("dev.voidcore.structure.FormationState", 999));
        }

        @Test
        @DisplayName("QuantumLinkState：EMPTY/INVALID/WAITING/BUSY/LINKED/SAME_GRID 的顺序与 fromId")
        void quantumLinkStateOrderAndFromId() {
            String[] expected = {"EMPTY", "INVALID", "WAITING", "BUSY", "LINKED", "SAME_GRID"};
            Object[] values = enumValues("dev.voidcore.logic.QuantumLinkState");
            assertEquals(expected.length, values.length);
            for (int i = 0; i < expected.length; i++) {
                assertEquals(expected[i], ((Enum<?>) values[i]).name());
                assertEquals(values[i], fromId("dev.voidcore.logic.QuantumLinkState", i));
            }
            assertEquals(values[0], fromId("dev.voidcore.logic.QuantumLinkState", -1),
                    "负数退化成 EMPTY");
            assertEquals(values[0], fromId("dev.voidcore.logic.QuantumLinkState", 99),
                    "越界退化成 EMPTY");
            assertNotEquals(values[0], values[4], "别把 LINKED 也退化成 EMPTY");
        }

        @Test
        @DisplayName("量子链接状态在槽位里原样往返（每个枚举成员各一次）")
        void quantumStateRoundTrips() {
            for (Object constant : enumValues("dev.voidcore.logic.QuantumLinkState")) {
                int id = ((Enum<?>) constant).ordinal();
                Slots slots = new Slots();
                slots.write(sample(CoreStatus.Connection.READY,
                        CoreStatus.FormationReport.EMPTY, CoreStatus.FormationReport.EMPTY, id));
                assertEquals(id, slots.read().quantumLinkState(),
                        constant + " 必须能原样往返");
            }
        }
    }

    /**
     * 联系度不再夹到 1000‰。
     *
     * <h2>为什么这条必须在离线覆盖</h2>
     * <p>虚境编织环成型后服务端会算出 &gt;100% 的真实联系度。旧实现
     * {@code Math.clamp(core.getContactPermille(), 0, 1000)} 会把它压回 1000，
     * 于是<b>只有玩家付清全部材料、把环建好的那一刻</b>这个 bug 才会显形，
     * 而且表现为「界面清清楚楚写着 100.0%，但产量明显超过上限」。
     * 夹取现在是展示层的职责（条形填充夹 0..1），采样层必须原样转发。
     */
    @Nested
    @DisplayName("6. 超过 100% 的联系度必须原样上线")
    class OverCapContact {

        @Test
        @DisplayName("1425‰（142.5%）原样往返，不被夹成 1000")
        void contactPermilleKeepsOverCapValue() {
            Slots slots = new Slots();
            slots.write(new CoreStatus(CoreStatus.Connection.READY, CoreStatus.OutputMode.AE,
                    1425, 2.0F, 1.5F, 8.0F, 0, 0));
            assertEquals(1425, slots.read().contactPermille(),
                    "超限联系度必须在数据槽里原样保存（夹取交给展示层）");

            slots.write(new CoreStatus(CoreStatus.Connection.READY, CoreStatus.OutputMode.AE,
                    1000, 2.0F, 1.5F, 8.0F, 0, 0));
            assertEquals(1000, slots.read().contactPermille(), "刚好 100% 仍是 1000");

            slots.write(new CoreStatus(CoreStatus.Connection.READY, CoreStatus.OutputMode.AE,
                    2000, 2.0F, 1.5F, 8.0F, 0, 0));
            assertEquals(2000, slots.read().contactPermille(), "200% 也不被截断");
        }

        @Test
        @DisplayName("采样点不再有 1000 的上限（源码契约：getContactPermille 直传）")
        void sampleDoesNotClampContact() throws Exception {
            String source = java.nio.file.Files.readString(
                            java.nio.file.Path.of("src/main/java/dev/voidcore/menu/CoreStatusData.java"))
                    .replaceAll("(?s)/\\*.*?\\*/", "")
                    .replaceAll("(?m)//[^\\r\\n]*", "");
            assertFalse(source.contains("Math.clamp(core.getContactPermille()"),
                    "采样层不许再夹联系度：夹取是展示层（条形填充）的职责");
            assertTrue(source.contains("core.getContactPermille()"),
                    "采样必须转发核心的真实联系度");
        }
    }

    /**
     * 采样点的源码契约。
     *
     * <h2>为什么这里只能查源码</h2>
     * <p>{@code CoreStatusData.sample(...)} 的入参是 {@code PowerCoreBlockEntity}，
     * 而 test 源集零 MC 依赖（见类注释）—— 直接调用会让整个源集编译失败。
     * 所以「空核心清空三份报告」「编织环报告真的被转发」这两条用源码断言钉住，
     * 行为本身由上面的槽位往返用例覆盖（那是纯 JDK 的）。
     */
    @Nested
    @DisplayName("7. 采样点的源码契约")
    class SampleContract {

        private String source() throws Exception {
            return java.nio.file.Files.readString(
                            java.nio.file.Path.of("src/main/java/dev/voidcore/menu/CoreStatusData.java"))
                    .replaceAll("(?s)/\\*.*?\\*/", "")
                    .replaceAll("(?m)//[^\\r\\n]*", "");
        }

        @Test
        @DisplayName("编织环报告必须被转发（少这一句，界面永远显示「检测中」）")
        void weavingReportIsForwarded() throws Exception {
            String source = source();
            assertTrue(source.contains("core.getWeavingRingFormation()"),
                    "采样必须包含第三份结构报告的核心来源");
            assertTrue(source.contains("report(core.getSphereFormation())")
                            && source.contains("report(core.getRingFormation())")
                            && source.contains("report(core.getWeavingRingFormation())"),
                    "三份报告必须各自取自己的来源，不许互相顶替");
        }

        @Test
        @DisplayName("空核心 = 干净的一块（8 参构造，三报告 EMPTY、联系度 0）")
        void nullCoreClearsEverything() throws Exception {
            String source = source();
            int start = source.indexOf("static CoreStatus sample(");
            assertTrue(start >= 0);
            int end = source.indexOf("\n    }", start);
            String body = source.substring(start, end);
            int nullBranch = body.indexOf("if (core == null)");
            assertTrue(nullBranch >= 0, "必须有「没有核心」的分支");
            int guardEnd = body.indexOf("\n        }", nullBranch);
            String guard = body.substring(nullBranch, guardEnd);
            assertTrue(guard.contains("new CoreStatus("),
                    "空核心分支必须构造一份全 0 读数");
            assertFalse(guard.contains("getSphereFormation")
                            || guard.contains("getRingFormation")
                            || guard.contains("getWeavingRingFormation"),
                    "空核心分支不许带上上一台核心的结构报告（那是陈旧快照）");
        }
        @Test
        @DisplayName("槽块长度只认 DATA_COUNT：apply / getCount 不许写死数字")
        void slotCountComesFromTheSharedConstant() throws Exception {
            String source = source();
            assertTrue(source.contains("new int[CoreStatus.DATA_COUNT]"),
                    "槽块长度必须来自 DATA_COUNT（写死 19 会让新槽永远收不到值）");
            assertTrue(source.contains("i < CoreStatus.DATA_COUNT"),
                    "apply 必须遍历 DATA_COUNT —— 少写一位，最后一个槽就永远是 0");
            assertTrue(source.contains("return CoreStatus.DATA_COUNT;"),
                    "getCount 必须返回 DATA_COUNT");
        }

        @Test
        @DisplayName("编织联系度加成由服务端核心快照采样进入读数块")
        void weavingContactBonusIsSampledFromCore() throws Exception {
            assertTrue(source().contains("UpgradeUnlockEvaluator.eraThreeContactAdmitted(core.getContact())"),
                    "准入必须采样实际 double 的共享谓词");
            assertTrue(source().contains("core.weavingContactBonus()"),
                    "CoreStatusData.sample 必须采样服务端快照的 weavingContactBonus");
        }
    }
}
