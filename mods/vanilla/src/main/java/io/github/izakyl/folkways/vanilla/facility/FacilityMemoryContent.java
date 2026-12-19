package io.github.izakyl.folkways.vanilla.facility;

import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemoryKind;
import io.github.izakyl.folkways.core.facility.api.memory.FacilityMemorySources;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;

/**
 * Registers the facility memory sources vanilla can and cannot speak for. Busy and idle come from the core work
 * activity source. W45 adds three narrow real sources for concrete preset active tags: a pasture's daily feed ledger
 * (feed_low), a mine cycle's real high-tier output (rich_vein) and a real high-tier fishing catch (good_catch). Staff
 * memory has no reliable source and outcome memory stays off M21; a tag without a source keeps its preset text but
 * never triggers. The detail ids are the typed event detail keys the W45 mapping table maps to activeTag states.
 */
public final class FacilityMemoryContent {

    public static final ResourceLocation OUTPUT_BASELINE =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "output_baseline");
    public static final ResourceLocation STAFF_IDENTITY =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "staff_identity");
    public static final ResourceLocation PASTURE_FEED =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "pasture_feed");
    public static final ResourceLocation MINE_OUTPUT =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "mine_output");
    public static final ResourceLocation FISH_CATCH =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "fish_catch");
    public static final String OUTPUT_REASON = "requires_output_baseline";
    public static final String STAFF_REASON = "no_reliable_staff_source";

    public static final ResourceLocation FEED_LOW =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "feed_low");
    public static final ResourceLocation RICH_VEIN =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "rich_vein");
    public static final ResourceLocation GOOD_CATCH =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "good_catch");
    public static final ResourceLocation SLOW_CATCH =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "slow_catch");
    public static final ResourceLocation CALF_BOOM =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "calf_boom");
    public static final ResourceLocation JUST_REPAIRED =
        ResourceLocation.fromNamespaceAndPath("folkways_vanilla", "just_repaired");

    private FacilityMemoryContent() {
    }

    public static synchronized void install() {
        register(OUTPUT_BASELINE, FacilityMemoryKind.OUTPUT, OUTPUT_REASON);
        register(STAFF_IDENTITY, FacilityMemoryKind.STAFF, STAFF_REASON);
        available(PASTURE_FEED, FacilityMemoryKind.CUSTOM);
        available(MINE_OUTPUT, FacilityMemoryKind.CUSTOM);
        available(FISH_CATCH, FacilityMemoryKind.CUSTOM);
    }

    public static synchronized void uninstall() {
        FacilityMemorySources.uninstall(OUTPUT_BASELINE);
        FacilityMemorySources.uninstall(STAFF_IDENTITY);
        FacilityMemorySources.uninstall(PASTURE_FEED);
        FacilityMemorySources.uninstall(MINE_OUTPUT);
        FacilityMemorySources.uninstall(FISH_CATCH);
    }

    private static void register(ResourceLocation id, FacilityMemoryKind kind, String reason) {
        if (FacilityMemorySources.find(id).isEmpty()) {
            FacilityMemorySources.register(id, FacilityMemorySources.unavailable(id, Set.of(kind), reason));
        }
    }

    private static void available(ResourceLocation id, FacilityMemoryKind kind) {
        if (FacilityMemorySources.find(id).isEmpty()) {
            FacilityMemorySources.register(id, FacilityMemorySources.available(id, Set.of(kind)));
        }
    }
}
