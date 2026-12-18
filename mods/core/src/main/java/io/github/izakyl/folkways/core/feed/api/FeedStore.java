package io.github.izakyl.folkways.core.feed.api;

/** A facility-owned supply the ledger may draw feed from. */
public interface FeedStore {

    long count(DietProfile diet);

    /** Draws up to {@code wanted} matching feed items; never returns more than available or moves negative stock. */
    long take(DietProfile diet, long wanted);

    /** Draws matching feed and reports how many of the drawn units count as premium. */
    default FeedDraw draw(DietProfile diet, long wanted) {
        long taken = Math.max(0L, take(diet, wanted));
        return taken <= 0L ? FeedDraw.EMPTY : FeedDraw.ordinary(taken);
    }
}
