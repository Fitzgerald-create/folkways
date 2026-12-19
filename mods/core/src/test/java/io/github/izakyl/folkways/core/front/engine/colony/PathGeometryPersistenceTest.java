package io.github.izakyl.folkways.core.front.engine.colony;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.base.persist.Writer;
import io.github.izakyl.folkways.core.build.draft.Hint;
import io.github.izakyl.folkways.core.colony.api.Claimed;
import io.github.izakyl.folkways.core.front.api.RouteGeometry;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.junit.Test;

public final class PathGeometryPersistenceTest {

    private static final BlockPos A = new BlockPos(0, 64, 0);
    private static final BlockPos B = new BlockPos(4, 64, 0);
    private static final BlockPos C = new BlockPos(4, 64, 4);
    private static final List<BlockPos> POINTS = List.of(A, B, C);

    private static CompoundTag pathTag(List<BlockPos> points, int[] radii) {
        int[] packed = new int[points.size() * 3];
        for (int at = 0; at < points.size(); at++) {
            packed[at * 3] = points.get(at).getX();
            packed[at * 3 + 1] = points.get(at).getY();
            packed[at * 3 + 2] = points.get(at).getZ();
        }
        Writer writer = Writer.of()
            .uuid("id", UUID.randomUUID())
            .id("delegation", ResourceLocation.fromNamespaceAndPath("folkways_core", "road"))
            .id("dim", Level.OVERWORLD.location())
            .intArray("points", packed)
            .blob("settings", new CompoundTag());
        if (radii != null) {
            writer.intArray("radii", radii);
        }
        return writer.tag();
    }

    @Test
    public void oldPathWithoutRadiiLoadsSharpAndSavesWithoutThem() {
        CompoundTag old = pathTag(POINTS, null);
        ColonyPath path = ColonyPath.load(Reader.of(old)).orElseThrow();
        assertEquals(POINTS, path.points());
        for (int at = 0; at < POINTS.size(); at++) {
            assertEquals(0.0D, path.geometry().radius(at), 0.0D);
        }
        List<Vec3> line = path.geometry().centreline();
        assertEquals(3, line.size());
        assertEquals(new Vec3(A.getX() + 0.5D, A.getY(), A.getZ() + 0.5D), line.getFirst());
        assertEquals(new Vec3(C.getX() + 0.5D, C.getY(), C.getZ() + 0.5D), line.getLast());
        assertFalse(path.save().contains("radii"));
        ColonyPath reloaded = ColonyPath.load(Reader.of(path.save())).orElseThrow();
        assertEquals(POINTS, reloaded.points());
        assertEquals(path.geometry().radii(), reloaded.geometry().radii());
    }

    @Test
    public void roundedPathRoundTripsThroughSaveAndLoad() {
        int[] units = RouteGeometry.toUnits(List.of(0.0D, 2.25D, 0.0D));
        ColonyPath path = ColonyPath.load(Reader.of(pathTag(POINTS, units))).orElseThrow();
        assertEquals(2.25D, path.geometry().radius(1), 0.0D);
        assertTrue(path.save().contains("radii"));
        ColonyPath reloaded = ColonyPath.load(Reader.of(path.save())).orElseThrow();
        assertEquals(2.25D, reloaded.geometry().radius(1), 0.0D);
        assertEquals(path.geometry().centreline().size(), reloaded.geometry().centreline().size());
    }

    @Test
    public void mismatchedRadiiOnAPathReadAsSharp() {
        int[] shortUnits = {1};
        ColonyPath path = ColonyPath.load(Reader.of(pathTag(POINTS, shortUnits))).orElseThrow();
        assertFalse(RouteGeometry.any(path.geometry().radii()));
        assertEquals(3, path.geometry().centreline().size());
    }

    @Test
    public void hintPathRadiiAreOptionalAndOldHintsStayEqual() {
        Hint.Path oldHint = new Hint.Path(POINTS);
        CompoundTag oldSaved = oldHint.save();
        assertFalse(oldSaved.contains("radii"));
        assertEquals(oldHint, Hint.load(oldSaved).orElseThrow());
        assertEquals(new Hint.Path(POINTS, List.of(0.0D, 0.0D, 0.0D)), Hint.load(oldSaved).orElseThrow());

        Hint.Path rounded = new Hint.Path(POINTS, List.of(0.0D, 2.5D, 0.0D));
        CompoundTag roundedSaved = rounded.save();
        assertTrue(roundedSaved.contains("radii"));
        assertEquals(rounded, Hint.load(roundedSaved).orElseThrow());
        Hint.Path loaded = (Hint.Path) Hint.load(roundedSaved).orElseThrow();
        assertEquals(2.5D, loaded.radius(1), 0.0D);

        CompoundTag broken = roundedSaved.copy();
        broken.putIntArray("radii", new int[] {1});
        assertFalse(RouteGeometry.any(((Hint.Path) Hint.load(broken).orElseThrow()).radii()));
    }

    @Test
    public void claimedLineKeepsRadiiWhenMoved() {
        WorldPos first = WorldPos.of(Level.OVERWORLD, A);
        WorldPos second = WorldPos.of(Level.OVERWORLD, B);
        WorldPos third = WorldPos.of(Level.OVERWORLD, C);
        Claimed.Line flat = new Claimed.Line(List.of(first, second, third));
        assertFalse(RouteGeometry.any(flat.radii()));
        Claimed.Line rounded = new Claimed.Line(List.of(first, second, third), List.of(0.0D, 1.25D, 0.0D));
        assertEquals(1.25D, rounded.radii().get(1), 0.0D);
        Claimed.Line shifted = (Claimed.Line) rounded.moved(Map.of(second, second.above()));
        assertEquals(second.above(), shifted.points().get(1));
        assertEquals(rounded.radii(), shifted.radii());
        assertTrue(new Claimed.Line(List.of(first, second), List.of(2.0D, 2.0D)).radii().stream()
            .allMatch(radius -> radius == 0.0D));
    }
}
