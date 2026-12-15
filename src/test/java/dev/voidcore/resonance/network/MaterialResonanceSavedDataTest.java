package dev.voidcore.resonance.network;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MaterialResonanceSavedDataTest {
    @Test
    void statusAndMemberRulesArePureAndFailClosed() {
        assertTrue(MaterialResonanceTopology.isArchived("ARCHIVED", false));
        assertTrue(MaterialResonanceTopology.isArchived("VALID", true));
        assertFalse(MaterialResonanceTopology.canSetStatus("UNKNOWN", "VALID", false));
        assertFalse(MaterialResonanceTopology.canSetStatus("AMBIGUOUS", "VALID", false));
        assertFalse(MaterialResonanceTopology.canSetStatus("CONFLICT", "VALID", false));
        assertFalse(MaterialResonanceTopology.canSetStatus("VALID", "VALID", true));
        assertTrue(MaterialResonanceTopology.canSetStatus("VALID", "VALID", false));

        UUID root = UUID.randomUUID();
        assertTrue(MaterialResonanceTopology.validMembers(Set.of(root), root));
        Set<UUID> membersWithNull = new HashSet<>();
        membersWithNull.add(root);
        membersWithNull.add(null);
        assertFalse(MaterialResonanceTopology.validMembers(membersWithNull, root));
        assertFalse(MaterialResonanceTopology.validMembers(Set.of(root), UUID.randomUUID()));
    }

    @Test
    void archivedAliasesRequireAnUnboundDirectTarget() {
        UUID alias = UUID.randomUUID();
        UUID target = UUID.randomUUID();
        UUID ring = UUID.randomUUID();

        assertTrue(MaterialResonanceTopology.hasDirectArchiveTarget(
                "ARCHIVED", alias, target, null, "VALID", null));
        assertFalse(MaterialResonanceTopology.hasDirectArchiveTarget(
                "ARCHIVED", alias, target, ring, "VALID", null));
        assertFalse(MaterialResonanceTopology.hasDirectArchiveTarget(
                "ARCHIVED", alias, target, null, "ARCHIVED", null));
        assertFalse(MaterialResonanceTopology.hasDirectArchiveTarget(
                "ARCHIVED", alias, target, null, "VALID", UUID.randomUUID()));
        assertFalse(MaterialResonanceTopology.hasDirectArchiveTarget(
                "ARCHIVED", alias, alias, null, "VALID", null));
        assertFalse(MaterialResonanceTopology.hasDirectArchiveTarget(
                "VALID", alias, target, null, "VALID", null));
    }

    @Test
    void mergeMembershipAndOrdinalRulesRejectConflicts() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID extra = UUID.randomUUID();
        assertTrue(MaterialResonanceTopology.hasDisjointExactUnion(
                List.of(Set.of(first), Set.of(second)), Set.of(first, second)));
        assertFalse(MaterialResonanceTopology.hasDisjointExactUnion(
                List.of(Set.of(first), Set.of(second)), Set.of(first, second, extra)));
        assertFalse(MaterialResonanceTopology.hasDisjointExactUnion(
                List.of(Set.of(first), Set.of(first, second)), Set.of(first, second)));
        assertTrue(MaterialResonanceTopology.hasUniquePositiveOrdinals(List.of(1L, 2L)));
        assertFalse(MaterialResonanceTopology.hasUniquePositiveOrdinals(List.of(1L, 1L)));
        assertFalse(MaterialResonanceTopology.hasUniquePositiveOrdinals(List.of(0L, 2L)));
    }

    @Test
    void observationIdsMustBeNonNullAndUniqueBeforeSetConversion() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        List<UUID> idsWithNull = new ArrayList<>(List.of(first));
        idsWithNull.add(null);

        assertFalse(MaterialResonanceTopology.hasUniqueNonNullIds(idsWithNull));
        assertFalse(MaterialResonanceTopology.hasUniqueNonNullIds(List.of(first, first)));
        assertTrue(MaterialResonanceTopology.hasUniqueNonNullIds(List.of(first, second)));
    }

    @Test
    void splitPartitionRulesRequireValidRootsDisjointnessAndCoverage() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID extra = UUID.randomUUID();
        List<Set<UUID>> components = List.of(Set.of(first), Set.of(second));
        List<UUID> roots = List.of(first, second);

        assertTrue(MaterialResonanceTopology.hasDisjointValidPartition(components, roots));
        assertTrue(MaterialResonanceTopology.hasExactCoverage(components, Set.of(first, second)));
        assertFalse(MaterialResonanceTopology.hasExactCoverage(components, Set.of(first, second, extra)));
        assertFalse(MaterialResonanceTopology.hasDisjointValidPartition(
                List.of(Set.of(first, second), Set.of(second)), List.of(first, second)));
        assertFalse(MaterialResonanceTopology.hasDisjointValidPartition(
                components, List.of(extra, second)));
    }

    @Test
    void stateMutatorsUseThePureStatusGuards() throws IOException {
        String source = source();
        String updateMembers = methodBody(source, "public NetworkSnapshot updateMembers(");
        String setNetworkStatus = methodBody(source, "public NetworkSnapshot setNetworkStatus(");

        assertTrue(updateMembers.contains("MaterialResonanceTopology.isArchived"));
        assertTrue(updateMembers.contains("if (!observationCertain || !validMembers(members, rootCoreId)"));
        assertTrue(setNetworkStatus.contains("MaterialResonanceTopology.canSetStatus"));
    }

    @Test
    void mergeAndSplitUseValidatedReplayAndPreflightBeforeMutation() throws IOException {
        String source = source();
        String merge = methodBody(source, "public NetworkSnapshot mergeNetworks(");
        String replay = methodBody(source, "private static NetworkRecord mergeReplayWinner(");
        String split = methodBody(source, "public List<NetworkSnapshot> splitNetwork(");

        assertTrue(merge.contains("mergeReplayWinner(candidates, members, rootCoreId, observationCertain)"));
        assertTrue(merge.contains("MaterialResonanceTopology.hasDisjointExactUnion"));
        assertTrue(merge.contains("MaterialResonanceTopology.hasUniquePositiveOrdinals"));
        assertTrue(merge.contains("!winner.rootCoreId.equals(rootCoreId)"));
        assertTrue(replay.contains("record.status != NetworkStatus.ARCHIVED"));
        assertTrue(replay.contains("record.boundRingId != null"));
        assertTrue(replay.contains("record.members.stream().anyMatch"));
        String reparent = methodBody(source, "private void repointArchivedAliases(");
        assertTrue(merge.contains("repointArchivedAliases(candidate, winner)"));
        assertTrue(reparent.contains("for (NetworkRecord alias : networks.values())"));
        assertTrue(reparent.contains("previousTarget.id.equals(alias.archivedInto)"));
        assertTrue(reparent.contains("alias.archivedInto = winner.id"));
        assertTrue(reparent.contains("alias.diagnostic = \"Merged into network \" + winner.id"));

        assertTrue(split.contains("observationCertain &&"));
        assertTrue(split.contains("MaterialResonanceTopology.hasDisjointValidPartition"));
        assertTrue(split.contains("if (matches)"));
        assertTrue(split.contains("MaterialResonanceTopology.hasExactCoverage"));
        assertTrue(split.contains("!newIds.add(componentId) || networks.containsKey(componentId)"));
        assertTrue(split.contains("int retainedComponent = boundRingComponent >= 0 ? boundRingComponent : rootComponent"));
        assertTrue(split.contains("original.rootCoreId = componentRoots.get(retainedComponent)"));
        assertTrue(split.indexOf("networks.containsKey(componentId)")
                < split.indexOf("original.members = Set.copyOf(componentMembers.get(retainedComponent))"));
        assertTrue(split.indexOf("networks.containsKey(componentId)")
                < split.indexOf("networks.put(component.id, component)"));
    }

    @Test
    void savedDataLoadingChecksRequiredNbtTypesAndPreservesRawTags() throws IOException {
        String source = source();
        String load = methodBody(source, "static MaterialResonanceSavedData load(");
        String save = methodBody(source, "public CompoundTag save(");
        String readRing = methodBody(source, "private static RingRecord readRing(");
        String readMaterial = methodBody(source, "private static MaterialResonance readMaterial(");
        String readNetwork = methodBody(source, "private static NetworkRecord readNetwork(");
        String requiredList = methodBody(source, "private static ListTag requiredList(");

        assertTrue(load.contains("requiredList(tag, \"rings\", Tag.TAG_COMPOUND)"));
        assertTrue(load.contains("requiredList(tag, \"networks\", Tag.TAG_COMPOUND)"));
        assertTrue(load.contains("loadedRings.put(ring.id, ring) != null"));
        assertTrue(load.contains("loadedNetworks.put(id, network) != null"));
        assertTrue(load.contains("creationOrdinals.add(network.creationOrdinal)"));
        assertTrue(load.contains("bindingOrdinals.add(ring.bindOrdinal)"));
        assertTrue(load.contains("preserveRawData(data, tag, \"malformed persisted data\")"));
        assertTrue(load.contains("preserveRawData(data, tag, \"unsupported schema version\")"));
        assertTrue(save.contains("readOnlyRawData"));
        assertTrue(save.contains("unsupportedData.copy()"));
        assertTrue(readRing.contains("requiredCompound(tag, \"materials\")"));
        assertTrue(readMaterial.contains("requiredList(tag, \"slots\", Tag.TAG_COMPOUND)"));
        assertTrue(readNetwork.contains("requiredList(tag, \"members\", Tag.TAG_STRING)"));
        assertTrue(readNetwork.contains("requiredCompound(tag, \"research\")"));
        assertTrue(requiredList.contains("element.getId() != elementType"));

        String relationships = methodBody(source, "private void validateRelationships(");
        assertTrue(relationships.contains("MaterialResonanceTopology.hasDirectArchiveTarget"));
        assertTrue(relationships.contains("throw new IllegalArgumentException"));
        assertTrue(relationships.contains("!network.id.equals(ring.boundNetworkId)"));
        assertTrue(relationships.contains("network.status == NetworkStatus.ARCHIVED"));
        assertTrue(relationships.contains("!ring.id.equals(network.boundRingId)"));
        assertFalse(relationships.contains("markAmbiguous"));
        assertFalse(relationships.contains("ring.boundNetworkId = null"));
        assertFalse(relationships.contains("network.boundRingId = null"));
        assertTrue(load.indexOf("data.validateRelationships()") < load.indexOf("catch (RuntimeException exception)"));
    }

    @Test
    void topologyHelperStaysIndependentOfMinecraft() throws IOException {
        assertFalse(topologySource().contains("net.minecraft"));
        assertFalse(source().contains("final class MaterialResonanceTopology"));
    }

    private static String source() throws IOException {
        return Files.readString(Path.of("src/main/java/dev/voidcore/resonance/network/MaterialResonanceSavedData.java"));
    }

    private static String topologySource() throws IOException {
        return Files.readString(Path.of("src/main/java/dev/voidcore/resonance/network/MaterialResonanceTopology.java"));
    }

    private static String methodBody(String source, String signature) {
        int signatureIndex = source.indexOf(signature);
        if (signatureIndex < 0) {
            throw new AssertionError("Missing source method: " + signature);
        }
        int bodyStart = source.indexOf('{', signatureIndex);
        if (bodyStart < 0) {
            throw new AssertionError("Missing method body: " + signature);
        }

        int depth = 0;
        boolean inString = false;
        boolean inCharacter = false;
        boolean inLineComment = false;
        boolean inBlockComment = false;
        boolean escaped = false;
        for (int index = bodyStart; index < source.length(); index++) {
            char current = source.charAt(index);
            char next = index + 1 < source.length() ? source.charAt(index + 1) : '\0';
            if (inLineComment) {
                if (current == '\n') {
                    inLineComment = false;
                }
                continue;
            }
            if (inBlockComment) {
                if (current == '*' && next == '/') {
                    inBlockComment = false;
                    index++;
                }
                continue;
            }
            if (inString || inCharacter) {
                if (escaped) {
                    escaped = false;
                } else if (current == '\\') {
                    escaped = true;
                } else if (inString && current == '"') {
                    inString = false;
                } else if (inCharacter && current == '\'') {
                    inCharacter = false;
                }
                continue;
            }
            if (current == '/' && next == '/') {
                inLineComment = true;
                index++;
            } else if (current == '/' && next == '*') {
                inBlockComment = true;
                index++;
            } else if (current == '"') {
                inString = true;
            } else if (current == '\'') {
                inCharacter = true;
            } else if (current == '{') {
                depth++;
            } else if (current == '}' && --depth == 0) {
                return source.substring(bodyStart + 1, index);
            }
        }
        throw new AssertionError("Unclosed method body: " + signature);
    }
}
