package io.github.izakyl.folkways.core.venue.api;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;

/**
 * One scenic venue family registered by the data-pack venue config. It names the world evidence the family reads,
 * the score weight each satisfied rule carries and the tags its scenery sources publish. An unimplemented family is
 * an explicit data slot only: it has no evidence rules and can never be recognized.
 */
public record VenueFamily(ResourceLocation id, String name, boolean implemented, Set<ResourceLocation> tags,
        int scanMargin, List<VenueEvidenceRule> evidence) {

    public VenueFamily {
        Objects.requireNonNull(id, "id");
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("venue family " + id + " needs a name");
        }
        Objects.requireNonNull(tags, "tags");
        tags = Set.copyOf(tags);
        if (scanMargin < 0) {
            throw new IllegalArgumentException("venue family " + id + " scan_margin must not be negative: " + scanMargin);
        }
        Objects.requireNonNull(evidence, "evidence");
        evidence = List.copyOf(evidence);
        Set<String> ids = new HashSet<>();
        for (VenueEvidenceRule rule : evidence) {
            Objects.requireNonNull(rule, "rule");
            if (!ids.add(rule.id())) {
                throw new IllegalArgumentException("venue family " + id + " repeats evidence id " + rule.id());
            }
        }
    }

    public Optional<VenueEvidenceRule> rule(String id) {
        Objects.requireNonNull(id, "id");
        return evidence.stream().filter(rule -> rule.id().equals(id)).findFirst();
    }
}
