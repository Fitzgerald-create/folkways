package io.github.izakyl.folkways.core.feed.api;

import java.util.UUID;

/** W16 extension point: work that moves feed from a facility store to its feed point. */
public interface FeedTask {

    UUID facility();

    FeedSource source();

    boolean ready(FeedStore store, DietProfile diet);

    long run(FeedStore store, DietProfile diet);
}
