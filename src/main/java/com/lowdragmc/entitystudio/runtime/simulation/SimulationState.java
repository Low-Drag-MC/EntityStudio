package com.lowdragmc.entitystudio.runtime.simulation;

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

    /** The client left the server it was simulating on. */
    public static void forget() {
        if (last.active() || last.refused()) {
            receive(SimulationPayloads.State.INACTIVE);
        }
    }
}
