package io.github.izakyl.folkways.core.facility.api;

import io.github.izakyl.folkways.core.colony.api.Visibility;
import io.github.izakyl.folkways.core.colony.api.Colony;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiFunction;

/** Finds a colony's facility by id, whichever source holds it, for its card. */
public final class Operations {
    private static final List<BiFunction<Colony, UUID, Optional<? extends Operating>>> SOURCES =
        new CopyOnWriteArrayList<>(List.of(DefinedOperating::find));

    private Operations() {
    }

    /** Adds a source of facilities; sources are asked in registration order and the first answer wins. */
    public static void register(BiFunction<Colony, UUID, Optional<? extends Operating>> source) {
        SOURCES.add(source);
    }

    private static final List<java.util.function.Function<Colony, List<? extends Operating>>> LISTS =
        new CopyOnWriteArrayList<>(List.of(DefinedOperating::all));

    /** Adds a source of a colony's facilities to list, such as the book's facility page. */
    public static void listing(java.util.function.Function<Colony, List<? extends Operating>> source) {
        LISTS.add(source);
    }

    /**
     * Every facility the colony has that a player can open, source by source. When more than one source lists the
     * same facility id the first source wins, the same order {@link #find} asks sources in.
     */
    public static List<Operating> all(Colony colony) {
        java.util.Map<UUID, Operating> all = new java.util.LinkedHashMap<>();
        Colony real = Trial.real(colony);
        LISTS.forEach(source -> source.apply(real).forEach(operating -> all.putIfAbsent(operating.id(), operating)));
        return List.copyOf(all.values());
    }

    public static List<Operating> shown(Colony colony) {
        return all(colony).stream().filter(operating -> operating.effectiveVisibility() == Visibility.SHOWN)
            .toList();
    }

    public static List<Operating> hiddenChildren(Colony colony, UUID parent) {
        return all(colony).stream().filter(operating -> operating.effectiveVisibility() == Visibility.HIDDEN
            && operating.facility().parent().filter(parent::equals).isPresent()).toList();
    }

    public static Optional<Operating> find(Colony colony, UUID facility) {
        for (var source : SOURCES) {
            Optional<? extends Operating> found = source.apply(Trial.real(colony), facility);
            if (found.isPresent()) {
                return Optional.of(found.get());
            }
        }
        return Optional.empty();
    }
}
