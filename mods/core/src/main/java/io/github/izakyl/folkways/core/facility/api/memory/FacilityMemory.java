package io.github.izakyl.folkways.core.facility.api.memory;

import io.github.izakyl.folkways.core.base.persist.Reader;
import io.github.izakyl.folkways.core.colony.api.Claim;
import io.github.izakyl.folkways.core.colony.api.Colony;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.ModList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * M27 facility recent memory: a bounded, versioned, per-facility event ring stored in the colony's kept bag under
 * {@link #OWNER}, keyed by the facility id. Events are reported by real sources through {@link #sink(Colony)} or
 * the work-activity hooks, merged inside a short window, pruned by category TTL and capped per facility. Nothing here
 * changes production, quality, work speed, grades, styles, relationships or resident actions, and nothing runs on a
 * per-tick scan across all facilities: reads and queries are on demand and writes happen only on activity changes,
 * reports, idle transitions and facility removal.
 */
public final class FacilityMemory {

    public static final ResourceLocation OWNER =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "facility_memory");
    public static final ResourceLocation WORK_ACTIVITY_SOURCE = FacilityMemorySources.WORK_ACTIVITY;
    public static final int FORMAT_VERSION = 1;
    public static final String TALK_MOD_ID = "folkways_talk";

    private static final String KEY_VERSION = "version";
    private static final String KEY_LAST_STATUS = "lastStatusChangedAt";
    private static final String KEY_EVENTS = "events";
    private static final Logger LOGGER = LoggerFactory.getLogger("folkways-facility-memory");

    private FacilityMemory() {
    }

    private record Stored(long lastStatusChangedAt, List<FacilityMemoryEvent> events, List<CompoundTag> unread) {
        private static final Stored EMPTY = new Stored(0L, List.of(), List.of());

        private boolean empty() {
            return lastStatusChangedAt == 0L && events.isEmpty() && unread.isEmpty();
        }
    }

    /** Whether the optional talk host is installed; without it talk modes degrade to {@link FacilityMemoryMode#PANEL}. */
    public static boolean talkAvailable() {
        try {
            return ModList.get().isLoaded(TALK_MOD_ID);
        } catch (RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    public static FacilityMemoryMode effectiveMode() {
        return effectiveMode(FacilityMemorySettings.current());
    }

    public static FacilityMemoryMode effectiveMode(FacilityMemorySettings settings) {
        Objects.requireNonNull(settings, "settings");
        FacilityMemoryMode configured = settings.mode();
        if (!configured.wantsTalk()) {
            return configured;
        }
        return talkAvailable() ? configured : FacilityMemoryMode.PANEL;
    }

    /** The facility kind named by the claim that owns the facility, such as a held zone's delegation id. */
    public static Optional<ResourceLocation> kindOf(Colony colony, UUID facility) {
        return colony.claim(facility).map(Claim::owner);
    }

    /** A sink writing real events into this colony's facility memory. */
    public static FacilityMemorySink sink(Colony colony) {
        Objects.requireNonNull(colony, "colony");
        return (facility, event) -> report(colony, facility, event);
    }

    /** True when the current mode and category accept this event; false when the record was refused. */
    public static boolean report(Colony colony, UUID facility, FacilityMemoryEvent event) {
        Objects.requireNonNull(colony, "colony");
        Objects.requireNonNull(facility, "facility");
        Objects.requireNonNull(event, "event");
        try {
            if (colony.claim(facility).isEmpty()) {
                return false;
            }
            FacilityMemorySettings settings = FacilityMemorySettings.current();
            if (effectiveMode(settings) == FacilityMemoryMode.OFF) {
                return false;
            }
            FacilityMemorySettings.Category category = settings.category(event.kind());
            if (!category.enabled()) {
                return false;
            }
            Stored stored = load(colony, facility);
            Stored next = withEvent(stored, event, settings);
            if (!next.equals(stored)) {
                save(colony, facility, next);
            }
            return true;
        } catch (RuntimeException broken) {
            LOGGER.warn("Could not record facility memory event for {}", facility, broken);
            return false;
        }
    }

    /** Records that real work activity started at a facility, when its kind is tracked and BUSY is enabled. */
    public static void activityStarted(Colony colony, UUID facility, long now) {
        try {
            if (effectiveMode() == FacilityMemoryMode.OFF) {
                return;
            }
            kindOf(colony, facility).ifPresent(kind -> activityStarted(colony, facility, kind, now));
        } catch (RuntimeException broken) {
            LOGGER.warn("Could not resolve facility activity kind for {}", facility, broken);
        }
    }

    /** Records that real work activity started at a facility whose kind is already known. */
    public static void activityStarted(Colony colony, UUID facility, ResourceLocation kind, long now) {
        Objects.requireNonNull(colony, "colony");
        Objects.requireNonNull(facility, "facility");
        try {
            if (colony.claim(facility).isEmpty()) {
                return;
            }
            FacilityMemorySettings settings = FacilityMemorySettings.current();
            if (effectiveMode(settings) == FacilityMemoryMode.OFF || !settings.tracks(kind)) {
                return;
            }
            Stored stored = load(colony, facility);
            Stored next = new Stored(now, stored.events(), stored.unread());
            if (settings.category(FacilityMemoryKind.BUSY).enabled()) {
                FacilityMemoryEvent event = new FacilityMemoryEvent(FacilityMemoryKind.BUSY,
                    FacilityMemoryTone.NEUTRAL, WORK_ACTIVITY_SOURCE, now, 0, 1, List.of(), Optional.empty());
                next = withEvent(next, event, settings);
            } else {
                Stored pruned = pruned(next, settings, now, false);
                next = pruned == null ? new Stored(now, List.of(), stored.unread()) : pruned;
            }
            if (!next.equals(stored)) {
                save(colony, facility, next);
            }
        } catch (RuntimeException broken) {
            LOGGER.warn("Could not record facility activity start for {}", facility, broken);
        }
    }

    /** Records that real work activity stopped at a facility, starting the idle observation window. */
    public static void activityStopped(Colony colony, UUID facility, long now) {
        try {
            if (effectiveMode() == FacilityMemoryMode.OFF) {
                return;
            }
            kindOf(colony, facility).ifPresent(kind -> activityStopped(colony, facility, kind, now));
        } catch (RuntimeException broken) {
            LOGGER.warn("Could not resolve facility activity kind for {}", facility, broken);
        }
    }

    /** Records that real work activity stopped at a facility whose kind is already known. */
    public static void activityStopped(Colony colony, UUID facility, ResourceLocation kind, long now) {
        Objects.requireNonNull(colony, "colony");
        Objects.requireNonNull(facility, "facility");
        try {
            if (colony.claim(facility).isEmpty()) {
                return;
            }
            FacilityMemorySettings settings = FacilityMemorySettings.current();
            if (effectiveMode(settings) == FacilityMemoryMode.OFF || !settings.tracks(kind)) {
                return;
            }
            boolean hadEntry = hasEntry(colony, facility);
            if (!hadEntry && !settings.category(FacilityMemoryKind.IDLE).enabled()) {
                return;
            }
            Stored stored = load(colony, facility);
            Stored next = new Stored(now, stored.events(), stored.unread());
            Stored pruned = pruned(next, settings, now, false);
            next = pruned == null ? new Stored(now, List.of(), stored.unread()) : pruned;
            if (!next.equals(stored)) {
                save(colony, facility, next);
            }
        } catch (RuntimeException broken) {
            LOGGER.warn("Could not record facility activity stop for {}", facility, broken);
        }
    }

    /** Removes all memory of a removed facility; a facility recreated later gets a new id and inherits nothing. */
    public static void forget(Colony colony, UUID facility) {
        Objects.requireNonNull(colony, "colony");
        Objects.requireNonNull(facility, "facility");
        try {
            forgetEntry(colony, facility);
        } catch (RuntimeException broken) {
            LOGGER.warn("Could not forget facility memory for {}", facility, broken);
        }
    }

    /**
     * Read-only projection of recent facility status for M28 talk: derives at most one fresh, visible event per
     * tracked facility on demand. It never writes, never infers idle and returns empty when Talk is absent or the
     * effective mode does not want talk, so a facility without a real recent event yields nothing. The topic carries
     * the single W45 activeTag resolved from its events and the supplied real work activities.
     */
    public static List<FacilityMemoryTopic> recentTopics(Colony colony, long now, int limit) {
        return recentTopics(colony, now, limit, Map.of());
    }

    /** As {@link #recentTopics(Colony, long, int)} with real current work activity ids per facility for activeTag. */
    public static List<FacilityMemoryTopic> recentTopics(Colony colony, long now, int limit,
            Map<UUID, ? extends Collection<ResourceLocation>> activities) {
        Objects.requireNonNull(colony, "colony");
        Objects.requireNonNull(activities, "activities");
        if (limit <= 0) {
            return List.of();
        }
        FacilityMemorySettings settings = FacilityMemorySettings.current();
        if (!effectiveMode(settings).wantsTalk() || !talkAvailable()) {
            return List.of();
        }
        record Rated(FacilityMemoryTopic topic, double score) {
        }
        List<Rated> rated = new ArrayList<>();
        for (Claim claim : colony.claims()) {
            ResourceLocation kind = claim.owner();
            if (!settings.tracks(kind)) {
                continue;
            }
            Stored stored = load(colony, claim.id());
            if (stored.events().isEmpty()) {
                continue;
            }
            FacilityMemoryEvent best = null;
            double bestScore = 0.0D;
            for (FacilityMemoryEvent event : stored.events()) {
                long ttl = settings.ttlTicks(event.kind());
                if (now - event.at() > ttl) {
                    continue;
                }
                FacilityMemorySettings.Category category = settings.category(event.kind());
                if (!category.enabled() || category.weight() <= 0.0D) {
                    continue;
                }
                if (FacilityMemorySources.find(event.source()).isEmpty()) {
                    continue;
                }
                long age = Math.max(0L, now - event.at());
                double decay = Math.max(0.0D, 1.0D - (double) age / (double) Math.max(1L, ttl));
                double score = category.weight() * decay;
                if (score <= 0.0D) {
                    continue;
                }
                if (best == null || betterEvent(event, score, best, bestScore)) {
                    best = event;
                    bestScore = score;
                }
            }
            if (best == null) {
                continue;
            }
            Collection<ResourceLocation> doings = activities.get(claim.id());
            if (doings == null) {
                doings = List.of();
            }
            Optional<TagResolution> resolution = resolveActiveTag(kind, stored, now, doings, settings,
                colony.facilityWorking(claim.id()));
            if (resolution.isEmpty()) {
                continue;
            }
            TagResolution chosen = resolution.get();
            FacilityMemoryEvent meta = chosen.event() != null ? chosen.event() : best;
            long ttl = settings.ttlTicks(meta.kind());
            FacilityMemoryTopic topic = new FacilityMemoryTopic(claim.id(), kind, meta.kind(), meta.tone(),
                meta.at(), meta.source(), meta.participants(), meta.at() + ttl + 1L, chosen.state());
            rated.add(new Rated(topic, chosen.score()));
        }
        rated.sort(Comparator.<Rated>comparingDouble(entry -> -entry.score())
            .thenComparing(entry -> entry.topic().facilityKind().toString())
            .thenComparing(entry -> entry.topic().facility().toString()));
        List<FacilityMemoryTopic> topics = new ArrayList<>(Math.min(limit, rated.size()));
        for (Rated entry : rated) {
            if (topics.size() >= limit) {
                break;
            }
            topics.add(entry.topic());
        }
        return List.copyOf(topics);
    }

    private record TagCandidate(String state, FacilityMemoryEvent event, long at, double score) {
    }

    private record TagResolution(String state, FacilityMemoryEvent event, double score) {
    }

    private static Optional<TagResolution> resolveActiveTag(ResourceLocation kind, Stored stored, long now,
            Collection<ResourceLocation> activities, FacilityMemorySettings settings, boolean working) {
        FacilityTagSettings tags = FacilityTagSettings.current();
        List<TagCandidate> specific = new ArrayList<>();
        List<TagCandidate> fallback = new ArrayList<>();
        for (FacilityMemoryEvent event : stored.events()) {
            long ttl = settings.ttlTicks(event.kind());
            if (now - event.at() > ttl) {
                continue;
            }
            FacilityMemorySettings.Category category = settings.category(event.kind());
            if (!category.enabled() || category.weight() <= 0.0D) {
                continue;
            }
            if (FacilityMemorySources.find(event.source()).isEmpty()) {
                continue;
            }
            Optional<String> mapped = tags.stateForEvent(event);
            if (mapped.isEmpty() || !FacilityActiveTag.valid(kind, mapped.get())) {
                continue;
            }
            long age = Math.max(0L, now - event.at());
            double decay = Math.max(0.0D, 1.0D - (double) age / (double) Math.max(1L, ttl));
            double score = category.weight() * decay;
            if (score <= 0.0D) {
                continue;
            }
            TagCandidate candidate = new TagCandidate(mapped.get(), event, event.at(), score);
            if ("busy".equals(mapped.get()) || "idle".equals(mapped.get())) {
                fallback.add(candidate);
            } else {
                specific.add(candidate);
            }
        }
        FacilityMemorySettings.Category busy = settings.category(FacilityMemoryKind.BUSY);
        if (busy.enabled() && busy.weight() > 0.0D) {
            for (ResourceLocation doing : activities) {
                Optional<String> mapped = tags.stateForActivity(doing);
                if (mapped.isEmpty() || !FacilityActiveTag.valid(kind, mapped.get())) {
                    continue;
                }
                String state = mapped.get();
                TagCandidate candidate = new TagCandidate(state, null, now, busy.weight());
                if ("busy".equals(state) || "idle".equals(state)) {
                    fallback.add(candidate);
                } else {
                    specific.add(candidate);
                }
            }
            if (working) {
                Optional<String> mapped = tags.stateForKind(FacilityMemoryKind.BUSY);
                if (mapped.isPresent() && FacilityActiveTag.valid(kind, mapped.get())) {
                    fallback.add(new TagCandidate(mapped.get(), null, now, busy.weight()));
                }
            }
        }
        TagCandidate best = bestCandidate(specific);
        if (best == null) {
            best = bestCandidate(fallback);
        }
        if (best == null) {
            return Optional.empty();
        }
        return Optional.of(new TagResolution(best.state(), best.event(), best.score()));
    }

    private static TagCandidate bestCandidate(List<TagCandidate> candidates) {
        TagCandidate best = null;
        for (TagCandidate candidate : candidates) {
            if (best == null || betterCandidate(candidate, best)) {
                best = candidate;
            }
        }
        return best;
    }

    private static boolean betterCandidate(TagCandidate candidate, TagCandidate current) {
        int byScore = Double.compare(candidate.score(), current.score());
        if (byScore != 0) {
            return byScore > 0;
        }
        int byAt = Long.compare(candidate.at(), current.at());
        if (byAt != 0) {
            return byAt > 0;
        }
        return candidate.state().compareTo(current.state()) < 0;
    }

    /**
     * The single W45 activeTag for one facility: a specific real event or real work activity tag beats the busy/idle
     * fallback, and no tag at all leaves the facility blank. Read-only, on demand; never writes and never invents a
     * status. Facilities outside the five production kinds have no active tag.
     */
    public static Optional<FacilityActiveTag> activeTag(Colony colony, UUID facility, ResourceLocation kind,
            long now, Collection<ResourceLocation> activities) {
        Objects.requireNonNull(colony, "colony");
        Objects.requireNonNull(facility, "facility");
        Objects.requireNonNull(kind, "kind");
        FacilityMemorySettings settings = FacilityMemorySettings.current();
        if (!settings.tracks(kind) || effectiveMode(settings) == FacilityMemoryMode.OFF) {
            return Optional.empty();
        }
        Stored stored = load(colony, facility);
        Collection<ResourceLocation> doings = activities == null ? List.of() : activities;
        return resolveActiveTag(kind, stored, now, doings, settings, colony.facilityWorking(facility))
            .flatMap(resolution -> FacilityActiveTag.of(kind, resolution.state()));
    }

    private static boolean betterEvent(FacilityMemoryEvent candidate, double score, FacilityMemoryEvent current,
            double currentScore) {
        int byScore = Double.compare(score, currentScore);
        if (byScore != 0) {
            return byScore > 0;
        }
        int byPriority = Integer.compare(priority(candidate.kind()), priority(current.kind()));
        if (byPriority != 0) {
            return byPriority < 0;
        }
        int byAt = Long.compare(candidate.at(), current.at());
        if (byAt != 0) {
            return byAt > 0;
        }
        return candidate.kind().ordinal() < current.kind().ordinal();
    }

    /** On-demand status for one facility; may infer one real IDLE event when work has been quiet long enough. */
    public static FacilityMemoryStatus status(Colony colony, UUID facility, ResourceLocation kind, long now) {
        Objects.requireNonNull(colony, "colony");
        Objects.requireNonNull(facility, "facility");
        FacilityMemorySettings settings = FacilityMemorySettings.current();
        FacilityMemoryMode configured = settings.mode();
        FacilityMemoryMode effective = effectiveMode(settings);
        boolean panelVisible = effective.showsPanel();
        boolean talkActive = effective.wantsTalk() && talkAvailable();
        boolean tracked = settings.tracks(kind);
        Stored stored = load(colony, facility);
        boolean working = colony.facilityWorking(facility);
        if (effective != FacilityMemoryMode.OFF) {
            if (tracked && settings.category(FacilityMemoryKind.IDLE).enabled()
                    && settings.idleAfterTicks() > 0L && !working
                    && stored.lastStatusChangedAt() > 0L
                    && now - stored.lastStatusChangedAt() >= settings.idleAfterTicks()) {
                FacilityMemoryEvent idle = new FacilityMemoryEvent(FacilityMemoryKind.IDLE,
                    FacilityMemoryTone.NEUTRAL, WORK_ACTIVITY_SOURCE, now, 0, 1, List.of(), Optional.empty());
                Stored withIdle = withEvent(new Stored(now, stored.events(), stored.unread()), idle, settings);
                if (!withIdle.equals(stored)) {
                    save(colony, facility, withIdle);
                }
                stored = withIdle;
            }
            Stored pruned = pruned(stored, settings, now, working);
            if (pruned == null) {
                if (hasEntry(colony, facility)) {
                    forgetEntry(colony, facility);
                }
                stored = Stored.EMPTY;
            } else if (!pruned.equals(stored)) {
                save(colony, facility, pruned);
                stored = pruned;
            }
        }
        List<FacilityMemoryEvent> fresh = new ArrayList<>(stored.events().size());
        EnumMap<FacilityMemoryKind, Integer> freshCounts = new EnumMap<>(FacilityMemoryKind.class);
        for (FacilityMemoryKind value : FacilityMemoryKind.values()) {
            freshCounts.put(value, 0);
        }
        for (FacilityMemoryEvent event : stored.events()) {
            if (now - event.at() <= settings.ttlTicks(event.kind())) {
                fresh.add(event);
            }
        }
        List<FacilityMemoryEvent> visible = new ArrayList<>();
        if (effective != FacilityMemoryMode.OFF) {
            for (FacilityMemoryEvent event : fresh) {
                freshCounts.merge(event.kind(), 1, Integer::sum);
                if (!settings.category(event.kind()).enabled()) {
                    continue;
                }
                if (FacilityMemorySources.find(event.source()).isEmpty()) {
                    continue;
                }
                visible.add(event);
            }
        }
        visible.sort(Comparator.comparingLong(FacilityMemoryEvent::at).reversed()
            .thenComparingInt(event -> event.kind().ordinal()));
        List<FacilityMemoryStatus.Summary> summaries = summarize(visible, settings, now);
        boolean gentleHint = effective == FacilityMemoryMode.GENTLE_LINK && settings.gentleLinkHints()
            && !summaries.isEmpty();
        return new FacilityMemoryStatus(facility, kind, configured, effective, panelVisible, talkActive,
            gentleHint, visible, summaries, categoryStatuses(settings, freshCounts), sourceStatuses());
    }

    /** Category settings with zero observed events, for diagnostics and debug output. */
    public static Map<FacilityMemoryKind, FacilityMemoryStatus.CategoryStatus> categoryStatuses(
            FacilityMemorySettings settings) {
        return categoryStatuses(settings, Map.of());
    }

    private static Map<FacilityMemoryKind, FacilityMemoryStatus.CategoryStatus> categoryStatuses(
            FacilityMemorySettings settings, Map<FacilityMemoryKind, Integer> fresh) {
        EnumMap<FacilityMemoryKind, FacilityMemoryStatus.CategoryStatus> map =
            new EnumMap<>(FacilityMemoryKind.class);
        for (FacilityMemoryKind kind : FacilityMemoryKind.values()) {
            FacilityMemorySettings.Category category = settings.category(kind);
            map.put(kind, new FacilityMemoryStatus.CategoryStatus(kind, category.enabled(), category.ttlDays(),
                category.ttlTicks(), category.weight(), category.mergeWindowTicks(),
                fresh.getOrDefault(kind, 0)));
        }
        return Collections.unmodifiableMap(map);
    }

    /** Source availability per kind, explaining why a kind has no generated events. */
    public static Map<FacilityMemoryKind, FacilityMemoryStatus.SourceStatus> sourceStatuses() {
        EnumMap<FacilityMemoryKind, FacilityMemoryStatus.SourceStatus> map =
            new EnumMap<>(FacilityMemoryKind.class);
        for (FacilityMemoryKind kind : FacilityMemoryKind.values()) {
            map.put(kind, sourceStatus(kind));
        }
        return Collections.unmodifiableMap(map);
    }

    private static FacilityMemoryStatus.SourceStatus sourceStatus(FacilityMemoryKind kind) {
        List<ResourceLocation> all = FacilityMemorySources.idsFor(kind);
        List<ResourceLocation> available = new ArrayList<>();
        String unavailableReason = "";
        for (ResourceLocation id : all) {
            Optional<FacilityMemorySource> source = FacilityMemorySources.find(id);
            if (source.isEmpty()) {
                continue;
            }
            if (source.get().available()) {
                available.add(id);
            } else if (unavailableReason.isEmpty() && !source.get().unavailableReason().isBlank()) {
                unavailableReason = source.get().unavailableReason();
            }
        }
        String reason;
        if (!available.isEmpty()) {
            reason = FacilityMemoryStatus.SOURCE_AVAILABLE;
        } else if (!all.isEmpty()) {
            reason = unavailableReason.isEmpty() ? FacilityMemoryStatus.SOURCE_UNAVAILABLE : unavailableReason;
        } else {
            reason = FacilityMemoryStatus.SOURCE_NO_SOURCE;
        }
        return new FacilityMemoryStatus.SourceStatus(kind, all, !available.isEmpty(), reason);
    }

    private static List<FacilityMemoryStatus.Summary> summarize(List<FacilityMemoryEvent> visible,
            FacilityMemorySettings settings, long now) {
        EnumMap<FacilityMemoryKind, FacilityMemoryEvent> newest = new EnumMap<>(FacilityMemoryKind.class);
        EnumMap<FacilityMemoryKind, Integer> maxSeverity = new EnumMap<>(FacilityMemoryKind.class);
        EnumMap<FacilityMemoryKind, Integer> maxCount = new EnumMap<>(FacilityMemoryKind.class);
        for (FacilityMemoryEvent event : visible) {
            FacilityMemoryEvent current = newest.get(event.kind());
            if (current == null || event.newerThan(current)) {
                newest.put(event.kind(), event);
            }
            maxSeverity.merge(event.kind(), event.severity(), Math::max);
            maxCount.merge(event.kind(), event.count(), Math::max);
        }
        List<FacilityMemoryStatus.Summary> all = new ArrayList<>();
        for (FacilityMemoryEvent latest : newest.values()) {
            FacilityMemorySettings.Category category = settings.category(latest.kind());
            if (!category.enabled() || category.weight() <= 0.0D) {
                continue;
            }
            long ttl = Math.max(1L, category.ttlTicks());
            long age = Math.max(0L, now - latest.at());
            if (age > ttl) {
                continue;
            }
            double decay = Math.max(0.0D, 1.0D - (double) age / (double) ttl);
            double score = category.weight() * decay;
            if (score <= 0.0D) {
                continue;
            }
            all.add(new FacilityMemoryStatus.Summary(latest.kind(), category.weight(), latest.at(),
                maxCount.getOrDefault(latest.kind(), latest.count()),
                maxSeverity.getOrDefault(latest.kind(), latest.severity()), score));
        }
        all.sort((first, second) -> {
            int byScore = Double.compare(second.score(), first.score());
            if (byScore != 0) {
                return byScore;
            }
            int byPriority = Integer.compare(priority(first.kind()), priority(second.kind()));
            if (byPriority != 0) {
                return byPriority;
            }
            int byAt = Long.compare(second.latestAt(), first.latestAt());
            if (byAt != 0) {
                return byAt;
            }
            return Integer.compare(first.kind().ordinal(), second.kind().ordinal());
        });
        List<FacilityMemoryStatus.Summary> chosen = new ArrayList<>(2);
        for (FacilityMemoryStatus.Summary summary : all) {
            if (chosen.size() >= 2) {
                break;
            }
            if ((summary.kind() == FacilityMemoryKind.BUSY || summary.kind() == FacilityMemoryKind.IDLE)
                    && chosen.stream().anyMatch(existing -> existing.kind() == FacilityMemoryKind.BUSY
                        || existing.kind() == FacilityMemoryKind.IDLE)) {
                continue;
            }
            chosen.add(summary);
        }
        return List.copyOf(chosen);
    }

    private static int priority(FacilityMemoryKind kind) {
        return switch (kind) {
            case INCIDENT -> 0;
            case OUTPUT -> 1;
            case STAFF -> 2;
            case BUSY -> 3;
            case IDLE -> 4;
            case CUSTOM -> 5;
        };
    }

    private static Stored load(Colony colony, UUID facility) {
        CompoundTag bag = colony.kept(OWNER);
        String key = facility.toString();
        if (!bag.contains(key, Tag.TAG_COMPOUND)) {
            return Stored.EMPTY;
        }
        CompoundTag entry = bag.getCompound(key);
        if (!entry.contains(KEY_VERSION, Tag.TAG_INT) || entry.getInt(KEY_VERSION) != FORMAT_VERSION) {
            return Stored.EMPTY;
        }
        long last = entry.contains(KEY_LAST_STATUS, Tag.TAG_LONG) ? entry.getLong(KEY_LAST_STATUS) : 0L;
        List<FacilityMemoryEvent> events = new ArrayList<>();
        List<CompoundTag> unread = new ArrayList<>();
        ListTag rawEvents = entry.getList(KEY_EVENTS, Tag.TAG_COMPOUND);
        for (int index = 0; index < rawEvents.size(); index++) {
            CompoundTag raw = rawEvents.getCompound(index);
            Optional<FacilityMemoryEvent> parsed = FacilityMemoryEvent.load(raw);
            if (parsed.isPresent()) {
                events.add(parsed.get());
            } else if (unread.size() < FacilityMemorySettings.MAX_EVENTS) {
                unread.add(raw.copy());
            }
        }
        events.sort(Comparator.comparingLong(FacilityMemoryEvent::at));
        return new Stored(last, List.copyOf(events), List.copyOf(unread));
    }

    private static void save(Colony colony, UUID facility, Stored stored) {
        if (stored == null || stored.empty()) {
            forgetEntry(colony, facility);
            return;
        }
        CompoundTag tag = new CompoundTag();
        tag.putInt(KEY_VERSION, FORMAT_VERSION);
        tag.putLong(KEY_LAST_STATUS, stored.lastStatusChangedAt());
        ListTag events = new ListTag();
        for (FacilityMemoryEvent event : stored.events()) {
            events.add(event.save());
        }
        for (CompoundTag raw : stored.unread()) {
            events.add(raw.copy());
        }
        tag.put(KEY_EVENTS, events);
        colony.keepEntry(OWNER, facility.toString(), Optional.of(tag));
    }

    private static boolean hasEntry(Colony colony, UUID facility) {
        return Reader.of(colony.kept(OWNER)).child(facility.toString()).isPresent();
    }

    private static void forgetEntry(Colony colony, UUID facility) {
        String key = facility.toString();
        if (hasEntry(colony, facility)) {
            colony.keepEntry(OWNER, key, Optional.empty());
        }
    }

    private static Stored withEvent(Stored stored, FacilityMemoryEvent event, FacilityMemorySettings settings) {
        Stored base = pruned(stored, settings, event.at(), false);
        if (base == null) {
            base = Stored.EMPTY;
        }
        List<FacilityMemoryEvent> events = new ArrayList<>(base.events());
        long window = settings.category(event.kind()).mergeWindowTicks();
        int found = -1;
        for (int index = events.size() - 1; index >= 0; index--) {
            FacilityMemoryEvent existing = events.get(index);
            if (existing.kind() == event.kind() && existing.source().equals(event.source())
                    && Math.abs(existing.at() - event.at()) <= window) {
                found = index;
                break;
            }
        }
        if (found >= 0) {
            FacilityMemoryEvent old = events.get(found);
            int count = (int) Math.min(Integer.MAX_VALUE, (long) old.count() + (long) event.count());
            int severity = Math.max(old.severity(), event.severity());
            LinkedHashSet<UUID> participants = new LinkedHashSet<>(old.participants());
            participants.addAll(event.participants());
            Optional<ResourceLocation> detail = event.detail().isPresent() ? event.detail() : old.detail();
            events.set(found, new FacilityMemoryEvent(event.kind(), event.tone(), event.source(),
                Math.max(old.at(), event.at()), severity, count, List.copyOf(participants), detail));
        } else {
            events.add(event);
        }
        events.sort(Comparator.comparingLong(FacilityMemoryEvent::at));
        int max = settings.maxEvents();
        if (events.size() > max) {
            events = new ArrayList<>(events.subList(events.size() - max, events.size()));
        }
        return new Stored(stored.lastStatusChangedAt(), List.copyOf(events), base.unread());
    }

    private static Stored pruned(Stored stored, FacilityMemorySettings settings, long now, boolean working) {
        List<FacilityMemoryEvent> kept = new ArrayList<>(stored.events().size());
        for (FacilityMemoryEvent event : stored.events()) {
            if (now - event.at() > settings.ttlTicks(event.kind())) {
                continue;
            }
            kept.add(event);
        }
        long last = stored.lastStatusChangedAt();
        long retention = settings.idleAfterTicks() + maxTtlTicks(settings);
        boolean drop = kept.isEmpty() && stored.unread().isEmpty() && !working
            && (last <= 0L || now - last > retention);
        if (drop) {
            return null;
        }
        return new Stored(last, List.copyOf(kept), stored.unread());
    }

    private static long maxTtlTicks(FacilityMemorySettings settings) {
        long max = 0L;
        for (FacilityMemoryKind kind : FacilityMemoryKind.values()) {
            max = Math.max(max, settings.ttlTicks(kind));
        }
        return max;
    }
}
