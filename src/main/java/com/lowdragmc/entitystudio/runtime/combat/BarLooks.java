package com.lowdragmc.entitystudio.runtime.combat;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.network.chat.Component;

/**
 * The looks a bar row can take, by id — the built-in ones and what mods add. Only the names live here, on both sides,
 * and for a HUD look which kinds of {@link HUDPlace} it is drawn in; each look is drawn by the client's painter of the
 * same id ({@code client/bars/BarPainters}), and an id with no painter there is drawn in its place's first look.
 */
public final class BarLooks {

    /** A framed bar; in its normal size it can write its value on itself. HUD and world. */
    public static final String BAR = "es:bar";
    /** Ten cells, each a tenth of the ceiling. HUD. */
    public static final String CELLS = "es:cells";
    /**
     * Ten icons, each a tenth of the ceiling, as vanilla's hearts are drawn — the bar's own icons
     * ({@link StatBar#icons}), cells without them. HUD and world.
     */
    public static final String ICONS = "es:icons";
    /** A long thin bar, as long as its ceiling is large, up to the width of its place. HUD. */
    public static final String LONG = "es:long";
    /** A bare line, no frame. HUD and world. */
    public static final String LINE = "es:line";
    /** A round flask beside the hotbar, filling from the bottom. HUD. */
    public static final String ORB = "es:orb";
    /** An arc around the crosshair. HUD. */
    public static final String ARC = "es:arc";
    /** A bar cut into notches, with its value written over it. World. */
    public static final String SEGMENTED = "es:segmented";
    /** What is gone grows from the middle out, as a posture bar does: full is empty. World. */
    public static final String POSTURE = "es:posture";
    /** Only the value, written. World. */
    public static final String NUMBER = "es:number";

    private static final Map<String, Set<HUDPlace.Kind>> HUD = new LinkedHashMap<>();
    private static final List<String> WORLD = new ArrayList<>();

    static {
        registerHUD(BAR, HUDPlace.Kind.COLUMN);
        registerHUD(CELLS, HUDPlace.Kind.COLUMN);
        registerHUD(ICONS, HUDPlace.Kind.COLUMN);
        registerHUD(LONG, HUDPlace.Kind.COLUMN);
        registerHUD(LINE, HUDPlace.Kind.COLUMN);
        registerHUD(ORB, HUDPlace.Kind.BESIDE_HOTBAR);
        registerHUD(ARC, HUDPlace.Kind.CROSSHAIR);
        registerWorld(BAR);
        registerWorld(SEGMENTED);
        registerWorld(ICONS);
        registerWorld(LINE);
        registerWorld(POSTURE);
        registerWorld(NUMBER);
    }

    private BarLooks() {}

    /** Names a HUD look for the editor and the places it is drawn in; its client painter is registered on its own. */
    public static synchronized void registerHUD(String id, HUDPlace.Kind first, HUDPlace.Kind... more) {
        HUD.put(id, EnumSet.of(first, more));
    }

    /** Names a world look for the editor; its client painter is registered on its own. */
    public static synchronized void registerWorld(String id) {
        if (!WORLD.contains(id)) {
            WORLD.add(id);
        }
    }

    /** The HUD looks drawn in {@code place}, in the order they were named. */
    public static synchronized List<String> hud(HUDPlace place) {
        List<String> ids = new ArrayList<>();
        HUD.forEach((id, kinds) -> {
            if (kinds.contains(place.kind())) {
                ids.add(id);
            }
        });
        return ids;
    }

    public static synchronized List<String> world() {
        return List.copyOf(WORLD);
    }

    /** Whether {@code look} is drawn in {@code place}; a look nobody named is let be, as it may be a mod's not loaded. */
    public static synchronized boolean fits(String look, HUDPlace place) {
        Set<HUDPlace.Kind> kinds = HUD.get(look);
        return kinds == null || kinds.contains(place.kind());
    }

    /** What a row moved to {@code place} is drawn as when its look is not drawn there. */
    public static String firstFor(HUDPlace place) {
        return switch (place.kind()) {
            case COLUMN -> BAR;
            case BESIDE_HOTBAR -> ORB;
            case CROSSHAIR -> ARC;
        };
    }

    public static Component name(String id) {
        return Component.translatableWithFallback("es.bar_look." + id.replace(':', '.'), id);
    }
}
