package io.github.izakyl.folkways.vanilla.quality;

import io.github.izakyl.folkways.core.quality.api.QualityApi;
import io.github.izakyl.folkways.core.quality.api.QualityDefinitions;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.phys.AABB;
import com.mojang.authlib.GameProfile;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class QualityPropagationGameTests {

    private static final int COOK_TICKS = 240;

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(QualityPropagationGameTests.class);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void breadCarriesQualityOnlyWhenEveryEligibleIngredientIsPremium(GameTestHelper helper) {
        ServerPlayer player = mockPlayer(helper);
        CraftingMenu menu = menu(helper, player);
        menu.getSlot(1).set(premium(Items.WHEAT, 1));
        menu.getSlot(2).set(premium(Items.WHEAT, 1));
        menu.getSlot(3).set(premium(Items.WHEAT, 1));
        ItemStack result = menu.getSlot(0).getItem();
        helper.assertTrue(result.is(Items.BREAD) && result.getCount() == 1, "three wheat assemble bread: " + result);
        helper.assertTrue(isPremium(result), "three premium wheat make premium bread");

        menu.getSlot(1).set(menu.getSlot(1).getItem().copy());
        result = menu.getSlot(0).getItem();
        helper.assertTrue(result.is(Items.BREAD) && result.getCount() == 1 && isPremium(result),
            "recomputing the grid keeps exactly one premium bread");
        ItemStack taken = takeAll(menu, player);
        helper.assertTrue(taken.is(Items.BREAD) && taken.getCount() == 1 && isPremium(taken),
            "taking the result hands out the premium bread");
        helper.assertTrue(menu.getSlot(0).getItem().isEmpty(), "no second result remains after taking");
        assertGridEmpty(helper, menu);

        menu.getSlot(1).set(premium(Items.WHEAT, 1));
        menu.getSlot(2).set(premium(Items.WHEAT, 1));
        menu.getSlot(3).set(new ItemStack(Items.WHEAT, 1));
        result = menu.getSlot(0).getItem();
        helper.assertTrue(result.is(Items.BREAD) && result.getCount() == 1, "mixed wheat still assembles one bread");
        helper.assertTrue(!isPremium(result), "one ordinary wheat makes ordinary bread");
        taken = takeAll(menu, player);
        helper.assertTrue(taken.is(Items.BREAD) && taken.getCount() == 1 && !isPremium(taken),
            "the mixed batch is handed out ordinary");
        assertGridEmpty(helper, menu);
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void stewIgnoresItsBowlAndNeedsEveryEligibleMushroom(GameTestHelper helper) {
        ServerPlayer player = mockPlayer(helper);
        CraftingMenu menu = menu(helper, player);
        menu.getSlot(1).set(new ItemStack(Items.BOWL));
        menu.getSlot(2).set(premium(Items.BROWN_MUSHROOM, 1));
        menu.getSlot(3).set(premium(Items.RED_MUSHROOM, 1));
        ItemStack result = menu.getSlot(0).getItem();
        helper.assertTrue(result.is(Items.MUSHROOM_STEW) && isPremium(result),
            "an ordinary bowl does not block premium stew: " + result);
        ItemStack taken = takeAll(menu, player);
        helper.assertTrue(taken.is(Items.MUSHROOM_STEW) && taken.getCount() == 1 && isPremium(taken),
            "the premium stew is taken as premium");
        assertGridEmpty(helper, menu);

        menu.getSlot(1).set(new ItemStack(Items.BOWL));
        menu.getSlot(2).set(premium(Items.BROWN_MUSHROOM, 1));
        menu.getSlot(3).set(new ItemStack(Items.RED_MUSHROOM));
        result = menu.getSlot(0).getItem();
        helper.assertTrue(result.is(Items.MUSHROOM_STEW) && !isPremium(result),
            "one ordinary mushroom makes ordinary stew");
        takeAll(menu, player);
        assertGridEmpty(helper, menu);

        menu.getSlot(1).set(premium(Items.BOWL, 1));
        menu.getSlot(2).set(new ItemStack(Items.BROWN_MUSHROOM));
        menu.getSlot(3).set(new ItemStack(Items.RED_MUSHROOM));
        result = menu.getSlot(0).getItem();
        helper.assertTrue(result.is(Items.MUSHROOM_STEW) && !isPremium(result),
            "a quality bowl is not an eligible ingredient and cannot make the stew premium");
        takeAll(menu, player);
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void multiOutputRecipeGivesEveryUnitTheQuality(GameTestHelper helper) {
        ServerPlayer player = mockPlayer(helper);
        CraftingMenu menu = menu(helper, player);
        menu.getSlot(1).set(premium(Items.WHEAT, 1));
        menu.getSlot(2).set(premium(Items.COCOA_BEANS, 1));
        menu.getSlot(3).set(premium(Items.WHEAT, 1));
        ItemStack result = menu.getSlot(0).getItem();
        helper.assertTrue(result.is(Items.COOKIE) && result.getCount() == 8 && isPremium(result),
            "premium ingredients make eight premium cookies: " + result);
        ItemStack taken = takeAll(menu, player);
        helper.assertTrue(taken.is(Items.COOKIE) && taken.getCount() == 8 && isPremium(taken),
            "all eight cookies inherit the quality");
        ItemStack split = taken.split(3);
        helper.assertTrue(split.getCount() == 3 && isPremium(split) && taken.getCount() == 5 && isPremium(taken),
            "every split piece of the multi-output stack stays premium");
        assertGridEmpty(helper, menu);

        menu.getSlot(1).set(premium(Items.WHEAT, 1));
        menu.getSlot(2).set(new ItemStack(Items.COCOA_BEANS));
        menu.getSlot(3).set(premium(Items.WHEAT, 1));
        result = menu.getSlot(0).getItem();
        helper.assertTrue(result.is(Items.COOKIE) && result.getCount() == 8 && !isPremium(result),
            "one ordinary ingredient makes all eight cookies ordinary");
        takeAll(menu, player);
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void containersAndReturnedItemsDoNotCarryQuality(GameTestHelper helper) {
        ServerPlayer player = mockPlayer(helper);
        CraftingMenu menu = menu(helper, player);
        menu.getSlot(1).set(premium(Items.MILK_BUCKET, 1));
        menu.getSlot(2).set(premium(Items.MILK_BUCKET, 1));
        menu.getSlot(3).set(premium(Items.MILK_BUCKET, 1));
        menu.getSlot(4).set(premium(Items.SUGAR, 1));
        menu.getSlot(5).set(premium(Items.EGG, 1));
        menu.getSlot(6).set(premium(Items.SUGAR, 1));
        menu.getSlot(7).set(premium(Items.WHEAT, 1));
        menu.getSlot(8).set(premium(Items.WHEAT, 1));
        menu.getSlot(9).set(premium(Items.WHEAT, 1));
        ItemStack result = menu.getSlot(0).getItem();
        helper.assertTrue(result.is(Items.CAKE) && result.getCount() == 1 && isPremium(result),
            "the milk-bucket cake comes out premium: " + result);
        ItemStack taken = takeAll(menu, player);
        helper.assertTrue(taken.is(Items.CAKE) && taken.getCount() == 1 && isPremium(taken),
            "the premium cake is taken as premium");
        int buckets = 0;
        for (int slot = 1; slot <= 9; slot++) {
            ItemStack stack = menu.getSlot(slot).getItem();
            if (stack.isEmpty()) {
                continue;
            }
            helper.assertTrue(stack.is(Items.BUCKET) && stack.getCount() == 1,
                "only the empty buckets return to the grid: " + stack);
            helper.assertTrue(QualityApi.id(stack).isEmpty(), "the returned bucket carries no quality");
            buckets++;
        }
        helper.assertValueEqual(buckets, 3, "three milk buckets return three ordinary empty buckets");
        helper.assertTrue(menu.getSlot(0).getItem().isEmpty(), "no extra result remains after taking the cake");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void furnaceAndSmokerPassQualityFromTheSmeltedFood(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos furnacePos = helper.absolutePos(new BlockPos(1, 1, 1));
        level.setBlockAndUpdate(furnacePos, Blocks.FURNACE.defaultBlockState());
        AbstractFurnaceBlockEntity furnace = (AbstractFurnaceBlockEntity) level.getBlockEntity(furnacePos);
        furnace.setItem(0, premium(Items.BEEF, 1));
        furnace.setItem(1, new ItemStack(Items.COAL, 1));
        tickFurnace(helper, furnacePos, furnace, COOK_TICKS);
        ItemStack cooked = furnace.getItem(2);
        helper.assertTrue(cooked.is(Items.COOKED_BEEF) && cooked.getCount() == 1 && isPremium(cooked),
            "the furnace turns premium raw beef into one premium cooked beef: " + cooked);
        helper.assertTrue(furnace.getItem(0).isEmpty(), "the furnace consumes the input exactly once");
        tickFurnace(helper, furnacePos, furnace, 20);
        helper.assertTrue(furnace.getItem(2).getCount() == 1 && isPremium(furnace.getItem(2)),
            "extra furnace ticks do not duplicate or reapply the result");
        ItemStack removed = furnace.removeItem(2, 1);
        helper.assertTrue(isPremium(removed) && furnace.getItem(2).isEmpty(),
            "the premium cooked beef leaves the output slot empty");

        furnace.setItem(0, new ItemStack(Items.BEEF, 1));
        tickFurnace(helper, furnacePos, furnace, COOK_TICKS);
        ItemStack ordinary = furnace.getItem(2);
        helper.assertTrue(ordinary.is(Items.COOKED_BEEF) && ordinary.getCount() == 1 && !isPremium(ordinary),
            "ordinary raw beef cooks into ordinary cooked beef: " + ordinary);

        BlockPos smokerPos = helper.absolutePos(new BlockPos(3, 1, 1));
        level.setBlockAndUpdate(smokerPos, Blocks.SMOKER.defaultBlockState());
        AbstractFurnaceBlockEntity smoker = (AbstractFurnaceBlockEntity) level.getBlockEntity(smokerPos);
        smoker.setItem(0, premium(Items.BEEF, 1));
        smoker.setItem(1, new ItemStack(Items.COAL, 1));
        tickFurnace(helper, smokerPos, smoker, COOK_TICKS);
        ItemStack smoked = smoker.getItem(2);
        helper.assertTrue(smoked.is(Items.COOKED_BEEF) && smoked.getCount() == 1 && isPremium(smoked),
            "the smoker turns premium raw beef into one premium cooked beef: " + smoked);
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void campfireCooksPremiumAndOrdinaryFoodSeparately(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(1, 1, 1));
        level.setBlockAndUpdate(pos, Blocks.CAMPFIRE.defaultBlockState());
        CampfireBlockEntity campfire = (CampfireBlockEntity) level.getBlockEntity(pos);
        helper.assertTrue(campfire != null, "the campfire block entity exists");
        helper.assertTrue(campfire.placeFood(null, premium(Items.BEEF, 1), 1),
            "premium raw beef goes onto the campfire");
        helper.assertTrue(campfire.placeFood(null, new ItemStack(Items.BEEF, 1), 1),
            "ordinary raw beef goes onto the campfire");
        CampfireBlockEntity.cookTick(level, pos, level.getBlockState(pos), campfire);
        var drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(2.0D),
            entity -> entity.getItem().is(Items.COOKED_BEEF));
        int total = drops.stream().mapToInt(entity -> entity.getItem().getCount()).sum();
        int premium = drops.stream().filter(entity -> isPremium(entity.getItem()))
            .mapToInt(entity -> entity.getItem().getCount()).sum();
        helper.assertValueEqual(total, 2, "both campfire pieces finish cooking");
        helper.assertValueEqual(premium, 1, "only the premium piece cooks into premium cooked beef");
        helper.assertTrue(campfire.getItems().stream().allMatch(ItemStack::isEmpty),
            "finished campfire slots are cleared");
        helper.succeed();
    }

    private static void tickFurnace(GameTestHelper helper, BlockPos pos, AbstractFurnaceBlockEntity furnace,
        int ticks) {
        for (int i = 0; i < ticks; i++) {
            AbstractFurnaceBlockEntity.serverTick(helper.getLevel(), pos,
                helper.getLevel().getBlockState(pos), furnace);
        }
    }

    private static CraftingMenu menu(GameTestHelper helper, ServerPlayer player) {
        return new CraftingMenu(0, player.getInventory(),
            net.minecraft.world.inventory.ContainerLevelAccess.create(helper.getLevel(),
                helper.absolutePos(new BlockPos(2, 1, 2))));
    }

    private static ServerPlayer mockPlayer(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        GameProfile profile = new GameProfile(UUID.randomUUID(), "w7-quality-test");
        CommonListenerCookie cookie = CommonListenerCookie.createInitial(profile, false);
        ServerPlayer player = new ServerPlayer(server, level, profile, cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        player.connection = new ServerGamePacketListenerImpl(server, connection, player, cookie);
        return player;
    }

    private static ItemStack takeAll(CraftingMenu menu, ServerPlayer player) {
        ItemStack result = menu.getSlot(0).getItem();
        int count = result.getCount();
        if (count <= 0) {
            return ItemStack.EMPTY;
        }
        return menu.getSlot(0).safeTake(count, Integer.MAX_VALUE, player);
    }

    private static void assertGridEmpty(GameTestHelper helper, CraftingMenu menu) {
        for (int slot = 1; slot <= 9; slot++) {
            helper.assertTrue(menu.getSlot(slot).getItem().isEmpty(),
                "crafting grid slot " + slot + " was consumed");
        }
    }

    private static ItemStack premium(Item item, int count) {
        ItemStack stack = new ItemStack(item, count);
        QualityApi.set(stack, QualityDefinitions.PREMIUM_ID);
        return stack;
    }

    private static boolean isPremium(ItemStack stack) {
        return QualityApi.is(stack, QualityDefinitions.PREMIUM_ID);
    }
}
