package io.github.izakyl.folkways.core.build.district;

import io.github.izakyl.folkways.core.building.api.BuildingProfile;
import io.github.izakyl.folkways.core.building.api.BuildingProfiles;
import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.SubareaKindConfig;
import io.github.izakyl.folkways.core.parcel.api.SubareaKindConfigs;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

/**
 * The one read-only way a subarea's current form is told. The profile comes from the target state's
 * {@code current_style} when it names one, or from the first state the parent offers that does (so an unset or storage
 * subarea is still judged by its content); the reading itself comes from the reader registered for that profile,
 * computed from the subarea's own cells and judged by the profile's own conditions. Nothing is stored in a save,
 * nothing is published as a per-subarea facility effect, and the whole district's own evaluation is untouched. The
 * subarea listing cache is invalidated by every subarea change; current forms are read live and never cached.
 */
public final class SubareaStyles {

    /** One reading of a subarea's current form: profile, matched style id, its name key and any structure gap. */
    public record Reading(Optional<ResourceLocation> profile, Optional<String> style, Optional<String> label,
            boolean missingStructure) {

        public static final Reading NONE =
            new Reading(Optional.empty(), Optional.empty(), Optional.empty(), false);

        public Reading {
            profile = profile == null ? Optional.empty() : profile;
            style = style == null ? Optional.empty() : style;
            label = label == null ? Optional.empty() : label;
        }
    }

    /** Reads the current style id of one subarea from the world, or empty when no style is determined. */
    @FunctionalInterface
    public interface Reader {
        Optional<String> style(ServerLevel level, Parcel subarea, SubareaKindConfig.CurrentStyle asked);
    }

    private static final Map<ResourceLocation, Reader> READERS = new ConcurrentHashMap<>();

    private SubareaStyles() {
    }

    /** Registers (or replaces) the reader of one building profile; registering the same profile again is harmless. */
    public static void register(ResourceLocation profile, Reader reader) {
        Objects.requireNonNull(profile, "profile");
        Objects.requireNonNull(reader, "reader");
        READERS.put(profile, reader);
    }

    public static void unregister(ResourceLocation profile) {
        if (profile != null) {
            READERS.remove(profile);
        }
    }

    public static Optional<Reader> reader(ResourceLocation profile) {
        return profile == null ? Optional.empty() : Optional.ofNullable(READERS.get(profile));
    }

    /**
     * Drops the cached subarea geometry of one district (or of every district when the id is null), as every subarea
     * change already does; a later reading uses the subareas as they now stand.
     */
    public static void forget(Colony colony, UUID districtId) {
        Subareas.forget(colony, districtId);
    }

    /** Forgets every colony's cached subarea geometry. */
    public static void forgetAll() {
        Subareas.forgetAll();
    }

    /** Reads the current form of one subarea as it stands in the world; never writes or publishes anything. */
    public static Reading read(ServerLevel level, District district, Parcel subarea) {
        if (level == null || district == null || subarea == null) {
            return Reading.NONE;
        }
        Optional<SubareaKindConfig> target = subarea.kind().flatMap(SubareaKindConfigs::of);
        Optional<SubareaKindConfig.CurrentStyle> asked = target
            .map(SubareaKindConfig::currentStyle)
            .filter(style -> style.profile().isPresent());
        if (asked.isEmpty()) {
            asked = SubareaStates.candidates(district).stream()
                .map(SubareaKindConfig::currentStyle)
                .filter(style -> style.profile().isPresent())
                .findFirst();
        }
        Optional<ResourceLocation> profile = asked.flatMap(SubareaKindConfig.CurrentStyle::profile);
        Optional<String> style = Optional.empty();
        if (profile.isPresent()) {
            Reader reader = READERS.get(profile.get());
            if (reader != null && asked.isPresent()) {
                try {
                    Optional<String> found = reader.style(level, subarea, asked.get());
                    style = found == null ? Optional.empty() : found;
                } catch (RuntimeException unreadable) {
                    style = Optional.empty();
                }
            }
        }
        Optional<String> label = style.flatMap(id -> profile.flatMap(BuildingProfiles::of)
            .flatMap(found -> found.styles().stream().filter(root -> root.id().equals(id)).findFirst())
            .flatMap(BuildingProfile.Root::name));
        Optional<String> resolved = style;
        boolean missingStructure = target.map(config -> {
            if (config.build().isEmpty() || config.currentStyle().style().isEmpty()) {
                return false;
            }
            String expected = config.currentStyle().style().get();
            return resolved.map(found -> !found.equals(expected)).orElse(true);
        }).orElse(false);
        return new Reading(profile, style, label, missingStructure);
    }
}
