package io.github.izakyl.folkways.vanilla;

import io.github.izakyl.folkways.core.build.DistrictGrowth;
import io.github.izakyl.folkways.core.build.district.District;
import io.github.izakyl.folkways.core.build.district.DistrictContents;
import io.github.izakyl.folkways.core.build.district.DistrictFacilities;
import io.github.izakyl.folkways.core.build.district.DistrictKinds;
import io.github.izakyl.folkways.core.build.district.DistrictPlan;
import io.github.izakyl.folkways.core.build.district.Districts;
import io.github.izakyl.folkways.core.build.district.FieldFence;
import io.github.izakyl.folkways.core.card.api.Card;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.facility.api.Operating;
import io.github.izakyl.folkways.core.facility.api.Operations;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.engine.colony.HeldFacilities;
import io.github.izakyl.folkways.core.scenery.api.SceneryAccess;
import io.github.izakyl.folkways.core.testing.AsyncWait;
import io.github.izakyl.folkways.core.testing.Cleanup;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * W65: the zoo district registers through DistrictContents and paints a fenced park along the ordinary field
 * district path (field zone, field fence and gate patterns, gate lane paving).
 */
@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder(FolkwaysVanillaMod.ID)
@PrefixGameTestTemplate(false)
public final class ZooDistrictGameTests {

    private static final ResourceLocation ZOO = ResourceLocation.fromNamespaceAndPath(FolkwaysVanillaMod.ID, "zoo");

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(ZooDistrictGameTests.class);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void zooDistrictIsRegisteredAsAFieldContent(GameTestHelper helper) {
        var kind = DistrictKinds.find(ZOO).orElseThrow();
        helper.assertTrue(kind.field() != null && kind.field().equals(ZOO), "the zoo kind opens the zoo field zone");
        helper.assertValueEqual(kind.fence(), "district_field_fence", "the zoo reuses the farm field fence pattern");
        helper.assertValueEqual(kind.crossings().get("street"), "district_field_gate",
            "the zoo reuses the farm field gate pattern");
        helper.assertTrue(FieldFence.fenced(kind), "the zoo is fenced as a field district");

        DistrictContents.Content content = DistrictContents.find(ZOO).orElseThrow();
        helper.assertValueEqual(content.facilityKind(), ZOO, "the zoo facility kind is the zoo itself");
        helper.assertValueEqual(content.stage(), DistrictContents.Stage.FIELD, "the zoo grows in the field stage");
        helper.assertValueEqual(content.icon(), ResourceLocation.withDefaultNamespace("cow_spawn_egg"),
            "the zoo wears the cow spawn egg icon");
        helper.assertTrue(DistrictContents.of(kind).equals(content), "of resolves the registered zoo content");
        helper.assertValueEqual(DistrictContents.titleKey(ZOO), "folkways.district.kind.folkways_vanilla.zoo",
            "the zoo names its district kind translation key");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 2000)
    public static void printedZooIsFencedWithAGateOntoItsRoad(GameTestHelper helper) {
        var fixture = new DistrictGrowthGameTests.Fixture(helper, 26, 16);
        Cleanup.on(helper, fixture::close);
        fixture.road(26, true);
        UUID id = UUID.randomUUID();
        var district = fixture.paint(id, "zoo", fixture.rect(2, 1, 16, 12), new CompoundTag(), "print");
        Set<DistrictPlan.Cell> ring = FieldFence.ring(district);
        helper.assertValueEqual(ring.size(), 2 * 16 + 2 * 10, "the fence takes the park's edge");

        var zone = ColonyFront.of(fixture.colony).zone(id).orElseThrow();
        helper.assertValueEqual(zone.delegation(), ZOO, "the painted park holds a zoo field zone");
        helper.assertTrue(zone.cells().stream().allMatch(at -> fixture.level.hasChunk(at.getX() >> 4,
            at.getZ() >> 4)), "the zoo zone covers the park floor");
        helper.assertTrue(zone.cells().stream().noneMatch(at -> ring.contains(
            new DistrictPlan.Cell(at.getX(), at.getZ()))), "the fence stands outside the zoo zone");

        helper.startSequence()
            .thenWaitUntil(AsyncWait.until(helper, () -> fenced(fixture, ring)
                && !DistrictGrowth.generating(fixture.colony, id), "zoo fence printed"))
            .thenExecute(() -> {
                var gates = ring.stream().filter(cell -> fixture.level.getBlockState(fixture.at(cell))
                    .is(BlockTags.FENCE_GATES)).toList();
                helper.assertTrue(!gates.isEmpty(), "the zoo fence has a gate");
                helper.assertTrue(gates.stream().allMatch(cell -> cell.z() == fixture.origin.getZ() + 1),
                    "gates open onto the road: " + gates);
                for (DistrictPlan.Cell cell : ring) {
                    var state = fixture.level.getBlockState(fixture.at(cell));
                    helper.assertTrue(gates.contains(cell) || FieldFence.railed(fixture.level, fixture.at(cell)),
                        "fence closed at " + cell + ": " + state);
                }
                for (DistrictPlan.Cell cell : gates) {
                    var gate = new FieldFence.Gate(cell, Direction.NORTH);
                    BlockPos middle = fixture.at(gate.at());
                    helper.assertTrue(fixture.level.getBlockState(middle).is(BlockTags.FENCE_GATES), "the gate stands");
                    for (DistrictPlan.Cell side : List.of(gate.cells().getFirst(), gate.cells().getLast())) {
                        BlockPos at = fixture.at(side);
                        helper.assertTrue(fixture.level.getBlockState(at).is(Blocks.STRIPPED_OAK_LOG),
                            "distinct gate column");
                        helper.assertTrue(fixture.level.getBlockState(at.above()).is(Blocks.STRIPPED_OAK_LOG),
                            "tall gate column");
                        helper.assertTrue(fixture.level.getBlockState(at.above(2)).is(Blocks.STRIPPED_OAK_LOG),
                            "gate column cap");
                        helper.assertTrue(fixture.level.getBlockState(at.above(3)).is(Blocks.LANTERN),
                            "gate lantern");
                    }
                    for (int depth = 1; depth <= 2; depth++) {
                        helper.assertTrue(fixture.level.getBlockState(middle
                            .relative(gate.outward().getOpposite(), depth).below()).is(Blocks.DIRT_PATH),
                            "the inner gate lane is paved");
                    }
                }
                Operating operating = Operations.find(fixture.colony, id).orElseThrow();
                helper.assertTrue(operating instanceof DistrictFacilities.DistrictFacility,
                    "the zoo is an ordinary district facility");
                DistrictFacilities.DistrictFacility facility =
                    (DistrictFacilities.DistrictFacility) operating;
                helper.assertValueEqual(facility.kind(), ZOO, "the zoo facility kind comes from the registry");
                helper.assertTrue(facility.icon().orElseThrow().equals(
                    ResourceLocation.withDefaultNamespace("cow_spawn_egg")), "the zoo wears its icon");
                helper.assertTrue(facility.field().isPresent(), "the zoo delegates its held field zone");
                HeldFacilities.Held held = facility.field().get();
                helper.assertValueEqual(held.delegation().id(), ZOO, "the delegated zone is the zoo holding");
                helper.assertTrue(Operations.shown(fixture.colony).stream()
                        .anyMatch(listed -> listed.id().equals(id)),
                    "the zoo appears in the colony book");
                List<Line> lines = facility.lines(fixture.level, java.util.Map.of());
                helper.assertTrue(lines.stream().anyMatch(line -> line instanceof Line.Text text
                        && text.component().getContents() instanceof TranslatableContents contents
                        && contents.getKey().equals("folkways.venue.zoo.name")),
                    "the zoo card shows the zoo venue lines");
                helper.assertValueEqual(SceneryAccess.share(fixture.level, fixture.colony, id, zone.cells()), 1.0D,
                    "the zoo behind its fence ring reaches the road beside it");
                helper.assertTrue(lines.stream().noneMatch(line -> line instanceof Line.Text text
                        && text.component().getContents() instanceof TranslatableContents contents
                        && contents.getKey().equals("folkways.venue.card.unreachable")),
                    "the fenced zoo beside a road is not reported as unreachable: " + lines);
                Card card = facility.card();
                helper.assertTrue(card.elements().stream().anyMatch(Card.Element.Lines.class::isInstance),
                    "the zoo card carries the unified lines element");
                Set<String> routines = card.elements().stream().filter(Card.Element.Button.class::isInstance)
                    .map(element -> ((Card.Element.Button) element).routine()).collect(Collectors.toSet());
                helper.assertTrue(routines.contains(DistrictFacilities.PAUSE)
                    && routines.contains(DistrictFacilities.RETRY)
                    && routines.contains(DistrictFacilities.DELETE),
                    "the zoo card offers the district actions");
                helper.assertFalse(routines.contains(HeldFacilities.EDIT_NODES)
                    || routines.contains(HeldFacilities.SUBAREAS),
                    "the held node edit and subarea buttons are dropped from the zoo card");

                Districts.delete(fixture.colony, id);
                helper.assertTrue(ColonyFront.of(fixture.colony).zone(id).isEmpty(),
                    "deleting the zoo removes its field zone");
                for (DistrictPlan.Cell cell : ring) {
                    BlockPos at = fixture.at(cell);
                    for (int y = 0; y < 6; y++) {
                        helper.assertFalse(fixture.level.getBlockState(at.above(y)).is(FieldFence.MATERIALS),
                            "fence, gate, posts and lanterns removed at " + at.above(y));
                    }
                }
            }).thenSucceed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 2000)
    public static void zooFenceIsOrderedForResidents(GameTestHelper helper) {
        var fixture = new DistrictGrowthGameTests.Fixture(helper, 20, 20);
        Cleanup.on(helper, fixture::close);
        UUID id = UUID.randomUUID();
        var district = fixture.paint(id, "zoo", fixture.rect(3, 3, 12, 12), new CompoundTag(), "");
        var zone = ColonyFront.of(fixture.colony).zone(id).orElseThrow();
        helper.assertValueEqual(zone.delegation(), ZOO, "the painted zoo opens its field zone before the fence");
        var gates = FieldFence.gates(fixture.level, fixture.colony, district);
        helper.assertValueEqual(gates.size(), 1, "a zoo with no road beside it still has one way in");
        Operating operating = Operations.find(fixture.colony, id).orElseThrow();
        helper.assertValueEqual(operating.kind(), ZOO, "the ordered zoo is listed as a zoo facility");
        helper.startSequence()
            .thenWaitUntil(AsyncWait.until(helper, () -> fixture.hasOrder("district_field_gate")
                && fixture.hasOrder("district_field_fence"), "zoo fence and gate ordered"))
            .thenExecute(() -> {
                helper.assertTrue(FieldFence.ring(district).stream().noneMatch(cell ->
                    FieldFence.railed(fixture.level, fixture.at(cell))), "residents, not the order, build the fence");
                fixture.orders().stream().filter(order -> order.pattern().contains("district_field"))
                    .forEach(fixture::complete);
                helper.assertTrue(fenced(fixture, FieldFence.ring(district)), "the ordered fence and gate stand");
            })
            .thenSucceed();
    }

    private static boolean fenced(DistrictGrowthGameTests.Fixture fixture, Set<DistrictPlan.Cell> ring) {
        return !ring.isEmpty() && ring.stream().allMatch(cell -> FieldFence.railed(fixture.level, fixture.at(cell))
            || fixture.level.getBlockState(fixture.at(cell)).is(BlockTags.FENCE_GATES));
    }
}
