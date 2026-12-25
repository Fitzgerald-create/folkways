package io.github.izakyl.folkways.vanilla;

import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.build.BuildPresence;
import io.github.izakyl.folkways.core.build.Buildings;
import io.github.izakyl.folkways.core.build.DistrictGrowth;
import io.github.izakyl.folkways.core.build.district.District;
import io.github.izakyl.folkways.core.build.district.DistrictKinds;
import io.github.izakyl.folkways.core.build.district.DistrictPlan.Cell;
import io.github.izakyl.folkways.core.build.district.Districts;
import io.github.izakyl.folkways.core.build.district.Subareas;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.SubareaCell;
import io.github.izakyl.folkways.core.parcel.api.SubareaOwner;
import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import io.github.izakyl.folkways.core.testing.AsyncWait;
import io.github.izakyl.folkways.core.testing.Cleanup;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder(FolkwaysVanillaMod.ID)
@PrefixGameTestTemplate(false)
public final class DistrictLifecycleGameTests {

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(DistrictLifecycleGameTests.class);
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 5000)
    public static void cancelledRoadCanBeRetriedAndTrimmed(GameTestHelper helper) {
        var fixture = new DistrictGrowthGameTests.Fixture(helper, 24, 12, 64);
        fixture.road(24, true);
        UUID id = UUID.randomUUID();
        Set<Cell> area = fixture.rect(1, 1, 20, 3);
        District district = fixture.paint(id, "road", area, new CompoundTag(), "");
        Set<UUID> old = new HashSet<>();
        helper.startSequence().thenWaitUntil(AsyncWait.until(helper, () -> {
            fixture.advance();
            return !DistrictGrowth.generating(fixture.colony, id) && !fixture.district(id).filed().isEmpty();
        }, "road orders filed")).thenExecute(() -> {
            fixture.district(id).filed().values().forEach(filing -> old.add(filing.order()));
            BuildPresence.cancelDistrictOrders(fixture.colony, old);
            helper.assertTrue(fixture.district(id).filed().isEmpty(), "cancel clears all filing keys");
            DistrictGrowth.generate(fixture.level, fixture.colony, fixture.district(id), false, false, reason -> {});
        }).thenWaitUntil(AsyncWait.until(helper, () -> {
            fixture.advance();
            return !DistrictGrowth.generating(fixture.colony, id) && !fixture.district(id).filed().isEmpty();
        }, "cancelled road is retried")).thenExecute(() -> {
            helper.assertTrue(fixture.district(id).filed().values().stream()
                .noneMatch(filing -> old.contains(filing.order())), "retry files new orders");
            var before = fixture.district(id);
            Set<Cell> erase = fixture.rect(15, 1, 6, 3);
            helper.assertTrue(Districts.paint(fixture.level, fixture.colony, id,
                DistrictKinds.find(district.kind()).orElseThrow(), new CompoundTag(), 11, erase, true, true,
                false, "", false, Districts.Overlap.BLOCKED, reason -> {}).applied(), "erase part of road");
            Set<UUID> affected = new HashSet<>();
            before.filed().values().forEach(filing -> filing.street().ifPresent(at -> {
                if (erase.contains(new Cell(at.getX(), at.getZ()))) {
                    affected.add(filing.order());
                }
            }));
            helper.assertTrue(fixture.district(id).filed().values().stream()
                .noneMatch(filing -> affected.contains(filing.order())), "partially erased orders lose all filings");
            fixture.close();
        }).thenSucceed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 5000)
    public static void printOptionsPersistAndDeletingCancelsPrint(GameTestHelper helper) {
        var fixture = new DistrictGrowthGameTests.Fixture(helper, 18, 18, 64);
        fixture.road(18, true);
        UUID id = UUID.randomUUID();
        var kind = DistrictKinds.find(ResourceLocation.parse("folkways_vanilla:residential")).orElseThrow();
        helper.assertTrue(Districts.paint(fixture.level, fixture.colony, id, kind, new CompoundTag(), 11,
            fixture.rect(0, 1, 17, 17), false, true, false, "print", false,
            Districts.Overlap.BLOCKED, reason -> {}).applied(), "creative paint");
        District district = District.load(Reader.of(fixture.district(id).save()));
        helper.assertTrue(district.print() && !district.maintenance(), "retry options survive serialization");
        BuildPresence.pauseDistrict(fixture.colony, id, true);
        helper.startSequence().thenIdle(100).thenExecute(() -> Districts.delete(fixture.colony, id))
            .thenIdle(100).thenExecute(() -> {
                helper.assertTrue(Buildings.all(fixture.colony).stream().noneMatch(building ->
                    building.settings().getString("district:id").equals(id.toString())),
                    "deleted district does not complete queued printing");
                fixture.close();
            }).thenSucceed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 2400)
    public static void erasingDistrictCornerThroughDeskClipsStoredSubareas(GameTestHelper helper) {
        var fixture = new DistrictGrowthGameTests.Fixture(helper, 8, 6);
        Cleanup.on(helper, fixture::close);
        Cleanup.on(helper, Subareas::forgetAll);
        UUID id = UUID.randomUUID();
        District district = fixture.paint(id, "residential", fixture.rect(0, 0, 4, 3), new CompoundTag(), "");
        helper.assertValueEqual(district.cells().size(), 12, "the district starts with twelve columns");

        Set<Cell> whole = fixture.rect(0, 0, 4, 3);
        Subareas.Outcome drawn = Subareas.brush(fixture.level, fixture.colony, district, whole, false, null);
        helper.assertTrue(drawn.applied(), "the whole district is painted as one subarea: " + drawn.reason());
        SubareaOwner owner = SubareaOwner.district(id);
        List<Parcel> before = ColonyFront.of(fixture.colony).subareas(fixture.level, owner);
        helper.assertValueEqual(before.size(), 1, "one explicit subarea is stored");
        helper.assertTrue(columns(before.getFirst()).equals(whole), "the stored subarea covers the whole district");

        Set<Cell> corner = fixture.rect(0, 0, 1, 1);
        ServerPlayer player = FakePlayerFactory.get(fixture.level,
            new GameProfile(UUID.randomUUID(), "district_desk"));
        player.moveTo(fixture.origin.getX() + 2.5, fixture.origin.getY(), fixture.origin.getZ() + 2.5, 0f, 0f);
        JsonObject body = new JsonObject();
        body.addProperty("id", id.toString());
        body.addProperty("kind", district.kind().toString());
        body.addProperty("cells", corner.stream().sorted().map(cell -> cell.x() + "," + cell.z())
            .collect(Collectors.joining(";")));
        body.addProperty("erase", true);
        body.addProperty("confirm", false);
        body.addProperty("preview", false);
        body.addProperty("overlap", "blocked");
        CompletableFuture<JsonObject> reply = askDesk(player, fixture.colony, body);
        AsyncWait.succeedWhen(helper, reply, () -> {
            JsonObject answer = reply.join();
            helper.assertTrue(answer.has("applied") && answer.get("applied").getAsBoolean(),
                "erasing a corner of the district through the desk succeeds: " + answer);
            helper.assertValueEqual(fixture.district(id).cells().size(), 11,
                "the district lost its corner column");
            List<Parcel> after = ColonyFront.of(fixture.colony).subareas(fixture.level, owner);
            helper.assertValueEqual(after.size(), 1, "the clipped subarea is still stored once");
            Set<Cell> remaining = columns(after.getFirst());
            helper.assertValueEqual(remaining.size(), 11, "the stored subarea keeps the eleven remaining columns");
            helper.assertTrue(remaining.stream().noneMatch(corner::contains),
                "the stored subarea no longer holds any column outside the district");
            helper.assertFalse(Subareas.clip(fixture.level, fixture.colony, fixture.district(id)),
                "clipping again finds nothing more to rewrite");
        }, () -> { });
    }

    /** Calls the district desk's paint operation, which clips stored subareas when the paint is applied. */
    @SuppressWarnings("unchecked")
    private static CompletableFuture<JsonObject> askDesk(ServerPlayer player,
            io.github.izakyl.folkways.core.colony.api.Colony colony, JsonObject body) {
        try {
            Class<?> desk = Class.forName("io.github.izakyl.folkways.core.build.district.DistrictDesk");
            Method paint = desk.getDeclaredMethod("paint", ServerPlayer.class,
                io.github.izakyl.folkways.core.colony.api.Colony.class, JsonObject.class);
            paint.setAccessible(true);
            return (CompletableFuture<JsonObject>) paint.invoke(null, player, colony, body);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("the district desk could not paint through the probe", failure);
        }
    }

    private static Set<Cell> columns(Parcel parcel) {
        Set<Cell> columns = new HashSet<>();
        for (SubareaCell cell : parcel.subareaCells()) {
            columns.add(new Cell(cell.block().getX(), cell.block().getZ()));
        }
        return columns;
    }
}
