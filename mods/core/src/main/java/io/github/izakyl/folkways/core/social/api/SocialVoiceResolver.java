package io.github.izakyl.folkways.core.social.api;

import java.util.Optional;
import java.util.UUID;

/** Chooses the speaking voice for one speaker and fact; voices never mix across pools. */
@FunctionalInterface
public interface SocialVoiceResolver {

    Optional<SocialVoice> resolve(SocialFact fact, SocialTopic topic, UUID speaker);

    /** Participants speak in the participant pool, uninvolved speakers use hearsay, personal commentary stays commentary. */
    SocialVoiceResolver STANDARD = (fact, topic, speaker) -> {
        boolean commentary = topic.voices().contains(SocialVoice.COMMENTARY);
        boolean participant = topic.voices().contains(SocialVoice.PARTICIPANT);
        boolean hearsay = topic.voices().contains(SocialVoice.NON_PARTICIPANT);
        if (commentary && !participant && !hearsay) {
            return Optional.of(SocialVoice.COMMENTARY);
        }
        if (fact.participants().contains(speaker)) {
            return participant ? Optional.of(SocialVoice.PARTICIPANT) : Optional.empty();
        }
        return hearsay ? Optional.of(SocialVoice.NON_PARTICIPANT) : Optional.empty();
    };
}
