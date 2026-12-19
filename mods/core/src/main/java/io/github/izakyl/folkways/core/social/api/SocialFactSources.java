package io.github.izakyl.folkways.core.social.api;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.minecraft.resources.ResourceLocation;

/** Registry of fact sources; consulted only at an existing conversation event, capped per source. */
public final class SocialFactSources {

    private static final Map<ResourceLocation, SocialFactSource> SOURCES = new LinkedHashMap<>();

    private SocialFactSources() {
    }

    public static synchronized void install(ResourceLocation id, SocialFactSource source) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(source, "source");
        if (SOURCES.putIfAbsent(id, source) != null) {
            throw new IllegalArgumentException("Duplicate social fact source " + id);
        }
    }

    public static synchronized void uninstall(ResourceLocation id) {
        SOURCES.remove(id);
    }

    public static synchronized List<SocialFact> facts(SocialContext context, int maxPerSource) {
        if (maxPerSource <= 0) {
            return List.of();
        }
        List<SocialFact> facts = new ArrayList<>();
        for (SocialFactSource source : SOURCES.values()) {
            int taken = 0;
            for (SocialFact fact : source.facts(context)) {
                if (fact == null) {
                    continue;
                }
                facts.add(fact);
                if (++taken >= maxPerSource) {
                    break;
                }
            }
        }
        return List.copyOf(facts);
    }

    public static synchronized List<SocialFact> facts(SocialContext context) {
        return facts(context, Integer.MAX_VALUE);
    }
}
