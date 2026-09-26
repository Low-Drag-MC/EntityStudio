package com.lowdragmc.entitystudio.runtime.ability.tasks;

import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Waits for the server to confirm this run</b> — Unreal's {@code UAbilityTask_WaitConfirm}
 * ({@code AbilityTask_WaitConfirm.cpp}): on a client still predicting, until the server says yes
 * ({@code ClientActivateAbilitySucceed}); anywhere else — the server's own run, one already confirmed —
 * at once.
 *
 * <p>⚠️ A refusal never reaches it: a rejected run is ended, and its tasks with it.
 */
public final class WaitConfirmTask implements AbilityTask {

    private final AbilityActivation run;
    private final Runnable onConfirm;
    @Nullable
    private Runnable unbind;
    private boolean done;

    public WaitConfirmTask(AbilityActivation run, Runnable onConfirm) {
        this.run = run;
        this.onConfirm = onConfirm;
    }

    @Override
    public void activate() {
        if (run.mode() == AbilityActivation.ActivationMode.PREDICTING) {
            unbind = run.onConfirm(this::confirmed);
        } else {
            // "We have already been confirmed, just call the OnConfirm callback"
            confirmed();
        }
    }

    private void confirmed() {
        if (!done) {
            done = true;
            onConfirm.run();
            run.endTask(this);   // Unreal's EndTask: "Kill us so we don't keep getting broadcast messages"
        }
    }

    @Override
    public void cancel() {
        if (unbind != null) {
            unbind.run();
            unbind = null;
        }
    }
}
