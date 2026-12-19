package io.github.izakyl.folkways.core.social.api;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;

/**
 * Built-in logical ids shared by the core contracts, the vanilla fact sources and the optional talk host.
 * They name social topics and open tone tags; none of them is a content registry entry or a saved field.
 */
public final class SocialBuiltins {

    public static final ResourceLocation SCOPE_COLONY = ResourceLocation.fromNamespaceAndPath("folkways_core", "colony");
    public static final ResourceLocation COLONY_EVENT =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "colony_event");
    public static final ResourceLocation WORK_FORM =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "work_form");
    public static final ResourceLocation TONE_POSITIVE =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "positive");
    public static final ResourceLocation TONE_NEGATIVE =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "negative");

    public static final List<String> LIFE_REASONS = List.of("food", "dining", "drink", "housing", "rest",
        "leisure", "social", "safety", "environment");

    public static final ResourceLocation COLONY_EVENT_SOURCE =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "colony_topics");
    public static final ResourceLocation WORK_SOURCE =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "work");
    public static final ResourceLocation LIFE_SOURCE =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "life");
    /** Fact source id for the M28/W44 projection of M27 facility memory. */
    public static final ResourceLocation FACILITY_SOURCE =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "facility_memory");
    private static final String FACILITY_TOPIC_PREFIX = "facility_status/";

    private SocialBuiltins() {
    }

    public static ResourceLocation lifeTopic(String reason) {
        return ResourceLocation.fromNamespaceAndPath("folkways_core", "life/" + reason);
    }

    /** The M28/W44 facility-status topic for one facility kind; tone carries the memory kind id. */
    public static ResourceLocation facilityTopic(ResourceLocation facilityKind) {
        return ResourceLocation.fromNamespaceAndPath("folkways_core",
            FACILITY_TOPIC_PREFIX + facilityKind.getNamespace() + "/" + facilityKind.getPath());
    }

    public static boolean isFacilityTopic(ResourceLocation topic) {
        return topic != null && "folkways_core".equals(topic.getNamespace())
            && topic.getPath().startsWith(FACILITY_TOPIC_PREFIX)
            && topic.getPath().indexOf('/', FACILITY_TOPIC_PREFIX.length()) > 0;
    }

    public static Optional<ResourceLocation> facilityKindOfTopic(ResourceLocation topic) {
        if (!isFacilityTopic(topic)) {
            return Optional.empty();
        }
        String tail = topic.getPath().substring(FACILITY_TOPIC_PREFIX.length());
        int slash = tail.indexOf('/');
        ResourceLocation kind = ResourceLocation.tryParse(tail.substring(0, slash) + ":" + tail.substring(slash + 1));
        return Optional.ofNullable(kind);
    }

    /** The tone / pool key for one facility memory kind id, shared by the W42 pools and the W45 text library. */
    public static ResourceLocation facilityTone(String statusId) {
        return ResourceLocation.fromNamespaceAndPath("folkways_core", FACILITY_TOPIC_PREFIX + statusId);
    }

    /** Built-in topic declarations; the shipped facts have no text of their own until a text source registers one. */
    public static List<SocialTopic> topics() {
        List<SocialTopic> topics = new ArrayList<>();
        topics.add(new SocialTopic(COLONY_EVENT, SocialTopic.Category.FACILITY_STATUS, Set.of(),
            Set.of(SocialVoice.PARTICIPANT, SocialVoice.NON_PARTICIPANT), COLONY_EVENT_SOURCE,
            SocialTopic.Visibility.COLONY));
        topics.add(new SocialTopic(WORK_FORM, SocialTopic.Category.WORK_FORM, Set.of(),
            Set.of(SocialVoice.PARTICIPANT, SocialVoice.NON_PARTICIPANT), WORK_SOURCE,
            SocialTopic.Visibility.COLONY));
        for (String reason : LIFE_REASONS) {
            topics.add(new SocialTopic(lifeTopic(reason), SocialTopic.Category.LIFE_COMMENTARY, Set.of(),
                Set.of(SocialVoice.COMMENTARY), LIFE_SOURCE, SocialTopic.Visibility.COLONY));
        }
        return List.copyOf(topics);
    }
}
