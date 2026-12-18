package io.github.izakyl.folkways.core.quality.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import io.github.izakyl.folkways.core.front.engine.registry.FolkwaysDataComponents;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.SharedConstants;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Items;
import net.neoforged.fml.loading.LoadingModList;
import org.junit.BeforeClass;
import org.junit.Test;

public final class QualityFeedRuleTest {

    @BeforeClass
    @SuppressWarnings({"deprecation", "unchecked"})
    public static void bootstrap() {
        LoadingModList.of(List.of(), List.of(), List.of(), new ArrayList<>(), Map.of());
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        MappedRegistry<DataComponentType<?>> components =
            (MappedRegistry<DataComponentType<?>>) (Object) BuiltInRegistries.DATA_COMPONENT_TYPE;
        components.unfreeze();
        Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE,
            ResourceLocation.fromNamespaceAndPath("folkways_core", "quality"), FolkwaysDataComponents.QUALITY);
        components.freeze();
        QualityDefinitions.install();
    }

    @Test
    public void ordinaryFeedLeavesTheFacilityChanceRollUnchanged() {
        QualityFeedRule rule = QualityFeedRule.of(false);
        assertFalse("ordinary feed never activates the guarantee", rule.active());
        assertSame(QualityFeedRule.inactive(), rule);
        QualityRoll chance = QualityRoll.of(0.05D);
        assertSame("an inactive rule hands back the facility roll itself", chance, rule.roll(chance));
        for (int unit = 0; unit < 20; unit++) {
            assertEquals("ordinary feed does not force premium units", Optional.empty(),
                rule.roll(chance).roll(unit, Items.WHEAT, RandomSource.create(unit)));
        }
    }

    @Test
    public void allPremiumFeedGuaranteesEveryUnitWithoutDrawingRandomness() {
        QualityFeedRule rule = QualityFeedRule.of(true);
        assertTrue("all-premium feed activates the guarantee", rule.active());
        assertEquals("the guarantee writes the built-in premium quality", QualityDefinitions.PREMIUM_ID,
            rule.qualityId());

        QualityRoll roll = rule.roll(QualityRoll.of(0.0D));
        assertEquals("the guarantee replaces the chance with a full roll", 1.0D, roll.chance(), 0.0D);
        assertTrue("the guarantee covers animal products outside the random eligibility tag",
            roll.eligible(Items.LEATHER));
        assertTrue("the guarantee also covers eligible foods", roll.eligible(Items.MILK_BUCKET));

        RandomSource random = RandomSource.create(20261218L);
        for (int unit = 0; unit < 10; unit++) {
            assertEquals("every guaranteed unit comes out premium", Optional.of(QualityDefinitions.PREMIUM_ID),
                roll.roll(unit, Items.LEATHER, random));
        }
        double after = random.nextDouble();
        double fresh = RandomSource.create(20261218L).nextDouble();
        assertEquals("a guaranteed roll consumes no random numbers", fresh, after, 0.0D);

        QualityRoll plainChance = QualityRoll.of(0.0D);
        assertEquals("an active rule applies its guarantee over any facility roll", 1.0D,
            rule.roll(plainChance).chance(), 0.0D);
        assertEquals("an active rule keeps premium quality id", QualityDefinitions.PREMIUM_ID,
            rule.roll(plainChance).qualityId());
    }
}
