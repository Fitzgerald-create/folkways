package io.github.izakyl.folkways.core.feed.api;

import java.util.UUID;

/** Work that moves feed from a facility store through its feed point for a pen. */
public interface FeedTask {

    UUID facility();

    FeedSource source();

    /** How many feed units this task tries to move, before clamping to what the store holds. */
    long wanted();

    boolean ready(FeedStore store, DietProfile diet);

    FeedDraw run(FeedStore store, DietProfile diet);
}
