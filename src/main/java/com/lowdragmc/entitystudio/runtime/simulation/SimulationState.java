package com.lowdragmc.entitystudio.runtime.simulation;

import org.jetbrains.annotations.Nullable;

/** What the server last told this client about its simulation. In common code, for the payload's handler. */
public final class SimulationState {

    private static volatile SimulationPayloads.State last = SimulationPayloads.State.INACTIVE;
    /** Counts the server's messages, so a reader can tell a new one from the one it already acted on. */
    private static volatile int generation;

    private SimulationState() {
    }

    static void receive(SimulationPayloads.State state) {
        last = state;
        generation++;
    }

    public static SimulationPayloads.State last() {
        return last;
    }

    public static int generation() {
        return generation;
    }

    public static boolean active() {
        return last.active();
    }

    /** The body the last placement put down, until taken; -1 with none. */
    private static volatile int placed = -1;

    static void placed(int entity) {
        placed = entity;
    }

    /** @return the body the server last said it placed for this client, once; -1 with none new */
    public static int takePlaced() {
        int entity = placed;
        placed = -1;
        return entity;
    }

    @Nullable
    private static volatile SimulationPayloads.ServerCopy serverCopy;

    static void serverCopy(SimulationPayloads.ServerCopy copy) {
        serverCopy = copy;
    }

    /** @return the server's latest copy of the inspected object, once; null with none new */
    @Nullable
    public static SimulationPayloads.ServerCopy takeServerCopy() {
        SimulationPayloads.ServerCopy copy = serverCopy;
        serverCopy = null;
        return copy;
    }

    /**
     * Edits sent to the server's copy, by every editor: one count per connection, as the server keeps one per player and
     * drops it when they log out.
     */
    private static int editsSent;

    public static int nextEdit() {
        return ++editsSent;
    }

    public static int editsSent() {
        return editsSent;
    }

    /** The client left the server it was simulating on. */
    public static void forget() {
        serverCopy = null;
        editsSent = 0;
        if (last.active() || last.refused()) {
            receive(SimulationPayloads.State.INACTIVE);
        }
    }
}
