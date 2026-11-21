package com.lowdragmc.entitystudio.core.rigvm;

import java.util.Locale;

/**
 * Which of three axes something applies to: a constraint that moves an element along x and z and leaves its height
 * alone. Written as the letters of the axes it applies to, {@code xz}; {@code none} for none of them.
 *
 * @implNote Unreal's {@code FFilterOptionPerAxis}.
 */
public record RigAxisFilter(boolean x, boolean y, boolean z) {

    public static final RigAxisFilter ALL = new RigAxisFilter(true, true, true);
    public static final RigAxisFilter NONE = new RigAxisFilter(false, false, false);

    /**
     * A filter as a value of rig graphs. Declared here, by the class itself, so that it is registered by the time
     * anything has a filter in its hands; a pin with nothing typed on it applies to all three.
     */
    public static final RigType<RigAxisFilter> TYPE =
            RigType.immutable("axis_filter", RigAxisFilter.class, ALL, RigAxisFilter::parse, RigAxisFilter::toString);

    /** Whether it applies to all three, which is when nothing has to be taken apart to apply it. */
    public boolean all() {
        return x && y && z;
    }

    public boolean any() {
        return x || y || z;
    }

    /** Reads the letters back. */
    public static RigAxisFilter parse(String text) {
        String letters = text.trim().toLowerCase(Locale.ROOT);
        if (letters.equals("none")) {
            return NONE;
        }
        boolean x = false;
        boolean y = false;
        boolean z = false;
        for (int i = 0; i < letters.length(); i++) {
            switch (letters.charAt(i)) {
                case 'x' -> x = true;
                case 'y' -> y = true;
                case 'z' -> z = true;
                case ' ', ',' -> {}
                default -> throw new IllegalArgumentException("axes are x, y and z");
            }
        }
        return new RigAxisFilter(x, y, z);
    }

    @Override
    public String toString() {
        return any() ? (x ? "x" : "") + (y ? "y" : "") + (z ? "z" : "") : "none";
    }
}
