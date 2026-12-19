package io.github.izakyl.folkways.vanilla.fishing;

import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemory;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryEvent;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryKind;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryTone;
import io.github.izakyl.folkways.core.resident.api.Bodies;
import io.github.izakyl.folkways.core.work.support.WorkerTopics;
import io.github.izakyl.folkways.core.work.api.Amount;
import io.github.izakyl.folkways.core.work.api.Ending;
import io.github.izakyl.folkways.core.work.api.Node;
import io.github.izakyl.folkways.core.work.api.NodeSpec;
import io.github.izakyl.folkways.core.work.api.Outcome;
import io.github.izakyl.folkways.core.work.api.Readiness;
import io.github.izakyl.folkways.core.work.api.ToolNeed;
import io.github.izakyl.folkways.core.work.api.ToolUse;
import io.github.izakyl.folkways.core.resident.api.WorkGesture;
import io.github.izakyl.folkways.core.work.api.WorkNoise;
import io.github.izakyl.folkways.core.work.api.WorkSite;
import io.github.izakyl.folkways.core.work.api.Worker;
import io.github.izakyl.folkways.core.work.api.Workload;
import io.github.izakyl.folkways.core.work.api.Xp;
import io.github.izakyl.folkways.core.work.support.Leaves;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import io.github.izakyl.folkways.core.world.api.WorldSpaces;
import io.github.izakyl.folkways.core.front.api.PastDay;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import io.github.izakyl.folkways.core.output.api.FacilityOutput;
import io.github.izakyl.folkways.core.output.api.OutputBatch;
import io.github.izakyl.folkways.core.output.api.OutputCycle;
import io.github.izakyl.folkways.core.output.api.OutputModifier;
import io.github.izakyl.folkways.core.output.api.WorkContext;
import io.github.izakyl.folkways.core.quality.api.QualityRoll;
import io.github.izakyl.folkways.core.world.api.HousingRooms;
import io.github.izakyl.folkways.vanilla.facility.FacilityMemoryContent;
import io.github.izakyl.folkways.vanilla.output.FacilityOutputs;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.neoforged.neoforge.common.ItemAbilities;

final class CastNode implements Node {

    private static final ToolNeed ROD = new ToolNeed.Ability(ItemAbilities.FISHING_ROD_CAST);

    // A fish, or a boot, or a book: what comes up is known only once it does.
    private static final List<Amount> CATCH = Leaves.room(5);

    private final NodeSpec spec;
    private final WorldPos water;
    private final Runnable ended;
    private final PastDay made;
    private final Optional<UUID> facility;

    CastNode(UUID id, Spot spot, Runnable ended, PastDay made) {
        this(id, spot, ended, made, Optional.empty());
    }

    CastNode(UUID id, Spot spot, Runnable ended, PastDay made, Optional<UUID> facility) {
        this.water = spot.water();
        this.ended = ended;
        this.made = made;
        this.facility = facility == null ? Optional.empty() : facility;
        NodeSpec.Builder builder = NodeSpec.of(id, FishingContent.ID, new WorkSite.AtBlock(water), spot.stances(),
                Workload.Once.of(spot.biteTicks(), FishingContent::haste))
            .tools(ToolUse.of(ROD))
            .leaves(CATCH)
            .vocation(FishingContent.trade())
            .gesture(WorkGesture.CAST)
            .doing(FishingContent.FISHING)
            .focus(water.cell());
        this.facility.ifPresent(builder::facility);
        this.spec = builder.done();
    }

    @Override
    public NodeSpec spec() {
        return spec;
    }

    @Override
    public void ended(ServerLevel level, Ending how) {
        ended.run();
    }

    @Override
    public Readiness readiness(ServerLevel level) {
        return Readiness.of(water.in(level) && level.isLoaded(water.block(level)));
    }

    @Override
    public Outcome commit(ServerLevel level, Worker who) {
        if (!level.getFluidState(water.block(level)).is(FluidTags.WATER)) {
            return Outcome.failed(FishingRefusal.NO_WATER);
        }
        ItemStack rod = who.held(ROD);
        LivingEntity body = who.body();
        LootParams params = new LootParams.Builder(level)
            .withParameter(LootContextParams.ORIGIN, WorldSpaces.world(level, water).orElseThrow())
            .withParameter(LootContextParams.TOOL, rod)
            .withParameter(LootContextParams.THIS_ENTITY, body)
            .withLuck(0.0F)
            .create(LootContextParamSets.FISHING);
        WorkContext context = new WorkContext(facility.orElse(FacilityOutputs.UNATTACHED),
            FishingContent.FISHERY, Optional.empty(), Optional.of(spec.doing()),
            new OutputCycle(Math.max(0L, level.getGameTime())), Optional.empty(), Optional.empty());
        int grade = facility.isPresent()
            ? HousingRooms.facilityLevel(level, spec.site().cell(), FishingContent.FISHERY)
            : FacilityOutputs.DEFAULT_LEVEL;
        List<OutputModifier> modifiers = new ArrayList<>(facility.isPresent()
            ? FacilityEffects.outputModifiers(FacilityEffects.MODIFIER_SOURCE, context, grade) : List.of());
        double rareRank = who.effects().value(FishingContent.RARE_FISH);
        if (rareRank > 0.0D) {
            modifiers.add(OutputModifier.add(FishingContent.MODIFIER_SOURCE,
                OutputModifier.Target.HIGH_TIER_CHANCE, rareRank * 0.04D,
                OutputModifier.Scope.facility(FishingContent.FISHERY)));
        }
        List<ItemStack> products = new ArrayList<>();
        Optional<OutputBatch> settled = FacilityOutput.settle(FacilityOutputs.FISHERY, context, modifiers,
            level.random);
        if (settled.isPresent()) {
            OutputBatch batch = settled.get();
            double extraFish = who.effects().value(FishingContent.EXTRA_FISH);
            int schoolSize = (int) who.effects().value(FishingContent.SCHOOL_SIZE);
            if (extraFish > 0.0D && schoolSize > 0) {
                List<OutputBatch.Unit> units = new ArrayList<>(batch.units());
                int initial = batch.units().size();
                for (int index = 0; index < initial; index++) {
                    OutputBatch.Unit unit = batch.units().get(index);
                    if (level.random.nextDouble() < extraFish) {
                        for (int extra = 0; extra < schoolSize; extra++) {
                            units.add(new OutputBatch.Unit(unit.item(), unit.highTier()));
                        }
                    }
                }
                batch = new OutputBatch(batch.context(), units);
            }
            QualityRoll roll = QualityRoll.forFacility(context.premiumChanceContext(), grade,
                FacilityEffects.premiumChanceModifiers());
            batch = batch.roll(roll, level.random);
            products.addAll(batch.stacks());
            if (facility.isPresent() && batch.units().stream().anyMatch(OutputBatch.Unit::highTier)) {
                UUID facilityId = facility.get();
                UUID catcher = who.resident().id();
                Bodies.of(who.body()).flatMap(owner -> owner.colonyId())
                    .flatMap(id -> Colonies.of(level.getServer(), id)).ifPresent(colony ->
                        FacilityMemory.report(colony, facilityId, new FacilityMemoryEvent(FacilityMemoryKind.CUSTOM,
                            FacilityMemoryTone.POSITIVE, FacilityMemoryContent.FISH_CATCH, level.getGameTime(), 1,
                            1, List.of(catcher), Optional.of(FacilityMemoryContent.GOOD_CATCH))));
            }
        }
        if (level.random.nextDouble() < who.effects().value(FishingContent.TREASURE_CHANCE)) {
            products.addAll(WaterLoot.discoveries(level, params));
        }
        Outcome done = new Outcome.Done(List.of(WorkNoise.stowed()), products,
            Optional.of(new Xp(FishingContent.trade(), 1)));
        made.record(spec, done, level.getGameTime());
        WorkerTopics.items(level, who, ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "catch"), spec.site().where(), products);
        return done;
    }
}
