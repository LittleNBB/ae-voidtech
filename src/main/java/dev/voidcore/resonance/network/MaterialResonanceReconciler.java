package dev.voidcore.resonance.network;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * WS01 物质共振持久规则的纯协调器（包内可见、无 AE2/Minecraft 依赖）。
 *
 * <p>本类只消费由生产适配器（Grid Service）按当前服务端 tick 的真实事实构造的 {@link Observation}，
 * 按合同有序规则调用真实 {@link MaterialResonanceSavedData} 的既有 mutator 与只读快照方法，
 * 返回 {@link ReconcileOutcome} 供适配器消费运行期可用性、诊断码与连续确认状态。</p>
 *
 * <p><b>不提供只读布尔模式</b>：每次调用都会在目标状态真实变化时应用规则允许的既有 mutator；
 * 重复观测、raw 数据、不完整观测、他域诊断等路径保持零写入。</p>
 *
 * <p><b>瞬态状态</b>：本类自身无任何字段、无静态可变状态；连续确认状态通过
 * {@link ReconcileOutcome#nextDrift()} 显式传回调用方保存。</p>
 */
final class MaterialResonanceReconciler {
    /** 连续两次合格确认的最小 server tick 间隔。 */
    static final int CONFIRMATION_INTERVAL_TICKS = 20;

    /** 重复 CoreId 的本切片自有诊断（与 CONFLICT 配对）。 */
    static final String DIAG_DUPLICATE_CORE_ID = "ws01:duplicate_core_id";
    /** 环身份无效的本切片自有诊断（与 AMBIGUOUS 配对）。 */
    static final String DIAG_RING_ID_INVALID = "ws01:ring_id_invalid";
    /** 同一 RingId 出现在多个控制器位置的本切片自有诊断（与 CONFLICT 配对）。 */
    static final String DIAG_DUPLICATE_RING_ID = "ws01:duplicate_ring_id";
    /** 无历史绑定且存在多个有效环的本切片自有诊断（与 AMBIGUOUS 配对）。 */
    static final String DIAG_MULTIPLE_RINGS = "ws01:multiple_rings";
    /** 目标单环的持久环记录已绑定其他网络时的本切片自有诊断（与 AMBIGUOUS 配对）。 */
    static final String DIAG_RING_BOUND_ELSEWHERE = "ws01:ring_bound_elsewhere";

    private MaterialResonanceReconciler() {
    }

    /**
     * 唯一协调入口：按定稿有序规则（R0–R10 与 §4.4 分支）评估当前观测并应用必要的既有 mutator。
     *
     * <p>{@code data} 在观测不完整（R0）或 CoreId 缺失（R1）时不会被访问，可传 {@code null}；
     * 其余情况必须为真实 {@link MaterialResonanceSavedData} 实例。{@code serverTick} 为服务实例
     * 单调递增的 server tick 计数，仅用于连续确认间隔比较。{@code previousDrift} 为上一 tick
     * 保存的连续确认状态，可为 {@code null}。</p>
     */
    static ReconcileOutcome reconcile(MaterialResonanceSavedData data, Observation observation,
            long serverTick, DriftConfirmation previousDrift) {
        Objects.requireNonNull(observation, "observation");

        // R0：观测不完整，不访问 SavedData、零写，并清除连续确认。
        if (!observation.observationCertain()) {
            return new ReconcileOutcome(false,
                    new RuntimeAvailability(RuntimeAvailability.Kind.INCOMPLETE_OBSERVATION,
                            null, null, observation.incompleteDetail()),
                    observation.incompleteDetail(), null);
        }

        // R1：任一成员 CoreId 缺失/无效，无法确认成员集合；不访问 SavedData、零写并清确认。
        if (observation.missingCoreId()) {
            return new ReconcileOutcome(false,
                    new RuntimeAvailability(RuntimeAvailability.Kind.IDENTITY_CONFLICT,
                            null, null, "MISSING_CORE_ID"),
                    "MISSING_CORE_ID", null);
        }

        Objects.requireNonNull(data, "data");

        // R2：raw 保留数据只读；不调用任何 mutator，零写并清确认。
        if (!data.isWritable()) {
            return new ReconcileOutcome(false,
                    new RuntimeAvailability(RuntimeAvailability.Kind.RAW_PRESERVED, null, null, ""),
                    "", null);
        }

        // 归并当前已观测成员事实，派生 coreSet、环列表与局部异常标志。
        List<MemberFact> members = observation.members();
        Set<UUID> coreSet = new HashSet<>();
        boolean duplicateCoreId = false;
        for (MemberFact member : members) {
            if (!coreSet.add(member.coreId())) {
                duplicateCoreId = true;
            }
        }

        Map<UUID, Set<String>> controllerKeysByRingId = new LinkedHashMap<>();
        boolean ringIdentityInvalid = false;
        for (MemberFact member : members) {
            if (member.structureState() == MemberStructureState.FORMED_IDENTITY_INVALID) {
                ringIdentityInvalid = true;
            } else if (member.structureState() == MemberStructureState.FORMED) {
                RingFact ring = member.ringFact();
                controllerKeysByRingId.computeIfAbsent(ring.ringId(), ignored -> new HashSet<>())
                        .add(ring.controllerKey());
            }
        }
        boolean duplicateRingId = controllerKeysByRingId.values().stream()
                .anyMatch(keys -> keys.size() > 1);
        Set<UUID> ringIds = new HashSet<>(controllerKeysByRingId.keySet());

        // 活动记录（排除已归档与带归档目标的记录），并筛选与观测成员相交的记录。
        List<MaterialResonanceSavedData.NetworkSnapshot> touching = new ArrayList<>();
        for (MaterialResonanceSavedData.NetworkSnapshot network : data.networks()) {
            if (network.status() == MaterialResonanceSavedData.NetworkStatus.ARCHIVED
                    || network.archivedInto() != null) {
                continue;
            }
            for (UUID memberId : network.members()) {
                if (coreSet.contains(memberId)) {
                    touching.add(network);
                    break;
                }
            }
        }

        // R3：局部身份/环异常优先于其他规则；仅对精确唯一且本切片可信的记录写自有诊断。
        boolean localAnomaly = duplicateCoreId || ringIdentityInvalid || duplicateRingId;
        if (localAnomaly) {
            MaterialResonanceSavedData.NetworkStatus targetStatus;
            String targetDiagnostic;
            String baseDetail;
            if (duplicateCoreId) {
                targetStatus = MaterialResonanceSavedData.NetworkStatus.CONFLICT;
                targetDiagnostic = DIAG_DUPLICATE_CORE_ID;
                baseDetail = "DUPLICATE_CORE_ID";
            } else if (ringIdentityInvalid) {
                targetStatus = MaterialResonanceSavedData.NetworkStatus.AMBIGUOUS;
                targetDiagnostic = DIAG_RING_ID_INVALID;
                baseDetail = "RING_ID_INVALID";
            } else {
                targetStatus = MaterialResonanceSavedData.NetworkStatus.CONFLICT;
                targetDiagnostic = DIAG_DUPLICATE_RING_ID;
                baseDetail = "DUPLICATE_RING_ID";
            }

            if (touching.size() == 1) {
                MaterialResonanceSavedData.NetworkSnapshot network = touching.get(0);
                boolean exact = network.members().equals(coreSet);
                if (exact && isSliceOwnedState(network)) {
                    boolean changed = false;
                    if (network.status() != targetStatus
                            || !network.diagnostic().equals(targetDiagnostic)) {
                        data.setNetworkStatus(network.id(), targetStatus, targetDiagnostic);
                        changed = true;
                    }
                    return new ReconcileOutcome(changed,
                            new RuntimeAvailability(RuntimeAvailability.Kind.IDENTITY_CONFLICT,
                                    network.id(), null, baseDetail),
                            baseDetail, null);
                }
                if (exact) {
                    return new ReconcileOutcome(false,
                            new RuntimeAvailability(RuntimeAvailability.Kind.UNRESOLVED_DIAGNOSTIC,
                                    network.id(), null, unresolvedDetail(network)),
                            network.diagnostic(), null);
                }
                return new ReconcileOutcome(false,
                        new RuntimeAvailability(RuntimeAvailability.Kind.IDENTITY_CONFLICT,
                                network.id(), null, baseDetail + " [touching=1, exact=false]"),
                        baseDetail, null);
            }

            String detail = touching.isEmpty()
                    ? baseDetail + " [touching=0]"
                    : baseDetail + " [touching=" + touching.size() + "]";
            return new ReconcileOutcome(false,
                    new RuntimeAvailability(RuntimeAvailability.Kind.IDENTITY_CONFLICT,
                            null, null, detail),
                    baseDetail, null);
        }

        // R4/R5：无活动记录触碰当前观测成员。
        if (touching.isEmpty()) {
            if (ringIds.size() == 1) {
                UUID ringId = ringIds.iterator().next();
                MaterialResonanceSavedData.RingSnapshot existingRing = data.ring(ringId);
                // R5：目标环已绑定其他网络时，新拓扑不登记、不写。
                if (existingRing != null && existingRing.boundNetworkId() != null) {
                    return new ReconcileOutcome(false,
                            new RuntimeAvailability(RuntimeAvailability.Kind.RING_BOUND_ELSEWHERE,
                                    null, ringId, ""),
                            DIAG_RING_BOUND_ELSEWHERE, null);
                }
                // R4：新拓扑登记当前已加载快照；root 取 UUID.toString 字典序最小者。
                UUID networkId = UUID.randomUUID();
                UUID rootCoreId = coreSet.stream()
                        .min(Comparator.comparing(UUID::toString))
                        .orElseThrow();
                data.createNetwork(networkId, Set.copyOf(coreSet), rootCoreId);
                data.bindRing(networkId, ringId);
                return new ReconcileOutcome(true,
                        new RuntimeAvailability(RuntimeAvailability.Kind.AVAILABLE,
                                networkId, ringId, ""),
                        "", null);
            }
            if (ringIds.isEmpty()) {
                return new ReconcileOutcome(false,
                        new RuntimeAvailability(RuntimeAvailability.Kind.NO_RING, null, null, ""),
                        "", null);
            }
            return new ReconcileOutcome(false,
                    new RuntimeAvailability(RuntimeAvailability.Kind.MULTIPLE_RINGS, null, null, ""),
                    DIAG_MULTIPLE_RINGS, null);
        }

        // R6：多条活动记录触碰当前观测成员，零写、不合并。
        if (touching.size() > 1) {
            return new ReconcileOutcome(false,
                    new RuntimeAvailability(RuntimeAvailability.Kind.AMBIGUOUS_PERSISTENCE,
                            null, null, "touching=" + touching.size()),
                    "", null);
        }

        MaterialResonanceSavedData.NetworkSnapshot network = touching.get(0);

        // R7：唯一触碰记录不属于本切片可恢复诊断集合（含他域未解除冲突与 UNKNOWN），零写。
        if (!isSliceOwnedState(network)) {
            return new ReconcileOutcome(false,
                    new RuntimeAvailability(RuntimeAvailability.Kind.UNRESOLVED_DIAGNOSTIC,
                            network.id(), null, unresolvedDetail(network)),
                    network.diagnostic(), null);
        }

        boolean exact = network.members().equals(coreSet);
        boolean strictSuperset = !exact && coreSet.containsAll(network.members());
        boolean growth = strictSuperset && coreSet.contains(network.rootCoreId());
        if (!exact && !growth) {
            // R8：严格子集、部分重叠或其他非精确且不满足增长前置的关系，零写并清除确认。
            String relation;
            if (network.members().containsAll(coreSet)) {
                relation = "SUBSET";
            } else if (coreSet.containsAll(network.members())) {
                relation = "ROOT_MISSING";
            } else {
                relation = "OVERLAP";
            }
            return new ReconcileOutcome(false,
                    new RuntimeAvailability(RuntimeAvailability.Kind.MEMBER_SNAPSHOT_NOT_CONFIRMED,
                            network.id(), null, ""),
                    relation, null);
        }

        if (!exact) {
            // R9：唯一可信记录的最小成员增长收敛；保留原 root，清空确认且本次不计合格确认。
            if (network.boundRingId() != null && !bindingConsistent(data, network)) {
                return bindingInconsistentOutcome(network);
            }
            data.updateMembers(network.id(), Set.copyOf(coreSet), network.rootCoreId(), true);
            MaterialResonanceSavedData.NetworkSnapshot updated = Objects.requireNonNull(
                    data.network(network.id()), "updated network");
            ReconcileOutcome afterGrowth = evaluateExactTarget(data, observation, updated,
                    coreSet, ringIds, serverTick, null, true);
            return new ReconcileOutcome(true, afterGrowth.availability(),
                    afterGrowth.diagnosticCode(), afterGrowth.nextDrift());
        }

        // R10：精确匹配唯一可信记录，进入 §4.4 目标状态评估。
        return evaluateExactTarget(data, observation, network, coreSet, ringIds,
                serverTick, previousDrift, false);
    }

    /**
     * §4.4：对精确匹配的唯一可信记录评估绑定与恢复目标状态。
     *
     * @param suppressConfirmation 本次来自 R9 增长收敛时为 true：即使绑定环未观测也不得启动
     *                             或保留连续确认计数
     */
    private static ReconcileOutcome evaluateExactTarget(MaterialResonanceSavedData data,
            Observation observation, MaterialResonanceSavedData.NetworkSnapshot network,
            Set<UUID> coreSet, Set<UUID> ringIds, long serverTick,
            DriftConfirmation previousDrift, boolean suppressConfirmation) {
        UUID bound = network.boundRingId();

        // 防御性绑定一致性检查：可写数据经 load 校验本不应不一致；不一致时零写并清确认。
        if (bound != null && !bindingConsistent(data, network)) {
            return bindingInconsistentOutcome(network);
        }

        // B1：历史绑定环仍在场（无论是否另有额外有效环）——保留原环，仅按需恢复 VALID。
        if (bound != null && ringIds.contains(bound)) {
            boolean changed = false;
            if (network.status() != MaterialResonanceSavedData.NetworkStatus.VALID
                    || !network.diagnostic().isEmpty()) {
                data.updateMembers(network.id(), Set.copyOf(coreSet), network.rootCoreId(), true);
                changed = true;
            }
            return new ReconcileOutcome(changed,
                    new RuntimeAvailability(RuntimeAvailability.Kind.AVAILABLE,
                            network.id(), bound, ""),
                    "", null);
        }

        // B2/B3：绑定环未观测，进入连续确认状态机。
        if (bound != null) {
            boolean provesAbsence = observationProvesBoundAbsent(observation, ringIds, bound,
                    network.members());
            if (suppressConfirmation || !provesAbsence) {
                // 增长当次不计数；不合格的结构事实防御性清确认、零写。
                return pendingWithoutConfirmation(network);
            }

            Map<UUID, Long> currentSerials = new LinkedHashMap<>();
            for (MemberFact member : observation.members()) {
                currentSerials.put(member.coreId(), member.completedScanSerial());
            }

            DriftConfirmation drift = previousDrift;
            if (drift == null || !drift.networkId().equals(network.id())
                    || !drift.ringId().equals(bound)) {
                // 首次合格确认（或记录身份/绑定改变后重新开始），不写盘。
                DriftConfirmation fresh = new DriftConfirmation(network.id(), bound,
                        serverTick, currentSerials, 1);
                return new ReconcileOutcome(false, pendingAvailability(network), "", fresh);
            }

            if (serverTick - drift.firstQualifiedTick() < CONFIRMATION_INTERVAL_TICKS) {
                // 间隔不足 20 tick：保持首次确认原值，不增加、不重置、不覆盖。
                return new ReconcileOutcome(false, pendingAvailability(network), "", drift);
            }

            boolean allAdvanced = currentSerials.keySet().equals(drift.firstScanSerials().keySet());
            if (allAdvanced) {
                for (Map.Entry<UUID, Long> entry : currentSerials.entrySet()) {
                    Long firstSerial = drift.firstScanSerials().get(entry.getKey());
                    if (firstSerial == null || entry.getValue() <= firstSerial) {
                        allAdvanced = false;
                        break;
                    }
                }
            }
            if (!allAdvanced) {
                // 任一成员 completedScanSerial 未严格推进：保持首次确认原值，不写盘。
                return new ReconcileOutcome(false, pendingAvailability(network), "", drift);
            }

            // B3：第二次合格确认成立，解绑活动绑定并清确认；同 tick 按解绑后的分支继续。
            data.unbindRing(bound);
            MaterialResonanceSavedData.NetworkSnapshot unbound = Objects.requireNonNull(
                    data.network(network.id()), "unbound network");
            ReconcileOutcome afterUnbind = reconcileWithoutBound(data, unbound, coreSet, ringIds);
            return new ReconcileOutcome(true, afterUnbind.availability(),
                    afterUnbind.diagnosticCode(), null);
        }

        // B4/B5/B6：无绑定时的目标状态。
        return reconcileWithoutBound(data, network, coreSet, ringIds);
    }

    /** §4.4 B4/B5/B6：无绑定记录在当前观测环集合上的目标状态。 */
    private static ReconcileOutcome reconcileWithoutBound(MaterialResonanceSavedData data,
            MaterialResonanceSavedData.NetworkSnapshot network, Set<UUID> coreSet, Set<UUID> ringIds) {
        if (ringIds.size() == 1) {
            UUID ringId = ringIds.iterator().next();
            MaterialResonanceSavedData.RingSnapshot ringRecord = data.ring(ringId);
            // B4 ①：目标环已绑定其他网络——只标本记录 AMBIGUOUS，不改他网/环，不调用 bindRing。
            if (ringRecord != null && ringRecord.boundNetworkId() != null
                    && !ringRecord.boundNetworkId().equals(network.id())) {
                boolean changed = false;
                if (network.status() != MaterialResonanceSavedData.NetworkStatus.AMBIGUOUS
                        || !network.diagnostic().equals(DIAG_RING_BOUND_ELSEWHERE)) {
                    data.setNetworkStatus(network.id(),
                            MaterialResonanceSavedData.NetworkStatus.AMBIGUOUS,
                            DIAG_RING_BOUND_ELSEWHERE);
                    changed = true;
                }
                return new ReconcileOutcome(changed,
                        new RuntimeAvailability(RuntimeAvailability.Kind.RING_BOUND_ELSEWHERE,
                                network.id(), ringId, ""),
                        DIAG_RING_BOUND_ELSEWHERE, null);
            }

            // B4 ②：目标 (VALID,"") 并绑定当前单环；既有 bindRing 负责复用未绑定旧 RingRecord。
            if (network.status() != MaterialResonanceSavedData.NetworkStatus.VALID
                    || !network.diagnostic().isEmpty()) {
                data.updateMembers(network.id(), Set.copyOf(coreSet), network.rootCoreId(), true);
            }
            data.bindRing(network.id(), ringId);
            return new ReconcileOutcome(true,
                    new RuntimeAvailability(RuntimeAvailability.Kind.AVAILABLE,
                            network.id(), ringId, ""),
                    "", null);
        }

        if (ringIds.isEmpty()) {
            // B5：无绑定且零环；仅在当前非 (VALID,"") 时恢复 VALID。
            boolean changed = false;
            if (network.status() != MaterialResonanceSavedData.NetworkStatus.VALID
                    || !network.diagnostic().isEmpty()) {
                data.updateMembers(network.id(), Set.copyOf(coreSet), network.rootCoreId(), true);
                changed = true;
            }
            return new ReconcileOutcome(changed,
                    new RuntimeAvailability(RuntimeAvailability.Kind.NO_BOUND_RING,
                            network.id(), null, ""),
                    "", null);
        }

        // B6：无绑定且多环（无历史绑定）——不自动选环；仅在状态/诊断不同时写一次自有诊断。
        boolean changed = false;
        if (network.status() != MaterialResonanceSavedData.NetworkStatus.AMBIGUOUS
                || !network.diagnostic().equals(DIAG_MULTIPLE_RINGS)) {
            data.setNetworkStatus(network.id(),
                    MaterialResonanceSavedData.NetworkStatus.AMBIGUOUS, DIAG_MULTIPLE_RINGS);
            changed = true;
        }
        return new ReconcileOutcome(changed,
                new RuntimeAvailability(RuntimeAvailability.Kind.MULTIPLE_RINGS,
                        network.id(), null, ""),
                DIAG_MULTIPLE_RINGS, null);
    }

    /** 绑定关系一致：环记录存在、双向指向一致且 bindOrdinal > 0。 */
    private static boolean bindingConsistent(MaterialResonanceSavedData data,
            MaterialResonanceSavedData.NetworkSnapshot network) {
        UUID bound = network.boundRingId();
        if (bound == null) {
            return true;
        }
        MaterialResonanceSavedData.RingSnapshot ring = data.ring(bound);
        return ring != null && network.id().equals(ring.boundNetworkId())
                && ring.bindOrdinal() > 0L;
    }

    /**
     * §4.4.1 合格条件 5：逐成员结构事实证明旧绑定环已明确不成型。
     *
     * <p>每个成员必须是明确不成型（{@link MemberStructureState#EXPLICITLY_UNFORMED}），
     * 或结构成型且控制器位置读到有效、不同于绑定环的 RingId；且成员集合恰好覆盖记录成员。</p>
     */
    private static boolean observationProvesBoundAbsent(Observation observation, Set<UUID> ringIds,
            UUID bound, Set<UUID> expectedMembers) {
        if (ringIds.contains(bound)) {
            return false;
        }
        Set<UUID> covered = new HashSet<>();
        for (MemberFact member : observation.members()) {
            if (!covered.add(member.coreId())) {
                return false;
            }
            switch (member.structureState()) {
                case EXPLICITLY_UNFORMED -> {
                    // 明确不成型结构、控制器方块已非控制器，或球体明确不成型。
                }
                case FORMED -> {
                    RingFact ring = member.ringFact();
                    if (ring == null || ring.ringId().equals(bound)) {
                        return false;
                    }
                }
                case FORMED_IDENTITY_INVALID -> {
                    // 控制器方块仍是控制器但 BE/环身份无效：按不确定处理，不计合格确认。
                    return false;
                }
            }
        }
        return covered.equals(expectedMembers);
    }

    /** §4.1 可恢复诊断 allowlist：仅六种 (status, diagnostic) 组合可由本切片改写。 */
    private static boolean isSliceOwnedState(MaterialResonanceSavedData.NetworkSnapshot network) {
        String diagnostic = network.diagnostic();
        return switch (network.status()) {
            case VALID -> diagnostic.isEmpty();
            case CONFLICT -> DIAG_DUPLICATE_CORE_ID.equals(diagnostic)
                    || DIAG_DUPLICATE_RING_ID.equals(diagnostic);
            case AMBIGUOUS -> DIAG_RING_ID_INVALID.equals(diagnostic)
                    || DIAG_MULTIPLE_RINGS.equals(diagnostic)
                    || DIAG_RING_BOUND_ELSEWHERE.equals(diagnostic);
            case UNKNOWN, ARCHIVED -> false;
        };
    }

    private static String unresolvedDetail(MaterialResonanceSavedData.NetworkSnapshot network) {
        return "status=" + network.status().name() + ", diagnostic=" + network.diagnostic();
    }

    private static RuntimeAvailability pendingAvailability(
            MaterialResonanceSavedData.NetworkSnapshot network) {
        return new RuntimeAvailability(RuntimeAvailability.Kind.BOUND_RING_NOT_OBSERVED_PENDING,
                network.id(), network.boundRingId(), "");
    }

    private static ReconcileOutcome pendingWithoutConfirmation(
            MaterialResonanceSavedData.NetworkSnapshot network) {
        return new ReconcileOutcome(false, pendingAvailability(network), "", null);
    }

    private static ReconcileOutcome bindingInconsistentOutcome(
            MaterialResonanceSavedData.NetworkSnapshot network) {
        return new ReconcileOutcome(false,
                new RuntimeAvailability(RuntimeAvailability.Kind.BINDING_INCONSISTENT,
                        network.id(), network.boundRingId(), ""),
                "", null);
    }

    /** 成员环结构事实类别：只允许“明确不成型”“明确成型且身份有效”“成型但身份无效”。 */
    enum MemberStructureState {
        /** 环结构或固定控制器方块事实明确表明该成员当前不存在物质转换环。 */
        EXPLICITLY_UNFORMED,
        /** 环结构 FORMED 且控制器身份有效；必须携带有效 {@link RingFact}。 */
        FORMED,
        /** 环结构 FORMED 且控制器方块仍为控制器，但 BE 缺失或环身份无效。 */
        FORMED_IDENTITY_INVALID
    }

    /** 一次有效环观测：RingId 与固定控制器位置键（维度 id + 坐标）。 */
    record RingFact(UUID ringId, String controllerKey) {
        RingFact {
            Objects.requireNonNull(ringId, "ringId");
            if (controllerKey == null || controllerKey.isBlank()) {
                throw new IllegalArgumentException("controllerKey must not be blank");
            }
        }
    }

    /**
     * 单个已观测成员的结构与扫描事实。
     *
     * <p>{@code coreId} 必须非空（缺失/无效身份由 {@link Observation#missingIdentity()} 表示）；
     * {@code ringFact} 仅且必须在 {@link MemberStructureState#FORMED} 时非空。</p>
     */
    record MemberFact(UUID coreId, long completedScanSerial,
            MemberStructureState structureState, RingFact ringFact) {
        MemberFact {
            Objects.requireNonNull(coreId, "coreId");
            Objects.requireNonNull(structureState, "structureState");
            if (structureState == MemberStructureState.FORMED) {
                if (ringFact == null) {
                    throw new IllegalArgumentException("FORMED member requires ringFact");
                }
            } else if (ringFact != null) {
                throw new IllegalArgumentException("Only FORMED member may carry ringFact");
            }
        }
    }

    /**
     * 当前 tick 的观测结果；只能通过静态工厂构造。
     *
     * <p>不完整观测与 CoreId 缺失观测不携带可评估成员事实；完整观测至少包含一个成员。
     * “不确定”没有成员级表示：适配器遇到 CHECKING/LOCKED/CHUNKS_UNLOADED、区块未 loaded
     * 或 loaded but non-ticking、控制器位置区块不可读、读取异常等，必须构造
     * {@link #incomplete(String)} 而不是猜测成员结构状态。</p>
     */
    static final class Observation {
        private final boolean observationCertain;
        private final boolean missingCoreId;
        private final String incompleteDetail;
        private final List<MemberFact> members;

        private Observation(boolean observationCertain, boolean missingCoreId,
                String incompleteDetail, List<MemberFact> members) {
            this.observationCertain = observationCertain;
            this.missingCoreId = missingCoreId;
            this.incompleteDetail = incompleteDetail;
            this.members = members;
        }

        /** 观测不完整（R0）；{@code detail} 为 null 时归一化为空字符串。 */
        static Observation incomplete(String detail) {
            return new Observation(false, false, detail == null ? "" : detail, List.of());
        }

        /** 成员集合完整但至少一个成员 CoreId 缺失/无效（R1）。 */
        static Observation missingIdentity() {
            return new Observation(true, true, "", List.of());
        }

        /** 完整确定性观测：成员集合非空、每个成员事实非空且已明确结构状态。 */
        static Observation certain(List<MemberFact> members) {
            Objects.requireNonNull(members, "members");
            if (members.isEmpty()) {
                throw new IllegalArgumentException("A certain observation requires at least one member");
            }
            List<MemberFact> copy = new ArrayList<>(members.size());
            for (MemberFact member : members) {
                copy.add(Objects.requireNonNull(member, "member"));
            }
            return new Observation(true, false, "", List.copyOf(copy));
        }

        boolean observationCertain() {
            return observationCertain;
        }

        boolean missingCoreId() {
            return missingCoreId;
        }

        /** 非空字符串；仅 {@link #incomplete(String)} 时可能非空。 */
        String incompleteDetail() {
            return incompleteDetail;
        }

        /** 不可变列表；仅 {@link #certain(List)} 时非空。 */
        List<MemberFact> members() {
            return members;
        }
    }

    /**
     * 连续确认瞬态状态（不持久、无静态）。
     *
     * <p>{@code firstQualifiedTick} 与 {@code firstScanSerials} 固定于首次合格观测，
     * 不得被短间隔或扫描缓存未推进的重复合格观测覆盖；{@code count} 首次为 1，
     * 第二次合格确认成立时解绑并清空该状态。</p>
     */
    record DriftConfirmation(UUID networkId, UUID ringId, long firstQualifiedTick,
            Map<UUID, Long> firstScanSerials, int count) {
        DriftConfirmation {
            Objects.requireNonNull(networkId, "networkId");
            Objects.requireNonNull(ringId, "ringId");
            Objects.requireNonNull(firstScanSerials, "firstScanSerials");
            if (count < 1) {
                throw new IllegalArgumentException("count must be positive");
            }
            Map<UUID, Long> copy = new LinkedHashMap<>();
            for (Map.Entry<UUID, Long> entry : firstScanSerials.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null) {
                    throw new NullPointerException("firstScanSerials must not contain null");
                }
                copy.put(entry.getKey(), entry.getValue());
            }
            firstScanSerials = Map.copyOf(copy);
        }
    }

    /** 运行期可用性结果；仅 {@link Kind#AVAILABLE} 时 {@code networkId}/{@code ringId} 必须非空。 */
    record RuntimeAvailability(Kind kind, UUID networkId, UUID ringId, String detail) {
        enum Kind {
            AVAILABLE,
            INCOMPLETE_OBSERVATION,
            RAW_PRESERVED,
            IDENTITY_CONFLICT,
            MEMBER_SNAPSHOT_NOT_CONFIRMED,
            AMBIGUOUS_PERSISTENCE,
            UNRESOLVED_DIAGNOSTIC,
            BOUND_RING_NOT_OBSERVED_PENDING,
            RING_BOUND_ELSEWHERE,
            MULTIPLE_RINGS,
            NO_RING,
            NO_BOUND_RING,
            BINDING_INCONSISTENT
        }

        RuntimeAvailability {
            Objects.requireNonNull(kind, "kind");
            detail = detail == null ? "" : detail;
            if (kind == Kind.AVAILABLE && (networkId == null || ringId == null)) {
                throw new IllegalArgumentException("AVAILABLE requires networkId and ringId");
            }
        }
    }

    /**
     * 一次协调的完整结果。
     *
     * <p>{@code changed} 为 true 当且仅当本次真实调用了至少一个既有 SavedData mutator；
     * {@code nextDrift} 仅在 {@code BOUND_RING_NOT_OBSERVED_PENDING} 时可能非空，其余结果为 null。</p>
     */
    record ReconcileOutcome(boolean changed, RuntimeAvailability availability,
            String diagnosticCode, DriftConfirmation nextDrift) {
        ReconcileOutcome {
            Objects.requireNonNull(availability, "availability");
            diagnosticCode = diagnosticCode == null ? "" : diagnosticCode;
        }
    }
}
