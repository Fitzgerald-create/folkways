package io.github.izakyl.folkways.core.runtime;

import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.colony.internal.ColonyData;
import io.github.izakyl.folkways.core.plan.internal.Diagnosis;
import io.github.izakyl.folkways.core.resident.api.Body;
import io.github.izakyl.folkways.core.schedule.api.ScheduleGate;
import io.github.izakyl.folkways.core.travel.internal.ColonyWays;
import io.github.izakyl.folkways.core.work.api.Node;
import io.github.izakyl.folkways.core.work.api.Placement;
import java.util.List;
import net.minecraft.server.level.ServerLevel;

/** Explicit simulation for integration tests: the normal server hook skips labour in GameTestServer. */
public final class LaborFixture implements AutoCloseable {

    private final ColonyData colony;
    private final ServerLevel level;
    private ColonyLabor labor;

    public LaborFixture(Colony colony, ServerLevel level) {
        this.colony = ColonyData.find(level.getServer(), colony.id()).orElseThrow();
        this.level = level;
        labor = new ColonyLabor(this.colony, level.dimension());
    }

    public void tick() {
        unclocked(colony.works(), level, () -> {
            ColonyWays.advance(colony, level);
            // Relocating a colony closes its labor listener. Rebuild it as the server hook does.
            labor = labor.reconcile();
            labor.run(level, Lanes.INLINE);
        });
    }

    /**
     * Runs a piece of labour with this colony's day clock switched off. A schedule is read against a day clock,
     * and a simulation that is about labour itself rather than about the hour it runs at would otherwise be gated
     * by a slot it never asked for. The answer is held for this colony alone, so no other colony in the world,
     * on any thread, reads it; and it is handed back before this returns.
     */
    public static void unclocked(Colony colony, ServerLevel level, Runnable body) {
        Boolean was = ScheduleGate.forcedCycles(colony);
        ScheduleGate.forceCycles(colony, false);
        try {
            body.run();
        } finally {
            ScheduleGate.forceCycles(colony, was);
        }
    }

    /** One labour pass with this colony's day clock switched off, for a caller whose labour is not a final local. */
    public static void runUnclocked(Colony colony, ServerLevel level, ColonyLabor labor, Lanes lanes) {
        unclocked(colony, level, () -> labor.run(level, lanes));
    }

    // Why the last plan left work unassigned or short.
    public Diagnosis diagnosis() {
        return labor.diagnosis();
    }

    public LaborCensus census() {
        return labor.census(level);
    }

    public List<Node> route(Body body) {
        return labor.hands(body, Placement.NOWHERE).route();
    }

    public void close() {
        labor.close();
        ColonyWays.forget(colony.colonyId(), level.dimension());
    }
}
