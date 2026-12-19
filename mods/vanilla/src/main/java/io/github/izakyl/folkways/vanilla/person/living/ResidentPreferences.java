package io.github.izakyl.folkways.vanilla.person.living;

import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.base.persist.Writer;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.facility.api.Operating;
import io.github.izakyl.folkways.core.facility.api.Operations;
import io.github.izakyl.folkways.core.front.api.FacilityCatalog;
import io.github.izakyl.folkways.vanilla.person.ResidentEntity;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

/**
 * Facility preferences and dislikes (M25/W40). Permanent preferences are derived on demand from the resident UUID and
 * the registered production facility kinds (the existing {@link FacilityCatalog} registry); temporary preferences are
 * updated only at a day boundary and persisted as an optional field. Preferences only feed a mood source and never
 * touch work speed, perks or output directly.
 */
final class ResidentPreferences {
    static final String SOURCE_WORK = "work";

    record Permanent(ResourceLocation like, ResourceLocation dislike) {
        static final Permanent NONE = new Permanent(null, null);
    }

    record Temporary(ResourceLocation type, boolean like, long expiresAt, String source) {
    }

    record Entry(ResourceLocation type, boolean like, boolean temporary, long remaining) {
    }

    private record Streak(ResourceLocation type, int days, long day) {
    }

    private final Map<UUID, Temporary> temporary = new LinkedHashMap<>();
    private final Map<UUID, Streak> streaks = new LinkedHashMap<>();

    /** The registered facility types a resident can prefer: the production facility kinds, sorted stably. */
    static List<ResourceLocation> registeredTypes() {
        return FacilityCatalog.kinds(FacilityCatalog.Category.PRODUCTION);
    }

    /** Deterministic permanent preference from the UUID seed; reading, loading or moving never re-rolls it. */
    static Permanent permanent(UUID resident, ResidentPreferenceSettings settings) {
        if (!settings.enabled()) {
            return Permanent.NONE;
        }
        boolean wantsLike = settings.initialLikes() > 0;
        boolean wantsDislike = settings.dislikeEnabled() && settings.initialDislikes() > 0;
        if (!wantsLike && !wantsDislike) {
            return Permanent.NONE;
        }
        List<ResourceLocation> types = registeredTypes();
        if (types.isEmpty()) {
            return Permanent.NONE;
        }
        Random random = new Random(resident.getMostSignificantBits() ^ resident.getLeastSignificantBits());
        ResourceLocation like = null;
        int likeIndex = -1;
        if (wantsLike) {
            likeIndex = random.nextInt(types.size());
            like = types.get(likeIndex);
        }
        ResourceLocation dislike = null;
        if (wantsDislike) {
            if (like == null) {
                dislike = types.get(random.nextInt(types.size()));
            } else if (types.size() > 1) {
                int pick = random.nextInt(types.size() - 1);
                if (pick >= likeIndex) {
                    pick++;
                }
                dislike = types.get(pick);
            }
        }
        return new Permanent(like, dislike);
    }

    /** The facility kind of the work this resident is doing now, when it is a registered preference type. */
    static ResourceLocation facilityType(Colony colony, ResidentEntity person) {
        Optional<UUID> facility = person.activeWork().flatMap(work -> work.facility());
        if (facility.isEmpty()) {
            return null;
        }
        ResourceLocation kind = Operations.find(colony, facility.get()).map(Operating::kind).orElse(null);
        return kind != null && registeredTypes().contains(kind) ? kind : null;
    }

    Temporary temporary(UUID resident, long now) {
        Temporary held = temporary.get(resident);
        return held != null && held.expiresAt() > now ? held : null;
    }

    boolean prune(UUID resident, long now) {
        Temporary held = temporary.get(resident);
        if (held != null && held.expiresAt() <= now) {
            temporary.remove(resident);
            return true;
        }
        return false;
    }

    /** Updates the day-boundary work streak and may grant one temporary preference or dislike. */
    boolean observeWork(UUID resident, ResourceLocation type, long now, ServerLevel level,
            ResidentPreferenceSettings settings) {
        boolean changed = prune(resident, now);
        if (!settings.enabled() || !settings.temporaryEnabled() || type == null) {
            return changed;
        }
        if (!registeredTypes().contains(type)) {
            return changed;
        }
        long day = now / Mood.DAY;
        Streak streak = streaks.get(resident);
        if (streak != null && streak.day() == day) {
            return changed;
        }
        int days = streak != null && streak.type().equals(type) && day == streak.day() + 1
            ? streak.days() + 1 : 1;
        streaks.put(resident, new Streak(type, days, day));
        if (days < settings.temporaryDays() || temporary(resident, now) != null) {
            return changed;
        }
        if (level.random.nextDouble() >= settings.temporaryChance()) {
            return changed;
        }
        Permanent permanent = permanent(resident, settings);
        // A temporary preference never replaces or duplicates a permanent preference.
        if (type.equals(permanent.like()) || type.equals(permanent.dislike())) {
            return changed;
        }
        double likeWeight = settings.temporaryLikeWeight();
        double dislikeWeight = settings.dislikeEnabled() ? settings.temporaryDislikeWeight() : 0.0D;
        double total = likeWeight + dislikeWeight;
        if (total <= 0.0D) {
            return changed;
        }
        boolean like = level.random.nextDouble() * total < likeWeight;
        temporary.put(resident, new Temporary(type, like, now + settings.temporaryDurationTicks(), SOURCE_WORK));
        return true;
    }

    /** Mood contribution of the current facility type; zero when disabled, unrelated or expired. */
    int mood(UUID resident, ResourceLocation type, long now, ResidentPreferenceSettings settings) {
        if (!settings.enabled() || type == null) {
            return 0;
        }
        Permanent permanent = permanent(resident, settings);
        int permanentAmount = 0;
        if (type.equals(permanent.like())) {
            permanentAmount += settings.likeMood();
        }
        if (settings.dislikeEnabled() && type.equals(permanent.dislike())) {
            permanentAmount += settings.dislikeMood();
        }
        if (permanentAmount != 0) {
            return permanentAmount;
        }
        if (!settings.temporaryEnabled()) {
            return 0;
        }
        Temporary held = temporary(resident, now);
        if (held == null || !type.equals(held.type())) {
            return 0;
        }
        if (held.like()) {
            return settings.likeMood();
        }
        return settings.dislikeEnabled() ? settings.dislikeMood() : 0;
    }

    /** Panel entries: at most one permanent like, one dislike and one temporary preference. */
    List<Entry> entries(UUID resident, long now, ResidentPreferenceSettings settings) {
        if (!settings.enabled() || !settings.panelEnabled()) {
            return List.of();
        }
        List<Entry> entries = new ArrayList<>();
        Permanent permanent = permanent(resident, settings);
        if (permanent.like() != null) {
            entries.add(new Entry(permanent.like(), true, false, 0));
        }
        if (settings.dislikeEnabled() && permanent.dislike() != null) {
            entries.add(new Entry(permanent.dislike(), false, false, 0));
        }
        if (settings.temporaryEnabled()) {
            Temporary held = temporary(resident, now);
            if (held != null && (held.like() || settings.dislikeEnabled())) {
                entries.add(new Entry(held.type(), held.like(), true, held.expiresAt() - now));
            }
        }
        return List.copyOf(entries);
    }

    boolean retain(Set<UUID> belonging) {
        boolean changed = temporary.keySet().retainAll(belonging);
        streaks.keySet().retainAll(belonging);
        return changed;
    }

    void clear() {
        temporary.clear();
        streaks.clear();
    }

    /** Optional persisted form: one entry per resident holding a temporary preference. */
    ListTag save() {
        ListTag tags = new ListTag();
        temporary.forEach((resident, held) -> tags.add(Writer.of().uuid("resident", resident)
            .id("type", held.type()).flag("like", held.like()).longValue("expires_at", held.expiresAt())
            .string("source", held.source()).tag()));
        return tags;
    }

    void load(Reader reader) {
        temporary.clear();
        streaks.clear();
        for (Reader saved : reader.children("preferences")) {
            UUID resident = saved.uuid("resident").orElse(null);
            ResourceLocation type = saved.id("type").orElse(null);
            Boolean like = saved.flag("like").orElse(null);
            long expiresAt = saved.longValue("expires_at").orElse(0L);
            if (resident == null || type == null || like == null || expiresAt <= 0L) {
                continue;
            }
            temporary.put(resident, new Temporary(type, like, expiresAt,
                saved.string("source").orElse(SOURCE_WORK)));
        }
    }

    /** Convenience for tests and persistence checks. */
    CompoundTag savedEntry(UUID resident) {
        Temporary held = temporary.get(resident);
        return held == null ? new CompoundTag() : Writer.of().uuid("resident", resident).id("type", held.type())
            .flag("like", held.like()).longValue("expires_at", held.expiresAt()).string("source", held.source()).tag();
    }
}
