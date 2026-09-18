package com.lowdragmc.entitystudio.core.montage;

import com.lowdragmc.entitystudio.core.notify.NotifyFire;

/**
 * What a {@link MontagePlayer} tells the outside world — Unreal's four montage delegates
 * ({@code OnMontageStarted / BlendingOut / BlendedIn / Ended}), the section-changed one, and the
 * pair {@code UAnimNotify_PlayMontageNotifyWindow} broadcasts ({@code OnPlayMontageNotifyBegin/End}).
 *
 * <p>Every method has a default so a listener implements only what it wants. Except for
 * {@link #onMontageStarted}, which Unreal broadcasts on the spot, all of these are queued during
 * {@link MontagePlayer#advance} and delivered after every instance has advanced, in the order
 * blending-out → blended-in → section-changed → ended ({@code TriggerQueuedMontageEvents},
 * {@code AnimInstance.cpp:2576}) — so a listener never sees an instance mid-step.
 */
public interface MontageListener {

    default void onMontageStarted(MontageInstance instance) {
    }

    /** Queued by the first {@code stop}; not again when a later stop only shortens the blend. */
    default void onMontageBlendingOut(MontageInstance instance, boolean interrupted) {
    }

    /** The blend-in arrived at full weight. */
    default void onMontageBlendedIn(MontageInstance instance) {
    }

    /**
     * The instance is gone. Carries the id rather than the instance because by the time this is
     * delivered the instance has been terminated and removed.
     *
     * <p>⚠️ And carries {@code assetRef} for the same reason: it is the montage's identity everywhere
     * else — it is what replication sends and what a Play Montage pin holds — and a listener that
     * wanted to know <i>which</i> montage ended could otherwise only compare the display name, which
     * two montages in different folders can share.
     */
    default void onMontageEnded(Montage montage, String assetRef, int instanceId, boolean interrupted) {
    }

    /** A section boundary was crossed or jumped to; {@code looped} when it re-entered itself. */
    default void onMontageSectionChanged(MontageInstance instance, String section, boolean looped) {
    }

    /**
     * The rate a running instance plays at was changed.
     *
     * <p>⚠️⚠️ <b>Unreal has no such delegate</b>, and that is not an oversight to copy:
     * {@code Montage_SetPlayRate} tells nobody, and Mover's root-motion move goes on carrying the
     * body at the rate it was made with ({@code FMoverAnimMontageState.PlayRate} is written once, at
     * {@code PlayMoverMontage}). A body that slowed its animation down and kept travelling at full
     * speed is the same class of fault as a section jump the travel did not follow.
     *
     * <p>We need it because that travel is re-derived from the asset rather than consumed from the
     * pose: <b>every</b> mutation of what the playhead will do has to reach it, and
     * {@link #onMontageSectionChanged} was the only other one there is.
     *
     * <p>⚠️ Broadcast <b>on the spot</b> like {@link #onMontageStarted}, not queued: it is a change
     * somebody made, not something discovered while advancing, so there is no step for it to be
     * delivered at the end of.
     */
    default void onMontagePlayRateChanged(MontageInstance instance, float playRate) {
    }

    /** A native branching-point window opened — see {@code es:montage_notify_window}. */
    default void onMontageNotifyBegin(int instanceId, String notifyName, NotifyFire fire) {
    }

    default void onMontageNotifyEnd(int instanceId, String notifyName, NotifyFire fire) {
    }
}
