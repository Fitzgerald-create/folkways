package io.github.izakyl.folkways.vanilla.farming;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import io.github.izakyl.folkways.core.build.district.District;
import io.github.izakyl.folkways.core.build.district.DistrictKinds;
import io.github.izakyl.folkways.core.build.district.DistrictPlan.Cell;
import io.github.izakyl.folkways.core.build.district.Districts;
import io.github.izakyl.folkways.core.build.district.SubareaPlans;
import io.github.izakyl.folkways.core.build.district.SubareaStates;
import io.github.izakyl.folkways.core.build.district.Subareas;
import io.github.izakyl.folkways.core.build.district.SurfaceCell;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.effect.Effects;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.parcel.api.CropPlan;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.parcel.api.SubareaCell;
import io.github.izakyl.folkways.core.plan.api.Grown;
import io.github.izakyl.folkways.core.resident.api.Body;
import io.github.izakyl.folkways.core.testing.Cleanup;
import io.github.izakyl.folkways.core.testing.TestWorker;
import io.github.izakyl.folkways.core.work.api.Ending;
import io.github.izakyl.folkways.core.work.api.Node;
import io.github.izakyl.folkways.core.work.api.Outcome;
import io.github.izakyl.folkways.core.work.api.Worker;
import io.github.izakyl.folkways.core.work.internal.Commit;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.github.izakyl.folkways.vanilla.person.PersonBody;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BeetrootBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The player entry to crop plans: choosing a plan for a farm subarea through {@link SubareaPlans} stores it and
 * changes what the farm presence plants and harvests (single, striped/checker mix, nursery, rotation and fallow);
 * harvest- and day-driven rotations advance and keep their cycle; and the built-in {@code farm.fallow} subarea state
 * gives the parcel the fallow role so a fallow bed is counted and the rotation entry can be met.
 */
@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class FarmPlanEntryGameTests {

    private static final ResourceLocation FARM = id("farm");
    private static final ResourceLocation FALLOW_STATE = id("farm.fallow");
    private static final ResourceLocation WHEAT = ResourceLocation.withDefaultNamespace("wheat");
    private static final ResourceLocation CARROTS = ResourceLocation.withDefaultNamespace("carrots");
    private static final ResourceLocation POTATOES = ResourceLocation.withDefaultNamespace("potatoes");
    private static final ResourceLocation BEETROOTS = ResourceLocation.withDefaultNamespace("beetroots");

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(FarmPlanEntryGameTests.class);
    }

    private record Planned(Node node, FarmNode.Chore chore, String parcelId, ResourceLocation crop, BlockPos cell) {
    }

    private static FarmNode.Chore choreOf(Node node) throws ReflectiveOperationException {
        var held = FarmNode.class.getDeclaredField("chore");
        held.setAccessible(true);
        return (FarmNode.Chore) held.get(node);
    }

    private static List<Planned> planned(List<Grown> goals) throws ReflectiveOperationException {
        List<Planned> plans = new ArrayList<>();
        for (Grown goal : goals) {
            for (Node node : goal.nodes()) {
                FarmNode.Chore chore = choreOf(node);
                plans.add(new Planned(node, chore, chore.job().parcelId(), chore.crop().id(),
                    chore.job().cell()));
            }
        }
        return plans;
    }

    private static FarmPresence presence(Colony colony) {
        return colony.service(FarmingContent.ID, FarmPresence.class).orElseThrow(
            () -> new AssertionError("the farming presence service is available"));
    }

    private static Worker worker(Body body, ItemStack held) {
        SimpleContainer pack = new SimpleContainer(9);
        var built = TestWorker.of(body).pack(pack).effects(Effects.NONE);
        return held.isEmpty() ? built : built.held(need -> held.copy());
    }

    private static void placeCrop(ServerLevel level, BlockPos ground, BlockState soil, BlockState above) {
        level.setBlockAndUpdate(ground, soil);
        level.setBlockAndUpdate(ground.above(), above);
    }

    private static BlockState wheat() {
        return Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 7);
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(FolkwaysVanillaMod.ID, path);
    }

    private static List<String> cropList(JsonObject plan) {
        List<String> crops = new ArrayList<>();
        for (JsonElement crop : plan.getAsJsonArray("crops")) {
            crops.add(crop.getAsString());
        }
        return crops;
    }

    private static void assertPlan(GameTestHelper helper, JsonObject plan, String kind, List<String> crops,
            String message) {
        helper.assertValueEqual(plan.get("kind").getAsString(), kind, message + " kind");
        helper.assertValueEqual(cropList(plan), crops, message + " crops");
    }

    private static Set<Cell> columns(Parcel parcel) {
        Set<Cell> columns = new HashSet<>();
        for (SubareaCell cell : parcel.subareaCells()) {
            columns.add(new Cell(cell.block().getX(), cell.block().getZ()));
        }
        return columns;
    }

    private static Parcel partWith(ServerLevel level, Colony colony, District district, Set<Cell> expected) {
        return Subareas.of(level, colony, district).subareas().stream()
            .filter(parcel -> columns(parcel).equals(expected)).findFirst()
            .orElseThrow(() -> new AssertionError("no subarea covers the expected columns"));
    }

    private static Set<Cell> block(Set<Cell> allowed, Set<Cell> used, int width, int depth) {
        int minX = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (Cell cell : allowed) {
            minX = Math.min(minX, cell.x());
            maxX = Math.max(maxX, cell.x());
            minZ = Math.min(minZ, cell.z());
            maxZ = Math.max(maxZ, cell.z());
        }
        for (int z = minZ; z + depth - 1 <= maxZ; z++) {
            for (int x = minX; x + width - 1 <= maxX; x++) {
                Set<Cell> candidate = new HashSet<>();
                for (int dx = 0; dx < width; dx++) {
                    for (int dz = 0; dz < depth; dz++) {
                        candidate.add(new Cell(x + dx, z + dz));
                    }
                }
                if (allowed.containsAll(candidate) && candidate.stream().noneMatch(used::contains)) {
                    return candidate;
                }
            }
        }
        throw new AssertionError("no free " + width + "x" + depth + " block inside the farm zone");
    }

    private static final class Yard implements AutoCloseable {
        final GameTestHelper helper;
        final ServerLevel level;
        final Colony colony;
        final BlockPos origin;

        Yard(GameTestHelper helper, int width, int depth) {
            this.helper = helper;
            this.level = helper.getLevel();
            this.colony = Colonies.mint(level.getServer());
            this.origin = helper.absolutePos(new BlockPos(0, 1, 0)).atY(32);
            for (int x = -1; x <= width; x++) {
                for (int z = -1; z <= depth; z++) {
                    BlockPos at = origin.offset(x, 0, z);
                    level.getChunkAt(at);
                    level.setBlockAndUpdate(at.below(), Blocks.GRASS_BLOCK.defaultBlockState());
                    level.setBlockAndUpdate(at, Blocks.AIR.defaultBlockState());
                    level.setBlockAndUpdate(at.above(), Blocks.AIR.defaultBlockState());
                }
            }
        }

        District farm(String crop) {
            CompoundTag knobs = new CompoundTag();
            knobs.putString("crop", crop);
            Set<Cell> cells = new HashSet<>();
            for (int x = 1; x <= 14; x++) {
                for (int z = 1; z <= 12; z++) {
                    cells.add(new Cell(origin.getX() + x, origin.getZ() + z));
                }
            }
            Set<SurfaceCell> surfaces = cells.stream().map(cell -> new SurfaceCell(
                new BlockPos(cell.x(), origin.getY() - 1, cell.z()), Direction.UP))
                .collect(Collectors.toSet());
            UUID id = UUID.randomUUID();
            var result = Districts.paintSurfaces(level, colony, id,
                DistrictKinds.find(FARM).orElseThrow(), knobs, 11, surfaces, false, false, false, "");
            helper.assertTrue(result.applied(), "the farm district is painted: " + result.reason());
            return Districts.all(colony).stream().filter(district -> district.id().equals(id)).findFirst()
                .orElseGet(() -> result.districts().getLast());
        }

        BlockPos ground(Cell cell) {
            return new BlockPos(cell.x(), origin.getY() - 1, cell.z());
        }

        @Override
        public void close() {
            ColonyFront.forget(colony.id());
            colony.raze();
            Subareas.forgetAll();
        }
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 1200)
    public static void planEntrySelectsPlansRefusesUnknownCropsAndChangesWork(GameTestHelper helper)
            throws Exception {
        Yard yard = new Yard(helper, 16, 14);
        Cleanup.on(helper, yard::close);
        District district = yard.farm("minecraft:wheat");
        Set<Cell> zone = ColonyFront.of(yard.colony).zone(district.id()).orElseThrow().cells().stream()
            .map(at -> new Cell(at.getX(), at.getZ())).collect(Collectors.toSet());
        Set<Cell> used = new HashSet<>();
        Set<Cell> first = block(zone, used, 4, 2);
        used.addAll(first);
        Set<Cell> second = block(zone, used, 4, 2);
        used.addAll(second);
        Set<Cell> third = block(zone, used, 4, 2);
        for (Set<Cell> cells : List.of(first, second, third)) {
            helper.assertTrue(Subareas.brush(yard.level, yard.colony, district, cells, false, null).applied(),
                "the farm subarea is brushed");
        }
        String a = partWith(yard.level, yard.colony, district, first).id();
        String b = partWith(yard.level, yard.colony, district, second).id();
        String c = partWith(yard.level, yard.colony, district, third).id();

        JsonObject initial = SubareaPlans.view(yard.level, yard.colony, district, a).orElseThrow();
        assertPlan(helper, initial, "SINGLE", List.of("minecraft:wheat"),
            "an unplanned farm parcel keeps the field crop");
        helper.assertTrue(SubareaPlans.crops(yard.level, yard.colony, district).contains(WHEAT)
                && SubareaPlans.crops(yard.level, yard.colony, district).contains(CARROTS),
            "the entry offers the farming crop catalogue");

        CropPlan stripes = CropPlan.mixStripes(List.of(WHEAT, CARROTS)).withPreferPremium(true);
        helper.assertTrue(SubareaPlans.apply(yard.level, yard.colony, district, a, stripes).applied(),
            "the striped mix is stored through the entry");
        CropPlan rotation = CropPlan.rotation(List.of(WHEAT, CARROTS), 5, CropPlan.Trigger.HARVEST, 1);
        helper.assertTrue(SubareaPlans.apply(yard.level, yard.colony, district, b, rotation).applied(),
            "the rotation is stored through the entry");
        CropPlan single = CropPlan.single(CARROTS).withPreferPremium(true);
        helper.assertTrue(SubareaPlans.apply(yard.level, yard.colony, district, c, single).applied(),
            "the single-crop plan is stored through the entry");

        JsonObject storedA = SubareaPlans.view(yard.level, yard.colony, district, a).orElseThrow();
        assertPlan(helper, storedA, "MIX_STRIPES", List.of("minecraft:wheat", "minecraft:carrots"),
            "the striped mix reads back");
        helper.assertTrue(storedA.get("prefer_premium").getAsBoolean(), "the stored mix keeps premium-first on");
        helper.assertValueEqual(storedA.get("kind_name").getAsString(),
            "folkways.district.plan.kind.mix_stripes", "the stored mix names its kind key");
        JsonObject effectsA = storedA.getAsJsonObject("effects");
        helper.assertTrue(Math.abs(effectsA.get("scenery").getAsDouble() - 0.5D) < 1.0E-9D,
            "the stored mix echoes its configured scenery: " + effectsA);
        helper.assertTrue(Math.abs(effectsA.get("premium_chance").getAsDouble() - 0.01D) < 1.0E-9D,
            "the stored mix echoes its configured premium chance: " + effectsA);
        helper.assertTrue(Math.abs(effectsA.get("growth_speed").getAsDouble()) < 1.0E-9D,
            "the stored mix echoes its configured growth speed: " + effectsA);
        helper.assertTrue(Math.abs(effectsA.get("output").getAsDouble()) < 1.0E-9D,
            "the stored mix echoes its configured output: " + effectsA);
        JsonObject storedB = SubareaPlans.view(yard.level, yard.colony, district, b).orElseThrow();
        assertPlan(helper, storedB, "ROTATION", List.of("minecraft:wheat", "minecraft:carrots"),
            "the rotation reads back");
        helper.assertValueEqual(storedB.get("trigger").getAsString(), "HARVEST", "the rotation keeps its trigger");
        helper.assertValueEqual(storedB.get("group").getAsInt(), 5, "the rotation keeps its group");
        helper.assertValueEqual(storedB.getAsJsonArray("periods").size(), 2,
            "the rotation keeps one period per step");
        helper.assertValueEqual(storedB.getAsJsonArray("periods").get(0).getAsInt(), 1,
            "the rotation's first step keeps its period");
        helper.assertValueEqual(storedB.get("growing").getAsString(), "minecraft:wheat",
            "the rotation grows its first crop in cycle zero");
        helper.assertFalse(storedB.get("prefer_premium").getAsBoolean(),
            "a rotation without the flag keeps premium-first off");
        JsonObject storedC = SubareaPlans.view(yard.level, yard.colony, district, c).orElseThrow();
        assertPlan(helper, storedC, "SINGLE", List.of("minecraft:carrots"), "the single crop reads back");
        helper.assertTrue(storedC.get("prefer_premium").getAsBoolean(),
            "the single crop keeps premium-first on");

        FarmPresence presence = presence(yard.colony);
        presence.refresh(yard.level.getServer());
        List<Planned> work = planned(presence.goals(yard.colony.view(yard.level)));
        Set<ResourceLocation> mixCrops = work.stream().filter(item -> a.equals(item.parcelId()))
            .map(Planned::crop).collect(Collectors.toSet());
        helper.assertTrue(mixCrops.equals(Set.of(WHEAT, CARROTS)),
            "the striped mix assigns both crops to its cells: " + mixCrops);
        Set<Cell> mixed = work.stream().filter(item -> a.equals(item.parcelId()))
            .map(item -> new Cell(item.cell().getX(), item.cell().getZ())).collect(Collectors.toSet());
        helper.assertValueEqual(mixed, first, "the mix covers its parcel cells");
        helper.assertTrue(work.stream().filter(item -> b.equals(item.parcelId()))
            .allMatch(item -> item.crop().equals(WHEAT)),
            "the rotation starts on wheat");
        helper.assertTrue(work.stream().filter(item -> c.equals(item.parcelId()))
            .allMatch(item -> item.crop().equals(CARROTS)),
            "the single crop plants its crop");
        helper.assertValueEqual(work.stream().filter(item -> c.equals(item.parcelId())).count(), 8L,
            "the single crop covers every cell of its parcel");
        helper.assertTrue(work.stream().filter(item -> a.equals(item.parcelId()))
            .allMatch(item -> item.chore.job().preferPremium()
                && item.chore.job().planKind() == CropPlan.Kind.MIX_STRIPES),
            "the striped parcel carries premium-first and its plan kind to its jobs");
        helper.assertTrue(work.stream().filter(item -> b.equals(item.parcelId()))
            .noneMatch(item -> item.chore.job().preferPremium()),
            "a rotation without the flag keeps premium-first off in its jobs");
        helper.assertTrue(work.stream().filter(item -> c.equals(item.parcelId()))
            .allMatch(item -> item.chore.job().preferPremium()
                && item.chore.job().planKind() == CropPlan.Kind.SINGLE),
            "the single parcel carries premium-first and its plan kind to its jobs");

        helper.assertValueEqual(SubareaPlans.apply(yard.level, yard.colony, district, a,
            CropPlan.single(ResourceLocation.withDefaultNamespace("not_a_crop"))).reason(), "unknown_crop",
            "an unknown crop is refused");
        helper.assertValueEqual(SubareaPlans.apply(yard.level, yard.colony, district, a,
            CropPlan.single(CropPlan.FALLOW_CROP)).reason(), "invalid_crop",
            "a single crop plan cannot use the fallow marker");
        helper.assertValueEqual(SubareaPlans.apply(yard.level, yard.colony, district, "missing",
            CropPlan.single(WHEAT)).reason(), "unknown_subarea", "an unknown subarea is refused");
        assertPlan(helper, SubareaPlans.view(yard.level, yard.colony, district, a).orElseThrow(), "MIX_STRIPES",
            List.of("minecraft:wheat", "minecraft:carrots"), "a refused plan leaves the stored plan as it was");

        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 1200)
    public static void planEntryRotationAdvancesByHarvestAndDays(GameTestHelper helper) throws Exception {
        Yard yard = new Yard(helper, 16, 14);
        Cleanup.on(helper, yard::close);
        District district = yard.farm("minecraft:wheat");
        Set<Cell> zone = ColonyFront.of(yard.colony).zone(district.id()).orElseThrow().cells().stream()
            .map(at -> new Cell(at.getX(), at.getZ())).collect(Collectors.toSet());
        Set<Cell> used = new HashSet<>();
        Set<Cell> first = block(zone, used, 4, 2);
        used.addAll(first);
        Set<Cell> second = block(zone, used, 4, 2);
        used.addAll(second);
        Set<Cell> third = block(zone, used, 4, 2);
        for (Set<Cell> cells : List.of(first, second, third)) {
            helper.assertTrue(Subareas.brush(yard.level, yard.colony, district, cells, false, null).applied(),
                "the farm subarea is brushed");
        }
        String a = partWith(yard.level, yard.colony, district, first).id();
        String b = partWith(yard.level, yard.colony, district, second).id();
        String c = partWith(yard.level, yard.colony, district, third).id();
        BlockPos standing = yard.ground(first.stream().sorted().findFirst().orElseThrow());
        placeCrop(yard.level, standing, Blocks.FARMLAND.defaultBlockState(), wheat());

        CropPlan harvest = CropPlan.rotation(List.of(WHEAT, CARROTS), 1, CropPlan.Trigger.HARVEST, 1);
        helper.assertTrue(SubareaPlans.apply(yard.level, yard.colony, district, a, harvest).applied(),
            "the harvest rotation is stored on the first parcel");
        helper.assertTrue(SubareaPlans.apply(yard.level, yard.colony, district, b, harvest).applied(),
            "the harvest rotation is stored on the second parcel");
        CropPlan days = CropPlan.rotation(List.of(WHEAT, POTATOES), 2, CropPlan.Trigger.DAYS, List.of(3, 5));
        helper.assertTrue(SubareaPlans.apply(yard.level, yard.colony, district, c, days).applied(),
            "the day rotation is stored on the third parcel");
        JsonObject storedDays = SubareaPlans.view(yard.level, yard.colony, district, c).orElseThrow();
        helper.assertValueEqual(storedDays.getAsJsonArray("periods").get(0).getAsInt(), 3,
            "the day rotation stores its first step length");
        helper.assertValueEqual(storedDays.getAsJsonArray("periods").get(1).getAsInt(), 5,
            "the day rotation stores its second step length");

        FarmPresence presence = presence(yard.colony);
        presence.refresh(yard.level.getServer());
        helper.assertValueEqual(SubareaPlans.view(yard.level, yard.colony, district, a).orElseThrow()
            .get("growing").getAsString(), "minecraft:wheat", "the first rotation member starts on wheat");
        helper.assertValueEqual(SubareaPlans.view(yard.level, yard.colony, district, b).orElseThrow()
            .get("offset").getAsInt(), 1, "the second rotation member takes the next offset");
        helper.assertValueEqual(SubareaPlans.view(yard.level, yard.colony, district, b).orElseThrow()
            .get("growing").getAsString(), "minecraft:carrots", "the second rotation member is offset to carrots");

        Planned harvestGoal = planned(presence.goals(yard.colony.view(yard.level))).stream()
            .filter(item -> a.equals(item.parcelId()) && item.node() instanceof HarvestNode).findFirst()
            .orElseThrow(() -> new AssertionError("the standing wheat has a harvest goal"));
        Body body = PersonBody.RESIDENT.get().create(yard.level);
        body.mob().setPos(harvestGoal.cell().getX() + .5, harvestGoal.cell().getY() + 1,
            harvestGoal.cell().getZ() + .5);
        try {
            helper.assertTrue(harvestGoal.node().planned(yard.level).isEmpty(), "the harvest can be planned");
            Outcome outcome = Commit.run(yard.level, harvestGoal.node(), worker(body, ItemStack.EMPTY));
            helper.assertTrue(outcome instanceof Outcome.Done, "the wheat is harvested: " + outcome);
            harvestGoal.node().ended(yard.level, new Ending.Done());
        } finally {
            body.mob().discard();
        }
        helper.assertValueEqual(presence.rotationCycle(district.id(), 1), 1,
            "a completed harvest turns the harvest rotation");
        JsonObject turnedA = SubareaPlans.view(yard.level, yard.colony, district, a).orElseThrow();
        helper.assertValueEqual(turnedA.get("cycle").getAsInt(), 1, "the first member reads the new cycle");
        helper.assertValueEqual(turnedA.get("growing").getAsString(), "minecraft:carrots",
            "the first member grows carrots in the new cycle");
        helper.assertValueEqual(SubareaPlans.view(yard.level, yard.colony, district, b).orElseThrow()
            .get("growing").getAsString(), "minecraft:wheat", "the second member wraps to wheat in the new cycle");

        long today = yard.level.getDayTime() / 24000L;
        yard.level.setDayTime((today + 3L) * 24000L);
        presence.refresh(yard.level.getServer());
        helper.assertValueEqual(presence.rotationCycle(district.id(), 2), 1,
            "three days turn the three-day rotation");
        JsonObject turnedC = SubareaPlans.view(yard.level, yard.colony, district, c).orElseThrow();
        helper.assertValueEqual(turnedC.get("growing").getAsString(), "minecraft:potatoes",
            "the day rotation grows the next crop after three days");
        helper.assertValueEqual(turnedC.get("progress").getAsInt(), 0, "the turned day cycle starts fresh");
        yard.level.setDayTime((today + 5L) * 24000L);
        presence.refresh(yard.level.getServer());
        helper.assertValueEqual(presence.rotationCycle(district.id(), 2), 1,
            "two days do not turn a five-day second step");
        helper.assertValueEqual(SubareaPlans.view(yard.level, yard.colony, district, c).orElseThrow()
            .get("progress").getAsInt(), 2, "two days are kept as rotation progress");
        yard.level.setDayTime((today + 8L) * 24000L);
        presence.refresh(yard.level.getServer());
        helper.assertValueEqual(presence.rotationCycle(district.id(), 2), 2,
            "the five-day second step turns the cycle on its own length");
        JsonObject turnedAgain = SubareaPlans.view(yard.level, yard.colony, district, c).orElseThrow();
        helper.assertValueEqual(turnedAgain.get("growing").getAsString(), "minecraft:wheat",
            "the cycle wraps back to wheat after the second step");
        helper.assertValueEqual(turnedAgain.get("progress").getAsInt(), 0, "the wrapped cycle starts fresh");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 1200)
    public static void fallowSubareaStatePutsTheParcelToRestAndCountsAFallowBed(GameTestHelper helper)
            throws Exception {
        Yard yard = new Yard(helper, 16, 14);
        Cleanup.on(helper, yard::close);
        District district = yard.farm("minecraft:wheat");
        Set<Cell> zone = ColonyFront.of(yard.colony).zone(district.id()).orElseThrow().cells().stream()
            .map(at -> new Cell(at.getX(), at.getZ())).collect(Collectors.toSet());
        Set<Cell> used = new HashSet<>();
        Set<Cell> first = block(zone, used, 4, 2);
        used.addAll(first);
        Set<Cell> second = block(zone, used, 4, 2);
        used.addAll(second);
        Set<Cell> third = block(zone, used, 4, 2);
        for (Set<Cell> cells : List.of(first, second, third)) {
            helper.assertTrue(Subareas.brush(yard.level, yard.colony, district, cells, false, null).applied(),
                "the farm subarea is brushed");
        }
        String a = partWith(yard.level, yard.colony, district, first).id();
        String b = partWith(yard.level, yard.colony, district, second).id();
        String c = partWith(yard.level, yard.colony, district, third).id();

        SubareaStates.Outcome fallow = SubareaStates.apply(yard.level, yard.colony, district, c, FALLOW_STATE);
        helper.assertTrue(fallow.applied(), "the fallow state is accepted: " + fallow.reason());
        Parcel resting = Subareas.explicit(yard.level, yard.colony, district, c).orElseThrow();
        helper.assertValueEqual(resting.role(), ParcelRoles.FALLOW, "the fallow state gives the fallow role");
        JsonObject plan = SubareaPlans.view(yard.level, yard.colony, district, c).orElseThrow();
        helper.assertValueEqual(plan.get("kind").getAsString(), "FALLOW", "the fallow parcel rests by default");
        helper.assertTrue(plan.get("resting").getAsBoolean(), "the fallow parcel reports itself resting");
        helper.assertTrue(!plan.has("growing"), "a resting fallow parcel grows no crop");

        CropPlan stripes = CropPlan.mixStripes(List.of(WHEAT, CARROTS));
        helper.assertTrue(SubareaPlans.apply(yard.level, yard.colony, district, a, stripes).applied(),
            "the first parcel takes a two-kind mix");
        CropPlan secondMix = CropPlan.mixStripes(List.of(POTATOES, BEETROOTS));
        helper.assertTrue(SubareaPlans.apply(yard.level, yard.colony, district, b, secondMix).applied(),
            "the second parcel takes the other two kinds");
        Map<ResourceLocation, BlockState> standing = new HashMap<>();
        standing.put(WHEAT, Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 7));
        standing.put(CARROTS, Blocks.CARROTS.defaultBlockState().setValue(CropBlock.AGE, 7));
        standing.put(POTATOES, Blocks.POTATOES.defaultBlockState().setValue(CropBlock.AGE, 7));
        standing.put(BEETROOTS, Blocks.BEETROOTS.defaultBlockState().setValue(BeetrootBlock.AGE, 3));
        List<Cell> planted = first.stream().sorted().limit(4).toList();
        List<ResourceLocation> kinds = List.of(WHEAT, CARROTS, POTATOES, BEETROOTS);
        for (int index = 0; index < planted.size(); index++) {
            placeCrop(yard.level, yard.ground(planted.get(index)), Blocks.FARMLAND.defaultBlockState(),
                standing.get(kinds.get(index)));
        }

        FarmPresence presence = presence(yard.colony);
        presence.refresh(yard.level.getServer());
        List<Planned> work = planned(presence.goals(yard.colony.view(yard.level)));
        helper.assertTrue(work.stream().noneMatch(item -> c.equals(item.parcelId())),
            "a fallow parcel has no planting or harvesting work");
        helper.assertTrue(work.stream().anyMatch(item -> a.equals(item.parcelId())),
            "the mixed parcels keep their work");

        ZoneView view = ColonyFront.of(yard.colony).zone(district.id()).orElseThrow();
        FarmStyles.Reading reading = FarmStyles.read(yard.level, view, 0, FarmStyles.MECHANISMS);
        double cropKinds = reading.metrics().self().of("crop_kinds").map(m -> m.value()).orElse(0.0);
        double cropBeds = reading.metrics().self().of("crop_beds").map(m -> m.value()).orElse(0.0);
        double fallowBeds = reading.metrics().self().of("fallow_beds").map(m -> m.value()).orElse(0.0);
        helper.assertTrue(cropKinds >= 4.0, "four crop kinds are counted: " + cropKinds);
        helper.assertTrue(cropBeds >= 2.0, "two planted beds are counted: " + cropBeds);
        helper.assertTrue(fallowBeds >= 1.0, "the fallow subarea is counted as a fallow bed: " + fallowBeds);
        helper.succeed();
    }

    private static JsonObject deskPlan(ServerPlayer player, Colony colony, JsonObject body) {
        try {
            Class<?> desk = Class.forName("io.github.izakyl.folkways.core.build.district.DistrictDesk");
            java.lang.reflect.Method method = desk.getDeclaredMethod("subareaPlan", ServerPlayer.class, Colony.class,
                JsonObject.class);
            method.setAccessible(true);
            return (JsonObject) method.invoke(null, player, colony, body);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("the district desk could not be asked for a subarea plan", failure);
        }
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 1200)
    public static void planEntryDeskRefusesRetiredNurseryAndEchoesEffects(GameTestHelper helper) {
        Yard yard = new Yard(helper, 16, 14);
        Cleanup.on(helper, yard::close);
        District district = yard.farm("minecraft:wheat");
        Set<Cell> zone = ColonyFront.of(yard.colony).zone(district.id()).orElseThrow().cells().stream()
            .map(at -> new Cell(at.getX(), at.getZ())).collect(Collectors.toSet());
        Set<Cell> first = block(zone, new HashSet<>(), 4, 2);
        helper.assertTrue(Subareas.brush(yard.level, yard.colony, district, first, false, null).applied(),
            "the farm subarea is brushed");
        String a = partWith(yard.level, yard.colony, district, first).id();
        ServerPlayer player = FakePlayerFactory.get(yard.level,
            new GameProfile(UUID.randomUUID(), "plan_desk"));
        player.moveTo(yard.origin.getX() + 1.5, yard.origin.getY(), yard.origin.getZ() + 1.5, 0f, 0f);

        JsonObject nursery = new JsonObject();
        nursery.addProperty("id", district.id().toString());
        nursery.addProperty("subarea", a);
        nursery.addProperty("action", "set");
        nursery.addProperty("kind", "nursery");
        JsonArray nurseryCrops = new JsonArray();
        nurseryCrops.add("minecraft:carrots");
        nursery.add("crops", nurseryCrops);
        JsonObject refused = deskPlan(player, yard.colony, nursery);
        helper.assertFalse(refused.get("applied").getAsBoolean(), "the retired nursery plan is refused");
        helper.assertValueEqual(refused.get("reason").getAsString(), "nursery_retired",
            "the refusal names the retired nursery mode");

        JsonObject stripes = new JsonObject();
        stripes.addProperty("id", district.id().toString());
        stripes.addProperty("subarea", a);
        stripes.addProperty("action", "set");
        stripes.addProperty("kind", "mix_stripes");
        stripes.addProperty("prefer_premium", true);
        JsonArray crops = new JsonArray();
        crops.add("minecraft:wheat");
        crops.add("minecraft:carrots");
        stripes.add("crops", crops);
        JsonObject stored = deskPlan(player, yard.colony, stripes);
        helper.assertTrue(stored.get("applied").getAsBoolean(), "a legal plan is stored through the desk: " + stored);
        JsonObject plan = stored.getAsJsonObject("crop_plan");
        helper.assertValueEqual(plan.get("kind").getAsString(), "MIX_STRIPES", "the desk echoes the stored kind");
        helper.assertTrue(plan.get("prefer_premium").getAsBoolean(), "the desk echoes premium-first on");
        JsonObject effects = plan.getAsJsonObject("effects");
        helper.assertTrue(Math.abs(effects.get("scenery").getAsDouble() - 0.5D) < 1.0E-9D,
            "the desk echoes the configured scenery: " + effects);
        helper.assertTrue(Math.abs(effects.get("premium_chance").getAsDouble() - 0.01D) < 1.0E-9D,
            "the desk echoes the configured premium chance: " + effects);
        JsonObject get = new JsonObject();
        get.addProperty("id", district.id().toString());
        get.addProperty("subarea", a);
        get.addProperty("action", "get");
        JsonObject read = deskPlan(player, yard.colony, get);
        helper.assertTrue(read.get("applied").getAsBoolean(), "the desk reads the stored plan back");
        helper.assertTrue(read.getAsJsonObject("crop_plan").get("prefer_premium").getAsBoolean(),
            "the read-back plan keeps premium-first on");
        helper.assertTrue(read.getAsJsonArray("crops").size() >= 2, "the desk lists the crop catalogue");
        JsonObject maturity = read.getAsJsonObject("maturity_days");
        helper.assertTrue(maturity.has("minecraft:wheat")
                && maturity.get("minecraft:wheat").getAsInt() > 0,
            "the desk reports wheat's approximate days to maturity: " + maturity);
        helper.assertTrue(maturity.has("minecraft:carrots")
                && maturity.get("minecraft:carrots").getAsInt() > 0,
            "the desk reports carrots' approximate days to maturity: " + maturity);

        JsonObject rotation = new JsonObject();
        rotation.addProperty("id", district.id().toString());
        rotation.addProperty("subarea", a);
        rotation.addProperty("action", "set");
        rotation.addProperty("kind", "rotation");
        rotation.addProperty("trigger", "DAYS");
        rotation.addProperty("group", 3);
        rotation.add("crops", crops.deepCopy());
        JsonArray periods = new JsonArray();
        periods.add(2);
        periods.add(3);
        rotation.add("periods", periods);
        JsonObject rotated = deskPlan(player, yard.colony, rotation);
        helper.assertTrue(rotated.get("applied").getAsBoolean(), "a rotation with per-step periods is stored: "
            + rotated);
        JsonObject rotatedPlan = rotated.getAsJsonObject("crop_plan");
        helper.assertValueEqual(rotatedPlan.getAsJsonArray("periods").size(), 2,
            "the desk echoes one period per rotation step");
        helper.assertValueEqual(rotatedPlan.getAsJsonArray("periods").get(0).getAsInt(), 2,
            "the desk echoes the first step's period");
        helper.assertValueEqual(rotatedPlan.getAsJsonArray("periods").get(1).getAsInt(), 3,
            "the desk echoes the second step's period");
        JsonObject readRotation = deskPlan(player, yard.colony, get);
        helper.assertValueEqual(readRotation.getAsJsonObject("crop_plan").getAsJsonArray("periods")
            .get(1).getAsInt(), 3, "the read-back rotation keeps its per-step periods");

        JsonObject wrongPeriods = new JsonObject();
        wrongPeriods.addProperty("id", district.id().toString());
        wrongPeriods.addProperty("subarea", a);
        wrongPeriods.addProperty("action", "set");
        wrongPeriods.addProperty("kind", "rotation");
        wrongPeriods.addProperty("trigger", "DAYS");
        wrongPeriods.add("crops", crops.deepCopy());
        JsonArray onePeriod = new JsonArray();
        onePeriod.add(2);
        wrongPeriods.add("periods", onePeriod);
        JsonObject refusedPeriods = deskPlan(player, yard.colony, wrongPeriods);
        helper.assertFalse(refusedPeriods.get("applied").getAsBoolean(),
            "a rotation with one period for two crops is refused");
        helper.assertValueEqual(refusedPeriods.get("reason").getAsString(), "invalid_plan",
            "the refusal names the invalid plan");
        helper.succeed();
    }
}
