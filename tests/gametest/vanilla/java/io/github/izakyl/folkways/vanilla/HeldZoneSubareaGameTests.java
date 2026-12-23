package io.github.izakyl.folkways.vanilla;

import io.github.izakyl.folkways.core.build.district.DistrictPlan.Cell;
import io.github.izakyl.folkways.core.build.district.Subareas;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.engine.colony.ColonySettings;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyZone;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.parcel.api.SubareaOwner;
import io.github.izakyl.folkways.core.testing.Cleanup;
import io.github.izakyl.folkways.vanilla.farming.FarmingContent;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * A held zone drawn with the book takes subareas of its own, by the same rules as a district's: the brush draws and
 * erases explicit records on the zone's ground, and a subarea is given a role, never a state.
 */
@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder(FolkwaysVanillaMod.ID)
@PrefixGameTestTemplate(false)
public final class HeldZoneSubareaGameTests {

    private static final ResourceLocation UNKNOWN_ROLE =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "no_such_role");

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(HeldZoneSubareaGameTests.class);
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 800)
    public static void brushDrawsExplicitSubareasOnTheZonesOwnGround(GameTestHelper helper) {
        var fixture = openFixture(helper, 8, 6);
        UUID id = zone(fixture, 4, 3);

        Set<Cell> stroke = new HashSet<>();
        stroke.add(column(fixture, 0, 0));
        stroke.add(column(fixture, 1, 0));
        Subareas.Outcome outcome = Subareas.brush(fixture.level, fixture.colony, zone(fixture, id), stroke, false,
            null);
        helper.assertTrue(outcome.applied(), "the stroke is drawn on the zone's ground: " + outcome.reason());

        List<Parcel> stored = stored(fixture, id);
        helper.assertValueEqual(stored.size(), 1, "the stroke becomes one explicit subarea");
        Parcel parcel = stored.getFirst();
        helper.assertValueEqual(Subareas.area(parcel), 2, "the subarea covers the two columns brushed");
        helper.assertValueEqual(parcel.role(), ParcelRoles.CROP_PLOT,
            "a new subarea takes the role the farm gives an undivided zone");
        helper.assertTrue(parcel.kind().isEmpty(), "the brush never writes a state");
        helper.assertValueEqual(Subareas.explicit(zone(fixture, id)).size(), 1,
            "the zone itself now reads one explicit subarea");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 800)
    public static void brushRefusesAStrokeOffTheZonesGroundAndWritesNothing(GameTestHelper helper) {
        var fixture = openFixture(helper, 8, 6);
        UUID id = zone(fixture, 4, 3);

        Set<Cell> stroke = new HashSet<>();
        stroke.add(column(fixture, 0, 0));
        stroke.add(column(fixture, 9, 1));
        Subareas.Outcome outcome = Subareas.brush(fixture.level, fixture.colony, zone(fixture, id), stroke, false,
            null);
        helper.assertFalse(outcome.applied(), "a stroke reaching off the zone's ground is refused");
        helper.assertValueEqual(outcome.reason(), "outside_district", "the refusal names the missing ground");
        helper.assertTrue(stored(fixture, id).isEmpty(), "the refused stroke creates no subarea");
        helper.assertTrue(Subareas.explicit(zone(fixture, id)).isEmpty(), "the zone still has no explicit subareas");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 800)
    public static void brushErasesWhatItDrewAndRefusesToEraseUntouchedGround(GameTestHelper helper) {
        var fixture = openFixture(helper, 8, 6);
        UUID id = zone(fixture, 4, 3);
        Set<Cell> stroke = Set.of(column(fixture, 0, 0), column(fixture, 1, 0));

        Subareas.Outcome nothing = Subareas.brush(fixture.level, fixture.colony, zone(fixture, id), stroke, true, null);
        helper.assertFalse(nothing.applied(), "erasing ground that holds no subarea is refused");
        helper.assertValueEqual(nothing.reason(), "nothing_to_erase", "the refusal says there is nothing to erase");

        helper.assertTrue(Subareas.brush(fixture.level, fixture.colony, zone(fixture, id), stroke, false, null)
            .applied(), "the subarea is drawn");
        Subareas.Outcome erased = Subareas.brush(fixture.level, fixture.colony, zone(fixture, id), stroke, true, null);
        helper.assertTrue(erased.applied(), "the drawn subarea is taken back: " + erased.reason());
        helper.assertTrue(stored(fixture, id).isEmpty(), "erasing the last cell leaves no explicit subarea");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 800)
    public static void aHeldZoneOffersItsDelegationsRoleAndTheRolesItsStatesDeclare(GameTestHelper helper) {
        var fixture = openFixture(helper, 8, 6);
        UUID id = zone(fixture, 4, 3);

        List<ResourceLocation> roles = Subareas.roles(zone(fixture, id));
        helper.assertTrue(roles.equals(List.of(ParcelRoles.CROP_PLOT, ParcelRoles.FALLOW)),
            "a farm zone offers its own role and the one its fallow state asks for: " + roles);
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 800)
    public static void roleGivesASubareaAnotherRoleOrRefusesWhole(GameTestHelper helper) {
        var fixture = openFixture(helper, 8, 6);
        UUID id = zone(fixture, 4, 3);
        Set<Cell> stroke = Set.of(column(fixture, 0, 0), column(fixture, 1, 0));
        helper.assertTrue(Subareas.brush(fixture.level, fixture.colony, zone(fixture, id), stroke, false, null)
            .applied(), "the subarea is drawn");
        String subarea = stored(fixture, id).getFirst().id();

        Subareas.Outcome unknownSubarea = Subareas.role(fixture.level, fixture.colony, zone(fixture, id),
            "no-such-subarea", ParcelRoles.FALLOW);
        helper.assertFalse(unknownSubarea.applied(), "a subarea the zone does not hold is refused");
        helper.assertValueEqual(unknownSubarea.reason(), "unknown_subarea", "the refusal names the missing subarea");

        Subareas.Outcome unknownRole = Subareas.role(fixture.level, fixture.colony, zone(fixture, id), subarea,
            UNKNOWN_ROLE);
        helper.assertFalse(unknownRole.applied(), "a role no registry knows is refused");
        helper.assertValueEqual(unknownRole.reason(), "unknown_role", "the refusal names the missing role");
        helper.assertValueEqual(stored(fixture, id).getFirst().role(), ParcelRoles.CROP_PLOT,
            "the refused change leaves the role as it was");

        Subareas.Outcome same = Subareas.role(fixture.level, fixture.colony, zone(fixture, id), subarea,
            ParcelRoles.CROP_PLOT);
        helper.assertFalse(same.applied(), "the role it already has is refused");
        helper.assertValueEqual(same.reason(), "same_role", "the refusal says the role is unchanged");

        Subareas.Outcome changed = Subareas.role(fixture.level, fixture.colony, zone(fixture, id), subarea,
            ParcelRoles.FALLOW);
        helper.assertTrue(changed.applied(), "another role is given: " + changed.reason());
        Parcel after = stored(fixture, id).getFirst();
        helper.assertValueEqual(after.role(), ParcelRoles.FALLOW, "the subarea now holds the fallow role");
        helper.assertValueEqual(Subareas.area(after), 2, "giving a role leaves the ground as it was");
        helper.assertTrue(after.kind().isEmpty(), "giving a role writes no state");
        helper.succeed();
    }

    // ------------------------------------------------------------------------------------------------ fixtures

    private static DistrictGrowthGameTests.Fixture openFixture(GameTestHelper helper, int width, int depth) {
        var fixture = new DistrictGrowthGameTests.Fixture(helper, width, depth);
        Cleanup.on(helper, fixture::close);
        // The fixture stands high above the test floor; clear its island so no later test is shaded by it.
        Cleanup.on(helper, () -> {
            for (int x = -1; x <= width; x++) {
                for (int z = -1; z <= depth; z++) {
                    fixture.level.setBlockAndUpdate(fixture.origin.offset(x, -1, z), Blocks.AIR.defaultBlockState());
                }
            }
        });
        Cleanup.on(helper, Subareas::forgetAll);
        return fixture;
    }

    /** A held farm zone over flat ground, the way the book draws one, and its id. */
    private static UUID zone(DistrictGrowthGameTests.Fixture fixture, int width, int depth) {
        Set<BlockPos> cells = new HashSet<>();
        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                cells.add(new BlockPos(fixture.origin.getX() + x, fixture.origin.getY() - 1,
                    fixture.origin.getZ() + z));
            }
        }
        UUID id = UUID.randomUUID();
        ColonyFront.of(fixture.colony).putZone(fixture.level, id, FarmingContent.PLOT, cells,
            ColonySettings.empty());
        return id;
    }

    /** The zone as it stands now, read again after every change. */
    private static ColonyZone zone(DistrictGrowthGameTests.Fixture fixture, UUID id) {
        return ColonyFront.of(fixture.colony).zonesIn(fixture.level).stream()
            .filter(zone -> zone.id().equals(id)).findFirst().orElseThrow();
    }

    private static Cell column(DistrictGrowthGameTests.Fixture fixture, int x, int z) {
        return new Cell(fixture.origin.getX() + x, fixture.origin.getZ() + z);
    }

    private static List<Parcel> stored(DistrictGrowthGameTests.Fixture fixture, UUID id) {
        return ColonyFront.of(fixture.colony).subareas(fixture.level, SubareaOwner.heldZone(id));
    }
}
