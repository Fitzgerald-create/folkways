package io.github.izakyl.folkways.core.venue.api;

import java.util.List;
import java.util.Objects;
import net.minecraft.resources.ResourceLocation;

/**
 * One read-only world evidence rule of a scenic venue family, loaded from the data-pack venue config. The world
 * scanner counts matching blocks or entities and satisfies the rule once the configured threshold is reached.
 */
public record VenueEvidenceRule(String id, String name, Kind kind, List<ResourceLocation> matches, int atLeast,
        double weight, boolean required) {

    public enum Kind {
        BLOCK,
        ENTITY
    }

    public VenueEvidenceRule {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("venue evidence id must not be blank");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("venue evidence " + id + " needs a name");
        }
        Objects.requireNonNull(kind, "kind");
        if (matches == null || matches.isEmpty()) {
            throw new IllegalArgumentException("venue evidence " + id + " must match at least one id");
        }
        matches = List.copyOf(matches);
        if (matches.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("venue evidence " + id + " has a null match");
        }
        if (atLeast < 1) {
            throw new IllegalArgumentException("venue evidence " + id + " at_least must be at least 1: " + atLeast);
        }
        if (!Double.isFinite(weight) || weight < 0.0D) {
            throw new IllegalArgumentException("venue evidence " + id + " weight must be a non-negative finite number: "
                + weight);
        }
    }
}
