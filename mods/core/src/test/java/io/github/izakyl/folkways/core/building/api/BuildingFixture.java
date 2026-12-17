package io.github.izakyl.folkways.core.building.api;

import net.minecraft.resources.ResourceLocation;

/** Public test fixtures for tests outside this package that need a parsed and evaluated building profile. */
public final class BuildingFixture {

    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("folkways_test", "profile");

    private BuildingFixture() {
    }

    /** Parses a building profile JSON through the data-pack parser. */
    public static BuildingProfile profile(String json) {
        return BuildingProfiles.parse(ID, BuildingTestSupport.json(json));
    }

    /** Evaluates a building profile at grade 0 with the self metric {@code flag} at 1. */
    public static BuildingEvaluation evaluation(String json) {
        BuildingProfile profile = profile(json);
        BuildingMetrics self = BuildingMetrics.builder().metric("flag", 1).build();
        return BuildingEvaluator.evaluate(profile, BuildingInput.builder(0).self(self).build());
    }
}
