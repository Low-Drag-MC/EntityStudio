package com.lowdragmc.entitystudio.runtime.combat;

import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.ICancellableEvent;

/**
 * <b>A hit the steering client reported, borne out on the server</b> (doc 32 §10), on the NeoForge bus — Unreal's
 * {@code AGameplayAbilityTargetActor::OnReplicatedTargetDataReceived} ({@code GameplayAbilityTargetActor.cpp:143-146}),
 * the server's say over a client's target data before it is used ({@code AbilityTask_WaitTargetData.cpp:240}).
 *
 * <p>Posted on the server only, for a report that passed the window's own checks — in reach, the body is there, in
 * sight ({@link AttackWindow#admit}) — and before the window's ledger: {@link #hit()} is the hit it would land,
 * marked {@link Hit#reported()}. <b>Cancel it to refuse the report</b> — a check of an addon's own, an anti-cheat's.
 * A report the ledger then turns away (the server's own sweep struck that body already) is posted all the same; one
 * to a window already at its cap of hits is not.
 *
 * <p>⚠️ A listener that throws is logged and does not refuse: the bus's own rule for every event this framework
 * posts ({@code BodyEvents.post}). A check that must hold cancels; it does not throw.
 */
public final class AttackReportEvent extends Event implements ICancellableEvent {

    private final AttackWindow window;
    private final Hit hit;

    public AttackReportEvent(AttackWindow window, Hit hit) {
        this.window = window;
        this.hit = hit;
    }

    /** The server's copy of the window the report is about. */
    public AttackWindow window() {
        return window;
    }

    /** The hit the report would land: the server's bodies, the client's point. */
    public Hit hit() {
        return hit;
    }
}
