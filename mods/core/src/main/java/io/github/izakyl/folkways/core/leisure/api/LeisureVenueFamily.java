package io.github.izakyl.folkways.core.leisure.api;

import io.github.izakyl.folkways.core.trait.api.TraitLine;
import io.github.izakyl.folkways.core.venue.api.VenueEvidenceRule;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;

/**
 * One leisure venue family registered by the data-pack leisure config. It names the world evidence the family reads,
 * the score weight each satisfied rule carries, the tags its leisure sources publish and its additive trait lines.
 * It carries no exclusive style, no facility grade and no production profile. A reserved family is an explicit data
 * slot only: it has no evidence rules and can never be recognized. A family counts towards M30 scenery only when its
 * config explicitly sets {@code scenery_source} true; leisure registration never publishes scenery on its own.
 */
public record LeisureVenueFamily(ResourceLocation id, String name, boolean implemented, Set<ResourceLocation> tags,
        boolean scenerySource, int scanMargin, List<VenueEvidenceRule> evidence, List<TraitLine> traits) {

    public LeisureVenueFamily(ResourceLocation id, String name, boolean implemented, Set<ResourceLocation> tags,
            boolean scenerySource, int scanMargin, List<VenueEvidenceRule> evidence) {
        this(id, name, implemented, tags, scenerySource, scanMargin, evidence, List.of());
    }

    public LeisureVenueFamily {
        Objects.requireNonNull(id, "id");
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("leisure venue family " + id + " needs a name");
        }
        Objects.requireNonNull(tags, "tags");
        tags = Set.copyOf(tags);
        if (scanMargin < 0) {
            throw new IllegalArgumentException("leisure venue family " + id
                + " scan_margin must not be negative: " + scanMargin);
        }
        Objects.requireNonNull(evidence, "evidence");
        evidence = List.copyOf(evidence);
        Set<String> ids = new HashSet<>();
        for (VenueEvidenceRule rule : evidence) {
            Objects.requireNonNull(rule, "rule");
            if (!ids.add(rule.id())) {
                throw new IllegalArgumentException("leisure venue family " + id + " repeats evidence id " + rule.id());
            }
        }
        Objects.requireNonNull(traits, "traits");
        traits = List.copyOf(traits);
        Set<String> traitIds = new HashSet<>();
        for (TraitLine line : traits) {
            Objects.requireNonNull(line, "line");
            if (!traitIds.add(line.id())) {
                throw new IllegalArgumentException("leisure venue family " + id + " repeats trait line " + line.id());
            }
        }
    }

    public Optional<VenueEvidenceRule> rule(String id) {
        Objects.requireNonNull(id, "id");
        return evidence.stream().filter(rule -> rule.id().equals(id)).findFirst();
    }

    public Optional<TraitLine> trait(String id) {
        Objects.requireNonNull(id, "id");
        return traits.stream().filter(line -> line.id().equals(id)).findFirst();
    }
}
