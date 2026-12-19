package io.github.izakyl.folkways.core.social.api;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;

/** Stability registry for social topics; new features register topics, facts and pools without touching Talk. */
public final class SocialTopicRegistry {

    private static final Map<ResourceLocation, SocialTopic> TOPICS = new LinkedHashMap<>();

    private SocialTopicRegistry() {
    }

    public static synchronized void register(SocialTopic topic) {
        Objects.requireNonNull(topic, "topic");
        if (TOPICS.putIfAbsent(topic.id(), topic) != null) {
            throw new IllegalArgumentException("Duplicate social topic " + topic.id());
        }
    }

    public static synchronized Optional<SocialTopic> find(ResourceLocation id) {
        return Optional.ofNullable(TOPICS.get(id));
    }

    public static synchronized List<SocialTopic> all() {
        return List.copyOf(TOPICS.values());
    }
}
