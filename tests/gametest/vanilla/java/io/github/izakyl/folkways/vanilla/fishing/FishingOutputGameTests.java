package io.github.izakyl.folkways.vanilla.fishing;

import io.github.izakyl.folkways.core.effect.Effects;
import io.github.izakyl.folkways.core.effect.Modifier;
import io.github.izakyl.folkways.core.front.api.PastDay;
import io.github.izakyl.folkways.core.quality.api.QualityApi;
import io.github.izakyl.folkways.core.quality.api.QualityDefinitions;
import io.github.izakyl.folkways.core.resident.api.Body;
import io.github.izakyl.folkways.core.testing.TestWorker;
import io.github.izakyl.folkways.core.world.api.Stances;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import io.github.izakyl.folkways.core.work.api.Outcome;
import io.github.izakyl.folkways.core.work.api.Worker;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.github.izakyl.folkways.vanilla.person.PersonBody;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.SimpleContainer;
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
public final class FishingOutputGameTests {

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(FishingOutputGameTests.class);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void catchRollsEachFishAndKeepsTheSchoolsCatch(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        UUID facility = new UUID(0L, 0x6D01L);
        BlockPos water = helper.absolutePos(new BlockPos(2, 2, 2));
        level.setBlock(water, Blocks.WATER.defaultBlockState(), 3);
        Spot spot = new Spot(WorldPos.of(level, water), Stances.WHEREVER, 20);
        CastNode node = new CastNode(UUID.randomUUID(), spot, () -> { }, new PastDay(), Optional.of(facility));
        helper.assertValueEqual(node.spec().facility(), Optional.of(facility),
            "fishing work carries the fishery id");
        helper.assertValueEqual(node.spec().doing(), FishingContent.FISHING, "fishing activity");
        Effects effects = Effects.of(List.of(
            new Effects.Part("school", Modifier.add(FishingContent.EXTRA_FISH, 1)),
            new Effects.Part("size", Modifier.add(FishingContent.SCHOOL_SIZE, 2))));
        Body body = PersonBody.RESIDENT.get().create(level);
        try {
            Worker worker = TestWorker.of(body).pack(new SimpleContainer(9)).effects(effects)
                .held(need -> new ItemStack(Items.FISHING_ROD));
            boolean found = false;
            for (long seed = 0; seed < 5000 && !found; seed++) {
                level.random.setSeed(seed);
                Outcome outcome = node.commit(level, worker);
                helper.assertTrue(outcome instanceof Outcome.Done, "the cast succeeds: " + outcome);
                List<ItemStack> made = ((Outcome.Done) outcome).made();
                int fish = 0;
                int premium = 0;
                boolean onlyFish = true;
                for (ItemStack stack : made) {
                    if (!WaterLoot.fish(stack)) {
                        onlyFish = false;
                        break;
                    }
                    fish += stack.getCount();
                    if (QualityApi.is(stack, QualityDefinitions.PREMIUM_ID)) {
                        premium += stack.getCount();
                    } else {
                        helper.assertTrue(QualityApi.id(stack).isEmpty(),
                            "ordinary fish carry no quality");
                    }
                }
                if (!onlyFish || fish != 3) {
                    continue;
                }
                if (premium > 0 && premium < fish) {
                    found = true;
                    helper.assertTrue(made.size() >= 2, "mixed fish are split into quality stacks");
                }
            }
            helper.assertTrue(found, "some seed catches three fish with mixed quality");
        } finally {
            body.mob().discard();
        }
        helper.succeed();
    }
}
