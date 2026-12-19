package io.github.izakyl.folkways.core.social.api;

import io.github.izakyl.folkways.core.colony.api.ColonyTopics;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;

/**
 * Bridges a resolved social exchange to the existing {@code ColonyTopics.Selected} structure carried by TalkPacket,
 * without adding a packet, a codec field or a bubble system. The selected line's translation key is encoded in the
 * selected content id; the existing Talk template renders it.
 */
public final class TalkBridge {

    public static final ResourceLocation SPEECH_KIND =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "social/speech");
    public static final ResourceLocation REPLY_KIND =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "social/reply");

    private TalkBridge() {
    }

    public static boolean isSpeech(ResourceLocation kind) {
        return SPEECH_KIND.equals(kind) || REPLY_KIND.equals(kind);
    }

    public static List<ColonyTopics.Selected> selected(SocialExchange exchange) {
        List<ColonyTopics.Selected> selected = new ArrayList<>(2);
        SocialSpeech speech = exchange.speech();
        selected.add(new ColonyTopics.Selected(SPEECH_KIND, content(speech.line()), Optional.empty(), "just now",
            speech.voice() == SocialVoice.PARTICIPANT));
        exchange.reply().ifPresent(reply -> selected.add(new ColonyTopics.Selected(REPLY_KIND, content(reply),
            Optional.empty(), "just now", false)));
        return List.copyOf(selected);
    }

    /** Translation key carried by one speech or reply selected entry, empty for ordinary colony events. */
    public static Optional<String> lineKey(ColonyTopics.Selected selected) {
        if (!isSpeech(selected.kind()) || selected.content().type() != ColonyTopics.ContentType.OTHER) {
            return Optional.empty();
        }
        return Optional.of(SocialTextKey.translationKey(selected.content().id()));
    }

    private static ColonyTopics.Content content(SocialTextEntry entry) {
        return new ColonyTopics.Content(ColonyTopics.ContentType.OTHER, entry.id(), 1);
    }
}
