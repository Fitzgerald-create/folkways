package io.github.izakyl.folkways.core.parcel.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import org.junit.Test;

public final class ZonePartsTest {

    private static final UUID ZONE = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final ResourceLocation FARM = ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "farm");

    private static BlockPos cell(int x) {
        return new BlockPos(x, 64, 0);
    }

    private static ZoneParts emptyZone(Set<BlockPos> cells) {
        return ZoneParts.of(ZONE, FARM, cells, ParcelSettings.empty(), ParcelRoles.defaultRole(FARM), List.of());
    }

    private static Parcel parcel(String id, ResourceLocation role, Set<BlockPos> cells) {
        return new Parcel(id, role, cells, ParcelSettings.empty(), Optional.empty());
    }

    @Test
    public void oldSingleZoneReadsAsOneImplicitDefaultParcel() {
        BlockPos a = cell(0);
        BlockPos b = cell(1);
        ParcelSettings settings = ParcelSettings.empty()
            .withFlag("weeds", true)
            .withCount("limit", 5)
            .withChoice("crop", ResourceLocation.withDefaultNamespace("wheat"));
        ZoneParts parts = ZoneParts.of(ZONE, FARM, new LinkedHashSet<>(List.of(a, b)), settings,
            ParcelRoles.defaultRole(FARM), List.of());
        assertTrue(parts.explicitParcels().isEmpty());
        assertEquals(1, parts.parcels().size());
        Parcel implicit = parts.defaultParcel().orElseThrow();
        assertEquals(ZoneParts.DEFAULT_ID, implicit.id());
        assertEquals(ParcelRoles.CROP_PLOT, implicit.role());
        assertEquals(Set.of(a, b), implicit.cells());
        assertEquals(settings, implicit.settings());
        assertEquals(Optional.empty(), implicit.name());
        assertTrue(implicit.parentParcel().isEmpty());
        assertEquals(Optional.of(implicit), parts.parcelAt(a));
        assertEquals(Optional.of(implicit), parts.parcelAt(b));
        assertEquals(Set.of(a, b), parts.unassignedCells());
        assertEquals(List.of(implicit), parts.byRole(ParcelRoles.CROP_PLOT));
    }

    @Test
    public void aDrawnParcelTakesItsCellsFromTheDefaultParcel() {
        BlockPos a = cell(0);
        BlockPos b = cell(1);
        ZoneParts parts = emptyZone(Set.of(a, b));
        Parcel east = new Parcel("east", ParcelRoles.PEN, Set.of(a),
            ParcelSettings.empty().withFlag(ParcelRoles.NURSERY_PEN_FLAG, true), Optional.of("East"));
        ZoneParts drawn = parts.createParcel(east);
        assertEquals(1, drawn.explicitParcels().size());
        assertEquals(2, drawn.parcels().size());
        Parcel stored = drawn.parcel("east").orElseThrow();
        assertEquals(Optional.of("East"), stored.name());
        assertTrue(ParcelRoles.isNurseryPen(stored));
        assertEquals(Optional.of(stored), drawn.parcelAt(a));
        assertEquals(ZoneParts.DEFAULT_ID, drawn.parcelAt(b).orElseThrow().id());
        assertEquals(Set.of(b), drawn.unassignedCells());
        assertEquals(List.of(stored), drawn.byRole(ParcelRoles.PEN));
        assertEquals(1, drawn.byRole(ParcelRoles.CROP_PLOT).size());

        Parcel west = parcel("west", ParcelRoles.GRAZING, Set.of(b));
        ZoneParts full = drawn.createParcel(west);
        assertTrue(full.defaultParcel().isEmpty());
        assertEquals(2, full.parcels().size());
        assertTrue(full.unassignedCells().isEmpty());
        assertEquals("west", full.parcelAt(b).orElseThrow().id());
    }

    @Test
    public void overlappingAndOutOfBoundsParcelsAreRefused() {
        BlockPos a = cell(0);
        BlockPos b = cell(1);
        BlockPos outside = cell(9);
        ZoneParts parts = emptyZone(Set.of(a, b))
            .createParcel(parcel("east", ParcelRoles.CROP_PLOT, Set.of(a)));
        assertEquals(ParcelRefused.Reason.OVERLAP, assertThrows(ParcelRefused.class,
            () -> parts.createParcel(parcel("west", ParcelRoles.FALLOW, Set.of(a)))).reason());
        assertEquals(ParcelRefused.Reason.OUT_OF_BOUNDS, assertThrows(ParcelRefused.class,
            () -> parts.createParcel(parcel("far", ParcelRoles.FALLOW, Set.of(outside)))).reason());
        assertEquals(ParcelRefused.Reason.DUPLICATE_ID, assertThrows(ParcelRefused.class,
            () -> parts.createParcel(parcel("east", ParcelRoles.FALLOW, Set.of(b)))).reason());
        assertEquals(ParcelRefused.Reason.RESERVED_ID, assertThrows(ParcelRefused.class,
            () -> parts.createParcel(parcel(ZoneParts.DEFAULT_ID, ParcelRoles.FALLOW, Set.of(b)))).reason());
        assertEquals(ParcelRefused.Reason.NOT_FOUND, assertThrows(ParcelRefused.class,
            () -> parts.replaceParcel(parcel("missing", ParcelRoles.FALLOW, Set.of(b)))).reason());
        assertEquals(ParcelRefused.Reason.NOT_FOUND, assertThrows(ParcelRefused.class,
            () -> parts.removeParcel("missing")).reason());
        assertEquals(ParcelRefused.Reason.NOT_FOUND, assertThrows(ParcelRefused.class,
            () -> parts.removeParcel(ZoneParts.DEFAULT_ID)).reason());
        assertEquals(ParcelRefused.Reason.RESERVED_ID, assertThrows(ParcelRefused.class,
            () -> parts.replaceParcel(parcel(ZoneParts.DEFAULT_ID, ParcelRoles.FALLOW, Set.of(b)))).reason());
    }

    @Test
    public void replacingAndRemovingParcelsKeepsCellsAccountedFor() {
        BlockPos a = cell(0);
        BlockPos b = cell(1);
        ZoneParts parts = emptyZone(Set.of(a, b))
            .createParcel(parcel("east", ParcelRoles.CROP_PLOT, Set.of(a)));
        Parcel moved = new Parcel("east", ParcelRoles.GRAZING, Set.of(b), ParcelSettings.empty(),
            Optional.of("Moved"));
        ZoneParts replaced = parts.replaceParcel(moved);
        assertEquals(Set.of(b), replaced.parcel("east").orElseThrow().cells());
        assertEquals(ParcelRoles.GRAZING, replaced.parcel("east").orElseThrow().role());
        assertEquals(Optional.of("Moved"), replaced.parcel("east").orElseThrow().name());
        assertEquals(ZoneParts.DEFAULT_ID, replaced.parcelAt(a).orElseThrow().id());
        assertEquals("east", replaced.parcelAt(b).orElseThrow().id());
        assertEquals(Set.of(a), replaced.unassignedCells());
        assertEquals(ParcelRefused.Reason.OVERLAP, assertThrows(ParcelRefused.class,
            () -> replaced.createParcel(parcel("other", ParcelRoles.FALLOW, Set.of(b)))).reason());

        ZoneParts removed = replaced.removeParcel("east");
        assertTrue(removed.explicitParcels().isEmpty());
        assertEquals(1, removed.parcels().size());
        assertEquals(Set.of(a, b), removed.defaultParcel().orElseThrow().cells());
        assertEquals(ZoneParts.DEFAULT_ID, removed.parcelAt(a).orElseThrow().id());
        assertEquals(ZoneParts.DEFAULT_ID, removed.parcelAt(b).orElseThrow().id());
    }

    @Test
    public void clippingAZoneClipsOrDropsItsParcels() {
        BlockPos a = cell(0);
        BlockPos b = cell(1);
        BlockPos c = cell(2);
        BlockPos d = cell(3);
        ZoneParts parts = emptyZone(Set.of(a, b, c))
            .createParcel(parcel("east", ParcelRoles.CROP_PLOT, Set.of(a, b)))
            .createParcel(parcel("west", ParcelRoles.FALLOW, Set.of(c)));
        ZoneParts shrunk = parts.clipTo(Set.of(b, c));
        assertEquals(Set.of(b), shrunk.parcel("east").orElseThrow().cells());
        assertEquals(Set.of(c), shrunk.parcel("west").orElseThrow().cells());
        assertTrue(shrunk.defaultParcel().isEmpty());
        assertTrue(shrunk.parcelAt(a).isEmpty());

        ZoneParts cut = parts.clipTo(Set.of(b));
        assertEquals(Set.of(b), cut.parcel("east").orElseThrow().cells());
        assertTrue(cut.parcel("west").isEmpty());
        assertTrue(cut.defaultParcel().isEmpty());

        ZoneParts grown = parts.clipTo(Set.of(b, d));
        assertEquals(Set.of(b), grown.parcel("east").orElseThrow().cells());
        assertTrue(grown.parcel("west").isEmpty());
        assertEquals(Set.of(d), grown.unassignedCells());
        assertEquals(ZoneParts.DEFAULT_ID, grown.parcelAt(d).orElseThrow().id());
        assertEquals(Set.of(b, d), grown.zoneCells());

        ZoneParts empty = parts.clipTo(Set.of());
        assertTrue(empty.parcels().isEmpty());
        assertTrue(empty.defaultParcel().isEmpty());
        assertTrue(empty.zoneCells().isEmpty());
        assertTrue(empty.parcelAt(a).isEmpty());
    }

    @Test
    public void zonesHoldAtMostSixtyFourParcels() {
        Set<BlockPos> cells = new LinkedHashSet<>();
        for (int at = 0; at < 65; at++) {
            cells.add(cell(at));
        }
        List<Parcel> explicit = new ArrayList<>();
        for (int at = 0; at < 64; at++) {
            explicit.add(parcel("p" + at, ParcelRoles.FALLOW, Set.of(cell(at))));
        }
        assertEquals(ParcelRefused.Reason.TOO_MANY, assertThrows(ParcelRefused.class,
            () -> ZoneParts.of(ZONE, FARM, cells, ParcelSettings.empty(), ParcelRoles.CROP_PLOT, explicit)).reason());

        List<Parcel> sixtyThree = new ArrayList<>(explicit.subList(0, 63));
        ZoneParts allowed = ZoneParts.of(ZONE, FARM, cells, ParcelSettings.empty(), ParcelRoles.CROP_PLOT, sixtyThree);
        assertEquals(64, allowed.parcels().size());
        assertEquals(2, allowed.unassignedCells().size());
        assertEquals(ParcelRefused.Reason.TOO_MANY, assertThrows(ParcelRefused.class,
            () -> allowed.createParcel(parcel("p63", ParcelRoles.FALLOW, Set.of(cell(63))))).reason());

        Set<BlockPos> exact = new LinkedHashSet<>(cells);
        exact.remove(cell(64));
        List<Parcel> covering = new ArrayList<>();
        for (int at = 0; at < 64; at++) {
            covering.add(parcel("q" + at, ParcelRoles.FALLOW, Set.of(cell(at))));
        }
        ZoneParts full = ZoneParts.of(ZONE, FARM, exact, ParcelSettings.empty(), ParcelRoles.CROP_PLOT, covering);
        assertEquals(64, full.parcels().size());
        assertTrue(full.defaultParcel().isEmpty());
    }

    @Test
    public void zoneParcelsKeepHeightsFacesAndTheirHeldZoneOwner() {
        BlockPos floor = new BlockPos(0, 64, 0);
        BlockPos high = new BlockPos(0, 67, 0);
        BlockPos other = new BlockPos(1, 64, 0);
        Set<SubareaCell> cells = new LinkedHashSet<>(List.of(SubareaCell.of(floor, Direction.NORTH),
            SubareaCell.of(high)));
        Parcel shelf = new Parcel("shelf", ParcelRoles.CROP_PLOT, cells, ParcelSettings.empty(),
            Optional.empty(), Optional.empty(), Optional.of(SubareaKinds.STORAGE), Optional.empty());
        ZoneParts parts = ZoneParts.of(ZONE, FARM, Set.of(floor, high, other), ParcelSettings.empty(),
            ParcelRoles.defaultRole(FARM), List.of(shelf));
        Parcel stored = parts.parcel("shelf").orElseThrow();
        assertEquals(Set.of(floor, high), stored.cells());
        assertEquals(cells, stored.subareaCells());
        assertEquals(Optional.of(SubareaOwner.heldZone(ZONE)), stored.owner());
        assertEquals(Optional.of(SubareaKinds.STORAGE), stored.kind());
        assertEquals(Optional.of(stored), parts.parcelAt(high));
        assertEquals(ZoneParts.DEFAULT_ID, parts.parcelAt(other).orElseThrow().id());
        assertEquals(Set.of(other), parts.unassignedCells());
    }

    @Test
    public void roleQueryFindsBothDrawnAndDefaultParcels() {
        BlockPos a = cell(0);
        BlockPos b = cell(1);
        BlockPos c = cell(2);
        ZoneParts parts = ZoneParts.of(ZONE, FARM, Set.of(a, b, c), ParcelSettings.empty(),
            ParcelRoles.CROP_PLOT, List.of(
                parcel("pen", ParcelRoles.PEN, Set.of(a)),
                parcel("grazing", ParcelRoles.GRAZING, Set.of(b))));
        assertEquals(List.of("pen"), parts.byRole(ParcelRoles.PEN).stream().map(Parcel::id).toList());
        assertEquals(List.of("grazing"), parts.byRole(ParcelRoles.GRAZING).stream().map(Parcel::id).toList());
        assertEquals(List.of(ZoneParts.DEFAULT_ID), parts.byRole(ParcelRoles.CROP_PLOT).stream().map(Parcel::id).toList());
        assertTrue(parts.byRole(ParcelRoles.WATER).isEmpty());
        assertFalse(parts.parcelAt(c).isEmpty());
    }
}
