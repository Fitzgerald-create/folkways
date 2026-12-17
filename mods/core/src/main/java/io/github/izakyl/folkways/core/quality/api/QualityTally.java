package io.github.izakyl.folkways.core.quality.api;

import java.util.Objects;

/** Counts the ordinary and premium units of one quality roll; the two counts add up to the batch total. */
public record QualityTally(int ordinary, int premium) {

    public static final QualityTally EMPTY = new QualityTally(0, 0);

    public QualityTally {
        if (ordinary < 0 || premium < 0) {
            throw new IllegalArgumentException("quality counts must not be negative: " + ordinary + ", " + premium);
        }
    }

    public int total() {
        return ordinary + premium;
    }

    public double premiumShare() {
        int total = total();
        return total == 0 ? 0.0D : (double) premium / total;
    }

    public QualityTally plus(QualityTally other) {
        Objects.requireNonNull(other, "other");
        return new QualityTally(ordinary + other.ordinary, premium + other.premium);
    }
}
