package io.github.izakyl.folkways.core.base.persist.upgrade;

/** Global save format shared by every Folkways module; independent of release and Minecraft versions. */
public final class DataVersion {
    public static final int BASELINE = 1;
    // Fork keeps its own 33; upstream's seat posts, vehicle seats, resident settings and work rules arrive as 10 and 11.
    public static final int CURRENT = 36;

    private DataVersion() {
    }
}
