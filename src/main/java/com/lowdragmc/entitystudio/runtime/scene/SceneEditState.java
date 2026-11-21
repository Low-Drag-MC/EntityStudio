package com.lowdragmc.entitystudio.runtime.scene;

import java.util.ArrayList;
import java.util.List;

/**
 * What this client was last told of its scene editing (doc 65 §10.3), for the client's own code to read on its tick.
 * In common code so the payload handler, registered on both sides, can reach it.
 */
public final class SceneEditState {

    private static SceneEditPayloads.State last = SceneEditPayloads.State.IDLE;
    private static int generation;
    private static final List<SceneEditPayloads.Step> STEPS = new ArrayList<>();

    private SceneEditState() {}

    public static synchronized void receive(SceneEditPayloads.State state) {
        last = state;
        generation++;
    }

    public static synchronized void step(SceneEditPayloads.Step step) {
        STEPS.add(step);
    }

    public static synchronized SceneEditPayloads.State last() {
        return last;
    }

    /** Changes with every state received (or forgotten), so a reader can tell it has a new one. */
    public static synchronized int generation() {
        return generation;
    }

    public static synchronized boolean editing() {
        return last.editing();
    }

    /** The steps made since the last call, oldest first. */
    public static synchronized List<SceneEditPayloads.Step> takeSteps() {
        List<SceneEditPayloads.Step> taken = List.copyOf(STEPS);
        STEPS.clear();
        return taken;
    }

    /** Logging out: none of it is true of the next world. */
    public static synchronized void forget() {
        last = SceneEditPayloads.State.IDLE;
        generation++;
        STEPS.clear();
    }
}
