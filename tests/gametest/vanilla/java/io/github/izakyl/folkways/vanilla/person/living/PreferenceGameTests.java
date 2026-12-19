package io.github.izakyl.folkways.vanilla.person.living;

import com.google.gson.JsonParser;
import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.effect.Effects;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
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
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class PreferenceGameTests {

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(PreferenceGameTests.class);
    }

    private static ResidentPreferenceSettings tuned(boolean dislikeEnabled, int initialLikes, int initialDislikes,
            boolean temporaryEnabled, int temporaryDays, double temporaryChance, int temporaryDurationDays,
            double temporaryLikeWeight, double temporaryDislikeWeight, boolean panelEnabled) {
        return new ResidentPreferenceSettings(true, initialLikes, initialDislikes, dislikeEnabled, 4, -2,
            temporaryEnabled, temporaryDays, temporaryChance, temporaryDurationDays, temporaryLikeWeight,
            temporaryDislikeWeight, panelEnabled);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void permanentPreferencesAreDeterministicAndOnlyFeedMood(GameTestHelper helper) {
        ResidentPreferenceSettings.reset();
        try {
            List<ResourceLocation> types = ResidentPreferences.registeredTypes();
            helper.assertTrue(!types.isEmpty(), "registered production facility kinds are available");
            helper.assertTrue(types.contains(ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "farm")),
                "existing farm kind is reused without a new registry");
            ResidentPreferenceSettings full = tuned(true, 1, 1, false, 0, 0.0D, 0, 0.0D, 0.0D, true);
            UUID id = UUID.fromString("11111111-2222-3333-4444-555555555555");
            ResidentPreferences.Permanent first = ResidentPreferences.permanent(id, full);
            ResidentPreferences.Permanent second = ResidentPreferences.permanent(id, full);
            helper.assertValueEqual(first, second, "permanent preference is derived deterministically");
            helper.assertTrue(first.like() != null && first.dislike() != null, "one like and one dislike drawn");
            helper.assertFalse(first.like().equals(first.dislike()), "like and dislike never repeat a kind");
            helper.assertTrue(types.contains(first.like()) && types.contains(first.dislike()),
                "drawn kinds come from registered production facilities");

            ResidentPreferences prefs = new ResidentPreferences();
            long now = 1000L;
            helper.assertValueEqual(prefs.mood(id, first.like(), now, full), 4, "liked facility is a positive mood source");
            helper.assertValueEqual(prefs.mood(id, first.dislike(), now, full), -2,
                "disliked facility is a negative mood source");
            ResourceLocation other = types.stream().filter(type -> !type.equals(first.like())
                && !type.equals(first.dislike())).findFirst().orElse(null);
            if (other != null) {
                helper.assertValueEqual(prefs.mood(id, other, now, full), 0, "unrelated facility gives no source");
            }
            helper.assertValueEqual(prefs.entries(id, now, full).size(), 2, "panel lists like and dislike");
            helper.assertTrue(prefs.entries(id, now, full).stream().anyMatch(entry -> entry.like() && !entry.temporary())
                && prefs.entries(id, now, full).stream().anyMatch(entry -> !entry.like() && !entry.temporary()),
                "panel entries name both feelings");

            ResidentPreferenceSettings noDislike = tuned(false, 1, 1, false, 0, 0.0D, 0, 0.0D, 0.0D, true);
            ResidentPreferences.Permanent reduced = ResidentPreferences.permanent(id, noDislike);
            helper.assertTrue(reduced.like() != null && reduced.dislike() == null,
                "dislike switch independently removes the dislike");
            helper.assertValueEqual(prefs.mood(id, first.dislike(), now, noDislike), 0,
                "disabled dislikes never produce a mood source");
            helper.assertValueEqual(prefs.entries(id, now, noDislike).size(), 1, "panel hides disabled dislike");

            ResidentPreferenceSettings off = ResidentPreferenceSettings.defaults();
            helper.assertValueEqual(ResidentPreferences.permanent(id, off), ResidentPreferences.Permanent.NONE,
                "disabled defaults draw nothing");
            helper.assertValueEqual(prefs.mood(id, first.like(), now, off), 0, "disabled defaults change no mood");
        } finally {
            ResidentPreferenceSettings.reset();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void temporaryPreferencesTriggerAtDayBoundarySaveAndExpire(GameTestHelper helper) {
        var level = helper.getLevel();
        ResidentPreferenceSettings.reset();
        try {
            List<ResourceLocation> types = ResidentPreferences.registeredTypes();
            helper.assertTrue(!types.isEmpty(), "registered production facility kinds are available");
            ResourceLocation type = types.getFirst();
            UUID id = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");
            long base = 5L * Mood.DAY;
            ResidentPreferenceSettings likeSettings = tuned(true, 0, 0, true, 2, 1.0D, 3, 1.0D, 0.0D, true);
            ResidentPreferences prefs = new ResidentPreferences();
            helper.assertFalse(prefs.observeWork(id, type, base, level, likeSettings),
                "one day of work does not reach the configured days");
            helper.assertFalse(prefs.observeWork(id, type, base + 100, level, likeSettings),
                "the same day is never rolled twice");
            helper.assertTrue(prefs.observeWork(id, type, base + Mood.DAY, level, likeSettings),
                "second consecutive day grants a temporary preference");
            ResidentPreferences.Temporary held = prefs.temporary(id, base + Mood.DAY);
            helper.assertTrue(held != null && held.like() && held.type().equals(type)
                && held.source().equals(ResidentPreferences.SOURCE_WORK), "temporary preference is recorded with source");
            long expires = held.expiresAt();
            helper.assertValueEqual(expires, base + Mood.DAY + 3L * Mood.DAY, "temporary preference lasts configured days");
            helper.assertValueEqual(prefs.mood(id, type, base + Mood.DAY, likeSettings), 4,
                "temporary like feeds the mood source");
            helper.assertFalse(prefs.observeWork(id, type, base + 2L * Mood.DAY, level, likeSettings),
                "an active temporary preference is not rerolled");
            helper.assertValueEqual(prefs.temporary(id, base + 2L * Mood.DAY).expiresAt(), expires,
                "active temporary preference keeps its expiry");

            CompoundTag wrapper = new CompoundTag();
            wrapper.put("preferences", prefs.save());
            ResidentPreferences loaded = new ResidentPreferences();
            loaded.load(Reader.of(wrapper));
            helper.assertTrue(loaded.temporary(id, base + Mood.DAY) != null, "temporary preference round-trips");
            helper.assertValueEqual(loaded.mood(id, type, base + Mood.DAY, likeSettings), 4,
                "restored temporary preference still feeds mood");
            List<ResidentPreferences.Entry> entries = prefs.entries(id, base + Mood.DAY, likeSettings);
            helper.assertValueEqual(entries.size(), 1, "panel lists the temporary preference");
            helper.assertTrue(entries.getFirst().temporary() && entries.getFirst().remaining() == expires - (base + Mood.DAY),
                "temporary panel entry carries remaining time");

            helper.assertTrue(prefs.prune(id, expires), "expired temporary preference is pruned");
            helper.assertTrue(prefs.temporary(id, expires) == null, "expired temporary preference is gone");
            helper.assertValueEqual(prefs.mood(id, type, base + 4L * Mood.DAY, likeSettings), 0,
                "expired temporary preference stops feeding mood");

            ResidentPreferenceSettings dislikeSettings = tuned(true, 0, 0, true, 1, 1.0D, 2, 0.0D, 1.0D, true);
            UUID other = UUID.fromString("bbbbbbbb-cccc-dddd-eeee-ffffffffffff");
            helper.assertTrue(prefs.observeWork(other, type, base, level, dislikeSettings),
                "temporary dislike can be drawn from its weight");
            ResidentPreferences.Temporary disliked = prefs.temporary(other, base);
            helper.assertTrue(disliked != null && !disliked.like(), "weight zero for likes draws a dislike");
            helper.assertValueEqual(prefs.mood(other, type, base, dislikeSettings), -2,
                "temporary dislike feeds a negative mood source");

            ResidentPreferenceSettings mixed = tuned(true, 1, 0, true, 1, 1.0D, 2, 1.0D, 1.0D, true);
            UUID mixedId = UUID.fromString("cccccccc-dddd-eeee-ffff-000000000000");
            ResourceLocation liked = ResidentPreferences.permanent(mixedId, mixed).like();
            helper.assertFalse(prefs.observeWork(mixedId, liked, base, level, mixed),
                "temporary preference never picks the permanent type");
            helper.assertTrue(prefs.temporary(mixedId, base) == null, "no temporary entry replaces a permanent one");
            ResourceLocation different = types.stream().filter(candidate -> !candidate.equals(liked)).findFirst()
                .orElse(null);
            if (different != null) {
                helper.assertTrue(prefs.observeWork(mixedId, different, base + Mood.DAY, level, mixed),
                    "temporary preference is granted on another type");
                helper.assertValueEqual(ResidentPreferences.permanent(mixedId, mixed), new ResidentPreferences.Permanent(
                    liked, null), "permanent preference is unchanged");
                helper.assertValueEqual(prefs.mood(mixedId, liked, base + Mood.DAY, mixed), 4,
                    "permanent preference still applies while a temporary one is held");
            }

            ResidentPreferences empty = new ResidentPreferences();
            empty.load(Reader.of(new CompoundTag()));
            helper.assertTrue(empty.temporary(id, base) == null, "old saves without preferences read as none");
            helper.assertValueEqual(empty.mood(id, type, base, likeSettings), 0,
                "old saves without preferences change no mood");
        } finally {
            ResidentPreferenceSettings.reset();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void preferenceConfigurationIsReloadableAndConservativeByDefault(GameTestHelper helper) {
        ResidentPreferenceSettings.reset();
        try {
            helper.assertValueEqual(ResidentPreferenceSettings.parse("test",
                JsonParser.parseString("{}").getAsJsonObject()), ResidentPreferenceSettings.defaults(),
                "omitted fields keep the most conservative defaults");
            ResidentPreferenceSettings defaults = ResidentPreferenceSettings.defaults();
            helper.assertValueEqual(defaults.summary(), "off", "default summary is off");
            helper.assertValueEqual(defaults.temporaryDurationTicks(), 0L, "default temporary duration is zero");

            ResidentPreferenceSettings parsed = ResidentPreferenceSettings.parse("test", JsonParser.parseString(
                "{\"schema_version\":1,\"enabled\":true,\"initial_likes\":1,\"initial_dislikes\":1,"
                    + "\"dislike_enabled\":true,\"like_mood\":4,\"dislike_mood\":-2,"
                    + "\"temporary_enabled\":true,\"temporary_days\":5,\"temporary_chance\":0.05,"
                    + "\"temporary_duration_days\":3,\"temporary_like_weight\":0.6,"
                    + "\"temporary_dislike_weight\":0.4,\"panel_enabled\":true}").getAsJsonObject());
            helper.assertTrue(parsed.enabled() && parsed.initialLikes() == 1 && parsed.initialDislikes() == 1
                && parsed.dislikeEnabled() && parsed.likeMood() == 4 && parsed.dislikeMood() == -2
                && parsed.temporaryEnabled() && parsed.temporaryDays() == 5
                && parsed.temporaryChance() == 0.05D && parsed.temporaryDurationDays() == 3
                && parsed.temporaryLikeWeight() == 0.6D && parsed.temporaryDislikeWeight() == 0.4D
                && parsed.panelEnabled(), "valid config parsed");
            helper.assertValueEqual(parsed.summary(), "standard", "enabled with dislikes is standard");
            helper.assertValueEqual(tuned(false, 1, 0, false, 0, 0.0D, 0, 0.0D, 0.0D, true).summary(), "reduced",
                "enabled without dislikes is reduced");
            helper.assertValueEqual(parsed.temporaryDurationTicks(), 3L * Mood.DAY, "duration in ticks");

            for (String invalid : List.of(
                    "{\"unknown\":1}",
                    "{\"schema_version\":2}",
                    "{\"initial_likes\":2}",
                    "{\"initial_dislikes\":-1}",
                    "{\"like_mood\":-1}",
                    "{\"dislike_mood\":1}",
                    "{\"temporary_chance\":1.5}",
                    "{\"temporary_chance\":-0.1}",
                    "{\"temporary_like_weight\":-0.1}",
                    "{\"temporary_enabled\":true}",
                    "{\"temporary_enabled\":true,\"temporary_days\":1,\"temporary_duration_days\":1,"
                        + "\"temporary_chance\":1.0,\"temporary_like_weight\":0.0}",
                    "{\"enabled\":\"yes\"}",
                    "{\"like_mood\":\"warm\"}")) {
                boolean rejected = false;
                try {
                    ResidentPreferenceSettings.parse("test", JsonParser.parseString(invalid).getAsJsonObject());
                } catch (IllegalArgumentException expected) {
                    rejected = true;
                }
                helper.assertTrue(rejected, "rejects invalid preference config: " + invalid);
            }

            ResidentPreferenceSettings.reload(manager(Map.of(
                "folkways_test:folkways/social/preferences.json",
                "{\"schema_version\":1,\"enabled\":true,\"like_mood\":4,\"dislike_enabled\":true}",
                "zzz_test:folkways/social/preferences.json", "{\"schema_version\":1,\"unknown\":1}")));
            helper.assertTrue(ResidentPreferenceSettings.current().enabled()
                && ResidentPreferenceSettings.current().likeMood() == 4, "valid file reloaded");
            helper.assertValueEqual(ResidentPreferenceSettings.diagnostics().size(), 1, "invalid file reported");
            helper.assertValueEqual(ResidentPreferenceSettings.diagnostics().getFirst().code(),
                "invalid_preference_settings_config", "diagnostic code");

            ResidentPreferenceSettings.reload(manager(Map.of()));
            helper.assertValueEqual(ResidentPreferenceSettings.current(), ResidentPreferenceSettings.defaults(),
                "reload without a file returns to defaults");
            ResidentPreferenceSettings.reload(helper.getLevel().getServer().getResourceManager());
            helper.assertValueEqual(ResidentPreferenceSettings.current(), ResidentPreferenceSettings.defaults(),
                "bundled preference config is the conservative disabled default");
        } finally {
            ResidentPreferenceSettings.reset();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void preferenceMoodSourceIsOptionalAndConfigurable(GameTestHelper helper) {
        long start = 5000L;
        Mood plain = new Mood();
        Mood zero = new Mood();
        Mood liked = new Mood();
        Mood disliked = new Mood();
        try {
            plain.step(start, 20, 1000, 0, 0.0D, false);
            zero.step(start, 20, 1000, 0, 0.0D, false, 1.0D, 0, 0, 1.0D, 1.0D, 1.0D, 0, 0, 0, 0);
            for (int i = 1; i <= 120; i++) {
                long now = start + i * 20L;
                plain.step(now, 20, 1000, 0, 0.0D, false);
                zero.step(now, 20, 1000, 0, 0.0D, false, 1.0D, 0, 0, 1.0D, 1.0D, 1.0D, 0, 0, 0, 0);
                liked.step(now, 20, 1000, 0, 0.0D, false, 1.0D, 0, 0, 1.0D, 1.0D, 1.0D, 0, 0, 0, 4);
                disliked.step(now, 20, 1000, 0, 0.0D, false, 1.0D, 0, 0, 1.0D, 1.0D, 1.0D, 0, 0, 0, -2);
            }
            helper.assertTrue(plain.value == zero.value, "zero preference leaves mood value unchanged");
            helper.assertTrue(plain.situations.equals(zero.situations), "zero preference adds no situation");
            helper.assertFalse(zero.reasons.containsKey("preference"), "zero preference adds no reason");
            helper.assertValueEqual(liked.reasons.get("preference"), 4, "like adds the preference reason");
            helper.assertValueEqual(disliked.reasons.get("preference"), -2, "dislike adds a negative preference reason");
            helper.assertTrue(liked.value > plain.value, "like lifts mood above baseline");
            helper.assertTrue(disliked.value < plain.value, "dislike lowers mood below baseline");
            helper.assertTrue(liked.situations.stream().anyMatch(part -> part.id().equals("preference")
                && part.amount() == 4 && part.key().equals("folkways.mood.reason.preference")),
                "preference carries its panel translation key");

            List<String> keys = new ArrayList<>();
            for (Component component : EffectLines.components(Effects.NONE, liked)) {
                collectKeys(component, keys);
            }
            helper.assertTrue(keys.contains("folkways.mood.reason.preference"),
                "resident effects panel names the preference mood source");

            CompoundTag saved = liked.save();
            helper.assertFalse(saved.contains("preference") || saved.contains("preferences"),
                "mood save adds no preference field");
            helper.assertTrue(saved.contains("mood") && saved.contains("leisure") && saved.contains("times")
                && saved.contains("memories") && saved.contains("events") && saved.contains("activities"),
                "mood save keeps the existing shape");
        } finally {
            ResidentPreferenceSettings.reset();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void panelFieldsAndLivingSaveOnlyAppearWhenConfiguredOrHeld(GameTestHelper helper)
            throws ReflectiveOperationException {
        var level = helper.getLevel();
        var colony = Colonies.mint(level.getServer());
        var living = new LivingPresence(colony);
        UUID id = UUID.fromString("dddddddd-eeee-ffff-0000-111111111111");
        ResidentPreferenceSettings.reset();
        try {
            CompoundTag off = living.reading(id, colony.view(level));
            helper.assertFalse(off.contains("preference_summary"), "disabled panel sends no preference summary");
            helper.assertFalse(off.contains("preferences"), "disabled panel sends no preference entries");
            helper.assertTrue(off.contains("social_summary"), "existing reading fields remain");
            CompoundTag freshSave = living.save();
            helper.assertFalse(freshSave.contains("preferences"), "no optional preference field when none held");
            helper.assertTrue(freshSave.contains("moods") && freshSave.contains("pets")
                && freshSave.contains("claims"), "existing living save shape remains");

            ResidentPreferenceSettings standard = tuned(true, 1, 1, false, 0, 0.0D, 0, 0.0D, 0.0D, true);
            ResidentPreferenceSettings.set(standard);
            CompoundTag shown = living.reading(id, colony.view(level));
            helper.assertValueEqual(shown.getString("preference_summary"), "standard", "panel reports standard");
            ListTag entries = shown.getList("preferences", Tag.TAG_COMPOUND);
            helper.assertValueEqual(entries.size(), 2, "panel carries permanent like and dislike");
            helper.assertTrue(entries.getCompound(0).getString("kind").equals("like")
                || entries.getCompound(1).getString("kind").equals("like"), "panel names the like");
            helper.assertTrue(entries.getCompound(0).getString("kind").equals("dislike")
                || entries.getCompound(1).getString("kind").equals("dislike"), "panel names the dislike");
            for (int i = 0; i < entries.size(); i++) {
                ResourceLocation type = ResourceLocation.tryParse(entries.getCompound(i).getString("id"));
                helper.assertTrue(type != null && ResidentPreferences.registeredTypes().contains(type),
                    "panel entry id is a registered facility kind");
                helper.assertFalse(entries.getCompound(i).getBoolean("temporary"), "permanent entry is not temporary");
            }

            ResidentPreferenceSettings reduced = tuned(false, 1, 1, false, 0, 0.0D, 0, 0.0D, 0.0D, true);
            ResidentPreferenceSettings.set(reduced);
            CompoundTag reducedRead = living.reading(id, colony.view(level));
            helper.assertValueEqual(reducedRead.getString("preference_summary"), "reduced",
                "panel reports dislikes switched off");
            helper.assertValueEqual(reducedRead.getList("preferences", Tag.TAG_COMPOUND).size(), 1,
                "panel hides dislikes when switched off");

            ResidentPreferenceSettings noPanel = tuned(true, 1, 1, false, 0, 0.0D, 0, 0.0D, 0.0D, false);
            ResidentPreferenceSettings.set(noPanel);
            CompoundTag hidden = living.reading(id, colony.view(level));
            helper.assertFalse(hidden.contains("preference_summary"), "panel switch hides the summary");
            helper.assertFalse(hidden.contains("preferences"), "panel switch hides the entries");

            ResidentPreferenceSettings settings = tuned(true, 0, 0, true, 1, 1.0D, 2, 1.0D, 0.0D, true);
            ResidentPreferenceSettings.set(settings);
            Field field = LivingPresence.class.getDeclaredField("preferences");
            field.setAccessible(true);
            ResidentPreferences prefs = (ResidentPreferences) field.get(living);
            ResourceLocation type = ResidentPreferences.registeredTypes().getFirst();
            long now = 2L * Mood.DAY;
            helper.assertTrue(prefs.observeWork(id, type, now, level, settings), "temporary preference granted");
            CompoundTag saved = living.save();
            helper.assertTrue(saved.contains("preferences", Tag.TAG_LIST), "optional preference field saved");
            helper.assertValueEqual(saved.getList("preferences", Tag.TAG_COMPOUND).size(), 1,
                "one temporary preference saved");
            LivingPresence restored = new LivingPresence(colony);
            Method load = LivingPresence.class.getDeclaredMethod("load", Reader.class);
            load.setAccessible(true);
            load.invoke(restored, Reader.of(saved));
            ResidentPreferences loaded = (ResidentPreferences) field.get(restored);
            helper.assertTrue(loaded.temporary(id, now) != null, "temporary preference restored");
            helper.assertValueEqual(loaded.mood(id, type, now, settings), 4, "restored temporary feeds mood");

            LivingPresence legacy = new LivingPresence(colony);
            load.invoke(legacy, Reader.of(freshSave));
            ResidentPreferences none = (ResidentPreferences) field.get(legacy);
            helper.assertTrue(none.temporary(id, now) == null, "old save without preferences has none");
            helper.assertValueEqual(none.mood(id, type, now, settings), 0, "old save changes no mood");
        } finally {
            ResidentPreferenceSettings.reset();
            colony.raze();
        }
        helper.succeed();
    }

    private static void collectKeys(Component component, List<String> keys) {
        if (component.getContents() instanceof TranslatableContents translated) {
            keys.add(translated.getKey());
            for (Object arg : translated.getArgs()) {
                if (arg instanceof Component child) {
                    collectKeys(child, keys);
                }
            }
        }
        for (Component sibling : component.getSiblings()) {
            collectKeys(sibling, keys);
        }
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
