package dev.voidcore.resonance.network;

import dev.voidcore.VoidCore;
import dev.voidcore.resonance.traits.MaterialResonance;
import dev.voidcore.resonance.traits.RingResonance;
import dev.voidcore.resonance.traits.TraitSlot;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** World-persistent ownership for resonance networks and ring configurations. */
public final class MaterialResonanceSavedData extends SavedData {
    public static final String DATA_NAME = "voidcore_material_resonance";
    private static final int SCHEMA_VERSION = 1;

    public enum NetworkStatus {
        VALID,
        UNKNOWN,
        AMBIGUOUS,
        CONFLICT,
        ARCHIVED
    }

    public record NetworkSnapshot(
            UUID id,
            Set<UUID> members,
            UUID rootCoreId,
            UUID boundRingId,
            long creationOrdinal,
            Map<String, Integer> research,
            NetworkStatus status,
            UUID archivedInto,
            String diagnostic) {
        public NetworkSnapshot {
            Objects.requireNonNull(id, "id");
            members = Set.copyOf(members);
            Objects.requireNonNull(rootCoreId, "rootCoreId");
            research = Map.copyOf(research);
            Objects.requireNonNull(status, "status");
            diagnostic = diagnostic == null ? "" : diagnostic;
        }
    }

    public record RingSnapshot(UUID id, RingResonance resonance, UUID boundNetworkId, long bindOrdinal) {
        public RingSnapshot {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(resonance, "resonance");
        }
    }

    private static final class NetworkRecord {
        private UUID id;
        private Set<UUID> members;
        private UUID rootCoreId;
        private UUID boundRingId;
        private long creationOrdinal;
        private Map<String, Integer> research;
        private NetworkStatus status;
        private UUID archivedInto;
        private String diagnostic;

        private NetworkRecord(NetworkSnapshot snapshot) {
            this.id = snapshot.id();
            this.members = snapshot.members();
            this.rootCoreId = snapshot.rootCoreId();
            this.boundRingId = snapshot.boundRingId();
            this.creationOrdinal = snapshot.creationOrdinal();
            this.research = snapshot.research();
            this.status = snapshot.status();
            this.archivedInto = snapshot.archivedInto();
            this.diagnostic = snapshot.diagnostic();
        }

        private NetworkSnapshot snapshot() {
            return new NetworkSnapshot(id, members, rootCoreId, boundRingId, creationOrdinal,
                    research, status, archivedInto, diagnostic);
        }
    }

    private static final class RingRecord {
        private final UUID id;
        private RingResonance resonance;
        private UUID boundNetworkId;
        private long bindOrdinal;

        private RingRecord(UUID id, RingResonance resonance, UUID boundNetworkId, long bindOrdinal) {
            this.id = id;
            this.resonance = resonance;
            this.boundNetworkId = boundNetworkId;
            this.bindOrdinal = bindOrdinal;
        }

        private RingSnapshot snapshot() {
            return new RingSnapshot(id, resonance, boundNetworkId, bindOrdinal);
        }
    }

    private final Map<UUID, NetworkRecord> networks = new HashMap<>();
    private final Map<UUID, RingRecord> rings = new HashMap<>();
    private long nextOrdinal = 1L;
    private boolean readOnlyRawData;
    private CompoundTag unsupportedData;

    public static MaterialResonanceSavedData create() {
        return new MaterialResonanceSavedData();
    }

    public static SavedData.Factory<MaterialResonanceSavedData> factory() {
        return new SavedData.Factory<>(MaterialResonanceSavedData::create, MaterialResonanceSavedData::load);
    }

    public static MaterialResonanceSavedData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(factory(), DATA_NAME);
    }

    static MaterialResonanceSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        Objects.requireNonNull(tag, "tag");
        MaterialResonanceSavedData data = create();
        if (!tag.contains("schema_version", Tag.TAG_INT)
                || tag.getInt("schema_version") != SCHEMA_VERSION) {
            return preserveRawData(data, tag, "unsupported schema version");
        }
        try {
            data.nextOrdinal = requiredLong(tag, "next_ordinal");
            if (data.nextOrdinal <= 0L) {
                throw new IllegalArgumentException("Invalid next ordinal");
            }

            ListTag ringList = requiredList(tag, "rings", Tag.TAG_COMPOUND);
            Map<UUID, RingRecord> loadedRings = new HashMap<>();
            Set<Long> bindingOrdinals = new HashSet<>();
            for (int index = 0; index < ringList.size(); index++) {
                RingRecord ring = readRing(ringList.getCompound(index));
                if (loadedRings.put(ring.id, ring) != null) {
                    throw new IllegalArgumentException("Duplicate ring id");
                }
                if (ring.bindOrdinal > 0L && !bindingOrdinals.add(ring.bindOrdinal)) {
                    throw new IllegalArgumentException("Duplicate ring binding ordinal");
                }
            }
            ListTag networkList = requiredList(tag, "networks", Tag.TAG_COMPOUND);
            Map<UUID, NetworkRecord> loadedNetworks = new HashMap<>();
            Set<Long> creationOrdinals = new HashSet<>();
            for (int index = 0; index < networkList.size(); index++) {
                CompoundTag networkTag = networkList.getCompound(index);
                UUID id = requireUuid(networkTag, "id");
                NetworkRecord network = readNetwork(networkTag, id);
                if (loadedNetworks.put(id, network) != null) {
                    throw new IllegalArgumentException("Duplicate network id");
                }
                if (!creationOrdinals.add(network.creationOrdinal)) {
                    throw new IllegalArgumentException("Duplicate network creation ordinal");
                }
            }

            data.rings.putAll(loadedRings);
            data.networks.putAll(loadedNetworks);
            data.validateRelationships();
            data.nextOrdinal = Math.max(data.nextOrdinal, data.rings.values().stream()
                    .mapToLong(ring -> ring.bindOrdinal).max().orElse(0L) + 1L);
            data.nextOrdinal = Math.max(data.nextOrdinal, data.networks.values().stream()
                    .mapToLong(network -> network.creationOrdinal).max().orElse(0L) + 1L);
        } catch (RuntimeException exception) {
            return preserveRawData(data, tag, "malformed persisted data");
        }
        return data;
    }

    private static MaterialResonanceSavedData preserveRawData(MaterialResonanceSavedData data,
            CompoundTag tag, String reason) {
        data.readOnlyRawData = true;
        data.unsupportedData = tag.copy();
        VoidCore.LOGGER.warn("[voidcore] Preserving malformed material resonance data: {}", reason);
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        if (readOnlyRawData) {
            return unsupportedData == null ? tag : unsupportedData.copy();
        }
        tag.putInt("schema_version", SCHEMA_VERSION);
        tag.putLong("next_ordinal", nextOrdinal);
        ListTag ringList = new ListTag();
        rings.values().forEach(ring -> ringList.add(writeRing(ring)));
        tag.put("rings", ringList);
        ListTag networkList = new ListTag();
        networks.values().forEach(network -> networkList.add(writeNetwork(network)));
        tag.put("networks", networkList);
        return tag;
    }

    public RingSnapshot ring(UUID ringId) {
        RingRecord record = rings.get(ringId);
        return record == null ? null : record.snapshot();
    }

    public NetworkSnapshot network(UUID networkId) {
        NetworkRecord record = networks.get(networkId);
        return record == null ? null : record.snapshot();
    }

    public List<NetworkSnapshot> networks() {
        return networks.values().stream().map(NetworkRecord::snapshot).toList();
    }

    public List<RingSnapshot> rings() {
        return rings.values().stream().map(RingRecord::snapshot).toList();
    }

    /** 持久数据当前是否可写；未知 schema、损坏或关系校验失败时保留 raw 数据并返回 false。 */
    public boolean isWritable() {
        return !this.readOnlyRawData;
    }

    public RingSnapshot setRingResonance(UUID ringId, RingResonance resonance) {
        requireWritable();
        Objects.requireNonNull(ringId, "ringId");
        Objects.requireNonNull(resonance, "resonance");
        RingRecord ring = rings.computeIfAbsent(ringId,
                id -> new RingRecord(id, RingResonance.empty(), null, 0L));
        ring.resonance = resonance;
        setDirty();
        return ring.snapshot();
    }

    public NetworkSnapshot createNetwork(UUID networkId, Set<UUID> members, UUID rootCoreId) {
        requireWritable();
        Objects.requireNonNull(networkId, "networkId");
        validateMembers(members, rootCoreId);
        if (networks.containsKey(networkId)) {
            throw new IllegalArgumentException("Network already exists");
        }
        NetworkRecord network = new NetworkRecord(new NetworkSnapshot(networkId, members, rootCoreId,
                null, nextOrdinal++, Map.of(), NetworkStatus.VALID, null, ""));
        networks.put(networkId, network);
        setDirty();
        return network.snapshot();
    }

    public NetworkSnapshot updateMembers(UUID networkId, Set<UUID> members, UUID rootCoreId,
            boolean observationCertain) {
        requireWritable();
        NetworkRecord network = requireNetwork(networkId);
        if (MaterialResonanceTopology.isArchived(network.status.name(), network.archivedInto != null)) {
            throw new IllegalStateException("Archived networks cannot be changed");
        }
        if (!observationCertain || !validMembers(members, rootCoreId)
                || !network.rootCoreId.equals(rootCoreId)) {
            network.status = NetworkStatus.AMBIGUOUS;
            network.diagnostic = "Member topology or the persistent root core could not be confirmed";
        } else {
            network.members = Set.copyOf(members);
            network.status = NetworkStatus.VALID;
            network.diagnostic = "";
        }
        setDirty();
        return network.snapshot();
    }

    public NetworkSnapshot setNetworkStatus(UUID networkId, NetworkStatus status, String diagnostic) {
        requireWritable();
        NetworkRecord network = requireNetwork(networkId);
        Objects.requireNonNull(status, "status");
        boolean archived = MaterialResonanceTopology.isArchived(network.status.name(), network.archivedInto != null);
        if (archived) {
            throw new IllegalStateException("Archived networks cannot be changed");
        }
        if (status == NetworkStatus.ARCHIVED) {
            throw new IllegalArgumentException("Use mergeNetworks to archive a network");
        }
        if (!MaterialResonanceTopology.canSetStatus(network.status.name(), status.name(), archived)) {
            throw new IllegalArgumentException("Only a confirmed topology update can restore a valid network");
        }
        network.status = status;
        network.diagnostic = diagnostic == null ? "" : diagnostic;
        setDirty();
        return network.snapshot();
    }

    public NetworkSnapshot bindRing(UUID networkId, UUID ringId) {
        requireWritable();
        NetworkRecord network = requireNetwork(networkId);
        if (network.status != NetworkStatus.VALID) {
            throw new IllegalStateException("Only valid networks can bind a ring");
        }
        if (network.boundRingId != null && !network.boundRingId.equals(ringId)) {
            throw new IllegalStateException("Network already has a bound ring");
        }
        RingRecord ring = rings.computeIfAbsent(Objects.requireNonNull(ringId, "ringId"),
                id -> new RingRecord(id, RingResonance.empty(), null, 0L));
        if (ring.boundNetworkId != null && !ring.boundNetworkId.equals(networkId)) {
            NetworkRecord previous = networks.get(ring.boundNetworkId);
            if (previous != null && ringId.equals(previous.boundRingId)) {
                markAmbiguous(previous, "A second network claims this ring");
                markAmbiguous(network, "A second network claims this ring");
                setDirty();
                return network.snapshot();
            }
            ring.boundNetworkId = null;
        }
        if (ring.bindOrdinal == 0L) {
            ring.bindOrdinal = nextOrdinal++;
        }
        ring.boundNetworkId = networkId;
        network.boundRingId = ringId;
        setDirty();
        return network.snapshot();
    }

    public void unbindRing(UUID ringId) {
        requireWritable();
        RingRecord ring = rings.get(ringId);
        if (ring == null || ring.boundNetworkId == null) {
            return;
        }
        NetworkRecord network = networks.get(ring.boundNetworkId);
        if (network != null && ringId.equals(network.boundRingId)) {
            network.boundRingId = null;
        }
        ring.boundNetworkId = null;
        setDirty();
    }

    public NetworkSnapshot setResearchLevel(UUID networkId, String nodeId, int level) {
        requireWritable();
        NetworkRecord network = requireNetwork(networkId);
        if (network.status != NetworkStatus.VALID) {
            throw new IllegalStateException("Research can only change on a valid network");
        }
        if (nodeId == null || nodeId.isBlank() || level < 0) {
            throw new IllegalArgumentException("Research node and level must be valid");
        }
        Map<String, Integer> research = new HashMap<>(network.research);
        if (level == 0) {
            research.remove(nodeId);
        } else {
            research.put(nodeId, level);
        }
        network.research = Map.copyOf(research);
        setDirty();
        return network.snapshot();
    }

    /** Merges records after an authoritative topology observation. Ambiguous evidence changes no ownership. */
    public NetworkSnapshot mergeNetworks(Set<UUID> networkIds, Set<UUID> members, UUID rootCoreId,
            boolean observationCertain) {
        requireWritable();
        if (networkIds == null || networkIds.size() < 2) {
            throw new IllegalArgumentException("A merge requires at least two networks");
        }
        List<NetworkRecord> candidates = networkIds.stream().map(this::requireNetwork).toList();
        if (candidates.stream().anyMatch(record -> record.status == NetworkStatus.ARCHIVED
                || record.archivedInto != null)) {
            NetworkRecord winner = mergeReplayWinner(candidates, members, rootCoreId, observationCertain);
            if (winner != null) {
                return winner.snapshot();
            }
            throw new IllegalStateException("Archived merge aliases cannot be changed");
        }
        if (!observationCertain || !validMembers(members, rootCoreId)
                || candidates.stream().anyMatch(record -> record.status != NetworkStatus.VALID)) {
            candidates.stream().filter(record -> record.status != NetworkStatus.ARCHIVED)
                    .forEach(record -> markAmbiguous(record, "Merge topology is ambiguous"));
            setDirty();
            return candidates.stream().min((left, right) -> left.id.compareTo(right.id))
                    .orElseThrow().snapshot();
        }
        List<Set<UUID>> candidateMembers = candidates.stream().map(record -> record.members).toList();
        if (!MaterialResonanceTopology.hasDisjointExactUnion(candidateMembers, members)) {
            candidates.forEach(record -> markAmbiguous(record, "Merge member snapshots overlap or disagree"));
            setDirty();
            return candidates.stream().min((left, right) -> left.id.compareTo(right.id))
                    .orElseThrow().snapshot();
        }
        List<RingRecord> boundRings = new ArrayList<>();
        boolean missingBoundRing = false;
        for (NetworkRecord candidate : candidates) {
            if (candidate.boundRingId == null) {
                continue;
            }
            RingRecord ring = rings.get(candidate.boundRingId);
            if (ring == null || !candidate.id.equals(ring.boundNetworkId)) {
                missingBoundRing = true;
                break;
            }
            boundRings.add(ring);
        }
        if (missingBoundRing) {
            candidates.forEach(record -> markAmbiguous(record, "Network and ring binding records disagree"));
            setDirty();
            return candidates.stream().min((left, right) -> left.id.compareTo(right.id))
                    .orElseThrow().snapshot();
        }
        boundRings.sort((left, right) -> Long.compare(left.bindOrdinal, right.bindOrdinal));
        boolean ordinalConflict = !MaterialResonanceTopology.hasUniquePositiveOrdinals(
                boundRings.stream().map(ring -> ring.bindOrdinal).toList());
        if (ordinalConflict) {
            candidates.forEach(record -> markAmbiguous(record, "Ring binding order is missing or conflicting"));
            setDirty();
            return candidates.stream().min((left, right) -> left.id.compareTo(right.id))
                    .orElseThrow().snapshot();
        }
        boolean networkOrdinalConflict = boundRings.isEmpty()
                && !MaterialResonanceTopology.hasUniquePositiveOrdinals(
                        candidates.stream().map(record -> record.creationOrdinal).toList());
        if (networkOrdinalConflict) {
            candidates.forEach(record -> markAmbiguous(record, "Network creation order is missing or conflicting"));
            setDirty();
            return candidates.stream().min((left, right) -> left.id.compareTo(right.id))
                    .orElseThrow().snapshot();
        }
        NetworkRecord winner = boundRings.isEmpty()
                ? candidates.stream().min((left, right) -> Long.compare(left.creationOrdinal, right.creationOrdinal)).orElseThrow()
                : candidates.stream().filter(record -> boundRings.get(0).id.equals(record.boundRingId)).findFirst().orElseThrow();
        if (!members.contains(winner.rootCoreId) || !winner.rootCoreId.equals(rootCoreId)) {
            candidates.forEach(record -> markAmbiguous(record, "Winning network root is absent after merge"));
            setDirty();
            return winner.snapshot();
        }
        winner.members = Set.copyOf(members);
        winner.status = NetworkStatus.VALID;
        winner.diagnostic = "";
        for (NetworkRecord candidate : candidates) {
            if (candidate == winner) {
                continue;
            }
            repointArchivedAliases(candidate, winner);
            if (candidate.boundRingId != null) {
                RingRecord losingRing = rings.get(candidate.boundRingId);
                if (losingRing != null) {
                    losingRing.boundNetworkId = null;
                }
            }
            candidate.boundRingId = null;
            candidate.status = NetworkStatus.ARCHIVED;
            candidate.archivedInto = winner.id;
            candidate.diagnostic = "Merged into network " + winner.id;
        }
        setDirty();
        return winner.snapshot();
    }

    private static NetworkRecord mergeReplayWinner(List<NetworkRecord> candidates, Set<UUID> members,
            UUID rootCoreId, boolean observationCertain) {
        if (!observationCertain || !validMembers(members, rootCoreId)) {
            return null;
        }
        List<NetworkRecord> winners = candidates.stream()
                .filter(record -> record.status == NetworkStatus.VALID && record.archivedInto == null).toList();
        if (winners.size() != 1) {
            return null;
        }
        NetworkRecord winner = winners.get(0);
        if (!winner.members.equals(members) || !winner.rootCoreId.equals(rootCoreId)
                || candidates.stream().anyMatch(record -> record != winner
                        && (record.status != NetworkStatus.ARCHIVED
                                || !winner.id.equals(record.archivedInto)
                                || record.boundRingId != null
                                || !validMembers(record.members, record.rootCoreId)
                                || record.members.stream().anyMatch(member -> !winner.members.contains(member))))) {
            return null;
        }
        return winner;
    }

    private void repointArchivedAliases(NetworkRecord previousTarget, NetworkRecord winner) {
        for (NetworkRecord alias : networks.values()) {
            if (alias.status == NetworkStatus.ARCHIVED && previousTarget.id.equals(alias.archivedInto)) {
                alias.archivedInto = winner.id;
                alias.diagnostic = "Merged into network " + winner.id;
            }
        }
    }

    /** Keeps the component containing the old root or bound ring. Other components start with empty research. */
    public List<NetworkSnapshot> splitNetwork(UUID networkId, List<Set<UUID>> componentMembers,
            List<UUID> componentRoots, int boundRingComponent, boolean observationCertain) {
        requireWritable();
        NetworkRecord original = requireNetwork(networkId);
        if (original.status != NetworkStatus.VALID) {
            throw new IllegalStateException("Only valid networks can be split");
        }
        int rootComponent = -1;
        boolean validInput = observationCertain && componentMembers != null && componentRoots != null
                && componentMembers.size() > 1 && componentMembers.size() == componentRoots.size()
                && boundRingComponent >= -1 && boundRingComponent < componentMembers.size()
                && MaterialResonanceTopology.hasDisjointValidPartition(componentMembers, componentRoots)
                && ((original.boundRingId != null && boundRingComponent >= 0)
                        || (original.boundRingId == null && boundRingComponent == -1));
        if (validInput) {
            for (int index = 0; index < componentMembers.size(); index++) {
                Set<UUID> members = componentMembers.get(index);
                if (members.contains(original.rootCoreId)) {
                    rootComponent = index;
                }
            }
        }
        if (!validInput) {
            markAmbiguous(original, "Split components could not be assigned without guessing");
            setDirty();
            return List.of(original.snapshot());
        }
        int retainedComponent = boundRingComponent >= 0 ? boundRingComponent : rootComponent;
        if (retainedComponent < 0) {
            markAmbiguous(original, "Original root core is absent from split components");
            setDirty();
            return List.of(original.snapshot());
        }
        if (original.members.equals(componentMembers.get(retainedComponent))
                && original.rootCoreId.equals(componentRoots.get(retainedComponent))) {
            List<NetworkSnapshot> replay = new ArrayList<>();
            boolean matches = true;
            for (int index = 0; index < componentMembers.size(); index++) {
                if (index == retainedComponent) {
                    replay.add(original.snapshot());
                    continue;
                }
                UUID replayId = splitComponentId(networkId, componentMembers.get(index));
                NetworkRecord component = networks.get(replayId);
                if (component == null || component.status != NetworkStatus.VALID
                        || component.archivedInto != null || component.boundRingId != null
                        || !component.research.isEmpty()
                        || !component.members.equals(componentMembers.get(index))
                        || !component.rootCoreId.equals(componentRoots.get(index))) {
                    matches = false;
                    break;
                }
                replay.add(component.snapshot());
            }
            if (matches) {
                return List.copyOf(replay);
            }
        }

        if (!MaterialResonanceTopology.hasExactCoverage(componentMembers, original.members)) {
            markAmbiguous(original, "Split components do not cover the current network members");
            setDirty();
            return List.of(original.snapshot());
        }

        List<UUID> componentIds = new ArrayList<>(componentMembers.size());
        Set<UUID> newIds = new HashSet<>();
        for (int index = 0; index < componentMembers.size(); index++) {
            if (index == retainedComponent) {
                componentIds.add(networkId);
            } else {
                UUID componentId = splitComponentId(networkId, componentMembers.get(index));
                if (!newIds.add(componentId) || networks.containsKey(componentId)) {
                    markAmbiguous(original, "Split component identity collides with an existing network");
                    setDirty();
                    return List.of(original.snapshot());
                }
                componentIds.add(componentId);
            }
        }

        List<NetworkRecord> newComponents = new ArrayList<>();
        long ordinal = nextOrdinal;
        for (int index = 0; index < componentMembers.size(); index++) {
            if (index != retainedComponent) {
                newComponents.add(new NetworkRecord(new NetworkSnapshot(componentIds.get(index),
                        componentMembers.get(index), componentRoots.get(index), null, ordinal++, Map.of(),
                        NetworkStatus.VALID, null, "")));
            }
        }
        original.members = Set.copyOf(componentMembers.get(retainedComponent));
        original.rootCoreId = componentRoots.get(retainedComponent);
        for (NetworkRecord component : newComponents) {
            networks.put(component.id, component);
        }
        nextOrdinal = ordinal;
        List<NetworkSnapshot> result = new ArrayList<>();
        for (int index = 0; index < componentMembers.size(); index++) {
            result.add(index == retainedComponent ? original.snapshot()
                    : networks.get(componentIds.get(index)).snapshot());
        }
        setDirty();
        return List.copyOf(result);
    }

    private void validateRelationships() {
        for (NetworkRecord network : networks.values()) {
            if (network.status == NetworkStatus.ARCHIVED) {
                NetworkRecord target = networks.get(network.archivedInto);
                if (target == null || !MaterialResonanceTopology.hasDirectArchiveTarget(
                        network.status.name(), network.id, network.archivedInto, network.boundRingId,
                        target.status.name(), target.archivedInto)) {
                    throw new IllegalArgumentException("Invalid archived network relationship");
                }
                continue;
            }
            if (network.archivedInto != null) {
                throw new IllegalArgumentException("Invalid archived network relationship");
            }
            if (network.boundRingId != null) {
                RingRecord ring = rings.get(network.boundRingId);
                if (ring == null || !network.id.equals(ring.boundNetworkId) || ring.bindOrdinal <= 0L) {
                    throw new IllegalArgumentException("Network and ring binding records disagree");
                }
            }
        }
        for (RingRecord ring : rings.values()) {
            if (ring.boundNetworkId == null) {
                continue;
            }
            NetworkRecord network = networks.get(ring.boundNetworkId);
            if (network == null || network.status == NetworkStatus.ARCHIVED
                    || network.archivedInto != null || !ring.id.equals(network.boundRingId)
                    || ring.bindOrdinal <= 0L) {
                throw new IllegalArgumentException("Network and ring binding records disagree");
            }
        }
    }

    private static void markAmbiguous(NetworkRecord network, String diagnostic) {
        network.status = NetworkStatus.AMBIGUOUS;
        network.diagnostic = diagnostic;
    }

    private NetworkRecord requireNetwork(UUID networkId) {
        NetworkRecord network = networks.get(Objects.requireNonNull(networkId, "networkId"));
        if (network == null) {
            throw new IllegalArgumentException("Unknown network " + networkId);
        }
        return network;
    }

    private void requireWritable() {
        if (readOnlyRawData) {
            throw new IllegalStateException("Material resonance data is malformed or uses an unsupported schema version");
        }
    }

    private static void validateMembers(Set<UUID> members, UUID rootCoreId) {
        if (!validMembers(members, rootCoreId)) {
            throw new IllegalArgumentException("A network requires members containing its root core");
        }
    }

    private static boolean validMembers(Set<UUID> members, UUID rootCoreId) {
        return MaterialResonanceTopology.validMembers(members, rootCoreId);
    }

    private static UUID splitComponentId(UUID originalNetworkId, Set<UUID> members) {
        String componentKey = members.stream().map(UUID::toString).sorted()
                .collect(java.util.stream.Collectors.joining(","));
        return UUID.nameUUIDFromBytes((originalNetworkId + ":" + componentKey)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static CompoundTag writeRing(RingRecord ring) {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("id", ring.id);
        if (ring.boundNetworkId != null) {
            tag.putUUID("bound_network", ring.boundNetworkId);
        }
        tag.putLong("bind_ordinal", ring.bindOrdinal);
        CompoundTag materials = new CompoundTag();
        ring.resonance.materials().forEach((id, resonance) -> materials.put(id, writeMaterial(resonance)));
        tag.put("materials", materials);
        return tag;
    }

    private static RingRecord readRing(CompoundTag tag) {
        UUID id = requireUuid(tag, "id");
        UUID boundNetwork = readUuid(tag, "bound_network");
        long bindOrdinal = requiredLong(tag, "bind_ordinal");
        if (bindOrdinal < 0L || (boundNetwork != null && bindOrdinal == 0L)) {
            throw new IllegalArgumentException("Invalid binding ordinal");
        }
        CompoundTag materials = requiredCompound(tag, "materials");
        Map<String, MaterialResonance> configurations = new HashMap<>();
        for (String materialId : materials.getAllKeys()) {
            configurations.put(materialId, readMaterial(requiredCompound(materials, materialId)));
        }
        return new RingRecord(id, new RingResonance(configurations), boundNetwork, bindOrdinal);
    }

    private static CompoundTag writeMaterial(MaterialResonance resonance) {
        CompoundTag tag = new CompoundTag();
        ListTag slots = new ListTag();
        for (TraitSlot slot : resonance.slots()) {
            CompoundTag slotTag = new CompoundTag();
            if (slot.traitId() != null) {
                slotTag.putString("trait", slot.traitId());
            }
            slotTag.putDouble("value", slot.value());
            slotTag.putString("lock", slot.lock().name());
            slots.add(slotTag);
        }
        tag.put("slots", slots);
        return tag;
    }

    private static MaterialResonance readMaterial(CompoundTag tag) {
        ListTag slots = requiredList(tag, "slots", Tag.TAG_COMPOUND);
        List<TraitSlot> values = new ArrayList<>();
        for (int index = 0; index < slots.size(); index++) {
            CompoundTag slot = slots.getCompound(index);
            String trait = slot.contains("trait", Tag.TAG_STRING) ? slot.getString("trait") : null;
            if (slot.contains("trait") && trait == null) {
                throw new IllegalArgumentException("Invalid trait id");
            }
            double value = requiredDouble(slot, "value");
            TraitSlot.Lock lock = TraitSlot.Lock.valueOf(requiredString(slot, "lock"));
            values.add(new TraitSlot(trait, value, lock));
        }
        return new MaterialResonance(values);
    }

    private static CompoundTag writeNetwork(NetworkRecord network) {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("id", network.id);
        ListTag members = new ListTag();
        network.members.stream().map(UUID::toString).sorted().forEach(value -> members.add(net.minecraft.nbt.StringTag.valueOf(value)));
        tag.put("members", members);
        tag.putUUID("root_core", network.rootCoreId);
        if (network.boundRingId != null) {
            tag.putUUID("bound_ring", network.boundRingId);
        }
        tag.putLong("creation_ordinal", network.creationOrdinal);
        CompoundTag research = new CompoundTag();
        network.research.forEach(research::putInt);
        tag.put("research", research);
        tag.putString("status", network.status.name());
        if (network.archivedInto != null) {
            tag.putUUID("archived_into", network.archivedInto);
        }
        tag.putString("diagnostic", network.diagnostic);
        return tag;
    }

    private static NetworkRecord readNetwork(CompoundTag tag, UUID id) {
        UUID root = requireUuid(tag, "root_core");
        Set<UUID> members = new HashSet<>();
        ListTag memberList = requiredList(tag, "members", Tag.TAG_STRING);
        for (int index = 0; index < memberList.size(); index++) {
            UUID member = parseUuid(memberList.getString(index));
            if (member == null || !members.add(member)) {
                throw new IllegalArgumentException("Invalid or duplicate member id");
            }
        }
        validateMembers(members, root);
        long creationOrdinal = requiredLong(tag, "creation_ordinal");
        if (creationOrdinal <= 0L) {
            throw new IllegalArgumentException("Invalid creation ordinal");
        }
        UUID boundRing = readUuid(tag, "bound_ring");
        Map<String, Integer> research = new HashMap<>();
        CompoundTag researchTag = requiredCompound(tag, "research");
        for (String nodeId : researchTag.getAllKeys()) {
            if (!researchTag.contains(nodeId, Tag.TAG_INT)) {
                throw new IllegalArgumentException("Invalid research entry type");
            }
            int level = researchTag.getInt(nodeId);
            if (nodeId.isBlank() || level <= 0) {
                throw new IllegalArgumentException("Invalid research entry");
            }
            research.put(nodeId, level);
        }
        NetworkStatus status = NetworkStatus.valueOf(requiredString(tag, "status"));
        UUID archivedInto = readUuid(tag, "archived_into");
        if ((status == NetworkStatus.ARCHIVED) != (archivedInto != null)) {
            throw new IllegalArgumentException("Invalid archive relationship");
        }
        return new NetworkRecord(new NetworkSnapshot(id, members, root, boundRing, creationOrdinal,
                research, status, archivedInto, requiredString(tag, "diagnostic")));
    }

    private static UUID readUuid(CompoundTag tag, String key) {
        if (tag.hasUUID(key)) {
            return tag.getUUID(key);
        }
        if (!tag.contains(key)) {
            return null;
        }
        if (!tag.contains(key, Tag.TAG_STRING)) {
            throw new IllegalArgumentException("Invalid UUID field " + key);
        }
        UUID parsed = parseUuid(tag.getString(key));
        if (parsed == null) {
            throw new IllegalArgumentException("Invalid UUID field " + key);
        }
        return parsed;
    }

    private static UUID requireUuid(CompoundTag tag, String key) {
        UUID value = readUuid(tag, key);
        if (value == null) {
            throw new IllegalArgumentException("Missing UUID field " + key);
        }
        return value;
    }

    private static CompoundTag requiredCompound(CompoundTag tag, String key) {
        Tag value = tag.get(key);
        if (!(value instanceof CompoundTag compound)) {
            throw new IllegalArgumentException("Missing or invalid compound field " + key);
        }
        return compound;
    }

    private static ListTag requiredList(CompoundTag tag, String key, byte elementType) {
        Tag value = tag.get(key);
        if (!(value instanceof ListTag list)) {
            throw new IllegalArgumentException("Missing or invalid list field " + key);
        }
        for (Tag element : list) {
            if (element.getId() != elementType) {
                throw new IllegalArgumentException("Invalid list element type for " + key);
            }
        }
        return list;
    }

    private static long requiredLong(CompoundTag tag, String key) {
        if (!tag.contains(key, Tag.TAG_LONG)) {
            throw new IllegalArgumentException("Missing or invalid long field " + key);
        }
        return tag.getLong(key);
    }

    private static double requiredDouble(CompoundTag tag, String key) {
        if (!tag.contains(key, Tag.TAG_DOUBLE)) {
            throw new IllegalArgumentException("Missing or invalid double field " + key);
        }
        return tag.getDouble(key);
    }

    private static String requiredString(CompoundTag tag, String key) {
        if (!tag.contains(key, Tag.TAG_STRING)) {
            throw new IllegalArgumentException("Missing or invalid string field " + key);
        }
        return tag.getString(key);
    }

    private static UUID parseUuid(String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }
}
