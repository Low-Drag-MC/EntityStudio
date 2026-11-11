package com.lowdragmc.entitystudio.gui.editor.simulation;

import java.util.Locale;

/**
 * Which copy of the running world the Inspector shows (doc 63 §11.15) — Unreal's Outliner world picker, whose Auto picks
 * a client's world first ({@code SceneOutlinerHelpers.cpp:134-152}).
 */
public enum RuntimeCopy {
    CLIENT,
    SERVER;

    public String translationKey() {
        return "entitystudio.simulation.copy." + name().toLowerCase(Locale.ROOT);
    }
}
