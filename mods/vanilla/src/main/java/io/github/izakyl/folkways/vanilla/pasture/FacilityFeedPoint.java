package io.github.izakyl.folkways.vanilla.pasture;

import io.github.izakyl.folkways.core.feed.api.DietProfile;
import io.github.izakyl.folkways.core.feed.api.FeedDraw;
import io.github.izakyl.folkways.core.feed.api.FeedPoint;
import io.github.izakyl.folkways.core.feed.api.FeedSource;
import io.github.izakyl.folkways.core.feed.api.FeedStore;
import java.util.Objects;
import java.util.UUID;

/** A pasture's feed point over the existing storage blocks inside its zone. */
final class FacilityFeedPoint implements FeedPoint {

    private final UUID facility;

    FacilityFeedPoint(UUID facility) {
        this.facility = Objects.requireNonNull(facility, "facility");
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
    public long available(FeedStore store, DietProfile diet) {
        Objects.requireNonNull(store, "store");
        return store.count(diet);
    }

    @Override
    public FeedDraw draw(FeedStore store, DietProfile diet, long wanted) {
        Objects.requireNonNull(store, "store");
        return store.draw(diet, wanted);
    }
}
