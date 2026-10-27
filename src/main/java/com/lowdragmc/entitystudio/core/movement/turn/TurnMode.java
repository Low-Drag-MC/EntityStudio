package com.lowdragmc.entitystudio.core.movement.turn;

/**
 * <b>What turns the body while a turn override is on</b> — a Turn Window's choice ({@link TurnOverride}).
 *
 * <p>Ours: Unreal has no such switch. A project there flips its character's rotation settings in a notify state of
 * its own ({@code bOrientRotationToMovement}, {@code bUseControllerDesiredRotation}) and back at its end; this is the
 * same choice, made for a span and given back however the span ends.
 */
public enum TurnMode {

    /** Whatever the body's producers ask, at the mover's own rate — no override. Inside another window, its way back. */
    DEFAULT,

    /** The body keeps the facing it has; only an animation that turns itself turns it. */
    LOCKED,

    /** Toward the way it is asked to move — the push, or a path follower's velocity. Held where it is when neither. */
    MOVEMENT,

    /**
     * Toward where its controller looks — a player's camera, an AI's focus: the mouse steers the body with no key
     * held. Held where it is when nobody is looking.
     */
    CONTROL_ROTATION,

    /** Toward a warp target the body carries, by name — what a lock-on keeps on its target. Held when there is none. */
    WARP_TARGET;

    private static final TurnMode[] VALUES = values();

    public static TurnMode byOrdinal(int ordinal) {
        return ordinal >= 0 && ordinal < VALUES.length ? VALUES[ordinal] : DEFAULT;
    }
}
