package io.github.izakyl.folkways.core;

import io.github.izakyl.folkways.core.item.api.OptionQuery.Syntax;
import net.neoforged.neoforge.common.ModConfigSpec;

public final class FolkwaysClientConfig {

    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    private static final ModConfigSpec.BooleanValue INVERT_WHEEL;
    private static final ModConfigSpec.BooleanValue REMEMBER_DRAWING_SETTINGS;
    private static final ModConfigSpec.BooleanValue OVERLAYS_WITHOUT_BOOK;
    private static final ModConfigSpec.BooleanValue EDGE_SCROLL_CAMERA;
    private static final ModConfigSpec.BooleanValue SHOW_STREET_CROWD;
    private static final ModConfigSpec.BooleanValue LIFE_PRESET_HINT_SEEN;
    private static final ModConfigSpec.EnumValue<Syntax> ITEM_SEARCH_SYNTAX;

    public static final ModConfigSpec SPEC;

    static {

        BUILDER.push("book");
        INVERT_WHEEL =
            BUILDER.translation("folkways.settings.invert_wheel")
            .comment(
            "Turn the book's wheel around. Scrolling up pushes what the wheel"
            + " has hold of away from",
            "you - the reach, the face of a box, a point of a line, a blueprint"
            + " being set down - as",
            "Create's schematics do. On, scrolling up draws it in.")
            .define("invertWheel", false);
        REMEMBER_DRAWING_SETTINGS =
            BUILDER.translation("folkways.settings.remember_drawing_settings")
            .comment("Remember the last options used for each building pattern.")
            .define("rememberDrawingSettings", true);
        OVERLAYS_WITHOUT_BOOK =
            BUILDER.translation("folkways.settings.overlays_without_book")
            .comment(
            "Keep drawing the colony you act for over the world while no colony"
            + " book is in hand, whatever",
            "is held instead: its zones, paths and works marked on the ground,"
            + " and their cards, residents' too.",
            "Only shown: pointing at or changing anything still takes the book.")
            .define("overlaysWithoutBook", false);
        EDGE_SCROLL_CAMERA =
            BUILDER.translation("folkways.settings.edge_scroll_camera")
            .comment(
            "Pan the view from above by moving the pointer to the screen's edge"
            + " or with the arrow keys,",
            "as strategy games do, instead of with W, A, S and D. The keys this"
            + " frees become the RTS",
            "facility card's grid (Q W E R / A S D F).")
            .define("edgeScrollCamera", false);
        ITEM_SEARCH_SYNTAX =
            BUILDER.translation("folkways.settings.item_search_syntax")
            .comment("Which viewer's search syntax to use in pickers. Saved item rules are unaffected.")
            .defineEnum("itemSearchSyntax", Syntax.JEI);
        BUILDER.pop();

        BUILDER.push("street");
        SHOW_STREET_CROWD =
            BUILDER.translation("folkways.settings.show_street_crowd")
            .comment("Draw the street crowd walkers over the world for the colony you act for.")
            .define("showStreetCrowd", true);
        BUILDER.pop();

        BUILDER.push("settings");
        LIFE_PRESET_HINT_SEEN =
            BUILDER.comment("Whether the one line on the game settings page that says which experience tier is in",
                "force, and that it can be switched there, has already been shown.")
            .define("lifePresetHintSeen", false);
        BUILDER.pop();

        SPEC = BUILDER.build();
    }

    private FolkwaysClientConfig() {
    }

    public static boolean invertWheel() {
        return SPEC.isLoaded() ? INVERT_WHEEL.get() : INVERT_WHEEL.getDefault();
    }

    public static void invertWheel(boolean on) {
        INVERT_WHEEL.set(on);
        SPEC.save();
    }

    /** The default is on, so an unloaded config answers on rather than the false a bare {@code isLoaded() &&} gives. */
    public static boolean rememberDrawingSettings() {
        return SPEC.isLoaded() ? REMEMBER_DRAWING_SETTINGS.get() : REMEMBER_DRAWING_SETTINGS.getDefault();
    }

    public static void rememberDrawingSettings(boolean on) {
        REMEMBER_DRAWING_SETTINGS.set(on);
        SPEC.save();
    }

    /** Whether the colony stays drawn over the world with the book put away; off until the player asks. */
    public static boolean overlaysWithoutBook() {
        return SPEC.isLoaded() && OVERLAYS_WITHOUT_BOOK.get();
    }

    public static void overlaysWithoutBook(boolean on) {
        OVERLAYS_WITHOUT_BOOK.set(on);
        SPEC.save();
    }

    /** Whether the view from above pans at the screen's edge and with the arrow keys, leaving W, A, S, D free. */
    public static boolean edgeScrollCamera() {
        return SPEC.isLoaded() && EDGE_SCROLL_CAMERA.get();
    }

    public static void edgeScrollCamera(boolean on) {
        EDGE_SCROLL_CAMERA.set(on);
        SPEC.save();
    }

    /** Whether the client draws the street crowd walkers over the world for the current colony. */
    public static boolean streetCrowd() {
        return SPEC.isLoaded() && SHOW_STREET_CROWD.get();
    }

    public static void streetCrowd(boolean on) {
        SHOW_STREET_CROWD.set(on);
        SPEC.save();
    }

    /** Whether the one-line experience tier hint has already been shown on the game settings page. */
    public static boolean lifePresetHintSeen() {
        return SPEC.isLoaded() && LIFE_PRESET_HINT_SEEN.get();
    }

    public static void lifePresetHintSeen(boolean seen) {
        LIFE_PRESET_HINT_SEEN.set(seen);
        SPEC.save();
    }

    public static Syntax itemSearchSyntax() {
        return SPEC.isLoaded() ? ITEM_SEARCH_SYNTAX.get() : Syntax.JEI;
    }

    public static void itemSearchSyntax(Syntax syntax) {
        ITEM_SEARCH_SYNTAX.set(syntax);
        SPEC.save();
    }

    /** A turn of the wheel as a step away from the player: up pushes, unless the player turned the wheel around. */
    public static int away(int step) {
        return invertWheel() ? -step : step;
    }
}
