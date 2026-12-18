package io.github.izakyl.folkways.vanilla.machine;

import io.github.izakyl.folkways.core.machine.api.Consumable;
import io.github.izakyl.folkways.core.machine.api.MachineIndicators;
import io.github.izakyl.folkways.core.machine.api.MachineStatus;
import io.github.izakyl.folkways.core.machine.api.MachineWork;
import io.github.izakyl.folkways.core.machine.api.Machines;
import io.github.izakyl.folkways.core.machine.api.Maintenance;
import io.github.izakyl.folkways.core.machine.api.WorkProvider;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.parcel.api.ParcelSettings;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * M15 without any machine mod: vanilla base mechanisms report their low-weight indicators and read-only status, and a
 * registered provider can declare parcel works, consumables and maintenance without any query changing the world.
 */
@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class MachineInterfaceGameTests {

    private static final ResourceLocation PROBE_ID =
        ResourceLocation.fromNamespaceAndPath("folkways_test", "probe");
    private static final ResourceLocation FUEL = ResourceLocation.fromNamespaceAndPath("folkways_test", "fuel");
    private static final ResourceLocation WEAR = ResourceLocation.fromNamespaceAndPath("folkways_test", "wear");

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(MachineInterfaceGameTests.class);
    }

    private static void assertClose(GameTestHelper helper, double expected, double actual, String what) {
        helper.assertTrue(Math.abs(expected - actual) < 1.0E-9D,
            what + ": expected " + expected + " but was " + actual);
    }

    private static AABB box(BlockPos origin) {
        return new AABB(origin.getX() - 2.0D, origin.getY() - 2.0D, origin.getZ() - 2.0D,
            origin.getX() + 7.0D, origin.getY() + 5.0D, origin.getZ() + 5.0D);
    }

    private static int clearItems(ServerLevel level, BlockPos origin) {
        List<ItemEntity> items = level.getEntitiesOfClass(ItemEntity.class, box(origin));
        items.forEach(Entity::discard);
        return items.size();
    }

    private static int countItems(ServerLevel level, BlockPos origin) {
        return level.getEntitiesOfClass(ItemEntity.class, box(origin)).size();
    }

    private static Parcel parcel(String id, ResourceLocation role, Set<BlockPos> cells) {
        return new Parcel(id, role, cells, ParcelSettings.empty(), Optional.of(id));
    }

    private static void assertUnchanged(GameTestHelper helper, ServerLevel level, Map<BlockPos, BlockState> before,
            BlockPos origin, String what) {
        before.forEach((pos, state) -> helper.assertTrue(level.getBlockState(pos) == state,
            what + ": the block at " + pos + " stayed unchanged"));
        helper.assertValueEqual(countItems(level, origin), 0, what + ": no item entity appears");
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void vanillaBaseMechanismsReportIndicatorsAndStatusReadOnly(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 2, 2));
        clearItems(level, origin);
        BlockPos lever = origin;
        BlockPos rail = origin.offset(1, 0, 0);
        BlockPos hopper = origin.offset(2, 0, 0);
        BlockPos piston = origin.offset(3, 0, 0);
        BlockPos hopperReach = hopper.above();
        BlockPos pistonFace = piston.east();
        for (int x = -1; x <= 5; x++) {
            level.setBlockAndUpdate(origin.offset(x, -1, 0), Blocks.STONE.defaultBlockState());
        }
        level.setBlockAndUpdate(hopperReach, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(pistonFace, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(lever, Blocks.LEVER.defaultBlockState());
        level.setBlockAndUpdate(rail, Blocks.POWERED_RAIL.defaultBlockState());
        level.setBlockAndUpdate(hopper, Blocks.HOPPER.defaultBlockState());
        level.setBlockAndUpdate(piston,
            Blocks.PISTON.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.EAST));

        helper.assertTrue(level.getBlockState(lever).is(VanillaMachines.POWER_TAG), "the lever is tagged as power");
        helper.assertTrue(level.getBlockState(rail).is(VanillaMachines.POWER_TAG),
            "the powered rail is tagged as power");
        helper.assertTrue(level.getBlockState(hopper).is(VanillaMachines.TRANSMISSION_TAG),
            "the hopper is tagged as transmission");
        helper.assertTrue(level.getBlockState(piston).is(VanillaMachines.ACTUATORS_TAG),
            "the piston is tagged as an actuator");
        helper.assertTrue(level.getBlockState(piston).is(VanillaMachines.MECHANICAL_TAG),
            "an actuator belongs to the mechanical tag");
        helper.assertTrue(level.getBlockState(origin.below()).is(Blocks.AIR) || !level.getBlockState(origin.below())
            .is(VanillaMachines.MECHANICAL_TAG), "plain ground is not a mechanical part");

        Map<BlockPos, BlockState> before = new LinkedHashMap<>();
        for (BlockPos pos : List.of(lever, rail, hopper, piston, hopperReach, pistonFace)) {
            before.put(pos, level.getBlockState(pos));
        }
        Set<BlockPos> cells = Set.of(lever, rail, hopper, piston);
        Parcel plot = parcel("plot", ParcelRoles.CROP_PLOT, cells);

        MachineIndicators indicators = Machines.indicators(level, cells);
        assertClose(helper, 1.0D, indicators.power(), "two vanilla power blocks weigh half each");
        assertClose(helper, 0.5D, indicators.transmission(), "one hopper weighs half as transmission");
        assertClose(helper, 0.5D, indicators.actuators(), "one piston weighs half as an actuator");
        assertClose(helper, 0.5D, indicators.workArea(),
            "the hopper reach and the piston face are two work cells at a quarter each");

        MachineIndicators hopperOnly = Machines.indicators(level, Set.of(hopper));
        assertClose(helper, 0.0D, hopperOnly.power(), "a hopper generates no power");
        assertClose(helper, 0.5D, hopperOnly.transmission(), "a hopper is transmission");
        assertClose(helper, 0.0D, hopperOnly.actuators(), "a hopper is no actuator");
        assertClose(helper, 0.25D, hopperOnly.workArea(), "a hopper reaches the cell above it");

        MachineIndicators pistonOnly = Machines.indicators(level, Set.of(piston));
        assertClose(helper, 0.5D, pistonOnly.actuators(), "a piston is an actuator");
        assertClose(helper, 0.25D, pistonOnly.workArea(), "a piston works the cell it faces");

        MachineIndicators airOnly = Machines.indicators(level, Set.of(origin.offset(0, 2, 0)));
        helper.assertValueEqual(airOnly, MachineIndicators.ZERO, "plain air carries no machine indicator");

        helper.assertTrue(Machines.works(level, cells, plot).isEmpty(),
            "vanilla base mechanisms declare no parcel work");
        helper.assertFalse(Machines.canPerform(level, cells, plot, MachineWork.TILL),
            "vanilla base mechanisms do not claim tilling");

        MachineStatus status = Machines.status(level, cells, plot);
        helper.assertTrue(status.capabilities().isEmpty(), "the vanilla status lists no work");
        assertClose(helper, 1.0D, status.power(), "the vanilla status reports its power");
        assertClose(helper, 1.0D, status.powerCapacity(), "the vanilla status reports its capacity");
        helper.assertTrue(status.powered(), "the power reading powers the status");
        helper.assertTrue(status.consumables().isEmpty(), "vanilla parts hold no tracked consumable");
        helper.assertTrue(status.maintenance().isEmpty(), "vanilla parts report no maintenance");
        helper.assertFalse(status.maintenanceDue(), "vanilla parts need no maintenance");

        assertUnchanged(helper, level, before, origin, "vanilla indicator and status queries");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void registeredProviderDeclaresWorksStatusAndConsumablesReadOnly(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 2, 2));
        clearItems(level, origin);
        BlockPos cell = origin;
        level.setBlockAndUpdate(cell, Blocks.AIR.defaultBlockState());
        Map<BlockPos, BlockState> before = Map.of(cell, level.getBlockState(cell));
        Parcel plot = parcel("plot", ParcelRoles.CROP_PLOT, Set.of(cell));

        WorkProvider probe = new WorkProvider() {
            @Override
            public ResourceLocation id() {
                return PROBE_ID;
            }

            @Override
            public Set<MachineWork> works(ServerLevel queried, java.util.Collection<BlockPos> cells, Parcel parcel) {
                return parcel.role().equals(ParcelRoles.CROP_PLOT) ? Set.of(MachineWork.TILL) : Set.of();
            }

            @Override
            public MachineStatus status(ServerLevel queried, java.util.Collection<BlockPos> cells) {
                return new MachineStatus(Set.of(), 2.0D, 4.0D,
                    List.of(new Consumable(FUEL, 3.0D, 6.0D)),
                    List.of(new Maintenance(WEAR, 1.0D, 2.0D, true)));
            }

            @Override
            public MachineIndicators indicators(ServerLevel queried, java.util.Collection<BlockPos> cells) {
                return new MachineIndicators(0.5D, 0.25D, 0.75D, 1.0D);
            }
        };
        Machines.register(probe);
        try {
            boolean rejected = false;
            try {
                Machines.register(probe);
            } catch (IllegalStateException expected) {
                rejected = true;
            }
            helper.assertTrue(rejected, "a provider id registers only once");

            helper.assertValueEqual(Machines.works(level, Set.of(cell), plot), Set.of(MachineWork.TILL),
                "the registered provider declares the work matching the parcel role");
            helper.assertTrue(Machines.canPerform(level, Set.of(cell), plot, MachineWork.TILL),
                "the facility can ask whether a work is possible");
            helper.assertFalse(Machines.canPerform(level, Set.of(cell), plot, MachineWork.MINE),
                "a work the provider does not declare is refused");
            Set<BlockPos> otherCells = Set.of(origin.offset(0, 3, 0));
            helper.assertTrue(Machines.works(level, otherCells,
                parcel("other", ParcelRoles.MINE_FACE, otherCells)).isEmpty(),
                "the provider only declares work for its matching role");

            MachineIndicators indicators = Machines.indicators(level, Set.of(cell));
            assertClose(helper, 0.5D, indicators.power(), "the provider contributes its power");
            assertClose(helper, 0.25D, indicators.transmission(), "the provider contributes its transmission");
            assertClose(helper, 0.75D, indicators.actuators(), "the provider contributes its actuators");
            assertClose(helper, 1.0D, indicators.workArea(), "the provider contributes its work area");

            MachineStatus status = Machines.status(level, Set.of(cell), plot);
            helper.assertValueEqual(status.capabilities(), Set.of(MachineWork.TILL),
                "the status carries the works the facility can perform");
            assertClose(helper, 2.0D, status.power(), "the provider reports its power");
            assertClose(helper, 4.0D, status.powerCapacity(), "the provider reports its capacity");
            helper.assertValueEqual(status.consumables().size(), 1, "the provider reports one consumable");
            assertClose(helper, 0.5D, status.consumables().getFirst().fraction(), "the consumable is half full");
            helper.assertValueEqual(status.consumables().getFirst().translationKey(),
                "folkways.machine.consumable.folkways_test.fuel", "the consumable names its translation key");
            helper.assertTrue(status.maintenanceDue(), "the due maintenance is surfaced");
            helper.assertValueEqual(status.maintenance().size(), 1, "the provider reports one maintenance reading");
            assertClose(helper, 0.5D, status.maintenance().getFirst().fraction(),
                "the maintenance reading keeps its condition share");

            assertUnchanged(helper, level, before, origin, "provider queries");
        } finally {
            Machines.unregister(PROBE_ID);
        }
        helper.assertFalse(Machines.providers().stream().anyMatch(provider -> provider.id().equals(PROBE_ID)),
            "unregistering removes the provider");
        helper.succeed();
    }
}
