package io.github.izakyl.folkways.core.social.api;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** A resolved speech plus the optional listener reply; the reply carries no fact and grants no knowledge. */
public record SocialExchange(SocialSpeech speech, UUID listener, Optional<SocialTextEntry> reply) {

    public SocialExchange {
        Objects.requireNonNull(speech, "speech");
        Objects.requireNonNull(listener, "listener");
        reply = Objects.requireNonNull(reply, "reply");
    }
}
