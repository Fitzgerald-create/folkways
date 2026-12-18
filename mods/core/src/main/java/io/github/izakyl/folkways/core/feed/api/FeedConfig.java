package io.github.izakyl.folkways.core.feed.api;

import java.util.List;
import java.util.Objects;

/** Data-driven grazing-to-delivery coefficient table, forage stock settings and shortage output floor. */
public record FeedConfig(List<Tier> tiers, double shortageOutputFloor, Forage forage) {

    public record Tier(double minGrazingCellsPerHead, double deliveryCoefficient) {

        public Tier {
            if (!Double.isFinite(minGrazingCellsPerHead) || minGrazingCellsPerHead < 0.0D) {
                throw new IllegalArgumentException("grazing threshold must be finite and non-negative");
            }
            if (!Double.isFinite(deliveryCoefficient) || deliveryCoefficient <= 0.0D
                    || deliveryCoefficient > 1.0D) {
                throw new IllegalArgumentException("delivery coefficient must be in (0, 1]");
            }
        }
    }

    /** Forage a single grazeable cell holds and how much of it grows back each game day. */
    public record Forage(double capacityPerCell, double regrowthPerCellPerDay) {

        public static final Forage DEFAULT = new Forage(1.0D, 0.5D);

        public Forage {
            if (!Double.isFinite(capacityPerCell) || capacityPerCell <= 0.0D) {
                throw new IllegalArgumentException("forage capacity per cell must be finite and positive");
            }
            if (!Double.isFinite(regrowthPerCellPerDay) || regrowthPerCellPerDay < 0.0D) {
                throw new IllegalArgumentException("forage regrowth per cell must be finite and non-negative");
            }
        }
    }

    public static final FeedConfig DEFAULT = new FeedConfig(
        List.of(new Tier(0.0D, 1.0D), new Tier(2.0D, 0.75D), new Tier(4.0D, 0.55D), new Tier(8.0D, 0.35D)),
        0.25D, Forage.DEFAULT);

    public FeedConfig(List<Tier> tiers, double shortageOutputFloor) {
        this(tiers, shortageOutputFloor, Forage.DEFAULT);
    }

    public FeedConfig {
        tiers = List.copyOf(Objects.requireNonNull(tiers, "tiers"));
        forage = Objects.requireNonNull(forage, "forage");
        if (tiers.isEmpty()) {
            throw new IllegalArgumentException("feed config needs at least one grazing tier");
        }
        if (tiers.getFirst().minGrazingCellsPerHead() > 1.0E-9D) {
            throw new IllegalArgumentException("feed config must cover no grazing with a tier at zero");
        }
        for (int index = 0; index < tiers.size(); index++) {
            Tier tier = tiers.get(index);
            if (index == 0) {
                continue;
            }
            Tier previous = tiers.get(index - 1);
            if (tier.minGrazingCellsPerHead() <= previous.minGrazingCellsPerHead()) {
                throw new IllegalArgumentException("grazing tiers must be strictly increasing");
            }
            if (tier.deliveryCoefficient() > previous.deliveryCoefficient() + 1.0E-9D) {
                throw new IllegalArgumentException("more grazing must not raise the delivery coefficient");
            }
        }
        if (!Double.isFinite(shortageOutputFloor) || shortageOutputFloor < 0.0D
                || shortageOutputFloor > 1.0D) {
            throw new IllegalArgumentException("shortage output floor must be in [0, 1]");
        }
    }

    public double deliveryCoefficient(double grazingCellsPerHead) {
        double ratio = Math.max(0.0D, grazingCellsPerHead);
        double chosen = tiers.getFirst().deliveryCoefficient();
        for (Tier tier : tiers) {
            if (ratio + 1.0E-9D >= tier.minGrazingCellsPerHead()) {
                chosen = tier.deliveryCoefficient();
            } else {
                break;
            }
        }
        return chosen;
    }

    public double deliveryCoefficient(int grazingCells, int heads) {
        return deliveryCoefficient(heads <= 0 ? 0.0D : (double) grazingCells / heads);
    }

    /** Full feed gives the stable base output; a shortfall scales it down to the configured floor. */
    public double outputFactor(double fedRatio) {
        double ratio = Double.isFinite(fedRatio) ? Math.clamp(fedRatio, 0.0D, 1.0D) : 0.0D;
        if (ratio >= 1.0D - 1.0E-9D) {
            return 1.0D;
        }
        return Math.clamp(shortageOutputFloor + (1.0D - shortageOutputFloor) * ratio, 0.0D, 1.0D);
    }
}
