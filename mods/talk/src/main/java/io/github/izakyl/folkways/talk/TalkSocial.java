package io.github.izakyl.folkways.talk;

import io.github.izakyl.folkways.core.social.api.SocialBuiltins;
import io.github.izakyl.folkways.core.social.api.SocialContext;
import io.github.izakyl.folkways.core.social.api.SocialReplies;
import io.github.izakyl.folkways.core.social.api.SocialSpeech;
import io.github.izakyl.folkways.core.social.api.SocialTextEntry;
import io.github.izakyl.folkways.core.social.api.SocialTextPools;
import io.github.izakyl.folkways.core.social.api.SocialVoice;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.util.RandomSource;

/**
 * Optional Talk host for M29/W42: exposes the existing talk templates as preset pools. Only the templates already in
 * the language files are registered, so no new translation key and no new content is introduced; topics without a
 * pool (facility status, work form) stay silent until a later text library supplies one.
 */
public final class TalkSocial {

    private static boolean installed;

    private TalkSocial() {
    }

    public static synchronized void install() {
        if (installed) {
            return;
        }
        installed = true;
        for (String reason : SocialBuiltins.LIFE_REASONS) {
            var topic = SocialBuiltins.lifeTopic(reason);
            for (boolean positive : new boolean[] {true, false}) {
                var tone = positive ? SocialBuiltins.TONE_POSITIVE : SocialBuiltins.TONE_NEGATIVE;
                String sign = positive ? "positive" : "negative";
                for (int variant = 1; variant <= 3; variant++) {
                    SocialTextPools.register(topic, SocialVoice.COMMENTARY, tone, SocialTextPools.ANY_LANGUAGE,
                        new SocialTextEntry("folkways.talk.topic." + reason + "." + sign + "." + variant, 1.0D));
                }
            }
        }
        SocialReplies.register(TalkSocial::reply);
    }

    private static Optional<SocialTextEntry> reply(SocialSpeech speech, UUID listener, SocialContext context,
            RandomSource random) {
        String sign;
        if (SocialBuiltins.TONE_POSITIVE.equals(speech.tone())) {
            sign = "positive";
        } else if (SocialBuiltins.TONE_NEGATIVE.equals(speech.tone())) {
            sign = "negative";
        } else {
            return Optional.empty();
        }
        return Optional.of(new SocialTextEntry("folkways.talk.reply." + sign + "." + (random.nextInt(3) + 1), 1.0D));
    }
}
