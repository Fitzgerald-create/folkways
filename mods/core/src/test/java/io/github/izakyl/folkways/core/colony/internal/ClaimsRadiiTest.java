package io.github.izakyl.folkways.core.colony.internal;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.colony.api.Claim;
import io.github.izakyl.folkways.core.colony.api.Claimed;
import io.github.izakyl.folkways.core.front.api.RouteGeometry;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.junit.Test;

public final class ClaimsRadiiTest {

    private static final ResourceLocation OWNER = ResourceLocation.fromNamespaceAndPath("folkways_core", "road");
    private static final List<WorldPos> CELLS = List.of(
        WorldPos.of(Level.OVERWORLD, new BlockPos(0, 64, 0)),
        WorldPos.of(Level.OVERWORLD, new BlockPos(4, 64, 0)),
        WorldPos.of(Level.OVERWORLD, new BlockPos(4, 64, 4)));

    private static CompoundTag withoutRadii(CompoundTag saved) {
        CompoundTag stripped = saved.copy();
        ListTag held = stripped.getList("held", Tag.TAG_COMPOUND);
        ListTag next = new ListTag();
        for (int at = 0; at < held.size(); at++) {
            CompoundTag entry = held.getCompound(at).copy();
            entry.remove("radii");
            next.add(entry);
        }
        stripped.put("held", next);
        return stripped;
    }

    @Test
    public void oldLineClaimsWithoutRadiiLoadSharp() {
        Claims claims = new Claims(UUID.randomUUID());
        Claim claim = claims.hold(null, OWNER, new Claimed.Line(CELLS)).orElseThrow();
        CompoundTag saved = claims.save();
        assertFalse(saved.toString().contains("radii"));
        Claims loaded = new Claims(UUID.randomUUID());
        loaded.load(Reader.of(saved));
        Claimed.Line line = (Claimed.Line) loaded.get(claim.id()).orElseThrow().what();
        assertEquals(CELLS, line.points());
        assertFalse(RouteGeometry.any(line.radii()));
    }

    @Test
    public void lineRadiiRoundTripAndStrippedFieldFallsBackToSharp() {
        Claims claims = new Claims(UUID.randomUUID());
        Claim claim = claims.hold(null, OWNER, new Claimed.Line(CELLS, List.of(0.0D, 1.75D, 0.0D))).orElseThrow();
        CompoundTag saved = claims.save();
        assertTrue(saved.toString().contains("radii"));
        Claims loaded = new Claims(UUID.randomUUID());
        loaded.load(Reader.of(saved));
        Claimed.Line line = (Claimed.Line) loaded.get(claim.id()).orElseThrow().what();
        assertEquals(1.75D, line.radii().get(1), 0.0D);

        Claims old = new Claims(UUID.randomUUID());
        old.load(Reader.of(withoutRadii(saved)));
        Claimed.Line fallback = (Claimed.Line) old.get(claim.id()).orElseThrow().what();
        assertEquals(CELLS, fallback.points());
        assertFalse(RouteGeometry.any(fallback.radii()));
    }

    @Test
    public void putLineReshapesTheSameClaimAndRefusesOtherOwners() {
        Claims claims = new Claims(UUID.randomUUID());
        Claim claim = claims.hold(null, OWNER, new Claimed.Line(CELLS)).orElseThrow();
        List<WorldPos> edited = List.of(CELLS.get(0), CELLS.get(2));
        Claim next = claims.putLine(claim.id(), OWNER,
            new Claimed.Line(edited, List.of(0.0D, 0.0D)));
        assertEquals(claim.id(), next.id());
        Claimed.Line line = (Claimed.Line) claims.get(claim.id()).orElseThrow().what();
        assertEquals(edited, line.points());
        assertThrows(IllegalArgumentException.class, () -> claims.putLine(claim.id(),
            ResourceLocation.fromNamespaceAndPath("folkways_core", "other"),
            new Claimed.Line(EDITED_THREE, List.of())));
    }

    private static final List<WorldPos> EDITED_THREE = CELLS;
}
