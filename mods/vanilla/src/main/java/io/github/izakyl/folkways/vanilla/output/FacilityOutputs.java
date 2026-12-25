package io.github.izakyl.folkways.vanilla.output;

import io.github.izakyl.folkways.core.building.api.FacilityLevels;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import io.github.izakyl.folkways.core.feed.api.FeedTags;
import io.github.izakyl.folkways.core.output.api.FacilityOutput;
import io.github.izakyl.folkways.core.output.api.OutputCycle;
import io.github.izakyl.folkways.core.output.api.OutputModifier;
import io.github.izakyl.folkways.core.output.api.OutputProfiles;
import io.github.izakyl.folkways.core.output.api.OutputSource;
import io.github.izakyl.folkways.core.output.api.WorkContext;
import io.github.izakyl.folkways.core.quality.api.PremiumChanceModifier;
import io.github.izakyl.folkways.core.quality.api.QualityFeedRule;
import io.github.izakyl.folkways.core.quality.api.QualityRoll;
import io.github.izakyl.folkways.core.world.api.HousingRooms;
import io.github.izakyl.folkways.vanilla.farming.FarmTraitEffects;
import io.github.izakyl.folkways.vanilla.farming.FarmingContent;
import io.github.izakyl.folkways.vanilla.forestry.ForestryContent;
import io.github.izakyl.folkways.vanilla.fishing.FishingContent;
import io.github.izakyl.folkways.vanilla.mine.MineContent;
import io.github.izakyl.folkways.vanilla.pasture.PastureContent;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * The native facilities' main output settlement: their items come from the world (a harvest, an animal product, a
 * catch), so each produced stack is materialized into the M21 output batch instead of being drawn from a profile.
 * Settlement reads the facility's mapped 0-2 level from its space; the level supplies the data-configured main
 * output bonus and the premium chance baseline. Building effects held by the facility are read from
 * {@link FacilityEffects} for this settlement context, so only the effects whose scope matches that context adjust
 * the output count, high-tier chance or premium chance.
 */
public final class FacilityOutputs {

    public static final int DEFAULT_LEVEL = FacilityLevels.MIN_LEVEL;

    public static final UUID UNATTACHED = new UUID(0L, 0L);

    public static final OutputSource FARM = new NativeSource(FarmingContent.PLOT);
    public static final OutputSource PASTURE = new NativeSource(PastureContent.PASTURE);
    public static final OutputSource APIARY = new NativeSource(PastureContent.APIARY);
    public static final OutputSource FISHERY = new ProfileSource(FishingContent.FISHERY, FishingContent.PROFILE);
    public static final OutputSource FORESTRY = new NativeSource(ForestryContent.FORESTRY);
    public static final OutputSource MINE = new ProfileSource(MineContent.ID, MineContent.PROFILE);

    private FacilityOutputs() {
    }

    private record NativeSource(ResourceLocation facilityType) implements OutputSource {

        @Override
        public Optional<ResourceLocation> profile(WorkContext context) {
            return Optional.empty();
        }
    }

    private record ProfileSource(ResourceLocation facilityType, ResourceLocation profileId) implements OutputSource {

        @Override
        public Optional<ResourceLocation> profile(WorkContext context) {
            return OutputProfiles.of(profileId).isPresent() ? Optional.of(profileId) : Optional.empty();
        }
    }

    /** Settles produced stacks at the default level when no space position is given. */
    public static List<ItemStack> settle(ServerLevel level, OutputSource source, Optional<UUID> facility,
            ResourceLocation work, List<ItemStack> produced) {
        return settle(level, source, facility, null, work, produced);
    }

    /**
     * Settles produced stacks at the mapped level of the facility type's space covering {@code at}, through the
     * facility's building effects and its per-unit quality roll.
     */
    public static List<ItemStack> settle(ServerLevel level, OutputSource source, Optional<UUID> facility,
            BlockPos at, ResourceLocation work, List<ItemStack> produced) {
        int facilityLevel = facility.isPresent() && at != null
            ? HousingRooms.facilityLevel(level, at, source.facilityType()) : DEFAULT_LEVEL;
        return settle(level, source, facility, facilityLevel, work, produced);
    }

    /**
     * Settles produced stacks for one parcel's work: the parcel role and id travel with the context so parcel-scoped
     * building effects only reach settlements inside the parcel they name.
     */
    public static List<ItemStack> settle(ServerLevel level, OutputSource source, Optional<UUID> facility,
            BlockPos at, ResourceLocation work, Optional<String> parcelRole, Optional<String> parcelId,
            List<ItemStack> produced) {
        int facilityLevel = facility.isPresent() && at != null
            ? HousingRooms.facilityLevel(level, at, source.facilityType()) : DEFAULT_LEVEL;
        return settle(level, source, facility, facilityLevel, work, parcelRole, parcelId, produced, 1.0D);
    }

    /** Settles a pen's main output, scaling the count down when the pen's feed ledger fell short. */
    public static List<ItemStack> settle(ServerLevel level, OutputSource source, Optional<UUID> facility,
            BlockPos at, ResourceLocation work, List<ItemStack> produced, double feedFactor) {
        return settle(level, source, facility, at, work, produced, feedFactor, QualityFeedRule.inactive());
    }

    /**
     * Settles a pen's main output with its feed quality rule: while the pen's feed guarantee is active every unit
     * comes out premium instead of using the facility premium chance, without changing counts or drops.
     */
    public static List<ItemStack> settle(ServerLevel level, OutputSource source, Optional<UUID> facility,
            BlockPos at, ResourceLocation work, List<ItemStack> produced, double feedFactor,
            QualityFeedRule feedRule) {
        int facilityLevel = facility.isPresent() && at != null
            ? HousingRooms.facilityLevel(level, at, source.facilityType()) : DEFAULT_LEVEL;
        return settle(level, source, facility, facilityLevel, work, Optional.empty(), Optional.empty(), produced,
            feedFactor, feedRule);
    }

    static List<ItemStack> settle(ServerLevel level, OutputSource source, Optional<UUID> facility, int facilityLevel,
            ResourceLocation work, List<ItemStack> produced) {
        return settle(level, source, facility, facilityLevel, work, Optional.empty(), Optional.empty(), produced, 1.0D,
            QualityFeedRule.inactive());
    }

    static List<ItemStack> settle(ServerLevel level, OutputSource source, Optional<UUID> facility, int facilityLevel,
            ResourceLocation work, Optional<String> parcelRole, Optional<String> parcelId, List<ItemStack> produced) {
        return settle(level, source, facility, facilityLevel, work, parcelRole, parcelId, produced, 1.0D,
            QualityFeedRule.inactive());
    }

    static List<ItemStack> settle(ServerLevel level, OutputSource source, Optional<UUID> facility, int facilityLevel,
            ResourceLocation work, Optional<String> parcelRole, Optional<String> parcelId, List<ItemStack> produced,
            double feedFactor) {
        return settle(level, source, facility, facilityLevel, work, parcelRole, parcelId, produced, feedFactor,
            QualityFeedRule.inactive());
    }

    static List<ItemStack> settle(ServerLevel level, OutputSource source, Optional<UUID> facility, int facilityLevel,
            ResourceLocation work, Optional<String> parcelRole, Optional<String> parcelId, List<ItemStack> produced,
            double feedFactor, QualityFeedRule feedRule) {
        WorkContext context = context(level, source, facility, work, parcelRole, parcelId);
        List<OutputModifier> modifiers = new ArrayList<>(facility.isPresent()
            ? FarmTraitEffects.outputModifiers(FacilityEffects.MODIFIER_SOURCE, context, facilityLevel) : List.of());
        double factor = Double.isFinite(feedFactor) ? Math.clamp(feedFactor, 0.0D, 1.0D) : 0.0D;
        if (factor < 1.0D - 1.0E-9D) {
            modifiers.add(OutputModifier.multiply(FeedTags.SHORTAGE_SOURCE, OutputModifier.Target.COUNT, factor,
                OutputModifier.Scope.ALL));
        }
        List<PremiumChanceModifier> premiumModifiers = facility.isPresent()
            ? FarmTraitEffects.premiumChanceModifiers() : List.of();
        QualityRoll chance = QualityRoll.forFacility(context.premiumChanceContext(), facilityLevel, premiumModifiers);
        QualityFeedRule rule = feedRule == null ? QualityFeedRule.inactive() : feedRule;
        QualityRoll roll = rule.roll(chance);
        List<ItemStack> settled = FacilityOutput.settleProduced(source, context, modifiers, produced, roll,
            level.random);
        if (facility.isPresent() && !settled.isEmpty()) {
            FacilityProductionDays.touch(level, facility.get());
        }
        return settled;
    }

    /**
     * Settles produced stacks with the facility premium chance resolved as usual, but with the caller's own premium
     * eligibility rule in place of the item tag. Count modifiers still apply; a unit the rule refuses stays
     * ordinary and draws no random number.
     */
    public static List<ItemStack> settleWithEligibility(ServerLevel level, OutputSource source, Optional<UUID> facility,
            BlockPos at, ResourceLocation work, Optional<String> parcelRole, Optional<String> parcelId,
            List<ItemStack> produced, Predicate<Item> eligible) {
        int facilityLevel = facility.isPresent() && at != null
            ? HousingRooms.facilityLevel(level, at, source.facilityType()) : DEFAULT_LEVEL;
        WorkContext context = context(level, source, facility, work, parcelRole, parcelId);
        List<OutputModifier> modifiers = new ArrayList<>(facility.isPresent()
            ? FarmTraitEffects.outputModifiers(FacilityEffects.MODIFIER_SOURCE, context, facilityLevel) : List.of());
        List<PremiumChanceModifier> premiumModifiers = facility.isPresent()
            ? FarmTraitEffects.premiumChanceModifiers() : List.of();
        QualityRoll chance = QualityRoll.forFacility(context.premiumChanceContext(), facilityLevel, premiumModifiers);
        QualityRoll roll = QualityRoll.of(chance.chance(), eligible);
        List<ItemStack> settled = FacilityOutput.settleProduced(source, context, modifiers, produced, roll,
            level.random);
        if (facility.isPresent() && !settled.isEmpty()) {
            FacilityProductionDays.touch(level, facility.get());
        }
        return settled;
    }

    static List<ItemStack> settle(ServerLevel level, OutputSource source, Optional<UUID> facility,
            ResourceLocation work, List<ItemStack> produced, QualityRoll roll, RandomSource random) {
        return FacilityOutput.settleProduced(source, context(level, source, facility, work), List.of(), produced,
            roll, random);
    }

    static WorkContext context(ServerLevel level, OutputSource source, Optional<UUID> facility,
            ResourceLocation work) {
        return context(level, source, facility, work, Optional.empty(), Optional.empty());
    }

    static WorkContext context(ServerLevel level, OutputSource source, Optional<UUID> facility,
            ResourceLocation work, Optional<String> parcelRole, Optional<String> parcelId) {
        return new WorkContext(facility.orElse(UNATTACHED), source.facilityType(), Optional.empty(),
            Optional.ofNullable(work), new OutputCycle(Math.max(0L, level.getGameTime())),
            parcelRole == null ? Optional.empty() : parcelRole,
            parcelId == null ? Optional.empty() : parcelId);
    }
}
