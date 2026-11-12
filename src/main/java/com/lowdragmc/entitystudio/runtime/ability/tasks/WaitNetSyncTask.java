package com.lowdragmc.entitystudio.runtime.ability.tasks;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import com.lowdragmc.entitystudio.runtime.ability.GenericReplicatedEvent;
import com.lowdragmc.entitystudio.runtime.ability.ScopedPredictionWindow;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.StringRepresentable;
import org.jetbrains.annotations.Nullable;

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
@ScriptClass(category = "es_ability_task")
public final class WaitNetSyncTask implements AbilityTask {

    /** Both runs reached the point — or there was nobody to wait for. */
    @ScriptDelegate
    public final MulticastDelegate<Void> onSync = new MulticastDelegate<>();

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
    private final List<Runnable> unbind = new ArrayList<>(1);

    @Nullable
    private GenericReplicatedEvent listening;

    private boolean waitingOnPlayer;
    private boolean done;

    private WaitNetSyncTask(AbilityActivation run, @Nullable SyncType type) {
        this.run = run;
        this.type = type == null ? SyncType.BOTH_WAIT : type;
    }

    /**
     * Goes on once the client's run and the server's have both reached this point — Unreal's {@code WaitNetSync}. At
     * once where there is nobody on the other side to wait for.
     *
     * @param owningAbility the ability it waits in
     * @param syncType      who waits for whom
     * @return the task
     */
    @ScriptCallable
    public static WaitNetSyncTask waitNetSync(
            @ScriptPin(hidden = true) AbilityActivation owningAbility, SyncType syncType) {
        return new WaitNetSyncTask(owningAbility, syncType);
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
                    system.sendServerSetReplicatedEvent(
                            GenericReplicatedEvent.GENERIC_SIGNAL_FROM_CLIENT,
                            handle,
                            run.activationKey(),
                            system.scopedPredictionKey());
                }
            } else if (run.isForRemoteClient()) {
                if (type != SyncType.ONLY_CLIENT_WAIT) {
                    listening = GenericReplicatedEvent.GENERIC_SIGNAL_FROM_CLIENT;
                }
                if (type != SyncType.ONLY_SERVER_WAIT) {
                    system.sendClientSetReplicatedEvent(
                            GenericReplicatedEvent.GENERIC_SIGNAL_FROM_SERVER, handle, run.activationKey());
                }
            }
            if (listening == null) {
                syncFinished(); // "We aren't waiting for a replicated event, so the sync is complete."
                return;
            }
            var registration =
                    system.callOrAddReplicatedDelegate(listening, handle, run.activationKey(), this::onSignal);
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
        if (run.shouldBroadcastTaskDelegates()) {
            onSync.broadcast(null);
        }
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
