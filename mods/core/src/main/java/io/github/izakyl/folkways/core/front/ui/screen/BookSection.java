package io.github.izakyl.folkways.core.front.ui.screen;

import net.minecraft.resources.ResourceLocation;

/** The book's four main groups, in the order the navigation lists them. */
public enum BookSection {
    MANAGEMENT("management", "folkways.ui.nav.management", "bell"),
    RESIDENTS("residents", "folkways.ui.nav.residents", "player_head"),
    CONSTRUCTION("construction", "folkways.ui.nav.construction", "scaffolding"),
    OPERATIONS("operations", "folkways.ui.nav.operations", "chest");

    private final String id;
    private final String nameKey;
    private final ResourceLocation icon;

    BookSection(String id, String nameKey, String icon) {
        this.id = id;
        this.nameKey = nameKey;
        this.icon = ResourceLocation.withDefaultNamespace(icon);
    }

    public String id() {
        return id;
    }

    public String nameKey() {
        return nameKey;
    }

    public ResourceLocation icon() {
        return icon;
    }
}
