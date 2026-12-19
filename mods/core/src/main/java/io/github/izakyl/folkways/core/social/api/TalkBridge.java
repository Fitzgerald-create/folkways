package io.github.izakyl.folkways.core.social.api;

import io.github.izakyl.folkways.core.colony.api.ColonyTopics;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryBridge;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;

/**
 * Bridges a resolved social exchange to the existing {@code ColonyTopics.Selected} structure carried by TalkPacket,
 * without adding a packet, a codec field or a bubble system. The selected line's translation key is encoded in the
 * selected content id; the existing Talk template renders it. A facility-status speech also adds one structured
 * facility fact entry (facility name, status kind, time, source category) for the optional AI prompt; without Talk
 * that entry is absent and the exchange degrades normally.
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
        return selected(exchange, exchange.speech().fact().at());
    }

    public static List<ColonyTopics.Selected> selected(SocialExchange exchange, long now) {
        List<ColonyTopics.Selected> selected = new ArrayList<>(3);
        SocialSpeech speech = exchange.speech();
        selected.add(new ColonyTopics.Selected(SPEECH_KIND, content(speech.line()), Optional.empty(), "just now",
            speech.voice() == SocialVoice.PARTICIPANT));
        facilityFact(speech, now).ifPresent(selected::add);
        exchange.reply().ifPresent(reply -> selected.add(new ColonyTopics.Selected(REPLY_KIND, content(reply),
            Optional.empty(), "just now", false)));
        return List.copyOf(selected);
    }

    private static Optional<ColonyTopics.Selected> facilityFact(SocialSpeech speech, long now) {
        if (!SocialBuiltins.isFacilityTopic(speech.topic().id())) {
            return Optional.empty();
        }
        Optional<ResourceLocation> facilityKind = SocialBuiltins.facilityKindOfTopic(speech.topic().id());
        Optional<UUID> facility = FacilityMemoryBridge.facilityOf(speech.fact().subject());
        if (facilityKind.isEmpty() || facility.isEmpty()) {
            return Optional.empty();
        }
        ResourceLocation tone = speech.tone();
        String prefix = "facility_status/";
        String statusId = tone.getPath().startsWith(prefix) ? tone.getPath().substring(prefix.length()) : tone.getPath();
        ResourceLocation source = speech.fact().tags().stream()
            .filter(tag -> !tag.equals(facilityKind.get()) && !tag.equals(tone))
            .findFirst().orElse(SocialBuiltins.FACILITY_SOURCE);
        return FacilityMemoryBridge.selected(facility.get(), facilityKind.get(), statusId, speech.fact().at(),
            source, speech.fact().participants(), speech.speaker(), now);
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
