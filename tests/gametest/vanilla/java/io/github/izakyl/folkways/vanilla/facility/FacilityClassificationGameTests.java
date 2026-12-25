package io.github.izakyl.folkways.vanilla.facility;

import io.github.izakyl.folkways.core.building.api.BuildingProfile;
import io.github.izakyl.folkways.core.building.api.BuildingProfiles;
import io.github.izakyl.folkways.core.building.api.FacilityEffectKeys;
import io.github.izakyl.folkways.core.build.BuildContent;
import io.github.izakyl.folkways.core.facility.api.Operating;
import io.github.izakyl.folkways.core.front.api.FacilityCatalog;
import io.github.izakyl.folkways.core.front.api.FacilityPanel;
import io.github.izakyl.folkways.core.trait.api.TraitEffects;
import io.github.izakyl.folkways.core.leisure.api.LeisureFamilies;
import io.github.izakyl.folkways.core.leisure.api.LeisureFamily;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.github.izakyl.folkways.vanilla.farming.FarmingContent;
import io.github.izakyl.folkways.vanilla.fishing.FishingContent;
import io.github.izakyl.folkways.vanilla.forestry.ForestryContent;
import io.github.izakyl.folkways.vanilla.mine.MineContent;
import io.github.izakyl.folkways.vanilla.pasture.PastureContent;
import io.github.izakyl.folkways.vanilla.leisure.LeisureContent;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * W71: facility classification and panel convergence. Facilities are production or leisure; scenery is a trait or
 * metric rather than a facility category, and the old venue role and detail mode are gone. Zoo and aquarium
 * are leisure facilities whose scenery traits keep forming scenery, while production facilities keep their scenery
 * effects without becoming leisure. Role and category read from the facility instance so a future upgrade has an
 * interface, though no production-to-leisure trigger is implemented yet.
 */
@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder(FolkwaysVanillaMod.ID)
@PrefixGameTestTemplate(false)
public final class FacilityClassificationGameTests {

    private static final List<ResourceLocation> PRODUCTION_KINDS = List.of(
        FarmingContent.PLOT, PastureContent.PASTURE, PastureContent.APIARY, MineContent.ID,
        FishingContent.FISHERY, ForestryContent.FORESTRY);

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(FacilityClassificationGameTests.class);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void rolesAndCategoriesKeepOnlyProductionLeisureAndFilterViews(GameTestHelper helper) {
        List<String> roles = Arrays.stream(Operating.Role.values()).map(Enum::name).toList();
        helper.assertValueEqual(roles, List.of("PRODUCTION", "ROAD", "LEISURE"),
            "facility roles are production, road and leisure only");
        List<String> categories = Arrays.stream(FacilityCatalog.Category.values())
            .map(FacilityCatalog.Category::key).toList();
        helper.assertValueEqual(categories, List.of("production", "leisure", "areas", "networks", "problems"),
            "facility filters are production, leisure, areas, networks and problems with no scenery category");
        helper.assertTrue(EnumSet.allOf(FacilityCatalog.Category.class).stream()
                .noneMatch(category -> "scenery".equals(category.key())),
            "no scenery facility category exists");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void zooAndAquariumAreLeisureFacilitiesWithSceneryTraits(GameTestHelper helper) {
        for (ResourceLocation kind : List.of(LeisureContent.ZOO, LeisureContent.AQUARIUM)) {
            var categories = FacilityCatalog.categories(kind);
            helper.assertTrue(categories.contains(FacilityCatalog.Category.LEISURE),
                "zoo/aquarium " + kind + " is listed as leisure: " + categories);
            helper.assertTrue(!categories.contains(FacilityCatalog.Category.PRODUCTION),
                "zoo/aquarium " + kind + " is not listed as production: " + categories);
            helper.assertValueEqual(FacilityPanel.roleOf(kind), Operating.Role.LEISURE,
                "zoo/aquarium " + kind + " has the leisure role");
            helper.assertTrue(FacilityCatalog.kinds(FacilityCatalog.Category.LEISURE).contains(kind),
                "zoo/aquarium " + kind + " is queryable under the leisure category");
            LeisureFamily family = LeisureFamilies.required(kind);
            helper.assertTrue(family.implemented(), "zoo/aquarium " + kind + " stays implemented");
            long sceneryLevels = family.traits().stream()
                .flatMap(line -> line.levels().stream())
                .filter(level -> level.effect(TraitEffects.SCENERY) > 0.0D)
                .count();
            helper.assertTrue(sceneryLevels > 0,
                "zoo/aquarium " + kind + " keeps its scenery trait effects, levels=" + sceneryLevels);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void productionFacilitiesStayProductionAndKeepSceneryData(GameTestHelper helper) {
        for (ResourceLocation kind : PRODUCTION_KINDS) {
            var categories = FacilityCatalog.categories(kind);
            helper.assertTrue(categories.contains(FacilityCatalog.Category.PRODUCTION),
                "production kind " + kind + " is listed as production: " + categories);
            helper.assertTrue(!categories.contains(FacilityCatalog.Category.LEISURE),
                "production kind " + kind + " is not listed as leisure: " + categories);
            helper.assertValueEqual(FacilityPanel.roleOf(kind), Operating.Role.PRODUCTION,
                "production kind " + kind + " has the production role");
        }
        List<ResourceLocation> workKinds = FacilityCatalog.kinds(FacilityCatalog.Category.PRODUCTION);
        helper.assertTrue(workKinds.containsAll(PRODUCTION_KINDS),
            "work assignment and preferences still see every production kind: " + workKinds);
        helper.assertTrue(!workKinds.contains(LeisureContent.ZOO) && !workKinds.contains(LeisureContent.AQUARIUM),
            "zoo/aquarium are no longer production for work assignment: " + workKinds);
        helper.assertValueEqual(FacilityPanel.roleOf(BuildContent.ID), Operating.Role.ROAD,
            "the road kind keeps its road role");
        helper.assertTrue(!FacilityCatalog.categories(BuildContent.ID).contains(FacilityCatalog.Category.PRODUCTION)
                && !FacilityCatalog.categories(BuildContent.ID).contains(FacilityCatalog.Category.LEISURE),
            "roads are infrastructure, not production or leisure facilities");
        for (ResourceLocation profileId : List.of(FarmingContent.PLOT, PastureContent.PASTURE, MineContent.ID,
                FishingContent.FISHERY, ForestryContent.FORESTRY)) {
            BuildingProfile profile = BuildingProfiles.of(profileId)
                .orElseThrow(() -> new AssertionError("production building profile is loaded: " + profileId));
            boolean carriesScenery = profile.beauty().stream().anyMatch(beauty -> beauty.scenery() > 0.0D)
                || profile.nodes().stream().flatMap(node -> node.effects().stream())
                    .anyMatch(effect -> FacilityEffectKeys.SCENERY.equals(effect.stat()));
            helper.assertTrue(carriesScenery,
                "production facility " + profileId + " keeps its scenery data in a beauty entry or trait node");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 100)
    public static void instanceRoleAndCategoryReadCurrentFacilityState(GameTestHelper helper) {
        helper.assertTrue(Arrays.stream(Operating.class.getMethods())
                .anyMatch(method -> method.getName().equals("roleState")
                    && method.getParameterCount() == 0
                    && Optional.class.equals(method.getReturnType())),
            "Operating exposes an instance role state hook for future production-to-leisure upgrades");
        Operating upgraded = (Operating) Proxy.newProxyInstance(
            Operating.class.getClassLoader(), new Class<?>[] {Operating.class},
            (proxy, method, args) -> switch (method.getName()) {
                case "kind" -> FarmingContent.PLOT;
                case "role" -> Operating.Role.LEISURE;
                case "toString" -> "upgraded-production-kind";
                case "hashCode" -> 0;
                case "equals" -> proxy == args[0];
                default -> throw new UnsupportedOperationException(method.getName());
            });
        helper.assertValueEqual(FacilityPanel.roleOf(upgraded), Operating.Role.LEISURE,
            "roleOf reads the facility instance's current role");
        var categories = FacilityCatalog.categories(upgraded);
        helper.assertTrue(categories.contains(FacilityCatalog.Category.LEISURE)
                && !categories.contains(FacilityCatalog.Category.PRODUCTION),
            "instance categories follow its current role from production to leisure: " + categories);
        helper.succeed();
    }
}
