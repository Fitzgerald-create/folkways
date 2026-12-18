package io.github.izakyl.folkways.vanilla.pasture;

import io.github.izakyl.folkways.core.feed.api.DietProfile;
import io.github.izakyl.folkways.core.feed.api.FeedDraw;
import io.github.izakyl.folkways.core.feed.api.FeedPoint;
import io.github.izakyl.folkways.core.feed.api.FeedSource;
import io.github.izakyl.folkways.core.feed.api.FeedStore;
import io.github.izakyl.folkways.core.feed.api.FeedTask;
import java.util.Objects;
import java.util.UUID;

/** The facility's feeding work: draws the day's delivery requirement from its storage through its feed point. */
final class FacilityFeedTask implements FeedTask {

    private final UUID facility;
    private final FeedPoint point;
    private final long wanted;

    FacilityFeedTask(UUID facility, FeedPoint point, long wanted) {
        this.facility = Objects.requireNonNull(facility, "facility");
        this.point = Objects.requireNonNull(point, "point");
        this.wanted = Math.max(0L, wanted);
    }

    @Override
    public UUID facility() {
        return facility;
    }

    @Override
    public FeedSource source() {
        return FeedSource.FACILITY;
    }

    @Override
    public long wanted() {
        return wanted;
    }

    @Override
    public boolean ready(FeedStore store, DietProfile diet) {
        return wanted > 0L && point.available(store, diet) > 0L;
    }

    @Override
    public FeedDraw run(FeedStore store, DietProfile diet) {
        if (wanted <= 0L) {
            return FeedDraw.EMPTY;
        }
        return point.draw(store, diet, wanted);
    }
}
