package io.github.izakyl.folkways.vanilla.facility;

import io.github.izakyl.folkways.core.card.api.notice.Line;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.colony.api.ColonyView;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityActiveTag;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemory;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryMode;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemorySettings;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityTagSettings;
import io.github.izakyl.folkways.core.front.api.HoldingKind;
import io.github.izakyl.folkways.core.social.api.SocialTextEntry;
import io.github.izakyl.folkways.vanilla.person.ResidentEntity;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

/**
 * The one short neutral sentence a tracked production facility adds to its card for M27/W45 recent status. It follows
 * the single activeTag of the facility: a specific real event or real work activity tag first, busy/idle fallback,
 * and blank when no tag exists. The line comes from the shipped card text pool, cached until the tag changes or the
 * tuning is reloaded; a missing pool yields blank rather than a generated sentence. No per-tick recomputation happens
 * here: the card asks on demand, and only a tag change or a new draw selects another preset line.
 */
public final class FacilityMemoryCard {

    private record Cached(long revision, String tagId, ResourceLocation entryId, String key) {
    }

    private static final Map<UUID, Cached> CACHE = new LinkedHashMap<>();
    private static final Map<String, ResourceLocation> LAST = new LinkedHashMap<>();
    private static final int CACHE_LIMIT = 1024;

    private FacilityMemoryCard() {
    }

    public static Optional<Line> lines(HoldingKind.Held held, ColonyView view) {
        return lines(held.colony(), held.id(), held.delegation(), view.level());
    }

    public static Optional<Line> lines(Colony colony, UUID facility, ResourceLocation kind, ServerLevel level) {
        FacilityMemorySettings settings = FacilityMemorySettings.current();
        if (!settings.tracks(kind)) {
            return Optional.empty();
        }
        FacilityMemoryMode effective = FacilityMemory.effectiveMode(settings);
        if (!effective.showsPanel()) {
            return Optional.empty();
        }
        long now = level.getGameTime();
        FacilityMemory.status(colony, facility, kind, now);
        FacilityTextContent.install();
        Set<ResourceLocation> doings = currentDoings(colony, level, facility);
        Optional<FacilityActiveTag> active = FacilityMemory.activeTag(colony, facility, kind, now, doings);
        if (active.isEmpty()) {
            return Optional.empty();
        }
        FacilityActiveTag tag = active.get();
        long revision = settings.revision() * 31L + FacilityTagSettings.revision();
        Cached cached = cached(facility, revision, tag.id());
        String key;
        if (cached != null) {
            key = cached.key();
        } else {
            ResourceLocation excluded;
            synchronized (CACHE) {
                excluded = LAST.get(tag.id());
            }
            Optional<SocialTextEntry> selected = FacilityTextContent.selectCard(tag, level.random, excluded);
            if (selected.isEmpty()) {
                return Optional.empty();
            }
            key = selected.get().key();
            ResourceLocation entryId = selected.get().id();
            synchronized (CACHE) {
                if (CACHE.size() >= CACHE_LIMIT && !CACHE.containsKey(facility)) {
                    CACHE.clear();
                }
                CACHE.put(facility, new Cached(revision, tag.id(), entryId, key));
                LAST.put(tag.id(), entryId);
                if (LAST.size() >= CACHE_LIMIT) {
                    LAST.remove(LAST.keySet().iterator().next());
                }
            }
        }
        return Optional.of(Line.text(Component.translatable(key)));
    }

    private static Cached cached(UUID facility, long revision, String tagId) {
        synchronized (CACHE) {
            Cached cached = CACHE.get(facility);
            if (cached == null || cached.revision() != revision || !cached.tagId().equals(tagId)) {
                return null;
            }
            return cached;
        }
    }

    private static Set<ResourceLocation> currentDoings(Colony colony, ServerLevel level, UUID facility) {
        Set<ResourceLocation> doings = new LinkedHashSet<>();
        for (var resident : colony.residents()) {
            if (!(level.getEntity(resident.id()) instanceof ResidentEntity person)) {
                continue;
            }
            person.activeWork().filter(work -> work.facility().filter(facility::equals).isPresent())
                .ifPresent(work -> doings.add(work.doing()));
        }
        return doings;
    }

    /** Resets only the in-memory card line cache; used by tests and never persisted. */
    static void clearCache() {
        synchronized (CACHE) {
            CACHE.clear();
            LAST.clear();
        }
    }
}
