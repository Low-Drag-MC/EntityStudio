package com.lowdragmc.entitystudio.gui.editor.simulation;

import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import java.util.Locale;

/**
 * The named ways of wearing a prefab — {@link ESMountFlags}' own combinations — and Custom for any other, as the mount
 * dialog and the running mount's Inspector offer them (doc 63 §11.24).
 */
public enum MountPreset {
    REPLACE(ESMountFlags.REPLACE),
    ADDITIVE(ESMountFlags.ADDITIVE),
    SKIN(ESMountFlags.SKIN),
    CONTROL(ESMountFlags.CONTROL_ONLY),
    LOGIC(ESMountFlags.LOGIC),
    CUSTOM(-1);

    /** The flags it sets; Custom, none of its own. */
    public final int flags;

    MountPreset(int flags) {
        this.flags = flags;
    }

    /** The preset these flags are exactly, or Custom. */
    public static MountPreset of(int flags) {
        for (MountPreset preset : values()) {
            if (preset.flags == flags) {
                return preset;
            }
        }
        return CUSTOM;
    }

    public String translationKey() {
        return "es.simulation.mount.preset." + name().toLowerCase(Locale.ROOT);
    }
}
