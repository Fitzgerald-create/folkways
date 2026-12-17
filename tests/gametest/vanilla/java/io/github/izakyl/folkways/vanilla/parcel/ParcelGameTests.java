package io.github.izakyl.folkways.vanilla.parcel;

import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.front.api.Fronts;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.engine.colony.ColonySettings;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyZone;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRefused;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.parcel.api.ParcelSettings;
import io.github.izakyl.folkways.core.parcel.api.ZoneParts;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.github.izakyl.folkways.vanilla.farming.FarmingContent;
import io.github.izakyl.folkways.vanilla.pasture.PastureContent;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class ParcelGameTests {

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(ParcelGameTests.class);
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void legacySingleZoneSaveReadsAsImplicitDefaultParcel(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Colony colony = Colonies.mint(level.getServer());
        try {
            ColonyFront front = ColonyFront.of(colony);
            BlockPos at = helper.absolutePos(new BlockPos(5, 2, 5));
            Set<BlockPos> cells = Set.of(at, at.east(), at.south());
            ResourceLocation wheat = ResourceLocation.withDefaultNamespace("wheat");
            ColonySettings settings = ColonySettings.empty()
                .with(FarmingContent.CROP, new ColonySettings.Value.Choice(wheat))
                .with(FarmingContent.BONE_MEAL_PER_DAY.key(), new ColonySettings.Value.Count(12));
            ColonyZone zone = front.addZone(level, FarmingContent.PLOT, cells, settings)
                .orElseThrow(() -> new AssertionError("the farm zone is drawn"));
            ZoneParts parts = zone.parts();
            helper.assertTrue(parts.explicitParcels().isEmpty(), "an old single zone draws no explicit parcels");
            Parcel implicit = parts.defaultParcel()
                .orElseThrow(() -> new AssertionError("the old zone maps to a default parcel"));
            helper.assertValueEqual(implicit.id(), ZoneParts.DEFAULT_ID, "the implicit parcel has a stable id");
            helper.assertValueEqual(implicit.role(), ParcelRoles.CROP_PLOT, "farm maps to crop_plot");
            helper.assertTrue(implicit.cells().equals(zone.cells()), "the default parcel covers the whole zone");
            helper.assertValueEqual(implicit.settings().count(FarmingContent.BONE_MEAL_PER_DAY.key()), 12,
                "the default parcel keeps the zone's count");
            helper.assertValueEqual(implicit.settings().choice(FarmingContent.CROP), wheat,
                "the default parcel keeps the zone's choice");
            helper.assertValueEqual(zone.settings().count(FarmingContent.BONE_MEAL_PER_DAY.key()), 12,
                "the zone's own settings still read the same");

            CompoundTag legacy = colony.kept(ColonyFront.KEEP).copy();
            legacy.remove("parcels");
            ColonyFront.forget(colony.id());
            colony.keep(ColonyFront.KEEP, legacy);
            ColonyFront reloaded = ColonyFront.of(colony);
            ColonyZone reread = reloaded.zone(zone.id())
                .orElseThrow(() -> new AssertionError("the old zone still resolves"));
            Parcel after = reread.parts().defaultParcel()
                .orElseThrow(() -> new AssertionError("an old keep without parcels still maps to a default parcel"));
            helper.assertTrue(after.cells().equals(reread.cells()), "the reread default parcel covers the zone");
            helper.assertValueEqual(after.role(), ParcelRoles.CROP_PLOT, "the reread default parcel keeps its role");
            helper.assertValueEqual(after.settings().count(FarmingContent.BONE_MEAL_PER_DAY.key()), 12,
                "the reread default parcel keeps its settings");
            helper.assertTrue(Fronts.of(colony).zonesIn(level).stream()
                    .anyMatch(found -> found.id().equals(zone.id())),
                "existing work still finds the zone");
        } finally {
            ColonyFront.forget(colony.id());
            colony.raze();
        }
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void drawnParcelsValidateClipRemoveAndPersist(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Colony colony = Colonies.mint(level.getServer());
        try {
            ColonyFront front = ColonyFront.of(colony);
            BlockPos at = helper.absolutePos(new BlockPos(5, 2, 5));
            Set<BlockPos> cells = Set.of(at, at.east(), at.south(), at.east().south());
            ResourceLocation wheat = ResourceLocation.withDefaultNamespace("wheat");
            ColonySettings settings = ColonySettings.empty()
                .with(FarmingContent.CROP, new ColonySettings.Value.Choice(wheat));
            ColonyZone zone = front.addZone(level, FarmingContent.PLOT, cells, settings)
                .orElseThrow(() -> new AssertionError("the farm zone is drawn"));
            Parcel east = new Parcel("east", ParcelRoles.CROP_PLOT, Set.of(at, at.east()),
                ParcelSettings.empty()
                    .withChoice(FarmingContent.CROP, wheat)
                    .withCount(FarmingContent.BONE_MEAL_PER_DAY.key(), 6),
                Optional.of("East"));
            ZoneParts drawn = front.addParcel(level, zone.id(), east)
                .orElseThrow(() -> new AssertionError("the east parcel is drawn"));
            helper.assertValueEqual(drawn.explicitParcels().size(), 1, "one explicit parcel is kept");
            helper.assertValueEqual(drawn.parcelAt(at).orElseThrow().id(), "east", "parcelAt resolves the east cell");
            helper.assertTrue(drawn.unassignedCells().equals(Set.of(at.south(), at.east().south())),
                "the default parcel holds the cells no explicit parcel took");

            ParcelRefused overlap = null;
            try {
                front.addParcel(level, zone.id(), new Parcel("west", ParcelRoles.CROP_PLOT, Set.of(at),
                    ParcelSettings.empty(), Optional.empty()));
            } catch (ParcelRefused refused) {
                overlap = refused;
            }
            helper.assertTrue(overlap != null && overlap.reason() == ParcelRefused.Reason.OVERLAP,
                "a parcel overlapping another is refused");

            ParcelRefused outOfBounds = null;
            try {
                front.addParcel(level, zone.id(), new Parcel("far", ParcelRoles.CROP_PLOT,
                    Set.of(helper.absolutePos(new BlockPos(20, 2, 20))), ParcelSettings.empty(), Optional.empty()));
            } catch (ParcelRefused refused) {
                outOfBounds = refused;
            }
            helper.assertTrue(outOfBounds != null && outOfBounds.reason() == ParcelRefused.Reason.OUT_OF_BOUNDS,
                "a parcel outside its zone is refused");

            ColonyFront.forget(colony.id());
            ColonyFront reloaded = ColonyFront.of(colony);
            ZoneParts persisted = reloaded.parts(level, zone.id())
                .orElseThrow(() -> new AssertionError("saved parcels reload"));
            helper.assertValueEqual(persisted.parcel("east").orElseThrow().name(), Optional.of("East"),
                "persisted parcel keeps its name");
            helper.assertValueEqual(persisted.parcel("east").orElseThrow().settings()
                .count(FarmingContent.BONE_MEAL_PER_DAY.key()), 6, "persisted parcel keeps its settings");
            helper.assertValueEqual(persisted.parcelAt(at.east()).orElseThrow().id(), "east",
                "persisted parcel keeps its cells");

            Set<BlockPos> shrunk = Set.of(at.east(), at.south(), at.east().south());
            reloaded.putZone(level, zone.id(), FarmingContent.PLOT, shrunk, settings);
            ZoneParts clipped = reloaded.parts(level, zone.id())
                .orElseThrow(() -> new AssertionError("the shrunk zone still has parts"));
            helper.assertTrue(clipped.parcel("east").orElseThrow().cells().equals(Set.of(at.east())),
                "shrinking the zone clips cells off the parcel");
            helper.assertValueEqual(clipped.zoneCells().size(), 3, "the shrunk zone has three cells");
            helper.assertTrue(clipped.parcelAt(at).isEmpty(), "a cell no longer in the zone has no parcel");
            helper.assertTrue(clipped.unassignedCells().containsAll(Set.of(at.south(), at.east().south())),
                "clipped cells return to the default parcel");

            Parcel grazing = new Parcel("grazing", ParcelRoles.GRAZING, Set.of(at.south()),
                ParcelSettings.empty(), Optional.empty());
            ZoneParts withGrazing = reloaded.addParcel(level, zone.id(), grazing)
                .orElseThrow(() -> new AssertionError("the grazing parcel is drawn"));
            helper.assertValueEqual(withGrazing.parcelAt(at.south()).orElseThrow().id(), "grazing",
                "parcelAt resolves the grazing cell");
            ZoneParts without = reloaded.removeParcel(level, zone.id(), "grazing")
                .orElseThrow(() -> new AssertionError("the grazing parcel is removed"));
            helper.assertValueEqual(without.parcelAt(at.south()).orElseThrow().id(), ZoneParts.DEFAULT_ID,
                "removing a parcel returns its cells to the default parcel");

            ColonyFront.forget(colony.id());
            ColonyFront again = ColonyFront.of(colony);
            ZoneParts againParts = again.parts(level, zone.id())
                .orElseThrow(() -> new AssertionError("clipped parts reload"));
            helper.assertTrue(againParts.parcel("east").orElseThrow().cells().equals(Set.of(at.east())),
                "the clipped parcel persists");
            helper.assertTrue(againParts.parcel("grazing").isEmpty(), "the removed parcel stays gone");

            helper.assertTrue(again.erase(zone.id()), "the zone is erased");
            helper.assertTrue(again.parts(level, zone.id()).isEmpty(), "an erased zone has no parts");
            ColonyFront.forget(colony.id());
            ColonyFront afterErase = ColonyFront.of(colony);
            helper.assertTrue(afterErase.parts(level, zone.id()).isEmpty(), "erasing persists");
            CompoundTag kept = colony.kept(ColonyFront.KEEP);
            helper.assertValueEqual(kept.getList("parcels", Tag.TAG_COMPOUND).size(), 0,
                "no parcel entries remain after erasing the zone");
        } finally {
            ColonyFront.forget(colony.id());
            colony.raze();
        }
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void aPenParcelMarksYoungAnimalsWithoutANurseryRole(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Colony colony = Colonies.mint(level.getServer());
        try {
            ColonyFront front = ColonyFront.of(colony);
            BlockPos at = helper.absolutePos(new BlockPos(5, 2, 5));
            ColonyZone zone = front.addZone(level, PastureContent.PASTURE, Set.of(at), ColonySettings.empty())
                .orElseThrow(() -> new AssertionError("the pasture zone is drawn"));
            Parcel implicit = zone.parts().defaultParcel()
                .orElseThrow(() -> new AssertionError("the pasture zone has a default parcel"));
            helper.assertValueEqual(implicit.role(), ParcelRoles.PEN, "pasture maps to pen");
            helper.assertFalse(implicit.settings().flag(ParcelRoles.NURSERY_PEN_FLAG),
                "the nursery pen marker defaults off");
            helper.assertFalse(ParcelRoles.isNurseryPen(implicit), "an ordinary pen is not a young animal pen");

            Parcel young = new Parcel("young", ParcelRoles.PEN, Set.of(at),
                ParcelSettings.empty().withFlag(ParcelRoles.NURSERY_PEN_FLAG, true), Optional.of("Young"));
            ZoneParts drawn = front.addParcel(level, zone.id(), young)
                .orElseThrow(() -> new AssertionError("the young pen parcel is drawn"));
            helper.assertTrue(ParcelRoles.isNurseryPen(drawn.parcel("young").orElseThrow()),
                "a pen with the marker set is a young animal pen");
            helper.assertTrue(ParcelRoles.find(ResourceLocation.fromNamespaceAndPath("folkways_core", "nursery"))
                    .isEmpty(),
                "there is no nursery role");
            helper.assertTrue(ParcelRoles.find(ParcelRoles.PLANT_NURSERY).isPresent(),
                "plant_nursery remains the plant nursery role");
        } finally {
            ColonyFront.forget(colony.id());
            colony.raze();
        }
        helper.succeed();
    }
}
