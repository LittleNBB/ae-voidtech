package dev.voidcore.resonance.network;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

final class MaterialResonanceTopology {
    private MaterialResonanceTopology() {
    }

    static boolean isArchived(String status, boolean hasArchivedTarget) {
        return "ARCHIVED".equals(status) || hasArchivedTarget;
    }

    static boolean canSetStatus(String currentStatus, String requestedStatus, boolean archived) {
        return !archived && !"ARCHIVED".equals(requestedStatus)
                && (!"VALID".equals(requestedStatus) || "VALID".equals(currentStatus));
    }

    static boolean validMembers(Set<UUID> members, UUID rootCoreId) {
        return members != null && !members.isEmpty() && members.stream().noneMatch(Objects::isNull)
                && rootCoreId != null && members.contains(rootCoreId);
    }

    static boolean hasDirectArchiveTarget(String aliasStatus, UUID aliasId, UUID archivedInto,
            UUID boundRingId, String targetStatus, UUID targetArchivedInto) {
        return "ARCHIVED".equals(aliasStatus) && aliasId != null && archivedInto != null
                && !aliasId.equals(archivedInto) && boundRingId == null && targetStatus != null
                && !"ARCHIVED".equals(targetStatus) && targetArchivedInto == null;
    }

    static boolean hasDisjointExactUnion(List<Set<UUID>> memberSets, Set<UUID> expectedMembers) {
        if (memberSets == null || memberSets.size() < 2 || expectedMembers == null
                || expectedMembers.stream().anyMatch(Objects::isNull)) {
            return false;
        }
        Set<UUID> union = new HashSet<>();
        for (Set<UUID> members : memberSets) {
            if (members == null || members.isEmpty() || members.stream().anyMatch(Objects::isNull)
                    || members.stream().anyMatch(member -> !union.add(member))) {
                return false;
            }
        }
        return union.equals(expectedMembers);
    }

    static boolean hasDisjointValidPartition(List<Set<UUID>> componentMembers, List<UUID> componentRoots) {
        if (componentMembers == null || componentRoots == null || componentMembers.size() < 2
                || componentMembers.size() != componentRoots.size()) {
            return false;
        }
        Set<UUID> union = new HashSet<>();
        for (int index = 0; index < componentMembers.size(); index++) {
            Set<UUID> members = componentMembers.get(index);
            if (!validMembers(members, componentRoots.get(index))
                    || members.stream().anyMatch(member -> !union.add(member))) {
                return false;
            }
        }
        return true;
    }

    static boolean hasExactCoverage(List<Set<UUID>> memberSets, Set<UUID> expectedMembers) {
        if (memberSets == null || expectedMembers == null) {
            return false;
        }
        Set<UUID> union = new HashSet<>();
        for (Set<UUID> members : memberSets) {
            if (members == null || members.stream().anyMatch(Objects::isNull)
                    || members.stream().anyMatch(member -> !union.add(member))) {
                return false;
            }
        }
        return union.equals(expectedMembers);
    }

    static boolean hasUniquePositiveOrdinals(List<Long> ordinals) {
        if (ordinals == null) {
            return false;
        }
        Set<Long> seen = new HashSet<>();
        for (Long ordinal : ordinals) {
            if (ordinal == null || ordinal <= 0L || !seen.add(ordinal)) {
                return false;
            }
        }
        return true;
    }

    static boolean hasUniqueNonNullIds(List<UUID> ids) {
        if (ids == null) {
            return false;
        }
        Set<UUID> seen = new HashSet<>();
        for (UUID id : ids) {
            if (id == null || !seen.add(id)) {
                return false;
            }
        }
        return true;
    }
}
