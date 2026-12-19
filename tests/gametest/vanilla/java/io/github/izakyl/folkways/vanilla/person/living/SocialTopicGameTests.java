package io.github.izakyl.folkways.vanilla.person.living;

import com.google.gson.JsonParser;
import io.github.izakyl.folkways.core.colony.api.Claimed;
import io.github.izakyl.folkways.core.colony.api.Colonies;
import io.github.izakyl.folkways.core.colony.api.ColonyTopics;
import io.github.izakyl.folkways.core.front.api.read.Residents;
import io.github.izakyl.folkways.core.resident.api.Body;
import io.github.izakyl.folkways.core.social.api.SocialBuiltins;
import io.github.izakyl.folkways.core.social.api.SocialContext;
import io.github.izakyl.folkways.core.social.api.SocialExchange;
import io.github.izakyl.folkways.core.social.api.SocialFact;
import io.github.izakyl.folkways.core.social.api.SocialFactSources;
import io.github.izakyl.folkways.core.social.api.SocialReplies;
import io.github.izakyl.folkways.core.social.api.SocialReplyProvider;
import io.github.izakyl.folkways.core.social.api.SocialSpeech;
import io.github.izakyl.folkways.core.social.api.SocialTextEntry;
import io.github.izakyl.folkways.core.social.api.SocialTextKey;
import io.github.izakyl.folkways.core.social.api.SocialTextPools;
import io.github.izakyl.folkways.core.social.api.SocialTopicRegistry;
import io.github.izakyl.folkways.core.social.api.SocialVoice;
import io.github.izakyl.folkways.core.social.api.SocialVoiceResolver;
import io.github.izakyl.folkways.core.social.api.TalkBridge;
import io.github.izakyl.folkways.core.world.api.WorldPos;
import io.github.izakyl.folkways.vanilla.FolkwaysVanillaMod;
import io.github.izakyl.folkways.vanilla.person.PersonBody;
import io.github.izakyl.folkways.vanilla.person.PersonContent;
import io.github.izakyl.folkways.vanilla.person.ResidentEntity;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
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
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.RandomSource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@EventBusSubscriber(modid = FolkwaysVanillaMod.ID, bus = EventBusSubscriber.Bus.MOD)
@GameTestHolder("folkways_vanilla")
@PrefixGameTestTemplate(false)
public final class SocialTopicGameTests {

    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        event.register(SocialTopicGameTests.class);
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void defaultConfigIsConservativeAndReloadValidates(GameTestHelper helper) {
        try {
            SocialTopicSettings.reset();
            SocialTopicSettings defaults = SocialTopicSettings.current();
            helper.assertValueEqual(defaults, SocialTopicSettings.defaults(), "defaults loaded");
            helper.assertTrue(!defaults.enabled() && defaults.chance() == 0.0D && defaults.factTtlTicks() == 0L
                && defaults.maxFactsPerSource() == 0 && defaults.repeatCooldownTicks() == 0L
                && !defaults.repliesEnabled() && defaults.replyChance() == 0.0D
                && defaults.preferenceWeight() == 0.0D && defaults.familiarityWeight() == 0.0D,
                "factory default is the most conservative tier");
            helper.assertTrue(SocialTopicSettings.diagnostics().isEmpty(), "no diagnostics by default");

            for (String invalid : List.of(
                    "{\"schema_version\":2}",
                    "{\"unknown\":true}",
                    "{\"enabled\":true}",
                    "{\"enabled\":true,\"chance\":0.0,\"fact_ttl_ticks\":1,\"max_facts_per_source\":1}",
                    "{\"enabled\":true,\"chance\":1.0,\"fact_ttl_ticks\":0,\"max_facts_per_source\":1}",
                    "{\"enabled\":true,\"chance\":1.0,\"fact_ttl_ticks\":1,\"max_facts_per_source\":0}",
                    "{\"replies_enabled\":true}",
                    "{\"replies_enabled\":true,\"reply_chance\":0.0}",
                    "{\"chance\":1.5}",
                    "{\"fact_ttl_ticks\":-1}",
                    "{\"max_facts_per_source\":-1}",
                    "{\"repeat_cooldown_ticks\":-1}",
                    "{\"preference_weight\":-0.1}",
                    "{\"familiarity_weight\":-0.1}",
                    "{\"enabled\":\"yes\"}",
                    "{\"language\":\"\"}",
                    "{\"topic_weights\":{\"not a id\":1.0}}",
                    "{\"topic_weights\":{\"folkways_core:work_form\":0.0}}",
                    "{\"tone_weights\":{\"folkways_core:positive\":-1.0}}")) {
                boolean rejected = false;
                try {
                    SocialTopicSettings.parse("test", JsonParser.parseString(invalid).getAsJsonObject());
                } catch (IllegalArgumentException expected) {
                    rejected = true;
                }
                helper.assertTrue(rejected, "rejects invalid social topic config: " + invalid);
            }

            SocialTopicSettings.reload(manager(Map.of(
                "folkways_test:folkways/social/topics.json",
                "{\"schema_version\":1,\"enabled\":true,\"chance\":0.5,\"fact_ttl_ticks\":1200,"
                    + "\"max_facts_per_source\":3,\"repeat_cooldown_ticks\":2400,\"replies_enabled\":true,"
                    + "\"reply_chance\":0.25,\"language\":\"zh_cn\",\"topic_weights\":{\"folkways_core:work_form\":0.5},"
                    + "\"tone_weights\":{\"folkways_core:positive\":2.0},\"preference_weight\":0.2,"
                    + "\"familiarity_weight\":0.1}",
                "zzz_test:folkways/social/topics.json", "{\"schema_version\":1,\"unknown\":1}")));
            SocialTopicSettings loaded = SocialTopicSettings.current();
            helper.assertTrue(loaded.enabled() && loaded.chance() == 0.5D && loaded.factTtlTicks() == 1200L
                && loaded.maxFactsPerSource() == 3 && loaded.repeatCooldownTicks() == 2400L && loaded.repliesEnabled()
                && loaded.replyChance() == 0.25D && loaded.language().equals("zh_cn")
                && loaded.preferenceWeight() == 0.2D && loaded.familiarityWeight() == 0.1D, "valid file reloaded");
            helper.assertTrue(loaded.topicWeight(SocialBuiltins.WORK_FORM) == 0.5D, "topic weight reloaded");
            helper.assertValueEqual(SocialTopicSettings.diagnostics().size(), 1, "invalid file reported");
            helper.assertValueEqual(SocialTopicSettings.diagnostics().getFirst().code(),
                "invalid_social_topic_settings_config", "diagnostic code");

            SocialTopicSettings.reload(manager(Map.of()));
            helper.assertValueEqual(SocialTopicSettings.current(), SocialTopicSettings.defaults(),
                "reload without a file returns to defaults");
            SocialTopicSettings.reload(helper.getLevel().getServer().getResourceManager());
            helper.assertValueEqual(SocialTopicSettings.current(), SocialTopicSettings.defaults(),
                "bundled social config is the conservative disabled default");
        } finally {
            SocialTopicSettings.reset();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void factsResolveVoicesPoolsAndRepliesWithoutMixing(GameTestHelper helper) {
        var level = helper.getLevel();
        var colony = Colonies.mint(level.getServer());
        SocialContent.install();
        BlockPos at = helper.absolutePos(new BlockPos(2, 2, 2));
        ResidentEntity speaker = PersonBody.RESIDENT.get().create(level);
        ResidentEntity listener = PersonBody.RESIDENT.get().create(level);
        for (ResidentEntity person : List.of(speaker, listener)) {
            person.setNoAi(true);
            person.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
            level.addFreshEntity(person);
            colony.hold(PersonContent.ID, Claimed.Entity.of(person)).orElseThrow();
            person.joinColony(colony.id());
        }
        LivingPresence living = new LivingPresence(colony);
        ResourceLocation trade = ResourceLocation.fromNamespaceAndPath("folkways_test", "farming");
        ResourceLocation doing = ResourceLocation.fromNamespaceAndPath("folkways_test", "harvesting");
        speaker.activeWork(Optional.of(new Body.WorkIdentity(trade, doing, Optional.empty())));
        SocialTextPools.register(SocialBuiltins.WORK_FORM, SocialVoice.PARTICIPANT, trade,
            SocialTextPools.ANY_LANGUAGE, new SocialTextEntry("folkways_test.social.work.part.1", 1.0D));
        SocialTextPools.register(SocialBuiltins.WORK_FORM, SocialVoice.PARTICIPANT, trade,
            SocialTextPools.ANY_LANGUAGE, new SocialTextEntry("folkways_test.social.work.part.2", 1.0D));
        SocialTextPools.register(SocialBuiltins.WORK_FORM, SocialVoice.NON_PARTICIPANT, trade,
            SocialTextPools.ANY_LANGUAGE, new SocialTextEntry("folkways_test.social.work.heard.1", 1.0D));
        SocialTextPools.register(SocialBuiltins.WORK_FORM, SocialVoice.NON_PARTICIPANT, trade,
            SocialTextPools.ANY_LANGUAGE, new SocialTextEntry("folkways_test.social.work.heard.2", 1.0D));
        SocialReplyProvider replyProvider = (speech, listenerId, context, random) ->
            Optional.of(new SocialTextEntry("folkways_test.social.reply", 1.0D));
        SocialReplies.register(replyProvider);
        var recent = new SocialTopics.Recent();
        try {
            SocialTopicSettings.set(new SocialTopicSettings(true, 1.0D, 1000L, 8, 1200L, true, 1.0D,
                SocialTextPools.ANY_LANGUAGE, Map.of(), Map.of(), 0.0D, 0.0D));
            long now = level.getGameTime();

            var first = SocialTopics.select(living, level, colony, speaker, listener, now, RandomSource.create(1),
                recent);
            helper.assertTrue(first.isPresent(), "participant speaks");
            SocialSpeech speech = first.orElseThrow().speech();
            helper.assertValueEqual(speech.voice(), SocialVoice.PARTICIPANT, "participant voice");
            helper.assertTrue(speech.line().key().startsWith("folkways_test.social.work.part."),
                "participant pool only");
            helper.assertValueEqual(first.orElseThrow().listener(), listener.id(), "listener recorded");
            helper.assertTrue(first.orElseThrow().reply().isPresent()
                && first.orElseThrow().reply().orElseThrow().key().equals("folkways_test.social.reply"),
                "optional reply");
            helper.assertTrue(living.mood(listener.id()).about(speaker.id(), now).isEmpty(),
                "listener gains no relationship memory");
            helper.assertTrue(living.mood(listener.id()).reasons.isEmpty(),
                "speaking does not change listener mood");

            var second = SocialTopics.select(living, level, colony, speaker, listener, now, RandomSource.create(2),
                recent);
            helper.assertTrue(second.isPresent(), "participant speaks again");
            helper.assertTrue(!second.orElseThrow().speech().line().key().equals(speech.line().key()),
                "repeat cooldown avoids the last line");

            var heard = SocialTopics.select(living, level, colony, listener, speaker, now, RandomSource.create(3),
                recent);
            helper.assertTrue(heard.isPresent(), "non-participant speaks");
            helper.assertValueEqual(heard.orElseThrow().speech().voice(), SocialVoice.NON_PARTICIPANT,
                "non-participant voice");
            helper.assertTrue(heard.orElseThrow().speech().line().key().startsWith("folkways_test.social.work.heard."),
                "heard pool only, never mixed with participant pool");
            var heardAgain = SocialTopics.select(living, level, colony, listener, speaker, now, RandomSource.create(4),
                recent);
            helper.assertTrue(heardAgain.isPresent() && !heardAgain.orElseThrow().speech().line().key()
                .equals(heard.orElseThrow().speech().line().key()), "heard repeat cooldown");

            var commentaryTopic = SocialTopicRegistry.find(SocialBuiltins.lifeTopic("food")).orElseThrow();
            var commentaryFact = new SocialFact(SocialBuiltins.lifeTopic("food"), SocialBuiltins.lifeTopic("food"),
                Set.of(SocialBuiltins.TONE_POSITIVE), Set.of(), SocialBuiltins.SCOPE_COLONY, now + 1000);
            helper.assertValueEqual(SocialVoiceResolver.STANDARD.resolve(commentaryFact, commentaryTopic,
                speaker.id()).orElseThrow(), SocialVoice.COMMENTARY, "commentary voice");

            var workFact = new SocialFact(SocialBuiltins.WORK_FORM, doing, Set.of(trade), Set.of(speaker.id()),
                SocialBuiltins.SCOPE_COLONY, now + 1000);
            var workTopic = SocialTopicRegistry.find(SocialBuiltins.WORK_FORM).orElseThrow();
            SocialTopicSettings plain = new SocialTopicSettings(true, 1.0D, 1000L, 8, 1200L, false, 0.0D, "*",
                Map.of(), Map.of(), 0.0D, 0.0D);
            helper.assertTrue(Math.abs(SocialTopics.weight(living, speaker, listener, now, workFact, workTopic,
                plain) - 1.0D) < 1.0E-9D, "neutral weight when relation and preference hints are zero");
            SocialTopicSettings weighted = new SocialTopicSettings(true, 1.0D, 1000L, 8, 1200L, false, 0.0D, "*",
                Map.of(SocialBuiltins.WORK_FORM, 0.25D), Map.of(), 0.0D, 0.0D);
            helper.assertTrue(Math.abs(SocialTopics.weight(living, speaker, listener, now, workFact, workTopic,
                weighted) - 0.25D) < 1.0E-9D, "data topic weight scales willingness");
        } finally {
            SocialReplies.unregister(replyProvider);
            SocialTopicSettings.reset();
            speaker.discard();
            listener.discard();
            colony.raze();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void lifeAndColonyFactsAreDerivedOnDemand(GameTestHelper helper) {
        var level = helper.getLevel();
        var colony = Colonies.mint(level.getServer());
        var empty = Colonies.mint(level.getServer());
        SocialContent.install();
        BlockPos at = helper.absolutePos(new BlockPos(2, 2, 2));
        ResidentEntity speaker = PersonBody.RESIDENT.get().create(level);
        ResidentEntity listener = PersonBody.RESIDENT.get().create(level);
        for (ResidentEntity person : List.of(speaker, listener)) {
            person.setNoAi(true);
            person.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
            level.addFreshEntity(person);
            colony.hold(PersonContent.ID, Claimed.Entity.of(person)).orElseThrow();
            person.joinColony(colony.id());
        }
        try {
            var presence = colony.service(LivingContent.ID, LivingPresence.class);
            helper.assertTrue(presence.isPresent(), "minted colony shares a living presence");
            LivingPresence living = presence.orElseThrow();
            long now = level.getGameTime();
            ResourceLocation kind = ResourceLocation.fromNamespaceAndPath("folkways_test", "harvest");
            ResourceLocation content = ResourceLocation.fromNamespaceAndPath("folkways_test", "wheat");
            ColonyTopics.record(colony, level, kind, new ColonyTopics.Content(ColonyTopics.ContentType.ITEM,
                content, 3), WorldPos.of(level, at), Set.of(speaker.id()));
            living.assignMood(speaker.id()).reasons = Map.of("food", 5);
            SocialTextPools.register(SocialBuiltins.lifeTopic("food"), SocialVoice.COMMENTARY,
                SocialBuiltins.TONE_POSITIVE, SocialTextPools.ANY_LANGUAGE,
                new SocialTextEntry("folkways_test.social.life.1", 1.0D));
            SocialTopicSettings.set(new SocialTopicSettings(true, 1.0D, 1000L, 8, 0L, false, 0.0D, "*",
                Map.of(), Map.of(), 0.0D, 0.0D));
            var context = new SocialContext(level, colony, speaker.id(), listener.id(), now);
            var facts = SocialFactSources.facts(context, 8);
            helper.assertTrue(facts.stream().anyMatch(fact -> fact.topic().equals(SocialBuiltins.COLONY_EVENT)
                && fact.subject().equals(content) && fact.participants().contains(speaker.id())),
                "colony event fact derived from the existing in-memory log");
            helper.assertTrue(facts.stream().anyMatch(fact -> fact.topic().equals(SocialBuiltins.lifeTopic("food"))
                && fact.tags().equals(Set.of(SocialBuiltins.TONE_POSITIVE))),
                "life fact derived from the speaking resident's mood reason");
            helper.assertTrue(SocialFactSources.facts(new SocialContext(level, empty, speaker.id(), listener.id(),
                now), 8).isEmpty(), "no real source yields no fact");

            var exchange = SocialTopics.select(living, level, colony, speaker, listener, now, RandomSource.create(5),
                new SocialTopics.Recent());
            helper.assertTrue(exchange.isPresent(), "commentary speaks from an existing life pool");
            helper.assertValueEqual(exchange.orElseThrow().speech().voice(), SocialVoice.COMMENTARY,
                "commentary voice");
            helper.assertValueEqual(exchange.orElseThrow().speech().line().key(), "folkways_test.social.life.1",
                "life pool line");
            helper.assertTrue(exchange.orElseThrow().reply().isEmpty(), "replies disabled by default");
        } finally {
            SocialTopicSettings.reset();
            speaker.discard();
            listener.discard();
            colony.raze();
            empty.raze();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "folkways_core")
    public static void bridgeEncodesExchangeAndOptionalChatFieldKeepsCompatibility(GameTestHelper helper) {
        SocialContent.install();
        var level = helper.getLevel();
        var colony = Colonies.mint(level.getServer());
        UUID speaker = UUID.randomUUID();
        UUID listener = UUID.randomUUID();
        try {
            var topic = SocialTopicRegistry.find(SocialBuiltins.WORK_FORM).orElseThrow();
            var fact = new SocialFact(SocialBuiltins.WORK_FORM,
                ResourceLocation.fromNamespaceAndPath("folkways_test", "harvesting"), Set.of(), Set.of(speaker),
                SocialBuiltins.SCOPE_COLONY, 100);
            var speech = new SocialSpeech(fact, topic, speaker, SocialVoice.PARTICIPANT,
                SocialBuiltins.TONE_POSITIVE, new SocialTextEntry("folkways_test.social.work.part.145", 1.0D));
            var exchange = new SocialExchange(speech, listener, Optional.of(
                new SocialTextEntry("folkways_test.social.reply", 1.0D)));
            var selected = TalkBridge.selected(exchange);
            helper.assertValueEqual(selected.size(), 2, "speech and reply entries");
            helper.assertValueEqual(selected.get(0).kind(), TalkBridge.SPEECH_KIND, "speech kind");
            helper.assertValueEqual(TalkBridge.lineKey(selected.get(0)).orElseThrow(),
                "folkways_test.social.work.part.145", "speech key round trip");
            helper.assertTrue(selected.get(0).participated(), "participant flagged");
            helper.assertValueEqual(selected.get(1).kind(), TalkBridge.REPLY_KIND, "reply kind");
            helper.assertValueEqual(TalkBridge.lineKey(selected.get(1)).orElseThrow(),
                "folkways_test.social.reply", "reply key round trip");
            helper.assertTrue(!selected.get(1).participated(), "reply is not a participant speech");
            helper.assertValueEqual(SocialTextKey.translationKey(
                SocialTextKey.locator("folkways.talk.topic.food.positive.1")),
                "folkways.talk.topic.food.positive.1", "text key round trip");
            var legacy = new Residents.Chat(level, colony, speaker, listener, 400L, Optional.empty(), "chitchat");
            helper.assertTrue(legacy.socialExchange().isEmpty(), "legacy chat has no exchange");
            var extended = new Residents.Chat(level, colony, speaker, listener, 400L, Optional.empty(), "chitchat",
                Optional.of(exchange));
            helper.assertTrue(extended.socialExchange().isPresent(), "optional exchange carried");
            helper.assertValueEqual(TalkBridge.lineKey(new ColonyTopics.Selected(
                ResourceLocation.fromNamespaceAndPath("folkways_test", "harvest"),
                new ColonyTopics.Content(ColonyTopics.ContentType.ITEM,
                    ResourceLocation.withDefaultNamespace("wheat"), 3),
                Optional.empty(), "just now", false)), Optional.empty(), "ordinary event has no line key");
        } finally {
            colony.raze();
        }
        helper.succeed();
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
