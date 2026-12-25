package io.github.izakyl.folkways.core.front.client;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.AABB;

/**
 * The column the right button opens down the right of the view from above: everything the pointer was on, outermost
 * first, what the one chosen is, and what to do with it. It stands where the docked card does, and takes its place
 * while it is open.
 */
final class ContextColumn {
    static final ContextColumn COLUMN = new ContextColumn();

    /** One thing the column can be about: its id, what it is called, and the range it covers. */
    record Target(UUID id, Component title, AABB bounds) {
    }

    /** What the column shows when the pointer was on nothing of the colony's: the view itself. */
    static Target view() {
        return new Target(null, Component.translatable("folkways.overhead.column.view"), null);
    }

    private List<Target> stack = List.of();
    private int chosen;
    private ScreenRectangle stood = ScreenRectangle.empty();
    private long revision;

    private ContextColumn() {
    }

    boolean shown() {
        return !stack.isEmpty();
    }

    /** Everything the pointer was on, outermost first. */
    List<Target> stack() {
        return stack;
    }

    /** Which of them the column is about. */
    int chosen() {
        return chosen;
    }

    Optional<Target> target() {
        return stack.isEmpty() ? Optional.empty() : Optional.of(stack.get(chosen));
    }

    /** Changes whenever what the column shows changes, so the screen lays its buttons out again. */
    long revision() {
        return revision;
    }

    /** Where it stands, in GUI pixels; empty while it is closed. */
    ScreenRectangle covered() {
        return stood;
    }

    void open(List<Target> found) {
        stack = List.copyOf(found);
        chosen = 0;
        revision++;
    }

    void choose(int index) {
        if (index >= 0 && index < stack.size() && index != chosen) {
            chosen = index;
            revision++;
        }
    }

    void close() {
        if (!stack.isEmpty()) {
            stack = List.of();
            chosen = 0;
            revision++;
        }
    }

    void reset() {
        close();
        stood = ScreenRectangle.empty();
    }

    /** Where the screen laid it out this time round. */
    void stood(ScreenRectangle at) {
        stood = at;
    }
}
