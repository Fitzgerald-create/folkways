package io.github.izakyl.folkways.core.building.api;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;

/** The read-only result of evaluating a building profile once. Nothing here is saved to a world. */
public final class BuildingEvaluation {

    public enum AxisStatus {
        MATCHED,
        UNDETERMINED,
        CONFLICT
    }

    public enum EntryStatus {
        ACTIVE,
        UNSATISFIED,
        GRADE_TOO_LOW,
        PARENT_INACTIVE,
        AXIS_UNMATCHED,
        MECHANISM_NOT_READY,
        OVER_LIMIT
    }

    public enum Layer {
        STYLE,
        MODE,
        /** A facility-wide trait node evaluated without a style or mode axis. */
        AREA,
        CRAFT,
        BEAUTY,
        /** The facility level's own baseline effect, derived from its grade rather than a building entry. */
        GRADE
    }

    public record Axis(AxisStatus status, Optional<String> matched, List<String> candidates) {
        public Axis {
            Objects.requireNonNull(status, "status");
            Objects.requireNonNull(matched, "matched");
            Objects.requireNonNull(candidates, "candidates");
            candidates = List.copyOf(candidates);
        }
    }

    public record Failure(String metric, String scope, String reason, String detail) {
        public Failure {
            Objects.requireNonNull(metric, "metric");
            Objects.requireNonNull(scope, "scope");
            Objects.requireNonNull(reason, "reason");
            Objects.requireNonNull(detail, "detail");
        }
    }

    public record EntryResult(String id, Layer layer, EntryStatus status, List<String> missingMechanisms,
            List<Failure> failures, List<BuildingEffect> effects, double scenery) {
        public EntryResult {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(layer, "layer");
            Objects.requireNonNull(status, "status");
            Objects.requireNonNull(missingMechanisms, "missingMechanisms");
            Objects.requireNonNull(failures, "failures");
            Objects.requireNonNull(effects, "effects");
            missingMechanisms = List.copyOf(missingMechanisms);
            failures = List.copyOf(failures);
            effects = List.copyOf(effects);
        }
    }

    public record Contribution(String sourceId, Layer layer, BuildingEffect effect) {
        public Contribution {
            Objects.requireNonNull(sourceId, "sourceId");
            Objects.requireNonNull(layer, "layer");
            Objects.requireNonNull(effect, "effect");
        }
    }

    public record Diagnostic(String code, String entryId, String message) {
        public Diagnostic {
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(entryId, "entryId");
            Objects.requireNonNull(message, "message");
        }
    }

    private final ResourceLocation profileId;
    private final ResourceLocation facility;
    private final Optional<String> variant;
    private final int grade;
    private final Axis style;
    private final Optional<Axis> mode;
    private final List<String> activeCraft;
    private final List<String> activeBeauty;
    private final double scenery;
    private final List<EntryResult> entries;
    private final Map<String, EntryResult> entriesById;
    private final List<Contribution> contributions;
    private final List<Diagnostic> diagnostics;

    BuildingEvaluation(ResourceLocation profileId, ResourceLocation facility, Optional<String> variant, int grade,
            Axis style, Optional<Axis> mode, List<String> activeCraft, List<String> activeBeauty, double scenery,
            List<EntryResult> entries, List<Contribution> contributions, List<Diagnostic> diagnostics) {
        this.profileId = Objects.requireNonNull(profileId, "profileId");
        this.facility = Objects.requireNonNull(facility, "facility");
        this.variant = Objects.requireNonNull(variant, "variant");
        this.grade = grade;
        this.style = Objects.requireNonNull(style, "style");
        this.mode = Objects.requireNonNull(mode, "mode");
        this.activeCraft = List.copyOf(activeCraft);
        this.activeBeauty = List.copyOf(activeBeauty);
        if (!Double.isFinite(scenery) || scenery < 0.0D) {
            throw new IllegalArgumentException("scenery must be a non-negative finite number: " + scenery);
        }
        this.scenery = scenery;
        this.entries = List.copyOf(entries);
        Map<String, EntryResult> byId = new LinkedHashMap<>();
        for (EntryResult entry : this.entries) {
            if (byId.put(entry.id(), entry) != null) {
                throw new IllegalArgumentException("duplicate entry result '" + entry.id() + "'");
            }
        }
        this.entriesById = Collections.unmodifiableMap(byId);
        this.contributions = List.copyOf(contributions);
        this.diagnostics = List.copyOf(diagnostics);
    }

    public ResourceLocation profileId() {
        return profileId;
    }

    public ResourceLocation facility() {
        return facility;
    }

    public Optional<String> variant() {
        return variant;
    }

    public int grade() {
        return grade;
    }

    public Axis style() {
        return style;
    }

    public Optional<Axis> mode() {
        return mode;
    }

    public List<String> activeCraft() {
        return activeCraft;
    }

    public List<String> activeBeauty() {
        return activeBeauty;
    }

    /** The scenery value derived from active beauty entries. */
    public double scenery() {
        return scenery;
    }

    public List<EntryResult> entries() {
        return entries;
    }

    public Optional<EntryResult> entry(String id) {
        Objects.requireNonNull(id, "id");
        return Optional.ofNullable(entriesById.get(id));
    }

    /** Every effect contributed by an active entry, before any scope filtering. */
    public List<Contribution> contributions() {
        return contributions;
    }

    /** The effects that apply to the supplied context; effects of other scopes are excluded. */
    public List<Contribution> effects(EffectContext context) {
        Objects.requireNonNull(context, "context");
        List<Contribution> matching = new ArrayList<>();
        for (Contribution contribution : contributions) {
            if (contribution.effect().scope().matches(context)) {
                matching.add(contribution);
            }
        }
        return List.copyOf(matching);
    }

    public List<Diagnostic> diagnostics() {
        return diagnostics;
    }
}
