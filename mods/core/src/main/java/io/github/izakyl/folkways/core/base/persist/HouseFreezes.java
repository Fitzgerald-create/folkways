package io.github.izakyl.folkways.core.base.persist;

import io.github.izakyl.folkways.core.build.draft.Pattern;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.front.api.Settings;
import io.github.izakyl.folkways.core.house.api.HouseGenerator;
import io.github.izakyl.folkways.core.house.api.HouseGeneratorSettings;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;

/**
 * Persists the frozen records of houses the residential house generator drew, and carries the generator's
 * settings adapters across the build and house domains. A frozen record keeps the seed, the pattern's module
 * version, the settings fingerprint, the slot selection and the player's slot overrides so a later reload of the
 * config or pattern cannot alter the house; the blueprint already confirmed for the order stands as built.
 * This lives with persistence infrastructure so build and house stay free of domain cycles.
 */
public final class HouseFreezes {

    public static final ResourceLocation OWNER =
        ResourceLocation.fromNamespaceAndPath("folkways_core", "houses");
    public static final int FORMAT = 1;
    public static final String TAG_VERSION = "version";
    public static final String TAG_HOUSES = "houses";

    public static final String KEY_SEED = "house:seed";
    public static final String KEY_MODULE = "house:module";
    public static final String KEY_SETTINGS = "house:settings";
    public static final String KEY_STYLE = "house:style";
    public static final String KEY_PATTERN = "house:pattern";
    public static final String KEY_SELECTION = "house:selection";
    public static final String KEY_OVERRIDES = "house:overrides";

    private static final Map<Colony, Cached> CACHE = new WeakHashMap<>();

    private record Cached(long revision, List<Freeze> freezes) {
    }

    private HouseFreezes() {
    }

    /** One frozen house, filed under the order or building that owns it. */
    public record Freeze(UUID order, ResourceLocation pattern, String style, long seed, String moduleVersion,
            String settings, Map<String, String> selection, Map<String, String> overrides) {

        public Freeze {
            Objects.requireNonNull(order, "order");
            Objects.requireNonNull(pattern, "pattern");
            Objects.requireNonNull(style, "style");
            Objects.requireNonNull(moduleVersion, "moduleVersion");
            Objects.requireNonNull(settings, "settings");
            selection = Map.copyOf(Objects.requireNonNull(selection, "selection"));
            overrides = Map.copyOf(Objects.requireNonNull(overrides, "overrides"));
        }
    }

    /** A house request read from a settings tag, holding the seed and the effective generator weights. */
    public static final class Request {

        private final long seed;
        private final Map<String, String> overrides;
        private final HouseGeneratorSettings effective;
        private final String style;

        private Request(long seed, Map<String, String> overrides, HouseGeneratorSettings effective, String style) {
            this.seed = seed;
            this.overrides = Map.copyOf(overrides);
            this.effective = effective;
            this.style = style;
        }

        public long seed() {
            return seed;
        }

        public Map<String, String> overrides() {
            return overrides;
        }

        public String style() {
            return style;
        }

        public Settings weights() {
            return HouseGenerator.weights(effective);
        }
    }

    /** The settings a frozen house is redrawn with, independent of any config loaded afterwards. */
    public record Frozen(Settings weights, long seed) {

        public Frozen {
            Objects.requireNonNull(weights, "weights");
        }
    }

    public static boolean isHouse(Pattern pattern) {
        return pattern != null && isHouse(pattern.id());
    }

    public static boolean isHouse(ResourceLocation id) {
        return HouseGenerator.PATTERN.equals(id);
    }

    public static boolean supportsStyle(String style) {
        return HouseGeneratorSettings.supportsStyle(style);
    }

    /** The styles the generator pattern can draw; the preview offers one picker entry for each. */
    public static List<String> styles() {
        return HouseGeneratorSettings.styles();
    }

    /** The style a fresh request starts with, as configured by data. */
    public static String defaultStyle() {
        return HouseGeneratorSettings.current().style();
    }

    /** The generator's structural slots, in the order its config lists them. */
    public static List<String> slots() {
        return HouseGeneratorSettings.SLOTS;
    }

    /** The units a slot supports; an unknown slot offers none. */
    public static List<String> units(String slot) {
        return HouseGeneratorSettings.SUPPORTED_UNITS.getOrDefault(slot, List.of());
    }

    /** Weights for the current default style with the given slot overrides pressed on top. */
    public static Settings weights(Map<String, String> overrides) {
        return request(0L, overrides).weights();
    }

    /** Weights for the named style with the given slot overrides pressed on top. */
    public static Settings weights(String style, Map<String, String> overrides) {
        return request(0L, overrides, style).weights();
    }

    public static Request request(long seed, Map<String, String> overrides) {
        return request(seed, overrides, HouseGeneratorSettings.current().style());
    }

    /**
     * A request for the named style; an unsupported style falls back to the configured default so a stale preview
     * or hand-written tag never draws outside the whitelist.
     */
    public static Request request(long seed, Map<String, String> overrides, String style) {
        String resolved = HouseGeneratorSettings.supportsStyle(style) ? style
            : HouseGeneratorSettings.current().style();
        Map<String, String> valid = validOverrides(overrides);
        HouseGeneratorSettings base = HouseGeneratorSettings.currentFor(resolved);
        return new Request(seed, valid, base.overridden(valid), resolved);
    }

    /** Reads the style, seed and slot overrides out of a settings tag, falling back to the given default seed. */
    public static Request readRequest(CompoundTag tag, long defaultSeed) {
        CompoundTag source = tag == null ? new CompoundTag() : tag;
        long seed = source.contains(KEY_SEED, Tag.TAG_LONG) ? source.getLong(KEY_SEED) : defaultSeed;
        String style = source.contains(KEY_STYLE, Tag.TAG_STRING) ? source.getString(KEY_STYLE)
            : HouseGeneratorSettings.current().style();
        Map<String, String> overrides = source.contains(KEY_OVERRIDES, Tag.TAG_COMPOUND)
            ? slotsOf(Reader.of(source.getCompound(KEY_OVERRIDES))) : Map.of();
        return request(seed, overrides, style);
    }

    /** The request keys a preview or commission carries to the server. */
    public static CompoundTag requestTag(long seed, Map<String, String> overrides) {
        return requestTag(seed, overrides, HouseGeneratorSettings.current().style());
    }

    /** The request keys for a named style; unsupported styles fall back to the default. */
    public static CompoundTag requestTag(long seed, Map<String, String> overrides, String style) {
        CompoundTag tag = new CompoundTag();
        tag.putLong(KEY_SEED, seed);
        String resolved = HouseGeneratorSettings.supportsStyle(style) ? style
            : HouseGeneratorSettings.current().style();
        tag.putString(KEY_STYLE, resolved);
        tag.put(KEY_OVERRIDES, mapTag(validOverrides(overrides)));
        return tag;
    }

    /** Writes the frozen metadata into a settings tag after a drawing has reported its selection. */
    public static CompoundTag stamp(CompoundTag target, Pattern pattern, Request request,
            Map<String, Double> reports) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(pattern, "pattern");
        Objects.requireNonNull(request, "request");
        Map<String, String> selection = HouseGenerator.selection(reports).asMap();
        target.putLong(KEY_SEED, request.seed);
        target.putString(KEY_MODULE, HouseGenerator.moduleVersion(pattern));
        target.putString(KEY_SETTINGS, request.effective.fingerprint());
        target.putString(KEY_STYLE, request.effective.style());
        target.putString(KEY_PATTERN, pattern.id().toString());
        target.put(KEY_SELECTION, mapTag(selection));
        target.put(KEY_OVERRIDES, mapTag(request.overrides));
        return target;
    }

    /** The settings that redraw a frozen house, when the tag holds a complete frozen selection. */
    public static Optional<Frozen> frozen(CompoundTag saved) {
        Reader reader = Reader.of(saved);
        Optional<String> style = reader.string(KEY_STYLE);
        Optional<Long> seed = reader.longValue(KEY_SEED);
        Optional<Reader> selected = reader.child(KEY_SELECTION);
        if (style.isEmpty() || seed.isEmpty() || selected.isEmpty()) {
            return Optional.empty();
        }
        Map<String, String> selection = validSelection(slotsOf(selected.get()));
        if (selection == null) {
            return Optional.empty();
        }
        return HouseGeneratorSettings.forced(style.get(), selection)
            .map(settings -> new Frozen(HouseGenerator.weights(settings), seed.get()));
    }

    /** Records a house's freeze once its order or building is filed; settings without house metadata are ignored. */
    public static void remember(Colony colony, UUID order, CompoundTag settings) {
        Objects.requireNonNull(colony, "colony");
        Objects.requireNonNull(order, "order");
        Reader reader = Reader.of(settings);
        Optional<Long> seed = reader.longValue(KEY_SEED);
        Optional<ResourceLocation> pattern = reader.id(KEY_PATTERN);
        Optional<String> module = reader.string(KEY_MODULE);
        Optional<String> fingerprint = reader.string(KEY_SETTINGS);
        Optional<String> style = reader.string(KEY_STYLE);
        Optional<Reader> selectionReader = reader.child(KEY_SELECTION);
        if (seed.isEmpty() || pattern.isEmpty() || module.isEmpty() || fingerprint.isEmpty() || style.isEmpty()
                || selectionReader.isEmpty()) {
            return;
        }
        Map<String, String> selection = validSelection(slotsOf(selectionReader.get()));
        if (selection == null) {
            return;
        }
        Map<String, String> overrides = reader.child(KEY_OVERRIDES)
            .map(entry -> validOverrides(slotsOf(entry))).orElse(Map.of());
        Freeze freeze = new Freeze(order, pattern.get(), style.get(), seed.get(), module.get(), fingerprint.get(),
            selection, overrides);
        List<Freeze> existing = all(colony);
        Freeze prior = null;
        for (Freeze each : existing) {
            if (each.order().equals(order)) {
                prior = each;
            }
        }
        if (freeze.equals(prior)) {
            return;
        }
        List<Freeze> next = new ArrayList<>(existing.size() + 1);
        for (Freeze each : existing) {
            if (!each.order().equals(order)) {
                next.add(each);
            }
        }
        next.add(freeze);
        colony.keep(OWNER, encode(next));
        synchronized (CACHE) {
            CACHE.put(colony, new Cached(colony.keptRevision(OWNER), List.copyOf(next)));
        }
    }

    public static List<Freeze> all(Colony colony) {
        Objects.requireNonNull(colony, "colony");
        synchronized (CACHE) {
            long revision = colony.keptRevision(OWNER);
            Cached cached = CACHE.get(colony);
            if (cached != null && cached.revision() == revision) {
                return cached.freezes();
            }
            List<Freeze> loaded = decode(colony.kept(OWNER));
            CACHE.put(colony, new Cached(revision, loaded));
            return loaded;
        }
    }

    public static Optional<Freeze> find(Colony colony, UUID order) {
        Objects.requireNonNull(order, "order");
        return all(colony).stream().filter(freeze -> freeze.order().equals(order)).findFirst();
    }

    public static CompoundTag encode(List<Freeze> freezes) {
        return Writer.of().integer(TAG_VERSION, FORMAT)
            .children(TAG_HOUSES, freezes, freeze -> Writer.of()
                .uuid("order", freeze.order())
                .id("pattern", freeze.pattern())
                .string("style", freeze.style())
                .longValue("seed", freeze.seed())
                .string("moduleVersion", freeze.moduleVersion())
                .string("settings", freeze.settings())
                .blob("selection", mapTag(freeze.selection()))
                .blob("overrides", mapTag(freeze.overrides()))
                .tag())
            .tag();
    }

    public static List<Freeze> decode(CompoundTag tag) {
        if (tag == null || tag.isEmpty()) {
            return List.of();
        }
        Reader reader = Reader.of(tag);
        if (reader.integer(TAG_VERSION).orElse(0) < FORMAT) {
            return List.of();
        }
        List<Freeze> freezes = new ArrayList<>();
        for (Reader entry : reader.children(TAG_HOUSES)) {
            try {
                UUID order = entry.uuid("order").orElse(null);
                ResourceLocation pattern = entry.id("pattern").orElse(null);
                String style = entry.string("style").orElse(null);
                Long seed = entry.longValue("seed").orElse(null);
                String module = entry.string("moduleVersion").orElse(null);
                String settings = entry.string("settings").orElse(null);
                Optional<Reader> selectionReader = entry.child("selection");
                if (order == null || pattern == null || style == null || seed == null || module == null
                        || settings == null || selectionReader.isEmpty()) {
                    continue;
                }
                Map<String, String> selection = validSelection(slotsOf(selectionReader.get()));
                if (selection == null) {
                    continue;
                }
                Map<String, String> overrides = entry.child("overrides")
                    .map(read -> validOverrides(slotsOf(read))).orElse(Map.of());
                freezes.add(new Freeze(order, pattern, style, seed, module, settings, selection, overrides));
            } catch (RuntimeException invalid) {
                // Skip one malformed record instead of discarding every frozen house.
            }
        }
        return List.copyOf(freezes);
    }

    private static Map<String, String> validSelection(Map<String, String> values) {
        Map<String, String> valid = new LinkedHashMap<>();
        for (String slot : HouseGeneratorSettings.SLOTS) {
            String unit = values.get(slot);
            if (unit == null || !HouseGeneratorSettings.SUPPORTED_UNITS.get(slot).contains(unit)) {
                return null;
            }
            valid.put(slot, unit);
        }
        return Map.copyOf(valid);
    }

    private static Map<String, String> validOverrides(Map<String, String> overrides) {
        Map<String, String> valid = new LinkedHashMap<>();
        if (overrides != null) {
            for (String slot : HouseGeneratorSettings.SLOTS) {
                String unit = overrides.get(slot);
                if (unit != null && HouseGeneratorSettings.SUPPORTED_UNITS.get(slot).contains(unit)) {
                    valid.put(slot, unit);
                }
            }
        }
        return Map.copyOf(valid);
    }

    private static Map<String, String> slotsOf(Reader reader) {
        Map<String, String> values = new LinkedHashMap<>();
        for (String slot : HouseGeneratorSettings.SLOTS) {
            reader.string(slot).ifPresent(unit -> values.put(slot, unit));
        }
        return values;
    }

    private static CompoundTag mapTag(Map<String, String> values) {
        CompoundTag tag = new CompoundTag();
        for (String slot : HouseGeneratorSettings.SLOTS) {
            String unit = values.get(slot);
            if (unit != null) {
                tag.putString(slot, unit);
            }
        }
        return tag;
    }
}
