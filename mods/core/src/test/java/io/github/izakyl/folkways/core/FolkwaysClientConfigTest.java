package io.github.izakyl.folkways.core;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class FolkwaysClientConfigTest {

    /**
     * The two switches that used to read their value straight from the spec. Nothing loads the client config in a
     * unit test, so this is the only place that sees what they answer before a config file exists.
     */
    @Test
    public void theTwoUnguardedSwitchesAnswerWithTheirDefaultsWhileNoConfigIsLoaded() {
        assertFalse("this test only means something while no client config is loaded",
            FolkwaysClientConfig.SPEC.isLoaded());
        assertFalse(FolkwaysClientConfig.invertWheel());
        assertTrue("the default of this one is on, so an unloaded config must not read it as off",
            FolkwaysClientConfig.rememberDrawingSettings());
    }
}
