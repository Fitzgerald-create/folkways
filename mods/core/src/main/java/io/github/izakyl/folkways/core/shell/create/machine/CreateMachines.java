package io.github.izakyl.folkways.core.shell.create.machine;

import com.simibubi.create.content.contraptions.actors.harvester.HarvesterBlock;
import com.simibubi.create.content.contraptions.actors.plough.PloughBlock;
import com.simibubi.create.content.contraptions.bearing.ClockworkBearingBlock;
import com.simibubi.create.content.contraptions.bearing.MechanicalBearingBlock;
import com.simibubi.create.content.contraptions.bearing.WindmillBearingBlock;
import com.simibubi.create.content.contraptions.elevator.ElevatorPulleyBlock;
import com.simibubi.create.content.contraptions.gantry.GantryCarriageBlock;
import com.simibubi.create.content.contraptions.piston.MechanicalPistonBlock;
import com.simibubi.create.content.contraptions.pulley.PulleyBlock;
import com.simibubi.create.content.decoration.girder.GirderEncasedShaftBlock;
import com.simibubi.create.content.fluids.pump.PumpBlock;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.kinetics.belt.BeltBlock;
import com.simibubi.create.content.kinetics.chainConveyor.ChainConveyorBlock;
import com.simibubi.create.content.kinetics.chainDrive.ChainDriveBlock;
import com.simibubi.create.content.kinetics.crank.HandCrankBlock;
import com.simibubi.create.content.kinetics.crank.ValveHandleBlock;
import com.simibubi.create.content.kinetics.crusher.CrushingWheelBlock;
import com.simibubi.create.content.kinetics.deployer.DeployerBlock;
import com.simibubi.create.content.kinetics.drill.DrillBlock;
import com.simibubi.create.content.kinetics.fan.EncasedFanBlock;
import com.simibubi.create.content.kinetics.gearbox.GearboxBlock;
import com.simibubi.create.content.kinetics.mechanicalArm.ArmBlock;
import com.simibubi.create.content.kinetics.millstone.MillstoneBlock;
import com.simibubi.create.content.kinetics.mixer.MechanicalMixerBlock;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlock;
import com.simibubi.create.content.kinetics.press.MechanicalPressBlock;
import com.simibubi.create.content.kinetics.saw.SawBlock;
import com.simibubi.create.content.kinetics.simpleRelays.CogWheelBlock;
import com.simibubi.create.content.kinetics.simpleRelays.ShaftBlock;
import com.simibubi.create.content.kinetics.simpleRelays.encased.EncasedCogwheelBlock;
import com.simibubi.create.content.kinetics.simpleRelays.encased.EncasedShaftBlock;
import com.simibubi.create.content.kinetics.steamEngine.PoweredShaftBlock;
import com.simibubi.create.content.kinetics.steamEngine.SteamEngineBlock;
import com.simibubi.create.content.kinetics.transmission.ClutchBlock;
import com.simibubi.create.content.kinetics.transmission.GearshiftBlock;
import com.simibubi.create.content.kinetics.transmission.sequencer.SequencedGearshiftBlock;
import com.simibubi.create.content.kinetics.waterwheel.LargeWaterWheelBlock;
import com.simibubi.create.content.kinetics.waterwheel.WaterWheelBlock;
import io.github.izakyl.folkways.core.machine.api.MachineIndicators;
import io.github.izakyl.folkways.core.machine.api.MachineRule;
import io.github.izakyl.folkways.core.machine.api.MachineRules;
import io.github.izakyl.folkways.core.machine.api.MachineStatus;
import io.github.izakyl.folkways.core.machine.api.MachineWork;
import io.github.izakyl.folkways.core.machine.api.Machines;
import io.github.izakyl.folkways.core.machine.api.Maintenance;
import io.github.izakyl.folkways.core.machine.api.WorkProvider;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * Create's optional M15 adapter: kinetic parts provide the power, transmission and actuator indicators with full
 * weight, and its farm and mining machines declare the parcel works they can complete. Everything Create-specific
 * lives here, behind the core machine API; no core building entry names a Create block.
 */
public final class CreateMachines implements WorkProvider {

    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("folkways_core", "create");
    public static final ResourceLocation OVERSTRESS = ResourceLocation.fromNamespaceAndPath("folkways_core", "overstress");

    private record Scan(int power, int transmission, int actuators, int workArea, int kinetic, int overstressed) {
    }

    public static void install() {
        Machines.register(new CreateMachines());
    }

    @Override
    public ResourceLocation id() {
        return ID;
    }

    @Override
    public Set<MachineWork> works(ServerLevel level, Collection<BlockPos> cells, Parcel parcel) {
        Set<MachineWork> found = new LinkedHashSet<>();
        ResourceLocation role = parcel.role();
        for (BlockPos pos : cells) {
            if (!level.isLoaded(pos)) {
                continue;
            }
            Block block = level.getBlockState(pos).getBlock();
            if (block instanceof DrillBlock && role.equals(ParcelRoles.MINE_FACE)) {
                found.add(MachineWork.MINE);
            } else if (block instanceof SawBlock && role.equals(ParcelRoles.FOREST_STAND)) {
                found.add(MachineWork.FELL);
            } else if (block instanceof HarvesterBlock && role.equals(ParcelRoles.CROP_PLOT)) {
                found.add(MachineWork.HARVEST);
            } else if (block instanceof PloughBlock
                    && (role.equals(ParcelRoles.CROP_PLOT) || role.equals(ParcelRoles.FALLOW))) {
                found.add(MachineWork.TILL);
            }
        }
        return found;
    }

    @Override
    public MachineStatus status(ServerLevel level, Collection<BlockPos> cells) {
        MachineRule rule = MachineRules.rule(ID);
        Scan scan = scan(level, cells, rule.workAreaReach());
        double power = scan.power() * rule.powerWeight();
        List<Maintenance> maintenance = scan.overstressed() > 0
            ? List.of(new Maintenance(OVERSTRESS, Math.max(0, scan.kinetic() - scan.overstressed()),
                scan.kinetic(), true))
            : List.of();
        return new MachineStatus(Set.of(), power, power, List.of(), maintenance);
    }

    @Override
    public MachineIndicators indicators(ServerLevel level, Collection<BlockPos> cells) {
        MachineRule rule = MachineRules.rule(ID);
        Scan scan = scan(level, cells, rule.workAreaReach());
        return new MachineIndicators(scan.power() * rule.powerWeight(),
            scan.transmission() * rule.transmissionWeight(), scan.actuators() * rule.actuatorWeight(),
            scan.workArea() * rule.workAreaWeight());
    }

    private static Scan scan(ServerLevel level, Collection<BlockPos> cells, int reach) {
        int power = 0;
        int transmission = 0;
        int actuators = 0;
        int kineticCount = 0;
        int overstressed = 0;
        Set<BlockPos> workArea = new HashSet<>();
        for (BlockPos pos : cells) {
            if (!level.isLoaded(pos)) {
                continue;
            }
            BlockState state = level.getBlockState(pos);
            Block block = state.getBlock();
            if (power(block, level, pos)) {
                power++;
            } else if (transmission(block)) {
                transmission++;
            } else if (actuator(block)) {
                actuators++;
                addActuatorWork(level, pos, state, reach, workArea);
            }
            BlockEntity entity = level.getBlockEntity(pos);
            if (entity instanceof KineticBlockEntity kinetic) {
                kineticCount++;
                if (kinetic.isOverStressed()) {
                    overstressed++;
                }
            }
        }
        return new Scan(power, transmission, actuators, workArea.size(), kineticCount, overstressed);
    }

    private static boolean power(Block block, ServerLevel level, BlockPos pos) {
        if (block instanceof CreativeMotorBlock || block instanceof WaterWheelBlock
                || block instanceof LargeWaterWheelBlock || block instanceof WindmillBearingBlock
                || block instanceof PoweredShaftBlock || block instanceof SteamEngineBlock
                || block instanceof HandCrankBlock || block instanceof ValveHandleBlock) {
            return true;
        }
        BlockEntity entity = level.getBlockEntity(pos);
        return entity instanceof KineticBlockEntity kinetic && kinetic.isSource();
    }

    private static boolean transmission(Block block) {
        return block instanceof ShaftBlock || block instanceof CogWheelBlock || block instanceof GearboxBlock
            || block instanceof EncasedShaftBlock || block instanceof EncasedCogwheelBlock
            || block instanceof GirderEncasedShaftBlock || block instanceof BeltBlock || block instanceof ChainDriveBlock
            || block instanceof ClutchBlock || block instanceof GearshiftBlock
            || block instanceof SequencedGearshiftBlock || block instanceof ChainConveyorBlock;
    }

    private static boolean actuator(Block block) {
        return block instanceof DrillBlock || block instanceof SawBlock || block instanceof HarvesterBlock
            || block instanceof PloughBlock || block instanceof MechanicalPistonBlock
            || block instanceof MechanicalBearingBlock || block instanceof ClockworkBearingBlock
            || block instanceof PulleyBlock || block instanceof ElevatorPulleyBlock
            || block instanceof GantryCarriageBlock || block instanceof MillstoneBlock
            || block instanceof MechanicalPressBlock || block instanceof MechanicalMixerBlock
            || block instanceof CrushingWheelBlock || block instanceof EncasedFanBlock || block instanceof PumpBlock
            || block instanceof DeployerBlock || block instanceof ArmBlock;
    }

    private static void addActuatorWork(ServerLevel level, BlockPos pos, BlockState state, int reach,
            Set<BlockPos> workArea) {
        Optional<Direction> facing = facingOf(state);
        if (facing.isPresent()) {
            for (int step = 1; step <= reach; step++) {
                addWorkCell(level, pos.relative(facing.get(), step), workArea);
            }
        } else if (reach > 0) {
            addWorkCell(level, pos, workArea);
        }
    }

    private static Optional<Direction> facingOf(BlockState state) {
        if (state.hasProperty(BlockStateProperties.FACING)) {
            return Optional.of(state.getValue(BlockStateProperties.FACING));
        }
        if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            return Optional.of(state.getValue(BlockStateProperties.HORIZONTAL_FACING));
        }
        return Optional.empty();
    }

    private static void addWorkCell(ServerLevel level, BlockPos pos, Set<BlockPos> workArea) {
        if (level.isLoaded(pos)) {
            workArea.add(pos.immutable());
        }
    }
}
