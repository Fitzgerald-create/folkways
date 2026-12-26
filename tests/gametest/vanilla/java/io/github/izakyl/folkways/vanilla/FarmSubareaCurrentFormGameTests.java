package io.github.izakyl.folkways.vanilla;

import io.github.izakyl.folkways.core.build.district.District;
import io.github.izakyl.folkways.core.build.district.DistrictFacilities;
import io.github.izakyl.folkways.core.build.district.DistrictPlan.Cell;
import io.github.izakyl.folkways.core.build.district.SubareaStates;
import io.github.izakyl.folkways.core.build.district.SubareaStyles;
import io.github.izakyl.folkways.core.build.district.Subareas;
import io.github.izakyl.folkways.core.build.district.SurfaceCell;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.facility.api.Operating;
import io.github.izakyl.folkways.core.facility.api.Operations;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.SubareaCell;
import io.github.izakyl.folkways.core.parcel.api.SubareaOwner;
import io.github.izakyl.folkways.core.testing.Cleanup;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * W89: a subarea's read-only current form — each subarea is read from its own cells with the farm profile's own
 * conditions, beside the whole district's own farm style; the card and the detail list each subarea's target and
 * current form per line, a shed without its roof shows the roof gap, unset and non-farm targets are still read by
 * content, subarea edits invalidate the listing cache, and reading never writes NBT, changes blocks or publishes a
 * per-subarea effect.
 */
@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder(FolkwaysVanillaMod.ID)
@PrefixGameTestTemplate(false)
public final class FarmSubareaCurrentFormGameTests {

    private static final ResourceLocation FARM = id("farm");
    private static final ResourceLocation SHED = id("farm.shed");
    private static final ResourceLocation GARDEN = id("farm.garden");
    private static final ResourceLocation STORAGE = id("farm.storage");
    private static final String CHIP = "folkways.district.subdistrict.chip";
    private static final String ENTRY = "folkways.district.subdistrict.entry";
    private static final String MISSING = "folkways.district.subdistrict.missing_structure";
    private static final String UNDETERMINED = "folkways.district.subdistrict.current.undetermined";
    private static final String UNSET = "folkways.district.subarea.menu.unset";
    private static final String STYLE_ACTIVE = "folkways.farm.card.style_active";
    private static final String FIELD_NAME = "folkways.farm.style.field";
    private static final String GARDEN_NAME = "folkways.farm.style.garden";
    private static final String GREENHOUSE_NAME = "folkways.farm.style.greenhouse";

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(FarmSubareaCurrentFormGameTests.class);
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 1600)
    public static void cardAndDetailTellEachSubareaTargetAndCurrentFormBesideTheWholeFarmStyle(
            GameTestHelper helper) {
        var fixture = openFixture(helper, 16, 14);
        CompoundTag knobs = new CompoundTag();
        knobs.putString("crop", "minecraft:wheat");
        District district = fixture.paint("farm", fixture.rect(1, 1, 14, 12), knobs);
        UUID districtId = district.id();
        Set<Cell> zoneColumns = ColonyFront.of(fixture.colony).zone(districtId).orElseThrow().cells().stream()
            .map(at -> new Cell(at.getX(), at.getZ())).collect(Collectors.toSet());
        helper.assertTrue(rect(fixture, 2, 2, 12, 10).containsAll(zoneColumns),
            "the painted farm zone lies inside its fence ring");
        helper.assertTrue(zoneColumns.size() >= 100, "the fenced farm zone keeps its interior ground");

        Set<Cell> used = new HashSet<>();
        Set<Cell> shedCells = findBlock(fixture, zoneColumns, used, 5, 5, "shed");
        used.addAll(shedCells);
        Set<Cell> unsetCells = findBlock(fixture, zoneColumns, used, 3, 3, "unset");
        used.addAll(unsetCells);
        Set<Cell> storageCells = findBlock(fixture, zoneColumns, used, 3, 4, "storage");
        used.addAll(storageCells);
        helper.assertTrue(Subareas.brush(fixture.level, fixture.colony, district, shedCells, false, null).applied(),
            "the shed subarea is brushed");
        helper.assertTrue(Subareas.brush(fixture.level, fixture.colony, district, unsetCells, false, null).applied(),
            "the unset subarea is brushed");
        helper.assertTrue(Subareas.brush(fixture.level, fixture.colony, district, storageCells, false, null)
            .applied(), "the storage subarea is brushed");

        Subareas.Listing listed = Subareas.of(fixture.level, fixture.colony, district);
        helper.assertTrue(listed.explicit(), "explicit subareas take over");
        helper.assertValueEqual(listed.count(), 4, "three explicit subareas and the rest form four parts");
        Parcel shed = partWith(listed, shedCells);
        Parcel unset = partWith(listed, unsetCells);
        Parcel storage = partWith(listed, storageCells);

        SubareaStates.Outcome shedState = SubareaStates.apply(fixture.level, fixture.colony, district, shed.id(),
            SHED);
        helper.assertTrue(shedState.applied(), "the rectangular shed takes its target state: " + shedState.reason());
        helper.assertTrue(shedState.filed(), "the shed target files its structure order");
        SubareaStates.Outcome storageState = SubareaStates.apply(fixture.level, fixture.colony, district,
            storage.id(), STORAGE);
        helper.assertTrue(storageState.applied(), "storage takes any rectangle: " + storageState.reason());
        helper.assertFalse(storageState.filed(), "storage files no structure order");

        shed = Subareas.explicit(fixture.level, fixture.colony, district, shed.id()).orElseThrow();
        storage = Subareas.explicit(fixture.level, fixture.colony, district, storage.id()).orElseThrow();
        helper.assertValueEqual(shed.kind(), Optional.of(SHED), "the shed target state is stored");
        helper.assertValueEqual(storage.kind(), Optional.of(STORAGE), "the storage target state is stored");

        // Plant the field: every shed and unset column, no storage column yet, and every remaining interior column —
        // above the field threshold with no canopy, so the whole district reads as a field while the roofless shed
        // reads as a garden.
        for (Cell cell : shedCells) {
            plant(fixture.level, ground(fixture, cell));
        }
        for (Cell cell : unsetCells) {
            plant(fixture.level, ground(fixture, cell));
        }
        Set<Cell> restInterior = new HashSet<>(zoneColumns);
        restInterior.removeAll(shedCells);
        restInterior.removeAll(unsetCells);
        restInterior.removeAll(storageCells);
        helper.assertValueEqual(restInterior.size(), zoneColumns.size() - 46,
            "the rest keeps the interior ground outside the subareas");
        for (Cell cell : restInterior) {
            plant(fixture.level, ground(fixture, cell));
        }

        SubareaStyles.Reading shedGarden = SubareaStyles.read(fixture.level, district, shed);
        helper.assertValueEqual(shedGarden.profile(), Optional.of(FARM), "the farm profile judges the subarea");
        helper.assertValueEqual(shedGarden.style(), Optional.of("garden"),
            "the roofless shed is read as a garden from its own cells");
        helper.assertValueEqual(shedGarden.label(), Optional.of(GARDEN_NAME), "the garden style names its root");
        helper.assertTrue(shedGarden.missingStructure(), "the shed target expects a roof that is not standing");

        SubareaStyles.Reading unsetGarden = SubareaStyles.read(fixture.level, district, unset);
        helper.assertValueEqual(unsetGarden.profile(), Optional.of(FARM), "an unset subarea is judged by content");
        helper.assertValueEqual(unsetGarden.style(), Optional.of("garden"), "nine open crops read as a garden");
        helper.assertValueEqual(unsetGarden.label(), Optional.of(GARDEN_NAME), "the unset garden names its root");
        helper.assertFalse(unsetGarden.missingStructure(), "an unset target expects no structure");

        SubareaStyles.Reading storageEmpty = SubareaStyles.read(fixture.level, district, storage);
        helper.assertValueEqual(storageEmpty.profile(), Optional.of(FARM),
            "a storage subarea is judged by content through the farm profile");
        helper.assertTrue(storageEmpty.style().isEmpty(), "empty storage ground is undetermined");
        helper.assertTrue(storageEmpty.label().isEmpty(), "an undetermined form names no root");
        helper.assertFalse(storageEmpty.missingStructure(), "storage expects no structure");

        List<Parcel> storedBefore = stored(fixture, district);
        long revisionBefore = fixture.colony.keptRevision(ColonyFront.KEEP);
        Operating operating = Operations.find(fixture.colony, districtId).orElseThrow();
        helper.assertTrue(operating instanceof DistrictFacilities.DistrictFacility,
            "the farm lists as a district facility");
        DistrictFacilities.DistrictFacility facility = (DistrictFacilities.DistrictFacility) operating;
        List<Line> raw = facility.lines(fixture.level, Map.of());
        List<Line> panel = facility.panelLines(fixture.level, Map.of());
        Told rawTold = told(raw);
        Told panelTold = told(panel);

        helper.assertTrue(rawTold.keys().contains(CHIP), "the raw card keeps the subarea count chip");
        helper.assertTrue(panelTold.keys().contains(CHIP), "the panel keeps the subarea count chip");
        helper.assertValueEqual(rawTold.entries().size(), 4, "the raw card lists every subarea on its own line");
        helper.assertValueEqual(panelTold.entries().size(), 4, "the detail lists every subarea on its own line");
        helper.assertTrue(rawTold.keys().contains(STYLE_ACTIVE) && rawTold.keys().contains(FIELD_NAME),
            "the whole district's own farm style stays beside the subarea lines: " + rawTold.keys());
        List<String> detailKeys = told(facility.detailLines(fixture.level, Map.of())).keys();
        helper.assertTrue(detailKeys.contains(STYLE_ACTIVE) && detailKeys.contains(FIELD_NAME),
            "the whole district's farm style is kept in the colony book detail: " + detailKeys);
        helper.assertFalse(panelTold.keys().contains(STYLE_ACTIVE) || panelTold.keys().contains(FIELD_NAME),
            "the panel drops the farm style and grading lines: " + panelTold.keys());

        for (Told current : List.of(rawTold, panelTold)) {
            Entry shedEntry = entryOf(current, 25);
            helper.assertValueEqual(shedEntry.targetKey(), "folkways.subarea.state.farm.shed",
                "the shed subarea names its target state");
            helper.assertValueEqual(shedEntry.currentKey(), GARDEN_NAME,
                "the shed subarea names its current garden form");
            helper.assertTrue(shedEntry.missing(), "the shed subarea names its missing roof");

            Entry unsetEntry = entryOf(current, 9);
            helper.assertValueEqual(unsetEntry.targetKey(), UNSET, "the unset subarea names no target");
            helper.assertValueEqual(unsetEntry.currentKey(), GARDEN_NAME,
                "the unset subarea still names its current garden form");
            helper.assertFalse(unsetEntry.missing(), "the unset subarea names no missing structure");

            Entry storageEntry = entryOf(current, 12);
            helper.assertValueEqual(storageEntry.targetKey(), "folkways.subarea.state.farm.storage",
                "the storage subarea names its target storage state");
            helper.assertValueEqual(storageEntry.currentKey(), UNDETERMINED,
                "empty storage target reads as undetermined");
            helper.assertFalse(storageEntry.missing(), "the storage subarea names no missing structure");

            Entry restEntry = entryOf(current, zoneColumns.size() - 46);
            helper.assertValueEqual(restEntry.targetKey(), UNSET, "the rest names no target");
            helper.assertValueEqual(restEntry.currentKey(), GARDEN_NAME, "the rest reads its garden content");
            helper.assertFalse(restEntry.missing(), "the rest names no missing structure");
        }
        helper.assertTrue(rawTold.keys().contains("folkways.farm.style.field"),
            "the whole district's current field style is shown with the subarea lines");

        // A roof over half the shed's crops turns its current form into a greenhouse with no missing structure,
        // while the whole district remains open and reads as a field.
        List<BlockPos> shedCrops = shedCells.stream().sorted().map(cell -> ground(fixture, cell)).toList();
        for (int index = 0; index < 13; index++) {
            fixture.level.setBlockAndUpdate(shedCrops.get(index).above(2), Blocks.GLASS.defaultBlockState());
        }
        SubareaStyles.Reading shedCovered = SubareaStyles.read(fixture.level, district, shed);
        helper.assertValueEqual(shedCovered.style(), Optional.of("greenhouse"),
            "half a canopy covers the shed's crops into a greenhouse");
        helper.assertValueEqual(shedCovered.label(), Optional.of(GREENHOUSE_NAME),
            "the greenhouse style names its root");
        helper.assertFalse(shedCovered.missingStructure(), "the covered shed stands with no roof gap");
        List<String> coveredKeys = told(facility.lines(fixture.level, Map.of())).keys();
        helper.assertTrue(coveredKeys.contains(STYLE_ACTIVE) && coveredKeys.contains(FIELD_NAME),
            "the whole district stays a field while the shed turns into a greenhouse: " + coveredKeys);
        for (BlockPos crop : shedCrops.subList(0, 13)) {
            fixture.level.setBlockAndUpdate(crop.above(2), Blocks.AIR.defaultBlockState());
        }
        SubareaStyles.Reading shedAgain = SubareaStyles.read(fixture.level, district, shed);
        helper.assertValueEqual(shedAgain.style(), Optional.of("garden"),
            "the shed falls back to a garden once the glass is gone");
        helper.assertTrue(shedAgain.missingStructure(), "the roof gap returns with the open shed");

        // Storage is judged by whatever grows on it: nine crops over its twelve columns read as a garden.
        for (Cell cell : storageCells.stream().sorted().limit(9).toList()) {
            plant(fixture.level, ground(fixture, cell));
        }
        SubareaStyles.Reading storageGrown = SubareaStyles.read(fixture.level, district, storage);
        helper.assertValueEqual(storageGrown.style(), Optional.of("garden"),
            "storage ground with nine crops reads as a garden by content");
        helper.assertValueEqual(storageGrown.label(), Optional.of(GARDEN_NAME),
            "storage's current garden names its root");
        helper.assertFalse(storageGrown.missingStructure(), "storage expects no structure");
        List<Entry> grownEntries = told(facility.panelLines(fixture.level, Map.of())).entries();
        Entry storageNow = grownEntries.stream().filter(entry -> entry.area().equals("12")).findFirst()
            .orElseThrow();
        helper.assertValueEqual(storageNow.targetKey(), "folkways.subarea.state.farm.storage",
            "storage keeps its target while its current form is judged by content");
        helper.assertValueEqual(storageNow.currentKey(), GARDEN_NAME,
            "storage's current form follows its crops");

        helper.assertTrue(stored(fixture, district).equals(storedBefore),
            "reading current forms writes no subarea data");
        helper.assertValueEqual(fixture.colony.keptRevision(ColonyFront.KEEP), revisionBefore,
            "reading current forms touches no kept colony record");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 1200)
    public static void subareaEditsInvalidateTheListingAndReadingsWithoutWriting(GameTestHelper helper) {
        var fixture = openFixture(helper, 14, 10);
        Map<Cell, Integer> ground = flat(fixture, 0, 0, 8, 8);
        District district = synthetic(fixture, UUID.randomUUID(), FARM, ground);
        Set<Cell> initial = rect(fixture, 0, 0, 2, 4);
        helper.assertTrue(Subareas.brush(fixture.level, fixture.colony, district, initial, false, null).applied(),
            "the first subarea is brushed");
        Subareas.Listing first = Subareas.of(fixture.level, fixture.colony, district);
        Parcel a = partWith(first, initial);
        String aId = a.id();
        for (Cell cell : initial) {
            plant(fixture.level, ground(fixture, cell));
        }
        SubareaStyles.Reading eight = SubareaStyles.read(fixture.level, district, a);
        helper.assertValueEqual(eight.profile(), Optional.of(FARM), "the farm profile reads the subarea");
        helper.assertTrue(eight.style().isEmpty(), "eight crops are below the farm sample and stay undetermined");
        helper.assertTrue(eight.label().isEmpty(), "an undetermined form names no root");
        helper.assertFalse(eight.missingStructure(), "an unset target expects no structure");

        // Growing the same subarea by one adjacent column through the brush invalidates the listing cache itself;
        // no manual forget is called before reading.
        Set<Cell> extra = Set.of(column(fixture, 2, 0));
        helper.assertTrue(Subareas.brush(fixture.level, fixture.colony, district, extra, false, aId).applied(),
            "a stroke continuing the subarea grows it");
        for (Cell cell : extra) {
            plant(fixture.level, ground(fixture, cell));
        }
        Parcel grown = Subareas.of(fixture.level, fixture.colony, district).subareas().stream()
            .filter(part -> part.id().equals(aId)).findFirst().orElseThrow();
        helper.assertValueEqual(Subareas.area(grown), 9, "the continued subarea now holds nine columns");
        SubareaStyles.Reading nine = SubareaStyles.read(fixture.level, district, grown);
        helper.assertValueEqual(nine.style(), Optional.of("garden"),
            "nine crops match the garden style through the invalidated listing");
        helper.assertValueEqual(nine.label(), Optional.of(GARDEN_NAME), "the garden style names its root");
        helper.assertFalse(nine.missingStructure(), "the unset target expects no structure");

        SubareaStates.Outcome applied = SubareaStates.apply(fixture.level, fixture.colony, district, aId, GARDEN);
        helper.assertTrue(applied.applied(), "the nine-column subarea takes the garden target: " + applied.reason());
        Parcel garden = Subareas.of(fixture.level, fixture.colony, district).subareas().stream()
            .filter(part -> part.id().equals(aId)).findFirst().orElseThrow();
        helper.assertValueEqual(garden.kind(), Optional.of(GARDEN), "the garden target state is stored");

        List<Parcel> storedBefore = stored(fixture, district);
        long revisionBefore = fixture.colony.keptRevision(ColonyFront.KEEP);
        SubareaStyles.Reading matched = SubareaStyles.read(fixture.level, district, garden);
        helper.assertValueEqual(matched.style(), Optional.of("garden"),
            "the garden target's current form is a garden");
        helper.assertValueEqual(matched.label(), Optional.of(GARDEN_NAME), "the matched form names its root");
        helper.assertFalse(matched.missingStructure(), "the garden target expects no structure");

        // Covering five of nine crops makes the same subarea a greenhouse; the target still expects a garden.
        List<BlockPos> crops = new ArrayList<>();
        for (Cell cell : initial) {
            crops.add(ground(fixture, cell));
        }
        for (BlockPos crop : extra.stream().map(cell -> ground(fixture, cell)).toList()) {
            crops.add(crop);
        }
        for (int index = 0; index < 5; index++) {
            fixture.level.setBlockAndUpdate(crops.get(index).above(2), Blocks.GLASS.defaultBlockState());
        }
        SubareaStyles.Reading covered = SubareaStyles.read(fixture.level, district, garden);
        helper.assertValueEqual(covered.style(), Optional.of("greenhouse"),
            "five covered crops of nine read as a greenhouse");
        helper.assertFalse(covered.missingStructure(),
            "a garden target builds no structure, so a different current form is no missing roof");
        for (BlockPos crop : crops.subList(0, 5)) {
            fixture.level.setBlockAndUpdate(crop.above(2), Blocks.AIR.defaultBlockState());
        }
        SubareaStyles.Reading open = SubareaStyles.read(fixture.level, district, garden);
        helper.assertValueEqual(open.style(), Optional.of("garden"),
            "clearing the glass reads the garden again without any cache refresh");
        helper.assertTrue(stored(fixture, district).equals(storedBefore),
            "reading the current form writes no subarea data");
        helper.assertValueEqual(fixture.colony.keptRevision(ColonyFront.KEEP), revisionBefore,
            "reading the current form touches no kept colony record");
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

    private static BlockPos ground(DistrictGrowthGameTests.Fixture fixture, Cell cell) {
        return new BlockPos(cell.x(), fixture.origin.getY() - 1, cell.z());
    }

    private static void plant(ServerLevel level, BlockPos ground) {
        level.setBlockAndUpdate(ground, Blocks.FARMLAND.defaultBlockState());
        level.setBlockAndUpdate(ground.above(), Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 7));
    }

    private static Set<Cell> findBlock(DistrictGrowthGameTests.Fixture fixture, Set<Cell> allowed, Set<Cell> used,
            int width, int depth, String what) {
        for (int z = 2; z + depth <= 12; z++) {
            for (int x = 2; x + width <= 14; x++) {
                Set<Cell> candidate = rect(fixture, x, z, width, depth);
                if (allowed.containsAll(candidate) && candidate.stream().noneMatch(used::contains)) {
                    return candidate;
                }
            }
        }
        throw new AssertionError("no free " + width + "x" + depth + " block for the " + what + " subarea");
    }

    private static List<Parcel> stored(DistrictGrowthGameTests.Fixture fixture, District district) {
        return ColonyFront.of(fixture.colony).subareas(fixture.level, SubareaOwner.district(district.id()));
    }

    private static Parcel partWith(Subareas.Listing listing, Set<Cell> expected) {
        return listing.subareas().stream().filter(parcel -> columns(parcel).equals(expected)).findFirst()
            .orElseThrow(() -> new AssertionError("no subarea covers the expected columns"));
    }

    private static Set<Cell> columns(Parcel parcel) {
        Set<Cell> columns = new HashSet<>();
        for (SubareaCell cell : parcel.subareaCells()) {
            columns.add(new Cell(cell.block().getX(), cell.block().getZ()));
        }
        return columns;
    }

    private record Entry(String number, String area, String targetKey, String targetText, String currentKey,
            String currentText, boolean missing) {
    }

    private record Told(List<String> keys, List<Entry> entries) {
    }

    private static Entry entryOf(Told told, int area) {
        String wanted = String.valueOf(area);
        return told.entries().stream().filter(entry -> entry.area().equals(wanted)).findFirst()
            .orElseThrow(() -> new AssertionError("no entry for area " + area + " in " + told.entries()));
    }

    private static Told told(List<Line> lines) {
        List<String> keys = new ArrayList<>();
        List<Entry> entries = new ArrayList<>();
        for (Line line : lines) {
            switch (line) {
                case Line.Text text -> walk(text.component(), keys, entries);
                case Line.Said said -> walk(said.notice().component(), keys, entries);
                case Line.Blocked blocked -> walk(blocked.component(), keys, entries);
                case Line.Chips chips -> {
                    for (Line.Chip chip : chips.chips()) {
                        walk(chip.title(), keys, entries);
                        walk(chip.detail(), keys, entries);
                    }
                }
                default -> {
                }
            }
        }
        return new Told(List.copyOf(keys), List.copyOf(entries));
    }

    private static void walk(Component component, List<String> keys, List<Entry> entries) {
        if (component.getContents() instanceof TranslatableContents translated) {
            keys.add(translated.getKey());
            if (translated.getKey().equals(ENTRY)) {
                Component target = (Component) translated.getArgs()[2];
                Component current = (Component) translated.getArgs()[3];
                entries.add(new Entry(String.valueOf(translated.getArgs()[0]),
                    String.valueOf(translated.getArgs()[1]), labelKey(target), target.getString(),
                    labelKey(current), current.getString(), hasKey(component, MISSING)));
            }
            for (Object arg : translated.getArgs()) {
                if (arg instanceof Component child) {
                    walk(child, keys, entries);
                }
            }
        }
        for (Component sibling : component.getSiblings()) {
            walk(sibling, keys, entries);
        }
    }

    private static boolean hasKey(Component component, String wanted) {
        if (component.getContents() instanceof TranslatableContents translated
                && translated.getKey().equals(wanted)) {
            return true;
        }
        for (Component sibling : component.getSiblings()) {
            if (hasKey(sibling, wanted)) {
                return true;
            }
        }
        return false;
    }

    private static String labelKey(Component component) {
        if (component.getContents() instanceof TranslatableContents translated) {
            return translated.getKey();
        }
        return component.getString();
    }
}
