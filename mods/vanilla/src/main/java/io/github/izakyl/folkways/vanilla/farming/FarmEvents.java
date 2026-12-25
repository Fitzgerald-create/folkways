package io.github.izakyl.folkways.vanilla.farming;

import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.BuildingMetrics;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;

/**
 * The farm events' rules: each of the twelve events has a prerequisite, a trigger time or action, a reward and a
 * frequency or one-time cap, and every number it reads comes from {@link FarmEventConfig}. Events are never trait
 * entries: they are evaluated here from the farm's published building evaluation, its subarea scans, its neighbour
 * facilities and its day-to-day counters, then published to {@link FarmEventEffects} for the existing effect
 * retrieval entrances. One-time rewards are delivered through {@link Rewards} as ordinary produced goods.
 */
final class FarmEvents {

    static final ResourceLocation HOMESTEAD_KIND =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "farm.homestead");

    /** Delivers a one-time reward as ordinary produced goods to the farm's store. */
    interface Rewards {
        void produce(int count);

        void bonemeal(int count);

        Rewards NONE = new Rewards() {
            @Override
            public void produce(int count) {
            }

            @Override
            public void bonemeal(int count) {
            }
        };
    }

    /** One sweep's read-only facts about one farm zone. */
    record Facts(int grade, BuildingEvaluation area, Map<String, BuildingEvaluation> subareas,
            Map<String, FarmTraitMetrics.SubareaScan> scans, List<Parcel> parcels, BuildingMetrics self,
            int apiaryNeighbors, int nearbyLivestock, int pastureNeighbors, int otherFacilities,
            int producingNeighbors, boolean roadAdjacent, int busySubareas, boolean farmProducedToday,
            double baseScenery, int lamps, int fences, int litCrops, long today, long timeOfDay, long now) {
    }

    private FarmEvents() {
    }

    static boolean active(BuildingEvaluation evaluation, String id) {
        return evaluation != null && evaluation.entry(id)
            .map(entry -> entry.status() == BuildingEvaluation.EntryStatus.ACTIVE).orElse(false);
    }

    /** Whether a farm zone has at least one qualifying homestead subarea: covered crop, workstation, container, sign. */
    static boolean homesteadActive(List<Parcel> parcels, Map<String, FarmTraitMetrics.SubareaScan> scans) {
        for (Parcel parcel : parcels) {
            if (parcel.kind().filter(HOMESTEAD_KIND::equals).isEmpty()) {
                continue;
            }
            FarmTraitMetrics.SubareaScan scan = scans.get(parcel.id());
            if (scan != null && scan.coveredCrops >= 1 && scan.ownWorkstations >= 1
                    && scan.ownContainers >= 1 && scan.ownSigns >= 1) {
                return true;
            }
        }
        return false;
    }

    private static boolean fourSeasonShed(Facts facts) {
        for (Parcel parcel : facts.parcels) {
            if (parcel.kind().filter(FarmShed.KIND::equals).isPresent()
                    && active(facts.subareas.get(parcel.id()), "four_season")) {
                return true;
            }
        }
        return false;
    }

    private static boolean warmShed(Facts facts) {
        for (Parcel parcel : facts.parcels) {
            if (parcel.kind().filter(FarmShed.KIND::equals).isEmpty()) {
                continue;
            }
            FarmTraitMetrics.SubareaScan scan = facts.scans.get(parcel.id());
            if (scan != null && scan.warm) {
                return true;
            }
        }
        return false;
    }

    private static int shedCount(Facts facts) {
        int count = 0;
        for (Parcel parcel : facts.parcels) {
            if (parcel.kind().filter(FarmShed.KIND::equals).isPresent()) {
                count++;
            }
        }
        return count;
    }

    private static int entryCount(Facts facts) {
        int count = 0;
        if (active(facts.area, "bee_pollination")) {
            count++;
        }
        if (active(facts.area, "crop_livestock")) {
            count++;
        }
        if (homesteadActive(facts.parcels, facts.scans)) {
            count++;
        }
        if (active(facts.area, "flower_hedge")) {
            count++;
        }
        return count;
    }

    /** Whether any parcel is an active contiguous field with at least the given contiguous crop cells. */
    static boolean contiguousReady(List<Parcel> parcels, Map<String, BuildingEvaluation> subareas,
            Map<String, FarmTraitMetrics.SubareaScan> scans, int minContiguous) {
        for (Parcel parcel : parcels) {
            FarmTraitMetrics.SubareaScan scan = scans.get(parcel.id());
            if (scan == null || scan.value("contiguous_cells") < minContiguous) {
                continue;
            }
            if (active(subareas.get(parcel.id()), "contiguous")) {
                return true;
            }
        }
        return false;
    }

    /** The active bonuses this zone publishes right now: the day's temporary bonuses plus permanent milestones. */
    static FarmEventEffects.Active active(FarmEventState.Zone zone) {
        if (zone == null) {
            return FarmEventEffects.Active.NONE;
        }
        return new FarmEventEffects.Active(zone.moodToday, zone.permanentScenery + zone.sceneryToday,
            zone.permanentOutput + zone.outputToday, zone.premiumToday, zone.workToday);
    }

    private static double metric(BuildingMetrics metrics, String name) {
        return metrics == null ? 0.0D : metrics.of(name).map(BuildingMetrics.Sample::value).orElse(0.0D);
    }

    /**
     * Once-per-sweep event settlement: rolls the day over, grants any queued bone meal, then checks each unlocked
     * event's time or condition trigger. A trigger only records state and asks the {@link Rewards} callback for
     * goods; publishing the bonuses is the caller's next step.
     */
    static void settle(FarmEventState.Zone zone, FarmEventConfig.Settings config, Facts facts, Rewards rewards) {
        long today = facts.today;
        boolean newDay = zone.beginDay(today);
        if (newDay && zone.nextBonemeal > 0) {
            int granted = zone.nextBonemeal;
            zone.nextBonemeal = 0;
            zone.touch();
            rewards.bonemeal(granted);
        }
        int grade = facts.grade;
        double baseScenery = facts.baseScenery + zone.permanentScenery;

        if (config.unlocked(grade, "C-09") && !zone.done.contains("C-09") && zone.firstHarvestDay >= 0L) {
            FarmEventConfig.EventParams p = config.params("C-09");
            if (today - zone.firstHarvestDay >= p.integer("days", 30)) {
                zone.done.add("C-09");
                zone.permanentScenery += p.number("scenery", 1.0D);
                zone.permanentOutput += p.number("output", 0.01D);
                zone.touch();
            }
        }

        if (config.unlocked(grade, "C-13") && !zone.done.contains("C-13") && grade >= 2
                && fourSeasonShed(facts)) {
            FarmEventConfig.EventParams p = config.params("C-13");
            zone.done.add("C-13");
            zone.moodToday += p.number("mood", 3.0D);
            zone.touch();
            rewards.produce(p.integer("produce", 12));
        }

        if (config.unlocked(grade, "C-14") && grade >= 1 && facts.apiaryNeighbors > 0
                && active(facts.area, "bee_pollination") && facts.timeOfDay < 12000L
                && !zone.triggeredToday("C-14", today)) {
            FarmEventConfig.EventParams p = config.params("C-14");
            zone.premiumToday = Math.max(zone.premiumToday, p.number("premium", 0.01D));
            zone.trigger("C-14", today);
        }

        if (config.unlocked(grade, "C-15") && grade >= 1
                && (facts.nearbyLivestock > 0 || facts.pastureNeighbors > 0)
                && active(facts.area, "crop_livestock")) {
            FarmEventConfig.EventParams p = config.params("C-15");
            int period = Math.max(1, p.integer("period_days", 3));
            if (today > 0L && today % period == 0L && facts.timeOfDay >= p.integer("at", 11000)
                    && facts.farmProducedToday && facts.producingNeighbors > 0
                    && !zone.triggeredToday("C-15", today)) {
                zone.nextDay = today + 1L;
                zone.nextWork = Math.max(zone.nextWork, p.number("work_reduction", 0.05D));
                zone.nextBonemeal += p.integer("bonemeal", 4);
                zone.touch();
                zone.trigger("C-15", today);
            }
        }

        if (config.unlocked(grade, "C-16") && grade >= 1) {
            FarmEventConfig.EventParams p = config.params("C-16");
            int period = Math.max(1, p.integer("period_days", 14));
            if (today > 0L && today % period == 0L && facts.timeOfDay >= p.integer("at", 6000)
                    && homesteadActive(facts.parcels, facts.scans)
                    && metric(facts.self, "crop_cells") >= p.integer("min_crops", 96)
                    && !zone.triggeredToday("C-16", today)) {
                zone.sceneryToday += p.number("scenery", 2.0D);
                zone.moodToday += p.number("mood", 4.0D);
                zone.touch();
                zone.trigger("C-16", today);
            }
        }

        if (config.unlocked(grade, "C-17")) {
            FarmEventConfig.EventParams p = config.params("C-17");
            if (facts.timeOfDay >= p.integer("at", 11000) && facts.roadAdjacent
                    && baseScenery >= p.number("min_scenery", 3.0D)
                    && !zone.triggeredToday("C-17", today)) {
                zone.sceneryToday += p.number("scenery", 1.0D);
                zone.moodToday += p.number("mood", 2.0D);
                zone.touch();
                zone.trigger("C-17", today);
            }
        }

        if (config.unlocked(grade, "C-19") && grade >= 1) {
            FarmEventConfig.EventParams p = config.params("C-19");
            int period = Math.max(1, p.integer("period_days", 5));
            if (today > 0L && today % period == 0L && facts.timeOfDay >= p.integer("at", 6000)
                    && homesteadActive(facts.parcels, facts.scans)
                    && facts.busySubareas >= p.integer("min_busy_subareas", 2)
                    && facts.otherFacilities > 0 && !zone.triggeredToday("C-19", today)) {
                zone.workToday = Math.max(zone.workToday, p.number("work_reduction", 0.05D));
                zone.touch();
                zone.trigger("C-19", today);
            }
        }

        if (config.unlocked(grade, "C-20") && grade >= 1) {
            FarmEventConfig.EventParams p = config.params("C-20");
            boolean sheltered = facts.fences >= p.integer("min_fence", 1)
                || homesteadActive(facts.parcels, facts.scans)
                || active(facts.area, "high_terrace");
            if (facts.timeOfDay >= p.integer("at", 13000)
                    && facts.lamps >= p.integer("min_lamps", 4) && sheltered
                    && facts.litCrops >= p.integer("min_lit_crops", 4)
                    && !zone.triggeredToday("C-20", today)) {
                zone.nextDay = today + 1L;
                zone.nextOutput = Math.max(zone.nextOutput, p.number("output", 0.02D));
                zone.moodToday += p.number("mood", 1.0D);
                zone.touch();
                zone.trigger("C-20", today);
            }
        }

        if (config.unlocked(grade, "C-21") && grade >= 2 && !zone.done.contains("C-21")) {
            FarmEventConfig.EventParams p = config.params("C-21");
            boolean ready = entryCount(facts) >= p.integer("min_entries", 3) && facts.otherFacilities > 0;
            if (ready && zone.pendingC21Day < 0L) {
                zone.pendingC21Day = today + 1L;
                zone.touch();
            } else if (zone.pendingC21Day >= 0L && today >= zone.pendingC21Day
                    && facts.timeOfDay >= p.integer("at", 6000)) {
                zone.done.add("C-21");
                zone.pendingC21Day = -1L;
                zone.sceneryToday += p.number("scenery", 2.0D);
                zone.nextDay = today + 1L;
                zone.nextWork = Math.max(zone.nextWork, p.number("work_reduction", 0.05D));
                zone.touch();
                rewards.produce(p.integer("produce", 8));
                rewards.bonemeal(p.integer("bonemeal", 4));
            }
        }

        if (config.unlocked(grade, "C-22")) {
            FarmEventConfig.EventParams p = config.params("C-22");
            int period = Math.max(1, p.integer("period_days", 7));
            if (today > 0L && today % period == 0L && facts.timeOfDay >= p.integer("at", 6000)
                    && shedCount(facts) >= p.integer("min_sheds", 2) && warmShed(facts)
                    && baseScenery >= p.number("min_scenery", 2.0D)
                    && !zone.triggeredToday("C-22", today)) {
                zone.sceneryToday += p.number("scenery", 1.0D);
                zone.moodToday += p.number("mood", 2.0D);
                zone.touch();
                zone.trigger("C-22", today);
            }
        }
    }

    /**
     * Harvest settlement: records the day's harvest progress and the farm's first harvest day, then checks the
     * harvest-triggered events C-01 (harvest celebration) and C-18 (field inspection). Returns whether anything
     * triggered, so the caller refreshes the published bonuses and scenery.
     */
    static boolean harvested(FarmEventState.Zone zone, FarmEventConfig.Settings config, Facts facts, int cells,
            Rewards rewards) {
        long today = facts.today;
        boolean newDay = zone.beginDay(today);
        if (newDay && zone.nextBonemeal > 0) {
            int granted = zone.nextBonemeal;
            zone.nextBonemeal = 0;
            zone.touch();
            rewards.bonemeal(granted);
        }
        if (zone.firstHarvestDay < 0L) {
            zone.firstHarvestDay = today;
            zone.touch();
        }
        if (zone.harvestDay != today) {
            zone.harvestDay = today;
            zone.harvestedCells = 0;
            zone.dayCropCells = 0;
            zone.touch();
        }
        int harvest = Math.max(1, cells);
        zone.harvestedCells += harvest;
        int cropNow = (int) Math.round(metric(facts.self, "crop_cells"));
        zone.dayCropCells = Math.max(zone.dayCropCells, cropNow + zone.harvestedCells);
        zone.touch();
        boolean fired = false;

        if (config.unlocked(facts.grade, "C-01") && homesteadActive(facts.parcels, facts.scans)
                && !zone.triggeredToday("C-01", today)) {
            FarmEventConfig.EventParams p = config.params("C-01");
            double share = zone.dayCropCells <= 0 ? 0.0D
                : (double) zone.harvestedCells / zone.dayCropCells;
            if (share >= p.number("harvest_share", 0.8D)) {
                zone.moodToday += p.number("mood", 4.0D);
                zone.sceneryToday += p.number("scenery", 0.5D);
                zone.touch();
                zone.trigger("C-01", today);
                fired = true;
            }
        }

        if (config.unlocked(facts.grade, "C-18") && facts.grade >= 1 && !zone.done.contains("C-18")) {
            FarmEventConfig.EventParams p = config.params("C-18");
            if (contiguousReady(facts.parcels, facts.subareas, facts.scans, p.integer("min_contiguous", 192))) {
                zone.done.add("C-18");
                zone.moodToday += p.number("mood", 2.0D);
                zone.touch();
                rewards.produce(p.integer("produce", 16));
                fired = true;
            }
        }
        return fired;
    }
}
