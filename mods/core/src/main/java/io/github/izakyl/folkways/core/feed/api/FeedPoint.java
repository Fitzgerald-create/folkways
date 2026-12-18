package io.github.izakyl.folkways.core.feed.api;

import java.util.UUID;

/** A place inside a facility that offers the facility's stored feed to a pen. */
public interface FeedPoint {

    UUID facility();

    FeedSource source();

    long available(FeedStore store, DietProfile diet);

    FeedDraw draw(FeedStore store, DietProfile diet, long wanted);
}
