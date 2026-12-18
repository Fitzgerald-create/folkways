package io.github.izakyl.folkways.vanilla.create.machine;

import io.github.izakyl.folkways.core.machine.api.MachineIndicators;
import io.github.izakyl.folkways.core.machine.api.MachineStatus;
import io.github.izakyl.folkways.core.machine.api.MachineWork;
import io.github.izakyl.folkways.core.machine.api.Machines;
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
import net.minecraft.core.registries.BuiltInRegistries;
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
 * M15 with Create installed: the optional adapter reads kinetic parts as full-weight indicators and declares the parcel
 * works its farm and mining machines can complete, without producing any item or changing any block.
 */
@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class CreateMachineGameTests {

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(CreateMachineGameTests.class);
    }

    private static BlockState create(String name) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("create", name)).defaultBlockState();
    }

    private static void assertClose(GameTestHelper helper, double expected, double actual, String what) {
        helper.assertTrue(Math.abs(expected - actual) < 1.0E-9D,
            what + ": expected " + expected + " but was " + actual);
    }

    private static AABB box(BlockPos origin) {
        return new AABB(origin.getX() - 2.0D, origin.getY() - 2.0D, origin.getZ() - 2.0D,
            origin.getX() + 9.0D, origin.getY() + 5.0D, origin.getZ() + 5.0D);
    }

    private static int clearItems(ServerLevel level, BlockPos origin) {
        List<ItemEntity> items = level.getEntitiesOfClass(ItemEntity.class, box(origin));
        items.forEach(Entity::discard);
        return items.size();
    }

    private static Parcel parcel(String id, ResourceLocation role, Set<BlockPos> cells) {
        return new Parcel(id, role, cells, ParcelSettings.empty(), Optional.of(id));
    }

    private static void assertUnchanged(GameTestHelper helper, ServerLevel level, Map<BlockPos, BlockState> before,
            BlockPos origin, String what) {
        before.forEach((pos, state) -> helper.assertTrue(level.getBlockState(pos) == state,
            what + ": the block at " + pos + " stayed unchanged"));
        helper.assertValueEqual(level.getEntitiesOfClass(ItemEntity.class, box(origin)).size(), 0,
            what + ": no item entity appears");
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void createKineticPartsProvideFullIndicatorsReadOnly(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 2, 2));
        clearItems(level, origin);
        BlockPos motor = origin;
        BlockPos shaft = origin.east();
        BlockPos drill = origin.offset(3, 0, 0);
        BlockPos drillWork = drill.north();
        level.setBlockAndUpdate(motor, create("creative_motor"));
        level.setBlockAndUpdate(shaft, create("shaft"));
        level.setBlockAndUpdate(drill,
            create("mechanical_drill").setValue(BlockStateProperties.FACING, Direction.NORTH));
        level.setBlockAndUpdate(drillWork, Blocks.AIR.defaultBlockState());
        helper.assertValueEqual(BuiltInRegistries.BLOCK.getKey(level.getBlockState(motor).getBlock()).toString(),
            "create:creative_motor", "the real creative motor block is placed");
        helper.assertValueEqual(BuiltInRegistries.BLOCK.getKey(level.getBlockState(shaft).getBlock()).toString(),
            "create:shaft", "the real shaft block is placed");
        helper.assertValueEqual(BuiltInRegistries.BLOCK.getKey(level.getBlockState(drill).getBlock()).toString(),
            "create:mechanical_drill", "the real mechanical drill block is placed");

        Map<BlockPos, BlockState> before = new LinkedHashMap<>();
        for (BlockPos pos : List.of(motor, shaft, drill, drillWork)) {
            before.put(pos, level.getBlockState(pos));
        }
        Set<BlockPos> cells = Set.of(motor, shaft, drill);

        MachineIndicators indicators = Machines.indicators(level, cells);
        assertClose(helper, 1.0D, indicators.power(), "the Create motor contributes full power");
        assertClose(helper, 1.0D, indicators.transmission(), "the Create shaft contributes full transmission");
        assertClose(helper, 1.0D, indicators.actuators(), "the Create drill contributes full actuators");
        assertClose(helper, 0.25D, indicators.workArea(), "the drill's faced cell is the work area");

        MachineStatus status = Machines.status(level, cells,
            parcel("mine", ParcelRoles.MINE_FACE, cells));
        helper.assertValueEqual(status.capabilities(), Set.of(MachineWork.MINE),
            "the status carries the mining work the drill declares");
        assertClose(helper, 1.0D, status.power(), "the Create status reports its power");
        assertClose(helper, 1.0D, status.powerCapacity(), "the Create status reports its capacity");
        helper.assertFalse(status.maintenanceDue(), "a calm kinetic network needs no maintenance");

        assertUnchanged(helper, level, before, origin, "Create indicator and status queries");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void createMachinesDeclareParcelWorksByRoleReadOnly(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 2, 2));
        clearItems(level, origin);
        BlockPos drill = origin;
        BlockPos saw = origin.east();
        BlockPos harvester = origin.offset(2, 0, 0);
        BlockPos plough = origin.offset(3, 0, 0);
        level.setBlockAndUpdate(drill,
            create("mechanical_drill").setValue(BlockStateProperties.FACING, Direction.NORTH));
        level.setBlockAndUpdate(saw, create("mechanical_saw"));
        level.setBlockAndUpdate(harvester, create("mechanical_harvester"));
        level.setBlockAndUpdate(plough, create("mechanical_plough"));
        helper.assertValueEqual(
            BuiltInRegistries.BLOCK.getKey(level.getBlockState(saw).getBlock()).toString(), "create:mechanical_saw",
            "the real mechanical saw block is placed");
        helper.assertValueEqual(
            BuiltInRegistries.BLOCK.getKey(level.getBlockState(harvester).getBlock()).toString(),
            "create:mechanical_harvester", "the real mechanical harvester block is placed");
        helper.assertValueEqual(
            BuiltInRegistries.BLOCK.getKey(level.getBlockState(plough).getBlock()).toString(),
            "create:mechanical_plough", "the real mechanical plough block is placed");

        Map<BlockPos, BlockState> before = new LinkedHashMap<>();
        for (BlockPos pos : List.of(drill, saw, harvester, plough)) {
            before.put(pos, level.getBlockState(pos));
        }
        Set<BlockPos> mineCells = Set.of(drill);
        Set<BlockPos> fellCells = Set.of(saw);
        Set<BlockPos> harvestCells = Set.of(harvester);
        Set<BlockPos> tillCells = Set.of(plough);
        Parcel mineFace = parcel("mine", ParcelRoles.MINE_FACE, mineCells);
        Parcel forestStand = parcel("stand", ParcelRoles.FOREST_STAND, fellCells);
        Parcel cropPlot = parcel("plot", ParcelRoles.CROP_PLOT, harvestCells);
        Parcel fallow = parcel("fallow", ParcelRoles.FALLOW, tillCells);

        helper.assertValueEqual(Machines.works(level, mineCells, mineFace), Set.of(MachineWork.MINE),
            "a drill on a mine face declares mining");
        helper.assertTrue(Machines.canPerform(level, mineCells, mineFace, MachineWork.MINE), "mining is possible");
        helper.assertFalse(Machines.canPerform(level, mineCells,
            parcel("plot", ParcelRoles.CROP_PLOT, mineCells), MachineWork.MINE),
            "a drill on a crop plot does not declare mining");

        helper.assertValueEqual(Machines.works(level, fellCells, forestStand), Set.of(MachineWork.FELL),
            "a saw on a forest stand declares felling");
        helper.assertFalse(Machines.canPerform(level, fellCells,
            parcel("mine", ParcelRoles.MINE_FACE, fellCells), MachineWork.FELL),
            "a saw on a mine face does not declare felling");

        helper.assertValueEqual(Machines.works(level, harvestCells, cropPlot), Set.of(MachineWork.HARVEST),
            "a harvester on a crop plot declares harvesting");
        helper.assertFalse(Machines.canPerform(level, harvestCells, fallow, MachineWork.HARVEST),
            "a harvester on fallow land does not declare harvesting");

        helper.assertValueEqual(Machines.works(level, tillCells, cropPlot), Set.of(MachineWork.TILL),
            "a plough on a crop plot declares tilling");
        helper.assertValueEqual(Machines.works(level, tillCells, fallow), Set.of(MachineWork.TILL),
            "a plough on fallow land declares tilling");
        helper.assertFalse(Machines.canPerform(level, tillCells,
            parcel("stand", ParcelRoles.FOREST_STAND, tillCells), MachineWork.TILL),
            "a plough on a forest stand does not declare tilling");

        Set<BlockPos> all = Set.of(drill, saw, harvester, plough);
        MachineIndicators indicators = Machines.indicators(level, all);
        assertClose(helper, 0.0D, indicators.power(), "the four machines share no power source");
        assertClose(helper, 4.0D, indicators.actuators(), "all four Create machines are actuators");
        helper.assertTrue(indicators.workArea() > 0.0D, "the facing machines expose a work area");

        MachineStatus status = Machines.status(level, mineCells, mineFace);
        helper.assertValueEqual(status.capabilities(), Set.of(MachineWork.MINE),
            "the Create status names the works for the parcel");
        helper.assertFalse(status.maintenanceDue(), "unpowered farm and mining parts need no maintenance");

        assertUnchanged(helper, level, before, origin, "Create work queries");
        helper.succeed();
    }
}
