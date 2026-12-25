package io.github.izakyl.folkways.vanilla;

import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.build.Blueprint;
import io.github.izakyl.folkways.core.build.BlueprintBlock;
import io.github.izakyl.folkways.core.build.BlueprintVolume;
import io.github.izakyl.folkways.core.build.BuildOrders;
import io.github.izakyl.folkways.core.build.district.District;
import io.github.izakyl.folkways.core.build.district.DistrictPlan.Cell;
import io.github.izakyl.folkways.core.build.district.SubareaBuilds;
import io.github.izakyl.folkways.core.build.district.SubareaStates;
import io.github.izakyl.folkways.core.build.district.Subareas;
import io.github.izakyl.folkways.core.build.district.SurfaceCell;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.parcel.api.ParcelSettings;
import io.github.izakyl.folkways.core.parcel.api.SubareaCell;
import io.github.izakyl.folkways.core.parcel.api.SubareaOwner;
import io.github.izakyl.folkways.core.parcel.api.SubareaSet;
import io.github.izakyl.folkways.core.testing.Cleanup;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import java.nio.charset.StandardCharsets;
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
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * W87: the subarea brush draws geometric subareas and nothing else, every refusal writes nothing, subarea states
 * come from the data pack and the state of a subarea under construction cannot be changed.
 */
@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder(FolkwaysVanillaMod.ID)
@PrefixGameTestTemplate(false)
public final class SubareaBrushGameTests {

    private static final ResourceLocation FARM = ResourceLocation.fromNamespaceAndPath(FolkwaysVanillaMod.ID, "farm");
    private static final ResourceLocation SHED =
        ResourceLocation.fromNamespaceAndPath(FolkwaysVanillaMod.ID, "farm.shed");
    private static final ResourceLocation GARDEN =
        ResourceLocation.fromNamespaceAndPath(FolkwaysVanillaMod.ID, "farm.garden");
    private static final ResourceLocation FIELD =
        ResourceLocation.fromNamespaceAndPath(FolkwaysVanillaMod.ID, "farm.field");
    private static final ResourceLocation OLD_MARKS =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "subdistrict_marks");

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(SubareaBrushGameTests.class);
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 800)
    public static void brushRefusesStrokeOutsideDistrictAndWritesNothing(GameTestHelper helper) {
        var fixture = openFixture(helper, 8, 6);
        District district = synthetic(fixture, UUID.randomUUID(), flat(fixture, 0, 0, 4, 3));

        Set<Cell> stroke = new HashSet<>();
        stroke.add(column(fixture, 1, 1));
        stroke.add(column(fixture, 9, 1));
        Subareas.Outcome outcome = Subareas.brush(fixture.level, fixture.colony, district, stroke, false, null);
        helper.assertFalse(outcome.applied(), "a stroke reaching outside the district is refused");
        helper.assertValueEqual(outcome.reason(), "outside_district", "the refusal names the missing ground");
        helper.assertTrue(stored(fixture, district).isEmpty(), "the refused stroke creates no subarea");
        helper.assertTrue(Subareas.explicit(fixture.level, fixture.colony, district, "subarea-1").isEmpty(),
            "no subarea record was written");
        helper.assertFalse(Subareas.of(fixture.level, fixture.colony, district).explicit(),
            "the district still has no explicit subareas");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 800)
    public static void brushSkipsAnotherSubareasCellsAndKeepsWhatRemains(GameTestHelper helper) {
        var fixture = openFixture(helper, 8, 6);
        District district = synthetic(fixture, UUID.randomUUID(), flat(fixture, 0, 0, 4, 2));

        Set<Cell> first = new HashSet<>();
        first.add(column(fixture, 0, 0));
        first.add(column(fixture, 1, 0));
        Subareas.Outcome applied = Subareas.brush(fixture.level, fixture.colony, district, first, false, null);
        helper.assertTrue(applied.applied(), "the first stroke paints one subarea: " + applied.reason());
        List<Parcel> before = stored(fixture, district);
        helper.assertValueEqual(before.size(), 1, "one explicit subarea was written");
        String id = before.getFirst().id();

        Set<Cell> crossing = new HashSet<>();
        crossing.add(column(fixture, 1, 0));
        crossing.add(column(fixture, 2, 0));
        Subareas.BrushPreview preview = Subareas.preview(fixture.level, fixture.colony, district, crossing, false,
            null);
        helper.assertTrue(preview.allowed(), "the partly covered stroke can still land its free cell");
        helper.assertTrue(preview.cells().equals(Set.of(column(fixture, 2, 0))),
            "the preview keeps only the cell the other subarea does not hold");
        helper.assertTrue(stored(fixture, district).equals(before), "the preview writes nothing");

        Subareas.Outcome outcome = Subareas.brush(fixture.level, fixture.colony, district, crossing, false, null);
        helper.assertTrue(outcome.applied(), "the stroke lands what another subarea leaves free: " + outcome.reason());
        List<Parcel> after = stored(fixture, district);
        helper.assertValueEqual(after.size(), 2, "the free cell becomes its own subarea");
        helper.assertTrue(columns(Subareas.explicit(fixture.level, fixture.colony, district, id).orElseThrow())
            .equals(first), "the existing subarea keeps its two cells");
        Parcel added = after.stream().filter(parcel -> !parcel.id().equals(id)).findFirst().orElseThrow();
        helper.assertTrue(columns(added).equals(Set.of(column(fixture, 2, 0))),
            "the new subarea holds only the free column");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 2400)
    public static void brushRefusesStrokePastTheUnifiedLimitWithoutPartialWrites(GameTestHelper helper) {
        var fixture = openFixture(helper, 16, 8);
        Map<Cell, Integer> ground = flat(fixture, 0, 0, 13, 5);
        helper.assertValueEqual(ground.size(), 65, "the test ground holds sixty-five columns");
        District district = synthetic(fixture, UUID.randomUUID(), ground);
        List<Cell> order = ground.keySet().stream().sorted().toList();

        for (int index = 0; index < 63; index++) {
            Subareas.Outcome outcome = Subareas.brush(fixture.level, fixture.colony, district,
                Set.of(order.get(index)), false, null);
            helper.assertTrue(outcome.applied(), "explicit subarea " + index + " is accepted: " + outcome.reason());
        }
        List<Parcel> allowed = stored(fixture, district);
        helper.assertValueEqual(allowed.size(), 63, "sixty-three explicit subareas fit with the implicit rest");
        Subareas.Listing before = Subareas.of(fixture.level, fixture.colony, district);
        helper.assertValueEqual(before.count(), 64, "sixty-three explicit groups plus the implicit rest");
        helper.assertValueEqual(before.areas().stream().mapToInt(Integer::intValue).sum(), 65,
            "every ground column is accounted for");

        Subareas.Outcome refused = Subareas.brush(fixture.level, fixture.colony, district,
            Set.of(order.get(63)), false, null);
        helper.assertFalse(refused.applied(), "a sixty-fifth subarea is refused");
        helper.assertValueEqual(refused.reason(), "too_many_subareas", "the refusal names the unified limit");
        helper.assertTrue(stored(fixture, district).equals(allowed),
            "the refused stroke leaves the stored subareas unchanged");
        Subareas.forget(fixture.colony, district.id());
        Subareas.Listing after = Subareas.of(fixture.level, fixture.colony, district);
        helper.assertValueEqual(after.count(), 64, "the refused stroke loses no subarea");
        helper.assertValueEqual(after.areas().stream().mapToInt(Integer::intValue).sum(), 65,
            "the refused stroke loses no ground column");
        Parcel rest = after.subareas().stream().filter(parcel -> parcel.id().equals(SubareaSet.DEFAULT_ID))
            .findFirst().orElseThrow();
        helper.assertValueEqual(Subareas.area(rest), 2, "the implicit rest keeps its two unassigned columns");
        helper.assertTrue(Subareas.explicit(fixture.level, fixture.colony, district, "subarea-64").isEmpty(),
            "no half-written sixty-fourth subarea exists");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 800)
    public static void brushMakesOneSubareaPerConnectedPieceAndSetsNoState(GameTestHelper helper) {
        var fixture = openFixture(helper, 8, 6);
        District district = synthetic(fixture, UUID.randomUUID(), flat(fixture, 0, 0, 4, 2));

        Set<Cell> stroke = new HashSet<>();
        stroke.add(column(fixture, 0, 0));
        stroke.add(column(fixture, 2, 0));
        Subareas.Outcome outcome = Subareas.brush(fixture.level, fixture.colony, district, stroke, false, null);
        helper.assertTrue(outcome.applied(), "the disconnected stroke is applied: " + outcome.reason());

        List<Parcel> records = stored(fixture, district);
        helper.assertValueEqual(records.size(), 2, "each connected piece becomes its own subarea");
        helper.assertTrue(!records.get(0).id().equals(records.get(1).id()), "the two subareas have distinct ids");
        Set<Cell> covered = new HashSet<>();
        for (Parcel parcel : records) {
            helper.assertTrue(parcel.kind().isEmpty(), "the brush never writes a state");
            helper.assertValueEqual(Subareas.area(parcel), 1, "each piece keeps its own single column");
            covered.addAll(columns(parcel));
        }
        helper.assertTrue(covered.equals(stroke), "the two subareas cover exactly the brushed columns");
        helper.assertTrue(Subareas.of(fixture.level, fixture.colony, district).explicit(),
            "the district is now divided by explicit records");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 800)
    public static void brushExtendsExistingSubareaWithoutTouchingItsState(GameTestHelper helper) {
        var fixture = openFixture(helper, 8, 6);
        District district = synthetic(fixture, UUID.randomUUID(), flat(fixture, 0, 0, 4, 2));

        Set<Cell> first = new HashSet<>();
        first.add(column(fixture, 0, 0));
        first.add(column(fixture, 1, 0));
        helper.assertTrue(Subareas.brush(fixture.level, fixture.colony, district, first, false, null).applied(),
            "the first stroke is applied");
        String id = stored(fixture, district).getFirst().id();

        SubareaStates.Outcome applied = SubareaStates.apply(fixture.level, fixture.colony, district, id, SHED);
        helper.assertTrue(applied.applied(), "the shed state is set on the subarea: " + applied.reason());
        helper.assertValueEqual(Subareas.explicit(fixture.level, fixture.colony, district, id).orElseThrow()
            .kind(), Optional.of(SHED), "the state is written into the subarea");

        Set<Cell> extension = Set.of(column(fixture, 2, 0));
        Subareas.Outcome grown = Subareas.brush(fixture.level, fixture.colony, district, extension, false, id);
        helper.assertTrue(grown.applied(), "the brush grows the existing subarea: " + grown.reason());
        Parcel after = Subareas.explicit(fixture.level, fixture.colony, district, id).orElseThrow();
        helper.assertValueEqual(after.kind(), Optional.of(SHED), "growing a subarea leaves its state as it stands");
        helper.assertValueEqual(Subareas.area(after), 3, "the subarea grew by the brushed column");
        helper.assertTrue(columns(after).contains(column(fixture, 2, 0)), "the new column joined the subarea");
        helper.assertValueEqual(stored(fixture, district).size(), 1, "no second subarea was created");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 800)
    public static void farmCandidatesComeFromTheDataPack(GameTestHelper helper) {
        var fixture = openFixture(helper, 8, 6);
        District district = synthetic(fixture, UUID.randomUUID(), flat(fixture, 0, 0, 2, 1));

        List<String> ids = SubareaStates.candidates(district).stream()
            .map(state -> state.id().toString()).toList();
        List<String> expected = List.of("folkways_vanilla:farm.fallow", "folkways_vanilla:farm.field",
            "folkways_vanilla:farm.garden", "folkways_vanilla:farm.homestead", "folkways_vanilla:farm.shed",
            "folkways_vanilla:farm.storage");
        helper.assertTrue(ids.equals(expected), "farm states are exactly the six data files, in id order: " + ids);
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 800)
    public static void settingAStateWritesItIntoTheUnifiedSubarea(GameTestHelper helper) {
        var fixture = openFixture(helper, 8, 6);
        District district = synthetic(fixture, UUID.randomUUID(), flat(fixture, 0, 0, 4, 2));

        Set<Cell> stroke = new HashSet<>();
        stroke.add(column(fixture, 0, 0));
        stroke.add(column(fixture, 1, 0));
        helper.assertTrue(Subareas.brush(fixture.level, fixture.colony, district, stroke, false, null).applied(),
            "the subarea is brushed");
        String id = stored(fixture, district).getFirst().id();

        SubareaStates.Outcome outcome = SubareaStates.apply(fixture.level, fixture.colony, district, id, SHED);
        helper.assertTrue(outcome.applied(), "the selected state is written: " + outcome.reason());
        helper.assertValueEqual(Subareas.explicit(fixture.level, fixture.colony, district, id).orElseThrow()
            .kind(), Optional.of(SHED), "the explicit subarea carries the state");
        Optional<Parcel> listed = Subareas.of(fixture.level, fixture.colony, district).subareas().stream()
            .filter(parcel -> parcel.id().equals(id)).findFirst();
        helper.assertTrue(listed.isPresent(), "the subarea is listed in the unified listing");
        helper.assertValueEqual(listed.get().kind(), Optional.of(SHED),
            "the unified parcel's kind equals the state's id");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 1200)
    public static void areaRulesRefuseOrAllowAccordingToTheConfiguredBounds(GameTestHelper helper) {
        var fixture = openFixture(helper, 16, 12);
        Map<Cell, Integer> bigGround = flat(fixture, 0, 0, 12, 8);
        helper.assertValueEqual(bigGround.size(), 96, "the large test ground is ninety-six columns");
        District bigDistrict = synthetic(fixture, UUID.randomUUID(), bigGround);
        Set<Cell> bigCells = new HashSet<>(bigGround.keySet());
        helper.assertTrue(Subareas.brush(fixture.level, fixture.colony, bigDistrict, bigCells, false, null).applied(),
            "the ninety-six column subarea is brushed");
        String bigId = stored(fixture, bigDistrict).getFirst().id();
        helper.assertValueEqual(Subareas.area(Subareas.explicit(fixture.level, fixture.colony, bigDistrict, bigId)
            .orElseThrow()), 96, "the brushed subarea holds ninety-six columns");

        SubareaStates.Outcome garden = SubareaStates.apply(fixture.level, fixture.colony, bigDistrict, bigId, GARDEN);
        helper.assertTrue(garden.applied(), "garden over ninety-five columns splits automatically: " + garden.reason());
        helper.assertValueEqual(garden.split(), 2, "ninety-six columns split into two garden subareas");
        helper.assertFalse(garden.filed(), "a garden files no build order");
        List<Parcel> split = stored(fixture, bigDistrict);
        helper.assertValueEqual(split.size(), 2, "both garden pieces are stored as explicit subareas");
        for (Parcel piece : split) {
            helper.assertValueEqual(piece.kind(), Optional.of(GARDEN), "every piece takes the garden state");
            helper.assertTrue(Subareas.area(piece) <= 95, "no piece passes the garden bound");
        }
        helper.assertValueEqual(split.stream().mapToInt(Subareas::area).sum(), 96,
            "the split keeps every column exactly once");
        helper.assertTrue(Subareas.explicit(fixture.level, fixture.colony, bigDistrict, bigId).orElseThrow()
            .kind().filter(GARDEN::equals).isPresent(), "the first piece keeps the original id");

        District shedDistrict = synthetic(fixture, UUID.randomUUID(), bigGround);
        helper.assertTrue(Subareas.brush(fixture.level, fixture.colony, shedDistrict, bigCells, false, null)
            .applied(), "the ninety-six column shed subarea is brushed");
        String shedId = stored(fixture, shedDistrict).getFirst().id();
        SubareaStates.Outcome shed = SubareaStates.apply(fixture.level, fixture.colony, shedDistrict, shedId, SHED);
        helper.assertTrue(shed.applied(), "shed has no upper bound and accepts ninety-six columns: " + shed.reason());
        helper.assertValueEqual(shed.split(), 1, "a shed is never split by area");
        helper.assertValueEqual(Subareas.explicit(fixture.level, fixture.colony, shedDistrict, shedId).orElseThrow()
            .kind(), Optional.of(SHED), "shed is written on the large subarea");
        helper.assertTrue(shed.filed(), "the shed structure files its build order");

        Map<Cell, Integer> smallGround = flat(fixture, 0, 0, 4, 2);
        District smallDistrict = synthetic(fixture, UUID.randomUUID(), smallGround);
        helper.assertTrue(Subareas.brush(fixture.level, fixture.colony, smallDistrict,
            new HashSet<>(smallGround.keySet()), false, null).applied(), "the eight column subarea is brushed");
        String smallId = stored(fixture, smallDistrict).getFirst().id();
        SubareaStates.Outcome field = SubareaStates.apply(fixture.level, fixture.colony, smallDistrict, smallId,
            FIELD);
        helper.assertFalse(field.applied(), "field under ninety-six columns is refused");
        helper.assertValueEqual(field.reason(), "area_too_small", "the refusal names the shortfall");
        helper.assertTrue(Subareas.explicit(fixture.level, fixture.colony, smallDistrict, smallId).orElseThrow()
            .kind().isEmpty(), "the refused field state writes nothing");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 1200)
    public static void openOrdersKeepASubareaFromChangingState(GameTestHelper helper) {
        var fixture = openFixture(helper, 8, 6);
        Map<Cell, Integer> ground = flat(fixture, 0, 0, 4, 2);
        District district = synthetic(fixture, UUID.randomUUID(), ground);
        helper.assertTrue(Subareas.brush(fixture.level, fixture.colony, district,
            new HashSet<>(ground.keySet()), false, null).applied(), "the subarea is brushed");
        String id = stored(fixture, district).getFirst().id();
        Parcel parcel = Subareas.explicit(fixture.level, fixture.colony, district, id).orElseThrow();
        BlockPos anchor = parcel.subareaCells().iterator().next().block();

        List<BlueprintBlock> blocks = List.of(new BlueprintBlock(BlockPos.ZERO, Blocks.AIR.defaultBlockState()));
        BlueprintVolume volume = BlueprintVolume.around(blocks.stream().map(BlueprintBlock::offset).toList())
            .orElseThrow();
        String name = SubareaBuilds.orderName(district.id(), parcel.id());
        helper.assertValueEqual(name, "subarea:" + district.id() + ":" + parcel.id(),
            "a subarea's order name names the district and the subarea");
        helper.assertTrue(name.length() <= 64,
            "an order name fits what a drawing keeps of its name, so it is found again: " + name.length());
        Blueprint blueprint = new Blueprint(UUID.randomUUID(), name, blocks, List.of(), List.of(), volume,
            fixture.level.getGameTime(), true);
        helper.assertTrue(BuildOrders.fileOnce(fixture.colony, fixture.level, blueprint,
            WorldPos.of(fixture.level, anchor)), "the test order is filed under the subarea's order name");
        helper.assertTrue(SubareaStates.underConstruction(fixture.level, fixture.colony, district, parcel),
            "an open order keeps the subarea under construction");

        List<Parcel> before = stored(fixture, district);
        SubareaStates.Outcome refused = SubareaStates.apply(fixture.level, fixture.colony, district, id, SHED);
        helper.assertFalse(refused.applied(), "a subarea under construction refuses a new state");
        helper.assertValueEqual(refused.reason(), "under_construction", "the refusal names construction");
        helper.assertTrue(stored(fixture, district).equals(before),
            "the refusal leaves the subarea unchanged");
        helper.assertTrue(Subareas.explicit(fixture.level, fixture.colony, district, id).orElseThrow()
            .kind().isEmpty(), "no state is written while the orders are out");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 800)
    public static void brushAndStateWriteNeverTouchTheOldMarksBag(GameTestHelper helper) {
        var fixture = openFixture(helper, 8, 6);
        Map<Cell, Integer> ground = flat(fixture, 0, 0, 4, 2);
        District district = synthetic(fixture, UUID.randomUUID(), ground);
        helper.assertTrue(Subareas.brush(fixture.level, fixture.colony, district,
            Set.of(column(fixture, 0, 0), column(fixture, 1, 0)), false, null).applied(), "the subarea is brushed");
        String id = stored(fixture, district).getFirst().id();
        helper.assertTrue(SubareaStates.apply(fixture.level, fixture.colony, district, id, SHED).applied(),
            "the state is written");
        helper.assertTrue(Reader.of(fixture.colony.kept(OLD_MARKS)).keys().isEmpty(),
            "neither the brush nor a state write creates the old subdistrict_marks kept bag");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 1200)
    public static void anOverlongSubareaIdFilesItsOrdersUnderTheShortName(GameTestHelper helper) {
        var fixture = openFixture(helper, 8, 6);
        Map<Cell, Integer> ground = flat(fixture, 0, 0, 4, 2);
        District district = synthetic(fixture, UUID.randomUUID(), ground);

        // An id long enough that the plain name would not fit what a drawing keeps of its name.
        String id = "subarea-" + "x".repeat(48);
        ResourceLocation role = ParcelRoles.defaultRole(district.kind());
        ParcelSettings settings = ParcelSettings.empty().conformedTo(ParcelRoles.require(role).schema());
        Set<SubareaCell> cells = new HashSet<>();
        ground.forEach((cell, y) -> cells.add(SubareaCell.of(new BlockPos(cell.x(), y, cell.z()), Direction.UP)));
        SubareaOwner owner = SubareaOwner.district(district.id());
        ColonyFront.of(fixture.colony).setSubareas(fixture.level, owner,
            List.of(new Parcel(id, role, cells, settings, Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.of(owner))));
        Subareas.forget(fixture.colony, district.id());

        Parcel parcel = Subareas.explicit(fixture.level, fixture.colony, district, id).orElseThrow();
        String plain = "subarea:" + district.id() + ":" + id;
        helper.assertTrue(plain.length() > 64, "the plain name would be cut short by a drawing: " + plain.length());
        String name = SubareaBuilds.orderName(district.id(), id);
        helper.assertValueEqual(name, "subarea:" + UUID.nameUUIDFromBytes(
            (district.id() + "/" + id).getBytes(StandardCharsets.UTF_8)),
            "an overlong name falls back to the short form");
        helper.assertTrue(name.length() <= 64, "the short form fits what a drawing keeps: " + name.length());

        BlockPos anchor = parcel.subareaCells().iterator().next().block();
        List<BlueprintBlock> blocks = List.of(new BlueprintBlock(BlockPos.ZERO, Blocks.AIR.defaultBlockState()));
        BlueprintVolume volume = BlueprintVolume.around(blocks.stream().map(BlueprintBlock::offset).toList())
            .orElseThrow();
        Blueprint blueprint = new Blueprint(UUID.randomUUID(), name, blocks, List.of(), List.of(), volume,
            fixture.level.getGameTime(), true);
        helper.assertValueEqual(blueprint.name(), name, "the drawing keeps the whole short name");
        helper.assertTrue(BuildOrders.fileOnce(fixture.colony, fixture.level, blueprint,
            WorldPos.of(fixture.level, anchor)), "the order is filed under the short name");

        helper.assertTrue(SubareaStates.underConstruction(fixture.level, fixture.colony, district, parcel),
            "an order filed under the short name keeps the subarea under construction");
        List<Parcel> before = stored(fixture, district);
        SubareaStates.Outcome refused = SubareaStates.apply(fixture.level, fixture.colony, district, id, SHED);
        helper.assertFalse(refused.applied(), "a subarea under construction refuses a new state");
        helper.assertValueEqual(refused.reason(), "under_construction", "the refusal names construction");
        helper.assertTrue(stored(fixture, district).equals(before),
            "the refusal leaves the subarea unchanged");
        helper.assertTrue(Subareas.explicit(fixture.level, fixture.colony, district, id).orElseThrow()
            .kind().isEmpty(), "no state is written while the orders are out");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 1200)
    public static void rectangularStrokeDrawsCompleteRectangularShedSubarea(GameTestHelper helper) {
        var fixture = openFixture(helper, 8, 6);
        Map<Cell, Integer> ground = flat(fixture, 0, 0, 5, 4);
        District district = synthetic(fixture, UUID.randomUUID(), ground);
        Set<Cell> stroke = rectBrush(fixture, 1, 1, 4, 3);
        helper.assertValueEqual(stroke.size(), 12, "a four by three rectangle fills twelve columns");

        Subareas.Outcome outcome = Subareas.brush(fixture.level, fixture.colony, district, stroke, false, null);
        helper.assertTrue(outcome.applied(), "the rectangular stroke paints one subarea: " + outcome.reason());
        List<Parcel> records = stored(fixture, district);
        helper.assertValueEqual(records.size(), 1, "the rectangle is one connected subarea");
        Parcel parcel = records.getFirst();
        helper.assertTrue(columns(parcel).equals(stroke), "the subarea holds every brushed column");
        helper.assertValueEqual(Subareas.area(parcel), 12, "the subarea is a complete rectangle");

        SubareaStates.Outcome applied = SubareaStates.apply(fixture.level, fixture.colony, district, parcel.id(), SHED);
        helper.assertTrue(applied.applied(), "the rectangular subarea takes the shed state: " + applied.reason());
        helper.assertValueEqual(applied.split(), 1, "the shed is not split");
        helper.assertTrue(applied.filed(), "the shed files its build order");
        helper.assertValueEqual(Subareas.explicit(fixture.level, fixture.colony, district, parcel.id()).orElseThrow()
            .kind(), Optional.of(SHED), "the shed state is written");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 1200)
    public static void rectangularStrokeSkipsAColumnOfAnotherSubareaAndStillRefusesOutside(GameTestHelper helper) {
        var fixture = openFixture(helper, 8, 6);
        District district = synthetic(fixture, UUID.randomUUID(), flat(fixture, 0, 0, 4, 3));

        Set<Cell> outside = rectBrush(fixture, 2, 1, 4, 2);
        Subareas.Outcome refusedOutside = Subareas.brush(fixture.level, fixture.colony, district, outside, false, null);
        helper.assertFalse(refusedOutside.applied(), "a rectangle reaching outside the district is refused");
        helper.assertValueEqual(refusedOutside.reason(), "outside_district", "the refusal names the missing ground");
        helper.assertTrue(stored(fixture, district).isEmpty(), "the refused rectangle creates no subarea");

        Set<Cell> first = rectBrush(fixture, 1, 1, 1, 1);
        Set<Cell> firstColumns = rect(fixture, 1, 1, 1, 1);
        helper.assertValueEqual(first.size(), 1, "the first subarea is a single column");
        helper.assertTrue(Subareas.brush(fixture.level, fixture.colony, district, first, false, null).applied(),
            "the first rectangle paints a subarea");
        String id = stored(fixture, district).getFirst().id();

        Set<Cell> crossing = rectBrush(fixture, 0, 0, 2, 2);
        helper.assertValueEqual(crossing.size(), 9, "the crossing rectangle covers a three by three square");
        Set<Cell> remaining = new HashSet<>(crossing);
        remaining.removeAll(firstColumns);
        helper.assertValueEqual(remaining.size(), 8, "one column of the rectangle is held by another subarea");
        Subareas.BrushPreview preview = Subareas.preview(fixture.level, fixture.colony, district, crossing, false,
            null);
        helper.assertTrue(preview.allowed(), "the rectangle still lands the columns that are free");
        helper.assertTrue(preview.cells().equals(remaining), "the preview leaves out the held column");

        Subareas.Outcome landed = Subareas.brush(fixture.level, fixture.colony, district, crossing, false, null);
        helper.assertTrue(landed.applied(), "the rectangle lands its free columns: " + landed.reason());
        List<Parcel> after = stored(fixture, district);
        helper.assertValueEqual(after.size(), 2, "the rectangle becomes one new subarea");
        helper.assertTrue(columns(Subareas.explicit(fixture.level, fixture.colony, district, id).orElseThrow())
            .equals(firstColumns), "the existing subarea keeps its column unchanged");
        Parcel added = after.stream().filter(parcel -> !parcel.id().equals(id)).findFirst().orElseThrow();
        helper.assertTrue(columns(added).equals(remaining), "the new subarea holds only the remaining columns");
        helper.assertTrue(added.kind().isEmpty(), "the brush sets no state on the new subarea");

        Set<Cell> outsideOverlap = rectBrush(fixture, 1, 1, 4, 2);
        helper.assertTrue(outsideOverlap.contains(column(fixture, 1, 1)),
            "the outside rectangle also covers a column of the existing subarea");
        Subareas.Outcome refusedBoth = Subareas.brush(fixture.level, fixture.colony, district, outsideOverlap, false,
            null);
        helper.assertFalse(refusedBoth.applied(), "a rectangle that also leaves the district is refused whole");
        helper.assertValueEqual(refusedBoth.reason(), "outside_district",
            "leaving the district still refuses the whole rectangle");
        helper.assertTrue(stored(fixture, district).equals(after),
            "the refused rectangle writes no partial subarea");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 2400)
    public static void rectangularStrokeRespectsTheUnifiedSubareaLimit(GameTestHelper helper) {
        var fixture = openFixture(helper, 16, 8);
        Map<Cell, Integer> ground = flat(fixture, 0, 0, 13, 5);
        helper.assertValueEqual(ground.size(), 65, "the test ground holds sixty-five columns");
        District district = synthetic(fixture, UUID.randomUUID(), ground);
        List<Cell> order = ground.keySet().stream().sorted().toList();

        for (int index = 0; index < 63; index++) {
            Subareas.Outcome outcome = Subareas.brush(fixture.level, fixture.colony, district,
                rectBrushOf(fixture, order.get(index)), false, null);
            helper.assertTrue(outcome.applied(), "rectangular subarea " + index + " is accepted: " + outcome.reason());
        }
        List<Parcel> allowed = stored(fixture, district);
        helper.assertValueEqual(allowed.size(), 63, "sixty-three rectangular subareas fit with the implicit rest");

        Subareas.Outcome refused = Subareas.brush(fixture.level, fixture.colony, district,
            rectBrushOf(fixture, order.get(63)), false, null);
        helper.assertFalse(refused.applied(), "a sixty-fifth subarea from the rectangle brush is refused");
        helper.assertValueEqual(refused.reason(), "too_many_subareas", "the refusal names the unified limit");
        helper.assertTrue(stored(fixture, district).equals(allowed),
            "the refused rectangle leaves the stored subareas unchanged");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 800)
    public static void brushLeavesOutSubareaSoRemainingCellsBecomeTwoNewSubareas(GameTestHelper helper) {
        var fixture = openFixture(helper, 8, 6);
        District district = synthetic(fixture, UUID.randomUUID(), flat(fixture, 0, 0, 4, 1));

        Set<Cell> middle = Set.of(column(fixture, 2, 0));
        helper.assertTrue(Subareas.brush(fixture.level, fixture.colony, district, middle, false, null).applied(),
            "the middle column is painted as its own subarea");
        String middleId = stored(fixture, district).getFirst().id();

        Set<Cell> stroke = new HashSet<>();
        stroke.add(column(fixture, 1, 0));
        stroke.add(column(fixture, 2, 0));
        stroke.add(column(fixture, 3, 0));
        Set<Cell> free = Set.of(column(fixture, 1, 0), column(fixture, 3, 0));
        Subareas.BrushPreview preview = Subareas.preview(fixture.level, fixture.colony, district, stroke, false, null);
        helper.assertTrue(preview.allowed(), "the stroke keeps its two free sides");
        helper.assertTrue(preview.cells().equals(free), "the preview shows both free sides");

        Subareas.Outcome outcome = Subareas.brush(fixture.level, fixture.colony, district, stroke, false, null);
        helper.assertTrue(outcome.applied(), "the stroke lands with the held cell left out: " + outcome.reason());
        List<Parcel> after = stored(fixture, district);
        helper.assertValueEqual(after.size(), 3, "the trimmed stroke becomes two new subareas beside the old one");
        helper.assertTrue(columns(Subareas.explicit(fixture.level, fixture.colony, district, middleId).orElseThrow())
            .equals(middle), "the existing middle subarea is unchanged");
        Set<Set<Cell>> fresh = new HashSet<>();
        after.stream().filter(parcel -> !parcel.id().equals(middleId)).forEach(parcel -> fresh.add(columns(parcel)));
        Set<Set<Cell>> expected = Set.of(Set.of(column(fixture, 1, 0)), Set.of(column(fixture, 3, 0)));
        helper.assertTrue(fresh.equals(expected), "each free side becomes its own single-column subarea: " + fresh);
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 800)
    public static void brushRefusesStrokeEntirelyHeldByAnotherSubarea(GameTestHelper helper) {
        var fixture = openFixture(helper, 8, 6);
        District district = synthetic(fixture, UUID.randomUUID(), flat(fixture, 0, 0, 4, 2));

        Set<Cell> first = Set.of(column(fixture, 0, 0), column(fixture, 1, 0));
        helper.assertTrue(Subareas.brush(fixture.level, fixture.colony, district, first, false, null).applied(),
            "the first stroke paints one subarea");
        List<Parcel> before = stored(fixture, district);
        helper.assertValueEqual(before.size(), 1, "one explicit subarea is stored");

        Subareas.BrushPreview preview = Subareas.preview(fixture.level, fixture.colony, district, first, false, null);
        helper.assertFalse(preview.allowed(), "a stroke wholly held by another subarea has nothing to land");
        helper.assertValueEqual(preview.reason(), "covered_by_subarea", "the preview names the covering subarea");
        helper.assertTrue(preview.cells().isEmpty(), "the preview shows no cell");
        helper.assertTrue(stored(fixture, district).equals(before), "the preview writes nothing");

        Subareas.Outcome outcome = Subareas.brush(fixture.level, fixture.colony, district, first, false, null);
        helper.assertFalse(outcome.applied(), "a stroke wholly covered by another subarea is refused");
        helper.assertValueEqual(outcome.reason(), "covered_by_subarea", "the refusal names the covering subarea");
        helper.assertTrue(stored(fixture, district).equals(before),
            "the refused stroke leaves the stored subarea unchanged");
        helper.assertValueEqual(stored(fixture, district).size(), 1, "no new subarea was written");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 800)
    public static void brushRefusesStrokeRepeatingOnlyItsOwnSubarea(GameTestHelper helper) {
        var fixture = openFixture(helper, 8, 6);
        District district = synthetic(fixture, UUID.randomUUID(), flat(fixture, 0, 0, 4, 2));

        Set<Cell> first = Set.of(column(fixture, 0, 0), column(fixture, 1, 0));
        helper.assertTrue(Subareas.brush(fixture.level, fixture.colony, district, first, false, null).applied(),
            "the first stroke paints one subarea");
        String id = stored(fixture, district).getFirst().id();

        Subareas.BrushPreview preview = Subareas.preview(fixture.level, fixture.colony, district, first, false, id);
        helper.assertFalse(preview.allowed(), "a stroke that only repeats the target subarea has nothing new to land");
        helper.assertValueEqual(preview.reason(), "covered_by_subarea", "the preview names the covered ground");
        helper.assertTrue(preview.cells().isEmpty(), "the preview shows no cell");

        Subareas.Outcome refused = Subareas.brush(fixture.level, fixture.colony, district, first, false, id);
        helper.assertFalse(refused.applied(), "a stroke wholly inside the target subarea is refused");
        helper.assertValueEqual(refused.reason(), "covered_by_subarea", "the refusal names the covered ground");
        helper.assertValueEqual(stored(fixture, district).size(), 1, "no new subarea was written");
        helper.assertTrue(columns(Subareas.explicit(fixture.level, fixture.colony, district, id).orElseThrow())
            .equals(first), "the target subarea is unchanged");

        Set<Cell> extending = Set.of(column(fixture, 0, 0), column(fixture, 1, 0), column(fixture, 2, 0));
        Subareas.BrushPreview grown = Subareas.preview(fixture.level, fixture.colony, district, extending, false, id);
        helper.assertTrue(grown.allowed(), "the new column of an extending stroke still lands");
        helper.assertTrue(grown.cells().equals(Set.of(column(fixture, 2, 0))),
            "the preview leaves out the target's own columns");
        helper.assertTrue(Subareas.brush(fixture.level, fixture.colony, district, extending, false, id).applied(),
            "a stroke that adds a new column still grows the target");
        helper.assertValueEqual(Subareas.area(Subareas.explicit(fixture.level, fixture.colony, district, id)
            .orElseThrow()), 3, "the target grew by its new column only");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 2400)
    public static void brushCountsSplitPiecesAgainstTheUnifiedLimitAndWritesNothing(GameTestHelper helper) {
        var fixture = openFixture(helper, 16, 8);
        Map<Cell, Integer> ground = flat(fixture, 0, 0, 13, 5);
        helper.assertValueEqual(ground.size(), 65, "the test ground holds sixty-five columns");
        District district = synthetic(fixture, UUID.randomUUID(), ground);
        Set<Cell> left = Set.of(column(fixture, 3, 0));
        Set<Cell> middle = Set.of(column(fixture, 4, 0));
        Set<Cell> right = Set.of(column(fixture, 5, 0));
        Set<Cell> spare = Set.of(column(fixture, 9, 2));
        Set<Cell> kept = new HashSet<>();
        kept.addAll(left);
        kept.addAll(right);
        kept.addAll(spare);

        List<Cell> painted = ground.keySet().stream().sorted().filter(cell -> !kept.contains(cell)).toList();
        helper.assertValueEqual(painted.size(), 62, "sixty-two columns take explicit subareas");
        for (Cell cell : painted) {
            Subareas.Outcome outcome = Subareas.brush(fixture.level, fixture.colony, district, Set.of(cell), false,
                null);
            helper.assertTrue(outcome.applied(), "single-column subarea is accepted: " + outcome.reason());
        }
        List<Parcel> before = stored(fixture, district);
        helper.assertValueEqual(before.size(), 62, "sixty-two explicit subareas are stored");
        helper.assertValueEqual(Subareas.of(fixture.level, fixture.colony, district).count(), 63,
            "the implicit rest fills the sixty-third part and one part still fits");

        Set<Cell> split = new HashSet<>();
        split.addAll(left);
        split.addAll(middle);
        split.addAll(right);
        Subareas.BrushPreview preview = Subareas.preview(fixture.level, fixture.colony, district, split, false, null);
        helper.assertTrue(preview.allowed(), "the stroke lands its two free sides");
        helper.assertTrue(preview.cells().equals(Set.of(column(fixture, 3, 0), column(fixture, 5, 0))),
            "the preview shows the two free sides");

        Subareas.Outcome refused = Subareas.brush(fixture.level, fixture.colony, district, split, false, null);
        helper.assertFalse(refused.applied(),
            "a stroke whose two pieces would pass the unified limit is refused whole");
        helper.assertValueEqual(refused.reason(), "too_many_subareas", "the refusal names the unified limit");
        helper.assertTrue(stored(fixture, district).equals(before),
            "the refused split leaves every stored subarea unchanged");
        helper.assertTrue(Subareas.explicit(fixture.level, fixture.colony, district, "subarea-63").isEmpty(),
            "no piece of the refused split was written");
        helper.succeed();
    }

    // ------------------------------------------------------------------------------------------------ fixtures

    private static DistrictGrowthGameTests.Fixture openFixture(GameTestHelper helper, int width, int depth) {
        var fixture = new DistrictGrowthGameTests.Fixture(helper, width, depth);
        Cleanup.on(helper, fixture::close);
        Cleanup.on(helper, Subareas::forgetAll);
        return fixture;
    }

    private static District synthetic(DistrictGrowthGameTests.Fixture fixture, UUID id, Map<Cell, Integer> ground) {
        Set<SurfaceCell> cells = new HashSet<>();
        ground.forEach((cell, y) -> cells.add(new SurfaceCell(new BlockPos(cell.x(), y, cell.z()), Direction.UP)));
        return new District(id, FARM, fixture.level.dimension().location(), new CompoundTag(), 0L, cells,
            null, 0, null, Map.of(), Map.of(), false, false);
    }

    private static Cell column(DistrictGrowthGameTests.Fixture fixture, int x, int z) {
        return new Cell(fixture.origin.getX() + x, fixture.origin.getZ() + z);
    }

    /** The floor columns a rectangle brush lays between two corners on the flat test ground. */
    private static Set<Cell> rectBrush(DistrictGrowthGameTests.Fixture fixture, int x0, int z0, int x1, int z1) {
        SurfaceCell from = new SurfaceCell(fixture.origin.offset(x0, -1, z0), Direction.UP);
        SurfaceCell to = new SurfaceCell(fixture.origin.offset(x1, -1, z1), Direction.UP);
        Set<Cell> cells = new HashSet<>();
        from.rectBrush(fixture.level, to).stream().filter(SurfaceCell::floor).forEach(cell -> cells.add(cell.column()));
        return cells;
    }

    private static Set<Cell> rectBrushOf(DistrictGrowthGameTests.Fixture fixture, Cell column) {
        int x = column.x() - fixture.origin.getX();
        int z = column.z() - fixture.origin.getZ();
        return rectBrush(fixture, x, z, x, z);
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

}
