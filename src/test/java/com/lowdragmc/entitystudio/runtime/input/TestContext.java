package com.lowdragmc.entitystudio.runtime.input;

import java.util.HashMap;
import java.util.Map;

/**
 * A {@link TriggerContext} a test drives by hand.
 *
 * <p>The clock is advanced explicitly rather than read from the system, which is the whole reason
 * {@link TriggerContext#now()} exists as a method instead of a call to {@code System.nanoTime}: a
 * double-tap test that has to sleep for half a second is a test nobody runs.
 */
final class TestContext implements TriggerContext {

    private final Map<String, TriggerState> states = new HashMap<>();
    private float now;
    private int presses;
    private int releases;

    @Override
    public TriggerState stateOf(String actionId) {
        return states.getOrDefault(actionId, TriggerState.NONE);
    }

    @Override
    public float now() {
        return now;
    }

    @Override
    public int presses() {
        return presses;
    }

    @Override
    public int releases() {
        return releases;
    }

    TestContext advance(float seconds) {
        now += seconds;
        return this;
    }

    TestContext edges(int presses, int releases) {
        this.presses = presses;
        this.releases = releases;
        return this;
    }

    TestContext state(String actionId, TriggerState state) {
        states.put(actionId, state);
        return this;
    }
}
