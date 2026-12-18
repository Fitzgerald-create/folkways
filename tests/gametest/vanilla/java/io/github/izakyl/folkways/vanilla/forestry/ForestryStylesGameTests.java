package io.github.izakyl.folkways.vanilla.forestry;

import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.building.api.BuildingEffect;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.BuildingMetrics;
import io.github.izakyl.folkways.core.building.api.BuildingProfile;
import io.github.izakyl.folkways.core.building.api.BuildingProfiles;
import io.github.izakyl.folkways.core.building.api.EffectContext;
import io.github.izakyl.folkways.core.building.api.EffectScope;
import io.github.izakyl.folkways.core.building.api.FacilityEffectKeys;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffectLedger;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffectSource;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.engine.colony.ColonySettings;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyZone;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.parcel.api.ParcelSettings;
import io.github.izakyl.folkways.core.plan.api.Grown;
import io.github.izakyl.folkways.core.work.api.Node;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.github.izakyl.folkways.vanilla.forestry.stand.StandPlan;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class ForestryStylesGameTests {

    private static final ResourceLocation OAK = ResourceLocation.withDefaultNamespace("oak_sapling");
    private static final Set<ResourceLocation> ALLOWED_EFFECTS = Set.of(FacilityEffectKeys.PRIMARY_OUTPUT_COUNT,
        FacilityEffectKeys.PREMIUM_CHANCE, FacilityEffectKeys.SCENERY);

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(ForestryStylesGameTests.class);
    }

    private static void clearArea(ServerLevel level, BlockPos origin, int radiusX, int radiusZ, int height) {
        for (BlockPos floor : BlockPos.betweenClosed(origin.offset(-radiusX, 0, -radiusZ),
                origin.offset(radiusX, 0, radiusZ))) {
            level.setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
            for (int dy = 1; dy <= height; dy++) {
                level.setBlockAndUpdate(floor.above(dy), Blocks.AIR.defaultBlockState());
            }
        }
    }

    private static BlockState leaves(net.minecraft.world.level.block.Block block) {
        return block.defaultBlockState()
            .setValue(LeavesBlock.DISTANCE, 1).setValue(LeavesBlock.PERSISTENT, false);
    }

    private static void oakTree(ServerLevel level, BlockPos root) {
        level.setBlockAndUpdate(root, Blocks.DIRT.defaultBlockState());
        level.setBlockAndUpdate(root.above(), Blocks.OAK_LOG.defaultBlockState());
        level.setBlockAndUpdate(root.above(2), Blocks.OAK_LOG.defaultBlockState());
        level.setBlockAndUpdate(root.above(3), leaves(Blocks.OAK_LEAVES));
    }

    private static void birchTree(ServerLevel level, BlockPos root) {
        level.setBlockAndUpdate(root, Blocks.DIRT.defaultBlockState());
        level.setBlockAndUpdate(root.above(), Blocks.BIRCH_LOG.defaultBlockState());
        level.setBlockAndUpdate(root.above(2), Blocks.BIRCH_LOG.defaultBlockState());
        level.setBlockAndUpdate(root.above(3), leaves(Blocks.BIRCH_LEAVES));
    }

    private static void spruceTree(ServerLevel level, BlockPos root) {
        level.setBlockAndUpdate(root, Blocks.DIRT.defaultBlockState());
        for (int dy = 1; dy <= 4; dy++) {
            level.setBlockAndUpdate(root.above(dy), Blocks.SPRUCE_LOG.defaultBlockState());
        }
        level.setBlockAndUpdate(root.above(5), leaves(Blocks.SPRUCE_LEAVES));
    }

    private static ForestryPresence presence(Colony colony) {
        return colony.service(ForestryContent.ID, ForestryPresence.class).orElseThrow(
            () -> new AssertionError("the forestry presence service is available"));
    }

    private static ZoneView viewOf(ColonyFront front, ServerLevel level, UUID zone) {
        return front.zonesIn(level).stream().filter(found -> found.id().equals(zone)).findFirst().orElseThrow();
    }

    private static List<ForestryNode> nodes(Colony colony, ServerLevel level) {
        List<ForestryNode> found = new ArrayList<>();
        for (Grown goal : presence(colony).goals(colony.view(level))) {
            for (Node node : goal.nodes()) {
                if (node instanceof ForestryNode forestry) {
                    found.add(forestry);
                }
            }
        }
        return found;
    }

    private static int loggingCount(Colony colony, ServerLevel level) {
        return (int) nodes(colony, level).stream().filter(LoggingNode.class::isInstance).count();
    }

    private static ForestryPlans keptPlans(Colony colony) {
        CompoundTag blob = Reader.of(colony.kept(ForestryContent.ID)).blob("plans").orElseThrow(
            () -> new AssertionError("the forestry plan store is kept"));
        return ForestryPlans.load(blob);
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

    private static double metric(ForestryStyles.Reading reading, String name) {
        return reading.metrics().self().of(name).orElseThrow(
            () -> new AssertionError("metric " + name + " is measured")).value();
    }

    private static ColonySettings settings(int intensity) {
        return ColonySettings.empty()
            .with(ForestryContent.CROP, new ColonySettings.Value.Choice(OAK))
            .with(ForestryContent.INTENSITY, new ColonySettings.Value.Count(intensity))
            .with(ForestryContent.RENEW, new ColonySettings.Value.Flag(true));
    }

    private static void setIntensity(ColonyFront front, UUID zone, int intensity) {
        front.setDrawn(zone, front.drawn(zone).orElseThrow()
            .with(ForestryContent.INTENSITY, new ColonySettings.Value.Count(intensity)));
    }

    private static void assertAllowedContributions(GameTestHelper helper, BuildingEvaluation evaluation) {
        helper.assertTrue(evaluation.contributions().stream().allMatch(contribution -> {
            BuildingEffect effect = contribution.effect();
            return ALLOWED_EFFECTS.contains(effect.stat()) && effect.operation() == BuildingEffect.Operation.ADD
                && effect.scope() instanceof EffectScope.Facility;
        }), "forestry effects only add main output, premium chance or scenery at the facility scope: "
            + evaluation.contributions());
    }

    private static BuildingMetrics richMetrics(double intensityRatio) {
        return BuildingMetrics.builder()
            .metric("intensity_ratio", intensityRatio, 1)
            .metric("tree_count", 6, 1)
            .metric("species_kinds", 3, 1)
            .metric("species_min_count", 2, 1)
            .metric("sapling_count", 2, 1)
            .metric("nursery_cells", 1, 1)
            .metric("stand_cells", 8, 1)
            .metric("canopy_layers", 2, 1)
            .metric("understory_kinds", 2, 1)
            .metric("light_gap_cells", 1, 1)
            .metric("trail_cells", 4, 1)
            .metric("trail_run", 4, 1)
            .metric("trail_amenities", 1, 1)
            .metric("birdhouse_mix", 2, 1)
            .build();
    }

    private static BuildingProfile.Node nodeOf(BuildingProfile profile, String id) {
        return profile.nodes().stream().filter(node -> node.id().equals(id)).findFirst().orElseThrow();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 200)
    public static void styleSwitchesAtHalfAndPureNurseryBranches(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 1, 2));
        clearArea(level, origin, 5, 4, 8);
        Set<BlockPos> standCells = new LinkedHashSet<>();
        for (int x = 0; x < 4; x++) {
            BlockPos ground = origin.offset(x, 0, 0);
            standCells.add(ground);
            level.setBlockAndUpdate(ground, Blocks.DIRT.defaultBlockState());
            level.setBlockAndUpdate(ground.above(), Blocks.AIR.defaultBlockState());
        }
        oakTree(level, origin.offset(0, 0, 0));
        oakTree(level, origin.offset(2, 0, 0));
        Set<BlockPos> unplannedCells = new LinkedHashSet<>();
        BlockPos unplannedGround = origin.offset(0, 0, 2);
        unplannedCells.add(unplannedGround);
        oakTree(level, unplannedGround);
        Set<BlockPos> nurseryCells = new LinkedHashSet<>();
        BlockPos nurseryGround = origin.offset(2, 0, 2);
        nurseryCells.add(nurseryGround);
        level.setBlockAndUpdate(nurseryGround, Blocks.DIRT.defaultBlockState());
        level.setBlockAndUpdate(nurseryGround.above(), Blocks.OAK_SAPLING.defaultBlockState());

        Colony colony = Colonies.mint(level.getServer());
        try {
            ColonyFront front = ColonyFront.of(colony);
            ColonyZone stand = front.addZone(level, ForestryContent.FORESTRY, standCells, settings(55))
                .orElseThrow();
            front.addParcel(level, stand.id(), new Parcel("stand", ParcelRoles.FOREST_STAND, standCells,
                ParcelSettings.empty(), Optional.of("Stand"))).orElseThrow();
            ColonyZone unplanned = front.addZone(level, ForestryContent.FORESTRY, unplannedCells,
                settings(50)).orElseThrow();
            front.addParcel(level, unplanned.id(), new Parcel("stand", ParcelRoles.FOREST_STAND,
                unplannedCells, ParcelSettings.empty(), Optional.of("Stand"))).orElseThrow();
            ColonyZone nursery = front.addZone(level, ForestryContent.FORESTRY, nurseryCells, settings(25))
                .orElseThrow();
            front.addParcel(level, nursery.id(), new Parcel("nursery", ParcelRoles.FOREST_NURSERY,
                nurseryCells, ParcelSettings.empty(), Optional.of("Nursery"))).orElseThrow();
            ForestryPresence presence = presence(colony);
            presence.refresh(level.getServer());

            ForestryStyles.Reading high = ForestryStyles.read(level, viewOf(front, level, stand.id()), 1,
                ForestryStyles.MECHANISMS);
            helper.assertTrue(Math.abs(metric(high, "intensity_ratio") - 0.55D) < 1.0E-9D,
                "intensity 55 reads as 0.55");
            helper.assertValueEqual(high.evaluation().style().matched().orElseThrow(), "economic",
                "above half intensity matches the economic forest style");
            helper.assertValueEqual(high.evaluation().entry("timber").orElseThrow().status(),
                BuildingEvaluation.EntryStatus.ACTIVE, "the timber branch activates in an economic stand");
            helper.assertValueEqual(high.evaluation().entry("nursery").orElseThrow().status(),
                BuildingEvaluation.EntryStatus.UNSATISFIED, "the nursery branch needs nursery cells");
            helper.assertValueEqual(high.evaluation().contributions().size(), 1,
                "only the timber branch contributes: " + high.evaluation().contributions());
            helper.assertValueEqual(high.evaluation().contributions().getFirst().sourceId(), "timber",
                "the timber branch is the contribution source");
            assertAllowedContributions(helper, high.evaluation());
            helper.assertTrue(presence.plan(stand.id()).retentionRate() == 0.40D,
                "the data pack seeds the economic retention rate: " + presence.plan(stand.id()).retentionRate());
            helper.assertTrue(keptPlans(colony).isConfigured(stand.id()),
                "a configured intensity persists its management marker");

            // A configured 50% plan is still economic; the boundary is inclusive.
            setIntensity(front, stand.id(), 50);
            presence.refresh(level.getServer());
            ForestryStyles.Reading half = ForestryStyles.read(level, viewOf(front, level, stand.id()), 1,
                ForestryStyles.MECHANISMS, true);
            helper.assertTrue(Math.abs(metric(half, "intensity_ratio") - 0.50D) < 1.0E-9D,
                "intensity 50 reads as exactly half");
            helper.assertValueEqual(half.evaluation().style().matched().orElseThrow(), "economic",
                "a configured 50% plan stays economic");
            helper.assertTrue(presence.plan(stand.id()).retentionRate() == 0.40D,
                "the economic retention rate keeps the planned reserve at the boundary");

            setIntensity(front, stand.id(), 49);
            presence.refresh(level.getServer());
            ForestryStyles.Reading below = ForestryStyles.read(level, viewOf(front, level, stand.id()), 1,
                ForestryStyles.MECHANISMS);
            helper.assertTrue(Math.abs(metric(below, "intensity_ratio") - 0.49D) < 1.0E-9D,
                "intensity 49 reads as 0.49");
            helper.assertValueEqual(below.evaluation().style().matched().orElseThrow(), "scenic",
                "below half intensity with a standing stand matches the scenic forest style");
            helper.assertValueEqual(below.evaluation().entry("timber").orElseThrow().status(),
                BuildingEvaluation.EntryStatus.AXIS_UNMATCHED, "the timber branch belongs to economic forest only");
            helper.assertTrue(presence.plan(stand.id()).retentionRate() == 0.65D,
                "lowering intensity into the scenic band raises the reserved share: "
                    + presence.plan(stand.id()).retentionRate());
            helper.assertTrue(below.evaluation().contributions().isEmpty(),
                "a scenic stand without mixed, layered or understory facts contributes nothing");

            // No plan and the schema default intensity leave the style undetermined.
            helper.assertTrue(!keptPlans(colony).isConfigured(unplanned.id()),
                "the default intensity without a plan is not a configured management policy");
            ForestryStyles.Reading undecided = ForestryStyles.read(level, viewOf(front, level, unplanned.id()), 1,
                ForestryStyles.MECHANISMS);
            helper.assertValueEqual(undecided.metrics().treeCount(), 1, "the default zone still measures its tree");
            helper.assertTrue(undecided.metrics().self().of("intensity_ratio").isEmpty(),
                "an unconfigured intensity is not published as a metric");
            helper.assertValueEqual(undecided.evaluation().style().status(),
                BuildingEvaluation.AxisStatus.UNDETERMINED, "no plan or configured intensity leaves the style undetermined");
            helper.assertTrue(undecided.evaluation().contributions().isEmpty(),
                "an undetermined forest style contributes no effects");
            List<String> undecidedKeys = new ArrayList<>();
            collectKeys(ForestryCardLines.lines(undecided.profile(), undecided.evaluation(),
                undecided.metrics().self(), 1), undecidedKeys);
            helper.assertTrue(undecidedKeys.contains("folkways.forestry.card.style_undetermined"),
                "the card names the undetermined style: " + undecidedKeys);
            helper.assertTrue(undecidedKeys.contains("folkways.forestry.card.root_failed"),
                "the card shows why each root failed: " + undecidedKeys);

            // A pure nursery below half intensity still belongs to the economic nursery branch.
            ForestryStyles.Reading pure = ForestryStyles.read(level, viewOf(front, level, nursery.id()), 1,
                ForestryStyles.MECHANISMS);
            helper.assertValueEqual(pure.metrics().treeCount(), 0, "the pure nursery has no standing tree");
            helper.assertValueEqual(metric(pure, "nursery_cells"), 1.0D, "the pure nursery has one nursery cell");
            helper.assertValueEqual(metric(pure, "sapling_count"), 1.0D, "the pure nursery has one sapling");
            helper.assertTrue(Math.abs(metric(pure, "intensity_ratio") - 0.25D) < 1.0E-9D,
                "the pure nursery keeps its low intensity reading");
            helper.assertValueEqual(pure.evaluation().style().matched().orElseThrow(), "economic",
                "a pure nursery is economic below the half threshold");
            helper.assertValueEqual(pure.evaluation().entry("nursery").orElseThrow().status(),
                BuildingEvaluation.EntryStatus.ACTIVE, "the nursery branch activates for a pure nursery");
            helper.assertValueEqual(pure.evaluation().entry("timber").orElseThrow().status(),
                BuildingEvaluation.EntryStatus.UNSATISFIED, "the timber branch needs a standing tree");
            helper.assertValueEqual(pure.evaluation().contributions().size(), 1,
                "only the nursery branch contributes in a pure nursery: " + pure.evaluation().contributions());
            helper.assertValueEqual(pure.evaluation().contributions().getFirst().sourceId(), "nursery",
                "the nursery branch is the contribution source");
            assertAllowedContributions(helper, pure.evaluation());
        } finally {
            ColonyFront.forget(colony.id());
            colony.raze();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 200)
    public static void intensityAndDataPackRetentionDriveHarvestWork(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 1, 2));
        clearArea(level, origin, 6, 3, 8);
        Set<BlockPos> cells = new LinkedHashSet<>();
        for (int x = 0; x <= 6; x++) {
            BlockPos ground = origin.offset(x, 0, 0);
            cells.add(ground);
            level.setBlockAndUpdate(ground, Blocks.DIRT.defaultBlockState());
            level.setBlockAndUpdate(ground.above(), Blocks.AIR.defaultBlockState());
        }
        oakTree(level, origin.offset(0, 0, 0));
        oakTree(level, origin.offset(2, 0, 0));
        oakTree(level, origin.offset(4, 0, 0));
        oakTree(level, origin.offset(6, 0, 0));

        Colony colony = Colonies.mint(level.getServer());
        FacilityEffectSource previous = FacilityEffects.source();
        try {
            ColonyFront front = ColonyFront.of(colony);
            ColonyZone zone = front.addZone(level, ForestryContent.FORESTRY, cells, settings(80))
                .orElseThrow();
            front.addParcel(level, zone.id(), new Parcel("stand", ParcelRoles.FOREST_STAND, cells,
                ParcelSettings.empty(), Optional.of("Stand"))).orElseThrow();
            ForestryPresence presence = presence(colony);
            presence.refresh(level.getServer());

            StandPlan highPlan = presence.plan(zone.id());
            helper.assertValueEqual(highPlan.harvestIntensity(), 80, "the plan follows the high intensity setting");
            helper.assertTrue(highPlan.retentionRate() == 0.40D,
                "high intensity seeds the economic retention rate: " + highPlan.retentionRate());
            helper.assertTrue(keptPlans(colony).isConfigured(zone.id()),
                "a non-default intensity marks the plan configured");
            helper.assertValueEqual(presence.summary(zone.id()).plannedHarvest(), 2,
                "eighty percent intensity with forty percent retention fells two of four trees");
            helper.assertValueEqual(loggingCount(colony, level), 2,
                "the harvest work offers the two planned trees");
            ForestryStyles.Reading high = ForestryStyles.read(level, viewOf(front, level, zone.id()), 1,
                ForestryStyles.MECHANISMS);
            helper.assertTrue(Math.abs(metric(high, "intensity_ratio") - 0.80D) < 1.0E-9D,
                "the measured intensity ratio follows the plan");
            helper.assertValueEqual(high.evaluation().style().matched().orElseThrow(), "economic",
                "high intensity reads as economic forest");

            setIntensity(front, zone.id(), 30);
            presence.refresh(level.getServer());
            StandPlan lowPlan = presence.plan(zone.id());
            helper.assertValueEqual(lowPlan.harvestIntensity(), 30, "lowering the setting rewrites the plan intensity");
            helper.assertTrue(lowPlan.retentionRate() == 0.65D,
                "low intensity seeds the scenic retention rate: " + lowPlan.retentionRate());
            helper.assertValueEqual(presence.summary(zone.id()).plannedHarvest(), 1,
                "thirty percent intensity with sixty-five percent retention fells only one tree");
            helper.assertValueEqual(loggingCount(colony, level), 1,
                "the harvest work shrinks with the lower intensity");
            ForestryStyles.Reading low = ForestryStyles.read(level, viewOf(front, level, zone.id()), 1,
                ForestryStyles.MECHANISMS);
            helper.assertValueEqual(low.evaluation().style().matched().orElseThrow(), "scenic",
                "low intensity reads as scenic forest");

            // Raising the setting back to the default 50% keeps the configured management marker and switches back.
            setIntensity(front, zone.id(), 50);
            presence.refresh(level.getServer());
            StandPlan halfPlan = presence.plan(zone.id());
            helper.assertValueEqual(halfPlan.harvestIntensity(), 50, "the plan follows the fifty percent setting");
            helper.assertTrue(halfPlan.retentionRate() == 0.40D,
                "fifty percent intensity returns to the economic retention rate: " + halfPlan.retentionRate());
            helper.assertValueEqual(presence.summary(zone.id()).plannedHarvest(), 2,
                "fifty percent intensity fells two of four trees");
            helper.assertValueEqual(loggingCount(colony, level), 2,
                "the harvest work returns with the intensity");
            ForestryStyles.installSource();
            Optional<BuildingEvaluation> published = FacilityEffects.evaluation(zone.id(),
                ForestryContent.FORESTRY);
            helper.assertTrue(published.isPresent(), "the presence publishes the forestry evaluation");
            helper.assertValueEqual(published.get().style().matched().orElseThrow(), "economic",
                "a configured fifty percent plan stays economic after refresh");
            assertAllowedContributions(helper, published.get());
        } finally {
            ForestryStyles.clearPublished();
            FacilityEffects.source(previous);
            ColonyFront.forget(colony.id());
            colony.raze();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void profileShipsOnlyAllowedEffectsAndBranchesYieldToMainLine(GameTestHelper helper) {
        BuildingProfile profile = BuildingProfiles.required(ForestryStyles.PROFILE);
        helper.assertTrue(BuildingProfiles.staticConflicts(profile).isEmpty(),
            "the economic and scenic roots are statically disjoint");
        helper.assertTrue(BuildingProfiles.diagnostics().stream()
                .noneMatch(item -> item.source().equals(ForestryStyles.PROFILE.toString())),
            "the shipped forestry profile loads without diagnostics");

        Set<String> styles = new LinkedHashSet<>();
        profile.styles().forEach(root -> styles.add(root.id()));
        helper.assertTrue(styles.equals(Set.of("economic", "scenic")), "two main styles exist: " + styles);
        Set<String> nodeIds = new LinkedHashSet<>();
        profile.nodes().forEach(node -> nodeIds.add(node.id()));
        helper.assertTrue(nodeIds.equals(Set.of("timber", "nursery", "mixed", "layered", "understory")),
            "the economic and scenic branches exist: " + nodeIds);
        Set<String> beauty = new LinkedHashSet<>();
        profile.beauty().forEach(entry -> beauty.add(entry.id()));
        helper.assertTrue(beauty.equals(Set.of("trail", "birdhouse")), "both beauty entries exist: " + beauty);
        helper.assertTrue(profile.craft().isEmpty(), "forestry declares no craft entries");
        helper.assertValueEqual(profile.beautySlots(), 1, "only one beauty entry may be active");
        helper.assertValueEqual(profile.parameters().size(), 15, "fifteen forestry tuning parameters ship in data");
        helper.assertTrue(Math.abs(profile.parameter("intensity_split", -1.0D) - 0.50D) < 1.0E-9D,
            "the intensity split defaults to half");
        helper.assertTrue(Math.abs(profile.parameter("intensity_default", -1.0D) - 0.50D) < 1.0E-9D,
            "the default intensity target is half");
        helper.assertTrue(Math.abs(profile.parameter("harvest.retention_economic", -1.0D) - 0.40D) < 1.0E-9D,
            "the economic retention rate defaults to forty percent");
        helper.assertTrue(Math.abs(profile.parameter("harvest.retention_scenic", -1.0D) - 0.65D) < 1.0E-9D,
            "the scenic retention rate defaults to sixty-five percent");
        helper.assertTrue(Math.abs(profile.parameter("harvest.intensity_min", -1.0D)) < 1.0E-9D,
            "the minimum harvest intensity defaults to zero");
        helper.assertTrue(Math.abs(profile.parameter("harvest.intensity_max", -1.0D) - 1.0D) < 1.0E-9D,
            "the maximum harvest intensity defaults to one");
        helper.assertValueEqual(profile.intParameter("node.mixed_species_min", -1), 3,
            "mixed wood needs three species in data");
        helper.assertValueEqual(profile.intParameter("node.species_min_count", -1), 1,
            "each species needs one tree in data");
        helper.assertValueEqual(profile.intParameter("node.canopy_layers_min", -1), 2,
            "layering needs two canopy layers in data");
        helper.assertValueEqual(profile.intParameter("node.understory_kinds_min", -1), 2,
            "understory needs two understory kinds in data");
        helper.assertValueEqual(profile.intParameter("node.light_gap_cells_min", -1), 1,
            "understory needs one light gap in data");
        helper.assertValueEqual(profile.intParameter("stand.tree_count_min", -1), 1,
            "a stand needs one tree in data");
        helper.assertValueEqual(profile.intParameter("aesthetic.trail_run_min", -1), 4,
            "a trail run needs four cells in data");
        helper.assertValueEqual(profile.intParameter("aesthetic.trail_amenities_min", -1), 1,
            "a trail needs one amenity in data");
        helper.assertValueEqual(profile.intParameter("aesthetic.birdhouse_mix_min", -1), 2,
            "a birdhouse mix needs two kinds in data");

        BuildingProfile.Node timber = nodeOf(profile, "timber");
        BuildingProfile.Node nursery = nodeOf(profile, "nursery");
        BuildingProfile.Node mixed = nodeOf(profile, "mixed");
        BuildingProfile.Node layered = nodeOf(profile, "layered");
        BuildingProfile.Node understory = nodeOf(profile, "understory");
        helper.assertValueEqual(timber.axisId(), "economic", "timber belongs to the economic style");
        helper.assertValueEqual(nursery.axisId(), "economic", "nursery belongs to the economic style");
        helper.assertValueEqual(mixed.axisId(), "scenic", "mixed wood belongs to the scenic style");
        helper.assertValueEqual(layered.axisId(), "scenic", "layering belongs to the scenic style");
        helper.assertValueEqual(understory.axisId(), "scenic", "understory belongs to the scenic style");
        helper.assertTrue(layered.parents().contains("mixed"), "layering lists mixed wood as its parent");
        helper.assertTrue(understory.parents().contains("mixed"), "understory lists mixed wood as its parent");
        helper.assertTrue(timber.requiresMechanism().containsAll(Set.of("M01", "M09", "M11", "M16", "M21")),
            "timber declares its required mechanisms: " + timber.requiresMechanism());
        helper.assertTrue(mixed.requiresMechanism().containsAll(Set.of("M09", "M10", "M16")),
            "mixed wood waits for stand scanning and scope: " + mixed.requiresMechanism());
        helper.assertTrue(layered.requiresMechanism().contains("M10"), "layering waits for stand scanning");
        helper.assertTrue(understory.requiresMechanism().contains("M10"), "understory waits for stand scanning");

        List<BuildingEffect> effects = new ArrayList<>();
        profile.nodes().forEach(node -> {
            helper.assertTrue(!node.requiresMechanism().isEmpty(),
                "style node " + node.id() + " declares required mechanisms");
            helper.assertTrue(ForestryStyles.MECHANISMS.containsAll(node.requiresMechanism()),
                "style node " + node.id() + " only waits for backed mechanisms");
            effects.addAll(node.effects());
        });
        profile.beauty().forEach(entry -> {
            helper.assertTrue(entry.requiresMechanism().contains("M12"),
                "beauty entry " + entry.id() + " declares M12");
            effects.addAll(entry.effects());
        });
        helper.assertTrue(effects.size() >= 7, "every forestry entry carries at least one effect: " + effects.size());
        helper.assertTrue(effects.stream().allMatch(effect -> ALLOWED_EFFECTS.contains(effect.stat())
                && effect.operation() == BuildingEffect.Operation.ADD
                && effect.scope() instanceof EffectScope.Facility),
            "forestry effects only add main output, premium chance or scenery: " + effects);

        BuildingEvaluation scenic = ForestryStyles.evaluate(profile, richMetrics(0.25D), 1,
            ForestryStyles.MECHANISMS);
        helper.assertValueEqual(scenic.style().matched().orElseThrow(), "scenic", "low intensity with a stand is scenic");
        helper.assertValueEqual(scenic.entry("mixed").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "three species activate mixed wood");
        helper.assertValueEqual(scenic.entry("layered").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "two canopy layers activate layering under mixed wood");
        helper.assertValueEqual(scenic.entry("understory").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "understory kinds and a light gap activate understory");
        helper.assertValueEqual(scenic.entry("timber").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.AXIS_UNMATCHED, "timber never activates on scenic forest");
        helper.assertValueEqual(scenic.entry("nursery").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.AXIS_UNMATCHED, "nursery never activates on scenic forest");
        helper.assertValueEqual(scenic.entry("trail").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "a continuous trail with an amenity activates");
        helper.assertValueEqual(scenic.entry("birdhouse").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.OVER_LIMIT, "a second beauty entry exceeds the beauty slot");
        helper.assertValueEqual(scenic.activeBeauty(), List.of("trail"), "only the trail beauty entry applies");
        helper.assertTrue(Math.abs(scenic.scenery() - 1.0D) < 1.0E-9D,
            "one active beauty entry adds its scenery point: " + scenic.scenery());
        helper.assertValueEqual(scenic.contributions().stream()
                .map(BuildingEvaluation.Contribution::sourceId).toList(),
            List.of("mixed", "layered", "understory", "trail"),
            "only the scenic branches and the trail contribute");
        assertAllowedContributions(helper, scenic);
        FacilityEffectLedger scenicLedger = FacilityEffects.query(scenic.contributions(),
            EffectContext.facility(), FacilityEffects.settings());
        helper.assertTrue(scenicLedger.scenery() >= 3.0D, "layering, understory and trail add scenery points");
        helper.assertTrue(Math.abs(scenicLedger.premiumChanceBonus() - 0.05D) < 1.0E-9D,
            "mixed wood adds premium chance");
        helper.assertTrue(Math.abs(scenicLedger.primaryOutputBonus()) < 1.0E-9D,
            "scenic branches never add main output");

        BuildingEvaluation economic = ForestryStyles.evaluate(profile, richMetrics(0.80D), 1,
            ForestryStyles.MECHANISMS);
        helper.assertValueEqual(economic.style().matched().orElseThrow(), "economic",
            "high intensity stays economic even with mixed, layered and understory facts");
        helper.assertValueEqual(economic.entry("mixed").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.AXIS_UNMATCHED, "mixed wood never overrides the economic main line");
        helper.assertValueEqual(economic.entry("layered").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.AXIS_UNMATCHED, "layering never overrides the economic main line");
        helper.assertValueEqual(economic.entry("understory").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.AXIS_UNMATCHED, "understory never overrides the economic main line");
        helper.assertValueEqual(economic.entry("timber").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "timber activates on economic forest");
        helper.assertValueEqual(economic.entry("nursery").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "nursery activates on economic forest with nursery cells");
        helper.assertValueEqual(economic.contributions().stream()
                .map(BuildingEvaluation.Contribution::sourceId).toList(),
            List.of("timber", "nursery", "trail"),
            "only the economic branches and the independent beauty entry contribute: "
                + economic.contributions());
        assertAllowedContributions(helper, economic);
        FacilityEffectLedger economicLedger = FacilityEffects.query(economic.contributions(),
            EffectContext.facility(), FacilityEffects.settings());
        helper.assertTrue(Math.abs(economicLedger.primaryOutputBonus() - 0.10D) < 1.0E-9D,
            "timber and nursery add ten percent main output in total");
        helper.assertTrue(Math.abs(economicLedger.premiumChanceBonus()) < 1.0E-9D,
            "economic branches add no premium chance");

        BuildingEvaluation lowGrade = ForestryStyles.evaluate(profile, richMetrics(0.25D), 0,
            ForestryStyles.MECHANISMS);
        helper.assertValueEqual(lowGrade.entry("mixed").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.GRADE_TOO_LOW, "scenic branches wait for grade one");
        helper.assertValueEqual(lowGrade.entry("layered").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.GRADE_TOO_LOW, "layering waits for grade one");
        helper.assertValueEqual(lowGrade.entry("understory").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.GRADE_TOO_LOW, "understory waits for grade one");
        helper.assertValueEqual(lowGrade.contributions().stream()
                .map(BuildingEvaluation.Contribution::sourceId).toList(), List.of("trail"),
            "grade zero keeps only the grade-zero beauty entry");

        BuildingMetrics withoutIntensity = BuildingMetrics.builder().metric("tree_count", 6, 1)
            .metric("species_kinds", 3, 1).build();
        BuildingEvaluation unconfigured = ForestryStyles.evaluate(profile, withoutIntensity, 1,
            ForestryStyles.MECHANISMS);
        helper.assertValueEqual(unconfigured.style().status(), BuildingEvaluation.AxisStatus.UNDETERMINED,
            "missing intensity leaves the style undetermined");
        helper.assertValueEqual(unconfigured.entry("mixed").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.AXIS_UNMATCHED, "style branches do not activate without a style");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void mechanismsGateBranchesAndBeauty(GameTestHelper helper) {
        BuildingProfile profile = BuildingProfiles.required(ForestryStyles.PROFILE);
        BuildingEvaluation withoutCanvas = ForestryStyles.evaluate(profile, richMetrics(0.25D), 1,
            Set.of("M01", "M09", "M11", "M16", "M21"));
        helper.assertValueEqual(withoutCanvas.style().matched().orElseThrow(), "scenic",
            "the manageable style still reads without the gated levels");
        helper.assertValueEqual(withoutCanvas.entry("mixed").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.MECHANISM_NOT_READY, "mixed wood waits for M10");
        helper.assertValueEqual(withoutCanvas.entry("mixed").orElseThrow().missingMechanisms(), List.of("M10"),
            "mixed wood names M10 as missing");
        helper.assertValueEqual(withoutCanvas.entry("layered").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.PARENT_INACTIVE, "layering waits for its inactive parent");
        helper.assertValueEqual(withoutCanvas.entry("understory").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.PARENT_INACTIVE, "understory waits for its inactive parent");
        helper.assertValueEqual(withoutCanvas.entry("trail").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.MECHANISM_NOT_READY, "the trail waits for M12");
        helper.assertValueEqual(withoutCanvas.entry("trail").orElseThrow().missingMechanisms(), List.of("M12"),
            "the trail names M12 as missing");
        helper.assertValueEqual(withoutCanvas.entry("birdhouse").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.MECHANISM_NOT_READY, "the birdhouse waits for M12");
        helper.assertTrue(withoutCanvas.contributions().isEmpty(),
            "mechanism-not-ready entries contribute no effects: " + withoutCanvas.contributions());

        BuildingEvaluation withoutScan = ForestryStyles.evaluate(profile, richMetrics(0.25D), 1,
            Set.of("M01", "M09", "M11", "M12", "M16", "M21"));
        helper.assertValueEqual(withoutScan.entry("mixed").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.MECHANISM_NOT_READY, "mixed wood still waits for M10");
        helper.assertValueEqual(withoutScan.entry("trail").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "M12 activates the trail while M10 is still missing");
        helper.assertValueEqual(withoutScan.entry("birdhouse").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.OVER_LIMIT, "the second beauty still exceeds its slot");
        helper.assertValueEqual(withoutScan.contributions().stream()
                .map(BuildingEvaluation.Contribution::sourceId).toList(), List.of("trail"),
            "only the ready beauty contributes without M10");

        BuildingEvaluation full = ForestryStyles.evaluate(profile, richMetrics(0.25D), 1,
            ForestryStyles.MECHANISMS);
        helper.assertValueEqual(full.entry("mixed").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "M10 activates mixed wood");
        helper.assertValueEqual(full.entry("layered").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "M10 activates layering with its parent");
        helper.assertValueEqual(full.entry("understory").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "M10 activates understory with its parent");

        BuildingEvaluation bare = ForestryStyles.evaluate(profile, richMetrics(0.80D), 1, Set.of("M01"));
        helper.assertValueEqual(bare.style().matched().orElseThrow(), "economic",
            "the economic root does not depend on gated entries");
        helper.assertValueEqual(bare.entry("timber").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.MECHANISM_NOT_READY, "timber waits for its mechanisms");
        helper.assertTrue(bare.entry("timber").orElseThrow().missingMechanisms()
                .containsAll(Set.of("M09", "M11", "M16", "M21")),
            "timber names every missing mechanism: " + bare.entry("timber").orElseThrow().missingMechanisms());
        helper.assertTrue(bare.contributions().isEmpty(),
            "no gated entry contributes when its mechanisms are missing");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 200)
    public static void scenicStandMeasuresMixLayersUnderstoryTrailAndBirdhouse(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 1, 2));
        clearArea(level, origin, 6, 4, 9);
        Set<BlockPos> cells = new LinkedHashSet<>();
        for (int x = 0; x <= 4; x++) {
            for (int z = 0; z <= 2; z++) {
                BlockPos ground = origin.offset(x, 0, z);
                cells.add(ground);
                level.setBlockAndUpdate(ground, Blocks.DIRT.defaultBlockState());
                level.setBlockAndUpdate(ground.above(), Blocks.AIR.defaultBlockState());
            }
        }
        oakTree(level, origin.offset(0, 0, 0));
        birchTree(level, origin.offset(2, 0, 0));
        spruceTree(level, origin.offset(4, 0, 0));
        level.setBlockAndUpdate(origin.offset(1, 1, 0), Blocks.POPPY.defaultBlockState());
        level.setBlockAndUpdate(origin.offset(1, 1, 1), Blocks.FERN.defaultBlockState());
        level.setBlockAndUpdate(origin.offset(3, 1, 0), Blocks.BEE_NEST.defaultBlockState());
        level.setBlockAndUpdate(origin.offset(3, 1, 1), Blocks.BEEHIVE.defaultBlockState());
        for (int x = 0; x <= 3; x++) {
            level.setBlockAndUpdate(origin.offset(x, 0, 2), Blocks.DIRT_PATH.defaultBlockState());
        }
        level.setBlockAndUpdate(origin.offset(1, 1, 2), Blocks.TORCH.defaultBlockState());

        Colony colony = Colonies.mint(level.getServer());
        try {
            ColonyFront front = ColonyFront.of(colony);
            ColonyZone zone = front.addZone(level, ForestryContent.FORESTRY, cells, settings(25))
                .orElseThrow();
            front.addParcel(level, zone.id(), new Parcel("stand", ParcelRoles.FOREST_STAND, cells,
                ParcelSettings.empty(), Optional.of("Stand"))).orElseThrow();
            presence(colony).refresh(level.getServer());
            ForestryStyles.Reading reading = ForestryStyles.read(level, viewOf(front, level, zone.id()), 1,
                ForestryStyles.MECHANISMS);

            helper.assertValueEqual(reading.metrics().treeCount(), 3, "three rooted trees are counted");
            helper.assertValueEqual(metric(reading, "species_kinds"), 3.0D, "oak, birch and spruce are three species");
            helper.assertValueEqual(metric(reading, "species_min_count"), 1.0D, "each species has one tree");
            helper.assertValueEqual(metric(reading, "sapling_count"), 0.0D, "no sapling grows in the stand");
            helper.assertValueEqual(metric(reading, "nursery_cells"), 0.0D, "the stand has no nursery cell");
            helper.assertValueEqual(metric(reading, "stand_cells"), 15.0D, "all fifteen cells are stand cells");
            helper.assertValueEqual(metric(reading, "canopy_layers"), 2.0D,
                "the oak and birch canopy and the taller spruce form two leaf layers");
            helper.assertValueEqual(metric(reading, "understory_kinds"), 2.0D, "the poppy and fern are two kinds");
            helper.assertTrue(metric(reading, "light_gap_cells") >= 1.0D, "open ground cells are light gaps");
            helper.assertValueEqual(metric(reading, "trail_cells"), 4.0D, "four path cells form the trail");
            helper.assertValueEqual(metric(reading, "trail_run"), 4.0D, "the four path cells are contiguous");
            helper.assertValueEqual(metric(reading, "trail_amenities"), 1.0D, "the torch is a trail amenity");
            helper.assertTrue(metric(reading, "birdhouse_mix") >= 2.0D,
                "the bee nest, beehive and flowers give a birdhouse mix");
            helper.assertTrue(Math.abs(metric(reading, "intensity_ratio") - 0.25D) < 1.0E-9D,
                "the configured low intensity reads as a quarter");
            helper.assertValueEqual(reading.evaluation().style().matched().orElseThrow(), "scenic",
                "a low-intensity mixed stand matches the scenic forest style");
            helper.assertValueEqual(reading.evaluation().entry("mixed").orElseThrow().status(),
                BuildingEvaluation.EntryStatus.ACTIVE, "three tree species activate mixed wood");
            helper.assertValueEqual(reading.evaluation().entry("layered").orElseThrow().status(),
                BuildingEvaluation.EntryStatus.ACTIVE, "two canopy layers activate layering");
            helper.assertValueEqual(reading.evaluation().entry("understory").orElseThrow().status(),
                BuildingEvaluation.EntryStatus.ACTIVE, "two understory kinds and a gap activate understory");
            helper.assertValueEqual(reading.evaluation().entry("trail").orElseThrow().status(),
                BuildingEvaluation.EntryStatus.ACTIVE, "the contiguous trail and torch activate the trail");
            helper.assertValueEqual(reading.evaluation().entry("birdhouse").orElseThrow().status(),
                BuildingEvaluation.EntryStatus.OVER_LIMIT, "the second beauty entry waits for the single slot");
            helper.assertValueEqual(reading.evaluation().contributions().stream()
                    .map(BuildingEvaluation.Contribution::sourceId).toList(),
                List.of("mixed", "layered", "understory", "trail"),
                "the real scenic stand contributes its branches and trail only: "
                    + reading.evaluation().contributions());
            assertAllowedContributions(helper, reading.evaluation());
            FacilityEffectLedger ledger = FacilityEffects.query(reading.evaluation().contributions(),
                EffectContext.facility(), FacilityEffects.settings());
            helper.assertTrue(Math.abs(ledger.premiumChanceBonus() - 0.05D) < 1.0E-9D,
                "the real mixed stand adds premium chance: " + ledger.premiumChanceBonus());
            helper.assertTrue(ledger.scenery() >= 3.0D,
                "layering, understory and trail add scenery: " + ledger.scenery());
            helper.assertTrue(Math.abs(ledger.primaryOutputBonus()) < 1.0E-9D,
                "the real scenic stand adds no main output: " + ledger.primaryOutputBonus());
            List<String> keys = new ArrayList<>();
            collectKeys(ForestryCardLines.lines(reading.profile(), reading.evaluation(),
                reading.metrics().self(), 1), keys);
            helper.assertTrue(keys.contains("folkways.forestry.card.style_active"),
                "the card shows the active style: " + keys);
            helper.assertTrue(keys.contains("folkways.forestry.card.entry_active"),
                "the card shows the active branches: " + keys);
        } finally {
            ColonyFront.forget(colony.id());
            colony.raze();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 150)
    public static void reloadingProfileForcesAFreshSample(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 1, 2));
        clearArea(level, origin, 4, 3, 8);
        Set<BlockPos> cells = new LinkedHashSet<>();
        BlockPos ground = origin.offset(0, 0, 0);
        cells.add(ground);
        oakTree(level, ground);
        Colony colony = Colonies.mint(level.getServer());
        ForestryStyles styles = new ForestryStyles();
        try {
            ColonyFront front = ColonyFront.of(colony);
            ColonyZone zone = front.addZone(level, ForestryContent.FORESTRY, cells, settings(80))
                .orElseThrow();
            front.addParcel(level, zone.id(), new Parcel("stand", ParcelRoles.FOREST_STAND, cells,
                ParcelSettings.empty(), Optional.of("Stand"))).orElseThrow();
            ZoneView view = viewOf(front, level, zone.id());
            styles.observe(level, view, true);
            BuildingEvaluation first = styles.published(zone.id());
            helper.assertTrue(first != null, "the first sample publishes the forestry evaluation");
            helper.assertValueEqual(first.style().matched().orElseThrow(), "economic",
                "high intensity reads as economic forest");

            BuildingProfile before = BuildingProfiles.required(ForestryStyles.PROFILE);
            BuildingProfiles.reload(level.getServer().getResourceManager());
            BuildingProfile after = BuildingProfiles.required(ForestryStyles.PROFILE);
            helper.assertTrue(before != after, "reload replaces the loaded forestry profile");
            helper.assertTrue(Math.abs(after.parameter("intensity_split", -1.0D) - 0.50D) < 1.0E-9D,
                "the reloaded profile keeps its data-pack intensity split");
            helper.assertTrue(BuildingProfiles.staticConflicts(after).isEmpty(),
                "the reloaded forestry profile has no static root conflict");
            styles.observe(level, view, true);
            BuildingEvaluation second = styles.published(zone.id());
            helper.assertTrue(second != first,
                "a reloaded profile triggers a fresh sample without any block change");
            helper.assertValueEqual(second.style().matched().orElseThrow(), "economic",
                "the resampled evaluation still reads the economic forest");
        } finally {
            styles.close();
            ColonyFront.forget(colony.id());
            colony.raze();
        }
        helper.succeed();
    }
}
