package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.ability.PredictionKey;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * <b>What one run of an ability has been sent by the other side</b> — Unreal's
 * {@code FAbilityReplicatedDataCache} ({@code GameplayAbilityTypes.h:489–543}): the target data a client
 * aimed at, whether it confirmed or cancelled, and the twelve generic signals, each with whoever is
 * waiting on it.
 *
 * <p>⚠️⚠️ <b>Written first, then told</b> — the reason this is a cache and not only a set of listeners.
 * The client's message can arrive before the server's run has reached the node that waits on it; the
 * data is kept here, and a task that registers late replays it ({@code callReplicatedTargetDataDelegatesIfSet}).
 *
 * <p>One per grant and activation key, held by the {@link AbilitySystemComponent} and dropped when that
 * run ends.
 */
public final class AbilityReplicatedDataCache {

    /** One generic signal: whether it has come, what it carried, and who waits on it. */
    public static final class ReplicatedEvent {
        boolean triggered;
        final Vector3f vectorPayload = new Vector3f();
        final List<Runnable> listeners = new ArrayList<>(0);

        public boolean triggered() {
            return triggered;
        }

        public Vector3f vectorPayload() {
            return new Vector3f(vectorPayload);
        }
    }

    TargetDataHandle targetData = TargetDataHandle.EMPTY;
    GameplayTag applicationTag = GameplayTag.NONE;
    boolean targetConfirmed;
    boolean targetCancelled;
    final ReplicatedEvent[] genericEvents = new ReplicatedEvent[GenericReplicatedEvent.values().length];
    /** The key the last of it was sent under — what a late replay installs as the window's. */
    PredictionKey predictionKey = PredictionKey.NONE;
    final List<BiConsumer<TargetDataHandle, GameplayTag>> targetSetListeners = new ArrayList<>(0);
    final List<Runnable> targetCancelledListeners = new ArrayList<>(0);

    AbilityReplicatedDataCache() {
        for (int i = 0; i < genericEvents.length; i++) {
            genericEvents[i] = new ReplicatedEvent();
        }
    }

    public TargetDataHandle targetData() {
        return targetData;
    }

    public GameplayTag applicationTag() {
        return applicationTag;
    }

    public boolean targetConfirmed() {
        return targetConfirmed;
    }

    public boolean targetCancelled() {
        return targetCancelled;
    }

    public PredictionKey predictionKey() {
        return predictionKey;
    }

    public ReplicatedEvent event(GenericReplicatedEvent type) {
        return genericEvents[type.ordinal()];
    }

    /** Unreal's {@code Reset}: what was sent is forgotten, whoever waits keeps waiting. */
    void reset() {
        targetConfirmed = false;
        targetCancelled = false;
        targetData = TargetDataHandle.EMPTY;
        applicationTag = GameplayTag.NONE;
        predictionKey = PredictionKey.NONE;
        for (ReplicatedEvent event : genericEvents) {
            event.triggered = false;
            event.vectorPayload.zero();
        }
    }

    /** Unreal's {@code ResetAll}: and the waiting too. */
    void resetAll() {
        reset();
        targetSetListeners.clear();
        targetCancelledListeners.clear();
        for (ReplicatedEvent event : genericEvents) {
            event.listeners.clear();
        }
    }

    /** How many are waiting on anything here — the leak reading, as the ability system's listener counts. */
    public int listenerCount() {
        int count = targetSetListeners.size() + targetCancelledListeners.size();
        for (ReplicatedEvent event : genericEvents) {
            count += event.listeners.size();
        }
        return count;
    }
}
