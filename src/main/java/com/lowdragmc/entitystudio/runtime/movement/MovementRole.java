package com.lowdragmc.entitystudio.runtime.movement;

/**
 * Whose copy of a mover this is — Unreal's {@code ROLE_Authority} / {@code ROLE_AutonomousProxy} /
 * {@code ROLE_SimulatedProxy}. The same entity exists on the server, on the client driving it, and on every other
 * client; all run the same {@link MovementComponent}, and where the answer comes from is a {@link MoveBackend}.
 *
 * <p>A role, not a type: the same mover changes role when a player takes or hands back the controls, and nothing is
 * rebuilt.
 */
public enum MovementRole {

    /** The server. Whatever this copy decides is what happened. */
    AUTHORITY(true),

    /**
     * The client that is driving this entity. Simulates immediately from local input and corrects
     * itself when the server disagrees — the only role that predicts.
     */
    AUTONOMOUS(true),

    /**
     * Every other client's copy. Does not simulate: drawn as the server had it, frame by frame, a fixed few frames
     * behind ({@code ProxyTimeline}) — Unreal's interpolated simulated proxy.
     *
     * <p>It still has a mover, so the velocity, mode and contact the server computed are read off it, all the drawn
     * frame's. Without one, everything downstream would differentiate the interpolated position: late, and wrong at
     * every start and stop.
     */
    SIMULATED(false);

    private final boolean simulates;

    MovementRole(boolean simulates) {
        this.simulates = simulates;
    }

    /**
     * What a copy is before anybody says otherwise: the authority on the server, a proxy on a client. Spelled once
     * here: when two places decided it, a client copy claimed to be the authority, with a {@link StandaloneBackend},
     * until its first tick.
     */
    public static MovementRole unclaimed(boolean clientSide) {
        return clientSide ? SIMULATED : AUTHORITY;
    }

    /** Whether this copy runs the solver. False for a proxy, which is told the answer. */
    public boolean simulates() {
        return simulates;
    }

    public boolean isClient() {
        return this != AUTHORITY;
    }
}
