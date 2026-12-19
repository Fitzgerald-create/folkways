package io.github.izakyl.folkways.vanilla.facility;

import io.github.izakyl.folkways.core.facility.api.memory.FacilityActiveTag;
import io.github.izakyl.folkways.core.social.api.SocialBuiltins;
import io.github.izakyl.folkways.core.social.api.SocialContext;
import io.github.izakyl.folkways.core.social.api.SocialReplies;
import io.github.izakyl.folkways.core.social.api.SocialSpeech;
import io.github.izakyl.folkways.core.social.api.SocialTextEntry;
import io.github.izakyl.folkways.core.social.api.SocialTextPools;
import io.github.izakyl.folkways.core.social.api.SocialVoice;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;

/**
 * M27/W45 preset text library v0.4: registers the shipped 5 facilities x 6 states x 3 views x 3 lines (270 preset
 * lines) into the existing W42/W44 {@link SocialTextPools} path, plus the six-entry generic listener reply pool.
 * Card lines use the neutral CARD view, participants the first-person view and non-participants the hearsay view;
 * voices never mix. Missing pools simply yield no line, nothing is generated at runtime and no AI is called.
 */
public final class FacilityTextContent {

    public static final String PREFIX = "folkways.facility_text.";
    public static final String REPLY_PREFIX = PREFIX + "reply.";
    public static final int VARIANTS = 3;
    public static final int REPLIES = 6;
    private static final int MAX_LAST_REPLIES = 512;

    // Transient anti-repeat of the generic listener reply per listener; never facility knowledge, heard state or saved.
    private static final Map<UUID, Integer> LAST_REPLIES = new LinkedHashMap<>();
    private static boolean installed;

    private FacilityTextContent() {
    }

    public static synchronized void install() {
        if (installed) {
            return;
        }
        installed = true;
        for (Map.Entry<ResourceLocation, List<String>> facility : FacilityActiveTag.table().entrySet()) {
            ResourceLocation topic = SocialBuiltins.facilityTopic(facility.getKey());
            for (String state : facility.getValue()) {
                ResourceLocation tone = SocialBuiltins.facilityTone(state);
                for (int variant = 1; variant <= VARIANTS; variant++) {
                    register(topic, SocialVoice.CARD, tone, key(facility.getKey(), state, "card", variant));
                    register(topic, SocialVoice.PARTICIPANT, tone,
                        key(facility.getKey(), state, "participant", variant));
                    register(topic, SocialVoice.NON_PARTICIPANT, tone,
                        key(facility.getKey(), state, "heard", variant));
                }
            }
        }
        SocialReplies.register(FacilityTextContent::reply);
    }

    private static void register(ResourceLocation topic, SocialVoice voice, ResourceLocation tone, String key) {
        SocialTextPools.register(topic, voice, tone, SocialTextPools.ANY_LANGUAGE, new SocialTextEntry(key, 1.0D));
    }

    public static String key(ResourceLocation facility, String state, String view, int variant) {
        return PREFIX + facility.getPath() + "." + state + "." + view + "." + variant;
    }

    public static String replyKey(int index) {
        return REPLY_PREFIX + index;
    }

    public static List<String> cardKeys(FacilityActiveTag tag) {
        Objects.requireNonNull(tag, "tag");
        return List.of(key(tag.facility(), tag.state(), "card", 1),
            key(tag.facility(), tag.state(), "card", 2),
            key(tag.facility(), tag.state(), "card", 3));
    }

    /** One neutral card line for the active tag from the card pool, avoiding the excluded line when possible. */
    public static Optional<SocialTextEntry> selectCard(FacilityActiveTag tag, RandomSource random,
            ResourceLocation excludedId) {
        Objects.requireNonNull(tag, "tag");
        Objects.requireNonNull(random, "random");
        return SocialTextPools.select(SocialBuiltins.facilityTopic(tag.facility()), SocialVoice.CARD,
            SocialBuiltins.facilityTone(tag.state()), SocialTextPools.ANY_LANGUAGE, random, excludedId);
    }

    /** Pool entries for one facility state and view; empty when the shipped line is missing. */
    public static List<SocialTextEntry> entries(FacilityActiveTag tag, SocialVoice voice) {
        Objects.requireNonNull(tag, "tag");
        Objects.requireNonNull(voice, "voice");
        return SocialTextPools.entries(SocialBuiltins.facilityTopic(tag.facility()), voice,
            SocialBuiltins.facilityTone(tag.state()), SocialTextPools.ANY_LANGUAGE);
    }

    private static Optional<SocialTextEntry> reply(SocialSpeech speech, UUID listener, SocialContext context,
            RandomSource random) {
        if (!SocialBuiltins.isFacilityTopic(speech.topic().id())) {
            return Optional.empty();
        }
        int pick;
        synchronized (LAST_REPLIES) {
            Integer last = listener == null ? null : LAST_REPLIES.get(listener);
            if (last == null) {
                pick = random.nextInt(REPLIES);
            } else {
                pick = (last + 1 + random.nextInt(REPLIES - 1)) % REPLIES;
            }
            if (listener != null) {
                if (LAST_REPLIES.size() >= MAX_LAST_REPLIES && !LAST_REPLIES.containsKey(listener)) {
                    LAST_REPLIES.clear();
                }
                LAST_REPLIES.put(listener, pick);
            }
        }
        return Optional.of(new SocialTextEntry(replyKey(pick + 1), 1.0D));
    }
}
