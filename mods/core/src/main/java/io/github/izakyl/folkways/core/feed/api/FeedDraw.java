package io.github.izakyl.folkways.core.feed.api;

/** Feed units drawn from a store, split into the units that count as premium. */
public record FeedDraw(long total, long premium) {

    public static final FeedDraw EMPTY = new FeedDraw(0L, 0L);

    public FeedDraw {
        if (total < 0L || premium < 0L || premium > total) {
            throw new IllegalArgumentException("feed draw counts must be non-negative and premium at most total");
        }
    }

    public static FeedDraw ordinary(long total) {
        return total <= 0L ? EMPTY : new FeedDraw(total, 0L);
    }

    public boolean isEmpty() {
        return total == 0L;
    }

    public long ordinaryCount() {
        return total - premium;
    }

    /** Premium only when something was drawn and every drawn unit is premium. */
    public FeedQuality quality() {
        return total > 0L && premium >= total ? FeedQuality.PREMIUM : FeedQuality.ORDINARY;
    }
}
