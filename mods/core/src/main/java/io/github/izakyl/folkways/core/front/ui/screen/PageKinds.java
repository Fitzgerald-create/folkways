package io.github.izakyl.folkways.core.front.ui.screen;

import io.github.izakyl.folkways.core.FolkwaysCoreMod;
import io.github.izakyl.folkways.core.build.BlueprintsPage;
import io.github.izakyl.folkways.core.front.api.ColonyPanel;
import io.github.izakyl.folkways.core.front.api.ui.RegisteringUi;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;

public final class PageKinds {

    public static final BookPage OVERVIEW = page("overview", "filled_map", "colony_panel", BookSection.MANAGEMENT);
    public static final BookPage MEMBERS = page("members", "bell", "colony_panel", BookSection.MANAGEMENT);
    public static final BookPage COLONY_SETTINGS =
        page("colony_settings", "writable_book", "colony_panel", BookSection.MANAGEMENT);
    public static final BookPage CITIZENS =
        page("residents", "player_head", "residents", BookSection.RESIDENTS);
    public static final BookPage SCHEDULE =
        page("schedule", "clock", "colony_panel", BookSection.RESIDENTS);
    public static final BookPage BLUEPRINTS = page("blueprints", "map", "colony_panel", BookSection.CONSTRUCTION);
    public static final BookPage CONSTRUCTION =
        page("construction", "scaffolding", "colony_panel", BookSection.CONSTRUCTION);
    public static final BookPage FACILITIES = page("facilities", "lectern", "colony_panel", BookSection.OPERATIONS);
    public static final BookPage METRICS = page("metrics", "chest", "colony_panel", BookSection.OPERATIONS);
    public static final BookPage LESSONS = tool("lessons", "knowledge_book", "basics");
    public static final BookPage SETTINGS = tool("settings", "comparator", "colony_panel");

    /** The book's pages, section by section, then its tools at the foot. */
    private static final List<BookPage> ALL = List.of(
        OVERVIEW, MEMBERS, COLONY_SETTINGS,
        CITIZENS, SCHEDULE,
        BLUEPRINTS, CONSTRUCTION,
        FACILITIES, METRICS,
        LESSONS, SETTINGS);

    private static final Map<BookSection, List<BookPage>> BY_SECTION = sections();
    private static final List<BookPage> TOOLS = ALL.stream().filter(BookPage::tool).toList();

    public record BookPage(ResourceLocation id, String nameKey, ResourceLocation icon,
                           Optional<ResourceLocation> lesson, Optional<BookSection> section) {
        public boolean tool() {
            return section.isEmpty();
        }
    }

    private PageKinds() {
    }

    /** The pages the book's navigation lists: its own. A module's rows reach them through its colony panel. */
    public static List<BookPage> all() {
        return ALL;
    }

    public static List<BookPage> pagesOf(BookSection section) {
        return BY_SECTION.getOrDefault(section, List.of());
    }

    public static BookPage defaultPage(BookSection section) {
        List<BookPage> pages = pagesOf(section);
        if (pages.isEmpty()) {
            throw new IllegalStateException("section " + section.id() + " has no pages");
        }
        return pages.getFirst();
    }

    public static List<BookPage> tools() {
        return TOOLS;
    }

    public static Optional<BookPage> byId(ResourceLocation id) {
        return ALL.stream().filter(page -> page.id().equals(id)).findFirst();
    }

    public static void verify() {
        List<ResourceLocation> seen = new ArrayList<>();
        for (BookPage kind : ALL) {
            if (seen.contains(kind.id())) {
                throw new IllegalStateException("page " + kind.id() + " is declared more than once");
            }
            seen.add(kind.id());
        }
        for (BookSection section : BookSection.values()) {
            if (pagesOf(section).isEmpty()) {
                throw new IllegalStateException("section " + section.id() + " has no pages");
            }
        }
    }

    public static void registerUi(RegisteringUi event) {
        event.page(OVERVIEW.id(), OverviewPage::new);
        event.page(MEMBERS.id(), MembersPage::new);
        event.page(COLONY_SETTINGS.id(), ColonySettingsPage::of);
        event.page(CITIZENS.id(), () -> Sectioned.flowing(new ResidentsPage(), ColonyPanel.Page.RESIDENTS));
        event.page(SCHEDULE.id(), SchedulePage::new);
        event.page(BLUEPRINTS.id(), BlueprintsPage::new);
        event.page(CONSTRUCTION.id(), ConstructionPage::of);
        event.page(FACILITIES.id(), () -> new Sectioned(new FacilitiesPage(), ColonyPanel.Page.FACILITIES));
        event.page(METRICS.id(), () -> new Sectioned(MetricsPage.create(), ColonyPanel.Page.STOCK));
        event.page(LESSONS.id(), LessonsPage::create);
        event.page(SETTINGS.id(), SettingsPage::of);
    }

    private static Map<BookSection, List<BookPage>> sections() {
        Map<BookSection, List<BookPage>> bySection = new EnumMap<>(BookSection.class);
        for (BookSection section : BookSection.values()) {
            bySection.put(section, ALL.stream()
                .filter(page -> page.section().filter(section::equals).isPresent()).toList());
        }
        return Map.copyOf(bySection);
    }

    private static BookPage page(String path, String icon, String lesson, BookSection section) {
        return new BookPage(id(path), "folkways.tab." + path, ResourceLocation.withDefaultNamespace(icon),
            lessonOf(lesson), Optional.of(section));
    }

    private static BookPage tool(String path, String icon, String lesson) {
        return new BookPage(id(path), "folkways.tab." + path, ResourceLocation.withDefaultNamespace(icon),
            lessonOf(lesson), Optional.empty());
    }

    private static Optional<ResourceLocation> lessonOf(String lesson) {
        return Optional.of(lesson.equals("residents")
            ? ResourceLocation.fromNamespaceAndPath("folkways_vanilla", lesson) : id(lesson));
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(FolkwaysCoreMod.MOD_ID, path);
    }
}
