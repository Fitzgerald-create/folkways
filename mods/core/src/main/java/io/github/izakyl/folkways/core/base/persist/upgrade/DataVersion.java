package io.github.izakyl.folkways.core.base.persist.upgrade;

/** Global save format shared by every Folkways module; independent of release and Minecraft versions. */
public final class DataVersion {
    public static final int BASELINE = 1;
    // Fork keeps its own 31; the synced upstream working-hours format becomes 32.
    public static final int CURRENT = 32;

    private DataVersion() {
    }
}
