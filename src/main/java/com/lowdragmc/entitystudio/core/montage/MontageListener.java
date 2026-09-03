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
     */
    default void onMontageEnded(Montage montage, int instanceId, boolean interrupted) {
    }

    /** A section boundary was crossed or jumped to; {@code looped} when it re-entered itself. */
    default void onMontageSectionChanged(MontageInstance instance, String section, boolean looped) {
    }

    /** A native branching-point window opened — see {@code es:montage_notify_window}. */
    default void onMontageNotifyBegin(int instanceId, String notifyName, NotifyFire fire) {
    }

    default void onMontageNotifyEnd(int instanceId, String notifyName, NotifyFire fire) {
    }
}
