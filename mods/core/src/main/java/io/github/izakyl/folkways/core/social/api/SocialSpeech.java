package io.github.izakyl.folkways.core.social.api;

import java.util.Objects;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;

/** One selected preset line, resolved for the speaking resident. */
public record SocialSpeech(SocialFact fact, SocialTopic topic, UUID speaker, SocialVoice voice,
        ResourceLocation tone, SocialTextEntry line) {

    public SocialSpeech {
        Objects.requireNonNull(fact, "fact");
        Objects.requireNonNull(topic, "topic");
        Objects.requireNonNull(speaker, "speaker");
        Objects.requireNonNull(voice, "voice");
        Objects.requireNonNull(tone, "tone");
        Objects.requireNonNull(line, "line");
    }
}
