package com.lowdragmc.entitystudio.runtime.combat;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;

/**
 * The looks a {@link StatBarElement} can take, by id — the built-in ones and what mods add. Only the names live here, on
 * both sides; each look is drawn by the client's painter of the same id ({@code client/bars/BarPainters}) inside the
 * element's box, and an id with no painter there is drawn as {@link #BAR}.
 */
public final class BarLooks {

    /** A framed bar filling the box; with room inside (7 pixels tall or more) it can write its value on itself. */
    public static final String BAR = "es:bar";
    /** Ten cells across the box, each a tenth of the ceiling. */
    public static final String CELLS = "es:cells";
    /**
     * Ten 9-pixel icons, each a tenth of the ceiling, as vanilla's hearts are drawn — the bar's own icons
     * ({@link StatBar#icons}), cells without them. 81 pixels wide, centred in the box.
     */
    public static final String ICONS = "es:icons";
    /** A bar as long as its ceiling is large, up to the box, its value written past its end. */
    public static final String LONG = "es:long";
    /** A bare line filling the box, no frame. */
    public static final String LINE = "es:line";
    /** A round flask, the largest circle in the box, filling from the bottom; its value written in the middle. */
    public static final String ORB = "es:orb";
    /**
     * 140 degrees of a ring standing on its centre: the centre is the middle of the box's right edge (its left edge when
     * mirrored), the box's width the radius. Two of them face each other round the crosshair.
     */
    public static final String ARC = "es:arc";
    /** A bar cut into notches; its value written over it, in the top 6 pixels of the box. */
    public static final String SEGMENTED = "es:segmented";
    /** What is gone grows from the middle out, as a posture bar does: full is empty. */
    public static final String POSTURE = "es:posture";
    /** Only the value, written, with a dot of the bar's colour. */
    public static final String NUMBER = "es:number";

    private static final List<String> LOOKS = new ArrayList<>();

    static {
        register(BAR);
        register(CELLS);
        register(ICONS);
        register(LONG);
        register(LINE);
        register(ORB);
        register(ARC);
        register(SEGMENTED);
        register(POSTURE);
        register(NUMBER);
    }

    private BarLooks() {}

    /** Names a look for the editor; its client painter is registered on its own. */
    public static synchronized void register(String id) {
        if (!LOOKS.contains(id)) {
            LOOKS.add(id);
        }
    }

    /** In the order they were named. */
    public static synchronized List<String> all() {
        return List.copyOf(LOOKS);
    }

    public static Component name(String id) {
        return Component.translatableWithFallback("es.bar_look." + id.replace(':', '.'), id);
    }
}
