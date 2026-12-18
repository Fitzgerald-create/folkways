package io.github.izakyl.folkways.vanilla.forestry.stand;

import com.mojang.serialization.Codec;
import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.base.persist.Writer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

/**
 * A forestry facility's management plan: harvest intensity, retention rate, target and retained species, harvest
 * method, regeneration method, replanting species/density and planting pattern. Stand parcels inherit the facility
 * plan; no parcel-level override exists. It holds no tree age, maturity, growth time or trunk diameter.
 */
public record StandPlan(int harvestIntensity, double retentionRate, Set<ResourceLocation> targetSpecies,
        Set<ResourceLocation> retainedSpecies, ForestryWork harvestMethod, ForestryWork regenerationMethod,
        Set<ResourceLocation> plantingSpecies, double plantingDensity, PlantingPattern plantingPattern) {

    public static final int FORMAT = 1;
    public static final int DEFAULT_INTENSITY = 50;
    public static final double DEFAULT_RETENTION = 0.5D;
    public static final double DEFAULT_PLANTING_DENSITY = 0.05D;
    public static final Codec<StandPlan> CODEC = CompoundTag.CODEC.xmap(StandPlan::load, StandPlan::save);

    public enum PlantingPattern {
        MONOCULTURE_ROWS("monoculture_rows"),
        STRIP_MIXED("strip_mixed"),
        GROUP_MIXED("group_mixed"),
        NATURAL("natural");

        private final String id;

        PlantingPattern(String id) {
            this.id = id;
        }

        public String id() {
            return id;
        }

        public static PlantingPattern parse(String raw) {
            if (raw != null) {
                for (PlantingPattern pattern : values()) {
                    if (pattern.id.equalsIgnoreCase(raw) || pattern.name().equalsIgnoreCase(raw)) {
                        return pattern;
                    }
                }
            }
            return MONOCULTURE_ROWS;
        }
    }

    public enum Preset {
        DEFAULT,
        ECONOMIC,
        SCENIC
    }

    public StandPlan {
        if (harvestIntensity < 0 || harvestIntensity > 100) {
            throw new IllegalArgumentException("harvest intensity must be between 0 and 100: " + harvestIntensity);
        }
        if (!Double.isFinite(retentionRate) || retentionRate < 0.0D || retentionRate > 1.0D) {
            throw new IllegalArgumentException("retention rate must be between 0 and 1: " + retentionRate);
        }
        if (!Double.isFinite(plantingDensity) || plantingDensity < 0.0D || plantingDensity > 1024.0D) {
            throw new IllegalArgumentException("planting density must be a non-negative finite number: "
                + plantingDensity);
        }
        Objects.requireNonNull(targetSpecies, "targetSpecies");
        Objects.requireNonNull(retainedSpecies, "retainedSpecies");
        Objects.requireNonNull(plantingSpecies, "plantingSpecies");
        Objects.requireNonNull(harvestMethod, "harvestMethod");
        Objects.requireNonNull(regenerationMethod, "regenerationMethod");
        Objects.requireNonNull(plantingPattern, "plantingPattern");
        if (harvestMethod.category() != ForestryWork.Category.HARVEST) {
            throw new IllegalArgumentException("harvest method must be a harvest work: " + harvestMethod.id());
        }
        if (regenerationMethod.category() != ForestryWork.Category.REGENERATION) {
            throw new IllegalArgumentException("regeneration method must be a regeneration work: "
                + regenerationMethod.id());
        }
        targetSpecies = copyIds(targetSpecies);
        retainedSpecies = copyIds(retainedSpecies);
        plantingSpecies = copyIds(plantingSpecies);
    }

    private static Set<ResourceLocation> copyIds(Collection<ResourceLocation> ids) {
        Set<ResourceLocation> copied = new LinkedHashSet<>();
        for (ResourceLocation id : ids) {
            copied.add(Objects.requireNonNull(id, "species id"));
        }
        return java.util.Collections.unmodifiableSet(copied);
    }

    public static StandPlan defaults() {
        return new StandPlan(DEFAULT_INTENSITY, DEFAULT_RETENTION, Set.of(), Set.of(),
            ForestryWork.defaultHarvestMethod(), ForestryWork.defaultRegenerationMethod(), Set.of(),
            DEFAULT_PLANTING_DENSITY, PlantingPattern.MONOCULTURE_ROWS);
    }

    public static StandPlan economic() {
        return new StandPlan(70, 0.4D, Set.of(), Set.of(), ForestryWork.THINNING, ForestryWork.PLANTING,
            Set.of(), 0.08D, PlantingPattern.MONOCULTURE_ROWS);
    }

    public static StandPlan scenic() {
        return new StandPlan(30, 0.65D, Set.of(), Set.of(), ForestryWork.SELECTION, ForestryWork.NATURAL,
            Set.of(), 0.02D, PlantingPattern.GROUP_MIXED);
    }

    public static StandPlan preset(Preset preset) {
        Objects.requireNonNull(preset, "preset");
        return switch (preset) {
            case DEFAULT -> defaults();
            case ECONOMIC -> economic();
            case SCENIC -> scenic();
        };
    }

    /** The first plan for a zone, seeded from the facility's W22 settings so existing controls keep working. */
    public static StandPlan fromSettings(ResourceLocation crop, int intensity, boolean renew) {
        StandPlan base = defaults().withIntensity(Math.clamp(intensity, 0, 100));
        if (crop != null) {
            base = base.withTargetSpecies(Set.of(crop));
        }
        if (!renew) {
            base = base.withRegenerationMethod(ForestryWork.NATURAL)
                .withPlantingPattern(PlantingPattern.NATURAL);
        }
        return base;
    }

    public StandPlan withIntensity(int intensity) {
        return new StandPlan(intensity, retentionRate, targetSpecies, retainedSpecies, harvestMethod,
            regenerationMethod, plantingSpecies, plantingDensity, plantingPattern);
    }

    public StandPlan withRetention(double retention) {
        return new StandPlan(harvestIntensity, retention, targetSpecies, retainedSpecies, harvestMethod,
            regenerationMethod, plantingSpecies, plantingDensity, plantingPattern);
    }

    public StandPlan withRetentionPercent(int percent) {
        return withRetention(Math.clamp(percent, 0, 100) / 100.0D);
    }

    public StandPlan withTargetSpecies(Collection<ResourceLocation> species) {
        return new StandPlan(harvestIntensity, retentionRate, Set.copyOf(species), retainedSpecies, harvestMethod,
            regenerationMethod, plantingSpecies, plantingDensity, plantingPattern);
    }

    public StandPlan withRetainedSpecies(Collection<ResourceLocation> species) {
        return new StandPlan(harvestIntensity, retentionRate, targetSpecies, Set.copyOf(species), harvestMethod,
            regenerationMethod, plantingSpecies, plantingDensity, plantingPattern);
    }

    public StandPlan withHarvestMethod(ForestryWork method) {
        return new StandPlan(harvestIntensity, retentionRate, targetSpecies, retainedSpecies, method,
            regenerationMethod, plantingSpecies, plantingDensity, plantingPattern);
    }

    public StandPlan withRegenerationMethod(ForestryWork method) {
        return new StandPlan(harvestIntensity, retentionRate, targetSpecies, retainedSpecies, harvestMethod, method,
            plantingSpecies, plantingDensity, plantingPattern);
    }

    public StandPlan withPlantingSpecies(Collection<ResourceLocation> species) {
        return new StandPlan(harvestIntensity, retentionRate, targetSpecies, retainedSpecies, harvestMethod,
            regenerationMethod, Set.copyOf(species), plantingDensity, plantingPattern);
    }

    public StandPlan withPlantingDensity(double density) {
        return new StandPlan(harvestIntensity, retentionRate, targetSpecies, retainedSpecies, harvestMethod,
            regenerationMethod, plantingSpecies, density, plantingPattern);
    }

    public StandPlan withPlantingPattern(PlantingPattern pattern) {
        return new StandPlan(harvestIntensity, retentionRate, targetSpecies, retainedSpecies, harvestMethod,
            regenerationMethod, plantingSpecies, plantingDensity, pattern);
    }

    public int retentionPercent() {
        return (int) Math.round(retentionRate * 100.0D);
    }

    /**
     * Whether gaps are planted by hand. Timber-biased (higher-intensity) mixed plans lean artificial; mixed wood
     * and scenic plans lean natural; a natural method or natural pattern never plants by hand.
     */
    public boolean plantsByHand() {
        if (regenerationMethod.equals(ForestryWork.NATURAL) || plantingPattern == PlantingPattern.NATURAL) {
            return false;
        }
        if (regenerationMethod.equals(ForestryWork.PLANTING)) {
            return true;
        }
        return harvestIntensity >= DEFAULT_INTENSITY;
    }

    /** Whether unplanted ground is left for natural regeneration (natural or mixed regeneration). */
    public boolean leavesNaturalRegeneration() {
        return !regenerationMethod.equals(ForestryWork.PLANTING);
    }

    /** Empty target species means any species in the stand is a harvest target. */
    public boolean targets(TreeSpecies species) {
        if (targetSpecies.isEmpty()) {
            return true;
        }
        for (ResourceLocation id : targetSpecies) {
            if (TreeSpecies.matches(id, species)) {
                return true;
            }
        }
        return false;
    }

    public boolean keeps(TreeSpecies species) {
        for (ResourceLocation id : retainedSpecies) {
            if (TreeSpecies.matches(id, species)) {
                return true;
            }
        }
        return false;
    }

    public CompoundTag save() {
        Writer writer = Writer.of();
        writer.integer("format", FORMAT);
        writer.integer("harvest_intensity", harvestIntensity);
        writer.doubleValue("retention_rate", retentionRate);
        writer.ids("target_species", targetSpecies);
        writer.ids("retained_species", retainedSpecies);
        writer.string("harvest_method", harvestMethod.id().toString());
        writer.string("regeneration_method", regenerationMethod.id().toString());
        writer.ids("planting_species", plantingSpecies);
        writer.doubleValue("planting_density", plantingDensity);
        writer.string("planting_pattern", plantingPattern.id());
        return writer.tag();
    }

    public static StandPlan load(CompoundTag tag) {
        Reader reader = Reader.of(tag);
        int format = reader.integer("format").orElse(FORMAT);
        if (format != FORMAT) {
            throw new IllegalArgumentException("unsupported stand plan format " + format);
        }
        StandPlan base = defaults();
        int intensity = reader.integer("harvest_intensity").orElse(base.harvestIntensity());
        double retention = reader.doubleValue("retention_rate").orElse(base.retentionRate());
        Set<ResourceLocation> targets = new LinkedHashSet<>(reader.ids("target_species"));
        Set<ResourceLocation> kept = new LinkedHashSet<>(reader.ids("retained_species"));
        ForestryWork harvest = reader.string("harvest_method")
            .flatMap(ForestryWork::parse)
            .filter(work -> work.category() == ForestryWork.Category.HARVEST)
            .orElse(base.harvestMethod());
        ForestryWork regeneration = reader.string("regeneration_method")
            .flatMap(ForestryWork::parse)
            .filter(work -> work.category() == ForestryWork.Category.REGENERATION)
            .orElse(base.regenerationMethod());
        Set<ResourceLocation> planting = new LinkedHashSet<>(reader.ids("planting_species"));
        double density = reader.doubleValue("planting_density").orElse(base.plantingDensity());
        PlantingPattern pattern = PlantingPattern.parse(reader.string("planting_pattern").orElse(base.plantingPattern().id()));
        return new StandPlan(intensity, retention, targets, kept, harvest, regeneration, planting, density, pattern);
    }
}
