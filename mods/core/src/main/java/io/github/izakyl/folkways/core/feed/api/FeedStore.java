package io.github.izakyl.folkways.core.feed.api;

/** W16/W17 extension point: a facility-owned supply the ledger may draw feed from. */
public interface FeedStore {

    long count(DietProfile diet);

    /** Draws up to {@code wanted} matching feed items; never returns more than available or moves negative stock. */
    long take(DietProfile diet, long wanted);
}
