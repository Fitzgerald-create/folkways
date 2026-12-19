package io.github.izakyl.folkways.core.social.api;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;

/**
 * A registered kind of resident speech (M29): its category, tags, allowed voices, fact source and visibility.
 * The topic only declares what may be said; the fact supplies the instance and its participants.
 */
public record SocialTopic(ResourceLocation id, Category category, Set<ResourceLocation> tags,
        Set<SocialVoice> voices, ResourceLocation source, Visibility visibility) {

    public enum Category {
        FACILITY_STATUS, WORK_FORM, LIFE_COMMENTARY, CUSTOM
    }

    public enum Visibility {
        /** Any resident of the colony may speak of the fact, participants in their own voice and others in hearsay. */
        COLONY,
        /** Only residents named as participants of the fact may speak of it. */
        PARTICIPANTS
    }

    public SocialTopic {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(category, "category");
        tags = Set.copyOf(Objects.requireNonNull(tags, "tags"));
        voices = Set.copyOf(Objects.requireNonNull(voices, "voices"));
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(visibility, "visibility");
        if (voices.isEmpty()) {
            throw new IllegalArgumentException("social topic " + id + " needs at least one voice");
        }
    }

    /** Whether this topic's declared visibility admits the speaker for the given fact. */
    public boolean visibleTo(SocialFact fact, UUID speaker) {
        return visibility == Visibility.COLONY || fact.participants().contains(speaker);
    }
}
