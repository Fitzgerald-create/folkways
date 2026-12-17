package io.github.izakyl.folkways.core.quality.api;

import io.github.izakyl.folkways.core.FolkwaysConfig;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;

/**
 * Rolls each output unit separately for the premium quality before delivery, for use on the server during
 * settlement. The chance comes from the level baseline plus {@link PremiumChanceModifier}s, resolved and
 * capped by {@link PremiumChance}; only items accepted by the eligibility rule (by default the
 * premium-eligible item tag) can come out premium. A 0% roll consumes no random numbers and leaves every
 * unit ordinary; a 100% roll makes every eligible unit premium without drawing either.
 */
public final class QualityRoll {

    private final QualityId quality;
    private final double chance;
    private final Predicate<Item> eligible;

    private QualityRoll(QualityId quality, double chance, Predicate<Item> eligible) {
        this.quality = Objects.requireNonNull(quality, "quality");
        if (!Double.isFinite(chance) || chance < 0.0D || chance > 1.0D) {
            throw new IllegalArgumentException("premium chance must be between 0 and 1: " + chance);
        }
        QualityDefinitions.required(quality);
        this.chance = chance;
        this.eligible = Objects.requireNonNull(eligible, "eligible");
    }

    /** A premium roll with the built-in premium quality and the premium-eligible item tag. */
    public static QualityRoll of(double chance) {
        return new QualityRoll(QualityDefinitions.PREMIUM_ID, chance, QualityRoll::tagEligible);
    }

    /** A premium roll with an explicit eligibility rule instead of the item tag. */
    public static QualityRoll of(double chance, Predicate<Item> eligible) {
        return new QualityRoll(QualityDefinitions.PREMIUM_ID, chance, eligible);
    }

    /** Resolves the chance for one settlement from the given settings and modifiers. */
    public static QualityRoll forSettlement(PremiumChance.Settings settings, PremiumChanceModifier.Context context,
            int level, List<PremiumChanceModifier> modifiers) {
        return of(PremiumChance.resolve(settings, level, modifiers, context));
    }

    /** Resolves the chance for one settlement from the server's quality config. */
    public static QualityRoll forFacility(PremiumChanceModifier.Context context, int level,
            List<PremiumChanceModifier> modifiers) {
        return forSettlement(FolkwaysConfig.premiumChanceSettings(), context, level, modifiers);
    }

    public QualityId qualityId() {
        return quality;
    }

    public double chance() {
        return chance;
    }

    public boolean eligible(Item item) {
        return eligible.test(Objects.requireNonNull(item, "item"));
    }

    /** Rolls one unit; the index is the unit's position in its batch, kept for callers' own bookkeeping. */
    public Optional<QualityId> roll(int index, Item item, RandomSource random) {
        Objects.requireNonNull(item, "item");
        Objects.requireNonNull(random, "random");
        if (chance <= 0.0D || !eligible.test(item)) {
            return Optional.empty();
        }
        if (chance >= 1.0D || random.nextDouble() < chance) {
            return Optional.of(quality);
        }
        return Optional.empty();
    }

    private static boolean tagEligible(Item item) {
        return item.getDefaultInstance().is(QualityTags.PREMIUM_ELIGIBLE);
    }
}
