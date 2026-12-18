package io.github.izakyl.folkways.core.trait.api;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Pure evaluation of a set of trait lines against counted metrics. All lines evaluate independently and unlock
 * together: there is no exclusive slot or primary style. A line adds all unlocked tiers only when its data config
 * sets stack; otherwise the highest unlocked tier of that line is the one active, and different lines always add.
 */
public record TraitEvaluation(List<TraitStatus> statuses) {

    public static final TraitEvaluation EMPTY = new TraitEvaluation(List.of());

    public TraitEvaluation {
        Objects.requireNonNull(statuses, "statuses");
        statuses = List.copyOf(statuses);
    }

    public static TraitEvaluation evaluate(Collection<TraitLine> lines, Map<String, Double> metrics) {
        Objects.requireNonNull(lines, "lines");
        Objects.requireNonNull(metrics, "metrics");
        List<TraitStatus> statuses = new ArrayList<>();
        for (TraitLine line : lines) {
            Objects.requireNonNull(line, "line");
            List<TraitStatus> levels = new ArrayList<>(line.levels().size());
            int highest = Integer.MIN_VALUE;
            for (TraitLevel level : line.levels()) {
                TraitConditionCheck check = level.condition().check(metrics);
                if (check.satisfied()) {
                    highest = Math.max(highest, level.tier());
                }
                levels.add(new TraitStatus(line.id(), line.name(), level.tier(), level.name(), line.stack(), check,
                    level.effects(), false));
            }
            for (int index = 0; index < levels.size(); index++) {
                TraitStatus status = levels.get(index);
                boolean active = status.unlocked() && (line.stack() || status.tier() == highest);
                if (active) {
                    levels.set(index, status.active(true));
                }
            }
            statuses.addAll(levels);
        }
        return new TraitEvaluation(statuses);
    }

    public List<TraitStatus> unlocked() {
        return statuses.stream().filter(TraitStatus::unlocked).toList();
    }

    public List<TraitStatus> active() {
        return statuses.stream().filter(TraitStatus::active).toList();
    }

    public List<TraitStatus> line(String lineId) {
        Objects.requireNonNull(lineId, "lineId");
        return statuses.stream().filter(status -> status.lineId().equals(lineId)).toList();
    }

    /** The sum of the given effect key over the active levels of all lines. */
    public double effect(String key) {
        Objects.requireNonNull(key, "key");
        double total = 0.0D;
        for (TraitStatus status : statuses) {
            if (status.active()) {
                total += status.effect(key);
            }
        }
        return total;
    }
}
