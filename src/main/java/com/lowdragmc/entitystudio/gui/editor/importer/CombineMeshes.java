package com.lowdragmc.entitystudio.gui.editor.importer;

import java.util.Locale;

/**
 * Which of a file's meshes an import merges ({@link ImportSettings#combineMeshes}, {@link StaticMeshCombine}). Only
 * meshes that merge without changing how they draw: none with shapes, and none weighted to more than one joint. A
 * mesh hung under a joint (a one-joint skin) merges only with others on the same joint, and stays on it.
 */
public enum CombineMeshes {
    /** Every mesh stays its own asset, as Unreal's default leaves them. */
    NONE(0),
    /**
     * The meshes side by side under one node merge: a file's groups become a mesh each, a group within a group its
     * own. Those at the top of the file, under no node, are one group.
     */
    BY_GROUP(2),
    /** Every static mesh into one (Unreal's Combine Static Meshes), and those on one joint into one per joint. */
    ALL(1231);

    /**
     * What {@link ImportSettings#stamp} folds in for this mode. Literals, never changed: a cache stamped with one is
     * re-imported the day it moves.
     */
    final int stamp;

    CombineMeshes(int stamp) {
        this.stamp = stamp;
    }

    /** The word a source's settings are saved with. */
    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** The mode saved as {@code key}; {@link #NONE} for a missing or unknown one. */
    public static CombineMeshes ofKey(String key) {
        for (CombineMeshes mode : values()) {
            if (mode.key().equals(key)) {
                return mode;
            }
        }
        return NONE;
    }
}
