package io.github.izakyl.folkways.core.card.net;

import io.github.izakyl.folkways.core.assignment.api.FacilityWorkPolicy;
import io.github.izakyl.folkways.core.assignment.api.FacilityWorkPolicies;
import io.github.izakyl.folkways.core.assignment.api.ResidentAssignments;
import io.github.izakyl.folkways.core.assignment.api.ResidentFacilityAssignments;
import io.github.izakyl.folkways.core.assignment.api.WorkAssignmentResolver;
import io.github.izakyl.folkways.core.card.api.Card;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.facility.api.Operating;
import io.github.izakyl.folkways.core.facility.api.Operators;
import io.github.izakyl.folkways.core.facility.api.Operations;
import io.github.izakyl.folkways.core.facility.api.control.Value;
import io.github.izakyl.folkways.core.front.engine.colony.Residents;
import io.github.izakyl.folkways.core.resident.api.Resident;
import io.github.izakyl.folkways.core.resident.api.ResidentKind;
import io.github.izakyl.folkways.core.resident.api.ResidentKinds;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;

/** Facility card rows for facility-side work admission: policies, per-resident conflicts and their presses. */
final class WorkPolicyCard {

    static final String SOURCE = "work_policy";
    private static final String ACTION_WHITELIST = "whitelist";
    private static final String ACTION_BLACKLIST = "blacklist";
    private static final String ACTION_DEDICATED = "dedicated";

    private WorkPolicyCard() {
    }

    /** Human work residents only in this version; golem and other non-human kinds are not open to the policy. */
    static List<UUID> residentIds(Colony colony) {
        return colony.residents().stream()
            .filter(resident -> ResidentKinds.of(resident.kind()).map(ResidentKind::workDefaults).orElse(false))
            .map(Resident::id)
            .sorted(Comparator.comparing(UUID::toString))
            .toList();
    }

    static List<Card.Row> rows(Colony colony, MinecraftServer server, UUID facility) {
        FacilityWorkPolicy policy = FacilityWorkPolicies.read(colony).forFacility(facility);
        ResidentFacilityAssignments assignments = ResidentFacilityAssignments.read(colony);
        Operators operators = Operators.read(colony);
        List<Card.Row> rows = new ArrayList<>();
        for (UUID id : residentIds(colony)) {
            ResidentAssignments resident = assignments.forResident(id);
            Optional<String> conflict = WorkAssignmentResolver.conflict(resident, facility, true,
                operators.permissions(id).allows(facility), policy, id);
            Component name = Residents.of(colony, server, id).map(body -> body.mob().getDisplayName())
                .orElse(Component.literal(id.toString()));
            List<Line> details = new ArrayList<>();
            details.add(Line.text(Component.translatable("folkways.assignment.facility.state",
                Component.translatable("folkways.assignment.state." + resident.stateOf(facility).key()))));
            if (policy.whitelisted(id)) {
                details.add(Line.text(Component.translatable("folkways.assignment.facility.whitelisted")));
            }
            if (policy.blacklisted(id)) {
                details.add(Line.text(Component.translatable("folkways.assignment.facility.blacklisted")));
            }
            if (policy.dedicatedTo(id)) {
                details.add(Line.text(Component.translatable("folkways.assignment.facility.dedicated")));
            }
            if (conflict.isPresent()) {
                details.add(Line.text(Component.translatable(
                    "folkways.assignment.conflict." + conflict.get())));
            } else {
                details.add(Line.text(Component.translatable("folkways.assignment.facility.accepted")));
            }
            Card.Row row = Card.Row.of(ItemStack.EMPTY, Line.text(name), details);
            row = row.with(act(id, ACTION_WHITELIST, policy.whitelisted(id)));
            row = row.with(act(id, ACTION_BLACKLIST, policy.blacklisted(id)));
            row = row.with(act(id, ACTION_DEDICATED, policy.dedicatedTo(id)));
            rows.add(row);
        }
        return rows;
    }

    private static Card.Act.Run act(UUID resident, String action, boolean active) {
        String label = "folkways.assignment.facility.act." + action + (active ? ".remove" : ".add");
        return new Card.Act.Run(action, Map.of("entry", new Value.Text(resident + "/" + action)),
            new Card.Label(label, true), Optional.empty());
    }

    /** Why the facility has no candidate under its policy, or empty when it has one or no policy is set. */
    static Optional<String> noCandidate(Colony colony, UUID facility) {
        FacilityWorkPolicy policy = FacilityWorkPolicies.read(colony).forFacility(facility);
        if (policy.isEmpty()) {
            return Optional.empty();
        }
        List<UUID> residents = residentIds(colony);
        ResidentFacilityAssignments assignments = ResidentFacilityAssignments.read(colony);
        Operators operators = Operators.read(colony);
        return WorkAssignmentResolver.noCandidate(facility, policy, residents, assignments::forResident,
            id -> operators.permissions(id).allows(facility));
    }

    /** Applies one press entry {@code <resident uuid>/<action>}; returns whether the policy changed. */
    static boolean apply(Colony colony, UUID facility, String entry) {
        if (colony == null || facility == null || entry == null) {
            return false;
        }
        int slash = entry.lastIndexOf('/');
        if (slash <= 0 || slash >= entry.length() - 1) {
            return false;
        }
        UUID resident;
        try {
            resident = UUID.fromString(entry.substring(0, slash));
        } catch (IllegalArgumentException invalid) {
            return false;
        }
        if (!residentIds(colony).contains(resident)) {
            return false;
        }
        Operating operating = Operations.find(colony, facility).orElse(null);
        if (operating == null || !operating.operatorAssignment()) {
            return false;
        }
        String action = entry.substring(slash + 1);
        return switch (action) {
            case ACTION_WHITELIST -> FacilityWorkPolicies.toggleWhitelist(colony, facility, resident);
            case ACTION_BLACKLIST -> FacilityWorkPolicies.toggleBlacklist(colony, facility, resident);
            case ACTION_DEDICATED -> FacilityWorkPolicies.toggleDedicated(colony, facility, resident);
            default -> false;
        };
    }
}
