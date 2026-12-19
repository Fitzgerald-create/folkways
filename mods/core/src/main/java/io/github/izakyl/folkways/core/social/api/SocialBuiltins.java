package io.github.izakyl.folkways.core.social.api;

import java.util.ArrayList;
import java.util.List;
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

    private SocialBuiltins() {
    }

    public static ResourceLocation lifeTopic(String reason) {
        return ResourceLocation.fromNamespaceAndPath("folkways_core", "life/" + reason);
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
