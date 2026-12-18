package io.github.izakyl.folkways.core.quality.api;

import java.util.Objects;

/**
 * The pen premium-feed guarantee: when every unit of feed a pen actually used on the day was premium feed, the
 * pen's animal main output is premium outright. It bypasses the facility premium chance and the usual item
 * eligibility tag, since the guarantee is a deterministic consequence of the feed rather than a random roll.
 * Mixing ordinary feed, drawing no feed or running out ends the guarantee; ordinary feed never activates it.
 * The rule only changes the quality of that pen's main output: it adds no units, no extra drops and does not
 * reach other pens.
 */
public final class QualityFeedRule {

    private static final QualityFeedRule INACTIVE = new QualityFeedRule(false);
    private static final QualityFeedRule ACTIVE = new QualityFeedRule(true);

    private final boolean guaranteed;

    private QualityFeedRule(boolean guaranteed) {
        this.guaranteed = guaranteed;
    }

    /** The rule for a pen whose settled feed record says whether every used unit was premium feed. */
    public static QualityFeedRule of(boolean allFeedPremium) {
        return allFeedPremium ? ACTIVE : INACTIVE;
    }

    /** The rule for a pen without an active guarantee. */
    public static QualityFeedRule inactive() {
        return INACTIVE;
    }

    /** Whether the pen's animal main output is guaranteed premium. */
    public boolean active() {
        return guaranteed;
    }

    /** The quality the guarantee writes on animal output. */
    public QualityId qualityId() {
        return QualityDefinitions.PREMIUM_ID;
    }

    /**
     * The quality roll for a pen's animal main output. While the guarantee is active every unit comes out premium
     * without drawing from the random source; otherwise the facility chance roll is returned unchanged.
     */
    public QualityRoll roll(QualityRoll chanceRoll) {
        Objects.requireNonNull(chanceRoll, "chanceRoll");
        return guaranteed ? QualityRoll.of(1.0D, item -> true) : chanceRoll;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof QualityFeedRule rule && rule.guaranteed == guaranteed;
    }

    @Override
    public int hashCode() {
        return Boolean.hashCode(guaranteed);
    }

    @Override
    public String toString() {
        return guaranteed ? "QualityFeedRule[active]" : "QualityFeedRule[inactive]";
    }
}
