package io.github.izakyl.folkways.vanilla.farming;

import io.github.izakyl.folkways.core.building.api.BuildingCondition;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.BuildingMetrics;
import io.github.izakyl.folkways.core.building.api.BuildingProfile;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.front.api.TraitEffectText;
import io.github.izakyl.folkways.vanilla.output.FacilityCardSummary;
import io.github.izakyl.folkways.vanilla.output.FacilityCardTags;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** Renders the five farm card states with the current and required values of every unmet condition. */
final class FarmCardLines {

    /** The panel whose trait chains the area card shows: the farm area itself, not the subarea panels. */
    private static final String AREA_PANEL = "area";

    private static final Set<String> KNOWN_METRICS = Set.of("crop_cells", "canopy_ratio", "bee_hives",
        "flower_cells", "crop_coverage", "contiguous_cells", "path_cells", "hydration_ratio",
        "irrigation_coverage", "light_coverage", "light_level", "compost_bins", "crop_kinds", "seed_storage",
        "seed_beds", "crop_beds", "fallow_beds", "intercrop_kinds", "heat_sources", "water_sources",
        "workstations", "signs_or_lamps", "hay_storage", "containers", "sheltered_cells", "border_deco_kinds",
        "border_deco_run", "apiary_neighbors", "nearby_livestock",
        // Subarea trait metrics.
        "subarea_cells", "edged_sides", "enclosure_ratio", "has_entry", "translucent_roof_ratio",
        "roof_clear_height", "heat_span", "covered_walkway", "edge_flower_kinds", "edge_flower_cells",
        "flower_ratio", "tall_trellis", "rectangularity_gap", "aspect_ratio", "threshing_floor_cells",
        "shaded_crop_ratio", "nearby_tall_obstacles", "open_ground_cells", "edge_workstations", "edge_containers",
        "bed_count", "growing_cells", "subarea_age_days", "warm_steady", "own_workstations", "own_containers",
        "shed_subarea",
        // Area trait metrics.
        "growing_crop_kinds", "natural_trees", "natural_water_cells", "growing_streak_days",
        "connected_subareas", "path_to_road", "subarea_count", "all_subareas_equipped", "all_pairs_separated",
        "hay_stack_blocks", "hay_stack_layers", "field_subareas", "garden_subareas", "greenhouse_subareas",
        "homestead_subareas", "storage_subareas", "warm_greenhouse_equipped", "inner_deco_kinds",
        "inner_deco_cells", "deco_adjacent_subareas", "green_cells", "green_patch_near_subarea", "platform_ok");

    private enum Truth {
        TRUE,
        FALSE,
        UNKNOWN
    }

    private record Outcome(Truth truth, List<Component> failures) {
        static final Outcome YES = new Outcome(Truth.TRUE, List.of());
    }

    private FarmCardLines() {
    }

    static List<Line> lines(BuildingProfile profile, BuildingEvaluation evaluation, BuildingMetrics metrics,
            int grade) {
        List<Line> lines = new ArrayList<>();
        lines.add(Line.text(Component.translatable("folkways.farm.card.grade", grade)));
        BuildingEvaluation.Axis style = evaluation.style();
        switch (style.status()) {
            case MATCHED -> {
                String matched = style.matched().orElseThrow();
                lines.add(Line.text(Component.translatable("folkways.farm.card.style_active", name(profile, matched))));
            }
            case UNDETERMINED -> lines.add(Line.text(Component.translatable("folkways.farm.card.style_undetermined")));
            case CONFLICT -> {
                List<Component> candidates = style.candidates().stream()
                    .map(id -> name(profile, id)).toList();
                lines.add(Line.text(Component.translatable("folkways.farm.card.style_conflict", join(candidates))));
            }
        }
        for (BuildingProfile.Root root : profile.styles()) {
            Component label = name(profile, root.id());
            if (style.status() == BuildingEvaluation.AxisStatus.MATCHED
                    && style.matched().map(root.id()::equals).orElse(false)) {
                lines.add(Line.text(Component.translatable("folkways.farm.card.root_active", label)));
            } else if (style.status() == BuildingEvaluation.AxisStatus.CONFLICT
                    && style.candidates().contains(root.id())) {
                lines.add(Line.text(Component.translatable("folkways.farm.card.root_conflict", label)));
            } else {
                List<Component> failures = failures(root.when(), metrics);
                if (failures.isEmpty()) {
                    lines.add(Line.text(Component.translatable("folkways.farm.card.root_active", label)));
                } else {
                    lines.add(Line.text(Component.translatable("folkways.farm.card.root_failed", label,
                        join(failures))));
                }
            }
        }
        Set<String> chained = new HashSet<>();
        for (BuildingProfile.Chain chain : profile.chains()) {
            chained.addAll(chain.steps());
        }
        List<Component> traitRows = new ArrayList<>();
        List<Component> lockedTierRows = new ArrayList<>();
        List<String> activeNodes = new ArrayList<>();
        int lockedChains = 0;
        String nextNode = null;
        for (BuildingProfile.Chain chain : profile.chains()) {
            if (!AREA_PANEL.equals(chain.panel())) {
                continue;
            }
            String active = null;
            int tier = 0;
            int nextStep = -1;
            for (int step = 0; step < chain.steps().size(); step++) {
                String node = chain.steps().get(step);
                boolean unlocked = evaluation.entry(node)
                    .map(entry -> entry.status() == BuildingEvaluation.EntryStatus.ACTIVE).orElse(false);
                if (unlocked) {
                    active = node;
                    tier = step + 1;
                    activeNodes.add(node);
                } else if (nextStep < 0) {
                    nextStep = step;
                }
            }
            if (active != null) {
                traitRows.add(chain.steps().size() == 1 ? name(profile, active)
                    : Component.translatable("folkways.farm.card.trait_line", name(profile, active), tier,
                        chain.steps().size()));
            } else {
                lockedChains++;
                if (nextNode == null) {
                    nextNode = chain.steps().getFirst();
                }
            }
            if (nextStep >= 0) {
                lockedTierRows.add(lockedTier(profile, chain.steps().get(nextStep), nextStep + 1,
                    chain.steps().size(), metrics));
            }
        }
        String matched = style.status() == BuildingEvaluation.AxisStatus.MATCHED
            ? style.matched().orElse(null) : null;
        if (matched != null) {
            for (BuildingProfile.Node node : profile.nodes()) {
                if (node.layer() != BuildingProfile.Node.Layer.STYLE || !node.axisId().equals(matched)
                        || chained.contains(node.id())) {
                    continue;
                }
                BuildingEvaluation.EntryResult entry = evaluation.entry(node.id()).orElse(null);
                if (entry != null) {
                    traitRows.add(entryLine(profile, entry, metrics, grade));
                }
            }
        }
        for (Component row : traitRows) {
            lines.add(Line.text(row));
        }
        if (lockedChains > 0 && nextNode != null) {
            lines.add(Line.text(Component.translatable("folkways.farm.card.traits_locked", lockedChains,
                name(profile, nextNode))));
        }
        lines.addAll(TraitEffectText.lines(traitEffects(evaluation, activeNodes)));
        for (Component row : lockedTierRows) {
            lines.add(Line.text(row));
        }
        for (BuildingProfile.Craft craft : profile.craft()) {
            evaluation.entry(craft.id()).ifPresent(entry ->
                lines.add(Line.text(entryLine(profile, entry, metrics, grade))));
        }
        for (BuildingProfile.Beauty beauty : profile.beauty()) {
            evaluation.entry(beauty.id()).ifPresent(entry ->
                lines.add(Line.text(entryLine(profile, entry, metrics, grade))));
        }
        FacilityCardSummary.append(lines, profile, evaluation);
        lines.add(0, FacilityCardTags.chips(FacilityCardTags.Family.FARM, KNOWN_METRICS, profile, evaluation,
            metrics, grade));
        return List.copyOf(lines);
    }

    /** The merged effects of the unlocked trait nodes, as the panel's effects list shows them. */
    private static List<TraitEffectText.Effect> traitEffects(BuildingEvaluation evaluation, Collection<String> nodes) {
        if (nodes.isEmpty()) {
            return List.of();
        }
        return TraitEffectText.effects(FacilityEffects.traitLedger(evaluation, nodes));
    }

    /** One locked tier line: its node, its tier in its chain and the condition it still fails, with current values. */
    static Component lockedTier(BuildingProfile profile, String node, int tier, int total, BuildingMetrics metrics) {
        Component conditions = join(failures(condition(profile, node), metrics));
        return total == 1
            ? Component.translatable("folkways.farm.card.locked_tier_single", name(profile, node), conditions)
            : Component.translatable("folkways.farm.card.locked_tier", name(profile, node), tier, total, conditions);
    }

    /**
     * The panel lines of a farm area: every unlocked trait chain's highest active tier (no row cap) followed by
     * the merged effects list. Locked tiers, progress, coverage, conditions and grading stay in the detail.
     */
    static List<Line> panelLines(BuildingProfile profile, BuildingEvaluation evaluation) {
        List<Line> lines = new ArrayList<>();
        List<String> activeNodes = new ArrayList<>();
        for (BuildingProfile.Chain chain : profile.chains()) {
            if (!AREA_PANEL.equals(chain.panel())) {
                continue;
            }
            String highest = null;
            int tier = 0;
            for (int step = 0; step < chain.steps().size(); step++) {
                String node = chain.steps().get(step);
                boolean unlocked = evaluation.entry(node)
                    .map(entry -> entry.status() == BuildingEvaluation.EntryStatus.ACTIVE).orElse(false);
                if (unlocked) {
                    highest = node;
                    tier = step + 1;
                    activeNodes.add(node);
                }
            }
            if (highest != null) {
                lines.add(Line.text(chain.steps().size() == 1 ? name(profile, highest)
                    : Component.translatable("folkways.farm.card.trait_line",
                        name(profile, highest), tier, chain.steps().size())));
            }
        }
        lines.addAll(TraitEffectText.lines(traitEffects(evaluation, activeNodes)));
        return List.copyOf(lines);
    }

    private static Component entryLine(BuildingProfile profile, BuildingEvaluation.EntryResult entry,
            BuildingMetrics metrics, int grade) {
        Component label = name(profile, entry.id());
        return switch (entry.status()) {
            case ACTIVE -> Component.translatable("folkways.farm.card.entry_active", label);
            case MECHANISM_NOT_READY -> Component.translatable("folkways.farm.card.entry_not_ready", label,
                Component.literal(String.join(", ", entry.missingMechanisms())));
            case GRADE_TOO_LOW -> Component.translatable("folkways.farm.card.entry_grade", label, grade,
                minGrade(profile, entry.id()));
            case PARENT_INACTIVE -> Component.translatable("folkways.farm.card.entry_parent", label,
                name(profile, parent(profile, entry.id())));
            case UNSATISFIED -> Component.translatable("folkways.farm.card.entry_unsatisfied", label,
                join(failures(condition(profile, entry.id()), metrics)));
            case OVER_LIMIT -> Component.translatable("folkways.farm.card.entry_over_limit", label);
            case AXIS_UNMATCHED -> Component.translatable("folkways.farm.card.entry_unsatisfied", label,
                Component.literal("?"));
        };
    }

    private static int minGrade(BuildingProfile profile, String id) {
        for (BuildingProfile.Node node : profile.nodes()) {
            if (node.id().equals(id)) {
                return node.minGrade();
            }
        }
        for (BuildingProfile.Craft craft : profile.craft()) {
            if (craft.id().equals(id)) {
                return craft.minGrade();
            }
        }
        for (BuildingProfile.Beauty beauty : profile.beauty()) {
            if (beauty.id().equals(id)) {
                return beauty.minGrade();
            }
        }
        return 0;
    }

    private static String parent(BuildingProfile profile, String id) {
        for (BuildingProfile.Node node : profile.nodes()) {
            if (node.id().equals(id)) {
                List<String> parents = node.parents();
                return parents.isEmpty() ? node.axisId() : parents.getFirst();
            }
        }
        return id;
    }

    private static BuildingCondition condition(BuildingProfile profile, String id) {
        for (BuildingProfile.Node node : profile.nodes()) {
            if (node.id().equals(id)) {
                return node.condition();
            }
        }
        for (BuildingProfile.Craft craft : profile.craft()) {
            if (craft.id().equals(id)) {
                return craft.when();
            }
        }
        for (BuildingProfile.Beauty beauty : profile.beauty()) {
            if (beauty.id().equals(id)) {
                return beauty.when();
            }
        }
        return BuildingCondition.always();
    }

    static Component name(BuildingProfile profile, String id) {
        for (BuildingProfile.Root root : profile.styles()) {
            if (root.id().equals(id)) {
                return label(root.name(), id);
            }
        }
        for (BuildingProfile.Root root : profile.modes()) {
            if (root.id().equals(id)) {
                return label(root.name(), id);
            }
        }
        for (BuildingProfile.Node node : profile.nodes()) {
            if (node.id().equals(id)) {
                return label(node.name(), id);
            }
        }
        for (BuildingProfile.Craft craft : profile.craft()) {
            if (craft.id().equals(id)) {
                return label(craft.name(), id);
            }
        }
        for (BuildingProfile.Beauty beauty : profile.beauty()) {
            if (beauty.id().equals(id)) {
                return label(beauty.name(), id);
            }
        }
        return Component.literal(id);
    }

    private static Component label(Optional<String> name, String fallback) {
        return name.<Component>map(Component::translatable).orElseGet(() -> Component.literal(fallback));
    }

    private static List<Component> failures(BuildingCondition condition, BuildingMetrics metrics) {
        return evaluate(condition, metrics).failures();
    }

    private static Outcome evaluate(BuildingCondition condition, BuildingMetrics metrics) {
        if (condition instanceof BuildingCondition.All all) {
            List<Component> failures = new ArrayList<>();
            boolean failed = false;
            boolean unknown = false;
            for (BuildingCondition child : all.conditions()) {
                Outcome outcome = evaluate(child, metrics);
                if (outcome.truth() == Truth.FALSE) {
                    failed = true;
                    failures.addAll(outcome.failures());
                } else if (outcome.truth() == Truth.UNKNOWN) {
                    unknown = true;
                    failures.addAll(outcome.failures());
                }
            }
            if (failed) {
                return new Outcome(Truth.FALSE, List.copyOf(failures));
            }
            if (unknown) {
                return new Outcome(Truth.UNKNOWN, List.copyOf(failures));
            }
            return Outcome.YES;
        }
        if (condition instanceof BuildingCondition.Any any) {
            List<Component> failures = new ArrayList<>();
            boolean unknown = false;
            for (BuildingCondition child : any.conditions()) {
                Outcome outcome = evaluate(child, metrics);
                if (outcome.truth() == Truth.TRUE) {
                    return Outcome.YES;
                }
                if (outcome.truth() == Truth.UNKNOWN) {
                    unknown = true;
                }
                failures.addAll(outcome.failures());
            }
            return new Outcome(unknown ? Truth.UNKNOWN : Truth.FALSE, List.copyOf(failures));
        }
        if (condition instanceof BuildingCondition.None none) {
            List<Component> failures = new ArrayList<>();
            boolean unknown = false;
            for (BuildingCondition child : none.conditions()) {
                Outcome outcome = evaluate(child, metrics);
                if (outcome.truth() == Truth.TRUE) {
                    return new Outcome(Truth.FALSE, List.of(Component.translatable(
                        "folkways.farm.card.condition", Component.literal("none"), Component.literal("1"),
                        Component.literal("0"))));
                }
                if (outcome.truth() == Truth.UNKNOWN) {
                    unknown = true;
                    failures.addAll(outcome.failures());
                }
            }
            return unknown ? new Outcome(Truth.UNKNOWN, List.copyOf(failures)) : Outcome.YES;
        }
        BuildingCondition.Compare compare = (BuildingCondition.Compare) condition;
        Optional<BuildingMetrics.Sample> found = compare.scope() == BuildingCondition.ConditionScope.LINKED
            ? Optional.empty() : metrics.of(compare.metric());
        Component description = describe(compare, found);
        if (found.isEmpty()) {
            return new Outcome(Truth.UNKNOWN, List.of(description));
        }
        BuildingMetrics.Sample sample = found.get();
        if (compare.minSample() > 0 && sample.samples() < compare.minSample()) {
            return new Outcome(Truth.UNKNOWN, List.of(description));
        }
        boolean holds = switch (compare.operator()) {
            case AT_LEAST -> sample.value() >= compare.value();
            case AT_MOST -> sample.value() <= compare.value();
            case ABOVE -> sample.value() > compare.value();
            case BELOW -> sample.value() < compare.value();
            case EQUALS -> Math.abs(sample.value() - compare.value()) <= 1.0E-9D;
        };
        return holds ? Outcome.YES : new Outcome(Truth.FALSE, List.of(description));
    }

    private static Component describe(BuildingCondition.Compare compare,
            Optional<BuildingMetrics.Sample> found) {
        Component label = metricLabel(compare.metric());
        Component current;
        if (found.isEmpty()) {
            current = Component.literal("?");
        } else {
            BuildingMetrics.Sample sample = found.get();
            String formatted = format(compare.metric(), sample.value());
            if (compare.minSample() > 0 && sample.samples() < compare.minSample()) {
                current = Component.translatable("folkways.farm.card.sampled", formatted, sample.samples(),
                    compare.minSample());
            } else {
                current = Component.literal(formatted);
            }
        }
        Component need = Component.translatable(operatorKey(compare.operator()),
            format(compare.metric(), compare.value()));
        return Component.translatable("folkways.farm.card.condition", label, current, need);
    }

    private static Component metricLabel(String metric) {
        return KNOWN_METRICS.contains(metric)
            ? Component.translatable("folkways.farm.metric." + metric)
            : Component.literal(metric);
    }

    private static String operatorKey(BuildingCondition.Operator operator) {
        return switch (operator) {
            case AT_LEAST -> "folkways.farm.op.at_least";
            case AT_MOST -> "folkways.farm.op.at_most";
            case ABOVE -> "folkways.farm.op.above";
            case BELOW -> "folkways.farm.op.below";
            case EQUALS -> "folkways.farm.op.equals";
        };
    }

    private static String format(String metric, double value) {
        if (metric.endsWith("_ratio") || metric.endsWith("_coverage")) {
            return Math.round(value * 100.0D) + "%";
        }
        if (value == Math.rint(value) && Math.abs(value) < 1.0E15D) {
            return Long.toString((long) value);
        }
        return String.format(Locale.ROOT, "%.2f", value);
    }

    private static Component join(List<Component> parts) {
        if (parts.isEmpty()) {
            return Component.literal("?");
        }
        MutableComponent joined = Component.empty();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) {
                joined.append(Component.translatable("folkways.farm.card.separator"));
            }
            joined.append(parts.get(i));
        }
        return joined;
    }
}
