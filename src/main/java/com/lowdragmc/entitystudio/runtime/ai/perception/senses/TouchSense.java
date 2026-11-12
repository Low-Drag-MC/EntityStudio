package com.lowdragmc.entitystudio.runtime.ai.perception.senses;

import com.lowdragmc.entitystudio.runtime.ai.perception.AIPerceptionComponent;
import com.lowdragmc.entitystudio.runtime.ai.perception.AISense;
import com.lowdragmc.entitystudio.runtime.ai.perception.AIStimulus;
import com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionListener;
import com.lowdragmc.entitystudio.runtime.ai.perception.Teams;
import java.util.ArrayList;
import java.util.List;

/**
 * <b>Touch</b> (doc 50 §6) — Unreal's {@code UAISense_Touch} ({@code AISense_Touch.cpp:93-127}): a body touched perceives
 * who touched it, where, at strength 1 — whoever it is, unless its config switches that kind off. Nothing reports a
 * touch of itself, as in Unreal: a game, a script or Java does ({@code Report Touch Event}).
 *
 * <p>Whom it takes is decided body to body ({@link Teams#attitude}), as sight and hearing here; Unreal compares the two
 * team ids.
 */
public final class TouchSense extends AISense {

    public static final String ID = "es:touch";

    private final List<TouchEvent> events = new ArrayList<>();

    @Override
    public String id() {
        return ID;
    }

    /** A touch to perceive at the next tick — Unreal's {@code RegisterEvent}. */
    public void registerEvent(TouchEvent event) {
        if (event.touchReceiver() == null || event.otherActor() == null) {
            return;
        }
        events.add(event);
        requestImmediateUpdate();
    }

    @Override
    protected float update() {
        List<TouchEvent> touches = new ArrayList<>(events);
        events.clear();
        for (TouchEvent touch : touches) {
            AIPerceptionComponent perception = AIPerceptionComponent.of(touch.touchReceiver());
            PerceptionListener listener = perception == null ? null : system.listener(perception);
            TouchSenseConfig config = listener == null ? null : listener.config(ID, TouchSenseConfig.class);
            if (config == null
                    || !listener.hasSense(ID)
                    || touch.otherActor().isRemoved()
                    || !Teams.detects(
                            Teams.attitude(listener.body(), touch.otherActor()),
                            config.detectEnemies,
                            config.detectNeutrals,
                            config.detectFriendlies)) {
                continue;
            }
            system.registerStimulus(
                    listener, touch.otherActor(), AIStimulus.sensed(this, 1f, touch.location(), touch.location(), ""));
        }
        return SUSPEND;
    }
}
