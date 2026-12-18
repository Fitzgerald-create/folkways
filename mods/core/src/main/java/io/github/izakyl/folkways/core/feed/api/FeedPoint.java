package io.github.izakyl.folkways.core.feed.api;

import java.util.UUID;

/** W16 extension point: a place inside a facility that offers feed to a pen. No block is implemented in W15. */
public interface FeedPoint {

    UUID facility();

    FeedSource source();

    long available(FeedStore store, DietProfile diet);

    long draw(FeedStore store, DietProfile diet, long wanted);
}
