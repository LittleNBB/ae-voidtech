package dev.voidcore.menu;

import java.util.function.IntUnaryOperator;

/**
 * 两个界面共用的核心读数块 —— <b>纯 JDK，零 MC 依赖</b>（test 源集没有 MC 类，槽位往返必须能离线验证）。
 *
 * <h2>线格式（固定 24 槽）</h2>
 * <pre>
 *  0 输出模式   1 联系度‰   2 AE/t   3 EMA 实际/t   4 上限/t
 *  5 FE 存量    6 FE 容量
 *  7 .. 11      中央球体结构报告（期望方块 state id / 世界 x / y / z / FormationState id）
 * 12 .. 16      物质转换环结构报告（同构）
 * 17            量子链接状态（QuantumLinkState id）
 * 18 .. 22      虚境编织环结构报告（同构）
 * 23            连接状态（永远最后）
 * </pre>
 *
 * <p><b>为什么编织环的报告排在量子链接之后</b>：量子链接本来占 17，而 17 是「读数块里
 * 最后一条与结构无关的指标」。把新报告插在 16 与 17 之间会平移量子链接槽，
 * 而量子链接槽被核心面板的 QES 行与多份离线测试按绝对下标引用；
 * 追加在末尾既不移动任何既有下标，也让「连接状态永远最后」这条不变量继续成立。</p>
 *
 * <p>连接状态<b>放在最后</b>：读数都是它的附加信息，客户端应当「先备好读数、最后确认是否可信」；
 * 若它在前，中间态会短暂显示「在线 + 全 0」。FE 用完整 32 位整型（NeoForge 的
 * {@code AdvancedContainerSetDataPayload} 按 {@code VAR_INT} 下发，已核实），
 * 所以 100000 乃至 {@link Integer#MAX_VALUE} 都能原样往返；浮点用位编码，不做定点缩放。</p>
 *
 * <h2>为什么结构报告走「5 个 int」而不是发对象</h2>
 * <p>数据槽只认 int，而结构检查结果是一个带 {@code BlockPos} / {@code BlockState} 的对象。
 * 把整个 {@code StructureCheck} 序列化成字节流塞进 int 槽是本末倒置：这里只保留
 * <b>客户端真正需要重画的三样东西</b> —— 期望方块的 state id、世界坐标、状态 id。
 * 客户端拿 {@code Block.stateById(id)} 就能还原方块与朝向，拿
 * {@code FormationState.fromId(id)} 就能取本地化文案；服务端不必为「客户端要不要名字」
 * 多背任何负担。</p>
 *
 * <p><b>坐标为有符号整数</b>：世界坐标可以是负数（1.7 之后没有「世界只在正半轴」的假设），
 * 也可以远超 32767。这里直接存原值，不做任何夹取或偏移编码。</p>
 *
 * <p><b>「没有细节」的判据是 {@code blockStateId == 0}</b>：0 是
 * {@code Block.stateById(0)} 对应的空气，服务端永远不会把一个「期望空气」当成缺块报告，
 * 所以 0 天然是「这次检查没有定位到具体方块」的哨兵。于是坐标在无细节时可以是任意值，
 * 客户端不会误显示。</p>
 *
 * <p><b>未同步 / 无读数时两个报告都是 {@link FormationReport#EMPTY}</b>：
 * stateId = 0 = {@code FormationState#CHECKING}，量子链接 stateId = 0 = 空槽。
 * 于是「客户端 {@code SimpleContainerData} 默认全 0」与 {@link #defaults()} 完全等价，
 * 界面会显示「检测中 / 等待装入」而不是「未建成 / 已连接」。</p>
 */
public record CoreStatus(Connection connection, OutputMode mode, int contactPermille, float aePerTick,
                         float actualPerTick, float limitPerTick, int storedFe, int capacityFe,
                         FormationReport sphere, FormationReport ring, FormationReport weavingRing,
                         int quantumLinkState) {

    /** 槽数（客户端与服务端必须同长）。 */
    public static final int DATA_COUNT = 24;

    /** 连接状态槽 = 最后一位。 */
    public static final int CONNECTION_SLOT = DATA_COUNT - 1;

    /** 单个结构报告占用的槽数：期望方块 state id + x + y + z + 状态 id。 */
    public static final int REPORT_SLOTS = 5;

    /** 中央球体报告的起始槽。 */
    public static final int SPHERE_SLOT = 7;

    /** 物质转换环报告的起始槽。 */
    public static final int RING_SLOT = SPHERE_SLOT + REPORT_SLOTS;

    /** 量子链接状态槽（在连接状态之前一位）。 */
    public static final int QUANTUM_SLOT = RING_SLOT + REPORT_SLOTS;

    /** 虚境编织环报告的起始槽（追加在量子链接槽之后，不动任何既有下标）。 */
    public static final int WEAVING_RING_SLOT = QUANTUM_SLOT + 1;

    /**
     * 一次结构检查的线格式快照。
     *
     * <p>字段顺序与槽内顺序一致：{@code [blockStateId, x, y, z, stateId]}。
     * {@code stateId} 是 {@code dev.voidcore.structure.FormationState} 的 <b>ordinal</b>
     * （该枚举的声明顺序就是线协议：CHECKING, LOCKED, MISSING_BLOCK, WRONG_STATE,
     * CHUNKS_UNLOADED, FORMED, NEEDS_SPHERE, NO_CONTROLLER, BLUEPRINT_UNAVAILABLE）。
     * 客户端用 {@code FormationState.fromId(id)} 还原，越界会退化成 CHECKING。</p>
     *
     * <p>这个 record <b>刻意不引用</b> {@code FormationState} 或 {@code BlockState}：
     * 它是纯 JDK 的，所以离线测试能把「负坐标 / 超大坐标 / 未知状态 id」原样跑一遍。</p>
     */
    public record FormationReport(int blockStateId, int x, int y, int z, int stateId) {

        /** 无细节报告：stateId 0 = CHECKING，blockStateId 0 = 没有期望方块。 */
        public static final FormationReport EMPTY = new FormationReport(0, 0, 0, 0, 0);

        /** 服务端采样用：状态 id + 期望方块 id + 世界坐标（坐标可为负）。 */
        public static FormationReport of(int stateId, int blockStateId, int x, int y, int z) {
            return new FormationReport(blockStateId, x, y, z, stateId);
        }

        /**
         * 本次检查是否带可显示的细节（期望方块 + 坐标）。
         *
         * <p>判据只看 {@code blockStateId != 0}：0 是空气，"期望空气"从不作为缺块报告出现，
         * 所以它是天然的哨兵，不需要再多一个占用位标记槽。</p>
         */
        public boolean hasDetail() {
            return this.blockStateId != 0;
        }

        /** 槽内取第 {@code local} 位（0..4），与 {@link #FormationReport(int, int, int, int, int)} 参数同序。 */
        int at(int local) {
            return switch (local) {
                case 0 -> this.blockStateId;
                case 1 -> this.x;
                case 2 -> this.y;
                case 3 -> this.z;
                case 4 -> this.stateId;
                default -> throw new IndexOutOfBoundsException("FormationReport slot " + local);
            };
        }
    }

    /** 连接状态。{@link #hasReadings()} = 此刻的读数是否可信。 */
    public enum Connection {
        /** 客户端尚未收到同步（全 0 即此态）：不能说任何结论。 */
        SYNCING(false),
        /** 终端不在网络上。 */
        TERMINAL_DISCONNECTED(false),
        /** 终端在线，但网格上从未出现过核心。 */
        CORE_NOT_FOUND(false),
        /** 曾绑定过核心，现在它不在当前网格上（被拆 / 换人 / 区块卸载）。 */
        CORE_DISCONNECTED(false),
        /** 核心在、读数真实，但 AE 节点未激活（没电 / 没频道）。 */
        CORE_NOT_READY(true),
        /** 一切正常。 */
        READY(true);

        private final boolean hasReadings;

        Connection(boolean hasReadings) {
            this.hasReadings = hasReadings;
        }

        public boolean hasReadings() {
            return this.hasReadings;
        }

        static Connection fromData(int value) {
            Connection[] values = values();
            // 越界（坏包）退化成 SYNCING 而不是抛：让界面停在「同步中」比崩客户端好。
            return value < 0 || value >= values.length ? SYNCING : values[value];
        }
    }

    /** 输出模式（独立编号，不复用 {@code PowerCoreMenu.MODE_*} 的旧编码）。 */
    public enum OutputMode {
        OFFLINE,
        AE,
        FE;

        static OutputMode fromData(int value) {
            OutputMode[] values = values();
            return value < 0 || value >= values.length ? OFFLINE : values[value];
        }
    }

    /**
     * 旧的 8 参构造（读数只有 8 槽那一版）—— <b>保留成便捷重载</b>。
     *
     * <p>它的语义是「这次读不到任何结构 / 量子信息」：三个报告都是
     * {@link FormationReport#EMPTY}（CHECKING）、量子链接 0（空槽）。这让所有
     * 「只关心产能与 FE」的既有代码与离线测试不必多传 12 个实参，
     * 也让「结构信息暂缺」有一个不会说谎的默认值。</p>
     */
    public CoreStatus(Connection connection, OutputMode mode, int contactPermille, float aePerTick,
                      float actualPerTick, float limitPerTick, int storedFe, int capacityFe) {
        this(connection, mode, contactPermille, aePerTick, actualPerTick, limitPerTick, storedFe,
                capacityFe, FormationReport.EMPTY, FormationReport.EMPTY, FormationReport.EMPTY, 0);
    }

    /** 全 0 + SYNCING：与客户端未同步的 {@code int[]} 完全等价。 */
    public static CoreStatus defaults() {
        return new CoreStatus(Connection.SYNCING, OutputMode.OFFLINE, 0, 0.0F, 0.0F, 0.0F, 0, 0);
    }

    /** 从数据槽读取。 */
    static CoreStatus read(IntUnaryOperator data) {
        return new CoreStatus(Connection.fromData(data.applyAsInt(CONNECTION_SLOT)),
                OutputMode.fromData(data.applyAsInt(0)), data.applyAsInt(1),
                Float.intBitsToFloat(data.applyAsInt(2)), Float.intBitsToFloat(data.applyAsInt(3)),
                Float.intBitsToFloat(data.applyAsInt(4)), data.applyAsInt(5), data.applyAsInt(6),
                readReport(data, SPHERE_SLOT), readReport(data, RING_SLOT),
                readReport(data, WEAVING_RING_SLOT),
                data.applyAsInt(QUANTUM_SLOT));
    }

    /** 从 {@code base} 起的 5 个槽拼回一份报告（顺序见 {@link FormationReport}）。 */
    private static FormationReport readReport(IntUnaryOperator data, int base) {
        return new FormationReport(data.applyAsInt(base), data.applyAsInt(base + 1),
                data.applyAsInt(base + 2), data.applyAsInt(base + 3), data.applyAsInt(base + 4));
    }

    /** 写入数据槽（{@link #read} 的镜像）。 */
    int dataAt(int index) {
        return switch (index) {
            case 0 -> this.mode.ordinal();
            case 1 -> this.contactPermille;
            case 2 -> Float.floatToIntBits(this.aePerTick);
            case 3 -> Float.floatToIntBits(this.actualPerTick);
            case 4 -> Float.floatToIntBits(this.limitPerTick);
            case 5 -> this.storedFe;
            case 6 -> this.capacityFe;
            case QUANTUM_SLOT -> this.quantumLinkState;
            case CONNECTION_SLOT -> this.connection.ordinal();
            default -> reportDataAt(index);
        };
    }

    /** 三个结构报告摊平的槽（{@link #SPHERE_SLOT} 起 15 个，中间夹着量子链接槽）。 */
    private int reportDataAt(int index) {
        if (index >= SPHERE_SLOT && index < SPHERE_SLOT + REPORT_SLOTS) {
            return this.sphere.at(index - SPHERE_SLOT);
        }
        if (index >= RING_SLOT && index < RING_SLOT + REPORT_SLOTS) {
            return this.ring.at(index - RING_SLOT);
        }
        if (index >= WEAVING_RING_SLOT && index < WEAVING_RING_SLOT + REPORT_SLOTS) {
            return this.weavingRing.at(index - WEAVING_RING_SLOT);
        }
        throw new IndexOutOfBoundsException(index);
    }

    public boolean isReady() {
        return this.connection == Connection.READY;
    }

    /** 读数是否可信（见 {@link Connection#hasReadings()}）。 */
    public boolean hasReadings() {
        return this.connection.hasReadings();
    }

    /** 每秒实际消耗（线上传的是 /tick）。 */
    public double actualPerSecond() {
        return this.actualPerTick * 20.0D;
    }

    /** 每秒吞吐上限（线上传的是 /tick）。 */
    public double limitPerSecond() {
        return this.limitPerTick * 20.0D;
    }

    /** 容量是否有效（配置可把 {@code feBufferCapacity} 设成 0）。 */
    public boolean hasFeCapacity() {
        return this.capacityFe > 0;
    }

    /** FE 填充比例 ∈ [0,1]；容量为 0 或坏值返回 0（除零会得到 NaN，画不出条）。 */
    public double feFill() {
        if (!hasFeCapacity()) {
            return 0.0D;
        }
        double ratio = (double) this.storedFe / (double) this.capacityFe;
        return Double.isNaN(ratio) ? 0.0D : Math.clamp(ratio, 0.0D, 1.0D);
    }
}
