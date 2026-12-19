package io.github.izakyl.folkways.core.social.api;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.util.RandomSource;

/** Registered listener reply providers, asked in registration order for the first available reply. */
public final class SocialReplies {

    private static final List<SocialReplyProvider> PROVIDERS = new CopyOnWriteArrayList<>();

    private SocialReplies() {
    }

    public static void register(SocialReplyProvider provider) {
        PROVIDERS.add(Objects.requireNonNull(provider, "provider"));
    }

    public static void unregister(SocialReplyProvider provider) {
        PROVIDERS.remove(provider);
    }

    public static Optional<SocialTextEntry> choose(SocialSpeech speech, UUID listener, SocialContext context,
            RandomSource random) {
        for (SocialReplyProvider provider : PROVIDERS) {
            Optional<SocialTextEntry> reply = provider.reply(speech, listener, context, random);
            if (reply.isPresent()) {
                return reply;
            }
        }
        return Optional.empty();
    }
}
