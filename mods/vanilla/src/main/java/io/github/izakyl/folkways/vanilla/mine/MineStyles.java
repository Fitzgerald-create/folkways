package io.github.izakyl.folkways.vanilla.mine;

import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluator;
import io.github.izakyl.folkways.core.building.api.BuildingInput;
import io.github.izakyl.folkways.core.building.api.BuildingMetrics;
import io.github.izakyl.folkways.core.building.api.BuildingProfile;
import io.github.izakyl.folkways.core.building.api.BuildingProfiles;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffectSource;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.world.api.HousingRooms;
import io.github.izakyl.folkways.vanilla.output.FacilityEffectSources;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

/**
 * Samples the mine metrics that drive the mine building profile and publishes the evaluation to FacilityEffects.
 * W28 ships only the working-space reading; W29 extends the sampled metrics for the two independent style and
 * mode axes. No tree-age, maturity, survival or trunk-diameter field is measured or kept.
 */
final class MineStyles {

    static final ResourceLocation PROFILE = MineContent.PROFILE;

    /** Mechanisms the current implementation can actually back. */
    static final Set<String> MECHANISMS = Set.of("M13", "M16", "M21");

    private static final Map<UUID, BuildingEvaluation> PUBLISHED = new ConcurrentHashMap<>();
    private static final FacilityEffectSource SOURCE = (facility, facilityType) -> {
        if (!MineContent.ID.equals(facilityType)) {
            return Optional.empty();
        }
        return Optional.ofNullable(PUBLISHED.get(facility));
    };

    private final Map<UUID, Reading> readings = new LinkedHashMap<>();

    static FacilityEffectSource source() {
        return SOURCE;
    }

    static void installSource() {
        FacilityEffectSources.register(MineContent.ID, SOURCE);
    }

    static void publish(UUID facility, BuildingEvaluation evaluation) {
        PUBLISHED.put(facility, evaluation);
    }

    static void unpublish(UUID facility) {
        PUBLISHED.remove(facility);
    }

    static void clearPublished() {
        PUBLISHED.clear();
    }

    record Metrics(BuildingMetrics self, int cells, int storageBlocks) {
    }

    record Reading(BuildingProfile profile, Metrics metrics, int grade, BuildingEvaluation evaluation) {
    }

    Reading observe(ServerLevel level, ZoneView zone, int storageBlocks) {
        if (zone.cells().isEmpty()) {
            return null;
        }
        BuildingProfile profile = BuildingProfiles.of(PROFILE).orElse(null);
        if (profile == null) {
            return null;
        }
        Metrics metrics = measure(zone, storageBlocks);
        int grade = grade(level, zone);
        BuildingEvaluation evaluation = evaluate(profile, metrics.self(), grade, MECHANISMS);
        Reading reading = new Reading(profile, metrics, grade, evaluation);
        readings.put(zone.id(), reading);
        publish(zone.id(), evaluation);
        return reading;
    }

    Reading reading(ServerLevel level, ZoneView zone) {
        Reading stored = readings.get(zone.id());
        if (stored != null) {
            return stored;
        }
        BuildingProfile profile = BuildingProfiles.of(PROFILE).orElse(null);
        if (profile == null || zone.cells().isEmpty()) {
            return null;
        }
        Metrics metrics = measure(zone, MineStore.positions(level, zone.cells()).size());
        int grade = grade(level, zone);
        return new Reading(profile, metrics, grade, evaluate(profile, metrics.self(), grade, MECHANISMS));
    }

    void retain(Collection<UUID> present) {
        readings.entrySet().removeIf(entry -> {
            if (present.contains(entry.getKey())) {
                return false;
            }
            unpublish(entry.getKey());
            return true;
        });
    }

    void close() {
        readings.keySet().forEach(MineStyles::unpublish);
        readings.clear();
    }

    List<Line> lines(ServerLevel level, ZoneView zone) {
        Reading reading = reading(level, zone);
        if (reading == null) {
            return List.of(Line.text(Component.translatable("folkways.mine.card.unavailable")));
        }
        return MineCardLines.lines(reading.profile(), reading.evaluation(), reading.metrics().self(),
            reading.grade());
    }

    static Reading read(ServerLevel level, ZoneView zone, int grade, Collection<String> mechanisms) {
        BuildingProfile profile = BuildingProfiles.required(PROFILE);
        Metrics metrics = measure(zone, MineStore.positions(level, zone.cells()).size());
        BuildingEvaluation evaluation = evaluate(profile, metrics.self(), grade, mechanisms);
        return new Reading(profile, metrics, grade, evaluation);
    }

    private static Metrics measure(ZoneView zone, int storageBlocks) {
        int cells = zone.cells().size();
        int sample = Math.max(1, cells);
        BuildingMetrics self = BuildingMetrics.builder()
            .metric("mine_cells", cells, sample)
            .metric("storage_blocks", storageBlocks, sample)
            .build();
        return new Metrics(self, cells, storageBlocks);
    }

    static BuildingEvaluation evaluate(BuildingProfile profile, BuildingMetrics self, int grade,
            Collection<String> mechanisms) {
        BuildingInput input = BuildingInput.builder(grade).self(self).mechanisms(mechanisms).build();
        return BuildingEvaluator.evaluate(profile, input);
    }

    static int grade(ServerLevel level, ZoneView zone) {
        int grade = 0;
        for (BlockPos cell : zone.cells()) {
            if (!level.isLoaded(cell)) {
                continue;
            }
            grade = Math.max(grade, HousingRooms.facilityLevel(level, cell, MineContent.ID));
        }
        return grade;
    }
}
