package io.github.izakyl.folkways.core.building.api;

import java.util.Objects;
import java.util.Optional;

/**
 * Hysteresis for building axis results. A fresh evaluation replaces the confirmed one while its style and mode
 * signatures stay the same; a changed signature only replaces it after the same signature is sampled for the
 * configured number of consecutive samples. Until then the previous confirmed evaluation keeps applying.
 */
public final class BuildingStability {

    private final int samples;
    private String confirmedKey;
    private BuildingEvaluation confirmed;
    private String pendingKey;
    private int pendingCount;

    public BuildingStability(int samples) {
        if (samples < 1) {
            throw new IllegalArgumentException("stability samples must be at least 1: " + samples);
        }
        this.samples = samples;
    }

    public int samples() {
        return samples;
    }

    /** Whether a style or mode signature is already confirmed. */
    public boolean confirmed() {
        return confirmed != null;
    }

    /** The last confirmed evaluation, if any. */
    public Optional<BuildingEvaluation> current() {
        return Optional.ofNullable(confirmed);
    }

    /** Number of consecutive samples seen for the currently pending signature. */
    public int pendingCount() {
        return pendingCount;
    }

    /**
     * Accepts one fresh evaluation and returns the evaluation whose effects should apply: the fresh one when it
     * confirms the current signature (or completes the stable window), otherwise the previous confirmed one.
     */
    public BuildingEvaluation accept(BuildingEvaluation fresh) {
        Objects.requireNonNull(fresh, "fresh");
        String key = signature(fresh);
        if (confirmed == null) {
            confirm(key, fresh);
            return fresh;
        }
        if (key.equals(confirmedKey)) {
            confirmed = fresh;
            clearPending();
            return fresh;
        }
        if (key.equals(pendingKey)) {
            pendingCount++;
        } else {
            pendingKey = key;
            pendingCount = 1;
        }
        if (pendingCount >= samples) {
            confirm(key, fresh);
            return fresh;
        }
        return confirmed;
    }

    /** Drops the confirmed result and any pending candidate, as when a facility is rebuilt from scratch. */
    public void reset() {
        confirmedKey = null;
        confirmed = null;
        clearPending();
    }

    private void confirm(String key, BuildingEvaluation evaluation) {
        confirmedKey = key;
        confirmed = evaluation;
        clearPending();
    }

    private void clearPending() {
        pendingKey = null;
        pendingCount = 0;
    }

    /** The signature only covers axis outcomes; entry details refresh with every accepted evaluation. */
    public static String signature(BuildingEvaluation evaluation) {
        Objects.requireNonNull(evaluation, "evaluation");
        String style = axis(evaluation.style());
        String mode = evaluation.mode().map(BuildingStability::axis).orElse("none");
        return style + "|" + mode;
    }

    private static String axis(BuildingEvaluation.Axis axis) {
        return axis.status().name() + ":" + axis.matched().orElse("") + ":" + String.join(",", axis.candidates());
    }
}
