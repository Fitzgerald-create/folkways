package io.github.izakyl.folkways.vanilla.farming;

import io.github.izakyl.folkways.core.FolkwaysConfig;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluator;
import io.github.izakyl.folkways.core.building.api.BuildingInput;
import io.github.izakyl.folkways.core.building.api.BuildingMetrics;
import io.github.izakyl.folkways.core.building.api.BuildingProfile;
import io.github.izakyl.folkways.core.building.api.BuildingProfiles;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffectSource;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import io.github.izakyl.folkways.core.build.district.Subareas;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.effect.Effects;
import io.github.izakyl.folkways.core.feed.api.FeedQuality;
import io.github.izakyl.folkways.core.front.api.PastDay;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.engine.colony.ColonySettings;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyZone;
import io.github.izakyl.folkways.core.parcel.api.CropPlan;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.parcel.api.ParcelSettings;
import io.github.izakyl.folkways.core.quality.api.QualityApi;
import io.github.izakyl.folkways.core.quality.api.QualityDefinitions;
import io.github.izakyl.folkways.core.quality.api.QualityPropagation;
import io.github.izakyl.folkways.core.quality.api.QualityRoll;
import io.github.izakyl.folkways.core.quality.api.QualityTags;
import io.github.izakyl.folkways.core.resident.api.Body;
import io.github.izakyl.folkways.core.testing.TestWorker;
import io.github.izakyl.folkways.core.world.api.Stances;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import io.github.izakyl.folkways.core.work.api.Outcome;
import io.github.izakyl.folkways.core.work.api.Worker;
import io.github.izakyl.folkways.core.work.internal.Commit;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.github.izakyl.folkways.vanilla.person.PersonBody;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BeetrootBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.event.level.block.CropGrowEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The experimental shed and the two premium seed paths: its trait chain and thresholds, the three new metrics, the
 * persisted daily quota, slower growth, shed harvests that yield only premium seed-shape items, the product-is-seed
 * floor on premium-sown cells, and restored recognition of saved premium seeds.
 */
@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class FarmShedGameTests {

    private static final ResourceLocation CARROTS = ResourceLocation.withDefaultNamespace("carrots");
    private static final ResourceLocation WHEAT = ResourceLocation.withDefaultNamespace("wheat");
    private static final ResourceLocation BEETROOTS = ResourceLocation.withDefaultNamespace("beetroots");
    private static final ResourceLocation BERRIES = ResourceLocation.withDefaultNamespace("sweet_berry_bush");
    private static final String ROLE = ParcelRoles.CROP_PLOT.toString();
    private static final String PARCEL = "shed";

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(FarmShedGameTests.class);
    }

    private record Published(UUID facility, ResourceLocation type, BuildingEvaluation area,
            Map<String, BuildingEvaluation> subareas) implements FacilityEffectSource {

        @Override
        public Optional<BuildingEvaluation> evaluation(UUID found, ResourceLocation facilityType) {
            return found.equals(facility) && facilityType.equals(type) ? Optional.of(area) : Optional.empty();
        }

        @Override
        public Map<String, BuildingEvaluation> subareaEvaluations(UUID found, ResourceLocation facilityType) {
            return found.equals(facility) && facilityType.equals(type) ? subareas : Map.of();
        }
    }

    private static final class Zone implements AutoCloseable {
        final ServerLevel level;
        final Colony colony;
        final ColonyFront front;
        final ColonyZone zone;
        final Set<BlockPos> cells;

        Zone(GameTestHelper helper, BlockPos... grounds) {
            this.level = helper.getLevel();
            this.colony = Colonies.mint(level.getServer());
            this.front = ColonyFront.of(colony);
            Set<BlockPos> chosen = new LinkedHashSet<>();
            for (BlockPos ground : grounds) {
                chosen.add(ground.immutable());
                level.setBlockAndUpdate(ground, Blocks.FARMLAND.defaultBlockState());
                level.setBlockAndUpdate(ground.above(), Blocks.AIR.defaultBlockState());
            }
            if (chosen.isEmpty()) {
                throw new AssertionError("a farm zone needs a cell");
            }
            this.cells = Set.copyOf(chosen);
            ColonySettings settings = ColonySettings.empty().with(FarmingContent.CROP,
                new ColonySettings.Value.Choice(WHEAT));
            this.zone = front.addZone(level, FarmingContent.PLOT, cells, settings)
                .orElseThrow(() -> new AssertionError("the farm shed zone is drawn"));
            if (front.addParcel(level, zone.id(), new Parcel(PARCEL, ParcelRoles.CROP_PLOT, cells,
                    ParcelSettings.empty(), Optional.of("Shed"))).isEmpty()) {
                throw new AssertionError("the shed parcel is kept");
            }
            FarmPresence.traitsFor(level, zone.id()).orElseThrow(
                () -> new AssertionError("the farm presence exposes its trait state"))
                .ensureSubarea(PARCEL, level.getDayTime() / 24000L);
        }

        UUID facility() {
            return zone.id();
        }

        FarmTraitState traits() {
            return FarmPresence.traitsFor(level, zone.id()).orElseThrow();
        }

        @Override
        public void close() {
            ColonyFront.forget(colony.id());
            colony.raze();
            Subareas.forgetAll();
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> ModConfigSpec.ConfigValue<T> config(String path) {
        Object value = FolkwaysConfig.SPEC.getValues().get(path);
        if (!(value instanceof ModConfigSpec.ConfigValue<?>)) {
            throw new AssertionError("missing config value " + path + ": " + value);
        }
        return (ModConfigSpec.ConfigValue<T>) value;
    }

    private static ItemStack premium(ItemStack stack) {
        QualityApi.declarePremiumOutput(stack);
        return stack;
    }

    private static int total(List<ItemStack> stacks) {
        return stacks.stream().mapToInt(ItemStack::getCount).sum();
    }

    private static int premiumCount(List<ItemStack> stacks) {
        return stacks.stream().filter(stack -> QualityApi.is(stack, QualityDefinitions.PREMIUM_ID))
            .mapToInt(ItemStack::getCount).sum();
    }

    private static BuildingMetrics shedMetrics(double shed, double cells, double canopy, double heat, double water,
            double light, double growing, double stations, double containers, double path, double cropCells) {
        return BuildingMetrics.builder()
            .metric("shed_subarea", shed, 1)
            .metric("subarea_cells", cells, 1)
            .metric("canopy_ratio", canopy, 9)
            .metric("heat_sources", heat, 1)
            .metric("water_sources", water, 1)
            .metric("light_level", light, 9)
            .metric("growing_cells", growing, 1)
            .metric("own_workstations", stations, 1)
            .metric("own_containers", containers, 1)
            .metric("path_cells", path, 1)
            .metric("crop_cells", cropCells, 1)
            .build();
    }

    private static BuildingMetrics baseShedMetrics() {
        return shedMetrics(1, 20, 0.90, 2, 2, 9, 1, 1, 1, 1, 9);
    }

    private static BuildingEvaluation evaluateShed(BuildingProfile profile, int grade, List<String> mechanisms,
            BuildingMetrics metrics) {
        return BuildingEvaluator.evaluateSubarea(profile, BuildingInput.builder(grade).self(metrics)
            .mechanisms(mechanisms).build());
    }

    private static BuildingEvaluation activeShed(BuildingProfile profile) {
        return evaluateShed(profile, 2, List.of("M03"), baseShedMetrics());
    }

    private static BuildingEvaluation emptyArea(BuildingProfile profile) {
        return BuildingEvaluator.evaluate(profile, BuildingInput.builder(2).self(BuildingMetrics.empty())
            .mechanisms(List.of("M03")).build());
    }

    private static void assertNotActive(GameTestHelper helper, BuildingProfile profile, String label, int grade,
            List<String> mechanisms, BuildingMetrics metrics) {
        BuildingEvaluation evaluation = evaluateShed(profile, grade, mechanisms, metrics);
        BuildingEvaluation.EntryResult entry = evaluation.entry(FarmShed.NODE).orElse(null);
        helper.assertTrue(entry != null && entry.status() != BuildingEvaluation.EntryStatus.ACTIVE,
            label + ": " + (entry == null ? "missing" : entry.status()));
    }

    private static void collectKeys(List<Line> lines, List<String> keys) {
        for (Line line : lines) {
            if (line instanceof Line.Text text) {
                walk(text.component(), keys);
            }
        }
    }

    private static void walk(Component component, List<String> keys) {
        if (component.getContents() instanceof TranslatableContents translated) {
            keys.add(translated.getKey());
            for (Object arg : translated.getArgs()) {
                if (arg instanceof Component child) {
                    walk(child, keys);
                }
            }
        }
        for (Component sibling : component.getSiblings()) {
            walk(sibling, keys);
        }
    }

    private static PlantNode plantNode(ServerLevel level, BlockPos ground, Crop crop, boolean preferPremium) {
        Job job = new Job(WorldPos.of(level, ground), List.of(ground), List.of(), Stances.WHEREVER, ground, ground,
            "", "", CropPlan.Kind.SINGLE, preferPremium);
        FieldChores chores = new FieldChores("plant", PlantNode::new, () -> { }, new PastDay());
        chores.settle(crop, List.of(job), Set.of(ground));
        return new PlantNode(new FarmNode.Chore(UUID.randomUUID(), crop, job, chores));
    }

    private static HarvestNode harvestNode(ServerLevel level, BlockPos ground, Crop crop, Optional<UUID> facility,
            String role, String parcel) {
        FieldChores chores = new FieldChores("harvest", HarvestNode::new, () -> { }, new PastDay(), cell -> facility);
        Job job = new Job(WorldPos.of(level, ground), List.of(ground.above()), List.of(), Stances.WHEREVER,
            ground, ground, role, parcel, CropPlan.Kind.SINGLE, false);
        return new HarvestNode(new FarmNode.Chore(UUID.randomUUID(), crop, job, chores, facility));
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void shedChainSitsOnItsOwnRowAndStaysOutOfTheAreaCard(GameTestHelper helper) {
        BuildingProfile profile = BuildingProfiles.required(FarmStyles.PROFILE);
        BuildingProfile.Node node = profile.node(FarmShed.NODE).orElseThrow(
            () -> new AssertionError("the experimental shed node is shipped"));
        helper.assertValueEqual(node.layer(), BuildingProfile.Node.Layer.STYLE, "the shed trait is a style node");
        helper.assertValueEqual(node.axisId(), "greenhouse", "the shed trait lives on the greenhouse style");
        helper.assertTrue(node.parents().equals(List.of("greenhouse", "four_season")),
            "the shed chains the greenhouse axis and requires four season: " + node.parents());
        helper.assertValueEqual(node.minGrade(), 2, "the shed requires grade two");
        helper.assertTrue(node.requiresMechanism().contains("M03"), "the shed requires mechanism M03");
        helper.assertTrue(node.effects().isEmpty(), "the shed carries no numeric trait effect");
        BuildingProfile.Chain chain = profile.chainOf(FarmShed.NODE).orElseThrow();
        helper.assertValueEqual(chain.id(), "shed_trial", "the shed owns the separate shed trial chain");
        helper.assertValueEqual(chain.panel(), "greenhouse", "the shed chain shows on the greenhouse panel");
        helper.assertTrue(chain.steps().equals(List.of("experimental_shed")),
            "the shed trial is a one-tier chain: " + chain.steps());

        BuildingEvaluation area = emptyArea(profile);
        helper.assertFalse(area.entry(FarmShed.NODE)
                .map(entry -> entry.status() == BuildingEvaluation.EntryStatus.ACTIVE).orElse(false),
            "a whole-area evaluation never activates the style-layer shed entry: "
                + area.entry(FarmShed.NODE).map(entry -> entry.status()));
        List<String> keys = new ArrayList<>();
        collectKeys(FarmCardLines.lines(profile, area, BuildingMetrics.empty(), 2), keys);
        helper.assertFalse(keys.contains("folkways.farm.node.experimental_shed"),
            "the area panel never lists the shed subarea trait: " + keys);

        UUID facility = new UUID(0L, 0x39A1L);
        BuildingEvaluation subarea = activeShed(profile);
        helper.assertValueEqual(subarea.entry(FarmShed.NODE).orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "the satisfied subarea evaluation activates the shed");
        FacilityEffectSource previous = FacilityEffects.source();
        try {
            FacilityEffects.source(new Published(facility, FarmingContent.PLOT, area, Map.of(PARCEL, subarea)));
            FarmStyles.SubareaTraits summary = FarmStyles.subareaTraits(facility, PARCEL).orElseThrow();
            helper.assertTrue(summary.style().equals(Optional.of("greenhouse")),
                "the shed subarea reads as a greenhouse: " + summary.style());
            helper.assertTrue(summary.traits().stream().anyMatch(row -> row.chain().equals("shed_trial")
                    && row.node().equals("experimental_shed") && row.tier() == 1 && row.total() == 1),
                "the subarea menu shows the experimental shed trait row: " + summary.traits());
        } finally {
            FacilityEffects.source(previous);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void shedThresholdsRequireEveryConditionAndItsParent(GameTestHelper helper) {
        BuildingProfile profile = BuildingProfiles.required(FarmStyles.PROFILE);
        List<String> mechanisms = List.of("M03");
        BuildingEvaluation active = evaluateShed(profile, 2, mechanisms, baseShedMetrics());
        helper.assertValueEqual(active.entry(FarmShed.NODE).orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "all shed thresholds met activate the trait");
        helper.assertValueEqual(active.style().matched().orElse(""), "greenhouse",
            "the shed subarea matches the greenhouse style");

        assertNotActive(helper, profile, "a subarea that is not a shed kind", 2, mechanisms,
            shedMetrics(0, 20, 0.90, 2, 2, 9, 1, 1, 1, 1, 9));
        assertNotActive(helper, profile, "an area below nine cells", 2, mechanisms,
            shedMetrics(1, 8, 0.90, 2, 2, 9, 1, 1, 1, 1, 9));
        assertNotActive(helper, profile, "an area above forty-eight cells", 2, mechanisms,
            shedMetrics(1, 49, 0.90, 2, 2, 9, 1, 1, 1, 1, 9));
        assertNotActive(helper, profile, "a canopy below 0.85", 2, mechanisms,
            shedMetrics(1, 20, 0.84, 2, 2, 9, 1, 1, 1, 1, 9));
        assertNotActive(helper, profile, "only one heat source", 2, mechanisms,
            shedMetrics(1, 20, 0.90, 1, 2, 9, 1, 1, 1, 1, 9));
        assertNotActive(helper, profile, "only one water source", 2, mechanisms,
            shedMetrics(1, 20, 0.90, 2, 1, 9, 1, 1, 1, 1, 9));
        assertNotActive(helper, profile, "light below nine", 2, mechanisms,
            shedMetrics(1, 20, 0.90, 2, 2, 8, 1, 1, 1, 1, 9));
        assertNotActive(helper, profile, "no growing cell", 2, mechanisms,
            shedMetrics(1, 20, 0.90, 2, 2, 9, 0, 1, 1, 1, 9));
        assertNotActive(helper, profile, "no own workstation", 2, mechanisms,
            shedMetrics(1, 20, 0.90, 2, 2, 9, 1, 0, 1, 1, 9));
        assertNotActive(helper, profile, "no own container", 2, mechanisms,
            shedMetrics(1, 20, 0.90, 2, 2, 9, 1, 1, 0, 1, 9));
        BuildingEvaluation noParent = evaluateShed(profile, 2, mechanisms,
            shedMetrics(1, 20, 0.90, 2, 2, 9, 1, 1, 1, 0, 9));
        helper.assertValueEqual(noParent.entry(FarmShed.NODE).orElseThrow().status(),
            BuildingEvaluation.EntryStatus.PARENT_INACTIVE, "without four season the shed waits on its parent");
        BuildingEvaluation lowGrade = evaluateShed(profile, 1, mechanisms, baseShedMetrics());
        helper.assertValueEqual(lowGrade.entry(FarmShed.NODE).orElseThrow().status(),
            BuildingEvaluation.EntryStatus.GRADE_TOO_LOW, "grade one is too low for the shed");
        assertNotActive(helper, profile, "missing mechanism M03", 2, List.of(), baseShedMetrics());
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void shedQuotaStateResetsByDayAndLimitsSubareas(GameTestHelper helper) {
        FarmTraitState state = new FarmTraitState();
        state.ensureSubarea("shed-a", 10L);
        state.ensureSubarea("shed-b", 10L);
        helper.assertValueEqual(state.takeShedSeeds("missing", 10L, 1, 4), 0,
            "an unknown subarea takes no shed portion");
        helper.assertValueEqual(state.takeShedSeeds("shed-a", 10L, 0, 4), 0,
            "a zero request takes nothing");
        helper.assertValueEqual(state.takeShedSeeds("shed-a", 10L, 2, 0), 0,
            "a zero cap takes nothing");
        helper.assertValueEqual(state.takeShedSeeds("shed-a", 10L, 2, 4), 2,
            "the first shed harvest takes the wanted portions");
        helper.assertValueEqual(state.shedUsed("shed-a", 10L), 2, "the used count reads back");
        helper.assertValueEqual(state.takeShedSeeds("shed-a", 10L, 3, 4), 2,
            "a request above the remaining quota is truncated");
        helper.assertValueEqual(state.shedUsed("shed-a", 10L), 4, "the used count reaches the cap");
        helper.assertValueEqual(state.takeShedSeeds("shed-a", 10L, 1, 4), 0,
            "a spent quota grants nothing more today");
        helper.assertValueEqual(state.takeShedSeeds("shed-b", 10L, 1, 4), 1,
            "another subarea keeps its own quota");
        helper.assertValueEqual(state.shedUsed("shed-a", 11L), 0, "a new day reads no used quota");
        helper.assertValueEqual(state.takeShedSeeds("shed-a", 11L, 4, 4), 4,
            "the shed quota resets on the next day");

        FarmTraitState loaded = FarmTraitState.load(state.save());
        helper.assertValueEqual(loaded.shedUsed("shed-a", 11L), 4,
            "the shed quota survives a save and load");
        helper.assertValueEqual(loaded.takeShedSeeds("shed-a", 11L, 1, 4), 0,
            "the saved spent quota still refuses on the same day");
        helper.assertValueEqual(loaded.takeShedSeeds("shed-a", 12L, 1, 4), 1,
            "the saved quota resets on the following day");

        CompoundTag legacy = state.save();
        ListTag subareas = legacy.getList("subareas", Tag.TAG_COMPOUND);
        CompoundTag first = subareas.getCompound(0).copy();
        first.remove("shed_day");
        first.remove("shed_count");
        subareas.set(0, first);
        legacy.put("subareas", subareas);
        FarmTraitState old = FarmTraitState.load(legacy);
        helper.assertValueEqual(old.shedUsed("shed-a", 11L), 0,
            "a record without shed counters loads as unused");
        helper.assertValueEqual(old.takeShedSeeds("shed-a", 11L, 2, 4), 2,
            "a record without shed counters can still take the day's shed quota");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void shedMetricsReportKindWorkstationsAndContainers(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 2, 2));
        Set<BlockPos> cells = new LinkedHashSet<>();
        for (int x = 0; x < 3; x++) {
            for (int z = 0; z < 3; z++) {
                BlockPos ground = origin.offset(x, 0, z);
                level.setBlockAndUpdate(ground, Blocks.GRASS_BLOCK.defaultBlockState());
                level.setBlockAndUpdate(ground.above(), Blocks.AIR.defaultBlockState());
                cells.add(ground.immutable());
            }
        }
        level.setBlockAndUpdate(origin.above(), Blocks.CRAFTING_TABLE.defaultBlockState());
        level.setBlockAndUpdate(origin.offset(1, 0, 0).above(), Blocks.CHEST.defaultBlockState());
        Parcel shed = new Parcel("shed", ParcelRoles.CROP_PLOT, cells, ParcelSettings.empty(),
            Optional.of("Shed")).withKind(Optional.of(FarmShed.KIND));
        FarmTraitMetrics.SubareaScan scan = FarmTraitMetrics.subarea(level, shed, 2, 8, 12);
        BuildingMetrics metrics = scan.metrics(0, false);
        helper.assertValueEqual(metrics.of("shed_subarea").orElseThrow().value(), 1.0D,
            "a farm.shed parcel reports the shed subarea metric");
        helper.assertValueEqual(metrics.of("own_workstations").orElseThrow().value(), 1.0D,
            "a workstation inside the parcel is counted as its own");
        helper.assertValueEqual(metrics.of("own_containers").orElseThrow().value(), 1.0D,
            "a container inside the parcel is counted as its own");
        helper.assertValueEqual(scan.ownWorkstations, 1, "the scan reports one own workstation");
        helper.assertValueEqual(scan.ownContainers, 1, "the scan reports one own container");

        Parcel other = new Parcel("other", ParcelRoles.CROP_PLOT, cells, ParcelSettings.empty(),
            Optional.of("Other")).withKind(Optional.empty());
        BuildingMetrics plain = FarmTraitMetrics.subarea(level, other, 2, 8, 12).metrics(0, false);
        helper.assertValueEqual(plain.of("shed_subarea").orElseThrow().value(), 0.0D,
            "a parcel of another kind is not a shed subarea");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 200)
    public static void growthSlowsInsideAnActiveShedAndRecoversWhenItLapses(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos ground = helper.absolutePos(new BlockPos(2, 2, 2));
        Zone fixture = new Zone(helper, ground);
        FacilityEffectSource previous = FacilityEffects.source();
        ModConfigSpec.ConfigValue<Double> multiplier = config("buildings.shedGrowthMultiplier");
        double original = multiplier.get();
        try {
            multiplier.set(0.5D);
            helper.assertTrue(Math.abs(FolkwaysConfig.shedGrowthMultiplier() - 0.5D) < 1.0E-9D,
                "the shed growth multiplier reads the configured value");
            BuildingProfile profile = BuildingProfiles.required(FarmStyles.PROFILE);
            BuildingEvaluation area = emptyArea(profile);
            FacilityEffects.source(new Published(fixture.facility(), FarmingContent.PLOT, area,
                Map.of(PARCEL, activeShed(profile))));
            BlockPos base = ground.above();
            level.setBlockAndUpdate(base, Blocks.WHEAT.defaultBlockState());
            helper.assertTrue(FarmShed.activeAt(level, base),
                "an active shed covers its crop cell: site=" + FarmPresence.siteAt(level, ground));
            int trials = 4000;
            int blocked = 0;
            for (long seed = 0; seed < trials; seed++) {
                level.random.setSeed(seed * 0x9E3779B97F4A7C15L + 0x1234567L);
                CropGrowEvent.Pre event = new CropGrowEvent.Pre(level, base, level.getBlockState(base));
                FarmShed.preGrow(event);
                if (event.getResult() == CropGrowEvent.Pre.Result.DO_NOT_GROW) {
                    blocked++;
                }
            }
            helper.assertTrue(blocked > trials * 0.4 && blocked < trials * 0.6,
                "an active shed halves random crop growth: " + blocked + "/" + trials);

            BlockPos outside = base.offset(20, 0, 0);
            int outsideBlocked = 0;
            for (long seed = 0; seed < 1000; seed++) {
                level.random.setSeed(seed * 0x9E3779B97F4A7C15L + 0x1234567L);
                CropGrowEvent.Pre event = new CropGrowEvent.Pre(level, outside, Blocks.WHEAT.defaultBlockState());
                FarmShed.preGrow(event);
                if (event.getResult() == CropGrowEvent.Pre.Result.DO_NOT_GROW) {
                    outsideBlocked++;
                }
            }
            helper.assertValueEqual(outsideBlocked, 0, "growth outside a shed parcel is never cancelled");

            BuildingEvaluation lapsed = evaluateShed(profile, 2, List.of("M03"),
                shedMetrics(1, 20, 0.90, 2, 2, 9, 1, 1, 0, 1, 9));
            helper.assertFalse(FarmShed.active(lapsed), "a missing container lapses the shed");
            FacilityEffects.source(new Published(fixture.facility(), FarmingContent.PLOT, area,
                Map.of(PARCEL, lapsed)));
            int recovered = 0;
            for (long seed = 0; seed < 1000; seed++) {
                level.random.setSeed(seed * 0x9E3779B97F4A7C15L + 0x1234567L);
                CropGrowEvent.Pre event = new CropGrowEvent.Pre(level, base, Blocks.WHEAT.defaultBlockState());
                FarmShed.preGrow(event);
                if (event.getResult() == CropGrowEvent.Pre.Result.DO_NOT_GROW) {
                    recovered++;
                }
            }
            helper.assertValueEqual(recovered, 0, "growth recovers fully once the shed traits lapse");
        } finally {
            multiplier.set(original);
            FacilityEffects.source(previous);
            fixture.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 200)
    public static void shedHarvestYieldsOnlyPremiumProductForProductIsSeed(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos ground = helper.absolutePos(new BlockPos(2, 2, 2));
        BlockPos base = ground.above();
        Zone fixture = new Zone(helper, ground);
        FacilityEffectSource previous = FacilityEffects.source();
        ModConfigSpec.ConfigValue<Integer> cap = config("buildings.shedPremiumSeedDailyCap");
        int originalCap = cap.get();
        long originalTime = level.getDayTime();
        Body body = PersonBody.RESIDENT.get().create(level);
        try {
            cap.set(4);
            BuildingProfile profile = BuildingProfiles.required(FarmStyles.PROFILE);
            FacilityEffects.source(new Published(fixture.facility(), FarmingContent.PLOT, emptyArea(profile),
                Map.of(PARCEL, activeShed(profile))));
            long today = level.getDayTime() / 24000L;
            Crop carrots = Crop.of(level, ground, CARROTS).orElseThrow();
            body.mob().setPos(ground.getCenter());
            for (int harvest = 1; harvest <= 4; harvest++) {
                level.setBlockAndUpdate(ground, Blocks.FARMLAND.defaultBlockState());
                level.setBlockAndUpdate(base, Blocks.CARROTS.defaultBlockState().setValue(CropBlock.AGE, 7));
                Worker worker = TestWorker.of(body).pack(new SimpleContainer(9)).effects(Effects.NONE);
                Outcome outcome = Commit.run(level,
                    harvestNode(level, ground, carrots, Optional.of(fixture.facility()), ROLE, PARCEL), worker);
                helper.assertTrue(outcome instanceof Outcome.Done, "the shed carrot harvest is done: " + outcome);
                List<ItemStack> made = ((Outcome.Done) outcome).made();
                helper.assertValueEqual(total(made), 1, "one carrot plant yields one shed portion: " + made);
                helper.assertTrue(made.stream().allMatch(stack -> stack.is(Items.CARROT)),
                    "the product-is-seed shed yields carrots only: " + made);
                helper.assertValueEqual(premiumCount(made), 1, "the shed carrot portion is premium: " + made);
                helper.assertValueEqual(fixture.traits().shedUsed(PARCEL, today), harvest,
                    "each shed harvest spends one portion of the daily quota");
            }
            ModConfigSpec.ConfigValue<Boolean> fallback = config("buildings.shedFallbackOrdinaryHarvest");
            boolean originalFallback = fallback.get();
            level.setBlockAndUpdate(base, Blocks.CARROTS.defaultBlockState().setValue(CropBlock.AGE, 7));
            fallback.set(false);
            Worker spent = TestWorker.of(body).pack(new SimpleContainer(9)).effects(Effects.NONE);
            Outcome refused = Commit.run(level,
                harvestNode(level, ground, carrots, Optional.of(fixture.facility()), ROLE, PARCEL), spent);
            helper.assertTrue(refused instanceof Outcome.Failed failed && failed.why() == FarmRefusal.SHED_QUOTA_SPENT,
                "a spent quota refuses the harvest when the fallback is off: " + refused);
            helper.assertTrue(level.getBlockState(base).is(Blocks.CARROTS)
                && level.getBlockState(base).getValue(CropBlock.AGE) == 7,
                "the ripe carrots stay standing when the quota is spent and the fallback is off");

            fallback.set(true);
            level.setBlockAndUpdate(base, Blocks.CARROTS.defaultBlockState().setValue(CropBlock.AGE, 7));
            Outcome ordinary = Commit.run(level,
                harvestNode(level, ground, carrots, Optional.of(fixture.facility()), ROLE, PARCEL),
                TestWorker.of(body).pack(new SimpleContainer(9)).effects(Effects.NONE));
            helper.assertTrue(ordinary instanceof Outcome.Done,
                "a spent quota falls back to an ordinary harvest: " + ordinary);
            List<ItemStack> plain = ((Outcome.Done) ordinary).made();
            helper.assertTrue(plain.stream().anyMatch(stack -> stack.is(Items.CARROT)),
                "the fallback harvest still yields carrots: " + plain);
            helper.assertValueEqual(premiumCount(plain), 0,
                "the fallback harvest is an ordinary field harvest without the premium guarantee: " + plain);
            helper.assertFalse(level.getBlockState(base).is(Blocks.CARROTS),
                "the fallback harvest clears the ripe crop from the cell");
            helper.assertValueEqual(fixture.traits().shedUsed(PARCEL, today), 4,
                "the fallback harvest spends no further shed quota");
            fallback.set(originalFallback);

            level.setDayTime(originalTime + 24000L);
            level.setBlockAndUpdate(base, Blocks.CARROTS.defaultBlockState().setValue(CropBlock.AGE, 7));
            Worker tomorrow = TestWorker.of(body).pack(new SimpleContainer(9)).effects(Effects.NONE);
            Outcome reset = Commit.run(level,
                harvestNode(level, ground, carrots, Optional.of(fixture.facility()), ROLE, PARCEL), tomorrow);
            helper.assertTrue(reset instanceof Outcome.Done, "the next day restores the shed harvest: " + reset);
            List<ItemStack> again = ((Outcome.Done) reset).made();
            helper.assertValueEqual(total(again), 1, "the next day yields one premium portion again");
            helper.assertValueEqual(premiumCount(again), 1, "the next day's shed carrot is premium");
        } finally {
            level.setDayTime(originalTime);
            cap.set(originalCap);
            FacilityEffects.source(previous);
            body.mob().discard();
            fixture.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 200)
    public static void shedHarvestYieldsOnlyPremiumSeparateSeedsWithoutProduce(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos ground = helper.absolutePos(new BlockPos(2, 2, 2));
        BlockPos base = ground.above();
        Zone fixture = new Zone(helper, ground);
        FacilityEffectSource previous = FacilityEffects.source();
        ModConfigSpec.ConfigValue<Integer> cap = config("buildings.shedPremiumSeedDailyCap");
        int originalCap = cap.get();
        long originalTime = level.getDayTime();
        Body body = PersonBody.RESIDENT.get().create(level);
        try {
            cap.set(4);
            BuildingProfile profile = BuildingProfiles.required(FarmStyles.PROFILE);
            FacilityEffects.source(new Published(fixture.facility(), FarmingContent.PLOT, emptyArea(profile),
                Map.of(PARCEL, activeShed(profile))));
            long today = level.getDayTime() / 24000L;
            body.mob().setPos(ground.getCenter());
            Crop wheat = Crop.of(level, ground, WHEAT).orElseThrow();
            level.setBlockAndUpdate(ground, Blocks.FARMLAND.defaultBlockState());
            level.setBlockAndUpdate(base, Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 7));
            Outcome outcome = Commit.run(level,
                harvestNode(level, ground, wheat, Optional.of(fixture.facility()), ROLE, PARCEL),
                TestWorker.of(body).pack(new SimpleContainer(9)).effects(Effects.NONE));
            helper.assertTrue(outcome instanceof Outcome.Done, "the shed wheat harvest is done: " + outcome);
            List<ItemStack> made = ((Outcome.Done) outcome).made();
            helper.assertValueEqual(total(made), 1, "one wheat plant yields one shed portion: " + made);
            helper.assertTrue(made.stream().allMatch(stack -> stack.is(Items.WHEAT_SEEDS)),
                "the separate-seed shed yields its seeds and no wheat produce: " + made);
            helper.assertValueEqual(premiumCount(made), 1, "the shed wheat seeds are premium: " + made);
            helper.assertValueEqual(fixture.traits().shedUsed(PARCEL, today), 1,
                "the wheat harvest spends one shed portion");
            helper.assertValueEqual(fixture.traits().takeShedSeeds(PARCEL, today, 3, 4), 3,
                "the rest of the daily shed quota is taken");

            ModConfigSpec.ConfigValue<Boolean> fallback = config("buildings.shedFallbackOrdinaryHarvest");
            boolean originalFallback = fallback.get();
            ModConfigSpec.ConfigValue<Double> totalCap = config("quality.totalCap");
            double originalQualityCap = totalCap.get();
            level.setBlockAndUpdate(base, Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 7));
            fallback.set(false);
            Outcome refused = Commit.run(level,
                harvestNode(level, ground, wheat, Optional.of(fixture.facility()), ROLE, PARCEL),
                TestWorker.of(body).pack(new SimpleContainer(9)).effects(Effects.NONE));
            helper.assertTrue(refused instanceof Outcome.Failed failed && failed.why() == FarmRefusal.SHED_QUOTA_SPENT,
                "a spent quota refuses the wheat harvest when the fallback is off: " + refused);
            helper.assertTrue(level.getBlockState(base).is(Blocks.WHEAT),
                "the ripe wheat stays standing when the quota is spent and the fallback is off");

            fallback.set(true);
            totalCap.set(0.0D);
            level.setBlockAndUpdate(base, Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 7));
            Outcome ordinary = Commit.run(level,
                harvestNode(level, ground, wheat, Optional.of(fixture.facility()), ROLE, PARCEL),
                TestWorker.of(body).pack(new SimpleContainer(9)).effects(Effects.NONE));
            helper.assertTrue(ordinary instanceof Outcome.Done,
                "a spent quota falls back to an ordinary wheat harvest: " + ordinary);
            List<ItemStack> plain = ((Outcome.Done) ordinary).made();
            helper.assertTrue(plain.stream().anyMatch(stack -> stack.is(Items.WHEAT)),
                "the fallback wheat harvest yields grain: " + plain);
            helper.assertValueEqual(premiumCount(plain), 0,
                "the fallback wheat harvest forces no premium outcome: " + plain);
            helper.assertTrue(plain.stream().filter(stack -> stack.is(Items.WHEAT_SEEDS))
                    .allMatch(stack -> QualityApi.id(stack).isEmpty()),
                "the fallback wheat seeds carry no premium mark: " + plain);
            helper.assertFalse(level.getBlockState(base).is(Blocks.WHEAT),
                "the fallback harvest clears the ripe wheat from the cell");
            totalCap.set(originalQualityCap);
            fallback.set(originalFallback);

            level.setDayTime(originalTime + 24000L);
            level.setBlockAndUpdate(ground, Blocks.FARMLAND.defaultBlockState());
            level.setBlockAndUpdate(base, Blocks.BEETROOTS.defaultBlockState().setValue(BeetrootBlock.AGE, 3));
            Crop beetroots = Crop.of(level, ground, BEETROOTS).orElseThrow();
            Outcome beet = Commit.run(level,
                harvestNode(level, ground, beetroots, Optional.of(fixture.facility()), ROLE, PARCEL),
                TestWorker.of(body).pack(new SimpleContainer(9)).effects(Effects.NONE));
            helper.assertTrue(beet instanceof Outcome.Done, "the shed beetroot harvest is done: " + beet);
            List<ItemStack> beetMade = ((Outcome.Done) beet).made();
            helper.assertValueEqual(total(beetMade), 1, "one beetroot plant yields one shed portion");
            helper.assertTrue(beetMade.stream().allMatch(stack -> stack.is(Items.BEETROOT_SEEDS)),
                "beetroot is a separate-seed crop and yields beetroot seeds only: " + beetMade);
            helper.assertValueEqual(premiumCount(beetMade), 1, "the shed beetroot seeds are premium");
        } finally {
            level.setDayTime(originalTime);
            cap.set(originalCap);
            FacilityEffects.source(previous);
            body.mob().discard();
            fixture.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 200)
    public static void premiumPlanEndToEndSpendsPremiumSeedAndEarnsTheFloorUnderTotalCap(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos ground = helper.absolutePos(new BlockPos(2, 2, 2));
        BlockPos base = ground.above();
        level.setBlockAndUpdate(ground, Blocks.FARMLAND.defaultBlockState());
        level.setBlockAndUpdate(base, Blocks.AIR.defaultBlockState());
        ModConfigSpec.ConfigValue<Double> totalCap = config("quality.totalCap");
        double originalCap = totalCap.get();
        Body body = PersonBody.RESIDENT.get().create(level);
        try {
            totalCap.set(0.25D);
            Crop carrots = Crop.of(level, ground, CARROTS).orElseThrow();
            SimpleContainer pack = new SimpleContainer(9);
            pack.setItem(0, new ItemStack(Items.CARROT));
            pack.setItem(1, premium(new ItemStack(Items.CARROT)));
            TestWorker planter = TestWorker.of(body).pack(pack).effects(Effects.NONE);
            body.mob().setPos(ground.getX() + .5, ground.getY() + 1, ground.getZ() + .5);
            Outcome planted = Commit.run(level, plantNode(level, ground, carrots, true), planter);
            helper.assertTrue(planted instanceof Outcome.Done, "the premium-first plan plants: " + planted);
            helper.assertTrue(level.getBlockState(base).is(Blocks.CARROTS), "a carrot stands in the field cell");
            helper.assertTrue(pack.getItem(0).getCount() == 1
                    && !QualityApi.is(pack.getItem(0), QualityDefinitions.PREMIUM_ID),
                "the ordinary carrot is kept when the premium one is spent first");
            helper.assertTrue(pack.getItem(1).isEmpty(), "the premium carrot is spent as the seed");
            helper.assertTrue(CropCare.refresh(level).isPremiumSown(base),
                "the premium-first planting records the premium-sown mark");

            // The floor is numeric and does not spend the quality cap: even at a 25% total cap a two-piece
            // batch still gets exactly one premium piece and keeps its quantity.
            List<ItemStack> batch = ProduceSeedPremium.applyFloor(carrots,
                List.of(new ItemStack(Items.CARROT), new ItemStack(Items.CARROT)));
            helper.assertValueEqual(total(batch), 2, "the floor preserves quantity under the total cap");
            helper.assertValueEqual(premiumCount(batch), 1,
                "the floor sets exactly one premium piece even under the 25% total cap: " + batch);

            level.setBlockAndUpdate(base, Blocks.CARROTS.defaultBlockState().setValue(CropBlock.AGE, 7));
            level.random.setSeed(5L);
            Outcome harvested = Commit.run(level,
                harvestNode(level, ground, carrots, Optional.empty(), "", ""),
                TestWorker.of(body).pack(new SimpleContainer(9)).effects(Effects.NONE));
            helper.assertTrue(harvested instanceof Outcome.Done,
                "the premium-sown carrots are harvested: " + harvested);
            List<ItemStack> made = ((Outcome.Done) harvested).made();
            int count = total(made);
            helper.assertTrue(count >= 1 && made.stream().allMatch(stack -> stack.is(Items.CARROT)),
                "the carrot harvest yields carrots: " + made);
            helper.assertValueEqual(premiumCount(made), count >= 2 ? 1 : 0,
                "a premium-sown carrot batch of two or more sets one premium carrot under the cap: " + made);
            helper.assertFalse(CropCare.refresh(level).isPremiumSown(base),
                "harvesting clears the premium-sown mark");
        } finally {
            totalCap.set(originalCap);
            body.mob().discard();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 200)
    public static void ordinaryPlanEndToEndKeepsPremiumSeedAndEarnsNoFloor(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos ground = helper.absolutePos(new BlockPos(2, 2, 2));
        BlockPos base = ground.above();
        level.setBlockAndUpdate(ground, Blocks.FARMLAND.defaultBlockState());
        level.setBlockAndUpdate(base, Blocks.AIR.defaultBlockState());
        ModConfigSpec.ConfigValue<Double> totalCap = config("quality.totalCap");
        double originalCap = totalCap.get();
        Body body = PersonBody.RESIDENT.get().create(level);
        try {
            totalCap.set(0.25D);
            Crop carrots = Crop.of(level, ground, CARROTS).orElseThrow();
            SimpleContainer pack = new SimpleContainer(9);
            pack.setItem(0, new ItemStack(Items.CARROT));
            pack.setItem(1, premium(new ItemStack(Items.CARROT)));
            TestWorker planter = TestWorker.of(body).pack(pack).effects(Effects.NONE);
            body.mob().setPos(ground.getX() + .5, ground.getY() + 1, ground.getZ() + .5);
            Outcome planted = Commit.run(level, plantNode(level, ground, carrots, false), planter);
            helper.assertTrue(planted instanceof Outcome.Done, "the ordinary plan plants: " + planted);
            helper.assertTrue(level.getBlockState(base).is(Blocks.CARROTS), "a carrot stands in the field cell");
            helper.assertTrue(pack.getItem(0).isEmpty(),
                "with premium-first off the ordinary carrot is spent first");
            helper.assertTrue(pack.getItem(1).getCount() == 1
                    && QualityApi.is(pack.getItem(1), QualityDefinitions.PREMIUM_ID),
                "with premium-first off the premium carrot is left alone");
            helper.assertFalse(CropCare.refresh(level).isPremiumSown(base),
                "an ordinary planting records no premium-sown mark");

            level.setBlockAndUpdate(base, Blocks.CARROTS.defaultBlockState().setValue(CropBlock.AGE, 7));
            level.random.setSeed(5L);
            Outcome harvested = Commit.run(level,
                harvestNode(level, ground, carrots, Optional.empty(), "", ""),
                TestWorker.of(body).pack(new SimpleContainer(9)).effects(Effects.NONE));
            helper.assertTrue(harvested instanceof Outcome.Done, "the ordinary carrots are harvested: " + harvested);
            List<ItemStack> made = ((Outcome.Done) harvested).made();
            helper.assertTrue(total(made) >= 1 && made.stream().allMatch(stack -> stack.is(Items.CARROT)),
                "the carrot harvest yields carrots: " + made);
            helper.assertValueEqual(premiumCount(made), 0,
                "without a premium-sown mark no floor applies under the total cap: " + made);
        } finally {
            totalCap.set(originalCap);
            body.mob().discard();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void productIsSeedFloorKeepsBoundariesAndQuantity(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Crop carrots = Crop.of(level, helper.absolutePos(new BlockPos(1, 1, 1)), CARROTS).orElseThrow();
        List<ItemStack> none = ProduceSeedPremium.applyFloor(carrots, List.of());
        helper.assertTrue(none.isEmpty(), "an empty batch stays empty");

        List<ItemStack> one = ProduceSeedPremium.applyFloor(carrots, List.of(new ItemStack(Items.CARROT)));
        helper.assertValueEqual(total(one), 1, "one ordinary carrot keeps its count");
        helper.assertValueEqual(premiumCount(one), 0, "a single ordinary piece triggers no floor");

        List<ItemStack> onePremium = ProduceSeedPremium.applyFloor(carrots,
            List.of(premium(new ItemStack(Items.CARROT))));
        helper.assertValueEqual(total(onePremium), 1, "one premium carrot keeps its count");
        helper.assertValueEqual(premiumCount(onePremium), 1, "a single premium piece is not cleared");

        List<ItemStack> twoOrdinary = ProduceSeedPremium.applyFloor(carrots,
            List.of(new ItemStack(Items.CARROT, 2)));
        helper.assertValueEqual(total(twoOrdinary), 2, "two ordinary carrots keep their total");
        helper.assertValueEqual(premiumCount(twoOrdinary), 1, "a two-piece batch sets exactly one premium");
        helper.assertValueEqual(twoOrdinary.size(), 2, "the premium piece splits from the ordinary stack");

        List<ItemStack> mixed = ProduceSeedPremium.applyFloor(carrots, List.of(new ItemStack(Items.CARROT),
            premium(new ItemStack(Items.CARROT))));
        helper.assertValueEqual(total(mixed), 2, "a mixed two-piece batch keeps its total");
        helper.assertValueEqual(premiumCount(mixed), 1, "a mixed batch already satisfies the floor and stays put");
        helper.assertValueEqual(mixed.size(), 2, "a mixed batch keeps its two stacks");

        List<ItemStack> allPremium = ProduceSeedPremium.applyFloor(carrots,
            List.of(premium(new ItemStack(Items.CARROT, 2))));
        helper.assertValueEqual(total(allPremium), 2, "an all-premium batch keeps its total");
        helper.assertValueEqual(premiumCount(allPremium), 1, "an all-premium batch clears exactly one piece");
        helper.assertValueEqual(allPremium.size(), 2, "the cleared piece splits from the premium stack");

        List<ItemStack> withWheat = ProduceSeedPremium.applyFloor(carrots, List.of(new ItemStack(Items.WHEAT, 3),
            new ItemStack(Items.CARROT, 2)));
        helper.assertValueEqual(total(withWheat), 5, "non-seed items are not counted away");
        helper.assertValueEqual(premiumCount(withWheat), 1, "only the product-is-seed items take the floor");
        helper.assertTrue(withWheat.stream().filter(stack -> stack.is(Items.WHEAT))
                .allMatch(stack -> QualityApi.id(stack).isEmpty()),
            "unrelated items keep their quality untouched");

        List<ItemStack> carrotShed = ProduceSeedPremium.shedOutput(carrots, 3);
        helper.assertValueEqual(total(carrotShed), 3, "the shed scales product-is-seed output by its portions");
        helper.assertTrue(carrotShed.stream().allMatch(stack -> stack.is(Items.CARROT))
                && carrotShed.stream().allMatch(stack -> QualityApi.is(stack, QualityDefinitions.PREMIUM_ID)),
            "the shed product-is-seed output carries only premium carrots");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 200)
    public static void premiumSownBerriesEarnTheFloorRegardlessOfTotalCap(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos ground = helper.absolutePos(new BlockPos(2, 2, 2));
        BlockPos base = ground.above();
        level.setBlockAndUpdate(ground, Blocks.GRASS_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(base, Blocks.AIR.defaultBlockState());
        ModConfigSpec.ConfigValue<Double> totalCap = config("quality.totalCap");
        double originalCap = totalCap.get();
        Body body = PersonBody.RESIDENT.get().create(level);
        try {
            totalCap.set(0.0D);
            Crop berries = Crop.of(level, ground, BERRIES).orElseThrow();
            SimpleContainer pack = new SimpleContainer(9);
            pack.setItem(0, premium(new ItemStack(Items.SWEET_BERRIES)));
            TestWorker planter = TestWorker.of(body).pack(pack).effects(Effects.NONE);
            body.mob().setPos(ground.getX() + .5, ground.getY() + 1, ground.getZ() + .5);
            Outcome planted = Commit.run(level, plantNode(level, ground, berries, true), planter);
            helper.assertTrue(planted instanceof Outcome.Done, "the premium berry is planted: " + planted);
            helper.assertTrue(level.getBlockState(base).is(Blocks.SWEET_BERRY_BUSH),
                "a berry bush stands in the field cell");
            helper.assertTrue(CropCare.refresh(level).isPremiumSown(base),
                "planting a premium berry records the premium-sown mark");

            level.setBlockAndUpdate(base, Blocks.SWEET_BERRY_BUSH.defaultBlockState()
                .setValue(SweetBerryBushBlock.AGE, 3));
            level.random.setSeed(7L);
            Outcome harvested = Commit.run(level,
                harvestNode(level, ground, berries, Optional.empty(), "", ""),
                TestWorker.of(body).pack(new SimpleContainer(9)).effects(Effects.NONE));
            helper.assertTrue(harvested instanceof Outcome.Done, "the ripe bush is gathered: " + harvested);
            List<ItemStack> made = ((Outcome.Done) harvested).made();
            int count = total(made);
            helper.assertTrue(count >= 2 && count <= 3, "a full bush gives two or three berries: " + made);
            helper.assertTrue(premiumCount(made) == 1,
                "a premium-sown berry batch sets exactly one premium berry: " + made + " with total cap " + totalCap.get());
            helper.assertTrue(made.stream().allMatch(stack -> stack.is(Items.SWEET_BERRIES)),
                "only berries come from the bush: " + made);
            helper.assertFalse(CropCare.refresh(level).isPremiumSown(base),
                "gathering clears the premium-sown mark");
        } finally {
            totalCap.set(originalCap);
            body.mob().discard();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 200)
    public static void separateSeedPlantingNeverMarksAndHarvestNeverForcesPremium(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos ground = helper.absolutePos(new BlockPos(2, 2, 2));
        BlockPos base = ground.above();
        level.setBlockAndUpdate(ground, Blocks.FARMLAND.defaultBlockState());
        level.setBlockAndUpdate(base, Blocks.AIR.defaultBlockState());
        ModConfigSpec.ConfigValue<Double> totalCap = config("quality.totalCap");
        double originalCap = totalCap.get();
        Body body = PersonBody.RESIDENT.get().create(level);
        try {
            totalCap.set(0.0D);
            Crop wheat = Crop.of(level, ground, WHEAT).orElseThrow();
            SimpleContainer pack = new SimpleContainer(9);
            pack.setItem(0, premium(new ItemStack(Items.WHEAT_SEEDS)));
            TestWorker planter = TestWorker.of(body).pack(pack).effects(Effects.NONE);
            body.mob().setPos(ground.getX() + .5, ground.getY() + 1, ground.getZ() + .5);
            Outcome planted = Commit.run(level, plantNode(level, ground, wheat, true), planter);
            helper.assertTrue(planted instanceof Outcome.Done, "the premium wheat seed is planted: " + planted);
            helper.assertTrue(level.getBlockState(base).is(Blocks.WHEAT), "wheat stands in the field cell");
            helper.assertFalse(CropCare.refresh(level).isPremiumSown(base),
                "a separate-seed planting never records a premium-sown mark");

            level.setBlockAndUpdate(base, Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 7));
            level.random.setSeed(11L);
            Outcome harvested = Commit.run(level,
                harvestNode(level, ground, wheat, Optional.empty(), "", ""),
                TestWorker.of(body).pack(new SimpleContainer(9)).effects(Effects.NONE));
            helper.assertTrue(harvested instanceof Outcome.Done, "the ripe wheat is cut: " + harvested);
            List<ItemStack> made = ((Outcome.Done) harvested).made();
            helper.assertTrue(total(made) >= 2, "wheat drops its grain and seeds together: " + made);
            helper.assertValueEqual(premiumCount(made), 0,
                "a premium-sown separate seed never forces a premium outcome: " + made);
            helper.assertTrue(made.stream().filter(stack -> stack.is(Items.WHEAT_SEEDS))
                    .allMatch(stack -> QualityApi.id(stack).isEmpty()),
                "field wheat seeds carry no quality: " + made);
        } finally {
            totalCap.set(originalCap);
            body.mob().discard();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void restoredMarksRecognizeBothCropShapesAndSeedTags(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ItemStack oldSeeds = premium(new ItemStack(Items.WHEAT_SEEDS));
        helper.assertTrue(QualityApi.is(oldSeeds, QualityDefinitions.PREMIUM_ID),
            "a saved premium wheat seed keeps its quality mark");
        helper.assertTrue(QualityRoll.of(1.0D).eligible(Items.WHEAT_SEEDS),
            "wheat seeds are premium eligible again");
        helper.assertTrue(FeedQuality.of(oldSeeds) == FeedQuality.PREMIUM,
            "premium wheat seeds are recognized as premium feed again");
        helper.assertTrue(QualityPropagation.eligibleOutput(oldSeeds),
            "premium wheat seeds are eligible quality outputs");
        helper.assertFalse(QualityPropagation.eligibleIngredient(oldSeeds),
            "seeds stay out of ingredient quality propagation");
        ItemStack oldCarrot = premium(new ItemStack(Items.CARROT));
        helper.assertTrue(QualityApi.is(oldCarrot, QualityDefinitions.PREMIUM_ID),
            "a saved premium carrot keeps its quality mark");
        helper.assertTrue(FeedQuality.of(oldCarrot) == FeedQuality.PREMIUM,
            "premium carrots stay premium feed");
        helper.assertTrue(QualityRoll.of(1.0D).eligible(Items.CARROT),
            "carrots stay premium eligible");

        Set<Item> seeds = Set.of(Items.WHEAT_SEEDS, Items.BEETROOT_SEEDS, Items.MELON_SEEDS,
            Items.PUMPKIN_SEEDS, Items.TORCHFLOWER_SEEDS, Items.PITCHER_POD, Items.CARROT, Items.POTATO,
            Items.SWEET_BERRIES);
        for (Item item : seeds) {
            helper.assertTrue(new ItemStack(item).is(QualityTags.PREMIUM_SEED),
                item + " belongs to the premium seed allow-list");
            helper.assertTrue(new ItemStack(item).is(QualityTags.PREMIUM_ELIGIBLE),
                item + " enters premium eligibility through the seed tag");
        }
        helper.assertTrue(new ItemStack(Items.WHEAT_SEEDS).is(QualityTags.PREMIUM_FEED),
            "wheat seeds return to the premium feed tag");
        helper.assertFalse(new ItemStack(Items.OAK_SAPLING).is(QualityTags.PREMIUM_SEED),
            "saplings stay outside the shed seed allow-list");

        BlockPos at = helper.absolutePos(new BlockPos(1, 1, 1));
        Crop wheat = Crop.of(level, at, WHEAT).orElseThrow();
        Crop beetroots = Crop.of(level, at, BEETROOTS).orElseThrow();
        Crop carrots = Crop.of(level, at, CARROTS).orElseThrow();
        helper.assertTrue(SeparateSeedPremium.isSeparateSeed(wheat, Items.WHEAT_SEEDS),
            "wheat seeds are this crop's separate seeds");
        helper.assertFalse(SeparateSeedPremium.isSeparateSeed(wheat, Items.WHEAT),
            "wheat grain is not excluded as a seed");
        helper.assertTrue(SeparateSeedPremium.isSeparateSeed(beetroots, Items.BEETROOT_SEEDS),
            "beetroot seeds are this crop's separate seeds");
        helper.assertFalse(SeparateSeedPremium.isSeparateSeed(beetroots, Items.BEETROOT),
            "beetroot stays an ordinary product");
        helper.assertFalse(SeparateSeedPremium.isSeparateSeed(carrots, Items.CARROT),
            "the product-is-seed carrot belongs to the other path, never this exclusion gate");
        helper.assertTrue(FarmShed.allows(wheat) && FarmShed.allows(beetroots) && FarmShed.allows(carrots),
            "vanilla separate seeds and product-is-seed crops are allowed in the shed");

        List<ItemStack> seedOutput = SeparateSeedPremium.shedOutput(wheat, 2);
        helper.assertValueEqual(total(seedOutput), 2, "the shed scales separate-seed output by its portions");
        helper.assertTrue(seedOutput.stream().allMatch(stack -> stack.is(Items.WHEAT_SEEDS))
                && seedOutput.stream().allMatch(stack -> QualityApi.is(stack, QualityDefinitions.PREMIUM_ID)),
            "the shed separate-seed output carries only premium wheat seeds: " + seedOutput);
        helper.succeed();
    }
}
