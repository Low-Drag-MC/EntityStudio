package com.lowdragmc.entitystudio.gui.editor.simulation;

import java.util.Locale;

/**
 * Which side's object the Inspector shows (doc 63 §11.18) — Unreal's Outliner world picker, whose Auto picks
 * a client's world first ({@code FSceneOutlinerHelpers::ChooseRepresentingWorld}).
 */
public enum RuntimeCopy {
    CLIENT,
    SERVER;

    public String translationKey() {
        return "entitystudio.simulation.copy." + name().toLowerCase(Locale.ROOT);
    }
}
