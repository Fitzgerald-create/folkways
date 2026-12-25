package io.github.izakyl.folkways.core.build.district;

import io.github.izakyl.folkways.core.colony.api.Colony;
import io.github.izakyl.folkways.core.parcel.api.Parcel;
import io.github.izakyl.folkways.core.parcel.api.SubareaKindConfig;
import io.github.izakyl.folkways.core.parcel.api.SubareaKindConfigs;
import io.github.izakyl.folkways.core.parcel.api.ZoneParts;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

/**
 * The words the book and the detail shell show for a district's subareas, shared by the district's own lines so the
 * facilities page, the subarea detail window and the overhead card read the same names and states. One subarea is
 * named after its current form or its target state with its ordinal among the subareas that share that name
 * (greenhouse 1, greenhouse 2), as the state menu names it. A derived subarea is named the same way but is not
 * exposed as a target of its own when its district shows only an automatic split.
 */
public final class SubareaTexts {

    /** One subarea of a district as the pages show it: its id, name, status line, area and build flags. */
    public record Shown(String id, Component label, Component line, int area, boolean underConstruction,
                        boolean missingStructure) {
    }

    private SubareaTexts() {
    }

    /**
     * The subareas of a district when it shows any: its explicit subareas, or a split into more than one part. Empty
     * when the district is whole or its ground cannot be read right now.
     */
    public static List<Shown> shown(ServerLevel level, Colony colony, District district) {
        if (level == null || colony == null || district == null) {
            return List.of();
        }
        Subareas.Listing listing = Subareas.of(level, colony, district);
        if (!listing.divided()) {
            return List.of();
        }
        List<Parcel> parts = listing.subareas();
        List<SubareaStyles.Reading> forms = new ArrayList<>(parts.size());
        for (Parcel part : parts) {
            forms.add(SubareaStyles.read(level, district, part));
        }
        SubareaBuilds.Activity activity = SubareaBuilds.activity(district.id(), SubareaBuilds.openOrders(colony, level));
        List<Shown> shown = new ArrayList<>(parts.size());
        for (int index = 0; index < parts.size(); index++) {
            Parcel part = parts.get(index);
            SubareaStyles.Reading form = forms.get(index);
            boolean building = activity.underConstruction(level, part);
            shown.add(new Shown(part.id(), label(parts, forms, index),
                entry(part, index + 1, form, building), Subareas.area(part), building, form.missingStructure()));
        }
        return List.copyOf(shown);
    }

    /** Whether a subarea of a district listing is an explicit record rather than a derived part. */
    public static boolean explicit(Subareas.Listing listing, Parcel part) {
        return listing != null && part != null && listing.explicit() && !part.id().equals(ZoneParts.DEFAULT_ID);
    }

    /** The name of one subarea in its listing: the shared words plus the ordinal among those sharing them. */
    public static Component label(List<Parcel> parts, List<SubareaStyles.Reading> forms, int index) {
        Parcel part = parts.get(index);
        String key = labelKey(part, forms.get(index));
        Component base = key == null
            ? Component.translatable("folkways.district.subarea.menu.unnamed")
            : Component.translatable(key);
        String wording = base.getString();
        int number = 0;
        boolean found = false;
        for (int each = 0; each < parts.size(); each++) {
            String otherKey = labelKey(parts.get(each), forms.get(each));
            Component other = otherKey == null
                ? Component.translatable("folkways.district.subarea.menu.unnamed")
                : Component.translatable(otherKey);
            if (!other.getString().equals(wording)) {
                continue;
            }
            number++;
            if (each == index) {
                found = true;
                break;
            }
        }
        if (!found) {
            number++;
        }
        return Component.translatable("folkways.district.subarea.menu.named_title", base,
            Component.literal(Integer.toString(Math.max(1, number))));
    }

    private static String labelKey(Parcel part, SubareaStyles.Reading form) {
        String style = form == null ? null : form.label().filter(key -> !key.isEmpty()).orElse(null);
        if (style != null) {
            return style;
        }
        return part.kind().flatMap(SubareaKindConfigs::of)
            .map(SubareaKindConfig::label)
            .filter(key -> !key.isEmpty())
            .orElse(null);
    }

    /** One line for a subarea: its ground area, its target state, its current form and any build flags. */
    static Component entry(Parcel part, int number, SubareaStyles.Reading form, boolean underConstruction) {
        Component target = part.kind().flatMap(SubareaKindConfigs::of)
            .map(SubareaKindConfig::label)
            .<Component>map(Component::translatable)
            .orElseGet(() -> part.kind().<Component>map(id -> Component.literal(id.toString()))
                .orElseGet(() -> Component.translatable("folkways.district.subarea.menu.unset")));
        Component current = form.style()
            .map(style -> form.label().<Component>map(Component::translatable)
                .orElseGet(() -> Component.literal(style)))
            .orElseGet(() -> Component.translatable("folkways.district.subdistrict.current.undetermined"));
        Component entry = Component.translatable("folkways.district.subdistrict.entry", number,
            Subareas.area(part), target, current);
        if (form.missingStructure()) {
            entry = entry.copy().append(Component.literal(" · "))
                .append(Component.translatable("folkways.district.subdistrict.missing_structure"));
        }
        if (underConstruction) {
            entry = entry.copy().append(Component.literal(" · "))
                .append(Component.translatable("folkways.district.subdistrict.under_construction"));
        }
        return entry;
    }
}
