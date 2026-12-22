package io.github.izakyl.folkways.vanilla;

import io.github.izakyl.folkways.core.build.BlueprintBlock;
import io.github.izakyl.folkways.core.build.district.District;
import io.github.izakyl.folkways.core.build.district.DistrictContents;
import io.github.izakyl.folkways.core.build.district.DistrictPlan.Cell;
import io.github.izakyl.folkways.core.build.district.SubareaBuilds;
import io.github.izakyl.folkways.core.build.district.SubareaStates;
import io.github.izakyl.folkways.core.build.district.Subareas;
import io.github.izakyl.folkways.core.build.district.SurfaceCell;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.SubareaCell;
import io.github.izakyl.folkways.core.parcel.api.SubareaKindConfig;
import io.github.izakyl.folkways.core.parcel.api.SubareaKindConfigs;
import io.github.izakyl.folkways.core.parcel.api.SubareaOwner;
import io.github.izakyl.folkways.core.testing.Cleanup;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * W88: farm subarea state rules — garden ground over its bound splits into connected pieces that all take the
 * state, field and storage never split, a shed only takes a full rectangle and files its posts and roof order
 * without touching blocked ground, the split limit and district limit refuse whole, and split pieces each file
 * their structure order.
 */
@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder(FolkwaysVanillaMod.ID)
@PrefixGameTestTemplate(false)
public final class FarmSubareaRulesGameTests {

    private static final ResourceLocation FARM = id("farm");
    private static final ResourceLocation STORAGE = id("farm.storage");
    private static final ResourceLocation FIELD = id("farm.field");
    private static final ResourceLocation GARDEN = id("farm.garden");
    private static final ResourceLocation SHED = id("farm.shed");
    private static final ResourceLocation TEST_FARM = id("test_shed_farm");
    private static final ResourceLocation TEST_KIND = id("test_shed_kind");
    private static final ResourceLocation TEST_SHED = id("test.shed_small");
    private static final ResourceLocation TEST_SPLIT_FARM = id("test_split_farm");
    private static final ResourceLocation TEST_SPLIT_KIND = id("test_split_kind");
    private static final ResourceLocation TEST_SPLIT_SHED = id("test.split_shed");

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(FarmSubareaRulesGameTests.class);
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 1600)
    public static void farmStatesBeyondGardenBoundSplitOnlyForGarden(GameTestHelper helper) {
        var fixture = openFixture(helper, 16, 12);
        Map<Cell, Integer> ground = flat(fixture, 0, 0, 14, 10);
        helper.assertValueEqual(ground.size(), 140, "the test ground holds one hundred and forty columns");
        District district = synthetic(fixture, UUID.randomUUID(), FARM, ground);
        Set<Cell> all = new HashSet<>(ground.keySet());
        helper.assertTrue(Subareas.brush(fixture.level, fixture.colony, district, all, false, null).applied(),
            "the whole ground is brushed into one subarea");
        String id = stored(fixture, district).getFirst().id();

        SubareaStates.Outcome storage = SubareaStates.apply(fixture.level, fixture.colony, district, id, STORAGE);
        helper.assertTrue(storage.applied(), "storage takes any area: " + storage.reason());
        helper.assertValueEqual(storage.split(), 1, "storage never splits");
        helper.assertFalse(storage.filed(), "storage files no structure order");
        helper.assertValueEqual(Subareas.area(Subareas.explicit(fixture.level, fixture.colony, district, id)
            .orElseThrow()), 140, "the storage subarea keeps all one hundred and forty columns");

        SubareaStates.Outcome field = SubareaStates.apply(fixture.level, fixture.colony, district, id, FIELD);
        helper.assertTrue(field.applied(), "field takes one hundred and forty columns: " + field.reason());
        helper.assertValueEqual(field.split(), 1, "field never splits even above its minimum");
        helper.assertFalse(field.filed(), "field files no structure order");
        helper.assertValueEqual(Subareas.explicit(fixture.level, fixture.colony, district, id).orElseThrow()
            .kind(), Optional.of(FIELD), "field is written on the whole subarea");

        SubareaStates.Outcome garden = SubareaStates.apply(fixture.level, fixture.colony, district, id, GARDEN);
        helper.assertTrue(garden.applied(), "garden over ninety-five columns splits: " + garden.reason());
        helper.assertValueEqual(garden.split(), 2, "one hundred and forty columns split into two garden subareas");
        helper.assertFalse(garden.filed(), "a garden files no structure order");
        List<Parcel> pieces = stored(fixture, district);
        helper.assertValueEqual(pieces.size(), 2, "both garden pieces are stored as explicit subareas");
        Parcel first = pieces.stream().filter(piece -> piece.id().equals(id)).findFirst().orElseThrow();
        helper.assertValueEqual(Subareas.area(first), 95, "the first piece fills up to the garden bound and keeps its id");
        Set<Cell> covered = new HashSet<>();
        int total = 0;
        for (Parcel piece : pieces) {
            helper.assertValueEqual(piece.kind(), Optional.of(GARDEN), "every piece takes the garden state");
            Set<Cell> columns = columns(piece);
            helper.assertTrue(Subareas.area(piece) <= 95, "no piece passes the garden bound");
            helper.assertTrue(connected(columns), "every split piece is four-neighbour connected");
            helper.assertTrue(covered.addAll(columns), "split pieces never overlap");
            total += columns.size();
        }
        helper.assertValueEqual(total, 140, "the split keeps every column exactly once");
        helper.assertTrue(covered.equals(all), "the split covers exactly the brushed ground");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 1200)
    public static void nonRectangularSubareaCannotTakeShed(GameTestHelper helper) {
        var fixture = openFixture(helper, 8, 6);
        Map<Cell, Integer> ground = flat(fixture, 0, 0, 4, 2);
        District district = synthetic(fixture, UUID.randomUUID(), FARM, ground);
        Set<Cell> shape = new HashSet<>();
        shape.add(column(fixture, 0, 0));
        shape.add(column(fixture, 1, 0));
        shape.add(column(fixture, 2, 0));
        shape.add(column(fixture, 0, 1));
        helper.assertTrue(Subareas.brush(fixture.level, fixture.colony, district, shape, false, null).applied(),
            "the L-shaped subarea is brushed");
        String id = stored(fixture, district).getFirst().id();
        Parcel before = Subareas.explicit(fixture.level, fixture.colony, district, id).orElseThrow();
        SubareaKindConfig shed = SubareaKindConfigs.of(SHED).orElseThrow();
        helper.assertValueEqual(SubareaStates.refused(fixture.level, fixture.colony, district, before, shed),
            Optional.of("not_rectangle"), "the menu refuses a non-rectangular shed before it is chosen");

        SubareaStates.Outcome refused = SubareaStates.apply(fixture.level, fixture.colony, district, id, SHED);
        helper.assertFalse(refused.applied(), "a non-rectangular subarea cannot take the shed state");
        helper.assertValueEqual(refused.reason(), "not_rectangle", "the refusal names the rectangle rule");
        helper.assertFalse(refused.filed(), "no order is filed for a refused shape");
        helper.assertTrue(stored(fixture, district).equals(List.of(before)), "the refused shed changes nothing");
        helper.assertFalse(SubareaStates.underConstruction(fixture.level, fixture.colony, district, before),
            "no shed order is left open");

        Map<Cell, Integer> rectGround = flat(fixture, 0, 0, 4, 2);
        District rectangle = synthetic(fixture, UUID.randomUUID(), FARM, rectGround);
        helper.assertTrue(Subareas.brush(fixture.level, fixture.colony, rectangle,
            new HashSet<>(rectGround.keySet()), false, null).applied(), "the rectangle subarea is brushed");
        String rectId = stored(fixture, rectangle).getFirst().id();
        SubareaStates.Outcome applied = SubareaStates.apply(fixture.level, fixture.colony, rectangle, rectId, SHED);
        helper.assertTrue(applied.applied(), "a rectangular shed is accepted: " + applied.reason());
        helper.assertValueEqual(applied.split(), 1, "a shed is not split");
        helper.assertTrue(applied.filed(), "the shed files its build order");
        Parcel shedParcel = Subareas.explicit(fixture.level, fixture.colony, rectangle, rectId).orElseThrow();
        helper.assertValueEqual(shedParcel.kind(), Optional.of(SHED), "the shed state is written");
        helper.assertTrue(SubareaStates.underConstruction(fixture.level, fixture.colony, rectangle, shedParcel),
            "the filed shed order puts the subarea under construction");
        SubareaStates.Outcome later = SubareaStates.apply(fixture.level, fixture.colony, rectangle, rectId, GARDEN);
        helper.assertFalse(later.applied(), "a shed under construction keeps its state");
        helper.assertValueEqual(later.reason(), "under_construction", "the refusal names construction");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 1200)
    public static void blockedShedStructureRefusesWholeChangeAndChangesNoBlock(GameTestHelper helper) {
        var fixture = openFixture(helper, 8, 6);
        Map<Cell, Integer> ground = flat(fixture, 0, 0, 6, 4);
        District district = synthetic(fixture, UUID.randomUUID(), FARM, ground);
        helper.assertTrue(Subareas.brush(fixture.level, fixture.colony, district,
            new HashSet<>(ground.keySet()), false, null).applied(), "the rectangular ground is brushed");
        String id = stored(fixture, district).getFirst().id();
        Parcel before = Subareas.explicit(fixture.level, fixture.colony, district, id).orElseThrow();
        BlockPos blocked = fixture.origin;
        fixture.level.setBlockAndUpdate(blocked, Blocks.OAK_PLANKS.defaultBlockState());

        SubareaStates.Outcome refused = SubareaStates.apply(fixture.level, fixture.colony, district, id, SHED);
        helper.assertFalse(refused.applied(), "a blocked shed is refused");
        helper.assertValueEqual(refused.reason(), "structure_blocked", "the refusal names the obstruction");
        helper.assertFalse(refused.filed(), "no order is filed for a blocked structure");
        helper.assertTrue(stored(fixture, district).equals(List.of(before)),
            "the refused shed leaves the stored subarea unchanged");
        helper.assertTrue(Subareas.explicit(fixture.level, fixture.colony, district, id).orElseThrow()
            .kind().isEmpty(), "no shed state is written when the structure is blocked");
        helper.assertTrue(fixture.level.getBlockState(blocked).is(Blocks.OAK_PLANKS),
            "the blocking block is left as it was");
        helper.assertTrue(fixture.level.getBlockState(fixture.origin.offset(0, 6, 0)).isAir(),
            "no roof block is placed or replaced in the world");
        helper.assertFalse(SubareaStates.underConstruction(fixture.level, fixture.colony, district, before),
            "no order is left open for the refused shed");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 1200)
    public static void shedOrderBuildsPostsAndRoofWithBundledDefaults(GameTestHelper helper) {
        var fixture = openFixture(helper, 16, 12);
        Map<Cell, Integer> ground = flat(fixture, 0, 0, 11, 6);
        District district = synthetic(fixture, UUID.randomUUID(), FARM, ground);
        helper.assertTrue(Subareas.brush(fixture.level, fixture.colony, district,
            new HashSet<>(ground.keySet()), false, null).applied(), "the shed rectangle is brushed");
        String id = stored(fixture, district).getFirst().id();
        SubareaStates.Outcome applied = SubareaStates.apply(fixture.level, fixture.colony, district, id, SHED);
        helper.assertTrue(applied.applied(), "the rectangular shed is accepted: " + applied.reason());
        helper.assertTrue(applied.filed(), "the shed files its order");
        helper.assertValueEqual(applied.split(), 1, "the shed is not split");
        Parcel parcel = Subareas.explicit(fixture.level, fixture.colony, district, id).orElseThrow();
        helper.assertValueEqual(parcel.kind(), Optional.of(SHED), "the shed state is written into the subarea");

        SubareaKindConfig shed = SubareaKindConfigs.of(SHED).orElseThrow();
        SubareaBuilds.Draft draft = SubareaBuilds.plan(fixture.level, district, parcel, shed).orElseThrow();
        helper.assertFalse(draft.blocked(), "the shed blueprint is planned: " + draft.refusal());
        helper.assertValueEqual(draft.blueprint().name(),
            SubareaBuilds.orderName(district.id(), id), "the order is named after the subarea");
        BlockPos anchor = draft.anchor().block(fixture.level);
        helper.assertValueEqual(anchor, new BlockPos(fixture.origin.getX(), fixture.origin.getY() - 1,
            fixture.origin.getZ()), "the blueprint anchors at the lowest subarea cell");
        Map<BlockPos, BlockState> placed = blockMap(draft.blueprint().blocks());
        helper.assertValueEqual(placed.size(), draft.blueprint().blocks().size(),
            "every planned block sits at one offset");
        Set<Block> allowed = Set.of(Blocks.OAK_LOG, Blocks.OAK_PLANKS, Blocks.GLASS);
        for (BlockState state : placed.values()) {
            helper.assertTrue(allowed.contains(state.getBlock()),
                "a shed only uses existing logs, planks and glass: " + state);
        }
        long logs = placed.values().stream().filter(state -> state.getBlock() == Blocks.OAK_LOG).count();
        helper.assertValueEqual(logs, 30L, "six posts five logs high make thirty logs");
        int[][] posts = {{0, 0}, {5, 0}, {10, 0}, {0, 5}, {5, 5}, {10, 5}};
        for (int[] post : posts) {
            for (int rise = 1; rise <= 5; rise++) {
                BlockState at = placed.get(new BlockPos(post[0], rise, post[1]));
                helper.assertTrue(at != null && at.getBlock() == Blocks.OAK_LOG,
                    "a post stands at " + post[0] + "," + post[1] + " up to five logs");
            }
        }
        helper.assertFalse(placed.containsKey(new BlockPos(1, 1, 0)),
            "no post stands between the five-cell spacing");
        int planks = 0;
        int glass = 0;
        for (int x = 0; x < 11; x++) {
            for (int z = 0; z < 6; z++) {
                BlockPos roof = new BlockPos(x, 6, z);
                BlockState state = placed.get(roof);
                boolean border = x == 0 || x == 10 || z == 0 || z == 5;
                helper.assertTrue(state != null, "the roof covers every column at ground + five");
                helper.assertValueEqual(state.getBlock(), border ? Blocks.OAK_PLANKS : Blocks.GLASS,
                    "the roof is planks around the edge and glass inside");
                if (border) {
                    planks++;
                } else {
                    glass++;
                }
            }
        }
        helper.assertValueEqual(planks, 30, "the roof border is planks");
        helper.assertValueEqual(glass, 36, "the roof inside is glass");
        helper.assertValueEqual(placed.size(), 96, "the shed plan holds exactly its posts and roof");
        helper.assertTrue(placed.keySet().stream().allMatch(offset -> offset.getY() >= 1 && offset.getY() <= 6),
            "nothing is planned below the posts or above the roof");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 1200)
    public static void shedParametersAreConfigurablePerDataPack(GameTestHelper helper) {
        DistrictContents.register(new DistrictContents.Content(TEST_KIND, TEST_FARM,
            ResourceLocation.withDefaultNamespace("emerald"), DistrictContents.Stage.STANDARD));
        try {
            helper.assertTrue(SubareaKindConfigs.of(TEST_SHED).isPresent(),
                "the test shed state is loaded from the test data pack");
            var fixture = openFixture(helper, 16, 12);
            Map<Cell, Integer> ground = flat(fixture, 0, 0, 8, 6);
            District district = synthetic(fixture, UUID.randomUUID(), TEST_KIND, ground);
            helper.assertTrue(Subareas.brush(fixture.level, fixture.colony, district,
                new HashSet<>(ground.keySet()), false, null).applied(), "the custom shed rectangle is brushed");
            String id = stored(fixture, district).getFirst().id();
            SubareaStates.Outcome applied = SubareaStates.apply(fixture.level, fixture.colony, district, id,
                TEST_SHED);
            helper.assertTrue(applied.applied(), "the custom shed is accepted: " + applied.reason());
            helper.assertTrue(applied.filed(), "the custom shed files its order");
            Parcel parcel = Subareas.explicit(fixture.level, fixture.colony, district, id).orElseThrow();
            SubareaKindConfig state = SubareaKindConfigs.of(TEST_SHED).orElseThrow();
            SubareaBuilds.Draft draft = SubareaBuilds.plan(fixture.level, district, parcel, state).orElseThrow();
            helper.assertFalse(draft.blocked(), "the custom shed blueprint is planned: " + draft.refusal());
            Map<BlockPos, BlockState> placed = blockMap(draft.blueprint().blocks());
            long logs = placed.values().stream().filter(block -> block.getBlock() == Blocks.OAK_LOG).count();
            long planks = placed.values().stream().filter(block -> block.getBlock() == Blocks.OAK_PLANKS).count();
            long glass = placed.values().stream().filter(block -> block.getBlock() == Blocks.GLASS).count();
            helper.assertValueEqual(logs, 20L, "post_height two and spacing three give ten two-log posts");
            helper.assertValueEqual(planks, 24L, "the roof border of the eight by six shed is planks");
            helper.assertValueEqual(glass, 24L, "the roof inside of the eight by six shed is glass");
            helper.assertTrue(placed.containsKey(new BlockPos(3, 2, 0))
                && placed.get(new BlockPos(3, 2, 0)).getBlock() == Blocks.OAK_LOG,
                "a post stands every three cells along the side");
            helper.assertFalse(placed.containsKey(new BlockPos(1, 1, 0)),
                "no post stands between the configured spacing");
            BlockState roof = placed.get(new BlockPos(1, 5, 1));
            helper.assertTrue(roof != null && roof.getBlock() == Blocks.GLASS,
                "the configured roof height puts the glass roof five cells above the ground block");
            helper.assertTrue(placed.keySet().stream().allMatch(offset -> offset.getY() >= 1 && offset.getY() <= 5),
                "the configured post and roof heights bound the plan");
        } finally {
            DistrictContents.unregister(TEST_KIND);
        }
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 1600)
    public static void splitPiecesEachTakeTheStateAndFileTheirOwnOrder(GameTestHelper helper) {
        DistrictContents.register(new DistrictContents.Content(TEST_SPLIT_KIND, TEST_SPLIT_FARM,
            ResourceLocation.withDefaultNamespace("emerald"), DistrictContents.Stage.STANDARD));
        try {
            helper.assertTrue(SubareaKindConfigs.of(TEST_SPLIT_SHED).isPresent(),
                "the split shed state is loaded from the test data pack");
            var fixture = openFixture(helper, 8, 6);
            Map<Cell, Integer> ground = flat(fixture, 0, 0, 3, 1);
            District district = synthetic(fixture, UUID.randomUUID(), TEST_SPLIT_KIND, ground);
            helper.assertTrue(Subareas.brush(fixture.level, fixture.colony, district,
                new HashSet<>(ground.keySet()), false, null).applied(), "the three column rectangle is brushed");
            String id = stored(fixture, district).getFirst().id();

            SubareaStates.Outcome outcome = SubareaStates.apply(fixture.level, fixture.colony, district, id,
                TEST_SPLIT_SHED);
            helper.assertTrue(outcome.applied(), "the state splits the three columns: " + outcome.reason());
            helper.assertValueEqual(outcome.split(), 3, "three single-cell pieces are made");
            helper.assertTrue(outcome.filed(), "every split piece files its own shed order");
            List<Parcel> pieces = stored(fixture, district);
            helper.assertValueEqual(pieces.size(), 3, "all three pieces are explicit subareas");
            helper.assertTrue(pieces.stream().anyMatch(piece -> piece.id().equals(id)),
                "the first piece keeps the original id");
            for (Parcel piece : pieces) {
                helper.assertValueEqual(piece.kind(), Optional.of(TEST_SPLIT_SHED),
                    "every split piece takes the same state");
                helper.assertValueEqual(Subareas.area(piece), 1, "each piece holds its single column");
                helper.assertTrue(SubareaStates.underConstruction(fixture.level, fixture.colony, district, piece),
                    "each split piece has its own open structure order");
            }
        } finally {
            DistrictContents.unregister(TEST_SPLIT_KIND);
        }
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 2400)
    public static void splitPastTheUnifiedLimitRefusesWholeChange(GameTestHelper helper) {
        var fixture = openFixture(helper, 16, 12);
        Map<Cell, Integer> ground = flat(fixture, 0, 0, 16, 12);
        District district = synthetic(fixture, UUID.randomUUID(), FARM, ground);
        Set<Cell> target = rect(fixture, 0, 0, 12, 8);
        helper.assertTrue(Subareas.brush(fixture.level, fixture.colony, district, target, false, null).applied(),
            "the ninety-six column target is brushed");
        String id = stored(fixture, district).getFirst().id();
        List<Cell> outside = ground.keySet().stream().filter(cell -> !target.contains(cell))
            .sorted().limit(62).toList();
        helper.assertValueEqual(outside.size(), 62, "the test brushes sixty-two other subareas");
        for (Cell cell : outside) {
            helper.assertTrue(Subareas.brush(fixture.level, fixture.colony, district, Set.of(cell), false, null)
                .applied(), "the single-cell subarea is brushed");
        }
        helper.assertValueEqual(stored(fixture, district).size(), 63, "sixty-three explicit subareas exist");
        helper.assertValueEqual(Subareas.of(fixture.level, fixture.colony, district).count(), 64,
            "the implicit rest fills the unified limit exactly");
        List<Parcel> before = stored(fixture, district);

        SubareaStates.Outcome refused = SubareaStates.apply(fixture.level, fixture.colony, district, id, GARDEN);
        helper.assertFalse(refused.applied(), "a split that passes the unified limit is refused");
        helper.assertValueEqual(refused.reason(), "too_many_subareas", "the refusal names the unified limit");
        helper.assertFalse(refused.filed(), "nothing is filed on a refused split");
        helper.assertTrue(stored(fixture, district).equals(before),
            "the refused split leaves every stored subarea unchanged");
        Parcel targetAfter = Subareas.explicit(fixture.level, fixture.colony, district, id).orElseThrow();
        helper.assertValueEqual(Subareas.area(targetAfter), 96, "the target subarea keeps all its columns");
        helper.assertTrue(targetAfter.kind().isEmpty(), "the refused garden state writes nothing");
        helper.assertTrue(Subareas.explicit(fixture.level, fixture.colony, district, "subarea-64").isEmpty(),
            "no half-written split piece exists");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 1600)
    public static void districtOverTheAreaLimitRefusesStateWithClearMessage(GameTestHelper helper) {
        var fixture = openFixture(helper, 8, 6);
        Map<Cell, Integer> huge = new HashMap<>();
        for (int x = 0; x < 65; x++) {
            for (int z = 0; z < 64; z++) {
                huge.put(column(fixture, x, z), fixture.origin.getY() - 1);
            }
        }
        helper.assertValueEqual(huge.size(), 4160, "the synthetic district holds more than four thousand cells");
        District district = synthetic(fixture, UUID.randomUUID(), FARM, huge);
        helper.assertTrue(Subareas.brush(fixture.level, fixture.colony, district,
            new HashSet<>(huge.keySet()), false, null).applied(), "the oversized district is brushed");
        String id = stored(fixture, district).getFirst().id();
        Parcel before = Subareas.explicit(fixture.level, fixture.colony, district, id).orElseThrow();

        SubareaStates.Outcome refused = SubareaStates.apply(fixture.level, fixture.colony, district, id, GARDEN);
        helper.assertFalse(refused.applied(), "a district over the area limit refuses a state");
        helper.assertValueEqual(refused.reason(), "zone_too_large", "the refusal names the district area limit");
        helper.assertTrue(stored(fixture, district).equals(List.of(before)),
            "the refused state leaves the oversized subarea unchanged");
        helper.succeed();
    }

    // ------------------------------------------------------------------------------------------------ fixtures

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(FolkwaysVanillaMod.ID, path);
    }

    private static DistrictGrowthGameTests.Fixture openFixture(GameTestHelper helper, int width, int depth) {
        var fixture = new DistrictGrowthGameTests.Fixture(helper, width, depth);
        Cleanup.on(helper, fixture::close);
        Cleanup.on(helper, Subareas::forgetAll);
        return fixture;
    }

    private static District synthetic(DistrictGrowthGameTests.Fixture fixture, UUID id, ResourceLocation kind,
            Map<Cell, Integer> ground) {
        Set<SurfaceCell> cells = new HashSet<>();
        ground.forEach((cell, y) -> cells.add(new SurfaceCell(new BlockPos(cell.x(), y, cell.z()), Direction.UP)));
        return new District(id, kind, fixture.level.dimension().location(), new CompoundTag(), 0L, cells,
            null, 0, null, Map.of(), Map.of(), false, false);
    }

    private static Cell column(DistrictGrowthGameTests.Fixture fixture, int x, int z) {
        return new Cell(fixture.origin.getX() + x, fixture.origin.getZ() + z);
    }

    private static Set<Cell> rect(DistrictGrowthGameTests.Fixture fixture, int x, int z, int width, int depth) {
        Set<Cell> cells = new HashSet<>();
        for (int a = x; a < x + width; a++) {
            for (int b = z; b < z + depth; b++) {
                cells.add(column(fixture, a, b));
            }
        }
        return cells;
    }

    private static Map<Cell, Integer> flat(DistrictGrowthGameTests.Fixture fixture, int x, int z, int width,
            int depth) {
        Map<Cell, Integer> ground = new HashMap<>();
        rect(fixture, x, z, width, depth).forEach(cell -> ground.put(cell, fixture.origin.getY() - 1));
        return ground;
    }

    private static List<Parcel> stored(DistrictGrowthGameTests.Fixture fixture, District district) {
        return ColonyFront.of(fixture.colony).subareas(fixture.level, SubareaOwner.district(district.id()));
    }

    private static Set<Cell> columns(Parcel parcel) {
        Set<Cell> columns = new HashSet<>();
        for (SubareaCell cell : parcel.subareaCells()) {
            columns.add(new Cell(cell.block().getX(), cell.block().getZ()));
        }
        return columns;
    }

    private static boolean connected(Set<Cell> cells) {
        if (cells.isEmpty()) {
            return false;
        }
        Cell start = cells.iterator().next();
        Set<Cell> seen = new HashSet<>();
        ArrayDeque<Cell> pending = new ArrayDeque<>();
        pending.add(start);
        seen.add(start);
        while (!pending.isEmpty()) {
            Cell at = pending.removeFirst();
            for (Direction side : Direction.Plane.HORIZONTAL) {
                Cell next = at.move(side);
                if (cells.contains(next) && seen.add(next)) {
                    pending.add(next);
                }
            }
        }
        return seen.size() == cells.size();
    }

    private static Map<BlockPos, BlockState> blockMap(List<BlueprintBlock> blocks) {
        Map<BlockPos, BlockState> placed = new HashMap<>();
        for (BlueprintBlock block : blocks) {
            placed.put(block.offset(), block.state());
        }
        return placed;
    }
}
