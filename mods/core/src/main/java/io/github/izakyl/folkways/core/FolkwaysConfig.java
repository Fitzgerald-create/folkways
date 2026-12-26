package io.github.izakyl.folkways.core;

import io.github.izakyl.folkways.core.building.api.FacilityEffectKeys;
import io.github.izakyl.folkways.core.building.api.FacilityLevels;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffectSettings;
import io.github.izakyl.folkways.core.parcel.api.CropPlan;
import io.github.izakyl.folkways.core.parcel.api.CropPlanEffects;
import io.github.izakyl.folkways.core.preset.api.LifePreset;
import io.github.izakyl.folkways.core.quality.api.PremiumChance;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.common.ModConfigSpec;

public final class FolkwaysConfig {

    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    public static final Predicate<Object> HASTE_STEP = value ->
        value instanceof Number step && step.doubleValue() > 0.0D && step.doubleValue() <= 16.0D;

    public static final Predicate<Object> CHANCE = value ->
        value instanceof Number chance && Double.isFinite(chance.doubleValue())
            && chance.doubleValue() >= 0.0D && chance.doubleValue() <= 1.0D;

    public static final Predicate<Object> LEVEL = value ->
        value instanceof Number level && Double.isFinite(level.doubleValue())
            && level.doubleValue() == Math.rint(level.doubleValue())
            && level.doubleValue() >= FacilityLevels.MIN_LEVEL
            && level.doubleValue() <= FacilityLevels.MAX_LEVEL;

    private static final ModConfigSpec.EnumValue<Mode> MODE;

    private static final ModConfigSpec.EnumValue<LifePreset> LIFE_PRESET;

    private static final ModConfigSpec.ConfigValue<List<? extends Number>> ASCETIC_APPETITE;

    private static final ModConfigSpec.IntValue HAUL_REACH_TICKS;
    private static final ModConfigSpec.IntValue PLAN_HORIZON_TICKS;
    private static final ModConfigSpec.IntValue PLAN_HORIZON_DEPTH;

    private static final ModConfigSpec.IntValue TRAVEL_CEILING_MICROS;
    private static final ModConfigSpec.DoubleValue FAST_WALK_MULTIPLIER;

    private static final ModConfigSpec.IntValue SOLVE_THREADS;

    private static final ModConfigSpec.BooleanValue LOG_PLAN_HEARTBEAT;
    private static final ModConfigSpec.IntValue HEARTBEAT_CYCLES;

    private static final ModConfigSpec.IntValue SCRIPT_ALLOCATION_MIB;
    private static final ModConfigSpec.IntValue SCRIPT_CUMULATIVE_MIB;

    private static final ModConfigSpec.IntValue MAX_BUILD_CELLS;
    private static final ModConfigSpec.BooleanValue SIMPLE_CONSTRUCTION;
    private static final ModConfigSpec.LongValue MAX_BLUEPRINT_VOLUME;
    private static final ModConfigSpec.IntValue DRAW_SECONDS;
    private static final ModConfigSpec.ConfigValue<List<? extends Number>> BUILDING_HASTE;

    private static final ModConfigSpec.IntValue SURFACE_SMOOTHING_RADIUS;
    private static final ModConfigSpec.DoubleValue SURFACE_CURVATURE_DEGREES;
    private static final ModConfigSpec.IntValue SUBDISTRICT_MIN_CELLS;
    private static final ModConfigSpec.IntValue MAX_DISTRICT_CELLS;

    private static final ModConfigSpec.ConfigValue<List<? extends Number>> PREMIUM_LEVEL_BASELINES;
    private static final ModConfigSpec.DoubleValue PREMIUM_FACILITY_BONUS_CAP;
    private static final ModConfigSpec.DoubleValue PREMIUM_TOTAL_CAP;

    private static final ModConfigSpec.DoubleValue EFFECT_OUTPUT_COUNT_CAP;
    private static final ModConfigSpec.DoubleValue EFFECT_HIGH_TIER_CHANCE_CAP;
    private static final ModConfigSpec.DoubleValue EFFECT_PREMIUM_CHANCE_CAP;
    private static final ModConfigSpec.DoubleValue EFFECT_SCENERY_CAP;
    private static final ModConfigSpec.ConfigValue<List<? extends Number>> FACILITY_TIER_LEVELS;
    private static final ModConfigSpec.ConfigValue<List<? extends Number>> FACILITY_LEVEL_OUTPUT_BONUSES;

    private static final ModConfigSpec.DoubleValue WORK_TIME_REDUCTION_CAP;
    private static final ModConfigSpec.DoubleValue WORKER_MOOD_CAP;
    private static final ModConfigSpec.DoubleValue EXTRA_SEED_CAP;
    private static final ModConfigSpec.DoubleValue FIRST_HARVEST_DEPOSIT_CAP;
    private static final ModConfigSpec.DoubleValue MOISTURE_DECAY_CAP;
    private static final ModConfigSpec.DoubleValue IRRIGATION_REACH_CAP;
    private static final ModConfigSpec.DoubleValue ROAD_CROWD_CAP;
    private static final ModConfigSpec.DoubleValue ROAD_SCENERY_CAP;
    private static final ModConfigSpec.IntValue TRAIT_ROWS_PER_PANEL;
    private static final ModConfigSpec.IntValue SHED_PREMIUM_SEED_DAILY_CAP;
    private static final ModConfigSpec.IntValue SHED_PREMIUM_SEED_PER_CELL;
    private static final ModConfigSpec.DoubleValue SHED_GROWTH_MULTIPLIER;
    private static final ModConfigSpec.BooleanValue SHED_FALLBACK_ORDINARY_HARVEST;

    private record CropPlanKindValues(ModConfigSpec.ConfigValue<Double> growthSpeed,
            ModConfigSpec.ConfigValue<Double> scenery, ModConfigSpec.ConfigValue<Double> premiumChance,
            ModConfigSpec.ConfigValue<Double> output) {
    }

    private static final Map<CropPlan.Kind, CropPlanKindValues> CROP_PLAN_KINDS =
        new EnumMap<>(CropPlan.Kind.class);
    private static final ModConfigSpec.ConfigValue<Double> CROP_PLAN_GROWTH_CAP;
    private static final ModConfigSpec.ConfigValue<Double> CROP_PLAN_SCENERY_CAP;
    private static final ModConfigSpec.ConfigValue<Double> CROP_PLAN_PREMIUM_CAP;
    private static final ModConfigSpec.ConfigValue<Double> CROP_PLAN_OUTPUT_CAP;
    private static volatile CropPlanEffects.Settings cropPlanRaw;
    private static volatile CropPlanEffects.Settings cropPlanClean;

    public static final ModConfigSpec.EnumValue<BuildingScripts> BUILDING_SCRIPTS;

    public static final ModConfigSpec SPEC;

    static {

        BUILDER.push("planning");
        MODE = BUILDER
            .comment("How the engine shares out its work.",
                "DEFAULT solves plans on worker threads and gives working out where residents can walk a",
                "time budget per tick that grows and backs off with the server's load; a way nobody has",
                "worked out yet waits until it has been.",
                "SINGLE_THREAD does everything on the server thread and works a way out the moment it is",
                "asked, so every question gets a yes or a no and a run comes out the same twice. Ticks",
                "cost what they cost: meant for tests and for measuring, not for a busy server.")
            .defineEnum("mode", Mode.DEFAULT);
        SOLVE_THREADS = BUILDER
            .comment("How many threads plan in DEFAULT mode. Each colony weaves its plan on one and lays its",
                "routes on another, side by side, so two keep one colony's stages apart; more serve more",
                "colonies at once. 0 picks a quarter of the machine's cores, at least two and at most",
                "four; the server thread wants the rest. SINGLE_THREAD mode ignores it.")
            .defineInRange("solveThreads", 0, 0, 32);
        BUILDER.pop();

        BUILDER.push("perks");
        BUILDING_HASTE = BUILDER
            .comment("What one rank of the builder's quick hands does to the time a placement takes, read",
                "as a multiplier on the base wind-up: the first entry is rank 1, the second rank 2, and so",
                "on. Below 1 is faster, above 1 slower, and a rank past the end of the list counts as no",
                "change at all. Shorten the list to cap how far the perk carries.")
            .<Number>defineList("buildingHaste", List.of(1.0D / 1.1D, 1.0D / 1.2D, 1.0D / 1.35D), () -> 1.0D, HASTE_STEP);
        ASCETIC_APPETITE = BUILDER
            .comment("What one rank of ascetic does to how fast a resident tires, as a multiplier on the",
                "vanilla exhaustion rate. Below 1 means a smaller appetite and fewer meals; above 1 means",
                "a hungrier resident. One entry per rank, and a rank past the end of the list counts as no",
                "change at all.")
            .<Number>defineList("asceticAppetite", List.of(0.90D, 0.80D, 0.70D), () -> 1.0D, HASTE_STEP);
        BUILDER.pop();

        BUILDER.push("labor");
        HAUL_REACH_TICKS = BUILDER
            .comment("Wind-up, in ticks, for a hauler reaching into a container, handing a stack over or",
                "giving goods to a resident who asked for them. The hauler's quick hands scale it. This is",
                "the cost of the exchange itself; walking there is counted separately.")
            .defineInRange("haulReachTicks", 20, 0, 1_200);
        PLAN_HORIZON_TICKS = BUILDER
            .comment("How far ahead, in ticks, the schedule hands out work. Work that could start no sooner",
                "than this is left unassigned until a later plan, when whoever is free by then can take it:",
                "the colony plans again every few seconds, so a route laid further out only ties a resident",
                "to work they would wait on. Work that finishes something a resident has already begun is",
                "laid whatever its start. A resident with fewer than planHorizonDepth pieces of work on their",
                "route is handed work however far off it starts.")
            .defineInRange("planHorizonTicks", 3_000, 200, 1_000_000);
        PLAN_HORIZON_DEPTH = BUILDER
            .comment("How many pieces of work a resident's route holds before planHorizonTicks cuts it: work",
                "is left for a later plan only when it starts past the horizon and the route it would join is",
                "this deep already. A resident short of work - one walking far out to a works - is never left",
                "idle for the horizon's sake.")
            .defineInRange("planHorizonDepth", 8, 0, 10_000);
        BUILDER.pop();

        BUILDER.push("navigation");
        FAST_WALK_MULTIPLIER = BUILDER
            .comment("Walking speed multiplier on blocks tagged folkways_core:fast_walk.")
            .defineInRange("fastWalkMultiplier", 1.3D, 1.0D, 4.0D);
        TRAVEL_CEILING_MICROS = BUILDER
            .comment("Microseconds per tick the whole server may spend working out where residents can",
                "walk and observe, shared between colonies and dimensions. At most half of the time",
                "remaining before the next tick is granted, up to this ceiling.",
                "SINGLE_THREAD mode ignores it: there every question is worked out when it is asked.")
            .defineInRange("travelCeilingMicros", 8_000, 500, 40_000);
        BUILDER.pop();

        BUILDER.push("diagnostics");
        LOG_PLAN_HEARTBEAT = BUILDER
            .comment("Write the per-colony planning and pathfinding heartbeat to the server log. One line",
                "per colony per heartbeat, plus two server-wide lines. Turn it off on a busy server that",
                "does not need the readout; the counters are drained either way, so turning it back on",
                "reports the window since then rather than everything since start.")
            .define("logPlanHeartbeat", true);
        HEARTBEAT_CYCLES = BUILDER
            .comment("Heartbeats come once every this many twenty-tick cycles of simulation.")
            .defineInRange("heartbeatCycles", 10, 1, 600);
        BUILDER.pop();

        BUILDER.push("scripts");
        SCRIPT_ALLOCATION_MIB = BUILDER
            .comment("Per-run pre-allocation budget for guarded Starlark operations, in MiB.")
            .defineInRange("allocationMiB", 64, 1, 512);
        SCRIPT_CUMULATIVE_MIB = BUILDER
            .comment("Per-run cumulative JVM thread allocation limit for scripts and drafts, in MiB.",
                "Folkways Java builtins are excluded. Starlark callbacks from them still count.")
            .defineInRange("cumulativeAllocationMiB", 256, 1, 2048);
        BUILDER.pop();

        BUILDER.push("blueprints");
        SIMPLE_CONSTRUCTION = BUILDER
            .comment("Builders stop upon entering their work area and build in place without access scaffolds.",
                "Materials, tools and work time are unchanged. Read while the work runs; not stored in orders.",
                "On by default so a finished roof never leaves its builder stranded on top.")
            .define("simpleConstruction", true);
        MAX_BUILD_CELLS = BUILDER
            .comment("Most cells one blueprint or drawn pattern may set, including cells it digs out.",
                "Also caps draft scans and sampled voxel layers, including overlapping layers.")
            .defineInRange("maxBuildCells", 262_144, 1, 4_194_304);
        MAX_BLUEPRINT_VOLUME = BUILDER
            .comment("Maximum bounding-box volume in cells for a blueprint or finished draft.",
                "Bounds the volume walked before occupied cells are counted.")
            .defineInRange("maxBlueprintVolume", 33_554_432L, 1L, 1_073_741_824L);
        DRAW_SECONDS = BUILDER
            .comment("Longest one pattern may take to draw, in seconds, before it is stopped and refused.",
                "Includes both Starlark evaluation and native fitting.")
            .defineInRange("drawSeconds", 30, 1, 3_600);
        BUILDER.pop();

        BUILDER.push("districts");
        SURFACE_SMOOTHING_RADIUS = BUILDER.defineInRange("surfaceSmoothingRadius", 3, 1, 8);
        SURFACE_CURVATURE_DEGREES = BUILDER.defineInRange("surfaceCurvatureDegrees", 30.0D, 0.0D, 180.0D);
        SUBDISTRICT_MIN_CELLS = BUILDER
            .comment("Smallest ground area, in cells, an automatically split subdistrict keeps on its own.",
                "Smaller pieces fold into the neighbouring subdistrict they share the longest edge with, or are",
                "dropped when they touch none. Explicit subareas are never folded or dropped.")
            .defineInRange("subdistrictMinCells", 4, 1, 4096);
        MAX_DISTRICT_CELLS = BUILDER
            .comment("Largest district, in ground columns, whose subareas may be given a state.",
                "A district larger than this is refused with a clear message and nothing is written or truncated.")
            .defineInRange("maxDistrictCells", 4096, 1, 262144);
        BUILDER.pop();

        BUILDER.push("buildings");
        BUILDING_SCRIPTS = BUILDER.comment("Which building scripts may run: all, server data packs only, or off.")
            .defineEnum("scripts", BuildingScripts.ALL);
        EFFECT_OUTPUT_COUNT_CAP = BUILDER
            .comment("Most the facility-side building effects together may add to main output count, as a",
                "fraction of the base count. Default 0.40 (+40%).")
            .defineInRange("outputCountCap", 0.40D, 0.0D, 10.0D);
        EFFECT_HIGH_TIER_CHANCE_CAP = BUILDER
            .comment("Most the facility-side building effects together may add to the high-tier output chance,",
                "as a fraction. Default 0.10 (+10 percentage points). The final chance stays within 0..1.")
            .defineInRange("highTierChanceCap", 0.10D, 0.0D, 1.0D);
        EFFECT_PREMIUM_CHANCE_CAP = BUILDER
            .comment("Most the facility-side building effects together may add to the premium chance, as a",
                "fraction. Default 0.10 (+10 percentage points); the quality total cap still applies.")
            .defineInRange("premiumChanceCap", 0.10D, 0.0D, 1.0D);
        EFFECT_SCENERY_CAP = BUILDER
            .comment("Ceiling on the scenery value facility building effects may contribute. Default 100.")
            .defineInRange("sceneryCap", 100.0D, 0.0D, 1_000_000.0D);
        FACILITY_TIER_LEVELS = BUILDER
            .comment("Maps each space grade tier (0..4, in order) to the external facility level 0..2.",
                "Default 0, 0, 1, 1, 2: tiers 0-1 are level 0, tiers 2-3 level 1 and tier 4 level 2.",
                "Entries must be 0, 1 or 2; a tier past the end of the list uses its last entry.")
            .<Number>defineList("tierLevels", List.of(0, 0, 1, 1, 2), () -> 0, LEVEL);
        FACILITY_LEVEL_OUTPUT_BONUSES = BUILDER
            .comment("Main output count bonus each facility level adds, as a fraction of the base count.",
                "The first entry is level 0, the second level 1 and the third level 2; defaults 0, 0.10, 0.20.",
                "Level bonuses join the same facility-side output cap as style and craft entries.")
            .<Number>defineList("levelOutputBonuses", List.of(0.0D, 0.10D, 0.20D), () -> 0.0D, CHANCE);
        WORK_TIME_REDUCTION_CAP = BUILDER
            .comment("Most farm trait effects together may shorten farm work time, as a fraction of the base.",
                "Default 0.50 (at most -50%).")
            .defineInRange("workTimeReductionCap", 0.50D, 0.0D, 1.0D);
        WORKER_MOOD_CAP = BUILDER
            .comment("Most farm trait effects together may add to a farm worker's mood, in points. Default 10.")
            .defineInRange("workerMoodCap", 10.0D, 0.0D, 100.0D);
        EXTRA_SEED_CAP = BUILDER
            .comment("Most extra ordinary seeds one harvest may receive from farm trait effects. Default 2.")
            .defineInRange("extraSeedCap", 2.0D, 0.0D, 64.0D);
        FIRST_HARVEST_DEPOSIT_CAP = BUILDER
            .comment("Most extra ordinary produce one day's first harvest may deposit from farm trait effects.",
                "Default 4.")
            .defineInRange("firstHarvestDepositCap", 4.0D, 0.0D, 64.0D);
        MOISTURE_DECAY_CAP = BUILDER
            .comment("Most farm trait effects together may slow farmland moisture loss, as a fraction of the",
                "decay. Default 0.50 (halved).")
            .defineInRange("moistureDecayCap", 0.50D, 0.0D, 1.0D);
        IRRIGATION_REACH_CAP = BUILDER
            .comment("Most farm trait effects together may extend irrigation reach, in cells. Default 2.")
            .defineInRange("irrigationReachCap", 2.0D, 0.0D, 16.0D);
        ROAD_CROWD_CAP = BUILDER
            .comment("Most farm trait effects together may raise the crowd density of an adjacent road,",
                "as a fraction. Default 0.25 (+25%).")
            .defineInRange("roadCrowdCap", 0.25D, 0.0D, 1.0D);
        ROAD_SCENERY_CAP = BUILDER
            .comment("Most farm trait effects together may add to an adjacent road's scenery reading, in",
                "points. Default 2.0.")
            .defineInRange("roadSceneryCap", 2.0D, 0.0D, 100.0D);
        TRAIT_ROWS_PER_PANEL = BUILDER
            .comment("Deprecated: no longer read. Trait panels no longer cap their rows, so this setting has no",
                "effect; the default and range stay for compatibility with old configs. Default 5.")
            .defineInRange("traitRowsPerPanel", 5, 1, 16);
        SHED_PREMIUM_SEED_DAILY_CAP = BUILDER
            .comment("Most premium seed portions one experimental shed subarea yields per game day.",
                "Default 4; 0 disables the shed's premium seed production.")
            .defineInRange("shedPremiumSeedDailyCap", 4, 0, 64);
        SHED_PREMIUM_SEED_PER_CELL = BUILDER
            .comment("Premium seed portions one harvested plant or cell yields inside an experimental shed.",
                "Default 1.")
            .defineInRange("shedPremiumSeedPerCell", 1, 1, 4);
        SHED_GROWTH_MULTIPLIER = BUILDER
            .comment("Growth event rate multiplier for crops inside an active experimental shed subarea.",
                "Default 0.5 (half as often); 1.0 leaves growth unchanged.")
            .defineInRange("shedGrowthMultiplier", 0.5D, 0.1D, 1.0D);
        SHED_FALLBACK_ORDINARY_HARVEST = BUILDER
            .comment("When an experimental shed subarea has spent its daily premium seed quota, harvest its ripe",
                "crops as ordinary field harvests instead of refusing them. Default true; false refuses them.")
            .define("shedFallbackOrdinaryHarvest", true);
        BUILDER.pop();

        CropPlanEffects.Settings planDefaults = CropPlanEffects.defaults();
        BUILDER.push("crop_plan");
        BUILDER.push("kinds");
        for (CropPlan.Kind kind : CropPlan.Kind.values()) {
            CropPlanEffects.Effect effect = planDefaults.kind(kind);
            String name = kind.name().toLowerCase(Locale.ROOT);
            BUILDER.push(name);
            ModConfigSpec.ConfigValue<Double> growth = BUILDER
                .comment("Growth speed bonus of the " + name + " planting mode, as a fraction of the base rate.",
                    "Default " + effect.growthSpeed() + "; capped by crop_plan.caps.growth_speed.")
                .define("growth_speed", effect.growthSpeed());
            ModConfigSpec.ConfigValue<Double> scenery = BUILDER
                .comment("Scenery points the " + name + " planting mode adds per parcel.",
                    "Default " + effect.scenery() + "; capped by crop_plan.caps.scenery.")
                .define("scenery", effect.scenery());
            ModConfigSpec.ConfigValue<Double> premium = BUILDER
                .comment("Premium chance bonus of the " + name + " planting mode, as a fraction (0.01 is 1pp).",
                    "Default " + effect.premiumChance() + "; capped by crop_plan.caps.premium_chance.")
                .define("premium_chance", effect.premiumChance());
            ModConfigSpec.ConfigValue<Double> output = BUILDER
                .comment("Main output bonus of the " + name + " planting mode, as a fraction of the base count.",
                    "Default " + effect.output() + "; capped by crop_plan.caps.output.")
                .define("output", effect.output());
            CROP_PLAN_KINDS.put(kind, new CropPlanKindValues(growth, scenery, premium, output));
            BUILDER.pop();
        }
        BUILDER.pop();
        BUILDER.push("caps");
        CROP_PLAN_GROWTH_CAP = BUILDER
            .comment("Most growth speed bonus one planting mode may add, as a fraction. Default "
                + planDefaults.caps().growthSpeed() + ".")
            .define("growth_speed", planDefaults.caps().growthSpeed());
        CROP_PLAN_SCENERY_CAP = BUILDER
            .comment("Most scenery points one planting mode may add per parcel. Default "
                + planDefaults.caps().scenery() + ".")
            .define("scenery", planDefaults.caps().scenery());
        CROP_PLAN_PREMIUM_CAP = BUILDER
            .comment("Most premium chance bonus one planting mode may add, as a fraction. Default "
                + planDefaults.caps().premiumChance() + ".")
            .define("premium_chance", planDefaults.caps().premiumChance());
        CROP_PLAN_OUTPUT_CAP = BUILDER
            .comment("Most main output bonus one planting mode may add, as a fraction of the base count. Default "
                + planDefaults.caps().output() + ".")
            .define("output", planDefaults.caps().output());
        BUILDER.pop();
        BUILDER.pop();

        BUILDER.push("quality");
        PREMIUM_LEVEL_BASELINES = BUILDER
            .comment("Chance a facility output unit comes out premium at each facility level, as fractions",
                "(0.005 is 0.5%, 0.25 is 25%). The first entry is level 0, the second level 1, and so on;",
                "a level past the end of the list uses the last entry. Defaults: 0.5%, 2%, 5%.")
            .<Number>defineList("levelBaselines", List.of(0.005D, 0.02D, 0.05D), () -> 0.005D, CHANCE);
        PREMIUM_FACILITY_BONUS_CAP = BUILDER
            .comment("Most the facility-side premium-chance modifiers together may add, as a fraction.",
                "Default 0.10 (+10 percentage points). The final chance is still capped by totalCap.")
            .defineInRange("facilityBonusCap", 0.10D, 0.0D, 1.0D);
        PREMIUM_TOTAL_CAP = BUILDER
            .comment("Ceiling on premium chance from every source together, as a fraction. Default 0.25 (25%).")
            .defineInRange("totalCap", 0.25D, 0.0D, 1.0D);
        BUILDER.pop();

        BUILDER.push("living");
        LIFE_PRESET = BUILDER
            .comment("The experience tier the whole game runs on: QUIET, LIFE or BUSTLING. A tier only says which",
                "value the street crowd layer's base_density and scenery_weight, the shared metric local_radius",
                "and the two regional mood sources take when a data pack does not name that field itself, so every",
                "single field stays overridable by data/<namespace>/folkways/... . The game settings page switches",
                "it; LIFE is the shipped tier.")
            .defineEnum("lifePreset", LifePreset.DEFAULT);
        BUILDER.pop();

        SPEC = BUILDER.build();
    }

    private FolkwaysConfig() {
    }

    public enum BuildingScripts {
        ALL, SERVER, OFF
    }

    public static BuildingScripts buildingScripts() {
        return read(BUILDING_SCRIPTS);
    }

    public enum Mode {
        DEFAULT,
        SINGLE_THREAD
    }

    public static Mode mode() {
        return read(MODE);
    }

    /** The experience tier named in the server config; the game settings page switches it. */
    public static LifePreset lifePreset() {
        return read(LIFE_PRESET);
    }

    /** Saves the chosen experience tier in the server config. */
    public static void setLifePreset(LifePreset preset) {
        if (!SPEC.isLoaded() || read(LIFE_PRESET) == preset) {
            return;
        }
        LIFE_PRESET.set(preset);
        SPEC.save();
    }

    public static int solveThreads() {
        int asked = read(SOLVE_THREADS);
        return asked > 0 ? asked
            : Math.clamp(Runtime.getRuntime().availableProcessors() / 4, 2, 4);
    }

    public static List<? extends Number> asceticAppetite() {
        return read(ASCETIC_APPETITE);
    }

    public static int haulReachTicks() {
        return read(HAUL_REACH_TICKS);
    }

    public static int planHorizonDepth() {
        return read(PLAN_HORIZON_DEPTH);
    }

    public static int planHorizonTicks() {
        return read(PLAN_HORIZON_TICKS);
    }

    public static double fastWalkMultiplier() {
        return read(FAST_WALK_MULTIPLIER);
    }

    public static long travelCeilingMicros() {
        return read(TRAVEL_CEILING_MICROS);
    }

    public static boolean logPlanHeartbeat() {
        return read(LOG_PLAN_HEARTBEAT);
    }

    public static int heartbeatCycles() {
        return read(HEARTBEAT_CYCLES);
    }

    public static long scriptAllocationBytes() {
        return read(SCRIPT_ALLOCATION_MIB) * 1_048_576L;
    }

    public static long scriptCumulativeAllocationBytes() {
        return read(SCRIPT_CUMULATIVE_MIB) * 1_048_576L;
    }

    public static int maxBuildCells() {
        return read(MAX_BUILD_CELLS);
    }

    public static boolean simpleConstruction() {
        return read(SIMPLE_CONSTRUCTION);
    }

    public static long maxBlueprintVolume() {
        return read(MAX_BLUEPRINT_VOLUME);
    }

    public static int drawSeconds() {
        return read(DRAW_SECONDS);
    }

    public static List<? extends Number> buildingHaste() {
        return read(BUILDING_HASTE);
    }

    public static int surfaceSmoothingRadius() {
        return read(SURFACE_SMOOTHING_RADIUS);
    }

    public static double surfaceCurvatureDegrees() {
        return read(SURFACE_CURVATURE_DEGREES);
    }

    public static int subdistrictMinCells() {
        return read(SUBDISTRICT_MIN_CELLS);
    }

    public static int maxDistrictCells() {
        return read(MAX_DISTRICT_CELLS);
    }

    /** The configured premium chance baselines and caps; falls back to the defaults if the list is empty. */
    public static PremiumChance.Settings premiumChanceSettings() {
        List<Double> baselines = new ArrayList<>();
        for (Number value : read(PREMIUM_LEVEL_BASELINES)) {
            baselines.add(value.doubleValue());
        }
        if (baselines.isEmpty()) {
            baselines.addAll(PremiumChance.DEFAULT_LEVEL_BASELINES);
        }
        return new PremiumChance.Settings(baselines, read(PREMIUM_FACILITY_BONUS_CAP), read(PREMIUM_TOTAL_CAP));
    }

    /** The configured ceilings on facility-side building effects, including the farm trait keys. */
    public static FacilityEffectSettings facilityEffectSettings() {
        Map<ResourceLocation, Double> customCaps = new LinkedHashMap<>();
        customCaps.put(FacilityEffectKeys.WORK_TIME_REDUCTION, read(WORK_TIME_REDUCTION_CAP));
        customCaps.put(FacilityEffectKeys.WORKER_MOOD, read(WORKER_MOOD_CAP));
        customCaps.put(FacilityEffectKeys.EXTRA_SEED, read(EXTRA_SEED_CAP));
        customCaps.put(FacilityEffectKeys.FIRST_HARVEST_DEPOSIT, read(FIRST_HARVEST_DEPOSIT_CAP));
        customCaps.put(FacilityEffectKeys.MOISTURE_DECAY_REDUCTION, read(MOISTURE_DECAY_CAP));
        customCaps.put(FacilityEffectKeys.IRRIGATION_REACH, read(IRRIGATION_REACH_CAP));
        customCaps.put(FacilityEffectKeys.ROAD_CROWD, read(ROAD_CROWD_CAP));
        customCaps.put(FacilityEffectKeys.ROAD_SCENERY, read(ROAD_SCENERY_CAP));
        return new FacilityEffectSettings(read(EFFECT_OUTPUT_COUNT_CAP), read(EFFECT_HIGH_TIER_CHANCE_CAP),
            read(EFFECT_PREMIUM_CHANCE_CAP), read(EFFECT_SCENERY_CAP), customCaps);
    }

    public static double workTimeReductionCap() {
        return read(WORK_TIME_REDUCTION_CAP);
    }

    public static double workerMoodCap() {
        return read(WORKER_MOOD_CAP);
    }

    public static double extraSeedCap() {
        return read(EXTRA_SEED_CAP);
    }

    public static double firstHarvestDepositCap() {
        return read(FIRST_HARVEST_DEPOSIT_CAP);
    }

    public static double moistureDecayCap() {
        return read(MOISTURE_DECAY_CAP);
    }

    public static double irrigationReachCap() {
        return read(IRRIGATION_REACH_CAP);
    }

    public static double roadCrowdCap() {
        return read(ROAD_CROWD_CAP);
    }

    public static double roadSceneryCap() {
        return read(ROAD_SCENERY_CAP);
    }

    /** Deprecated: no longer read; trait panels no longer cap their rows. Kept for old config compatibility. */
    public static int traitRowsPerPanel() {
        return read(TRAIT_ROWS_PER_PANEL);
    }

    /** Most premium seed portions one experimental shed subarea yields per game day. */
    public static int shedPremiumSeedDailyCap() {
        return read(SHED_PREMIUM_SEED_DAILY_CAP);
    }

    /** Premium seed portions one harvested plant or cell yields inside an experimental shed. */
    public static int shedPremiumSeedPerCell() {
        return read(SHED_PREMIUM_SEED_PER_CELL);
    }

    /** Growth event rate multiplier for crops inside an active experimental shed subarea. */
    public static double shedGrowthMultiplier() {
        return read(SHED_GROWTH_MULTIPLIER);
    }

    /**
     * Whether an experimental shed with its daily premium seed quota spent falls back to an ordinary field
     * harvest instead of refusing the ripe crop.
     */
    public static boolean shedFallbackOrdinaryHarvest() {
        return read(SHED_FALLBACK_ORDINARY_HARVEST);
    }

    /** The configured space-tier to facility-level mapping; falls back to the defaults if the list is empty. */
    public static List<Integer> facilityTierLevels() {
        List<Integer> levels = new ArrayList<>();
        for (Number value : read(FACILITY_TIER_LEVELS)) {
            levels.add((int) Math.round(value.doubleValue()));
        }
        return levels.isEmpty() ? FacilityLevels.DEFAULT_TIER_LEVELS : List.copyOf(levels);
    }

    /** The configured main output count bonus per facility level; falls back to the defaults if the list is empty. */
    public static List<Double> facilityLevelOutputBonuses() {
        List<Double> bonuses = new ArrayList<>();
        for (Number value : read(FACILITY_LEVEL_OUTPUT_BONUSES)) {
            bonuses.add(value.doubleValue());
        }
        return bonuses.isEmpty() ? FacilityLevels.DEFAULT_OUTPUT_BONUSES : List.copyOf(bonuses);
    }

    /**
     * The configured crop-plan kind effects and their ceilings, cleaned once per distinct set of raw values: a
     * missing kind is zero, a non-finite or negative value is zero, and a value above its cap is cut to the cap.
     */
    public static CropPlanEffects.Settings cropPlan() {
        Map<CropPlan.Kind, CropPlanEffects.Effect> kinds = new EnumMap<>(CropPlan.Kind.class);
        for (Map.Entry<CropPlan.Kind, CropPlanKindValues> entry : CROP_PLAN_KINDS.entrySet()) {
            CropPlanKindValues values = entry.getValue();
            kinds.put(entry.getKey(), new CropPlanEffects.Effect(read(values.growthSpeed()), read(values.scenery()),
                read(values.premiumChance()), read(values.output())));
        }
        CropPlanEffects.Caps caps = new CropPlanEffects.Caps(read(CROP_PLAN_GROWTH_CAP),
            read(CROP_PLAN_SCENERY_CAP), read(CROP_PLAN_PREMIUM_CAP), read(CROP_PLAN_OUTPUT_CAP));
        CropPlanEffects.Settings raw = new CropPlanEffects.Settings(kinds, caps);
        CropPlanEffects.Settings known = cropPlanRaw;
        CropPlanEffects.Settings cleaned = cropPlanClean;
        if (cleaned != null && raw.equals(known)) {
            return cleaned;
        }
        cleaned = CropPlanEffects.sanitize(kinds, caps);
        cropPlanRaw = raw;
        cropPlanClean = cleaned;
        return cleaned;
    }

    private static <T> T read(ModConfigSpec.ConfigValue<T> value) {
        return SPEC.isLoaded() ? value.get() : value.getDefault();
    }
}
