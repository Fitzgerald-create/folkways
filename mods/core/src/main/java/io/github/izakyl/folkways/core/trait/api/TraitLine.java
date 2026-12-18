package io.github.izakyl.folkways.core.trait.api;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * One trait line with its tiers. Tiers of one line share a metric line: by default only the highest unlocked tier
 * contributes its effects, while {@code stack} lets the data-pack opt the line into adding every unlocked tier.
 */
public record TraitLine(String id, String name, boolean stack, List<TraitLevel> levels) {

    public TraitLine {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("trait line id must not be blank");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("trait line " + id + " needs a name");
        }
        Objects.requireNonNull(levels, "levels");
        levels = List.copyOf(levels);
        if (levels.isEmpty()) {
            throw new IllegalArgumentException("trait line " + id + " needs at least one level");
        }
        Set<Integer> tiers = new HashSet<>();
        for (TraitLevel level : levels) {
            Objects.requireNonNull(level, "level");
            if (!tiers.add(level.tier())) {
                throw new IllegalArgumentException("trait line " + id + " repeats tier " + level.tier());
            }
        }
    }

    public Optional<TraitLevel> level(int tier) {
        return levels.stream().filter(level -> level.tier() == tier).findFirst();
    }
}
