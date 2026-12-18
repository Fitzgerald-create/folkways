package io.github.izakyl.folkways.vanilla.mine;

import io.github.izakyl.folkways.core.base.persist.Reader;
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
public final class MineProcessingGameTests {

    private static final ResourceLocation SMELTING = ResourceLocation.fromNamespaceAndPath("folkways_vanilla",
        "mine_smelting");

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(MineProcessingGameTests.class);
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

    private static ProcessingStates.Entry entry(Colony colony, UUID zone, ResourceLocation work) {
        CompoundTag kept = colony.kept(MineContent.ID);
        return Reader.of(kept).blob("processing").map(ProcessingStates::load)
            .map(load -> load.of(zone, work)).orElseGet(ProcessingStates.Entry::empty);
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

    private static List<String> keys(List<io.github.izakyl.folkways.core.card.api.notice.Line> lines) {
        List<String> keys = new ArrayList<>();
        for (var line : lines) {
            if (line instanceof io.github.izakyl.folkways.core.card.api.notice.Line.Text text) {
                walk(text.component(), keys);
            }
        }
        return keys;
    }

    private static ZoneView viewOf(ColonyFront front, ServerLevel level, UUID zone) {
        return front.zonesIn(level).stream().filter(found -> found.id().equals(zone)).findFirst().orElseThrow();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 300)
    public static void minePresenceStartsPersistsAndCompletesSmelting(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(2, 1, 2));
        clearArea(level, origin, 5, 5, 6);
        Set<BlockPos> cells = new LinkedHashSet<>();
        for (BlockPos pos : BlockPos.betweenClosed(origin, origin.offset(1, 0, 1))) {
            cells.add(pos.immutable());
        }
        BlockPos source = origin;
        BlockPos output = origin.offset(1, 0, 0);
        BlockPos station = origin.offset(0, 0, 1);
        BlockPos fuelBlock = origin.offset(1, 0, 1);
        chest(level, source, new ItemStack(Items.RAW_IRON, 1), new ItemStack(Items.COAL, 1));
        chest(level, output);
        level.setBlockAndUpdate(station, Blocks.FURNACE.defaultBlockState());
        level.setBlockAndUpdate(fuelBlock, Blocks.CAMPFIRE.defaultBlockState());

        Colony colony = Colonies.mint(level.getServer());
        try {
            ColonyFront front = ColonyFront.of(colony);
            ColonyZone zone = front.addZone(level, MineContent.ID, cells, ColonySettings.empty())
                .orElseThrow(() -> new AssertionError("the mine zone is added"));
            MinePresence presence = colony.service(MineContent.ID, MinePresence.class)
                .orElseThrow(() -> new AssertionError("the mine presence service is available"));
            presence.refresh(level.getServer());

            ProcessingStates.Entry started = entry(colony, zone.id(), SMELTING);
            helper.assertTrue(started.active().isPresent(), "the mine presence starts the smelting work");
            helper.assertValueEqual(started.active().get().recipe().getPath(), "smelt_iron",
                "the iron recipe is active");
            helper.assertValueEqual(count(level, source, Items.RAW_IRON), 0, "raw iron is consumed on start");
            helper.assertValueEqual(count(level, source, Items.COAL), 0, "coal is consumed on start");
            helper.assertValueEqual(totalUnits(level, output), 0, "the output chest is empty while running");

            ZoneView view = viewOf(front, level, zone.id());
            HoldingKind.Held held = new HoldingKind.Held(colony, zone.id(), zone.delegation(),
                WorldPos.of(level, origin), Optional.of(view), Optional.empty(),
                front.drawn(zone.id()).orElseGet(ColonySettings::empty));
            List<String> startKeys = keys(presence.lines(held, colony.view(level)));
            helper.assertTrue(startKeys.contains("folkways.processing.work.mine_smelting"),
                "the mine card shows the smelting work: " + startKeys);
            helper.assertTrue(startKeys.contains("folkways.processing.card.started"),
                "the mine card shows the started smelting run: " + startKeys);
            helper.assertTrue(!startKeys.contains("folkways.mine.card.entry_not_ready"),
                "smelting is not shown as mechanism not ready once M14 is ready: " + startKeys);

            helper.startSequence().thenExecuteAfter(105, () -> {
                try {
                    MinePresence reloaded = new MinePresence(colony, level.getServer());
                    reloaded.refresh(level.getServer());
                    ProcessingStates.Entry done = entry(colony, zone.id(), SMELTING);
                    helper.assertTrue(done.active().isEmpty(), "the smelting run finishes after its time");
                    helper.assertValueEqual(done.completed(), 1, "one smelting run completed");
                    helper.assertValueEqual(done.lastOutput().get(ResourceLocation.withDefaultNamespace("iron_ingot")),
                        1, "the last output records one iron ingot");
                    helper.assertValueEqual(count(level, output, Items.IRON_INGOT), 1,
                        "one iron ingot reached the output chest");
                    helper.assertValueEqual(totalUnits(level, output), 1, "no byproduct reached storage");
                    helper.assertValueEqual(count(level, source, Items.RAW_IRON), 0, "source raw iron stays consumed");
                    helper.assertValueEqual(count(level, source, Items.COAL), 0, "source coal stays consumed");
                    List<String> doneKeys = keys(reloaded.lines(held, colony.view(level)));
                    helper.assertTrue(doneKeys.contains("folkways.processing.card.completed"),
                        "the mine card shows the completed smelting work: " + doneKeys);
                    helper.assertTrue(doneKeys.contains("folkways.mine.card.entry_active"),
                        "the mine card shows smelting active with M14: " + doneKeys);
                    helper.assertTrue(!doneKeys.contains("folkways.mine.card.entry_not_ready"),
                        "the mine card no longer shows smelting not ready: " + doneKeys);
                } finally {
                    ColonyFront.forget(colony.id());
                    colony.raze();
                    MineStyles.clearPublished();
                }
                helper.succeed();
            });
        } catch (RuntimeException | Error failure) {
            ColonyFront.forget(colony.id());
            colony.raze();
            MineStyles.clearPublished();
            throw failure;
        }
    }
}
