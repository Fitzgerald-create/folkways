package io.github.izakyl.folkways.vanilla.forestry;

import io.github.izakyl.folkways.core.front.api.PastDay;
import io.github.izakyl.folkways.core.plan.api.Grown;
import io.github.izakyl.folkways.core.resident.api.RefusalKind;
import io.github.izakyl.folkways.core.work.api.Ending;
import io.github.izakyl.folkways.core.work.api.Node;
import io.github.izakyl.folkways.vanilla.farming.FarmRefusal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/** Tracks standing, busy and recently finished work of one forestry activity across every forestry zone. */
final class ForestryChores {

    @FunctionalInterface
    interface Maker {

        Node make(ForestryNode.Chore chore);
    }

    @FunctionalInterface
    interface Completion {

        void completed(ForestryNode.Chore chore);
    }

    private record Busy(ForestryJob job, Optional<UUID> facility, Consumer<RefusalKind> fail) {
    }

    private final String kind;
    private final Maker maker;
    private final Runnable changed;
    private final PastDay made;
    private final Completion completed;

    private volatile Set<BlockPos> allowed = Set.of();
    private volatile List<ForestryJob> standing = List.of();

    private final Map<BlockPos, Busy> busy = new ConcurrentHashMap<>();
    private final Set<BlockPos> spent = ConcurrentHashMap.newKeySet();

    ForestryChores(String kind, Maker maker, Runnable changed, PastDay made) {
        this(kind, maker, changed, made, chore -> { });
    }

    ForestryChores(String kind, Maker maker, Runnable changed, PastDay made, Completion completed) {
        this.kind = kind;
        this.maker = maker;
        this.changed = changed;
        this.made = made;
        this.completed = completed;
    }

    PastDay made() {
        return made;
    }

    void settle(List<ForestryJob> jobs, Set<BlockPos> cells) {
        this.allowed = Set.copyOf(cells);
        this.standing = List.copyOf(jobs);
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

    boolean permits(ForestryNode.Chore chore) {
        Set<BlockPos> current = allowed;
        return current == null || current.contains(chore.job().cell());
    }

    void goals(ServerLevel level, List<Grown> into) {
        busy.values().forEach(held -> {
            if (held.job().ground().in(level)) {
                into.add(Grown.of(maker.make(chore(held.job(), held.facility())))
                    .atFacility(held.job().zone()));
            }
        });
        for (ForestryJob job : standing) {
            if (busy.containsKey(job.key()) || spent.contains(job.key()) || !job.ground().in(level)) {
                continue;
            }
            into.add(Grown.of(maker.make(chore(job, Optional.of(job.zone())))).atFacility(job.zone()));
        }
    }

    boolean busyAt(BlockPos cell) {
        return busy.values().stream().anyMatch(work -> work.job().cell().equals(cell)
            || work.job().cells().contains(cell) || work.job().cells().contains(cell.above())
            || work.job().canopy().contains(cell));
    }

    int busyCells() {
        return busy.values().stream().mapToInt(work -> work.job().cells().size()).sum();
    }

    int standingCount() {
        return standing.size();
    }

    void planned(ForestryNode.Chore chore, Consumer<RefusalKind> fail) {
        busy.putIfAbsent(chore.job().key(), new Busy(chore.job(), chore.facility(), fail));
        changed.run();
    }

    void ended(ForestryNode.Chore chore, Ending how) {
        if (how instanceof Ending.Done) {
            spent.add(chore.job().key());
            completed.completed(chore);
        }
        busy.remove(chore.job().key());
        changed.run();
    }

    private ForestryNode.Chore chore(ForestryJob job, Optional<UUID> facility) {
        return new ForestryNode.Chore(idOf(job), job, this, facility);
    }

    private UUID idOf(ForestryJob job) {
        return UUID.nameUUIDFromBytes(("folkways_vanilla:forestry/" + kind + "/" + job.zone()
            + "/" + job.ground() + "/" + job.key()).getBytes(StandardCharsets.UTF_8));
    }
}
