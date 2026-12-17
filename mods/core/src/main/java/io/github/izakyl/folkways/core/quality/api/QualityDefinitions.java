package io.github.izakyl.folkways.core.quality.api;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.network.chat.Component;

/** Registry of quality definitions. Absence of the component on a stack always means ordinary. */
public final class QualityDefinitions {

    private static final Map<QualityId, QualityDefinition> REGISTERED = new ConcurrentHashMap<>();

    public static final QualityId PREMIUM_ID = QualityId.of("folkways_core", "premium");

    public static final QualityDefinition PREMIUM = register(new QualityDefinition(
        PREMIUM_ID,
        Component.translatable("folkways.quality.premium.name"),
        new QualityDefinition.Food(1.25, 1.25, QualityDefinition.Rounding.CEIL),
        new QualityDefinition.Feed(true),
        Component.translatable("folkways.quality.premium.tooltip")));

    private QualityDefinitions() {
    }

    /** Forces the built-in definitions to register. Called while the mod is being constructed. */
    public static void install() {
    }

    public static QualityDefinition register(QualityDefinition definition) {
        Objects.requireNonNull(definition, "definition");
        QualityDefinition existing = REGISTERED.putIfAbsent(definition.id(), definition);
        if (existing != null) {
            throw new IllegalStateException("quality " + definition.id() + " is already defined");
        }
        return definition;
    }

    public static Optional<QualityDefinition> of(QualityId id) {
        return id == null ? Optional.empty() : Optional.ofNullable(REGISTERED.get(id));
    }

    public static QualityDefinition required(QualityId id) {
        Objects.requireNonNull(id, "id");
        QualityDefinition definition = REGISTERED.get(id);
        if (definition == null) {
            throw new IllegalArgumentException("unknown quality " + id);
        }
        return definition;
    }

    public static List<QualityDefinition> all() {
        return REGISTERED.values().stream().sorted(Comparator.comparing(QualityDefinition::id)).toList();
    }
}
