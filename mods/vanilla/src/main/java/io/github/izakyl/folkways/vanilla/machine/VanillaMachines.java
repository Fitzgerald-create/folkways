package io.github.izakyl.folkways.vanilla.machine;

import io.github.izakyl.folkways.core.machine.api.MachineIndicators;
import io.github.izakyl.folkways.core.machine.api.MachineRule;
import io.github.izakyl.folkways.core.machine.api.MachineRules;
import io.github.izakyl.folkways.core.machine.api.MachineStatus;
import io.github.izakyl.folkways.core.machine.api.Machines;
import io.github.izakyl.folkways.core.machine.api.WorkProvider;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * Vanilla base mechanisms as machine indicators: the power, transmission and actuator blocks a data pack tags under
 * {@code folkways_vanilla:building/mechanical} contribute low-weight readings, and a work area is read from the cells
 * an actuator faces (or a hopper reaches into). No Create class is named here, so this provider works without it.
 */
public final class VanillaMachines implements WorkProvider {

    public static final ResourceLocation ID =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "vanilla");

    public static final TagKey<Block> MECHANICAL_TAG = tag("building/mechanical");
    public static final TagKey<Block> POWER_TAG = tag("building/mechanical/power");
    public static final TagKey<Block> TRANSMISSION_TAG = tag("building/mechanical/transmission");
    public static final TagKey<Block> ACTUATORS_TAG = tag("building/mechanical/actuators");

    private record Scan(int power, int transmission, int actuators, int workArea) {
    }

    public static void install() {
        Machines.register(new VanillaMachines());
    }

    private static TagKey<Block> tag(String path) {
        return TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("folkways_vanilla", path));
    }

    @Override
    public ResourceLocation id() {
        return ID;
    }

    @Override
    public MachineStatus status(ServerLevel level, Collection<BlockPos> cells) {
        MachineIndicators indicators = indicators(level, cells);
        return new MachineStatus(Set.of(), indicators.power(), indicators.power(), List.of(), List.of());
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
        Set<BlockPos> workArea = new HashSet<>();
        for (BlockPos pos : cells) {
            if (!level.isLoaded(pos)) {
                continue;
            }
            BlockState state = level.getBlockState(pos);
            if (state.is(POWER_TAG)) {
                power++;
            }
            if (state.is(TRANSMISSION_TAG)) {
                transmission++;
                if (state.getBlock() instanceof HopperBlock) {
                    addWorkCell(level, pos.above(), workArea);
                }
            }
            if (state.is(ACTUATORS_TAG)) {
                actuators++;
                addActuatorWork(level, pos, state, reach, workArea);
            }
        }
        return new Scan(power, transmission, actuators, workArea.size());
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
