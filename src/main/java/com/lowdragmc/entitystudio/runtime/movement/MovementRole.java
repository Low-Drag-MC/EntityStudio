package com.lowdragmc.entitystudio.runtime.movement;

/**
 * Whose copy of a mover this is — Unreal's {@code ROLE_Authority} / {@code ROLE_AutonomousProxy} /
 * {@code ROLE_SimulatedProxy}.
 *
 * <p>The same entity exists three times over: once on the server, once on the client driving it, and
 * once on every other client. All three run the same {@link MovementComponent}; what differs is
 * where the answer comes from, and that difference is a {@link MoveBackend}.
 *
 * <p>It is a role, not a type — the same mover changes role when a player takes or hands back the
 * controls, and nothing about it is rebuilt when that happens.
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
     * Every other client's copy. Does not simulate: it is drawn as the server had it, frame by
     * frame, a fixed few frames behind ({@code ProxyTimeline}) — Unreal's interpolated simulated
     * proxy.
     *
     * <p>It still has a mover, and that is the point. Without one, everything downstream has to
     * recover a velocity by differentiating the interpolated position — which is a quarter of a
     * second late and wrong at every start and stop. With one, the velocity, the mode and the
     * contact the server computed are read off the mover, all of them the drawn frame's.
     */
    SIMULATED(false);

    private final boolean simulates;

    MovementRole(boolean simulates) {
        this.simulates = simulates;
    }

    /**
     * What a copy is before anybody says otherwise: the authority on the server, a proxy on a client.
     *
     * <p>Spelled once, here, because it was spelled twice: {@code StudioEntity} defaulted its own
     * field to {@link #AUTHORITY} on both sides while {@link MovementComponent} corrected itself to
     * {@link #SIMULATED} on the first client tick. Nothing threw and nothing visibly broke — the two
     * proxy roles behave alike — but a client copy answered "I am the authority" to anyone who asked
     * it, and it built a {@link StandaloneBackend} for the one tick before the mover put itself
     * right. Two places deciding the same thing is how that happens.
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
