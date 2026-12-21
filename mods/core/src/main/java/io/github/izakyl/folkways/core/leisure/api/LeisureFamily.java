package io.github.izakyl.folkways.core.leisure.api;

import io.github.izakyl.folkways.core.trait.api.TraitLine;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;

/**
 * One leisure facility family registered by the data-pack leisure config. Every leisure facility family — zoo,
 * aquarium, restaurant, public tavern, tea house, theatre, bathhouse and fairground — uses this one model. It names
 * the world evidence the family reads, the score weight each satisfied rule carries, the tags its metric sources
 * publish and its additive trait lines. It carries no exclusive style, no facility grade and no production profile,
 * and there is no separate "scenery venue" type: scenery comes from the family's {@code scenery} trait effects. An
 * unimplemented family is an explicit data slot only: it has no evidence rules, carries data-only traits and can
 * never be recognized or evaluated.
 */
public record LeisureFamily(ResourceLocation id, String name, boolean implemented, Set<ResourceLocation> tags,
        int scanMargin, List<VenueEvidenceRule> evidence, List<TraitLine> traits) {

    public LeisureFamily(ResourceLocation id, String name, boolean implemented, Set<ResourceLocation> tags,
            int scanMargin, List<VenueEvidenceRule> evidence) {
        this(id, name, implemented, tags, scanMargin, evidence, List.of());
    }

    public LeisureFamily {
        Objects.requireNonNull(id, "id");
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("leisure family " + id + " needs a name");
        }
        Objects.requireNonNull(tags, "tags");
        tags = Set.copyOf(tags);
        if (scanMargin < 0) {
            throw new IllegalArgumentException("leisure family " + id
                + " scan_margin must not be negative: " + scanMargin);
        }
        Objects.requireNonNull(evidence, "evidence");
        evidence = List.copyOf(evidence);
        Set<String> ids = new HashSet<>();
        for (VenueEvidenceRule rule : evidence) {
            Objects.requireNonNull(rule, "rule");
            if (!ids.add(rule.id())) {
                throw new IllegalArgumentException("leisure family " + id + " repeats evidence id " + rule.id());
            }
        }
        Objects.requireNonNull(traits, "traits");
        traits = List.copyOf(traits);
        Set<String> traitIds = new HashSet<>();
        for (TraitLine line : traits) {
            Objects.requireNonNull(line, "line");
            if (!traitIds.add(line.id())) {
                throw new IllegalArgumentException("leisure family " + id + " repeats trait line " + line.id());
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
