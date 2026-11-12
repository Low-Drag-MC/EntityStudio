package com.lowdragmc.entitystudio.runtime.ability;

import org.jetbrains.annotations.Nullable;

/**
 * The signals a client and a server pass about one run of an ability — Unreal's
 * {@code EAbilityGenericReplicatedEvent} ({@code GameplayAbilityTargetTypes.h:662–687}), in its order.
 *
 * <p>⚠️ Sent by ordinal, as Unreal's is — this list is a wire format; add only at the end.
 */
public enum GenericReplicatedEvent {
    /** A generic confirmation to commit the ability. */
    GENERIC_CONFIRM,
    /** A generic cancellation — not necessarily of the ability or its targeting. */
    GENERIC_CANCEL,
    /** A further press of the ability's key while it runs. */
    INPUT_PRESSED,
    /** The ability's key released. */
    INPUT_RELEASED,
    GENERIC_SIGNAL_FROM_CLIENT,
    GENERIC_SIGNAL_FROM_SERVER,
    GAME_CUSTOM_1,
    GAME_CUSTOM_2,
    GAME_CUSTOM_3,
    GAME_CUSTOM_4,
    GAME_CUSTOM_5,
    GAME_CUSTOM_6;

    private static final GenericReplicatedEvent[] VALUES = values();

    /** The event with this ordinal, or null for one past the end — Unreal's {@code _Validate} refuses those. */
    @Nullable
    public static GenericReplicatedEvent byOrdinal(int ordinal) {
        return ordinal >= 0 && ordinal < VALUES.length ? VALUES[ordinal] : null;
    }
}
