package com.lowdragmc.entitystudio.core.animgraph.nodes;

import java.util.Locale;

/** A player's standing in its sync group (design doc 06 §7). */
public enum SyncRole {
    /** Eligible to set the group's rate — the highest-weighted candidate leads. */
    CAN_BE_LEADER,
    /** Never leads; always follows whatever the group's rate turns out to be. */
    ALWAYS_FOLLOWER;

    public static final SyncRole DEFAULT = CAN_BE_LEADER;

    public static SyncRole parse(String raw) {
        if (raw != null && !raw.isEmpty()) {
            try {
                return valueOf(raw.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                // an unknown role must not fail the compile
            }
        }
        return DEFAULT;
    }
}
