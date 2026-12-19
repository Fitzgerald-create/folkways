package io.github.izakyl.folkways.core.trait.api;

/** Stable effect keys a trait level can contribute through its data-defined effects map. */
public final class TraitEffects {

    /** Scenery weight added to the venue's M30 scenery source when the trait level is active. */
    public static final String SCENERY = "scenery";

    /** Leisure weight added to a leisure venue's M34 leisure score when the trait level is active. */
    public static final String LEISURE = "leisure";

    private TraitEffects() {
    }
}
