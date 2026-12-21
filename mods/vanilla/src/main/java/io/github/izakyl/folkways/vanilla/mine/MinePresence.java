package io.github.izakyl.folkways.vanilla.mine;

import io.github.izakyl.folkways.core.front.api.FacilityPanel;
import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.base.persist.Writer;
import io.github.izakyl.folkways.core.building.api.BuildingProfile;
import io.github.izakyl.folkways.core.building.api.BuildingProfiles;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Closing;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.colony.api.ColonyView;
import io.github.izakyl.folkways.core.colony.api.Sweep;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemory;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryEvent;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryKind;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryTone;
import io.github.izakyl.folkways.core.front.api.FacilityDetail;
import io.github.izakyl.folkways.core.front.api.HoldingKind;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.engine.colony.Residents;
import io.github.izakyl.folkways.core.output.api.OutputBatch;
import io.github.izakyl.folkways.core.output.api.OutputProfiles;
import io.github.izakyl.folkways.core.resident.api.Body;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import io.github.izakyl.folkways.vanilla.facility.FacilityMemoryCard;
import io.github.izakyl.folkways.vanilla.facility.FacilityMemoryContent;
import io.github.izakyl.folkways.vanilla.output.FacilityOutputs;
import io.github.izakyl.folkways.vanilla.processing.FacilityProcessing;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * The mine facility's colony presence: every mine zone runs an automatic production cycle when enough residents
 * stand near it and existing storage inside the zone can take the output. The cycle settles through M21 once, is
 * persisted, and never rewards individual block breaking or grants a dig-speed bonus.
 */
public final class MinePresence implements HoldingKind {

    private static final String TAG_CYCLES = "cycles";
    private static final String TAG_PROCESSING = "processing";

    public enum Status {
        READY,
        WAITING_ATTENDANCE,
        WAITING_STORAGE,
        NO_PROFILE
    }

    record Summary(ResourceLocation dimension, int grade, int cells, int attendance, int requiredAttendance,
            int stores, int cycleCount, long nextCycleAt, long lastAt, int lastUnits,
            Map<ResourceLocation, Integer> lastOutput, Status status) {
    }

    private final Colony colony;
    private final MinecraftServer server;
    private final Sweep sweep;
    private final MineCycles cycles;
    private final FacilityProcessing processing;
    private final MineStyles styles = new MineStyles();
    private final Map<UUID, Summary> summaries = new LinkedHashMap<>();
    private final Set<UUID> presentAtMine = new LinkedHashSet<>();

    MinePresence(Colony colony, MinecraftServer server) {
        this.colony = colony;
        this.server = server;
        this.sweep = new Sweep(colony, MineContent.ID, 100);
        Reader kept = Reader.of(colony.kept(MineContent.ID));
        this.cycles = kept.blob(TAG_CYCLES).map(MineCycles::load).orElseGet(MineCycles::new);
        this.processing = new FacilityProcessing(colony, MineContent.ID, MineContent.ID);
    }

    public void tick(MinecraftServer server) {
        sweep.tick(server, this::refresh, view -> List.of());
    }

    public void refresh(MinecraftServer server) {
        Set<UUID> present = new LinkedHashSet<>();
        Map<UUID, Summary> next = new LinkedHashMap<>();
        List<Body> bodies = Residents.of(colony, server);
        ColonyFront front = ColonyFront.of(colony);
        for (ColonyView view : colony.views(server)) {
            ServerLevel level = view.level();
            for (ZoneView zone : front.zonesIn(level)) {
                if (!zone.delegation().equals(MineContent.ID)) {
                    continue;
                }
                present.add(zone.id());
                Summary summary = advance(level, zone, bodies);
                next.put(zone.id(), summary);
            }
        }
        long now = server.overworld().getGameTime();
        for (UUID zone : List.copyOf(presentAtMine)) {
            if (!next.containsKey(zone)) {
                presentAtMine.remove(zone);
                FacilityMemory.activityStopped(colony, zone, MineContent.ID, now);
            }
        }
        for (Map.Entry<UUID, Summary> entry : next.entrySet()) {
            Summary one = entry.getValue();
            boolean active = one.status() != Status.NO_PROFILE && one.requiredAttendance() > 0
                && one.attendance() >= one.requiredAttendance();
            UUID zone = entry.getKey();
            if (active) {
                presentAtMine.add(zone);
                FacilityMemory.activityStarted(colony, zone, MineContent.ID, now);
            } else if (presentAtMine.remove(zone)) {
                FacilityMemory.activityStopped(colony, zone, MineContent.ID, now);
            }
        }
        styles.retain(present);
        cycles.retain(present);
        processing.retain(present);
        summaries.clear();
        summaries.putAll(next);
        keepState();
    }

    private Summary advance(ServerLevel level, ZoneView zone, List<Body> bodies) {
        Set<BlockPos> cells = zone.cells();
        List<BlockPos> stores = MineStore.positions(level, cells);
        MineStyles.Reading reading = styles.observe(level, zone, stores);
        BuildingProfile profile = reading != null ? reading.profile()
            : BuildingProfiles.of(MineContent.PROFILE).orElse(null);
        MineSettings settings = MineSettings.of(profile);
        int grade = reading != null ? reading.grade() : MineStyles.grade(level, zone);
        processing.advance(level, zone.id(), cells, grade, FacilityOutputs.MINE);
        String style = reading != null && reading.evaluation().style().status()
                == io.github.izakyl.folkways.core.building.api.BuildingEvaluation.AxisStatus.MATCHED
            ? reading.evaluation().style().matched().orElse(null) : null;
        int required = settings.attendanceFor(profile, style);
        int attendance = attendance(level, zone, bodies, settings.radius());
        MineCycles.Cycle cycle = cycles.of(zone.id());
        long now = level.getGameTime();
        Status status = Status.READY;
        if (reading == null || OutputProfiles.of(MineContent.PROFILE).isEmpty()) {
            status = Status.NO_PROFILE;
        } else if (now < cycle.nextAt()) {
            status = Status.READY;
        } else if (attendance < required) {
            status = Status.WAITING_ATTENDANCE;
        } else if (stores.isEmpty()) {
            status = Status.WAITING_STORAGE;
        } else {
            double sizeFactor = settings.sizeFactor(cells.size());
            long seed = zoom(zone.id(), cycle.count(), now);
            Optional<OutputBatch> settled = MineProduction.settle(zone.id(), grade, cycle.count(), sizeFactor,
                settings.maxUnits(), seed);
            if (settled.isEmpty()) {
                status = Status.NO_PROFILE;
            } else {
                OutputBatch batch = settled.get();
                if (batch.units().stream().anyMatch(OutputBatch.Unit::highTier)) {
                    FacilityMemory.report(colony, zone.id(), new FacilityMemoryEvent(FacilityMemoryKind.CUSTOM,
                        FacilityMemoryTone.POSITIVE, FacilityMemoryContent.MINE_OUTPUT, now, 1, 1, List.of(),
                        Optional.of(FacilityMemoryContent.RICH_VEIN)));
                }
                Map<ResourceLocation, Integer> delivered = new LinkedHashMap<>();
                int movedUnits = 0;
                Vec3 center = center(cells);
                for (ItemStack stack : batch.stacks()) {
                    if (stack.isEmpty()) {
                        continue;
                    }
                    ItemStack offered = stack.copy();
                    int before = offered.getCount();
                    MineStore.deposit(level, stores, offered);
                    int moved = before - offered.getCount();
                    if (moved > 0) {
                        ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(offered.getItem());
                        delivered.merge(itemId, moved, Integer::sum);
                        movedUnits += moved;
                    }
                    if (!offered.isEmpty()) {
                        drop(level, center, offered);
                    }
                }
                cycle = new MineCycles.Cycle(now + settings.interval(), cycle.count() + 1, now, movedUnits,
                    delivered);
                cycles.set(zone.id(), cycle);
            }
        }
        return new Summary(level.dimension().location(), grade, cells.size(), attendance, required, stores.size(),
            cycle.count(), cycle.nextAt(), cycle.lastAt(), cycle.lastUnits(), cycle.lastOutput(), status);
    }

    private static int attendance(ServerLevel level, ZoneView zone, List<Body> bodies, double radius) {
        if (bodies.isEmpty() || zone.cells().isEmpty()) {
            return 0;
        }
        Vec3 center = center(zone.cells());
        double limit = radius * radius;
        int count = 0;
        for (Body body : bodies) {
            if (body.mob().level() != level || !body.mob().isAlive()) {
                continue;
            }
            if (body.mob().position().distanceToSqr(center) <= limit) {
                count++;
            }
        }
        return count;
    }

    private static Vec3 center(Set<BlockPos> cells) {
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (BlockPos cell : cells) {
            minX = Math.min(minX, cell.getX());
            minY = Math.min(minY, cell.getY());
            minZ = Math.min(minZ, cell.getZ());
            maxX = Math.max(maxX, cell.getX());
            maxY = Math.max(maxY, cell.getY());
            maxZ = Math.max(maxZ, cell.getZ());
        }
        return new Vec3((minX + maxX + 1) / 2.0D, (minY + maxY + 1) / 2.0D, (minZ + maxZ + 1) / 2.0D);
    }

    private static long zoom(UUID zone, int cycle, long now) {
        long mixed = zone.getMostSignificantBits() * 1_000_003L ^ zone.getLeastSignificantBits();
        return mixed + cycle * 0x9E3779B97F4A7C15L + now;
    }

    private static void drop(ServerLevel level, Vec3 center, ItemStack stack) {
        ItemEntity item = new ItemEntity(level, center.x, center.y, center.z, stack);
        item.setDefaultPickUpDelay();
        level.addFreshEntity(item);
    }

    Summary summary(UUID zone) {
        return summaries.get(zone);
    }

    MineCycles.Cycle cycle(UUID zone) {
        return cycles.of(zone);
    }

    @Override
    public List<Line> lines(Held held, ColonyView view) {
        return held.zone().filter(zone -> zone.delegation().equals(MineContent.ID)).map(zone -> {
            ServerLevel level = view.level();
            List<Line> lines = new ArrayList<>(styles.lines(level, zone));
            Summary summary = summaries.get(zone.id());
            MineCycles.Cycle cycle = cycles.of(zone.id());
            int count = summary != null ? summary.cycleCount() : cycle.count();
            long nextAt = summary != null ? summary.nextCycleAt() : cycle.nextAt();
            long remaining = Math.max(0L, nextAt - level.getGameTime());
            lines.add(Line.text(Component.translatable("folkways.mine.card.cycle", count, remaining)));
            Map<ResourceLocation, Integer> lastOutput = summary != null ? summary.lastOutput() : cycle.lastOutput();
            if (lastOutput.isEmpty()) {
                lines.add(Line.text(Component.translatable("folkways.mine.card.last_output_none")));
            } else {
                lines.add(Line.text(Component.translatable("folkways.mine.card.last_output",
                    outputList(lastOutput))));
            }
            int attendance = summary != null ? summary.attendance() : 0;
            int required = summary != null ? summary.requiredAttendance() : 0;
            lines.add(Line.text(Component.translatable("folkways.mine.card.attendance", attendance, required)));
            int stores = summary != null ? summary.stores() : MineStore.positions(level, zone.cells()).size();
            lines.add(Line.text(Component.translatable("folkways.mine.card.storage", stores)));
            if (summary != null && summary.status() != Status.READY) {
                lines.add(Line.text(statusLine(summary)));
            }
            lines.addAll(processing.lines(zone.id()));
            FacilityMemoryCard.lines(held, view).ifPresent(lines::add);
            return List.copyOf(lines);
        }).orElseGet(List::of);
    }

    @Override
    public List<Line> panelLines(Held held, ColonyView view) {
        return held.zone().filter(zone -> zone.delegation().equals(MineContent.ID)).map(zone -> {
            List<Line> kept = new ArrayList<>(FacilityPanel.keep(lines(held, view), key ->
                FacilityPanel.cardKey("folkways.mine", key)
                    || key.startsWith("folkways.mine.card.status.")
                    || FacilityPanel.processingKey(key)));
            // Exactly one scenery line: this mine's own value; the surrounding and regional readings stay in its
            // hover and in the detail shell.
            kept.add(styles.scenery(view.level(), zone));
            return List.copyOf(kept);
        })
            .orElseGet(List::of);
    }

    @Override
    public FacilityDetail detail(Held held, ColonyView view) {
        return held.zone().filter(zone -> zone.delegation().equals(MineContent.ID))
            .map(zone -> styles.sceneryDetail(view.level(), zone))
            .orElse(FacilityDetail.EMPTY);
    }

    private static Component statusLine(Summary summary) {
        return switch (summary.status()) {
            case WAITING_ATTENDANCE -> Component.translatable("folkways.mine.card.status.attendance",
                summary.requiredAttendance());
            case WAITING_STORAGE -> Component.translatable("folkways.mine.card.status.storage");
            case NO_PROFILE -> Component.translatable("folkways.mine.card.status.profile");
            case READY -> Component.empty();
        };
    }

    private static Component outputList(Map<ResourceLocation, Integer> output) {
        List<Map.Entry<ResourceLocation, Integer>> ordered = new ArrayList<>(output.entrySet());
        ordered.sort(Comparator.<Map.Entry<ResourceLocation, Integer>>comparingInt(Map.Entry::getValue)
            .reversed().thenComparing(entry -> entry.getKey().toString()));
        MutableComponent joined = Component.empty();
        for (int index = 0; index < ordered.size(); index++) {
            if (index > 0) {
                joined.append(Component.translatable("folkways.mine.card.separator"));
            }
            Map.Entry<ResourceLocation, Integer> entry = ordered.get(index);
            var item = BuiltInRegistries.ITEM.getOptional(entry.getKey()).orElse(null);
            Component label = item == null ? Component.literal(entry.getKey().toString())
                : new ItemStack(item).getHoverName();
            joined.append(Component.translatable("folkways.mine.card.output_entry", label, entry.getValue()));
        }
        return joined;
    }

    public void closed(Closing why) {
        styles.close();
        summaries.clear();
        keepState();
    }

    private void keepState() {
        if (!cycles.changed() && !processing.changed()) {
            return;
        }
        Writer writer = Writer.of().blob(TAG_CYCLES, cycles.save())
            .blob(TAG_PROCESSING, processing.save());
        colony.keep(MineContent.ID, writer.tag());
        cycles.clearChanged();
        processing.clearChanged();
    }
}
