package io.github.izakyl.folkways.core.social.api;

import java.util.Optional;
import java.util.UUID;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;

/** Optional extension that picks a tone for a speaker and topic; traits or mood can plug in here without new state. */
@FunctionalInterface
public interface SocialToneProvider {

    Optional<ResourceLocation> choose(SocialFact fact, SocialTopic topic, UUID speaker, SocialVoice voice,
        Set<ResourceLocation> available, RandomSource random);
}
