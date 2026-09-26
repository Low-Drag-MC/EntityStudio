package com.lowdragmc.entitystudio.runtime.ability;

/**
 * <b>The signals a client and a server pass about one run of an ability</b> — Unreal's
 * {@code EAbilityGenericReplicatedEvent} ({@code GameplayAbilityTargetTypes.h:662–687}), in its order:
 * a confirmation, a cancellation, the ability's key going down and up again, a generic signal each way,
 * and six for a game to name.
 *
 * <p>⚠️ Sent by <b>ordinal</b>, as Unreal's is — this list is a wire format, and adding to it anywhere
 * but the end changes what every older client means.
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
    @org.jetbrains.annotations.Nullable
    public static GenericReplicatedEvent byOrdinal(int ordinal) {
        return ordinal >= 0 && ordinal < VALUES.length ? VALUES[ordinal] : null;
    }
}
