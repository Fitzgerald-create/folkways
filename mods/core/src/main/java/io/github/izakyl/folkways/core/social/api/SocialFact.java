package io.github.izakyl.folkways.core.social.api;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;

/**
 * One concrete thing a resident can talk about (M29): its topic, subject, tags, participants, scope and expiry.
 * Facts are derived on demand or published on events; nothing here is persisted and no heard/knowledge state exists.
 * {@code at} is an optional fact time (0 when the source has none) used by the M28/W44 facility status projection.
 */
public record SocialFact(ResourceLocation topic, ResourceLocation subject, Set<ResourceLocation> tags,
        Set<UUID> participants, ResourceLocation scope, long expiresAt, long at) {

    public SocialFact(ResourceLocation topic, ResourceLocation subject, Set<ResourceLocation> tags,
            Set<UUID> participants, ResourceLocation scope, long expiresAt) {
        this(topic, subject, tags, participants, scope, expiresAt, 0L);
    }

    public SocialFact {
        Objects.requireNonNull(topic, "topic");
        Objects.requireNonNull(subject, "subject");
        tags = Set.copyOf(Objects.requireNonNull(tags, "tags"));
        participants = Set.copyOf(Objects.requireNonNull(participants, "participants"));
        Objects.requireNonNull(scope, "scope");
        if (at < 0L) {
            throw new IllegalArgumentException("social fact at must not be negative: " + at);
        }
    }

    public boolean expired(long now) {
        return now >= expiresAt;
    }
}
