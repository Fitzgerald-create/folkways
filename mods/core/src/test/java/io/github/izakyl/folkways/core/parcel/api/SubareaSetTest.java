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
import org.junit.Before;
import org.junit.Test;

public final class SubareaSetTest {

    private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-0000000000b7");

    @Before
    public void registerKinds() {
        // ParcelRoles already registers the built-in roles in its static initializer.
    }

    private static Parcel parcel(String id, SubareaOwner owner, Set<SubareaCell> cells, Optional<net.minecraft.resources.ResourceLocation> kind) {
        return new Parcel(id, ParcelRoles.CROP_PLOT, cells, ParcelSettings.empty(), Optional.empty(),
            Optional.empty(), kind, Optional.of(owner));
    }

    @Test
    public void explicitAndImplicitGroupsShareOneModelAndOwner() {
        SubareaOwner owner = SubareaOwner.district(ID);
        BlockPos floor = new BlockPos(0, 64, 0);
        BlockPos other = new BlockPos(1, 64, 0);
        Set<SubareaCell> kept = new LinkedHashSet<>(List.of(
            SubareaCell.of(floor, Direction.UP), SubareaCell.of(floor, Direction.NORTH)));
        Set<SubareaCell> bounds = new LinkedHashSet<>(kept);
        bounds.add(SubareaCell.of(other));
        SubareaSet set = SubareaSet.of(owner, ParcelRoles.CROP_PLOT, ParcelSettings.empty(), bounds,
            List.of(parcel("shed-1", owner, kept, Optional.of(SubareaKinds.SHED))));
        assertEquals(2, set.parcels().size());
        Parcel stored = set.parcel("shed-1").orElseThrow();
        assertEquals(Optional.of(owner), stored.owner());
        assertEquals(Optional.of(SubareaKinds.SHED), stored.kind());
        assertEquals(kept, stored.subareaCells());
        Parcel rest = set.defaultParcel().orElseThrow();
        assertEquals(SubareaSet.DEFAULT_ID, rest.id());
        assertEquals(Set.of(other), rest.cells());
        assertEquals(Optional.of(owner), rest.owner());
        assertEquals("shed-1", set.parcelAt(floor).orElseThrow().id());
        assertEquals(Optional.of(rest), set.parcelAt(other));
        assertFalse(set.unassignedCells().contains(floor));
    }

    @Test
    public void oneBlockCannotBelongToTwoSubareasEvenAcrossFaces() {
        SubareaOwner owner = SubareaOwner.heldZone(ID);
        BlockPos shared = new BlockPos(0, 70, 0);
        BlockPos other = new BlockPos(1, 70, 0);
        Set<SubareaCell> bounds = Set.of(SubareaCell.of(shared, Direction.UP),
            SubareaCell.of(shared, Direction.NORTH), SubareaCell.of(other));
        List<Parcel> explicit = List.of(
            parcel("top", owner, Set.of(SubareaCell.of(shared, Direction.UP)), Optional.of(SubareaKinds.FIELD)),
            parcel("side", owner, Set.of(SubareaCell.of(shared, Direction.NORTH)), Optional.of(SubareaKinds.GARDEN)));
        assertEquals(ParcelRefused.Reason.OVERLAP, assertThrows(ParcelRefused.class,
            () -> SubareaSet.of(owner, ParcelRoles.CROP_PLOT, ParcelSettings.empty(), bounds, explicit)).reason());
    }

    @Test
    public void limitCountsExplicitAndImplicitGroupsTogether() {
        SubareaOwner owner = SubareaOwner.district(ID);
        Set<SubareaCell> bounds = new LinkedHashSet<>();
        for (int x = 0; x < 65; x++) {
            bounds.add(SubareaCell.of(new BlockPos(x, 64, 0)));
        }
        List<Parcel> all = new ArrayList<>();
        for (int x = 0; x < 64; x++) {
            all.add(parcel("p" + x, owner, Set.of(SubareaCell.of(new BlockPos(x, 64, 0))),
                Optional.of(SubareaKinds.STORAGE)));
        }
        assertEquals(ParcelRefused.Reason.TOO_MANY, assertThrows(ParcelRefused.class,
            () -> SubareaSet.of(owner, ParcelRoles.CROP_PLOT, ParcelSettings.empty(), bounds, all)).reason());

        List<Parcel> sixtyThree = all.subList(0, 63);
        SubareaSet allowed = SubareaSet.of(owner, ParcelRoles.CROP_PLOT, ParcelSettings.empty(), bounds, sixtyThree);
        assertEquals(64, allowed.parcels().size());
        assertEquals(ParcelRefused.Reason.TOO_MANY, assertThrows(ParcelRefused.class,
            () -> allowed.createParcel(all.get(63))).reason());
        assertEquals(64, allowed.parcels().size());

        Set<SubareaCell> exact = new LinkedHashSet<>(bounds);
        exact.remove(SubareaCell.of(new BlockPos(64, 64, 0)));
        SubareaSet full = SubareaSet.of(owner, ParcelRoles.CROP_PLOT, ParcelSettings.empty(), exact, all);
        assertEquals(64, full.parcels().size());
        assertTrue(full.defaultParcel().isEmpty());
    }

    @Test
    public void clippingKeepsFacesHeightsAndOwner() {
        SubareaOwner owner = SubareaOwner.heldZone(ID);
        BlockPos a = new BlockPos(0, 64, 0);
        BlockPos b = new BlockPos(1, 67, 0);
        BlockPos c = new BlockPos(2, 64, 0);
        Set<SubareaCell> aCell = Set.of(SubareaCell.of(a, Direction.NORTH));
        Set<SubareaCell> bCell = Set.of(SubareaCell.of(b, Direction.UP));
        Set<SubareaCell> covered = new LinkedHashSet<>(aCell);
        covered.addAll(bCell);
        Set<SubareaCell> bounds = new LinkedHashSet<>(covered);
        bounds.add(SubareaCell.of(c));
        SubareaSet set = SubareaSet.of(owner, ParcelRoles.CROP_PLOT, ParcelSettings.empty(), bounds,
            List.of(parcel("kept", owner, covered, Optional.of(SubareaKinds.SHED))));
        SubareaSet clipped = set.clipTo(Set.of(b, c));
        Parcel kept = clipped.parcel("kept").orElseThrow();
        assertEquals(bCell, kept.subareaCells());
        assertEquals(Optional.of(owner), kept.owner());
        assertEquals(Optional.of(SubareaKinds.SHED), kept.kind());
        assertEquals(Optional.of(SubareaSet.DEFAULT_ID), clipped.parcelAt(c).map(Parcel::id));
        assertTrue(clipped.parcelAt(a).isEmpty());
    }
}
