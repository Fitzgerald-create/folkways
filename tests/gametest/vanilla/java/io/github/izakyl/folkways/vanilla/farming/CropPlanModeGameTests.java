package io.github.izakyl.folkways.vanilla.farming;

import io.github.izakyl.folkways.core.front.api.FacilityDetail;
import io.github.izakyl.folkways.core.front.api.ZoneView;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyFront;
import io.github.izakyl.folkways.core.front.engine.colony.ColonySettings;
import io.github.izakyl.folkways.core.front.engine.colony.ColonyZone;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.parcel.api.CropPlan;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.ParcelRoles;
import io.github.izakyl.folkways.core.parcel.api.ParcelSettings;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class CropPlanModeGameTests {

    private static final ResourceLocation WHEAT = ResourceLocation.withDefaultNamespace("wheat");
    private static final ResourceLocation CARROTS = ResourceLocation.withDefaultNamespace("carrots");

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(CropPlanModeGameTests.class);
    }

    private static CompoundTag entry(UUID zone, String parcel, CompoundTag plan) {
        CompoundTag entry = new CompoundTag();
        entry.putUUID("zone", zone);
        entry.putString("parcel", parcel);
        entry.put("plan", plan);
        return entry;
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void farmPlanStoreKeepsOnePlanPerSubareaAndDropsBadEntries(GameTestHelper helper) {
        UUID zone = UUID.randomUUID();
        FarmPlans store = new FarmPlans();
        CropPlan first = CropPlan.single(WHEAT).withPreferPremium(true);
        CropPlan second = CropPlan.single(CARROTS);
        store.putPlan(zone, "a", first);
        store.putPlan(zone, "a", second);
        CompoundTag saved = store.save();
        helper.assertValueEqual(saved.getInt("format"), 2, "the plan store saves as format two");
        ListTag entries = saved.getList("plans", Tag.TAG_COMPOUND);
        helper.assertValueEqual(entries.size(), 1, "writing the same parcel twice leaves one plan");
        helper.assertValueEqual(entries.getCompound(0).getCompound("plan").getString("kind"), "SINGLE",
            "the replacement plan is kept");
        FarmPlans reloaded = FarmPlans.load(saved);
        helper.assertValueEqual(reloaded.plan(zone, "a"), second, "reload reads the last stored plan");

        CompoundTag legacy = new CompoundTag();
        legacy.putInt("format", 1);
        ListTag duplicated = new ListTag();
        duplicated.add(entry(zone, "a", CropPlan.single(WHEAT).save()));
        duplicated.add(entry(zone, "a", second.save()));
        CompoundTag bad = new CompoundTag();
        bad.putInt("format", 2);
        bad.putString("kind", "nursery");
        duplicated.add(entry(zone, "b", bad));
        CropPlan mixed = CropPlan.mixStripes(List.of(WHEAT, CARROTS)).withPreferPremium(true);
        duplicated.add(entry(zone, "c", mixed.save()));
        legacy.put("plans", duplicated);
        legacy.put("rotations", new ListTag());
        FarmPlans loaded = FarmPlans.load(legacy);
        helper.assertValueEqual(loaded.plan(zone, "a"), second, "duplicate entries keep the last");
        helper.assertTrue(loaded.plan(zone, "b") == null, "an unreadable plan entry is dropped without failing");
        helper.assertValueEqual(loaded.plan(zone, "c"), mixed,
            "other entries still load with their premium-first flag");
        CompoundTag resaved = loaded.save();
        helper.assertValueEqual(resaved.getInt("format"), 2, "a legacy store is rewritten as format two");
        helper.assertValueEqual(resaved.getList("plans", Tag.TAG_COMPOUND).size(), 2,
            "only the valid, deduplicated plans are written back");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core", timeoutTicks = 200)
    public static void farmCropPlanEffectsPublishKindAndAddSceneryOncePerParcel(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(new BlockPos(1, 1, 1)).atY(100);
        Set<BlockPos> cells = new LinkedHashSet<>();
        for (int x = 0; x < 4; x++) {
            for (int z = 0; z < 2; z++) {
                BlockPos cell = origin.offset(x, 0, z);
                level.setBlockAndUpdate(cell, Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(cell.above(), Blocks.AIR.defaultBlockState());
                cells.add(cell.immutable());
            }
        }
        Colony colony = Colonies.mint(level.getServer());
        try {
            ColonyFront front = ColonyFront.of(colony);
            ColonySettings settings = ColonySettings.empty()
                .with(FarmingContent.CROP, new ColonySettings.Value.Choice(WHEAT));
            ColonyZone zone = front.addZone(level, FarmingContent.PLOT, cells, settings).orElseThrow();
            front.addParcel(level, zone.id(), new Parcel("plot", ParcelRoles.CROP_PLOT, cells,
                ParcelSettings.empty(), Optional.of("Plot"))).orElseThrow();
            ZoneView view = ColonyFront.of(colony).zone(zone.id()).orElseThrow();

            helper.assertTrue(Math.abs(FarmCropPlanEffects.growth(CropPlan.Kind.MIX_CHECKER) - 0.05D) < 1.0E-9D,
                "checker adds the configured 5% growth");
            helper.assertTrue(Math.abs(FarmCropPlanEffects.growth(CropPlan.Kind.SINGLE)) < 1.0E-9D,
                "single adds no growth");
            helper.assertTrue(Math.abs(FarmCropPlanEffects.scenery(CropPlan.Kind.MIX_STRIPES) - 0.5D) < 1.0E-9D,
                "stripes adds the configured 0.5 scenery");
            helper.assertTrue(Math.abs(FarmCropPlanEffects.premium(CropPlan.Kind.ROTATION) - 0.01D) < 1.0E-9D,
                "rotation adds the configured 1pp premium chance");
            helper.assertTrue(Math.abs(FarmCropPlanEffects.output(CropPlan.Kind.ROTATION)) < 1.0E-9D,
                "rotation adds no output by default");

            FarmPlans plans = new FarmPlans();
            plans.putPlan(zone.id(), "plot", CropPlan.single(WHEAT));
            FarmCropPlanEffects.publish(zone.id(), Map.of("plot", CropPlan.Kind.SINGLE));
            helper.assertValueEqual(FarmCropPlanEffects.kind(zone.id(), Optional.of("plot")).orElseThrow(),
                CropPlan.Kind.SINGLE, "the published parcel mode is readable");
            helper.assertTrue(Math.abs(FarmCropPlanEffects.premium(zone.id(), Optional.of("plot"))) < 1.0E-9D,
                "a single plan adds no premium chance to its parcel");
            helper.assertTrue(Math.abs(FarmCropPlanEffects.premium(zone.id(), Optional.of("missing"))) < 1.0E-9D,
                "a parcel without a published mode reads zero");

            FarmStyles styles = new FarmStyles();
            FacilityDetail plain = styles.sceneryDetail(level, view, plans, FarmStyles.Neighborhood.NONE);
            helper.assertTrue(plain.scenery().isPresent(), "a planned farm yields a scenery reading: " + plain);
            double base = plain.scenery().orElseThrow();
            helper.assertTrue(Math.abs(base) < 1.0E-9D, "a single plan adds no scenery: " + base);
            plans.putPlan(zone.id(), "plot", CropPlan.mixStripes(List.of(WHEAT, CARROTS)));
            FacilityDetail striped = styles.sceneryDetail(level, view, plans, FarmStyles.Neighborhood.NONE);
            helper.assertTrue(striped.scenery().isPresent(), "a striped farm yields a scenery reading");
            helper.assertTrue(Math.abs(striped.scenery().orElseThrow() - 0.5D) < 1.0E-9D,
                "the striped parcel adds its configured 0.5 scenery: " + striped);
            plans.putPlan(zone.id(), "plot", CropPlan.fallow());
            FacilityDetail fallow = styles.sceneryDetail(level, view, plans, FarmStyles.Neighborhood.NONE);
            helper.assertTrue(Math.abs(fallow.scenery().orElse(0.0D) - base) < 1.0E-9D,
                "a fallow parcel keeps the base scenery: " + fallow);
        } finally {
            FarmCropPlanEffects.clear();
            ColonyFront.forget(colony.id());
            colony.raze();
        }
        helper.succeed();
    }
}
