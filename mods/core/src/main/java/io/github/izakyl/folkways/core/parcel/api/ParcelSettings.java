package io.github.izakyl.folkways.core.parcel.api;

import io.github.izakyl.folkways.core.facility.api.control.Value;
import io.github.izakyl.folkways.core.front.api.Schema;
import io.github.izakyl.folkways.core.front.api.Settings;
import io.github.izakyl.folkways.core.item.api.ItemFilter;
import io.github.izakyl.folkways.core.item.api.ItemQuery;
import io.github.izakyl.folkways.core.item.api.ItemSpec;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;

/** The settings of one parcel, kept as facility values and read with the book's setting interface. */
public final class ParcelSettings implements Settings {

    private final Map<String, Value> byKey;
    private final Settings fallback;

    private ParcelSettings(Map<String, Value> byKey, Settings fallback) {
        this.byKey = Collections.unmodifiableMap(new LinkedHashMap<>(byKey));
        this.fallback = fallback;
    }

    public static ParcelSettings empty() {
        return new ParcelSettings(Map.of(), null);
    }

    public static ParcelSettings ofParameters(Map<String, Value> parameters) {
        Objects.requireNonNull(parameters, "parameters");
        Map<String, Value> copied = new LinkedHashMap<>();
        parameters.forEach((key, value) -> {
            if (key != null && value != null) {
                copied.put(key, value);
            }
        });
        return new ParcelSettings(copied, null);
    }

    /** Reads an un-migrated zone's own settings as the settings of its implicit default parcel. */
    public static ParcelSettings wrapping(Settings delegate) {
        Objects.requireNonNull(delegate, "delegate");
        return new ParcelSettings(Map.of(), delegate);
    }

    public static ParcelSettings byDefault(Schema schema) {
        Map<String, Value> values = new LinkedHashMap<>();
        for (Schema.Setting declared : schema.settings()) {
            values.put(declared.key(), defaultOf(declared));
        }
        return new ParcelSettings(values, null);
    }

    public boolean isPresent(String key) {
        return byKey.containsKey(key);
    }

    public Set<String> keys() {
        return byKey.keySet();
    }

    public Optional<Value> valueOf(String key) {
        return Optional.ofNullable(byKey.get(key));
    }

    public Map<String, Value> parameters() {
        return byKey;
    }

    public ParcelSettings with(String key, Value value) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        Map<String, Value> next = new LinkedHashMap<>(byKey);
        next.put(key, value);
        return new ParcelSettings(next, fallback);
    }

    public ParcelSettings without(String key) {
        Map<String, Value> next = new LinkedHashMap<>(byKey);
        next.remove(key);
        return new ParcelSettings(next, fallback);
    }

    public ParcelSettings withFlag(String key, boolean value) {
        return with(key, Value.of(value));
    }

    public ParcelSettings withCount(String key, int value) {
        return with(key, Value.of(value));
    }

    public ParcelSettings withChoice(String key, ResourceLocation value) {
        return with(key, new Value.Text(value.toString()));
    }

    public ParcelSettings withItems(String key, List<ItemFilter> filters) {
        return with(key, new Value.Items(filters));
    }

    public ParcelSettings conformedTo(Schema schema) {
        Objects.requireNonNull(schema, "schema");
        Map<String, Value> next = new LinkedHashMap<>(byKey);
        for (Schema.Setting declared : schema.settings()) {
            Value held = next.get(declared.key());
            if (!fits(declared, held)) {
                next.put(declared.key(), defaultOf(declared));
            }
        }
        return new ParcelSettings(next, fallback);
    }

    @Override
    public boolean flag(String key) {
        if (byKey.containsKey(key)) {
            return byKey.get(key) instanceof Value.Bool set && set.on();
        }
        return fallback != null && fallback.flag(key);
    }

    @Override
    public int count(String key) {
        if (byKey.containsKey(key)) {
            return byKey.get(key) instanceof Value.Real set ? (int) Math.round(set.value()) : 0;
        }
        return fallback != null ? fallback.count(key) : 0;
    }

    @Override
    public ResourceLocation choice(String key) {
        if (byKey.containsKey(key)) {
            if (byKey.get(key) instanceof Value.Text text) {
                ResourceLocation parsed = ResourceLocation.tryParse(text.value());
                if (parsed != null) {
                    return parsed;
                }
            }
            throw new IllegalStateException("no choice set for '" + key + "'");
        }
        if (fallback != null) {
            return fallback.choice(key);
        }
        throw new IllegalStateException("no choice set for '" + key + "'");
    }

    @Override
    public Optional<ItemSpec> items(String key) {
        if (byKey.containsKey(key)) {
            return itemsOf(entries(key));
        }
        if (fallback != null) {
            return fallback.items(key);
        }
        return Optional.empty();
    }

    private List<ItemFilter> entries(String key) {
        return byKey.get(key) instanceof Value.Items items ? items.filters() : List.of();
    }

    private static Optional<ItemSpec> itemsOf(List<ItemFilter> entries) {
        if (entries.isEmpty()) {
            return Optional.empty();
        }
        List<ItemSpec> allowed = new ArrayList<>(entries.size());
        for (ItemFilter entry : entries) {
            switch (entry.kind()) {
                case ITEM -> allowed.add(ItemSpec.of(entry.id()));
                case TAG -> allowed.add(ItemSpec.of(TagKey.create(Registries.ITEM, entry.id())));
                // A query stands for what it finds now: tags reloaded, it is asked again.
                case QUERY -> ItemQuery.parse(entry.text()).ifPresent(query -> query.items()
                    .forEach(item -> allowed.add(ItemSpec.of(BuiltInRegistries.ITEM.getKey(item)))));
            }
        }
        return allowed.isEmpty() ? Optional.empty() : Optional.of(ItemSpec.anyOf(allowed));
    }

    public CompoundTag save() {
        return Value.saveAll(byKey);
    }

    public static ParcelSettings load(CompoundTag tag) {
        return ofParameters(Value.loadAll(tag));
    }

    private static Value defaultOf(Schema.Setting declared) {
        return switch (declared) {
            case Schema.Setting.Flag flag -> Value.of(flag.byDefault());
            case Schema.Setting.Count count -> Value.of(count.byDefault());
            // Working hours live on the colony scope alone, as upstream's own inspectors declare.
            case Schema.Setting.Hours ignored -> throw new IllegalArgumentException("Colony-only setting");
            case Schema.Setting.Choice choice -> new Value.Text(choice.byDefault().toString());
            case Schema.Setting.Items items -> new Value.Items(items.byDefault());
        };
    }

    private static boolean fits(Schema.Setting declared, Value held) {
        if (held == null) {
            return false;
        }
        return switch (declared) {
            case Schema.Setting.Flag ignored -> held instanceof Value.Bool;
            case Schema.Setting.Count count -> held instanceof Value.Real set
                && set.value() >= count.min() && set.value() <= count.max();
            case Schema.Setting.Hours ignored -> throw new IllegalArgumentException("Colony-only setting");
            case Schema.Setting.Choice choice -> {
                if (!(held instanceof Value.Text text)) {
                    yield false;
                }
                ResourceLocation id = ResourceLocation.tryParse(text.value());
                yield id != null && choice.options().contains(id);
            }
            case Schema.Setting.Items ignored -> held instanceof Value.Items;
        };
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof ParcelSettings settings && byKey.equals(settings.byKey);
    }

    @Override
    public int hashCode() {
        return byKey.hashCode();
    }
}
