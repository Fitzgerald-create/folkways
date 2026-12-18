package io.github.izakyl.folkways.vanilla.mine;

import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.base.persist.upgrade.DataVersion;
import io.github.izakyl.folkways.core.building.api.BuildingEvaluation;
import io.github.izakyl.folkways.core.building.api.BuildingMetrics;
import io.github.izakyl.folkways.core.building.api.BuildingProfile;
import io.github.izakyl.folkways.core.building.api.BuildingProfiles;
import io.github.izakyl.folkways.core.building.api.FacilityEffectKeys;
import io.github.izakyl.folkways.core.building.effect.api.FacilityEffects;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Claimed;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.front.api.HoldingKind;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.engine.colony.ColonySettings;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyZone;
import io.github.izakyl.folkways.core.item.api.Containers;
import io.github.izakyl.folkways.core.output.api.OutputBatch;
import io.github.izakyl.folkways.core.output.api.OutputCycle;
import io.github.izakyl.folkways.core.output.api.OutputProfile;
import io.github.izakyl.folkways.core.output.api.OutputProfiles;
import io.github.izakyl.folkways.core.quality.api.QualityRoll;
import io.github.izakyl.folkways.core.world.api.RoomUses;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.github.izakyl.folkways.vanilla.output.FacilityOutputs;
import io.github.izakyl.folkways.vanilla.person.PersonBody;
import io.github.izakyl.folkways.vanilla.person.PersonContent;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class MineFacilityGameTests {

    private static final ResourceLocation MECHANISM_PROFILE =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "w28_mechanism");

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(MineFacilityGameTests.class);
    }

    private static void clearArea(ServerLevel level, BlockPos origin, int radiusX, int radiusZ, int height) {
        for (BlockPos floor : BlockPos.betweenClosed(origin.offset(-radiusX, 0, -radiusZ),
                origin.offset(radiusX, 0, radiusZ))) {
            level.setBlockAndUpdate(floor.below(), Blocks.STONE.defaultBlockState());
            for (int dy = 0; dy <= height; dy++) {
                level.setBlockAndUpdate(floor.above(dy), Blocks.AIR.defaultBlockState());
            }
        }
    }

    private static void walk(Component component, List<String> keys) {
        if (component.getContents() instanceof TranslatableContents translated) {
            keys.add(translated.getKey());
            for (Object arg : translated.getArgs()) {
                if (arg instanceof Component child) {
                    walk(child, keys);
                }
            }
        }
        for (Component sibling : component.getSiblings()) {
            walk(sibling, keys);
        }
    }

    private static List<String> keys(List<Line> lines) {
        List<String> keys = new ArrayList<>();
        for (Line line : lines) {
            if (line instanceof Line.Text text) {
                walk(text.component(), keys);
            }
        }
        return keys;
    }

    private static ZoneView viewOf(ColonyFront front, ServerLevel level, UUID zone) {
        return front.zonesIn(level).stream().filter(found -> found.id().equals(zone)).findFirst().orElseThrow();
    }

    private static int containerUnits(Container container) {
        int total = 0;
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            total += container.getItem(slot).getCount();
        }
        return total;
    }

    private static void assertAtLeast(GameTestHelper helper, double actual, double floor, String message) {
        helper.assertTrue(actual >= floor - 1.0E-9D, message + ": " + actual);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void spaceProfileAndSettingsAreConfigured(GameTestHelper helper) {
        helper.assertValueEqual(DataVersion.CURRENT, 23, "the facility work admission update raises the data version to twenty-three");

        RoomUses.Use mine = RoomUses.spaces().stream().filter(use -> use.id().equals(MineContent.ID))
            .findFirst().orElseThrow(() -> new AssertionError("the mine space is loaded"));
        helper.assertValueEqual(mine.region(), "facility", "the mine space is a facility");
        helper.assertValueEqual(mine.delegation(), MineContent.ID.toString(), "the mine space delegates to the mine");
        helper.assertTrue(mine.serves().contains(MineContent.ID.toString()), "the mine space serves the mine");
        helper.assertTrue(!mine.serves().contains("folkways_core:dig"), "the mine space no longer serves dig");
        helper.assertValueEqual(mine.criteria(), List.of("light", "storage", "access", "safety"),
            "the mine space keeps its criteria order");

        BuildingProfile profile = BuildingProfiles.required(MineContent.PROFILE);
        helper.assertValueEqual(profile.facility(), MineContent.ID, "the profile belongs to the mine facility");
        helper.assertTrue(profile.styles().stream().anyMatch(root -> root.id().equals("wood")),
            "the profile seeds the wood style");
        helper.assertTrue(profile.styles().stream().anyMatch(root -> root.id().equals("mechanical")),
            "the profile seeds the mechanical style");
        helper.assertTrue(profile.modes().stream().anyMatch(root -> root.id().equals("shaft")),
            "the profile seeds the shaft mode");
        helper.assertTrue(profile.modes().stream().anyMatch(root -> root.id().equals("open_pit")),
            "the profile seeds the open pit mode");
        helper.assertTrue(BuildingProfiles.staticConflicts(profile).isEmpty(),
            "the two axes never overlap statically: " + BuildingProfiles.staticConflicts(profile));
        MineSettings settings = MineSettings.of(profile);
        helper.assertValueEqual(settings.cycleTicks(), 2400, "cycle length comes from the data pack");
        helper.assertValueEqual(settings.cooldownTicks(), 200, "cooldown comes from the data pack");
        helper.assertValueEqual(settings.maxUnits(), 64, "per-cycle cap comes from the data pack");
        helper.assertValueEqual(settings.interval(), 2600L, "the cycle interval is cycle length plus cooldown");
        helper.assertValueEqual(profile.parameter("mine.style.wood_ratio_min", -1.0D), 0.60D,
            "the wood ratio threshold lives in the data pack");
        helper.assertValueEqual(profile.parameter("mine.style.mechanical_ratio_max", -1.0D), 0.20D,
            "the wood mechanical ceiling lives in the data pack");
        helper.assertValueEqual(profile.parameter("mine.style.mechanical_ratio_min", -1.0D), 0.60D,
            "the mechanical ratio threshold lives in the data pack");
        helper.assertValueEqual(profile.parameter("mine.style.wood_ratio_max", -1.0D), 0.40D,
            "the mechanical wood ceiling lives in the data pack");
        helper.assertValueEqual(settings.attendanceFor(profile, "wood"), 2,
            "wood working reads its attendance from the root attributes");
        helper.assertValueEqual(settings.attendanceFor(profile, "mechanical"), 1,
            "mechanical working reads its attendance from the root attributes");
        helper.assertValueEqual(settings.attendanceFor(profile, "unknown"), 1,
            "an unmatched style falls back to the default attendance");
        assertAtLeast(helper, settings.sizeFactor(32), 0.5D, "a small mine clamps to the minimum size factor");
        helper.assertTrue(Math.abs(settings.sizeFactor(64) - 1.0D) < 1.0E-9D, "the reference size reads as one");
        assertAtLeast(helper, settings.sizeFactor(4096), 2.0D, "a large mine clamps to the maximum size factor");
        helper.assertTrue(settings.sizeFactor(4096) <= 2.0D + 1.0E-9D, "the size factor never exceeds its maximum");

        OutputProfile output = OutputProfiles.required(MineContent.PROFILE);
        helper.assertValueEqual(output.id(), MineContent.PROFILE, "the output profile is keyed by the mine profile");
        helper.assertValueEqual(output.rolls(), 3, "the mine profile rolls three times per cycle");
        helper.assertValueEqual(output.entries().size(), 9, "the mine profile lists nine entries");
        helper.assertTrue(output.entries().stream().anyMatch(OutputProfile.Entry::highTier),
            "the mine profile has high-tier entries");
        helper.assertTrue(output.entries().stream().anyMatch(entry -> !entry.highTier()),
            "the mine profile has ordinary entries");
        helper.assertTrue(output.entries().stream().allMatch(entry -> entry.item() != Items.AIR),
            "every mine entry names a real item");
        helper.assertValueEqual(FacilityOutputs.MINE.facilityType(), MineContent.ID,
            "the mine output source belongs to the mine facility");
        helper.assertTrue(FacilityOutputs.MINE.profile(new io.github.izakyl.folkways.core.output.api.WorkContext(
                new UUID(0L, 0x28B1L), MineContent.ID, Optional.empty(), Optional.of(MineContent.WORK),
                OutputCycle.FIRST, Optional.empty(), Optional.empty())).isPresent(),
            "the mine output source resolves its data-pack profile");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void productionSettlesOnlyListedItemsAndScales(GameTestHelper helper) {
        UUID zone = new UUID(0L, 0x28A1L);
        OutputProfile profile = OutputProfiles.required(MineContent.PROFILE);
        Set<Item> allowed = profile.entries().stream().map(OutputProfile.Entry::item).collect(Collectors.toSet());

        OutputBatch batch = MineProduction.settle(zone, 0, 0, 1.0D, 64, 42L)
            .orElseThrow(() -> new AssertionError("the mine profile settles"));
        helper.assertValueEqual(batch.context().facility(), zone, "the settlement belongs to the mine zone");
        helper.assertValueEqual(batch.context().facilityType(), MineContent.ID, "the settlement is for the mine");
        helper.assertValueEqual(batch.context().work(), Optional.of(MineContent.WORK), "mining is recorded as work");
        helper.assertValueEqual(batch.context().cycle(), OutputCycle.FIRST, "the first cycle is reported");
        helper.assertTrue(batch.totalUnits() > 0 && batch.totalUnits() <= 64,
            "the batch stays inside the per-cycle cap: " + batch.totalUnits());
        helper.assertTrue(batch.units().stream().allMatch(unit -> allowed.contains(unit.item())),
            "every settled unit is listed in the mine profile, with no byproducts");
        helper.assertValueEqual(batch.qualityTally().total(), batch.totalUnits(),
            "the quality tally keeps the batch total");
        QualityRoll eligibility = QualityRoll.of(0.0D);
        helper.assertTrue(batch.units().stream().allMatch(unit -> unit.quality().isEmpty()
            || eligibility.eligible(unit.item())), "only eligible items can carry premium quality");

        OutputBatch again = MineProduction.settle(zone, 0, 0, 1.0D, 64, 42L).orElseThrow();
        helper.assertTrue(again.units().equals(batch.units()), "the same seed settles the same batch");
        int base = batch.totalUnits();
        OutputBatch doubled = MineProduction.settle(zone, 0, 0, 2.0D, 64, 42L).orElseThrow();
        helper.assertTrue(doubled.totalUnits() > base, "a larger size factor raises the settled count: "
            + base + " -> " + doubled.totalUnits());
        OutputBatch graded = MineProduction.settle(zone, 2, 0, 1.0D, 64, 42L).orElseThrow();
        helper.assertTrue(graded.totalUnits() >= base, "a higher facility level never lowers the settled count");
        helper.assertTrue(graded.qualityTally().total() == graded.totalUnits(), "the graded tally keeps the total");
        OutputBatch capped = MineProduction.settle(zone, 0, 0, 2.0D, 5, 42L).orElseThrow();
        helper.assertTrue(capped.totalUnits() <= 5, "the per-cycle cap trims the batch: " + capped.totalUnits());
        OutputBatch second = MineProduction.settle(zone, 0, 1, 1.0D, 64, 42L).orElseThrow();
        helper.assertValueEqual(second.context().cycle(), new OutputCycle(1), "the cycle index travels with the context");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 200)
    public static void cycleWaitsForAttendanceAndStorageThenSettlesOnce(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 1, 2));
        clearArea(level, origin, 5, 5, 6);
        Set<BlockPos> cells = new LinkedHashSet<>();
        for (BlockPos cell : BlockPos.betweenClosed(origin, origin.offset(1, 0, 1))) {
            cells.add(cell.immutable());
        }
        Colony colony = Colonies.mint(level.getServer());
        var resident = PersonBody.RESIDENT.get().create(level);
        try {
            ColonyFront front = ColonyFront.of(colony);
            ColonyZone zone = front.addZone(level, MineContent.ID, cells, ColonySettings.empty())
                .orElseThrow(() -> new AssertionError("the mine zone is added"));
            MinePresence presence = colony.service(MineContent.ID, MinePresence.class)
                .orElseThrow(() -> new AssertionError("the mine presence service is available"));

            presence.refresh(level.getServer());
            MinePresence.Summary waiting = presence.summary(zone.id());
            helper.assertTrue(waiting != null, "the mine zone reports a summary");
            helper.assertValueEqual(waiting.status(), MinePresence.Status.WAITING_ATTENDANCE,
                "a mine without residents does not start a cycle");
            helper.assertValueEqual(waiting.cycleCount(), 0, "no cycle has completed yet");
            helper.assertValueEqual(presence.cycle(zone.id()).count(), 0, "no cycle is stored yet");

            resident.setNoAi(true);
            resident.moveTo(origin.getX() + 2.5D, origin.getY(), origin.getZ() + 1.5D);
            level.addFreshEntity(resident);
            colony.hold(PersonContent.ID, Claimed.Entity.of(resident)).orElseThrow();
            resident.joinColony(colony.id());
            presence.refresh(level.getServer());
            MinePresence.Summary noStorage = presence.summary(zone.id());
            helper.assertValueEqual(noStorage.status(), MinePresence.Status.WAITING_STORAGE,
                "a mine with residents but no storage waits for storage");
            helper.assertValueEqual(noStorage.attendance(), 1, "the nearby resident is counted as attendance");
            helper.assertValueEqual(noStorage.requiredAttendance(), 1,
                "an undetermined style falls back to the default attendance");
            helper.assertValueEqual(noStorage.stores(), 0, "no storage block is detected yet");
            helper.assertValueEqual(presence.cycle(zone.id()).count(), 0,
                "waiting for storage does not advance the cycle");

            level.setBlockAndUpdate(origin, Blocks.CHEST.defaultBlockState());
            presence.refresh(level.getServer());
            MinePresence.Summary settled = presence.summary(zone.id());
            helper.assertValueEqual(settled.status(), MinePresence.Status.READY, "the mine is ready after a cycle");
            helper.assertValueEqual(settled.cycleCount(), 1, "one cycle completed");
            helper.assertValueEqual(settled.stores(), 1, "the chest is detected as storage");
            helper.assertTrue(settled.lastUnits() > 0, "the cycle settled units: " + settled.lastUnits());
            helper.assertTrue(!settled.lastOutput().isEmpty(), "the summary keeps the last output");
            MineSettings settings = MineSettings.of(BuildingProfiles.required(MineContent.PROFILE));
            MineCycles.Cycle cycle = presence.cycle(zone.id());
            helper.assertValueEqual(cycle.count(), 1, "the cycle counter is stored");
            helper.assertValueEqual(cycle.nextAt(), cycle.lastAt() + settings.interval(),
                "the next cycle waits for the full cycle interval");
            Container chest = Containers.at(level, origin)
                .orElseThrow(() -> new AssertionError("the mine chest is a container"));
            int chestUnits = containerUnits(chest);
            helper.assertValueEqual(chestUnits, settled.lastUnits(), "the chest holds exactly the settled units");
            Set<Item> allowed = OutputProfiles.required(MineContent.PROFILE).entries().stream()
                .map(OutputProfile.Entry::item).collect(Collectors.toSet());
            for (int slot = 0; slot < chest.getContainerSize(); slot++) {
                var stack = chest.getItem(slot);
                helper.assertTrue(stack.isEmpty() || allowed.contains(stack.getItem()),
                    "the chest holds only listed mine output: " + stack);
            }

            // Breaking a block inside the mine and refreshing before the interval passes must neither settle
            // again nor duplicate output: cycles are facility-wide, not per broken block.
            level.setBlockAndUpdate(origin.offset(1, 0, 1), Blocks.STONE.defaultBlockState());
            presence.refresh(level.getServer());
            helper.assertValueEqual(presence.summary(zone.id()).cycleCount(), 1,
                "a refresh before the interval does not repeat the cycle");
            helper.assertValueEqual(containerUnits(chest), chestUnits, "the chest is not filled twice");
            helper.assertValueEqual(presence.cycle(zone.id()).lastAt(), cycle.lastAt(),
                "the last settlement time does not move");

            CompoundTag kept = colony.kept(MineContent.ID);
            helper.assertTrue(kept != null, "the mine keeps its state on the colony");
            MineCycles saved = MineCycles.load(Reader.of(kept).blob("cycles")
                .orElseThrow(() -> new AssertionError("the mine keeps its cycles blob")));
            helper.assertValueEqual(saved.of(zone.id()).count(), 1, "the cycle counter persists");
            helper.assertValueEqual(saved.of(zone.id()).lastUnits(), settled.lastUnits(),
                "the last output count persists");
            helper.assertValueEqual(saved.of(zone.id()).nextAt(), cycle.nextAt(), "the next cycle time persists");
            MinePresence reloaded = new MinePresence(colony, level.getServer());
            helper.assertValueEqual(reloaded.cycle(zone.id()).count(), 1, "a fresh presence reloads the cycle");

            helper.assertTrue(FacilityEffects.evaluation(zone.id(), MineContent.ID).isPresent(),
                "the mine evaluation is published for facility effects");
            ZoneView view = viewOf(front, level, zone.id());
            HoldingKind.Held held = new HoldingKind.Held(colony, zone.id(), zone.delegation(),
                WorldPos.of(level, origin), Optional.of(view), Optional.empty(),
                front.drawn(zone.id()).orElseGet(ColonySettings::empty));
            List<String> cardKeys = keys(presence.lines(held, colony.view(level)));
            helper.assertTrue(cardKeys.contains("folkways.mine.card.grade"), "the card shows the grade: " + cardKeys);
            helper.assertTrue(cardKeys.contains("folkways.mine.card.style_undetermined"),
                "a mine below the minimum sample shows an undetermined style: " + cardKeys);
            helper.assertTrue(cardKeys.contains("folkways.mine.card.mode_undetermined"),
                "a mine below the minimum sample shows an undetermined mode: " + cardKeys);
            helper.assertTrue(cardKeys.contains("folkways.mine.card.cycle"),
                "the card shows the current cycle and countdown: " + cardKeys);
            helper.assertTrue(cardKeys.contains("folkways.mine.card.last_output"),
                "the card shows the last output: " + cardKeys);
            helper.assertTrue(cardKeys.contains("folkways.mine.card.attendance"),
                "the card shows the attendance: " + cardKeys);
            helper.assertTrue(cardKeys.contains("folkways.mine.card.storage"),
                "the card shows the storage count: " + cardKeys);
        } finally {
            resident.discard();
            ColonyFront.forget(colony.id());
            colony.raze();
            MineStyles.clearPublished();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void mechanismNotReadyAppearsOnCard(GameTestHelper helper) {
        BuildingProfile profile = BuildingProfiles.required(MECHANISM_PROFILE);
        BuildingMetrics metrics = BuildingMetrics.builder()
            .metric("mine_cells", 4, 4)
            .metric("storage_blocks", 1, 4)
            .build();
        BuildingEvaluation blocked = MineStyles.evaluate(profile, metrics, 1, Set.of("M13", "M16", "M21"));
        helper.assertValueEqual(blocked.style().matched().orElseThrow(), "working",
            "the mechanism test profile matches the working style");
        helper.assertValueEqual(blocked.entry("machine_mining").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.MECHANISM_NOT_READY,
            "a node needing an absent mechanism reports not ready");
        helper.assertTrue(blocked.contributions().isEmpty(),
            "a not-ready mechanism node contributes nothing: " + blocked.contributions());
        List<String> blockedKeys = keys(MineCardLines.lines(profile, blocked, metrics, 1));
        helper.assertTrue(blockedKeys.contains("folkways.mine.card.entry_not_ready"),
            "the card shows the mechanism not ready state: " + blockedKeys);
        helper.assertTrue(!blockedKeys.contains("folkways.mine.card.entry_active"),
            "the not-ready node is not shown as active: " + blockedKeys);
        helper.assertTrue(blockedKeys.contains("folkways.mine.card.grade"), "the blocked card shows its grade");

        BuildingEvaluation ready = MineStyles.evaluate(profile, metrics, 1, MineStyles.MECHANISMS);
        helper.assertValueEqual(ready.entry("machine_mining").orElseThrow().status(),
            BuildingEvaluation.EntryStatus.ACTIVE, "the node activates when its mechanism is present");
        helper.assertTrue(ready.contributions().stream().anyMatch(contribution ->
                contribution.sourceId().equals("machine_mining")
                    && contribution.effect().stat().equals(FacilityEffectKeys.PRIMARY_OUTPUT_COUNT)),
            "the active node contributes its primary output bonus: " + ready.contributions());
        List<String> readyKeys = keys(MineCardLines.lines(profile, ready, metrics, 1));
        helper.assertTrue(readyKeys.contains("folkways.mine.card.entry_active"),
            "the card shows the active node: " + readyKeys);
        helper.assertTrue(!readyKeys.contains("folkways.mine.card.entry_not_ready"),
            "a ready node is not shown as not ready: " + readyKeys);
        helper.succeed();
    }
}
