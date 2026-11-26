package com.lowdragmc.entitystudio.gui.editor.cloth;

import com.lowdragmc.entitystudio.client.render.ClothDebugLines;
import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;

/**
 * What the cloth editor keeps per user across tabs and sessions, in {@link EditorPrefs}: the brush's size, strength and
 * hardness, how values are coloured, and which debug views are on.
 */
public final class ClothViewOptions {

    /** How a layer's values are coloured while painting; exactly 0 has a colour of its own in every one */
    public enum ColourMap {
        /** Black to white; 0 magenta */
        GREYSCALE,
        /** White to red; 0 blue */
        WHITE_RED,
        /** Blue through green and yellow to red; 0 magenta */
        HEAT
    }

    /** What is drawn of the preview while simulating */
    public enum Sections {
        ALL,
        ONLY_CLOTH,
        HIDE_CLOTH
    }

    private static final String RADIUS = "cloth.brush.radius";
    private static final String STRENGTH = "cloth.brush.strength";
    private static final String HARDNESS = "cloth.brush.hardness";
    private static final String COLOUR_MAP = "cloth.view.colour_map";
    private static final String AUTO_RANGE = "cloth.view.auto_range";
    private static final String DEBUG = "cloth.debug.";

    /** The brush's radius as a share of the cloth's size: the length of its box's diagonal */
    public static final float DEFAULT_RADIUS = 0.12f;

    public static final float MIN_RADIUS = 0.005f;
    public static final float MAX_RADIUS = 1f;

    private ClothViewOptions() {}

    public static float radius() {
        return Math.clamp(EditorPrefs.number(RADIUS, DEFAULT_RADIUS), MIN_RADIUS, MAX_RADIUS);
    }

    public static void setRadius(float radius) {
        EditorPrefs.setNumber(RADIUS, Math.clamp(radius, MIN_RADIUS, MAX_RADIUS));
    }

    public static float strength() {
        return Math.clamp(EditorPrefs.number(STRENGTH, 1f), 0f, 1f);
    }

    public static void setStrength(float strength) {
        EditorPrefs.setNumber(STRENGTH, Math.clamp(strength, 0f, 1f));
    }

    public static float hardness() {
        return Math.clamp(EditorPrefs.number(HARDNESS, 0.5f), 0f, 1f);
    }

    public static void setHardness(float hardness) {
        EditorPrefs.setNumber(HARDNESS, Math.clamp(hardness, 0f, 1f));
    }

    public static ColourMap colourMap() {
        return EditorPrefs.choice(COLOUR_MAP, ColourMap.GREYSCALE);
    }

    public static void setColourMap(ColourMap map) {
        EditorPrefs.setChoice(COLOUR_MAP, map);
    }

    public static boolean autoRange() {
        return EditorPrefs.flag(AUTO_RANGE, false);
    }

    public static void setAutoRange(boolean on) {
        EditorPrefs.setFlag(AUTO_RANGE, on);
    }

    private static final ClothDebugLines.View[] VIEWS = ClothDebugLines.View.values();
    /** Each view's key, made once: the views are asked for every frame the editor simulates. */
    private static final String[] DEBUG_KEYS = new String[VIEWS.length];

    static {
        for (ClothDebugLines.View view : VIEWS) {
            DEBUG_KEYS[view.ordinal()] = DEBUG + view.name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** Whether a debug view is on while simulating: the same views F3+B draws in the world. */
    public static boolean debug(ClothDebugLines.View view) {
        return EditorPrefs.flag(DEBUG_KEYS[view.ordinal()], false);
    }

    public static void setDebug(ClothDebugLines.View view, boolean on) {
        EditorPrefs.setFlag(DEBUG_KEYS[view.ordinal()], on);
    }

    /** The debug views on, a {@link ClothDebugLines.View#bit} each; 0 for none. */
    public static int debugViews() {
        int views = 0;
        for (ClothDebugLines.View view : VIEWS) {
            if (debug(view)) {
                views |= view.bit();
            }
        }
        return views;
    }
}
