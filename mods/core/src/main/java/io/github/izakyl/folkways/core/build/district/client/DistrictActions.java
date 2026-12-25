package io.github.izakyl.folkways.core.build.district.client;

import io.github.izakyl.folkways.core.front.api.Category;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The district tool's actions as a tree, before any button is drawn: what kind of action is open, which of the colony
 * book's five groups a build task is picked from, and how a mark is laid down. A build task is a group and, under it,
 * the district kinds the server lists in that group and nothing else, so a facility with no district of its own shows
 * no leaf; marking holds the two actions that draw relations rather than orders; clearing the ground is a public tool
 * of its own, in no group. The tool asks this for its rows and paints as it always has.
 */
final class DistrictActions {

    /** What the tool is doing: a build task, a mark, or a public tool. */
    enum Root {
        BUILD, MARK, CLEAR
    }

    /** The marks that can be drawn: a road, or a subarea inside a district. */
    enum Mark {
        ROADS, SUBAREAS
    }

    /** How a road mark is laid down: a freehand stroke, or a route set down point by point. */
    enum Input {
        FREEHAND, ROUTE
    }

    /** The shape of the brush: a round dab (the default), or a filled rectangle of two opposite corners. */
    enum Shape {
        ROUND, RECTANGLE
    }

    /** What the options row may offer for what is being done. */
    enum Setting {
        PAINT, ERASE, SHAPE, KNOBS, DAMAGE_CONTROL, OVERRIDE, COMPLETE
    }

    private static final Comparator<DistrictData.Kind> BY_ID =
        Comparator.comparing(kind -> kind.id().toString());

    private DistrictActions() {
    }

    /** The build tree's groups: the colony book's own five, in the book's order. */
    static List<Category> groups() {
        return List.of(Category.RESIDENTIAL, Category.PRODUCTION, Category.LEISURE, Category.LOGISTICS,
            Category.DEFENSE);
    }

    /** Whether a group is one of the build tree's. */
    static boolean builds(Category category) {
        return groups().contains(category);
    }

    /** The kinds of one group, as the server lists them; a group with none has no leaves. */
    static List<DistrictData.Kind> leaves(List<DistrictData.Kind> kinds, Category group) {
        return kinds.stream().filter(kind -> group.id().equals(kind.group())).sorted(BY_ID).toList();
    }

    /** The public tools: the kinds in no group of the build tree, clearing the ground among them. */
    static List<DistrictData.Kind> tools(List<DistrictData.Kind> kinds) {
        return kinds.stream().filter(kind -> !builds(Category.of(kind.group()))).sorted(BY_ID).toList();
    }

    /** What the open action can paint: a group's leaves, the public tools, or nothing at all while marking. */
    static List<DistrictData.Kind> leaves(List<DistrictData.Kind> kinds, Root root, Category group) {
        return switch (root) {
            case BUILD -> leaves(kinds, group);
            case CLEAR -> tools(kinds);
            case MARK -> List.of();
        };
    }

    /** The settings that belong to what is being done; a mark is drawn with a pen alone. */
    static List<Setting> settings(Root root, boolean hasKind, boolean creative) {
        List<Setting> settings = new ArrayList<>(List.of(Setting.PAINT, Setting.ERASE, Setting.SHAPE));
        if (root == Root.MARK) {
            return List.copyOf(settings);
        }
        if (hasKind) {
            settings.add(Setting.KNOBS);
        }
        settings.add(Setting.DAMAGE_CONTROL);
        if (hasKind) {
            settings.add(Setting.OVERRIDE);
        }
        if (creative) {
            settings.add(Setting.COMPLETE);
        }
        return List.copyOf(settings);
    }
}
