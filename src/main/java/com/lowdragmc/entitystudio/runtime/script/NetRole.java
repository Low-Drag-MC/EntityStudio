package com.lowdragmc.entitystudio.runtime.script;

/**
 * Whose copy of an entity a script is running on: Unreal's {@code ENetRole} as a script sees it
 * ({@code ROLE_Authority} / {@code ROLE_AutonomousProxy} / {@code ROLE_SimulatedProxy}).
 *
 * <p>Computed every time, never stored (doc 24 §5.2): the answer is a function of which side the level is on and
 * whether this machine controls the host, both of which the entity already knows. A stored copy is one more thing
 * that can disagree with them.
 *
 * <p>{@code MovementRole} holds the same three-way answer for the mover, written by the input layer when a player
 * takes the controls. The two are meant to agree, and a GameTest pins that they do; they are not merged because a
 * mover can exist without a script and a script without a mover.
 */
public enum NetRole {

    /** The server. Whatever this copy decides is what happened. */
    AUTHORITY,

    /** The client driving this entity: it predicts, and the server corrects it. */
    AUTONOMOUS,

    /** Every other client's copy: told the answer, never asked. */
    SIMULATED;

    /**
     * The role for a host on a given side: the whole rule, in one place.
     *
     * <p>{@code controlledHere} is {@code Entity.isControlledByLocalInstance()}, which on a client is true only for
     * the local player and whatever it is riding; the server half never consults it, because on the server every copy
     * is the authority whoever is steering it.
     */
    public static NetRole of(boolean clientSide, boolean controlledHere) {
        if (!clientSide) {
            return AUTHORITY;
        }
        return controlledHere ? AUTONOMOUS : SIMULATED;
    }

    /** Unreal's {@code HasAuthority()}. */
    public boolean hasAuthority() {
        return this == AUTHORITY;
    }
}
