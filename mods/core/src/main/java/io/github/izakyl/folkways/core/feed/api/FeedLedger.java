package io.github.izakyl.folkways.core.feed.api;

import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.base.persist.Writer;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

/** One pen's settled feed record for one game day. */
public record FeedLedger(long day, ResourceLocation animal, int heads, int grazingCells, double dailyDemand,
                         double deliveryCoefficient, double grazingSupply, int deliveryRequired, int delivered,
                         double intake, double fedRatio, FeedQuality quality) {

    public static final double EPSILON = 1.0E-9D;

    public record Demand(double dailyDemand, double deliveryCoefficient, double grazingSupply,
                         int deliveryRequired) {
    }

    public FeedLedger(long day, ResourceLocation animal, int heads, int grazingCells, double dailyDemand,
            double deliveryCoefficient, double grazingSupply, int deliveryRequired, int delivered,
            double intake, double fedRatio) {
        this(day, animal, heads, grazingCells, dailyDemand, deliveryCoefficient, grazingSupply, deliveryRequired,
            delivered, intake, fedRatio, FeedQuality.ORDINARY);
    }

    public FeedLedger {
        Objects.requireNonNull(animal, "animal");
        Objects.requireNonNull(quality, "quality");
        if (heads < 0 || grazingCells < 0 || deliveryRequired < 0 || delivered < 0) {
            throw new IllegalArgumentException("feed ledger counts must not be negative");
        }
        if (!Double.isFinite(dailyDemand) || dailyDemand < 0.0D
                || !Double.isFinite(deliveryCoefficient) || deliveryCoefficient < 0.0D || deliveryCoefficient > 1.0D
                || !Double.isFinite(grazingSupply) || grazingSupply < 0.0D
                || !Double.isFinite(intake) || intake < 0.0D
                || !Double.isFinite(fedRatio) || fedRatio < 0.0D || fedRatio > 1.0D) {
            throw new IllegalArgumentException("feed ledger amounts must be finite and in range");
        }
    }

    public boolean fed() {
        return fedRatio >= 1.0D - EPSILON;
    }

    public double shortfall() {
        return Math.max(0.0D, dailyDemand - intake);
    }

    public double outputFactor(FeedConfig config) {
        return fed() ? 1.0D : config.outputFactor(fedRatio);
    }

    /** The grazing share of the day's demand: what the pen wants from its grazing parcels each day. */
    public double grazingDemand() {
        return dailyDemand * (1.0D - deliveryCoefficient);
    }

    /** The demand and source split assuming grazing has all the forage it wants. */
    public static Demand demand(DietProfile diet, int heads, int grazingCells, FeedConfig config) {
        return demand(diet, heads, grazingCells, config, Double.POSITIVE_INFINITY);
    }

    /**
     * The demand and source split before any feed is drawn from facility storage. Grazing comes first: it supplies
     * at most its area share {@code dailyDemand × (1 − coefficient)} and at most the forage on hand, and the facility
     * delivery requirement is whatever the daily demand still lacks.
     */
    public static Demand demand(DietProfile diet, int heads, int grazingCells, FeedConfig config, double forage) {
        int count = Math.max(0, heads);
        double total = count * diet.dailyDemand();
        double coefficient = count == 0 ? 1.0D : config.deliveryCoefficient(grazingCells, count);
        double share = total * (1.0D - coefficient);
        double onHand = Double.isNaN(forage) ? 0.0D : Math.max(0.0D, forage);
        double grazing = Math.min(share, onHand);
        int required = (int) Math.ceil(Math.max(0.0D, total - grazing) - EPSILON);
        return new Demand(total, coefficient, grazing, Math.max(0, required));
    }

    /** Settles one game day from the feed actually drawn, without ever taking more than the delivery requirement. */
    public static FeedLedger settle(long day, ResourceLocation animal, int heads, int grazingCells,
                                    DietProfile diet, FeedConfig config, int delivered) {
        return settle(day, animal, heads, grazingCells, diet, config, FeedDraw.ordinary(delivered));
    }

    /**
     * Settles one game day from the feed actually drawn through the facility feed point. The recorded quality is
     * premium only when positive delivery was drawn and every drawn unit was premium feed.
     */
    public static FeedLedger settle(long day, ResourceLocation animal, int heads, int grazingCells,
                                    DietProfile diet, FeedConfig config, FeedDraw drawn) {
        return settle(day, animal, heads, grazingCells, diet, config, drawn, Double.POSITIVE_INFINITY);
    }

    /**
     * Settles one game day with the forage on hand limiting how much of its grazing share the pen actually grazes.
     * Whatever grazing cannot cover is asked of the facility feed point, and nothing ever goes negative.
     */
    public static FeedLedger settle(long day, ResourceLocation animal, int heads, int grazingCells,
                                    DietProfile diet, FeedConfig config, FeedDraw drawn, double forage) {
        Objects.requireNonNull(drawn, "drawn");
        Demand demand = demand(diet, heads, grazingCells, config, forage);
        int taken = (int) Math.clamp(drawn.total(), 0L, (long) demand.deliveryRequired());
        double intake = Math.min(demand.dailyDemand(), demand.grazingSupply() + taken);
        double ratio = demand.dailyDemand() <= EPSILON ? 1.0D
            : Math.clamp(intake / demand.dailyDemand(), 0.0D, 1.0D);
        FeedQuality used = taken > 0 && drawn.quality() == FeedQuality.PREMIUM
            ? FeedQuality.PREMIUM : FeedQuality.ORDINARY;
        return new FeedLedger(day, animal, Math.max(0, heads), Math.max(0, grazingCells), demand.dailyDemand(),
            demand.deliveryCoefficient(), demand.grazingSupply(), demand.deliveryRequired(), taken, intake, ratio,
            used);
    }

    public CompoundTag save() {
        return Writer.of()
            .longValue("day", day)
            .id("animal", animal)
            .integer("heads", heads)
            .integer("grazing_cells", grazingCells)
            .doubleValue("demand", dailyDemand)
            .doubleValue("coefficient", deliveryCoefficient)
            .doubleValue("grazing", grazingSupply)
            .integer("required", deliveryRequired)
            .integer("delivered", delivered)
            .doubleValue("intake", intake)
            .doubleValue("fed_ratio", fedRatio)
            .string("quality", quality.serialized())
            .tag();
    }

    public static Optional<FeedLedger> load(Reader reader) {
        Optional<Long> day = reader.longValue("day");
        Optional<ResourceLocation> animal = reader.id("animal");
        Optional<Integer> heads = reader.integer("heads");
        Optional<Integer> grazing = reader.integer("grazing_cells");
        Optional<Double> demand = reader.doubleValue("demand");
        Optional<Double> coefficient = reader.doubleValue("coefficient");
        Optional<Double> supply = reader.doubleValue("grazing");
        Optional<Integer> required = reader.integer("required");
        Optional<Integer> delivered = reader.integer("delivered");
        Optional<Double> intake = reader.doubleValue("intake");
        Optional<Double> ratio = reader.doubleValue("fed_ratio");
        Optional<FeedQuality> quality = reader.string("quality").flatMap(FeedQuality::parse);
        if (day.isEmpty() || animal.isEmpty() || heads.isEmpty() || grazing.isEmpty() || demand.isEmpty()
                || coefficient.isEmpty() || supply.isEmpty() || required.isEmpty() || delivered.isEmpty()
                || intake.isEmpty() || ratio.isEmpty() || quality.isEmpty()) {
            return Optional.empty();
        }
        try {
            return Optional.of(new FeedLedger(day.get(), animal.get(), heads.get(), grazing.get(), demand.get(),
                coefficient.get(), supply.get(), required.get(), delivered.get(), intake.get(), ratio.get(),
                quality.get()));
        } catch (IllegalArgumentException invalid) {
            return Optional.empty();
        }
    }
}
