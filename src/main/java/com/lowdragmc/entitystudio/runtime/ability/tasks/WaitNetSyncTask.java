package com.lowdragmc.entitystudio.runtime.ability.tasks;

import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import com.lowdragmc.entitystudio.runtime.ability.GenericReplicatedEvent;
import com.lowdragmc.entitystudio.runtime.ability.ScopedPredictionWindow;
import net.minecraft.util.StringRepresentable;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>Waits until the client's run and the server's have both reached this point</b> — Unreal's
 * {@code UAbilityTask_NetworkSyncPoint} ({@code AbilityTask_NetworkSyncPoint.cpp:14-88}). Each side signals the other
 * as the sync type says, and waits for the other's signal as it says; where there is nobody to wait for — a body the
 * server steers itself, a run that is not predicted — it goes on at once.
 *
 * <p>⚠️ The owner's client signals under a new key of its own, and when only the server waits it goes on inside that
 * window — so what it does next is predicted, and the server does the same under the same key when the signal
 * arrives.
 */
public final class WaitNetSyncTask implements AbilityTask {

    /** Who waits for whom — Unreal's {@code EAbilityTaskNetSyncType}. */
    public enum SyncType implements StringRepresentable {
        /** Each side waits for the other's signal. */
        BOTH_WAIT("both_wait"),
        /** The server waits for the client's; the client goes on. */
        ONLY_SERVER_WAIT("only_server_wait"),
        /** The client waits for the server's; the server goes on. */
        ONLY_CLIENT_WAIT("only_client_wait");

        private final String name;

        SyncType(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }

    private final AbilityActivation run;
    private final SyncType type;
    private final Runnable onSync;
    private final List<Runnable> unbind = new ArrayList<>(1);
    @Nullable
    private GenericReplicatedEvent listening;
    private boolean waitingOnPlayer;
    private boolean done;

    public WaitNetSyncTask(AbilityActivation run, SyncType type, Runnable onSync) {
        this.run = run;
        this.type = type == null ? SyncType.BOTH_WAIT : type;
        this.onSync = onSync;
    }

    @Override
    public void activate() {
        AbilitySystemComponent system = run.system();
        int handle = run.spec().handle();
        // ⚠️ A new key only when the client sends one: Unreal opens it for Only Client Wait too, sends nothing under
        // it, and whatever the sync then predicts is never answered — so never taken back
        boolean sends = run.isPredictingClient() && type != SyncType.ONLY_CLIENT_WAIT;
        try (ScopedPredictionWindow ignored = ScopedPredictionWindow.client(system, sends)) {
            if (run.isPredictingClient()) {
                if (type != SyncType.ONLY_SERVER_WAIT) {
                    listening = GenericReplicatedEvent.GENERIC_SIGNAL_FROM_SERVER;
                }
                if (type != SyncType.ONLY_CLIENT_WAIT) {
                    system.sendServerSetReplicatedEvent(GenericReplicatedEvent.GENERIC_SIGNAL_FROM_CLIENT, handle,
                            run.activationKey(), system.scopedPredictionKey());
                }
            } else if (run.isForRemoteClient()) {
                if (type != SyncType.ONLY_CLIENT_WAIT) {
                    listening = GenericReplicatedEvent.GENERIC_SIGNAL_FROM_CLIENT;
                }
                if (type != SyncType.ONLY_SERVER_WAIT) {
                    system.sendClientSetReplicatedEvent(GenericReplicatedEvent.GENERIC_SIGNAL_FROM_SERVER, handle,
                            run.activationKey());
                }
            }
            if (listening == null) {
                syncFinished();   // "We aren't waiting for a replicated event, so the sync is complete."
                return;
            }
            var registration = system.callOrAddReplicatedDelegate(listening, handle, run.activationKey(),
                    this::onSignal);
            if (!registration.calledNow()) {
                unbind.add(registration.remove());
                waitingOnPlayer = true;
                run.notifyTaskWaitingOnPlayerData();
            }
        }
    }

    private void onSignal() {
        if (listening != null) {
            run.system().consumeGenericReplicatedEvent(listening, run.spec().handle(), run.activationKey());
        }
        syncFinished();
    }

    private void syncFinished() {
        if (done) {
            return;
        }
        done = true;
        cancel();
        onSync.run();
        run.endTask(this);
    }

    @Override
    public void cancel() {
        unbind.forEach(Runnable::run);
        unbind.clear();
        waitingOnPlayer = false;
    }

    @Override
    public boolean isWaitingOnRemotePlayerData() {
        return waitingOnPlayer;
    }
}
