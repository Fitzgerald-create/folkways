package io.github.izakyl.folkways.core.front.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import io.github.izakyl.folkways.core.card.api.notice.Line;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.Bootstrap;
import net.neoforged.fml.loading.LoadingModList;
import org.junit.BeforeClass;
import org.junit.Test;

public final class FacilitySceneryLineTest {

    @BeforeClass
    @SuppressWarnings("deprecation")
    public static void bootstrap() {
        // The panel line builds a hover event, whose class initialization reads the item registries.
        LoadingModList.of(List.of(), List.of(), List.of(), new ArrayList<>(), Map.of());
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    public void aZeroValueShowsAsZeroAndAnUnreadableOneShowsTheDash() {
        assertEquals("0.0", FacilitySceneryLine.own(Optional.of(0.0D)));
        assertEquals("2.0", FacilitySceneryLine.own(Optional.of(2.0D)));
        assertEquals(FacilitySceneryLine.UNKNOWN, FacilitySceneryLine.own(Optional.empty()));
        assertEquals("0.0", FacilitySceneryLine.signed(Optional.of(0.0D)));
        assertEquals("+2.0", FacilitySceneryLine.signed(Optional.of(2.0D)));
        assertEquals(FacilitySceneryLine.UNKNOWN, FacilitySceneryLine.signed(Optional.empty()));
        assertEquals("—", FacilitySceneryLine.UNKNOWN);
    }

    @Test
    public void theHundredScaleReadingsCarryTheirScaleOrTheDash() {
        assertEquals("12.0/100", FacilitySceneryLine.index(Optional.of(12.0D)));
        assertEquals("0.0/100", FacilitySceneryLine.index(Optional.of(0.0D)));
        assertEquals(FacilitySceneryLine.UNKNOWN, FacilitySceneryLine.index(Optional.empty()));
    }

    @Test
    public void thePanelLineCarriesTheOneKeyAndThisFacilitysOwnValue() {
        Line line = FacilitySceneryLine.line(new FacilitySceneryLine.Reading(Optional.of(0.0D), List.of(),
            Optional.of(35.0D), Optional.of(70.0D)));
        assertTrue(line instanceof Line.Text);
        Component component = ((Line.Text) line).component();
        TranslatableContents contents = (TranslatableContents) component.getContents();
        assertEquals(FacilitySceneryLine.KEY, contents.getKey());
        assertEquals(1, contents.getArgs().length);
        assertEquals("0.0", contents.getArgs()[0]);

        HoverEvent hover = component.getStyle().getHoverEvent();
        assertNotNull(hover);
        List<String> hoverKeys = keys(hover.getValue(HoverEvent.Action.SHOW_TEXT));
        assertTrue(hoverKeys.contains(FacilitySceneryLine.OWN_KEY));
        assertTrue(hoverKeys.contains(FacilitySceneryLine.LOCAL_KEY));
        assertTrue(hoverKeys.contains(FacilitySceneryLine.REGION_KEY));
    }

    @Test
    public void anUnreadableFacilityShowsTheDashRatherThanAZero() {
        Line line = FacilitySceneryLine.line(FacilitySceneryLine.Reading.unknown());
        TranslatableContents contents = (TranslatableContents) ((Line.Text) line).component().getContents();
        assertEquals(FacilitySceneryLine.KEY, contents.getKey());
        assertEquals(FacilitySceneryLine.UNKNOWN, contents.getArgs()[0]);
    }

    @Test
    public void theHoverNamesTheOwnValueTheTwoReadingsAndTheSources() {
        Component hover = FacilitySceneryLine.hover(new FacilitySceneryLine.Reading(Optional.of(2.0D),
            List.of(FacilitySceneryLine.source(Component.literal("node"), 2.0D)),
            Optional.of(35.0D), Optional.of(70.0D)));
        List<String> hoverKeys = keys(hover);
        assertTrue(hoverKeys.contains(FacilitySceneryLine.OWN_KEY));
        assertTrue(hoverKeys.contains(FacilitySceneryLine.LOCAL_KEY));
        assertTrue(hoverKeys.contains(FacilitySceneryLine.REGION_KEY));
        assertTrue(hoverKeys.contains(FacilitySceneryLine.SOURCES_KEY));
        assertTrue(hoverKeys.contains(FacilitySceneryLine.SOURCE_KEY));
        assertTrue(hoverKeys.contains(FacilitySceneryLine.NOTE_KEY));
        assertEquals("+2.0", argument(hover, FacilitySceneryLine.OWN_KEY));
        assertEquals("35.0/100", argument(hover, FacilitySceneryLine.LOCAL_KEY));
        assertEquals("70.0/100", argument(hover, FacilitySceneryLine.REGION_KEY));
    }

    @Test
    public void aFacilityWithoutSourcesListsTheNoneEntry() {
        Component none = FacilitySceneryLine.sources(List.of());
        assertEquals(FacilitySceneryLine.NONE_KEY, ((TranslatableContents) none.getContents()).getKey());

        Component one = FacilitySceneryLine.source(Component.literal("node"), 1.5D);
        TranslatableContents contents = (TranslatableContents) one.getContents();
        assertEquals(FacilitySceneryLine.SOURCE_KEY, contents.getKey());
        assertEquals(2, contents.getArgs().length);
        assertEquals("1.5", contents.getArgs()[1]);
    }

    @Test
    public void theHundredScaleReadingsAreEmptyWithoutAWorld() {
        assertTrue(FacilitySceneryLine.local(null, null).isEmpty());
        assertTrue(FacilitySceneryLine.region(null).isEmpty());
        FacilitySceneryLine.Reading reading =
            FacilitySceneryLine.reading(Optional.of(1.0D), List.of(), null, null);
        assertEquals(Optional.of(1.0D), reading.own());
        assertTrue(reading.local().isEmpty());
        assertTrue(reading.region().isEmpty());
        assertTrue(reading.sources().isEmpty());
    }

    private static List<String> keys(Component component) {
        List<String> keys = new ArrayList<>();
        walk(component, keys);
        return keys;
    }

    private static void walk(Component component, List<String> keys) {
        if (component.getContents() instanceof TranslatableContents translated) {
            keys.add(translated.getKey());
            for (Object arg : translated.getArgs()) {
                if (arg instanceof Component child) {
                    walk(child, keys);
                }
            }
        }
        for (Component sibling : component.getSiblings()) {
            walk(sibling, keys);
        }
    }

    private static String argument(Component component, String key) {
        if (component.getContents() instanceof TranslatableContents translated) {
            if (translated.getKey().equals(key) && translated.getArgs().length > 0) {
                return String.valueOf(translated.getArgs()[0]);
            }
            for (Object arg : translated.getArgs()) {
                if (arg instanceof Component child) {
                    String found = argument(child, key);
                    if (found != null) {
                        return found;
                    }
                }
            }
        }
        for (Component sibling : component.getSiblings()) {
            String found = argument(sibling, key);
            if (found != null) {
                return found;
            }
        }
        return null;
    }
}
