package io.github.izakyl.folkways.vanilla;

import io.github.izakyl.folkways.core.base.persist.HouseFreezes;
import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.build.BlueprintBuildOrder;
import io.github.izakyl.folkways.core.build.BuildContent;
import io.github.izakyl.folkways.core.build.BuildPresence;
import io.github.izakyl.folkways.core.build.Buildings;
import io.github.izakyl.folkways.core.build.Commissions;
import io.github.izakyl.folkways.core.build.DistrictGrowth;
import io.github.izakyl.folkways.core.build.district.District;
import io.github.izakyl.folkways.core.build.district.DistrictKinds;
import io.github.izakyl.folkways.core.build.district.DistrictLayout;
import io.github.izakyl.folkways.core.build.district.DistrictPlan;
import io.github.izakyl.folkways.core.build.district.DistrictPlan.Cell;
import io.github.izakyl.folkways.core.build.district.DistrictPlan.Lot;
import io.github.izakyl.folkways.core.build.district.DistrictPlan.Rect;
import io.github.izakyl.folkways.core.build.district.DistrictPlanner;
import io.github.izakyl.folkways.core.build.draft.Hint;
import io.github.izakyl.folkways.core.build.draft.Pattern;
import io.github.izakyl.folkways.core.build.draft.Patterns;
import io.github.izakyl.folkways.core.house.api.HouseGenerator;
import io.github.izakyl.folkways.core.house.api.HouseGeneratorSettings;
import io.github.izakyl.folkways.core.testing.AsyncWait;
import io.github.izakyl.folkways.core.testing.Cleanup;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder(FolkwaysVanillaMod.ID)
@PrefixGameTestTemplate(false)
public final class HouseHookupGameTests {

    private static final Map<String, String> BASELINE = Map.of("roof", "gable", "wing", "none", "porch", "none",
        "facade", "plain", "detail", "none");

    private static final String OTHER_WEIGHTS = """
        {
          "schema_version": 1,
          "style": "timber",
          "units": {
            "roof": [{"id": "flat", "weight": 1}],
            "wing": [{"id": "right", "weight": 1}],
            "porch": [{"id": "none", "weight": 1}],
            "facade": [{"id": "trimmed", "weight": 1}],
            "detail": [{"id": "none", "weight": 1}]
          }
        }
        """;

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(HouseHookupGameTests.class);
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 1200)
    public static void newTimberLotsGetGeneratorAndFixedRolesKeepPatterns(GameTestHelper helper) {
        var kind = DistrictKinds.find(ResourceLocation.parse("folkways_vanilla:residential")).orElseThrow();
        Set<Cell> cells = new HashSet<>();
        for (int x = 0; x < 150; x++) {
            for (int z = 0; z < 150; z++) {
                cells.add(new Cell(x, z));
            }
        }
        var plan = DistrictPlanner.plan(cells, DistrictPlan.EMPTY, kind.lots(), 9, List.of(), rect -> true);
        helper.assertTrue(plan.lots().size() >= 20, "large residential plan has at least twenty lots");
        CompoundTag timber = new CompoundTag();
        timber.putString("style", "timber");
        var lots = DistrictLayout.assign(kind, timber, DistrictPlan.EMPTY, plan.lots());
        helper.assertTrue(lots.stream().anyMatch(lot -> lot.role().equals("home") || lot.role().equals("small_home")),
            "new timber plan assigns homes");
        helper.assertTrue(lots.stream().anyMatch(lot -> lot.role().equals("tavern")), "new plan places a tavern");
        helper.assertTrue(lots.stream().anyMatch(lot -> lot.role().equals("well")), "new plan places a well");
        for (Lot lot : lots) {
            boolean generated = lot.generator().equals("house_generator");
            if (generated) {
                helper.assertTrue((lot.role().equals("home") || lot.role().equals("small_home"))
                        && lot.normal() == Direction.UP && !lot.local(),
                    "the generator goes only on new timber ground homes: " + lot);
            }
            if (lot.role().equals("home") || lot.role().equals("small_home")) {
                helper.assertTrue(generated, "new timber homes and cottages take the generator: " + lot);
            }
            if (lot.role().equals("well") || lot.role().equals("tavern") || lot.role().equals("shop")) {
                helper.assertFalse(generated, "fixed roles keep their fixed patterns: " + lot);
            }
        }

        CompoundTag jp = new CompoundTag();
        jp.putString("style", "jp");
        var jpLots = DistrictLayout.assign(kind, jp, DistrictPlan.EMPTY, plan.lots());
        helper.assertTrue(jpLots.stream().filter(lot -> lot.role().equals("home") || lot.role().equals("small_home"))
                .allMatch(lot -> lot.generator().equals("house_generator")),
            "new lots of another supported style also take the generator");
        helper.assertTrue(jpLots.stream().filter(lot -> lot.role().equals("well") || lot.role().equals("tavern")
                || lot.role().equals("shop")).allMatch(lot -> lot.generator().isEmpty()),
            "fixed roles keep their fixed patterns under another supported style");

        CompoundTag unknown = new CompoundTag();
        unknown.putString("style", "byzantine");
        var unknownLots = DistrictLayout.assign(kind, unknown, DistrictPlan.EMPTY, plan.lots());
        helper.assertTrue(unknownLots.stream().allMatch(lot -> lot.generator().isEmpty()),
            "unknown styles keep their fixed patterns");

        Lot oldHome = new Lot(new Rect(0, 0, 17, 17), Direction.NORTH, "home", 987654321L);
        List<Lot> mixed = new ArrayList<>(plan.lots());
        mixed.add(oldHome);
        var kept = DistrictLayout.assign(kind, timber,
            new DistrictPlan(Set.of(), List.of(oldHome), Set.of()), mixed);
        Lot keptOld = kept.stream().filter(lot -> lot.seed() == 987654321L).findFirst().orElseThrow();
        helper.assertTrue(keptOld.role().equals("home") && keptOld.generator().isEmpty(),
            "old assigned lots are not migrated to the generator");

        Lot localHome = new Lot(new Rect(50, 50, 17, 17), Direction.NORTH, "home", 111L,
            Direction.UP, Set.of(), true);
        var local = DistrictLayout.assign(kind, timber, DistrictPlan.EMPTY, List.of(localHome));
        helper.assertTrue(local.getFirst().generator().isEmpty(),
            "local mounted lots keep their fixed pattern");
        helper.succeed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 5000)
    public static void printedTimberHouseFreezesThroughReloadAndPersists(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        HouseGeneratorSettings.reload(manager(Map.of()));
        Cleanup.on(helper, () -> HouseGeneratorSettings.reload(level.getServer().getResourceManager()));
        var fixture = new DistrictGrowthGameTests.Fixture(helper, 18, 18, 64);
        fixture.road(18, true);
        UUID id = UUID.randomUUID();
        fixture.paint(id, "residential", fixture.rect(0, 1, 17, 17), new CompoundTag(), "print");
        Pattern pattern = Patterns.find(HouseGenerator.PATTERN).orElseThrow();
        String moduleVersion = HouseGenerator.moduleVersion(pattern);
        Map<BlockPos, BlockState> before = new HashMap<>();
        helper.startSequence()
            .thenWaitUntil(AsyncWait.until(helper, () -> {
                fixture.advance();
                return !DistrictGrowth.generating(fixture.colony, id);
            }, "printed timber house"))
            .thenExecute(() -> {
                District district = fixture.district(id);
                List<Lot> assigned = district.plan().lots().stream().filter(lot -> !lot.role().isEmpty()).toList();
                helper.assertValueEqual(assigned.size(), 1, "one assigned lot");
                Lot lot = assigned.getFirst();
                helper.assertTrue(lot.role().equals("home") || lot.role().equals("small_home"),
                    "residential lot is a home: " + lot.role());
                helper.assertValueEqual(lot.generator(), "house_generator", "new lot uses the generator");
                var houses = Buildings.all(fixture.colony).stream()
                    .filter(building -> building.source().equals("pattern:" + HouseGenerator.PATTERN)).toList();
                helper.assertValueEqual(houses.size(), 1, "one printed generator house");
                var house = houses.getFirst();
                HouseFreezes.Freeze freeze = HouseFreezes.find(fixture.colony, house.id()).orElseThrow();
                helper.assertValueEqual(freeze.pattern(), HouseGenerator.PATTERN, "frozen pattern");
                helper.assertValueEqual(freeze.style(), "timber", "frozen style");
                helper.assertValueEqual(freeze.seed(), lot.seed(), "frozen lot seed");
                helper.assertValueEqual(freeze.moduleVersion(), moduleVersion, "frozen module version");
                helper.assertValueEqual(freeze.settings(), HouseGeneratorSettings.defaults().fingerprint(),
                    "frozen settings fingerprint");
                helper.assertValueEqual(freeze.selection(), BASELINE, "frozen selection");
                helper.assertTrue(freeze.overrides().isEmpty(), "lot houses carry no per-lot overrides");
                helper.assertValueEqual(house.settings().getLong(HouseFreezes.KEY_SEED), lot.seed(),
                    "building settings carry the frozen seed");
                helper.assertValueEqual(house.settings().getCompound(HouseFreezes.KEY_SELECTION)
                    .getString("roof"), "gable", "building settings carry the selection");
                helper.assertValueEqual(HouseFreezes.decode(fixture.colony.kept(HouseFreezes.OWNER)),
                    List.of(freeze), "frozen record is persisted in the colony bag");
                helper.assertValueEqual(fixture.colony.kept(HouseFreezes.OWNER).getInt("version"), 1,
                    "house freeze bag format");

                District round = District.load(Reader.of(district.save()));
                helper.assertValueEqual(round.plan().lots(), district.plan().lots(),
                    "the generator field survives a district save and load");
                CompoundTag legacySaved = district.save();
                ListTag oldLots = new ListTag();
                for (int index = 0; index < legacySaved.getList("lots", Tag.TAG_COMPOUND).size(); index++) {
                    CompoundTag entry = legacySaved.getList("lots", Tag.TAG_COMPOUND).getCompound(index).copy();
                    entry.remove("generator");
                    oldLots.add(entry);
                }
                legacySaved.put("lots", oldLots);
                District legacy = District.load(Reader.of(legacySaved));
                helper.assertTrue(legacy.plan().lots().stream().allMatch(each -> each.generator().isEmpty()),
                    "old district records load without a generator");
                helper.assertValueEqual(legacy.plan().lots().stream().filter(each -> !each.role().isEmpty()).count(),
                    1L, "old district roles are kept");

                for (BlockPos cell : house.cells()) {
                    before.put(cell, level.getBlockState(cell));
                }
                HouseGeneratorSettings.reload(manager(Map.of(
                    "folkways_test:folkways/house_generator/config.json", OTHER_WEIGHTS)));
                helper.assertTrue(HouseGeneratorSettings.current().weight("roof", "flat") == 1
                    && HouseGeneratorSettings.current().weight("roof", "gable") == 0,
                    "reloaded weights differ from the frozen ones");
                DistrictGrowth.generate(level, fixture.colony, district, true, false, reason -> { });
            })
            .thenWaitUntil(AsyncWait.until(helper, () -> {
                fixture.advance();
                return !DistrictGrowth.generating(fixture.colony, id);
            }, "growth after reload"))
            .thenExecute(() -> {
                var houses = Buildings.all(fixture.colony).stream()
                    .filter(building -> building.source().equals("pattern:" + HouseGenerator.PATTERN)).toList();
                helper.assertValueEqual(houses.size(), 1, "no house is replaced or deformed after a reload");
                var house = houses.getFirst();
                for (BlockPos cell : house.cells()) {
                    helper.assertValueEqual(level.getBlockState(cell), before.get(cell),
                        "frozen house blocks are unchanged at " + cell);
                }
                helper.assertValueEqual(HouseFreezes.all(fixture.colony).size(), 1,
                    "the frozen record is not rewritten by a reload");
                HouseFreezes.Frozen frozen = HouseFreezes.frozen(house.settings()).orElseThrow();
                helper.assertValueEqual(frozen.seed(), house.settings().getLong(HouseFreezes.KEY_SEED),
                    "frozen preview seed");
                helper.assertValueEqual(frozen.weights().count("roof.gable"), 1,
                    "frozen redraw keeps the recorded gable roof");
                helper.assertValueEqual(frozen.weights().count("roof.flat"), 0,
                    "frozen redraw ignores the reloaded roof weight");
                fixture.close();
                HouseGeneratorSettings.reload(level.getServer().getResourceManager());
            }).thenSucceed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 5000)
    public static void printedJpHouseFreezesWithItsStyle(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        HouseGeneratorSettings.reload(manager(Map.of()));
        Cleanup.on(helper, () -> HouseGeneratorSettings.reload(level.getServer().getResourceManager()));
        var fixture = new DistrictGrowthGameTests.Fixture(helper, 26, 26, 64);
        fixture.road(26, true);
        UUID id = UUID.randomUUID();
        CompoundTag knobs = new CompoundTag();
        knobs.putString("style", "pattern:jp");
        fixture.paint(id, "residential", fixture.rect(0, 1, 25, 25), knobs, "print");
        Pattern pattern = Patterns.find(HouseGenerator.PATTERN).orElseThrow();
        String moduleVersion = HouseGenerator.moduleVersion(pattern);
        helper.startSequence()
            .thenWaitUntil(AsyncWait.until(helper, () -> {
                fixture.advance();
                return !DistrictGrowth.generating(fixture.colony, id);
            }, "printed jp house"))
            .thenExecute(() -> {
                District district = fixture.district(id);
                List<Lot> assigned = district.plan().lots().stream().filter(lot -> !lot.role().isEmpty()).toList();
                helper.assertTrue(!assigned.isEmpty(), "jp district assigns lots");
                helper.assertTrue(assigned.stream().allMatch(lot -> !lot.generator().isEmpty()),
                    "every assigned jp lot of this small district is a home with the generator: "
                        + assigned.stream().map(Lot::role).toList());
                var houses = Buildings.all(fixture.colony).stream()
                    .filter(building -> building.source().equals("pattern:" + HouseGenerator.PATTERN)).toList();
                helper.assertValueEqual(houses.size(), assigned.size(), "every jp lot prints one generator house");
                for (int index = 0; index < houses.size(); index++) {
                    var house = houses.get(index);
                    Lot lot = assigned.stream().filter(each -> each.seed()
                        == house.settings().getLong(HouseFreezes.KEY_SEED)).findFirst().orElseThrow();
                    helper.assertValueEqual(lot.generator(), "house_generator", "new jp lot uses the generator");
                    HouseFreezes.Freeze freeze = HouseFreezes.find(fixture.colony, house.id()).orElseThrow();
                    helper.assertValueEqual(freeze.pattern(), HouseGenerator.PATTERN, "frozen jp pattern");
                    helper.assertValueEqual(freeze.style(), "jp", "frozen jp style");
                    helper.assertValueEqual(freeze.seed(), lot.seed(), "frozen jp lot seed");
                    helper.assertValueEqual(freeze.moduleVersion(), moduleVersion, "frozen jp module version");
                    helper.assertValueEqual(house.settings().getString(HouseFreezes.KEY_STYLE), "jp",
                        "building settings carry the frozen jp style");
                    helper.assertValueEqual(freeze.selection(), BASELINE, "frozen jp selection");
                    HouseFreezes.Frozen frozen = HouseFreezes.frozen(house.settings()).orElseThrow();
                    helper.assertValueEqual(frozen.weights().choice("style").toString(), "pattern:jp",
                        "frozen redraw keeps the jp style");
                }
                fixture.close();
                HouseGeneratorSettings.reload(level.getServer().getResourceManager());
            }).thenSucceed();
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 3000)
    public static void manualHouseCommissionFreezesSeedAndOverrides(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        HouseGeneratorSettings.reload(manager(Map.of()));
        Cleanup.on(helper, () -> HouseGeneratorSettings.reload(level.getServer().getResourceManager()));
        var fixture = new DistrictGrowthGameTests.Fixture(helper, 15, 15, 96);
        fixture.colony.service(BuildContent.ID, BuildPresence.class).orElseThrow();
        BlockPos min = fixture.origin;
        BlockPos max = fixture.origin.offset(14, 0, 14);
        Direction facing = Direction.NORTH;
        Map<String, String> overrides = Map.of("roof", "hip", "detail", "chimney");
        long seed = 424242L;
        HouseGeneratorSettings effective = HouseGeneratorSettings.defaults().overridden(overrides);
        var expected = (HouseGenerator.Outcome.Placed) HouseGenerator.generate(level, min, max, facing, seed,
            effective);
        CompoundTag hint = new Hint.Zone(min, max).save();
        CompoundTag request = HouseFreezes.requestTag(seed, overrides);
        CompletableFuture<Commissions.Said> filed = Commissions.commissionHouse(level, fixture.colony,
            HouseGenerator.PATTERN, hint, request, facing, "Cottage", Optional.empty(), "", true);
        helper.startSequence()
            .thenWaitUntil(AsyncWait.until(helper, filed::isDone, "manual house commission"))
            .thenExecute(() -> {
                helper.assertTrue(filed.join().filed(), "manual house is filed: " + filed.join().message());
                var order = Reader.of(fixture.colony.kept(BuildContent.ID).getCompound("book"))
                    .children("buildOrders").stream()
                    .map(entry -> BlueprintBuildOrder.load(entry, level.registryAccess()).orElseThrow())
                    .findFirst().orElseThrow();
                helper.assertTrue(BuildPresence.outstandingDistrictOrders(fixture.colony, Set.of(order.id()))
                    .contains(order.id()), "commissioned house order is open");
                HouseFreezes.Freeze freeze = HouseFreezes.find(fixture.colony, order.id()).orElseThrow();
                helper.assertValueEqual(freeze.pattern(), HouseGenerator.PATTERN, "manual frozen pattern");
                helper.assertValueEqual(freeze.style(), "timber", "manual frozen style");
                helper.assertValueEqual(freeze.seed(), seed, "manual frozen seed");
                helper.assertValueEqual(freeze.overrides(), overrides, "manual frozen overrides");
                helper.assertValueEqual(freeze.selection(), expected.units().asMap(), "manual frozen selection");
                helper.assertValueEqual(freeze.moduleVersion(), expected.moduleVersion(), "manual module version");
                helper.assertValueEqual(freeze.settings(), effective.fingerprint(), "manual settings fingerprint");
                helper.assertValueEqual(HouseFreezes.decode(fixture.colony.kept(HouseFreezes.OWNER)),
                    List.of(freeze), "manual freeze is persisted in the colony bag");

                CompoundTag draftedSettings = Reader.of(fixture.colony.kept(BuildContent.ID)).children("drafted")
                    .stream().filter(entry -> entry.uuid("order").map(order.id()::equals).orElse(false))
                    .map(entry -> entry.blob("settings").orElseThrow()).findFirst().orElseThrow();
                helper.assertTrue(draftedSettings.contains(HouseFreezes.KEY_SEED, Tag.TAG_LONG),
                    "drafted settings carry the frozen seed");
                helper.assertTrue(draftedSettings.contains(HouseFreezes.KEY_SELECTION, Tag.TAG_COMPOUND),
                    "drafted settings carry the frozen selection");
                helper.assertTrue(draftedSettings.contains(HouseFreezes.KEY_OVERRIDES, Tag.TAG_COMPOUND),
                    "drafted settings carry the player overrides");
                HouseFreezes.remember(fixture.colony, order.id(), draftedSettings);
                helper.assertValueEqual(HouseFreezes.all(fixture.colony).size(), 1,
                    "recording the same freeze again is idempotent");

                HouseGeneratorSettings.reload(manager(Map.of(
                    "folkways_test:folkways/house_generator/config.json", OTHER_WEIGHTS)));
                HouseFreezes.Frozen frozen = HouseFreezes.frozen(draftedSettings).orElseThrow();
                helper.assertValueEqual(frozen.seed(), seed, "frozen redraw seed");
                helper.assertValueEqual(frozen.weights().count("roof.hip"), 1, "frozen roof override");
                helper.assertValueEqual(frozen.weights().count("roof.flat"), 0,
                    "frozen roof ignores the reloaded weights");
                helper.assertValueEqual(frozen.weights().count("wing.none"), 1, "frozen wing baseline");
                helper.assertValueEqual(frozen.weights().count("detail.chimney"), 1, "frozen detail override");
                helper.assertValueEqual(frozen.weights().count("detail.none"), 0,
                    "frozen detail ignores the reloaded weights");
                var redrawn = (HouseGenerator.Outcome.Placed) HouseGenerator.generate(level, min, max, facing,
                    frozen.seed(), HouseGeneratorSettings.forced(freeze.style(), freeze.selection()).orElseThrow());
                helper.assertValueEqual(redrawn.cells(), expected.cells(),
                    "frozen settings redraw the confirmed house exactly");
                fixture.close();
                HouseGeneratorSettings.reload(level.getServer().getResourceManager());
            }).thenSucceed();
    }

    private static ResourceManager manager(Map<String, String> files) {
        Map<ResourceLocation, Resource> resources = new LinkedHashMap<>();
        files.forEach((key, text) -> resources.put(ResourceLocation.parse(key), resource(text)));
        return new ResourceManager() {
            @Override
            public Set<String> getNamespaces() {
                return resources.keySet().stream().map(ResourceLocation::getNamespace).collect(Collectors.toSet());
            }

            @Override
            public List<Resource> getResourceStack(ResourceLocation location) {
                Resource found = resources.get(location);
                return found == null ? List.of() : List.of(found);
            }

            @Override
            public Map<ResourceLocation, Resource> listResources(String path, Predicate<ResourceLocation> filter) {
                String prefix = path + "/";
                Map<ResourceLocation, Resource> listed = new LinkedHashMap<>();
                resources.forEach((id, resource) -> {
                    if (id.getPath().startsWith(prefix) && filter.test(id)) {
                        listed.put(id, resource);
                    }
                });
                return listed;
            }

            @Override
            public Map<ResourceLocation, List<Resource>> listResourceStacks(String path,
                    Predicate<ResourceLocation> filter) {
                Map<ResourceLocation, List<Resource>> listed = new LinkedHashMap<>();
                listResources(path, filter).forEach((id, resource) -> listed.put(id, List.of(resource)));
                return listed;
            }

            @Override
            public Stream<PackResources> listPacks() {
                return Stream.empty();
            }

            @Override
            public Optional<Resource> getResource(ResourceLocation location) {
                return Optional.ofNullable(resources.get(location));
            }
        };
    }

    private static Resource resource(String text) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        return new Resource(null, () -> new ByteArrayInputStream(bytes));
    }
}
