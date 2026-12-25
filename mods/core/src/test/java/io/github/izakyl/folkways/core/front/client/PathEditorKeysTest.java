package io.github.izakyl.folkways.core.front.client;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import io.github.izakyl.folkways.core.front.client.PathSelection.Wheel;
import org.junit.Test;

public class PathEditorKeysTest {

    // Only modified wheels act on a path; plain and Shift-only wheels stay the upstream zoom and hotbar.
    @Test
    public void wheelModifiersChooseOneActionOrNone() {
        assertEquals(Wheel.NONE, PathSelection.wheelAction(false, false, false));
        assertEquals(Wheel.NONE, PathSelection.wheelAction(false, false, true));
        assertEquals(Wheel.RADIUS, PathSelection.wheelAction(false, true, false));
        assertEquals(Wheel.NONE, PathSelection.wheelAction(false, true, true));
        assertEquals(Wheel.ALONG, PathSelection.wheelAction(true, false, false));
        assertEquals(Wheel.ACROSS, PathSelection.wheelAction(true, false, true));
        assertEquals(Wheel.UP, PathSelection.wheelAction(true, true, false));
        assertEquals(Wheel.UP, PathSelection.wheelAction(true, true, true));
    }

    // With the editor closed none of its keys reach it, so Backspace, Delete, Enter and the wheel stay upstream's.
    @Test
    public void closedNodeEditorTakesNoKeys() {
        PathNodeEditor.reset();
        assertFalse(PathNodeEditor.active());
        assertFalse(PathNodeEditor.deleteSelected());
        assertFalse(PathNodeEditor.resetRadii());
        assertFalse(PathNodeEditor.scroll(1.0D));
        assertFalse(PathNodeEditor.click(null));
        PathNodeEditor.confirm();
        PathNodeEditor.cancel();
        assertFalse(PathNodeEditor.active());
    }
}
