package io.github.izakyl.folkways.vanilla.person.living;

import io.github.izakyl.folkways.core.build.Building;
import io.github.izakyl.folkways.core.build.Buildings;
import io.github.izakyl.folkways.core.build.Marks;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.metric.api.FacilityMetric;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricField;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricSettings;
import io.github.izakyl.folkways.core.metric.api.FacilityMetricSource;
import io.github.izakyl.folkways.core.preset.api.LifePreset;
import io.github.izakyl.folkways.core.street.api.FootfallSource;
import io.github.izakyl.folkways.core.street.api.StreetCrowdPlan;
import io.github.izakyl.folkways.core.street.api.StreetCrowdPlans;
import io.github.izakyl.folkways.core.street.api.StreetCrowdSettings;
import io.github.izakyl.folkways.core.street.api.StreetScenerySource;
import io.github.izakyl.folkways.core.testing.Cleanup;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The three experience tiers on a live server: they move the street crowd layer and the two regional mood sources
 * together, a data pack still wins over any field it names, and going back to quiet leaves nothing behind.
 */
@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class LifePresetGameTests {

    private static final ResourceLocation FAMILY =
        ResourceLocation.fromNamespaceAndPath(FolkwaysVanillaMod.ID, "life_preset_family");

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(LifePresetGameTests.class);
    }

    @GameTest(template = "empty_large", templateNamespace = "folkways_core", timeoutTicks = 300)
    public static void tiersMoveStreetCrowdAndMoodTogetherAndQuietLeavesNothingBehind(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ResourceManager real = level.getServer().getResourceManager();
        Colony colony = Colonies.mint(level.getServer());
        FacilityMetricField.clear();
        LifePreset.select(LifePreset.LIFE);
        StreetCrowdSettings.reload(real);
        FacilityMetricSettings.reload(real);
        FacilityMetricMoodSettings.reload(real);
        Cleanup.on(helper, () -> {
            LifePreset.select(LifePreset.DEFAULT);
            FacilityMetricField.clear();
            StreetCrowdSettings.reload(real);
            FacilityMetricSettings.reload(real);
            FacilityMetricMoodSettings.reload(real);
            StreetCrowdPlans.forget();
            ColonyFront.forget(colony.id());
            colony.raze();
        });

        helper.assertValueEqual(LifePreset.current(), LifePreset.LIFE, "a game that chose nothing runs on life");
        Building recorded = road(level, colony, helper.absolutePos(new BlockPos(8, 2, 8)).atY(120));
        List<Integer> bareLife = targets(level, colony, recorded.id());
        helper.assertTrue(bareLife.stream().allMatch(target -> target == 0),
            "the life tier leaves a bare street without walkers: " + bareLife);

        // A decorated facility beside the road, and a venue, so both regional mood sources have something to read.
        BlockPos base = helper.absolutePos(new BlockPos(8, 2, 8)).atY(120);
        FacilityMetricField.register(FacilityMetric.SCENERY, new FacilityMetricSource(
            ResourceLocation.fromNamespaceAndPath("folkways_test", "scenery"), FAMILY, Set.of(),
            FacilityMetric.SCENERY, 8.0D, level.dimension(), base.east(11).south(3)));
        FacilityMetricField.register(FacilityMetric.LEISURE, new FacilityMetricSource(
            ResourceLocation.fromNamespaceAndPath("folkways_test", "venue"), FAMILY, Set.of(),
            FacilityMetric.LEISURE, 8.0D, level.dimension(), base.east(11).south(3)));
        List<Integer> besideLife = targets(level, colony, recorded.id());
        helper.assertTrue(besideLife.stream().allMatch(target -> target >= 1),
            "the life tier carries walkers beside scenery: " + besideLife);
        int sceneryLife = FacilityMetricMoodSource.amount(level, FacilityMetric.SCENERY);
        int leisureLife = FacilityMetricMoodSource.amount(level, FacilityMetric.LEISURE);
        helper.assertTrue(sceneryLife > 0 && leisureLife > 0,
            "the life tier lets both regional mood sources reach resident mood: " + sceneryLife + " / " + leisureLife);

        LifePreset.select(LifePreset.QUIET);
        helper.assertValueEqual(StreetCrowdSettings.current().baseDensity(), 0.0D, "quiet takes base density to zero");
        helper.assertValueEqual(StreetCrowdSettings.current().sceneryWeight(), 0.0D,
            "quiet takes the scenery weight to zero");
        helper.assertValueEqual(FacilityMetricSettings.current().localRadius(), 0.0D,
            "quiet takes the shared radius to zero");
        List<Integer> besideQuiet = targets(level, colony, recorded.id());
        helper.assertTrue(besideQuiet.stream().allMatch(target -> target == 0),
            "quiet carries no walker even beside scenery: " + besideQuiet);
        helper.assertValueEqual(FacilityMetricMoodSource.amount(level, FacilityMetric.SCENERY), 0,
            "quiet turns the scenery mood source off");
        helper.assertValueEqual(FacilityMetricMoodSource.amount(level, FacilityMetric.LEISURE), 0,
            "quiet turns the leisure mood source off");

        LifePreset.select(LifePreset.BUSTLING);
        FacilityMetricField.clear();
        List<Integer> bareBustling = targets(level, colony, recorded.id());
        helper.assertTrue(bareBustling.stream().allMatch(target -> target >= 1),
            "the bustling tier carries a walker on every segment of a bare street: " + bareBustling);

        LifePreset.select(LifePreset.QUIET);
        helper.assertTrue(targets(level, colony, recorded.id()).stream().allMatch(target -> target == 0),
            "back on quiet the street is quiet again");
        helper.assertValueEqual(FacilityMetricMoodSource.amount(level, FacilityMetric.SCENERY), 0,
            "back on quiet the scenery mood source is off again");
        helper.assertValueEqual(FacilityMetricMoodSource.amount(level, FacilityMetric.LEISURE), 0,
            "back on quiet the leisure mood source is off again");

        LifePreset.select(LifePreset.LIFE);
        FacilityMetricField.register(FacilityMetric.SCENERY, new FacilityMetricSource(
            ResourceLocation.fromNamespaceAndPath("folkways_test", "scenery"), FAMILY, Set.of(),
            FacilityMetric.SCENERY, 8.0D, level.dimension(), base.east(11).south(3)));
        FacilityMetricField.register(FacilityMetric.LEISURE, new FacilityMetricSource(
            ResourceLocation.fromNamespaceAndPath("folkways_test", "venue"), FAMILY, Set.of(),
            FacilityMetric.LEISURE, 8.0D, level.dimension(), base.east(11).south(3)));
        helper.assertValueEqual(targets(level, colony, recorded.id()), besideLife,
            "back on life the street reads exactly as it did before");
        helper.assertValueEqual(FacilityMetricMoodSource.amount(level, FacilityMetric.SCENERY), sceneryLife,
            "back on life the scenery mood reads exactly as it did before");
        helper.assertValueEqual(FacilityMetricMoodSource.amount(level, FacilityMetric.LEISURE), leisureLife,
            "back on life the leisure mood reads exactly as it did before");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void aFieldADataPackNamesWinsOverEveryTierAndNoTierTurnsSocialSwitchesOn(GameTestHelper helper) {
        ResourceManager real = helper.getLevel().getServer().getResourceManager();
        Cleanup.on(helper, () -> {
            LifePreset.select(LifePreset.DEFAULT);
            StreetCrowdSettings.reload(real);
            FacilityMetricSettings.reload(real);
            FacilityMetricMoodSettings.reload(real);
        });
        StreetCrowdSettings.reload(manager(Map.of("folkways_test:folkways/street_crowd/config.json",
            "{\"schema_version\": 1, \"base_density\": 0.9}")));
        FacilityMetricSettings.reload(manager(Map.of("folkways_test:folkways/metric/config.json",
            "{\"schema_version\": 1, \"local_radius\": 4.0}")));
        FacilityMetricMoodSettings.reload(manager(Map.of("folkways_test:folkways/metric/mood.json",
            "{\"schema_version\": 1, \"scenery\": {\"enabled\": false}}")));

        for (LifePreset preset : LifePreset.values()) {
            LifePreset.select(preset);
            helper.assertValueEqual(StreetCrowdSettings.current().baseDensity(), 0.9D,
                "a named base density wins over " + preset);
            helper.assertValueEqual(FacilityMetricSettings.current().localRadius(), 4.0D,
                "a named radius wins over " + preset);
            helper.assertFalse(FacilityMetricMoodSettings.current(FacilityMetric.SCENERY).enabled(),
                "a named scenery mood switch wins over " + preset);
            helper.assertTrue(FacilityMetricMoodSettings.current(FacilityMetric.LEISURE).enabled()
                    == (preset != LifePreset.QUIET),
                "the field the file leaves out follows " + preset);
        }

        ResidentPreferenceSettings.reload(real);
        ExclusiveHookSettings.reload(real);
        SocialTopicSettings.reload(real);
        for (LifePreset preset : LifePreset.values()) {
            LifePreset.select(preset);
            helper.assertFalse(ResidentPreferenceSettings.current().enabled(),
                "no tier switches resident preferences on: " + preset);
            helper.assertFalse(ExclusiveHookSettings.current().focusEnabled()
                    && ExclusiveHookSettings.current().isolationEnabled(),
                "no tier switches the Exclusive hook on: " + preset);
            helper.assertFalse(SocialTopicSettings.current().enabled(),
                "no tier switches resident topics on: " + preset);
        }
        helper.succeed();
    }

    private static Building road(ServerLevel level, Colony colony, BlockPos base) {
        CompoundTag settings = new CompoundTag();
        settings.putString("district:id", UUID.randomUUID().toString());
        List<BlockPos> surface = new ArrayList<>();
        for (int i = 0; i < 24; i++) {
            surface.add(base.east(i));
        }
        return Buildings.completed(colony, new Building(UUID.randomUUID(), "pattern:folkways_vanilla:road", settings,
            "Life preset street", WorldPos.of(level, base), Direction.NORTH, List.of(base),
            new Marks(Map.of("part:surface", surface)), level.getGameTime()));
    }

    private static List<Integer> targets(ServerLevel level, Colony colony, UUID owner) {
        StreetCrowdPlan plan = StreetCrowdPlans.plan(level, colony, StreetCrowdSettings.current(),
            StreetScenerySource.shared(), FootfallSource.nearbyBuildings()).plans().stream()
            .filter(each -> each.owner().equals(owner)).findFirst().orElseThrow();
        return plan.segments().stream().map(StreetCrowdPlan.SegmentPlan::target).toList();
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
