package io.github.izakyl.folkways.core.front.api.ui;

/**
 * The inks words and marks are set in on the desk's dark glass, matched to its stylesheet. Each stays legible, at
 * 4.5:1 or better, on a plate at its least opacity over the brightest ground: snow under a noon sky.
 */
public final class Inks {
    /** The bed under a chip of each tone: a deep tinted plate, legible over any ground. */
    public static final int CHIP_NEUTRAL = 0xCC2A2F30;
    public static final int CHIP_GOOD = 0xCC1F3A2E;
    public static final int CHIP_BUSY = 0xCC3B3320;
    public static final int CHIP_BAD = 0xCC3D2520;
    /** The words on a chip of each tone. */
    public static final int CHIP_NEUTRAL_INK = 0xFFF0EEE6;
    public static final int CHIP_GOOD_INK = 0xFFB4E89B;
    public static final int CHIP_BUSY_INK = 0xFFF2C45A;
    public static final int CHIP_BAD_INK = 0xFFFFA694;

    /** Ordinary words. */
    public static final int TEXT = 0xFFF0EEE6;
    /** A title, what the rest is of. */
    public static final int TITLE = 0xFFFFFFFF;
    /** Words that say less: labels, notes, what is unset. */
    public static final int QUIET = 0xFFC1C5C3;
    /** What cannot be used now; it need only be told apart from what can. */
    public static final int PALE = 0xFF8A8A8A;
    /**
     * A section heading: a pale cousin of the selection line, so a heading reads apart from both the words under it
     * and the quiet notes among them, which a warm grey between the two did not.
     */
    public static final int HEADING = 0xFFA9CBB9;
    /** The flat selection line of the overhead tools. */
    public static final int SELECTED = 0xFF83C1A3;
    public static final int PLATE = 0xCC080C0D;
    public static final int HOVER = 0xE6080C0D;
    /** Trouble, refusal, what is missing. */
    public static final int BAD = 0xFFFF8F7A;
    /** What is well, or switched on. */
    public static final int GOOD = 0xFF9BDB7F;
    /** A lamp that is out: a switch that is off; it reads as the lamp's place, not as a state of its own. */
    public static final int UNLIT = 0xFF4E5452;
    /** What is under way. */
    public static final int BUSY = 0xFFF2C45A;
    /** Words that open something. */
    public static final int LINK = 0xFF8CC8FF;
    /** The bed under a meter's fill, and other faint glass. */
    public static final int BED = 0x40FFFFFF;
    /** The dark tab a key's name is printed on, over an icon, a chip or a line of words. */
    public static final int KEY_TAB = HOVER;
    /** A popup's plate: darker than a window's, as it stands over windows and the world both. */
    public static final int POPUP = 0xFF11181A;

    private Inks() {
    }

    /** The bed of a chip told in {@code tone}. */
    public static int chipBed(io.github.izakyl.folkways.core.card.api.notice.Line.Tone tone) {
        return switch (tone) {
            case GOOD -> CHIP_GOOD;
            case BUSY -> CHIP_BUSY;
            case BAD -> CHIP_BAD;
            case NEUTRAL -> CHIP_NEUTRAL;
        };
    }

    /** The ink of a chip's words in {@code tone}. */
    public static int chipInk(io.github.izakyl.folkways.core.card.api.notice.Line.Tone tone) {
        return switch (tone) {
            case GOOD -> CHIP_GOOD_INK;
            case BUSY -> CHIP_BUSY_INK;
            case BAD -> CHIP_BAD_INK;
            case NEUTRAL -> CHIP_NEUTRAL_INK;
        };
    }
}
