package io.github.izakyl.folkways.vanilla.mine;

import io.github.izakyl.folkways.core.building.api.BuildingCondition;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.BuildingMetrics;
import io.github.izakyl.folkways.core.building.api.BuildingProfile;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.vanilla.output.FacilityCardSummary;
import io.github.izakyl.folkways.vanilla.output.FacilityCardTags;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** Renders the mine card states with the current and required values of every unmet condition. */
final class MineCardLines {

    private static final Set<String> KNOWN_METRICS = Set.of("mine_cells", "storage_blocks", "wood_cells",
        "wood_ratio", "mechanical_cells", "mechanical_ratio", "roofed_cells", "roof_cover_ratio",
        "sky_exposure_ratio", "mine_layers", "shaft_depth", "open_levels", "accessible_layers",
        "access_cells", "rock_face_cells", "open_rock_cells", "exposed_veins", "ore_storage", "ore_markers",
        "wood_support_density", "wood_support_blocks", "wood_beams", "support_blocks", "light_level",
        "machine_power", "machine_transmission", "machine_actuators", "machine_work_area",
        "mechanical_capacity", "craft_stations", "fuel_sources", "workstations", "signs_or_lamps",
        "lamp_run");

    private enum Truth {
        TRUE,
        FALSE,
        UNKNOWN
    }

    private record Outcome(Truth truth, List<Component> failures) {
        static final Outcome YES = new Outcome(Truth.TRUE, List.of());
    }

    private MineCardLines() {
    }

    static List<Line> lines(BuildingProfile profile, BuildingEvaluation evaluation, BuildingMetrics metrics,
            int grade) {
        List<Line> lines = new ArrayList<>();
        lines.add(Line.text(Component.translatable("folkways.mine.card.grade", grade)));
        BuildingEvaluation.Axis style = evaluation.style();
        switch (style.status()) {
            case MATCHED -> {
                String matched = style.matched().orElseThrow();
                lines.add(Line.text(Component.translatable("folkways.mine.card.style_active", name(profile, matched))));
            }
            case UNDETERMINED -> lines.add(Line.text(Component.translatable("folkways.mine.card.style_undetermined")));
            case CONFLICT -> {
                List<Component> candidates = style.candidates().stream()
                    .map(id -> name(profile, id)).toList();
                lines.add(Line.text(Component.translatable("folkways.mine.card.style_conflict", join(candidates))));
            }
        }
        for (BuildingProfile.Root root : profile.styles()) {
            Component label = name(profile, root.id());
            if (style.status() == BuildingEvaluation.AxisStatus.MATCHED
                    && style.matched().map(root.id()::equals).orElse(false)) {
                lines.add(Line.text(Component.translatable("folkways.mine.card.root_active", label)));
            } else if (style.status() == BuildingEvaluation.AxisStatus.CONFLICT
                    && style.candidates().contains(root.id())) {
                lines.add(Line.text(Component.translatable("folkways.mine.card.root_conflict", label)));
            } else {
                List<Component> failures = failures(root.when(), metrics);
                if (failures.isEmpty()) {
                    lines.add(Line.text(Component.translatable("folkways.mine.card.root_active", label)));
                } else {
                    lines.add(Line.text(Component.translatable("folkways.mine.card.root_failed", label,
                        join(failures))));
                }
            }
        }
        BuildingEvaluation.Axis mode = evaluation.mode().orElse(null);
        if (mode != null) {
            switch (mode.status()) {
                case MATCHED -> {
                    String matched = mode.matched().orElseThrow();
                    lines.add(Line.text(Component.translatable("folkways.mine.card.mode_active",
                        name(profile, matched))));
                }
                case UNDETERMINED -> lines.add(Line.text(
                    Component.translatable("folkways.mine.card.mode_undetermined")));
                case CONFLICT -> {
                    List<Component> candidates = mode.candidates().stream()
                        .map(id -> name(profile, id)).toList();
                    lines.add(Line.text(Component.translatable("folkways.mine.card.mode_conflict",
                        join(candidates))));
                }
            }
            for (BuildingProfile.Root root : profile.modes()) {
                Component label = name(profile, root.id());
                if (mode.status() == BuildingEvaluation.AxisStatus.MATCHED
                        && mode.matched().map(root.id()::equals).orElse(false)) {
                    lines.add(Line.text(Component.translatable("folkways.mine.card.root_active", label)));
                } else if (mode.status() == BuildingEvaluation.AxisStatus.CONFLICT
                        && mode.candidates().contains(root.id())) {
                    lines.add(Line.text(Component.translatable("folkways.mine.card.root_conflict", label)));
                } else {
                    List<Component> failures = failures(root.when(), metrics);
                    if (failures.isEmpty()) {
                        lines.add(Line.text(Component.translatable("folkways.mine.card.root_active", label)));
                    } else {
                        lines.add(Line.text(Component.translatable("folkways.mine.card.root_failed", label,
                            join(failures))));
                    }
                }
            }
        }
        Set<String> matchedAxes = new java.util.LinkedHashSet<>();
        style.matched().ifPresent(matchedAxes::add);
        if (mode != null) {
            mode.matched().ifPresent(matchedAxes::add);
        }
        if (!matchedAxes.isEmpty()) {
            for (BuildingProfile.Node node : profile.nodes()) {
                if (!matchedAxes.contains(node.axisId())) {
                    continue;
                }
                evaluation.entry(node.id()).ifPresent(entry ->
                    lines.add(Line.text(entryLine(profile, entry, metrics, grade))));
            }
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
        lines.add(0, FacilityCardTags.chips(FacilityCardTags.Family.MINE, KNOWN_METRICS, profile, evaluation,
            metrics, grade));
        return List.copyOf(lines);
    }

    private static Component entryLine(BuildingProfile profile, BuildingEvaluation.EntryResult entry,
            BuildingMetrics metrics, int grade) {
        Component label = name(profile, entry.id());
        return switch (entry.status()) {
            case ACTIVE -> Component.translatable("folkways.mine.card.entry_active", label);
            case MECHANISM_NOT_READY -> Component.translatable("folkways.mine.card.entry_not_ready", label,
                Component.literal(String.join(", ", entry.missingMechanisms())));
            case GRADE_TOO_LOW -> Component.translatable("folkways.mine.card.entry_grade", label, grade,
                minGrade(profile, entry.id()));
            case PARENT_INACTIVE -> Component.translatable("folkways.mine.card.entry_parent", label,
                name(profile, parent(profile, entry.id())));
            case UNSATISFIED -> Component.translatable("folkways.mine.card.entry_unsatisfied", label,
                join(failures(condition(profile, entry.id()), metrics)));
            case OVER_LIMIT -> Component.translatable("folkways.mine.card.entry_over_limit", label);
            case AXIS_UNMATCHED -> Component.translatable("folkways.mine.card.entry_axis_unmatched", label);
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
                        "folkways.mine.card.condition", Component.literal("none"), Component.literal("1"),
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
                current = Component.translatable("folkways.mine.card.sampled", formatted, sample.samples(),
                    compare.minSample());
            } else {
                current = Component.literal(formatted);
            }
        }
        Component need = Component.translatable(operatorKey(compare.operator()),
            format(compare.metric(), compare.value()));
        return Component.translatable("folkways.mine.card.condition", label, current, need);
    }

    private static Component metricLabel(String metric) {
        return KNOWN_METRICS.contains(metric)
            ? Component.translatable("folkways.mine.metric." + metric)
            : Component.literal(metric);
    }

    private static String operatorKey(BuildingCondition.Operator operator) {
        return switch (operator) {
            case AT_LEAST -> "folkways.mine.op.at_least";
            case AT_MOST -> "folkways.mine.op.at_most";
            case ABOVE -> "folkways.mine.op.above";
            case BELOW -> "folkways.mine.op.below";
            case EQUALS -> "folkways.mine.op.equals";
        };
    }

    private static String format(String metric, double value) {
        if (metric.endsWith("_ratio") || metric.endsWith("_density") || metric.endsWith("_coverage")) {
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
                joined.append(Component.translatable("folkways.mine.card.separator"));
            }
            joined.append(parts.get(i));
        }
        return joined;
    }
}
