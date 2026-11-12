package com.lowdragmc.entitystudio.runtime.ai.perception.senses;

import com.lowdragmc.entitystudio.runtime.ai.perception.AIPerceptionComponent;
import com.lowdragmc.entitystudio.runtime.ai.perception.AISense;
import com.lowdragmc.entitystudio.runtime.ai.perception.AIStimulus;
import com.lowdragmc.entitystudio.runtime.ai.perception.PerceptionListener;
import java.util.ArrayList;
import java.util.List;

/**
 * <b>Damage</b> (doc 50 §6) — Unreal's {@code UAISense_Damage} ({@code AISense_Damage.cpp:57-108}): a body hurt
 * perceives who hurt it, whatever the distance, whoever they are — no range, no affiliation, as Unreal's. The stimulus's
 * source is who did it, its strength the damage, its place where it came from, and the receiver's place where it
 * landed.
 *
 * <p>Unreal's engine never reports damage to it — a game calls {@code ReportDamageEvent}. Here the server reports every
 * hurt that got through to a body with a perception ({@code PerceptionEvents}, {@code perception.reportDamage}, doc 50
 * §6.3), and a script or Java may report its own.
 */
public final class DamageSense extends AISense {

    public static final String ID = "es:damage";

    private final List<DamageEvent> events = new ArrayList<>();

    @Override
    public String id() {
        return ID;
    }

    /** A hurt to perceive at the next tick — Unreal's {@code RegisterEvent}. Dropped when nobody did it. */
    public void registerEvent(DamageEvent event) {
        if (event.instigator() == null || event.damagedActor() == null) {
            return;
        }
        events.add(event);
        requestImmediateUpdate();
    }

    @Override
    protected float update() {
        List<DamageEvent> hurts = new ArrayList<>(events);
        events.clear();
        for (DamageEvent hurt : hurts) {
            AIPerceptionComponent perception = AIPerceptionComponent.of(hurt.damagedActor());
            PerceptionListener listener = perception == null ? null : system.listener(perception);
            if (listener == null || !listener.hasSense(ID) || hurt.instigator().isRemoved()) {
                continue;
            }
            system.registerStimulus(
                    listener,
                    hurt.instigator(),
                    AIStimulus.sensed(
                            this, hurt.amount(), hurt.resolvedLocation(), hurt.resolvedHitLocation(), hurt.tag()));
        }
        return SUSPEND;
    }
}
