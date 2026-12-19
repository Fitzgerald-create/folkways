package io.github.izakyl.folkways.core.social.api;

import java.util.Optional;
import java.util.UUID;
import net.minecraft.util.RandomSource;

/** Optional listener reply pool; replies never propagate the fact or create heard state. */
@FunctionalInterface
public interface SocialReplyProvider {

    Optional<SocialTextEntry> reply(SocialSpeech speech, UUID listener, SocialContext context, RandomSource random);
}
