package com.lowdragmc.entitystudio.runtime.ai.perception.senses;

import com.lowdragmc.entitystudio.runtime.ai.perception.AISense;
import com.lowdragmc.entitystudio.runtime.ai.perception.AIStimulus;
import com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionListener;
import java.util.ArrayList;
import java.util.List;

/**
 * <b>Team</b> (doc 50 §6) — Unreal's {@code UAISense_Team} ({@code AISense_Team.cpp:29-55}): a body tells its team where
 * an enemy was, and every listener with this sense on the broadcaster's team, within the event's range of where the
 * broadcaster stood, perceives the enemy there — as old as the news and as strong as told, its own place the
 * broadcaster's.
 *
 * <p>Same team is the two team ids, as Unreal's (its @todo for a better comparison not taken up): two bodies on no team
 * are on the same one. Unreal reports one only from C++; here Java and a script ({@code Report Team Event}) do.
 */
public final class TeamSense extends AISense {

    public static final String ID = "es:team";

    private final List<TeamStimulusEvent> events = new ArrayList<>();

    @Override
    public String id() {
        return ID;
    }

    /** News to tell at the next tick — Unreal's {@code RegisterEvent}. */
    public void registerEvent(TeamStimulusEvent event) {
        if (event.broadcaster() == null || event.enemy() == null) {
            return;
        }
        events.add(event);
        requestImmediateUpdate();
    }

    @Override
    protected float update() {
        List<TeamStimulusEvent> told = new ArrayList<>(events);
        events.clear();
        for (PerceptionListener listener : system.listeners()) {
            if (!listener.hasSense(ID)) {
                continue;
            }
            for (TeamStimulusEvent event : told) {
                if (!listener.team().equals(event.team())
                        || event.enemy().isRemoved()
                        || event.broadcastLocation().distanceToSqr(listener.location())
                                > event.range() * event.range()) {
                    continue;
                }
                system.registerStimulus(
                        listener,
                        event.enemy(),
                        AIStimulus.sensed(
                                        this,
                                        event.strength(),
                                        event.lastKnownLocation(),
                                        event.broadcastLocation(),
                                        "")
                                .withAge(event.informationAge()));
            }
        }
        return SUSPEND;
    }
}
