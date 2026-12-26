package io.github.izakyl.folkways.vanilla.farming;

import io.github.izakyl.folkways.core.FolkwaysConfig;
import io.github.izakyl.folkways.core.building.api.FacilityEffectKeys;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffectLedger;
import io.github.izakyl.folkways.core.facility.api.Facilities;
import io.github.izakyl.folkways.core.resident.api.WorkGesture;
import io.github.izakyl.folkways.core.work.api.Amount;
import io.github.izakyl.folkways.core.work.api.LaborRefusal;
import io.github.izakyl.folkways.core.work.api.NodeSpec;
import io.github.izakyl.folkways.core.work.api.Outcome;
import io.github.izakyl.folkways.core.work.api.WorkNoise;
import io.github.izakyl.folkways.core.work.api.Worker;
import io.github.izakyl.folkways.core.work.api.Workload;
import io.github.izakyl.folkways.core.work.api.Xp;
import io.github.izakyl.folkways.core.quality.api.QualityApi;
import io.github.izakyl.folkways.core.quality.api.QualityDefinitions;
import io.github.izakyl.folkways.core.work.support.Leaves;
import io.github.izakyl.folkways.vanilla.output.FacilityOutputs;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;

final class HarvestNode extends FarmNode {

    private final Crop crop;
    private final FieldChores tending;
    private final Chore chore;

    HarvestNode(Chore chore) {
        super(picked(chore, FarmNode.declare(chore, Workload.Once.of(ticks(chore), FarmingContent::haste)))
            .tools(chore.crop().harvestMethod().map(HarvestMethod::tools).orElseGet(List::of))
            .leaves(leaves(chore))
            .doing(FarmingContent.HARVESTING, chore.crop().fruit()).done(), chore);
        this.crop = chore.crop();
        this.tending = chore.tending();
        this.chore = chore;
    }

    // Fruit picked where it hangs is a second's work for each fruit; a bush is picked in one reach, and a cut crop is
    // cut cell by cell.
    private static int ticks(Chore chore) {
        if (chore.crop().picksInPlace()) {
            return FarmingContent.PICK_TICKS_PER_FRUIT * Math.max(1, chore.job().cells().size());
        }
        return chore.crop().picksByHand() ? FarmingContent.PICK_TICKS : FarmingContent.CELL_TICKS;
    }

    // A crop taken by hand is reached for where it grows: up into the crown for fruit, down to a bush for berries.
    private static NodeSpec.Builder picked(Chore chore,
            NodeSpec.Builder spec) {
        if (!chore.crop().picksByHand()) {
            return spec;
        }
        List<BlockPos> cells = chore.job().cells();
        BlockPos focus = cells.isEmpty() ? chore.job().cell() : BlockPos.containing(
            cells.stream().mapToDouble(BlockPos::getX).average().orElse(0),
            cells.stream().mapToDouble(BlockPos::getY).min().orElse(0),
            cells.stream().mapToDouble(BlockPos::getZ).average().orElse(0));
        return spec.gesture(WorkGesture.GATHER).focus(focus);
    }

    // The fruit off each cell, and the seed of a crop cut whole: one apiece, as how many is known only once cut.
    private static List<Amount> leaves(Chore chore) {
        Crop crop = chore.crop();
        int cells = chore.job().cells().size();
        if (crop.harvestMethod().isPresent()) return crop.harvestMethod().get().leaves(cells);
        if (crop.behavior().isPresent()) {
            return crop.behavior().get().leaves(cells);
        }
        List<Amount> left = new ArrayList<>(Leaves.ofBlocks(
            Collections.nCopies(cells, crop.fruit().defaultBlockState())));
        if (crop.cutWhole()) {
            left.add(new Amount(crop.seedSpec(), cells));
        }
        return Leaves.merged(left);
    }

    @Override
    Outcome work(ServerLevel level, Worker who, Job job) {
        boolean shed = FarmShed.produces(level, chore, crop);
        if (shed && FarmShed.remaining(level, chore) <= 0) {
            if (!FolkwaysConfig.shedFallbackOrdinaryHarvest()) {
                return refuse(FarmRefusal.SHED_QUOTA_SPENT);
            }
            shed = false;
        }
        if (crop.harvestMethod().isPresent()) {
            boolean anySown = sown(level, job.cells());
            Outcome outcome = crop.harvestMethod().get().harvest(level, who, crop.block(), job.cells());
            if (outcome instanceof Outcome.Done done) {
                clearSown(level, job.cells());
                return new Outcome.Done(done.noises(),
                    settled(level, done.made(), Math.max(1, job.cells().size()), anySown, shed), done.xp(),
                    done.unused());
            }
            return outcome;
        }
        boolean gatheredSown = crop.behavior().isPresent() && sown(level, job.cells());
        Optional<CropBehavior.Harvest> gathered = crop.behavior().flatMap(adapted ->
            adapted.gather(level, who, job.cells()));
        if (gathered.isPresent()) {
            CropBehavior.Harvest result = gathered.get();
            if (result.worked() == 0) return Outcome.done();
            clearSown(level, job.cells());
            return new Outcome.Done(result.noises(),
                settled(level, result.items(), result.worked(), gatheredSown, shed),
                Optional.of(new Xp(FarmingContent.trade(), result.worked())));
        }
        List<ItemStack> taken = new ArrayList<>();
        List<WorkNoise> heard = new ArrayList<>();
        boolean replants = who.effects().has(FarmingContent.REPLANTS);
        boolean cut = false;
        int broken = 0;
        boolean anySown = false;
        List<BlockPos> cells = tending.neighbors(job, (int) who.effects().value(FarmingContent.CHAIN));
        List<BlockPos> column = currentColumn(level, cells);
        if (column.stream().anyMatch(cell -> Facilities.protectedAt(level, cell))) {
            return Outcome.failed(LaborRefusal.PROTECTED_FACILITY);
        }
        for (BlockPos cell : column) {
            if (!level.isLoaded(cell)) {
                continue;
            }
            BlockState state = level.getBlockState(cell);
            if (!crop.cuts(state) || crop.cutWhole() && !crop.ripe(level, cell)) {
                cut = true;
                continue;
            }
            List<ItemStack> drops = Yield.take(level, who.body(), cell, state);
            double bonus = who.effects().value(FarmingContent.HARVEST_BONUS);
            for (ItemStack stack : drops) {
                // Separate seeds are propagation materials; carrots/potatoes remain primary food products.
                if (!stack.is(crop.seed()) || stack.has(net.minecraft.core.component.DataComponents.FOOD)) {
                    double extra = stack.getCount() * bonus;
                    stack.grow((int) extra + (level.random.nextDouble() < extra % 1 ? 1 : 0));
                }
            }
            CropCare care = CropCare.refresh(level);
            if (care.isPremiumSown(cell)) {
                anySown = true;
            }
            care.forget(cell);
            taken.addAll(drops);
            heard.add(WorkNoise.broke(cell, state));
            broken++;
            cut = true;
            if (replants) {
                replant(level, who, cell, taken).ifPresent(heard::add);
            }
        }
        if (!cut) {
            return refuse(FarmRefusal.NOTHING_TO_WORK);
        }
        List<ItemStack> yielded = new ArrayList<>(taken.size());
        for (ItemStack stack : taken) {
            if (!stack.isEmpty()) {
                yielded.add(stack);
            }
        }
        return new Outcome.Done(List.copyOf(heard), settled(level, yielded, broken, anySown, shed),
            Optional.of(new Xp(FarmingContent.trade(), Math.max(1, broken))));
    }

    private boolean sown(ServerLevel level, List<BlockPos> cells) {
        if (!PremiumSowing.produceIsSeed(crop)) {
            return false;
        }
        CropCare care = CropCare.refresh(level);
        for (BlockPos cell : cells) {
            if (care.isPremiumSown(cell)) {
                return true;
            }
        }
        return false;
    }

    private void clearSown(ServerLevel level, List<BlockPos> cells) {
        CropCare care = CropCare.refresh(level);
        for (BlockPos cell : cells) {
            care.clearPremiumSown(cell);
        }
    }

    // The harvest's settled output: the active shed's premium seed branch first, else the crop shape's own field
    // settlement, then the trait extras and, for a premium-sown product-is-seed batch, the floor.
    private List<ItemStack> settled(ServerLevel level, List<ItemStack> produced, int units, boolean anySown,
            boolean shed) {
        boolean productIsSeed = PremiumSowing.produceIsSeed(crop);
        if (shed) {
            int perCell = Math.max(1, FolkwaysConfig.shedPremiumSeedPerCell());
            int granted = FarmShed.take(level, chore, Math.max(0, units) * perCell);
            if (granted > 0) {
                return productIsSeed
                    ? ProduceSeedPremium.shedOutput(crop, granted)
                    : SeparateSeedPremium.shedOutput(crop, granted);
            }
        }
        List<ItemStack> settled = productIsSeed
            ? ProduceSeedPremium.settleField(level, chore, crop, spec().doing(), produced)
            : SeparateSeedPremium.settleField(level, chore, crop, spec().doing(), produced);
        if (chore.facility().isPresent() && !settled.isEmpty()) {
            settled = traitExtras(level, crop, chore.facility(), chore.parcelRole(), chore.parcelId(),
                Optional.of(spec().doing()), settled, FarmPresence.traitsFor(level, chore.facility().get()));
        }
        if (productIsSeed && anySown) {
            settled = ProduceSeedPremium.applyFloor(crop, settled);
        }
        return settled;
    }

    /**
     * Adds the trait extras to one settled harvest: normal-quality extra seeds from the combined area and subarea
     * ledger, limited per subarea per day, and the first harvest of the day's extra normal produce deposited from the
     * area ledger and from the subarea's own ledger once each.
     */
    static List<ItemStack> traitExtras(ServerLevel level, Crop crop, Optional<UUID> facility, String parcelRole,
            String parcelId, Optional<ResourceLocation> work, List<ItemStack> settled, Optional<FarmTraitState> state) {
        if (facility.isEmpty() || settled.isEmpty()) {
            return settled;
        }
        List<ItemStack> result = new ArrayList<>(settled);
        ResourceLocation type = FacilityOutputs.FARM.facilityType();
        boolean hasParcel = parcelRole != null && !parcelRole.isBlank() && parcelId != null && !parcelId.isBlank();
        Optional<String> role = hasParcel ? Optional.of(parcelRole) : Optional.empty();
        Optional<String> parcel = hasParcel ? Optional.of(parcelId) : Optional.empty();
        long today = level.getDayTime() / 24000L;
        FacilityEffectLedger ledger = FarmTraitEffects.ledger(facility.get(), type, role, parcel, work);
        int seedBonus = (int) Math.round(ledger.applied(FacilityEffectKeys.EXTRA_SEED));
        if (seedBonus > 0 && hasParcel && state.isPresent() && crop.seed() != Items.AIR) {
            int dailyCap = (int) Math.max(0.0D, Math.floor(FolkwaysConfig.extraSeedCap()));
            int granted = state.get().takeSeeds(parcelId, today, seedBonus, dailyCap);
            if (granted > 0) {
                append(result, new ItemStack(crop.seed()), granted);
            }
        }
        double cap = Math.max(0.0D, FolkwaysConfig.firstHarvestDepositCap());
        int areaDeposit = (int) Math.round(Math.min(cap,
            Math.max(0.0D, FarmTraitEffects.ledgerAtFacility(facility.get(), type)
                .applied(FacilityEffectKeys.FIRST_HARVEST_DEPOSIT))));
        int parcelDeposit = hasParcel ? (int) Math.round(Math.min(cap,
            Math.max(0.0D, FarmTraitEffects.subareaLedger(facility.get(), type, role, parcelId, work)
                .applied(FacilityEffectKeys.FIRST_HARVEST_DEPOSIT)))) : 0;
        if ((areaDeposit > 0 || parcelDeposit > 0) && state.isPresent()) {
            ItemStack produce = produce(crop, settled);
            if (produce != null) {
                if (areaDeposit > 0 && state.get().takeAreaFirst(today)) {
                    append(result, produce, areaDeposit);
                }
                if (hasParcel && parcelDeposit > 0 && state.get().takeSubareaFirst(parcelId, today)) {
                    append(result, produce, parcelDeposit);
                }
            }
        }
        return result;
    }

    private static ItemStack produce(Crop crop, List<ItemStack> settled) {
        for (ItemStack stack : settled) {
            if (!stack.isEmpty() && (!stack.is(crop.seed()) || stack.has(DataComponents.FOOD))) {
                ItemStack copy = stack.copyWithCount(1);
                QualityApi.clear(copy);
                return copy;
            }
        }
        return null;
    }

    private static void append(List<ItemStack> out, ItemStack prototype, int count) {
        int left = count;
        int max = Math.max(1, prototype.getMaxStackSize());
        while (left > 0) {
            int take = Math.min(left, max);
            out.add(prototype.copyWithCount(take));
            left -= take;
        }
    }

    // A stalk can grow while the worker comes to it; the new top must come away before anything below it.
    private List<BlockPos> currentColumn(ServerLevel level, List<BlockPos> cells) {
        if (!(crop.habit() instanceof Habit.Cane) || crop.behavior().isPresent()) {
            return cells;
        }
        Set<BlockPos> column = new LinkedHashSet<>(cells);
        for (BlockPos cell : cells) {
            BlockPos above = cell.above();
            while (level.isLoaded(above) && crop.grows(level.getBlockState(above))) {
                if (!column.add(above)) {
                    break;
                }
                above = above.above();
            }
        }
        return column.stream().sorted(Comparator.comparingInt((BlockPos cell) -> cell.getY()).reversed()).toList();
    }

    private Optional<WorkNoise> replant(ServerLevel level, Worker who, BlockPos cell, List<ItemStack> taken) {
        if (!crop.cutWhole()) {
            return Optional.empty();
        }
        List<net.minecraft.world.item.Item> seeds = crop.behavior().map(CropBehavior::seeds)
            .orElseGet(() -> List.of(crop.seed()));
        List<ItemStack> stacks = PremiumSowing.replantOrder(crop, taken, chore.job().preferPremium());
        for (var seed : seeds) {
            for (ItemStack stack : stacks) {
                int before = stack.getCount();
                if (!stack.isEmpty() && stack.is(seed)) {
                    boolean productIsSeed = PremiumSowing.produceIsSeed(crop);
                    boolean premiumSeed = productIsSeed
                        && QualityApi.is(stack, QualityDefinitions.PREMIUM_ID);
                    if (!crop.plant(level, who, cell, stack)) {
                        continue;
                    }
                    if (level.random.nextDouble() < who.effects().value(FarmingContent.SEED_SAVING)) {
                        stack.grow(Math.max(0, before - stack.getCount()));
                    }
                    CropCare care = CropCare.refresh(level);
                    care.tend(cell, level.getBlockState(cell),
                        who.effects().value(FarmingContent.GROWTH)
                            + FarmCropPlanEffects.growth(chore.job().planKind()));
                    if (productIsSeed) {
                        // A replanted cell carries the same premium-sown mark as a first planting, so the floor
                        // keeps applying to later harvests; a shed cell never carries it.
                        if (FarmShed.activeAt(level, cell)) {
                            care.clearPremiumSown(cell);
                        } else {
                            care.markPremiumSown(cell, premiumSeed);
                        }
                    }
                    return Optional.of(WorkNoise.placed(cell, level.getBlockState(cell)));
                }
            }
        }
        return Optional.empty();
    }
}
