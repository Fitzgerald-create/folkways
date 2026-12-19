package io.github.izakyl.folkways.talk;

import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryBridge;
import io.github.izakyl.folkways.core.social.api.TalkBridge;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;

public final class TalkLines {

    public record Line(TalkPacket.Speaker speaker, String key) {
    }

    private TalkLines() {
    }

    /** Number of template lines shown before the bubble expires: preset exchange 1 or 2, monologue 1, dialogue 4. */
    public static int lineCount(TalkPacket packet) {
        if (selected(packet, TalkBridge.SPEECH_KIND).isPresent()) {
            return selected(packet, TalkBridge.REPLY_KIND).isPresent() ? 2 : 1;
        }
        // M28/W44 facility-status branch: with no pooled line the branch stays silent instead of falling back.
        if (hasFacilityFact(packet)) {
            return 0;
        }
        return packet.monologue() ? 1 : 4;
    }

    public static Line line(TalkPacket packet, int index) {
        Optional<String> speech = selected(packet, TalkBridge.SPEECH_KIND);
        if (speech.isPresent()) {
            if (index % 2 == 1) {
                Optional<String> reply = selected(packet, TalkBridge.REPLY_KIND);
                if (reply.isPresent()) {
                    return new Line(packet.second(), reply.get());
                }
            }
            return new Line(packet.first(), speech.get());
        }
        if (hasFacilityFact(packet)) {
            // No pooled facility-status line: silent branch; lineCount returns 0 so this is never rendered.
            return new Line(packet.first(), "");
        }
        TalkPacket.Speaker speaker = index == 0 || index == 3 ? packet.first() : packet.second();
        TalkPacket.Speaker subject = index < 2 ? packet.first() : packet.second();
        if (packet.interaction().equals("deep_talk") || packet.interaction().equals("slight")
                || packet.interaction().equals("chitchat")) {
            return new Line(speaker, "folkways.talk.interaction." + packet.interaction() + "." + (index + 1));
        }
        String sign = subject.topic().positive() ? "positive" : "negative";
        int variant = Topics.variant(packet.session(), index) + 1;
        String key = index % 2 == 0
            ? "folkways.talk.topic." + subject.topic().key() + "." + sign + "." + variant
            : "folkways.talk.reply." + sign + "." + variant;
        if (index % 2 == 1 && speaker.snapshot().isPresent()) {
            var persona = speaker.snapshot().get().persona();
            for (String trait : java.util.List.of("cheerful", "gloomy", "reserved", "chatty")) {
                if (persona.contains(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("folkways_vanilla", trait))) {
                    key = "folkways.talk.persona." + trait + "." + sign;
                    break;
                }
            }
        }
        return new Line(speaker, key);
    }

    /** Whether the packet carries the structured M28/W44 facility status fact entry. */
    public static boolean hasFacilityFact(TalkPacket packet) {
        return packet.colonyTopics().stream().anyMatch(entry -> FacilityMemoryBridge.isFactKind(entry.kind()));
    }

    private static Optional<String> selected(TalkPacket packet, ResourceLocation kind) {
        return packet.colonyTopics().stream().filter(selected -> kind.equals(selected.kind())).findFirst()
            .flatMap(TalkBridge::lineKey);
    }
}
