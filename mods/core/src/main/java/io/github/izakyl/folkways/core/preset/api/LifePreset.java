package io.github.izakyl.folkways.core.preset.api;

import io.github.izakyl.folkways.core.FolkwaysConfig;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.resources.ResourceLocation;

/**
 * The three experience tiers a player picks between on the game settings page: quiet, life and bustling. A tier is
 * not a new system and holds no numbers of its own: it only says which value a group of already existing switches
 * and tunings takes when a data pack does not name that field itself, so every single field stays overridable by
 * {@code data/<namespace>/folkways/...} exactly as before.
 *
 * <p>The fields a tier decides are the street crowd layer's {@code base_density} and {@code scenery_weight}, the
 * shared metric {@code local_radius} and the two regional mood sources of {@code folkways/metric/mood.json}. A tier
 * never switches relationship friction, the Exclusive hook, resident topics or preferences on, and never depends on
 * Talk: those keep whatever their own data files say.
 *
 * <p>Choosing a tier re-reads the files the last data pack reload kept, so nothing is left behind: back on
 * {@link #QUIET} every field it decides is the quiet value again.
 */
public enum LifePreset {

    /** Nothing the tier decides is on: no street walker at all, no scenery or leisure mood source. */
    QUIET(0.0D, 0.0D, 0.0D, Mood.OFF, Mood.OFF),

    /**
     * The shipped tier. The street crowd layer carries a low, capped density that rounds to no walker on a bare
     * street and shows walkers beside scenery; the scenery and leisure mood sources are on at a small strength.
     */
    LIFE(0.4D, 100.0D, 16.0D, new Mood(true, 5.0D, 0.0D, 0.1D), new Mood(true, 3.0D, 0.0D, 0.1D)),

    /**
     * For showing a colony off or recording it. Every road segment carries a walker whatever scenery stands beside
     * it, up to the layer's own walker and segment budget, so it costs more to draw: pick {@link #LIFE} again to
     * drop straight back.
     */
    BUSTLING(1.0D, 100.0D, 16.0D, new Mood(true, 5.0D, 0.0D, 0.1D), new Mood(true, 3.0D, 0.0D, 0.1D));

    /** One regional mood source's tier value: the same four fields {@code mood.json} already carries. */
    public record Mood(boolean enabled, double strength, double indexMin, double indexMax) {

        /** The quiet value: switched off at zero strength over the whole 0-1 index range. */
        public static final Mood OFF = new Mood(false, 0.0D, 0.0D, 1.0D);
    }

    /** The tier a game that never chose one runs on. */
    public static final LifePreset DEFAULT = LIFE;

    private static final String NAMESPACE = "folkways_core";
    private static final List<Runnable> LISTENERS = new CopyOnWriteArrayList<>();

    private static volatile LifePreset selected = DEFAULT;

    private final double streetBaseDensity;
    private final double streetSceneryWeight;
    private final double metricLocalRadius;
    private final Mood sceneryMood;
    private final Mood leisureMood;

    LifePreset(double streetBaseDensity, double streetSceneryWeight, double metricLocalRadius, Mood sceneryMood,
            Mood leisureMood) {
        this.streetBaseDensity = streetBaseDensity;
        this.streetSceneryWeight = streetSceneryWeight;
        this.metricLocalRadius = metricLocalRadius;
        this.sceneryMood = sceneryMood;
        this.leisureMood = leisureMood;
    }

    /** The street crowd layer's {@code base_density} at this tier. */
    public double streetBaseDensity() {
        return streetBaseDensity;
    }

    /** The street crowd layer's {@code scenery_weight} at this tier. */
    public double streetSceneryWeight() {
        return streetSceneryWeight;
    }

    /** The shared metric {@code local_radius} at this tier. */
    public double metricLocalRadius() {
        return metricLocalRadius;
    }

    /** The regional scenery mood source at this tier. */
    public Mood sceneryMood() {
        return sceneryMood;
    }

    /** The regional leisure venue mood source at this tier. */
    public Mood leisureMood() {
        return leisureMood;
    }

    public ResourceLocation id() {
        return ResourceLocation.fromNamespaceAndPath(NAMESPACE, name().toLowerCase(java.util.Locale.ROOT));
    }

    public String translationKey() {
        return "folkways.settings.life_preset." + name().toLowerCase(java.util.Locale.ROOT);
    }

    public static Optional<LifePreset> of(ResourceLocation id) {
        Objects.requireNonNull(id, "id");
        if (!NAMESPACE.equals(id.getNamespace())) {
            return Optional.empty();
        }
        for (LifePreset preset : values()) {
            if (preset.id().getPath().equals(id.getPath())) {
                return Optional.of(preset);
            }
        }
        return Optional.empty();
    }

    /** The tier in force right now. */
    public static LifePreset current() {
        return selected;
    }

    /**
     * Chooses a tier for the whole game, saves it in the server config and tells everything that reads a tier's
     * values to read its files again.
     */
    public static void select(LifePreset preset) {
        Objects.requireNonNull(preset, "preset");
        if (preset == selected) {
            return;
        }
        selected = preset;
        FolkwaysConfig.setLifePreset(preset);
        LISTENERS.forEach(Runnable::run);
    }

    /** Takes the tier the loaded server config names, without writing it back. */
    public static void load(LifePreset preset) {
        Objects.requireNonNull(preset, "preset");
        if (preset == selected) {
            return;
        }
        selected = preset;
        LISTENERS.forEach(Runnable::run);
    }

    /** Tells one reader to read its files again whenever the tier changes. */
    public static void onChange(Runnable listener) {
        LISTENERS.add(Objects.requireNonNull(listener, "listener"));
    }
}
