package io.github.izakyl.folkways.vanilla.farming;

import io.github.izakyl.folkways.core.plan.api.Grown;
import io.github.izakyl.folkways.core.resident.api.RefusalKind;
import io.github.izakyl.folkways.core.work.api.Ending;
import io.github.izakyl.folkways.core.work.api.Node;
import io.github.izakyl.folkways.core.front.api.PastDay;
import io.github.izakyl.folkways.core.world.api.Stances;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

final class FieldChores {

    @FunctionalInterface
    interface Maker {

        Node make(FarmNode.Chore chore);
    }

    private final String kind;
    private final Maker maker;
    private final Runnable changed;
    private final PastDay made;
    private final Function<BlockPos, Optional<UUID>> facilityOf;
    private final Consumer<FarmNode.Chore> completed;

    // A cell in the plan, as it was asked for: its work stands until that work ends, whatever the field says since.
    private record Busy(Crop crop, Job job, Optional<UUID> facility, Consumer<RefusalKind> fail) {
    }

    private volatile Crop crop;
    private volatile Set<BlockPos> allowed;


    private volatile List<Job> standing = List.of();

    private final Map<BlockPos, Busy> busy = new ConcurrentHashMap<>();
    private final Set<BlockPos> spent = ConcurrentHashMap.newKeySet();

    FieldChores(String kind, Maker maker, Runnable changed, PastDay made) {
        this(kind, maker, changed, made, cell -> Optional.empty(), chore -> { });
    }

    FieldChores(String kind, Maker maker, Runnable changed, PastDay made,
            Function<BlockPos, Optional<UUID>> facilityOf) {
        this(kind, maker, changed, made, facilityOf, chore -> { });
    }

    FieldChores(String kind, Maker maker, Runnable changed, PastDay made,
            Function<BlockPos, Optional<UUID>> facilityOf, Consumer<FarmNode.Chore> completed) {
        this.kind = kind;
        this.maker = maker;
        this.changed = changed;
        this.made = made;
        this.facilityOf = Objects.requireNonNull(facilityOf, "facilityOf");
        this.completed = Objects.requireNonNull(completed, "completed");
    }

    PastDay made() {
        return made;
    }

    void settle(Crop crop, List<Job> jobs, Set<BlockPos> allowed) {
        this.crop = crop;
        this.allowed = Set.copyOf(allowed);
        standing = List.copyOf(jobs);
        spent.clear();
        releaseDisallowed();
    }

    void close() {
        allowed = Set.of();
        standing = List.of();
        releaseDisallowed();
    }

    private void releaseDisallowed() {
        for (Busy work : List.copyOf(busy.values())) {
            if (!allowed.contains(work.job().cell())) {
                work.fail().accept(FarmRefusal.GROUND_TAKEN);
            }
        }
    }

    boolean permits(FarmNode.Chore chore) {
        Set<BlockPos> current = allowed;
        return current == null || current.contains(chore.job().cell());
    }

    // How many cells of one small patch of touching crops, furrows or seedbeds are handed to one resident at once.
    private static final int PATCH_CELLS = 8;

    // Every cell is its own work, done from wherever in reach of it the way there is easiest. Cells that touch and
    // belong to the same subarea go to the plan as one patch for one resident, so they are worked in one pass.
    void goals(ServerLevel level, List<Grown> into) {
        busy.values().forEach(held -> {
            if (held.job().ground().in(level)) {
                into.add(Grown.of(maker.make(chore(held.crop(), held.job(), held.facility()))));
            }
        });
        Crop growing = crop;
        List<Job> open = new ArrayList<>();
        for (Job job : standing) {
            if (busy.containsKey(job.key()) || spent.contains(job.key()) || !job.ground().in(level)) {
                continue;
            }
            open.add(job);
        }
        into.addAll(patches(growing, open));
    }

    private List<Grown> patches(Crop growing, List<Job> open) {
        List<Grown> patches = new ArrayList<>();
        Set<Job> taken = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Job seed : open) {
            if (!taken.add(seed)) {
                continue;
            }
            List<Job> members = new ArrayList<>();
            members.add(seed);
            // Standing room every member of the patch can be worked from, so one walk reaches them all.
            Set<WorldPos> shared = footingsOf(seed);
            while (members.size() < PATCH_CELLS) {
                Job next = null;
                Set<WorldPos> common = null;
                for (Job candidate : open) {
                    if (taken.contains(candidate) || !alike(seed, candidate)
                            || members.stream().noneMatch(member -> touching(member, candidate))) {
                        continue;
                    }
                    if (shared == null) {
                        next = candidate;
                        break;
                    }
                    Set<WorldPos> meet = meet(shared, candidate);
                    if (meet != null && !meet.isEmpty()) {
                        next = candidate;
                        common = meet;
                        break;
                    }
                }
                if (next == null) {
                    break;
                }
                taken.add(next);
                members.add(next);
                shared = common;
            }
            if (members.size() == 1) {
                patches.add(Grown.of(maker.make(chore(growing, seed))));
                continue;
            }
            Stances footing = shared == null ? null : Stances.of(shared).orElse(null);
            List<Node> nodes = new ArrayList<>(members.size());
            for (Job member : members) {
                nodes.add(maker.make(chore(growing, footing == null ? member : member.withFootings(footing))));
            }
            patches.add(new Grown(nodes, List.of()).byOneWorker());
        }
        return patches;
    }

    // Where a body may stand to work a job, or null when its work is not done from a set of cells.
    private static Set<WorldPos> footingsOf(Job job) {
        return job.footings() instanceof Stances.Cells cells ? new LinkedHashSet<>(cells.cells()) : null;
    }

    // The cells both patches can be worked from; null when the candidate has no set of footings to share.
    private static Set<WorldPos> meet(Set<WorldPos> shared, Job candidate) {
        Set<WorldPos> theirs = footingsOf(candidate);
        if (theirs == null) {
            return null;
        }
        Set<WorldPos> both = new LinkedHashSet<>(shared);
        both.retainAll(theirs);
        return both;
    }

    private static boolean alike(Job first, Job second) {
        return first.parcelRole().equals(second.parcelRole())
            && first.parcelId().equals(second.parcelId())
            && first.ground().sameRealm(second.ground());
    }

    private static boolean touching(Job first, Job second) {
        BlockPos mine = first.cell();
        BlockPos theirs = second.cell();
        int dx = Math.abs(mine.getX() - theirs.getX());
        int dz = Math.abs(mine.getZ() - theirs.getZ());
        return mine.getY() == theirs.getY() && dx <= 1 && dz <= 1 && dx + dz > 0;
    }

    boolean busyAt(BlockPos ground) {
        return busy.values().stream().anyMatch(work -> work.job().cell().equals(ground)
            || work.job().cells().contains(ground) || work.job().cells().contains(ground.above()));
    }

    int busyCells() {
        return busy.values().stream().mapToInt(work -> work.job().cells().size()).sum();
    }

    /** The jobs being worked right now, one per claimed cell, for the farm events' busy-subarea check. */
    List<Job> busyJobs() {
        return busy.values().stream().map(Busy::job).toList();
    }

    List<BlockPos> neighbors(Job origin, int extra) {
        java.util.LinkedHashSet<BlockPos> found = new java.util.LinkedHashSet<>(origin.cells());
        int added = 0;
        boolean changed;
        do {
            changed = false;
            for (Job candidate : standing) {
                if (added >= extra) { break; }
                if (busy.containsKey(candidate.key()) || found.containsAll(candidate.cells())) { continue; }
                if (candidate.cells().stream().anyMatch(at -> found.stream().anyMatch(old ->
                        Math.abs(at.getX() - old.getX()) + Math.abs(at.getZ() - old.getZ()) == 1
                        && at.getY() == old.getY()))) {
                    found.addAll(candidate.cells());
                    added++;
                    changed = true;
                }
            }
        } while (changed && added < extra);
        return List.copyOf(found);
    }

    void planned(FarmNode.Chore chore) {
        planned(chore, why -> { });
    }

    void planned(FarmNode.Chore chore, Consumer<RefusalKind> fail) {
        busy.putIfAbsent(chore.job().key(), new Busy(chore.crop(), chore.job(), chore.facility(), fail));
        changed.run();
    }

    void ended(FarmNode.Chore chore, Ending how) {
        if (how instanceof Ending.Done) {
            spent.add(chore.job().key());
            if ("harvest".equals(kind)) {
                completed.accept(chore);
            }
        }
        busy.remove(chore.job().key());
        changed.run();
    }

    private FarmNode.Chore chore(Crop growing, Job job) {
        return chore(growing, job, facilityOf.apply(job.cell()));
    }

    private FarmNode.Chore chore(Crop growing, Job job, Optional<UUID> facility) {
        return new FarmNode.Chore(idOf(growing, job), growing, job, this, facility);
    }

    private UUID idOf(Crop growing, Job job) {
        return UUID.nameUUIDFromBytes(("folkways_vanilla:farm/" + kind + "/"
            + growing.id() + "/" + growing.harvestMethod().map(HarvestMethods::idOf).orElse(HarvestMethods.PICK)
            + "/" + job.ground() + "/"
            + job.key()).getBytes(StandardCharsets.UTF_8));
    }
}
