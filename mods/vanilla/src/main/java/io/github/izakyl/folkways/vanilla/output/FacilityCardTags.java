package io.github.izakyl.folkways.vanilla.output;

import io.github.izakyl.folkways.core.building.api.BuildingCondition;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.BuildingMetrics;
import io.github.izakyl.folkways.core.building.api.BuildingProfile;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.card.api.notice.Line.Chip;
import io.github.izakyl.folkways.core.card.api.notice.Line.Tone;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * The chips a building card reads by at a glance: its grade, the style (and mode) it stands in, the gaps that keep
 * a node or an entry from being met, and what is already active. It reads the same profile, evaluation and metrics
 * the detailed lines do, so a chip and its line never disagree; the detailed lines stay on the card unchanged.
 */
public final class FacilityCardTags {

    /** The family a card belongs to: the translation prefix its keys share. */
    public enum Family {
        FARM("folkways.farm"),
        PASTURE("folkways.pasture"),
        MINE("folkways.mine"),
        FORESTRY("folkways.forestry"),
        FISH("folkways.fish");

        private final String prefix;

        Family(String prefix) {
            this.prefix = prefix;
        }

        public String prefix() {
            return prefix;
        }
    }

    private enum Truth {
        TRUE,
        FALSE,
        UNKNOWN
    }

    private record Gap(Component title, Component description, Tone tone) {
    }

    private record Outcome(Truth truth, List<Component> failures, List<Gap> gaps) {
        static final Outcome YES = new Outcome(Truth.TRUE, List.of(), List.of());
    }

    private FacilityCardTags() {
    }

    /** The card's chip row as a first line, ahead of its detailed lines. */
    public static Line chips(Family family, Set<String> knownMetrics, BuildingProfile profile,
            BuildingEvaluation evaluation, BuildingMetrics metrics, int grade) {
        String prefix = family.prefix();
        List<Chip> lead = new ArrayList<>();
        List<Chip> gaps = new ArrayList<>();
        List<Chip> unmet = new ArrayList<>();
        List<Chip> active = new ArrayList<>();
        lead.add(new Chip(Component.translatable(prefix + ".card.grade", grade), Component.empty(), Tone.NEUTRAL));

        axis(prefix, "style", knownMetrics, profile, evaluation.style(), profile.styles(), metrics, lead, gaps, unmet, active);
        BuildingEvaluation.Axis mode = evaluation.mode().orElse(null);
        if (mode != null) {
            axis(prefix, "mode", knownMetrics, profile, mode, profile.modes(), metrics, lead, gaps, unmet, active);
        }

        Set<String> matchedAxes = new LinkedHashSet<>();
        evaluation.style().matched().ifPresent(matchedAxes::add);
        if (mode != null) {
            mode.matched().ifPresent(matchedAxes::add);
        }
        if (!matchedAxes.isEmpty()) {
            for (BuildingProfile.Node node : profile.nodes()) {
                if (!matchedAxes.contains(node.axisId())) {
                    continue;
                }
                evaluation.entry(node.id()).ifPresent(entry ->
                    entry(prefix, knownMetrics, profile, entry, metrics, grade, gaps, unmet, active));
            }
        }
        for (BuildingProfile.Craft craft : profile.craft()) {
            evaluation.entry(craft.id()).ifPresent(entry ->
                entry(prefix, knownMetrics, profile, entry, metrics, grade, gaps, unmet, active));
        }
        for (BuildingProfile.Beauty beauty : profile.beauty()) {
            evaluation.entry(beauty.id()).ifPresent(entry ->
                entry(prefix, knownMetrics, profile, entry, metrics, grade, gaps, unmet, active));
        }

        List<Chip> chips = new ArrayList<>();
        chips.addAll(lead);
        chips.addAll(gaps);
        chips.addAll(unmet);
        chips.addAll(active);
        return Line.chips(chips);
    }

    private static void axis(String prefix, String kind, Set<String> knownMetrics, BuildingProfile profile,
            BuildingEvaluation.Axis axis, List<BuildingProfile.Root> roots, BuildingMetrics metrics,
            List<Chip> lead, List<Chip> gaps, List<Chip> unmet, List<Chip> active) {
        String card = prefix + ".card." + kind + "_";
        switch (axis.status()) {
            case MATCHED -> {
                String matched = axis.matched().orElseThrow();
                Component words = Component.translatable(card + "active", name(profile, matched));
                lead.add(new Chip(words, words, Tone.GOOD));
            }
            case UNDETERMINED -> {
                Component words = Component.translatable(card + "undetermined");
                lead.add(new Chip(words, words, Tone.BUSY));
            }
            case CONFLICT -> {
                List<Component> candidates = axis.candidates().stream().map(id -> name(profile, id)).toList();
                Component words = Component.translatable(card + "conflict", join(prefix, candidates));
                lead.add(new Chip(words, words, Tone.BAD));
            }
        }
        for (BuildingProfile.Root root : roots) {
            Component label = name(profile, root.id());
            boolean matched = axis.status() == BuildingEvaluation.AxisStatus.MATCHED
                && axis.matched().map(root.id()::equals).orElse(false);
            boolean conflict = axis.status() == BuildingEvaluation.AxisStatus.CONFLICT
                && axis.candidates().contains(root.id());
            if (matched) {
                continue;
            }
            if (conflict) {
                Component detail = Component.translatable(prefix + ".card.root_conflict", label);
                unmet.add(new Chip(Component.translatable("folkways.card.chip.unmet", label), detail, Tone.BAD));
                continue;
            }
            Outcome outcome = evaluate(prefix, knownMetrics, root.when(), metrics);
            if (outcome.truth() == Truth.TRUE) {
                Component detail = Component.translatable(prefix + ".card.root_active", label);
                active.add(new Chip(Component.translatable("folkways.card.chip.active", label), detail, Tone.GOOD));
            } else {
                addGaps(gaps, outcome.gaps());
                Component detail = Component.translatable(prefix + ".card.root_failed", label,
                    join(prefix, outcome.failures()));
                unmet.add(new Chip(Component.translatable("folkways.card.chip.unmet", label), detail, Tone.BAD));
            }
        }
    }

    private static void entry(String prefix, Set<String> knownMetrics, BuildingProfile profile,
            BuildingEvaluation.EntryResult entry, BuildingMetrics metrics, int grade, List<Chip> gaps,
            List<Chip> unmet, List<Chip> active) {
        Component label = name(profile, entry.id());
        switch (entry.status()) {
            case ACTIVE -> {
                Component detail = Component.translatable(prefix + ".card.entry_active", label);
                active.add(new Chip(Component.translatable("folkways.card.chip.active", label), detail, Tone.GOOD));
            }
            case MECHANISM_NOT_READY -> {
                Component detail = Component.translatable(prefix + ".card.entry_not_ready", label,
                    Component.literal(String.join(", ", entry.missingMechanisms())));
                unmet.add(new Chip(Component.translatable("folkways.card.chip.busy", label), detail, Tone.BUSY));
            }
            case GRADE_TOO_LOW -> {
                Component detail = Component.translatable(prefix + ".card.entry_grade", label, grade,
                    minGrade(profile, entry.id()));
                unmet.add(new Chip(Component.translatable("folkways.card.chip.busy", label), detail, Tone.BUSY));
            }
            case PARENT_INACTIVE -> {
                Component detail = Component.translatable(prefix + ".card.entry_parent", label,
                    name(profile, parent(profile, entry.id())));
                unmet.add(new Chip(Component.translatable("folkways.card.chip.busy", label), detail, Tone.BUSY));
            }
            case UNSATISFIED -> {
                Outcome outcome = evaluate(prefix, knownMetrics, condition(profile, entry.id()), metrics);
                addGaps(gaps, outcome.gaps());
                Component detail = Component.translatable(prefix + ".card.entry_unsatisfied", label,
                    join(prefix, outcome.failures()));
                unmet.add(new Chip(Component.translatable("folkways.card.chip.unmet", label), detail, Tone.BAD));
            }
            case OVER_LIMIT -> {
                Component detail = Component.translatable(prefix + ".card.entry_over_limit", label);
                unmet.add(new Chip(Component.translatable("folkways.card.chip.unmet", label), detail, Tone.BAD));
            }
            case AXIS_UNMATCHED -> {
                Component detail = prefix.equals("folkways.mine") || prefix.equals("folkways.fish")
                    ? Component.translatable(prefix + ".card.entry_axis_unmatched", label)
                    : Component.translatable(prefix + ".card.entry_unsatisfied", label, Component.literal("?"));
                unmet.add(new Chip(Component.translatable("folkways.card.chip.busy", label), detail, Tone.BUSY));
            }
        }
    }

    private static void addGaps(List<Chip> chips, List<Gap> gaps) {
        for (Gap gap : gaps) {
            chips.add(new Chip(gap.title(), gap.description(), gap.tone()));
        }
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

    private static Component name(BuildingProfile profile, String id) {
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

    private static Outcome evaluate(String prefix, Set<String> knownMetrics, BuildingCondition condition,
            BuildingMetrics metrics) {
        if (condition instanceof BuildingCondition.All all) {
            List<Component> failures = new ArrayList<>();
            List<Gap> gaps = new ArrayList<>();
            boolean failed = false;
            boolean unknown = false;
            for (BuildingCondition child : all.conditions()) {
                Outcome outcome = evaluate(prefix, knownMetrics, child, metrics);
                if (outcome.truth() == Truth.FALSE) {
                    failed = true;
                    failures.addAll(outcome.failures());
                    gaps.addAll(outcome.gaps());
                } else if (outcome.truth() == Truth.UNKNOWN) {
                    unknown = true;
                    failures.addAll(outcome.failures());
                    gaps.addAll(outcome.gaps());
                }
            }
            if (failed) {
                return new Outcome(Truth.FALSE, List.copyOf(failures), List.copyOf(gaps));
            }
            if (unknown) {
                return new Outcome(Truth.UNKNOWN, List.copyOf(failures), List.copyOf(gaps));
            }
            return Outcome.YES;
        }
        if (condition instanceof BuildingCondition.Any any) {
            List<Component> failures = new ArrayList<>();
            List<Gap> gaps = new ArrayList<>();
            boolean unknown = false;
            for (BuildingCondition child : any.conditions()) {
                Outcome outcome = evaluate(prefix, knownMetrics, child, metrics);
                if (outcome.truth() == Truth.TRUE) {
                    return Outcome.YES;
                }
                if (outcome.truth() == Truth.UNKNOWN) {
                    unknown = true;
                }
                failures.addAll(outcome.failures());
                gaps.addAll(outcome.gaps());
            }
            return new Outcome(unknown ? Truth.UNKNOWN : Truth.FALSE, List.copyOf(failures), List.copyOf(gaps));
        }
        if (condition instanceof BuildingCondition.None none) {
            List<Component> failures = new ArrayList<>();
            List<Gap> gaps = new ArrayList<>();
            boolean unknown = false;
            for (BuildingCondition child : none.conditions()) {
                Outcome outcome = evaluate(prefix, knownMetrics, child, metrics);
                if (outcome.truth() == Truth.TRUE) {
                    Component label = Component.literal("none");
                    Component current = Component.literal("1");
                    Component need = Component.literal("0");
                    Component detail = Component.translatable(prefix + ".card.condition", label, current, need);
                    Component title = Component.translatable("folkways.card.chip.gap", label, current, need);
                    return new Outcome(Truth.FALSE, List.of(detail), List.of(new Gap(title, detail, Tone.BAD)));
                }
                if (outcome.truth() == Truth.UNKNOWN) {
                    unknown = true;
                    failures.addAll(outcome.failures());
                    gaps.addAll(outcome.gaps());
                }
            }
            return unknown ? new Outcome(Truth.UNKNOWN, List.copyOf(failures), List.copyOf(gaps)) : Outcome.YES;
        }
        BuildingCondition.Compare compare = (BuildingCondition.Compare) condition;
        Optional<BuildingMetrics.Sample> found = compare.scope() == BuildingCondition.ConditionScope.LINKED
            ? Optional.empty() : metrics.of(compare.metric());
        Component label = knownMetrics.contains(compare.metric())
            ? Component.translatable(prefix + ".metric." + compare.metric())
            : Component.literal(compare.metric());
        Component need = Component.translatable(operatorKey(prefix, compare.operator()),
            format(compare.metric(), compare.value()));
        Component plainCurrent = found.isEmpty() ? Component.literal("?")
            : Component.literal(format(compare.metric(), found.get().value()));
        Component current;
        if (found.isEmpty()) {
            current = Component.literal("?");
        } else {
            BuildingMetrics.Sample sample = found.get();
            String formatted = format(compare.metric(), sample.value());
            if (compare.minSample() > 0 && sample.samples() < compare.minSample()) {
                current = Component.translatable(prefix + ".card.sampled", formatted, sample.samples(),
                    compare.minSample());
            } else {
                current = Component.literal(formatted);
            }
        }
        Component detail = Component.translatable(prefix + ".card.condition", label, current, need);
        Component title = Component.translatable("folkways.card.chip.gap", label, plainCurrent, need);
        if (found.isEmpty()) {
            return new Outcome(Truth.UNKNOWN, List.of(detail), List.of(new Gap(title, detail, Tone.BUSY)));
        }
        BuildingMetrics.Sample sample = found.get();
        if (compare.minSample() > 0 && sample.samples() < compare.minSample()) {
            return new Outcome(Truth.UNKNOWN, List.of(detail), List.of(new Gap(title, detail, Tone.BUSY)));
        }
        boolean holds = switch (compare.operator()) {
            case AT_LEAST -> sample.value() >= compare.value();
            case AT_MOST -> sample.value() <= compare.value();
            case ABOVE -> sample.value() > compare.value();
            case BELOW -> sample.value() < compare.value();
            case EQUALS -> Math.abs(sample.value() - compare.value()) <= 1.0E-9D;
        };
        return holds ? Outcome.YES
            : new Outcome(Truth.FALSE, List.of(detail), List.of(new Gap(title, detail, Tone.BAD)));
    }

    private static String operatorKey(String prefix, BuildingCondition.Operator operator) {
        return prefix + ".op." + switch (operator) {
            case AT_LEAST -> "at_least";
            case AT_MOST -> "at_most";
            case ABOVE -> "above";
            case BELOW -> "below";
            case EQUALS -> "equals";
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

    private static Component join(String prefix, List<Component> parts) {
        if (parts.isEmpty()) {
            return Component.literal("?");
        }
        MutableComponent joined = Component.empty();
        for (int index = 0; index < parts.size(); index++) {
            if (index > 0) {
                joined.append(Component.translatable(prefix + ".card.separator"));
            }
            joined.append(parts.get(index));
        }
        return joined;
    }
}
