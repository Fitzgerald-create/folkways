package io.github.izakyl.folkways.core.building.api;

import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;

/** Evaluates the four building layers against a metric snapshot. It applies no game effects. */
public final class BuildingEvaluator {

    public static final String UNKNOWN_METRIC = "unknown_metric";
    public static final String INSUFFICIENT_SAMPLE = "insufficient_sample";
    public static final String CONDITION_NOT_MET = "condition_not_met";
    public static final String MISSING_MECHANISM = "missing_mechanism";
    public static final String LIMIT_EXCEEDED = "limit_exceeded";
    private static final double EQUALS_TOLERANCE = 1e-9D;

    private enum Truth {
        TRUE,
        FALSE,
        UNKNOWN
    }

    private record Outcome(Truth truth, List<BuildingEvaluation.Failure> failures) {
        static Outcome yes() {
            return new Outcome(Truth.TRUE, List.of());
        }

        static Outcome no(List<BuildingEvaluation.Failure> failures) {
            return new Outcome(Truth.FALSE, List.copyOf(failures));
        }

        static Outcome unknown(List<BuildingEvaluation.Failure> failures) {
            return new Outcome(Truth.UNKNOWN, List.copyOf(failures));
        }

        boolean satisfied() {
            return truth == Truth.TRUE;
        }
    }

    private record Staged(BuildingEvaluation.EntryStatus status, List<String> missingMechanisms,
            List<BuildingEvaluation.Failure> failures) {
    }

    private BuildingEvaluator() {
    }

    public static BuildingEvaluation evaluate(BuildingProfile profile, BuildingInput input) {
        Objects.requireNonNull(profile, "profile");
        Objects.requireNonNull(input, "input");
        List<BuildingEvaluation.Diagnostic> diagnostics = new ArrayList<>();
        BuildingEvaluation.Axis style = evaluateAxis(profile, input, "style", profile.styles(), diagnostics);
        Optional<BuildingEvaluation.Axis> mode = profile.modes().isEmpty()
            ? Optional.empty()
            : Optional.of(evaluateAxis(profile, input, "mode", profile.modes(), diagnostics));
        String matchedStyle = style.matched().orElse(null);
        String matchedMode = mode.flatMap(BuildingEvaluation.Axis::matched).orElse(null);

        Map<String, BuildingProfile.Node> nodesById = new LinkedHashMap<>();
        for (BuildingProfile.Node node : profile.nodes()) {
            nodesById.put(node.id(), node);
        }
        Map<String, BuildingEvaluation.EntryResult> nodeResults = new HashMap<>();
        for (BuildingProfile.Node node : profile.nodes()) {
            nodeResult(node, nodesById, matchedStyle, matchedMode, input, nodeResults, diagnostics);
        }

        StagedCraft craft = stageCraft(profile, input, diagnostics);
        StagedBeauty beauty = stageBeauty(profile, input, diagnostics);

        List<BuildingEvaluation.EntryResult> entries = new ArrayList<>();
        List<BuildingEvaluation.Contribution> contributions = new ArrayList<>();
        rootEffects(profile.styles(), style, BuildingEvaluation.Layer.STYLE, contributions);
        mode.ifPresent(active -> rootEffects(profile.modes(), active, BuildingEvaluation.Layer.MODE, contributions));
        for (BuildingProfile.Node node : profile.nodes()) {
            BuildingEvaluation.EntryResult result = nodeResults.get(node.id());
            entries.add(result);
            BuildingEvaluation.Layer layer = evaluationLayer(node);
            if (result.status() == BuildingEvaluation.EntryStatus.ACTIVE) {
                for (BuildingEffect effect : result.effects()) {
                    contributions.add(new BuildingEvaluation.Contribution(node.id(), layer, effect));
                }
            }
        }
        for (BuildingProfile.Craft entry : profile.craft()) {
            Staged staged = craft.results().get(entry.id());
            boolean active = staged.status() == BuildingEvaluation.EntryStatus.ACTIVE;
            List<BuildingEffect> effects = active ? entry.effects() : List.of();
            entries.add(new BuildingEvaluation.EntryResult(entry.id(), BuildingEvaluation.Layer.CRAFT, staged.status(),
                staged.missingMechanisms(), staged.failures(), effects, 0.0D));
            if (active) {
                for (BuildingEffect effect : effects) {
                    contributions.add(new BuildingEvaluation.Contribution(entry.id(),
                        BuildingEvaluation.Layer.CRAFT, effect));
                }
            }
        }
        double scenery = 0.0D;
        for (BuildingProfile.Beauty entry : profile.beauty()) {
            Staged staged = beauty.results().get(entry.id());
            boolean active = staged.status() == BuildingEvaluation.EntryStatus.ACTIVE;
            List<BuildingEffect> effects = active ? entry.effects() : List.of();
            double entryScenery = active ? entry.scenery() : 0.0D;
            scenery += entryScenery;
            entries.add(new BuildingEvaluation.EntryResult(entry.id(), BuildingEvaluation.Layer.BEAUTY,
                staged.status(), staged.missingMechanisms(), staged.failures(), effects, entryScenery));
            if (active) {
                for (BuildingEffect effect : effects) {
                    contributions.add(new BuildingEvaluation.Contribution(entry.id(),
                        BuildingEvaluation.Layer.BEAUTY, effect));
                }
            }
        }

        return new BuildingEvaluation(profile.id(), profile.facility(), profile.variant(), input.grade(), style, mode,
            craft.active(), beauty.active(), scenery, entries, contributions, diagnostics);
    }

    private static void rootEffects(List<BuildingProfile.Root> roots, BuildingEvaluation.Axis axis,
            BuildingEvaluation.Layer layer, List<BuildingEvaluation.Contribution> contributions) {
        if (axis.status() != BuildingEvaluation.AxisStatus.MATCHED) {
            return;
        }
        String matched = axis.matched().orElse(null);
        if (matched == null) {
            return;
        }
        for (BuildingProfile.Root root : roots) {
            if (!root.id().equals(matched)) {
                continue;
            }
            for (BuildingEffect effect : root.effects()) {
                contributions.add(new BuildingEvaluation.Contribution(root.id(), layer, effect));
            }
        }
    }

    /** Evaluates only the style axis and its STYLE-layer nodes for one subarea; no mode, AREA, craft or beauty. */
    public static BuildingEvaluation evaluateSubarea(BuildingProfile profile, BuildingInput input) {
        Objects.requireNonNull(profile, "profile");
        Objects.requireNonNull(input, "input");
        List<BuildingEvaluation.Diagnostic> diagnostics = new ArrayList<>();
        BuildingEvaluation.Axis style = evaluateAxis(profile, input, "style", profile.styles(), diagnostics);
        Optional<BuildingEvaluation.Axis> mode = Optional.empty();
        String matchedStyle = style.matched().orElse(null);

        Map<String, BuildingProfile.Node> nodesById = new LinkedHashMap<>();
        for (BuildingProfile.Node node : profile.nodes()) {
            nodesById.put(node.id(), node);
        }
        Map<String, BuildingEvaluation.EntryResult> nodeResults = new HashMap<>();
        List<BuildingEvaluation.EntryResult> entries = new ArrayList<>();
        List<BuildingEvaluation.Contribution> contributions = new ArrayList<>();
        rootEffects(profile.styles(), style, BuildingEvaluation.Layer.STYLE, contributions);
        for (BuildingProfile.Node node : profile.nodes()) {
            if (node.layer() != BuildingProfile.Node.Layer.STYLE) {
                continue;
            }
            BuildingEvaluation.EntryResult result = nodeResult(node, nodesById, matchedStyle, null, input,
                nodeResults, diagnostics);
            entries.add(result);
            if (result.status() == BuildingEvaluation.EntryStatus.ACTIVE) {
                for (BuildingEffect effect : result.effects()) {
                    contributions.add(new BuildingEvaluation.Contribution(node.id(),
                        BuildingEvaluation.Layer.STYLE, effect));
                }
            }
        }
        return new BuildingEvaluation(profile.id(), profile.facility(), profile.variant(), input.grade(), style, mode,
            List.of(), List.of(), 0.0D, entries, contributions, diagnostics);
    }

    private static BuildingEvaluation.Layer evaluationLayer(BuildingProfile.Node node) {
        return switch (node.layer()) {
            case STYLE -> BuildingEvaluation.Layer.STYLE;
            case MODE -> BuildingEvaluation.Layer.MODE;
            case AREA -> BuildingEvaluation.Layer.AREA;
        };
    }

    private record StagedCraft(Map<String, Staged> results, List<String> active) {
    }

    private record StagedBeauty(Map<String, Staged> results, List<String> active) {
    }

    private static StagedCraft stageCraft(BuildingProfile profile, BuildingInput input,
            List<BuildingEvaluation.Diagnostic> diagnostics) {
        Map<String, Staged> staged = new LinkedHashMap<>();
        List<String> ready = new ArrayList<>();
        for (BuildingProfile.Craft entry : profile.craft()) {
            Staged result = stage(entry.id(), entry.when(), entry.minGrade(), entry.requiresMechanism(),
                input, diagnostics);
            staged.put(entry.id(), result);
            if (result.status() == BuildingEvaluation.EntryStatus.ACTIVE) {
                ready.add(entry.id());
            }
        }
        return selectSlots(effectiveSlots(profile, profile.craftSlots()), "craft", ready, staged, diagnostics);
    }

    private static StagedBeauty stageBeauty(BuildingProfile profile, BuildingInput input,
            List<BuildingEvaluation.Diagnostic> diagnostics) {
        Map<String, Staged> staged = new LinkedHashMap<>();
        List<String> ready = new ArrayList<>();
        for (BuildingProfile.Beauty entry : profile.beauty()) {
            Staged result = stage(entry.id(), entry.when(), entry.minGrade(), entry.requiresMechanism(),
                input, diagnostics);
            staged.put(entry.id(), result);
            if (result.status() == BuildingEvaluation.EntryStatus.ACTIVE) {
                ready.add(entry.id());
            }
        }
        Map<String, Staged> selected = new LinkedHashMap<>(staged);
        List<String> active = new ArrayList<>();
        int slots = effectiveSlots(profile, profile.beautySlots());
        for (String id : ready) {
            if (active.size() < slots) {
                active.add(id);
            } else {
                selected.put(id, new Staged(BuildingEvaluation.EntryStatus.OVER_LIMIT, List.of(), List.of()));
                diagnostics.add(new BuildingEvaluation.Diagnostic(LIMIT_EXCEEDED, id,
                    "beauty entry '" + id + "' exceeds the " + slots + " configured slots"));
            }
        }
        return new StagedBeauty(selected, active);
    }

    /** Schema 2 reads a slot count of zero as unlimited; schema 1 keeps its literal count. */
    private static int effectiveSlots(BuildingProfile profile, int declared) {
        return profile.schemaVersion() >= 2 && declared <= 0 ? Integer.MAX_VALUE : declared;
    }

    private static StagedCraft selectSlots(int slots, String kind, List<String> ready, Map<String, Staged> staged,
            List<BuildingEvaluation.Diagnostic> diagnostics) {
        Map<String, Staged> selected = new LinkedHashMap<>(staged);
        List<String> active = new ArrayList<>();
        for (String id : ready) {
            if (active.size() < slots) {
                active.add(id);
            } else {
                selected.put(id, new Staged(BuildingEvaluation.EntryStatus.OVER_LIMIT, List.of(), List.of()));
                diagnostics.add(new BuildingEvaluation.Diagnostic(LIMIT_EXCEEDED, id,
                    kind + " entry '" + id + "' exceeds the " + slots + " configured slots"));
            }
        }
        return new StagedCraft(selected, active);
    }

    private static Staged stage(String id, BuildingCondition when, int minGrade, List<String> requiresMechanism,
            BuildingInput input, List<BuildingEvaluation.Diagnostic> diagnostics) {
        if (input.grade() < minGrade) {
            return new Staged(BuildingEvaluation.EntryStatus.GRADE_TOO_LOW, List.of(), List.of());
        }
        Outcome outcome = evaluateCondition(when, input);
        if (!outcome.satisfied()) {
            for (BuildingEvaluation.Failure failure : outcome.failures()) {
                diagnostics.add(new BuildingEvaluation.Diagnostic(failure.reason(), id,
                    "entry '" + id + "': " + failure.detail()));
            }
            return new Staged(BuildingEvaluation.EntryStatus.UNSATISFIED, List.of(), outcome.failures());
        }
        List<String> missing = missingMechanisms(requiresMechanism, input.mechanisms());
        if (!missing.isEmpty()) {
            diagnostics.add(new BuildingEvaluation.Diagnostic(MISSING_MECHANISM, id,
                "entry '" + id + "' waits for mechanisms " + String.join(", ", missing)));
            return new Staged(BuildingEvaluation.EntryStatus.MECHANISM_NOT_READY, missing, List.of());
        }
        return new Staged(BuildingEvaluation.EntryStatus.ACTIVE, List.of(), List.of());
    }

    private static BuildingEvaluation.EntryResult nodeResult(BuildingProfile.Node node,
            Map<String, BuildingProfile.Node> nodesById, String matchedStyle, String matchedMode, BuildingInput input,
            Map<String, BuildingEvaluation.EntryResult> cache,
            List<BuildingEvaluation.Diagnostic> diagnostics) {
        BuildingEvaluation.EntryResult cached = cache.get(node.id());
        if (cached != null) {
            return cached;
        }
        BuildingEvaluation.Layer layer = evaluationLayer(node);
        String matchedAxis = switch (node.layer()) {
            case STYLE -> matchedStyle;
            case MODE -> matchedMode;
            case AREA -> null;
        };
        boolean axisMatched = node.layer() == BuildingProfile.Node.Layer.AREA
            || node.axisId().equals(matchedAxis);
        BuildingEvaluation.EntryResult result;
        if (!axisMatched) {
            result = new BuildingEvaluation.EntryResult(node.id(), layer,
                BuildingEvaluation.EntryStatus.AXIS_UNMATCHED, List.of(), List.of(), List.of(), 0.0D);
        } else if (input.grade() < node.minGrade()) {
            result = new BuildingEvaluation.EntryResult(node.id(), layer,
                BuildingEvaluation.EntryStatus.GRADE_TOO_LOW, List.of(), List.of(), List.of(), 0.0D);
        } else {
            List<String> parentIds = node.parents();
            boolean parentActive = true;
            if (parentIds.isEmpty()) {
                parentActive = true;
            } else {
                for (String parentId : parentIds) {
                    if (parentId.equals(node.axisId())) {
                        continue;
                    }
                    BuildingProfile.Node parent = nodesById.get(parentId);
                    if (parent == null || nodeResult(parent, nodesById, matchedStyle, matchedMode, input, cache,
                            diagnostics).status() != BuildingEvaluation.EntryStatus.ACTIVE) {
                        parentActive = false;
                        break;
                    }
                }
            }
            if (!parentActive) {
                result = new BuildingEvaluation.EntryResult(node.id(), layer,
                    BuildingEvaluation.EntryStatus.PARENT_INACTIVE, List.of(), List.of(), List.of(), 0.0D);
            } else {
                Outcome outcome = evaluateCondition(node.condition(), input);
                if (!outcome.satisfied()) {
                    for (BuildingEvaluation.Failure failure : outcome.failures()) {
                        diagnostics.add(new BuildingEvaluation.Diagnostic(failure.reason(), node.id(),
                            "entry '" + node.id() + "': " + failure.detail()));
                    }
                    result = new BuildingEvaluation.EntryResult(node.id(), layer,
                        BuildingEvaluation.EntryStatus.UNSATISFIED, List.of(), outcome.failures(), List.of(), 0.0D);
                } else {
                    List<String> missing = missingMechanisms(node.requiresMechanism(), input.mechanisms());
                    if (!missing.isEmpty()) {
                        diagnostics.add(new BuildingEvaluation.Diagnostic(MISSING_MECHANISM, node.id(),
                            "entry '" + node.id() + "' waits for mechanisms " + String.join(", ", missing)));
                        result = new BuildingEvaluation.EntryResult(node.id(), layer,
                            BuildingEvaluation.EntryStatus.MECHANISM_NOT_READY, missing, List.of(), List.of(), 0.0D);
                    } else {
                        result = new BuildingEvaluation.EntryResult(node.id(), layer,
                            BuildingEvaluation.EntryStatus.ACTIVE, List.of(), List.of(), node.effects(), 0.0D);
                    }
                }
            }
        }
        cache.put(node.id(), result);
        return result;
    }

    private static BuildingEvaluation.Axis evaluateAxis(BuildingProfile profile, BuildingInput input, String axisName,
            List<BuildingProfile.Root> roots, List<BuildingEvaluation.Diagnostic> diagnostics) {
        List<String> candidates = new ArrayList<>();
        for (BuildingProfile.Root root : roots) {
            Outcome outcome = evaluateCondition(root.when(), input);
            if (outcome.satisfied()) {
                candidates.add(root.id());
            } else {
                for (BuildingEvaluation.Failure failure : outcome.failures()) {
                    diagnostics.add(new BuildingEvaluation.Diagnostic(failure.reason(), root.id(),
                        axisName + " root '" + root.id() + "': " + failure.detail()));
                }
            }
        }
        if (candidates.isEmpty()) {
            return new BuildingEvaluation.Axis(BuildingEvaluation.AxisStatus.UNDETERMINED, Optional.empty(), List.of());
        }
        if (candidates.size() == 1) {
            return new BuildingEvaluation.Axis(BuildingEvaluation.AxisStatus.MATCHED,
                Optional.of(candidates.get(0)), candidates);
        }
        LogUtils.getLogger().warn("Building profile {} has conflicting {} roots {}; no {} effects apply",
            profile.id(), axisName, candidates, axisName);
        diagnostics.add(new BuildingEvaluation.Diagnostic(axisName + "_conflict", "",
            "conflicting " + axisName + " roots: " + String.join(", ", candidates)));
        return new BuildingEvaluation.Axis(BuildingEvaluation.AxisStatus.CONFLICT, Optional.empty(), candidates);
    }

    private static List<String> missingMechanisms(List<String> required, Set<String> available) {
        if (required.isEmpty()) {
            return List.of();
        }
        List<String> missing = new ArrayList<>();
        for (String mechanism : required) {
            if (!available.contains(mechanism)) {
                missing.add(mechanism);
            }
        }
        return List.copyOf(missing);
    }

    private static Outcome evaluateCondition(BuildingCondition condition, BuildingInput input) {
        if (condition instanceof BuildingCondition.Compare compare) {
            BuildingMetrics metrics = compare.scope() == BuildingCondition.ConditionScope.LINKED
                ? input.linked() : input.self();
            String scopeName = compare.scope().name().toLowerCase(java.util.Locale.ROOT);
            Optional<BuildingMetrics.Sample> found = metrics.of(compare.metric());
            if (found.isEmpty()) {
                return Outcome.unknown(List.of(new BuildingEvaluation.Failure(compare.metric(), scopeName,
                    UNKNOWN_METRIC, "unknown metric '" + compare.metric() + "' in " + scopeName + " metrics")));
            }
            BuildingMetrics.Sample sample = found.get();
            if (compare.minSample() > 0 && sample.samples() < compare.minSample()) {
                return Outcome.unknown(List.of(new BuildingEvaluation.Failure(compare.metric(), scopeName,
                    INSUFFICIENT_SAMPLE, "metric '" + compare.metric() + "' has " + sample.samples()
                        + " samples; needs at least " + compare.minSample())));
            }
            boolean holds = switch (compare.operator()) {
                case AT_LEAST -> sample.value() >= compare.value();
                case AT_MOST -> sample.value() <= compare.value();
                case ABOVE -> sample.value() > compare.value();
                case BELOW -> sample.value() < compare.value();
                case EQUALS -> Math.abs(sample.value() - compare.value()) <= EQUALS_TOLERANCE;
            };
            if (holds) {
                return Outcome.yes();
            }
            return Outcome.no(List.of(new BuildingEvaluation.Failure(compare.metric(), scopeName, CONDITION_NOT_MET,
                compare.metric() + " is " + sample.value() + ", needs " + describe(compare))));
        }
        if (condition instanceof BuildingCondition.All all) {
            List<BuildingEvaluation.Failure> failures = new ArrayList<>();
            Truth result = Truth.TRUE;
            for (BuildingCondition child : all.conditions()) {
                Outcome outcome = evaluateCondition(child, input);
                failures.addAll(outcome.failures());
                if (outcome.truth() == Truth.FALSE) {
                    result = Truth.FALSE;
                } else if (outcome.truth() == Truth.UNKNOWN && result == Truth.TRUE) {
                    result = Truth.UNKNOWN;
                }
            }
            if (result == Truth.TRUE) {
                return Outcome.yes();
            }
            return result == Truth.FALSE ? Outcome.no(failures) : Outcome.unknown(failures);
        }
        if (condition instanceof BuildingCondition.Any any) {
            List<BuildingEvaluation.Failure> failures = new ArrayList<>();
            boolean anyUnknown = false;
            for (BuildingCondition child : any.conditions()) {
                Outcome outcome = evaluateCondition(child, input);
                if (outcome.truth() == Truth.TRUE) {
                    return Outcome.yes();
                }
                if (outcome.truth() == Truth.UNKNOWN) {
                    anyUnknown = true;
                }
                failures.addAll(outcome.failures());
            }
            return anyUnknown ? Outcome.unknown(failures) : Outcome.no(failures);
        }
        if (condition instanceof BuildingCondition.None none) {
            List<BuildingEvaluation.Failure> failures = new ArrayList<>();
            boolean anyUnknown = false;
            for (BuildingCondition child : none.conditions()) {
                Outcome outcome = evaluateCondition(child, input);
                if (outcome.truth() == Truth.TRUE) {
                    return Outcome.no(List.of(new BuildingEvaluation.Failure("", "", CONDITION_NOT_MET,
                        "a 'none' condition unexpectedly holds")));
                }
                if (outcome.truth() == Truth.UNKNOWN) {
                    anyUnknown = true;
                    failures.addAll(outcome.failures());
                }
            }
            return anyUnknown ? Outcome.unknown(failures) : Outcome.yes();
        }
        throw new IllegalStateException("unsupported condition " + condition);
    }

    private static String describe(BuildingCondition.Compare compare) {
        String op = switch (compare.operator()) {
            case AT_LEAST -> "at least ";
            case AT_MOST -> "at most ";
            case ABOVE -> "above ";
            case BELOW -> "below ";
            case EQUALS -> "equal to ";
        };
        return op + compare.value();
    }
}
