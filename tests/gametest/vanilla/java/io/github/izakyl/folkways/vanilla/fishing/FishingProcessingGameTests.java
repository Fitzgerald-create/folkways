package io.github.izakyl.folkways.vanilla.fishing;

import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.front.api.HoldingKind;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.engine.colony.ColonySettings;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyZone;
import io.github.izakyl.folkways.core.item.api.Containers;
import io.github.izakyl.folkways.core.processing.api.ProcessingStates;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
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
import net.minecraft.world.item.ItemStack;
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
public final class FishingProcessingGameTests {

    private static final ResourceLocation SORTING = ResourceLocation.fromNamespaceAndPath("folkways_vanilla",
        "fish_sorting");
    private static final ResourceLocation PRESERVING = ResourceLocation.fromNamespaceAndPath("folkways_vanilla",
        "fish_preserving");

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(FishingProcessingGameTests.class);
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

    private static void chest(ServerLevel level, BlockPos pos, ItemStack... stacks) {
        level.setBlockAndUpdate(pos, Blocks.CHEST.defaultBlockState());
        Container container = Containers.at(level, pos).orElseThrow(() -> new AssertionError("chest exists"));
        for (ItemStack stack : stacks) {
            ItemStack left = Containers.insert(container, stack.copy());
            if (!left.isEmpty()) {
                throw new AssertionError("chest did not take " + stack);
            }
        }
    }

    private static int count(ServerLevel level, BlockPos pos, Item item) {
        Container container = Containers.at(level, pos).orElseThrow();
        int total = 0;
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack stack = container.getItem(slot);
            if (stack.is(item)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    private static int totalUnits(ServerLevel level, BlockPos pos) {
        Container container = Containers.at(level, pos).orElseThrow();
        int total = 0;
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            total += container.getItem(slot).getCount();
        }
        return total;
    }

    private static boolean onlyItems(ServerLevel level, BlockPos pos, Set<Item> allowed) {
        Container container = Containers.at(level, pos).orElseThrow();
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack stack = container.getItem(slot);
            if (!stack.isEmpty() && !allowed.contains(stack.getItem())) {
                return false;
            }
        }
        return true;
    }

    private static ProcessingStates states(Colony colony) {
        CompoundTag kept = colony.kept(FishingContent.ID);
        return Reader.of(kept).blob("processing").map(ProcessingStates::load)
            .orElseGet(ProcessingStates::new);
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

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 300)
    public static void fishingPresenceStartsPersistsAndCompletesSortingAndPreserving(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 1, 2));
        clearArea(level, origin, 5, 5, 6);
        Set<BlockPos> cells = new LinkedHashSet<>();
        for (BlockPos pos : BlockPos.betweenClosed(origin, origin.offset(1, 0, 1))) {
            cells.add(pos.immutable());
        }
        BlockPos source = origin;
        BlockPos output = origin.offset(1, 0, 0);
        BlockPos sortStation = origin.offset(0, 0, 1);
        BlockPos preserveStation = origin.offset(1, 0, 1);
        chest(level, source, new ItemStack(Items.COD, 2));
        chest(level, output);
        level.setBlockAndUpdate(sortStation, Blocks.CRAFTING_TABLE.defaultBlockState());
        level.setBlockAndUpdate(preserveStation, Blocks.SMOKER.defaultBlockState());

        Colony colony = Colonies.mint(level.getServer());
        try {
            ColonyFront front = ColonyFront.of(colony);
            ColonyZone zone = front.addZone(level, FishingContent.FISHERY, cells, ColonySettings.empty())
                .orElseThrow(() -> new AssertionError("the fishing zone is added"));
            FishingPresence presence = colony.service(FishingContent.ID, FishingPresence.class)
                .orElseThrow(() -> new AssertionError("the fishing presence service is available"));
            presence.refresh(level.getServer());

            ProcessingStates started = states(colony);
            helper.assertTrue(started.of(zone.id(), SORTING).active().isPresent(),
                "the fishing presence starts sorting");
            helper.assertTrue(started.of(zone.id(), PRESERVING).active().isPresent(),
                "the fishing presence starts preserving");
            helper.assertValueEqual(started.of(zone.id(), SORTING).active().orElseThrow().recipe().getPath(),
                "sort_fish", "the sorting identity recipe is active");
            helper.assertValueEqual(started.of(zone.id(), PRESERVING).active().orElseThrow().recipe().getPath(),
                "preserve_fish", "the preserving identity recipe is active");
            helper.assertValueEqual(count(level, source, Items.COD), 0, "both fish were taken on start");
            helper.assertValueEqual(totalUnits(level, output), 0, "no output exists before the timers pass");
            CompoundTag kept = colony.kept(FishingContent.ID);
            helper.assertTrue(Reader.of(kept).child("made").isPresent(),
                "saving processing state keeps the made ledger blob");
            helper.assertTrue(Reader.of(kept).blob("processing").isPresent(),
                "the fishing presence persists processing state");

            ZoneView view = viewOf(front, level, zone.id());
            HoldingKind.Held held = new HoldingKind.Held(colony, zone.id(), zone.delegation(),
                WorldPos.of(level, origin), Optional.of(view), Optional.empty(),
                front.drawn(zone.id()).orElseGet(ColonySettings::empty));
            List<String> startKeys = keys(presence.lines(held, colony.view(level)));
            helper.assertTrue(startKeys.contains("folkways.processing.work.fish_sorting"),
                "the fishing card shows sorting: " + startKeys);
            helper.assertTrue(startKeys.contains("folkways.processing.work.fish_preserving"),
                "the fishing card shows preserving: " + startKeys);
            helper.assertTrue(startKeys.contains("folkways.processing.card.started"),
                "the fishing card shows started processing: " + startKeys);

            helper.startSequence().thenExecuteAfter(65, () -> {
                try {
                    FishingPresence reloaded = new FishingPresence(colony);
                    reloaded.refresh(level.getServer());
                    // A second refresh renders the settled state whether the earlier sweep or this one finished the runs.
                    reloaded.refresh(level.getServer());
                    ProcessingStates done = states(colony);
                    helper.assertTrue(done.of(zone.id(), SORTING).active().isEmpty(),
                        "sorting completes after its time");
                    helper.assertTrue(done.of(zone.id(), PRESERVING).active().isEmpty(),
                        "preserving completes after its time");
                    helper.assertValueEqual(done.of(zone.id(), SORTING).completed(), 1,
                        "one sorting run completed");
                    helper.assertValueEqual(done.of(zone.id(), PRESERVING).completed(), 1,
                        "one preserving run completed");
                    helper.assertValueEqual(count(level, output, Items.COD), 2,
                        "both fish reached the output chest");
                    helper.assertValueEqual(totalUnits(level, source), 0, "the source chest is empty");
                    helper.assertValueEqual(totalUnits(level, output), 2, "no extra item was produced");
                    helper.assertTrue(onlyItems(level, output, Set.of(Items.COD)),
                        "only the caught fish item is stored as output");
                    Set<Item> allowed = Set.of(Items.COD);
                    helper.assertTrue(onlyItems(level, source, allowed), "no extra item was left in the source");
                    List<String> doneKeys = keys(reloaded.lines(held, colony.view(level)));
                    helper.assertTrue(doneKeys.contains("folkways.processing.work.fish_sorting"),
                        "the fishing card keeps showing sorting: " + doneKeys);
                    helper.assertTrue(doneKeys.contains("folkways.processing.work.fish_preserving"),
                        "the fishing card keeps showing preserving: " + doneKeys);
                    helper.assertTrue(doneKeys.contains("folkways.processing.card.waiting_input"),
                        "the fishing card waits for more input after finishing: " + doneKeys);
                } finally {
                    ColonyFront.forget(colony.id());
                    colony.raze();
                }
                helper.succeed();
            });
        } catch (RuntimeException | Error failure) {
            ColonyFront.forget(colony.id());
            colony.raze();
            throw failure;
        }
    }
}
