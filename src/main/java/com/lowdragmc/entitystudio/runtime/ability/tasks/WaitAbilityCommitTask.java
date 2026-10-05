package com.lowdragmc.entitystudio.runtime.ability.tasks;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptDelegate;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilityTask;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Waits for this body to commit an ability</b> — Unreal's {@code UAbilityTask_WaitAbilityCommit}
 * ({@code AbilityTask_WaitAbilityCommit.cpp}): any ability of the body's, this one included — a whole Commit Ability
 * once it went through, or a Commit Ability Cost / Cooldown that asked to tell, told before it checks and so even when
 * the body could not pay ({@code AbilitySystemComponent.onAbilityCommitted}).
 *
 * <p>Unreal's filters ({@code :52-81}): its asset tags — With Tag and Without Tag — then Query when one is written;
 * unlike Wait Ability Activate, an ability with triggers is heard. Told only while this ability runs; with Trigger Once
 * (Unreal's default) it ends at the first that passes, told or not.
 */
@ScriptClass(category = "es_ability_task")
public final class WaitAbilityCommitTask implements AbilityTask {

    /**
     * What {@link #onCommit} hands over — Unreal's {@code FWaitAbilityCommitDelegate}.
     *
     * @param activatedAbility the run that committed
     */
    @ScriptStruct
    @ScriptClass(category = "es_ability_task")
    public record Committed(@ScriptProperty AbilityActivation activatedAbility) {
    }

    /** An ability committed. */
    @ScriptDelegate
    public final MulticastDelegate<Committed> onCommit = new MulticastDelegate<>();

    private final AbilityActivation run;
    private final GameplayTag withTag;
    private final GameplayTag withoutTag;
    private final GameplayTagQuery query;
    private final boolean triggerOnce;
    @Nullable
    private Runnable listening;
    private boolean answered;

    private WaitAbilityCommitTask(AbilityActivation run, @Nullable GameplayTag withTag, @Nullable GameplayTag withoutTag,
                                  @Nullable GameplayTagQuery query, boolean triggerOnce) {
        this.run = run;
        this.withTag = withTag == null ? GameplayTag.NONE : withTag;
        this.withoutTag = withoutTag == null ? GameplayTag.NONE : withoutTag;
        this.query = query == null ? GameplayTagQuery.EMPTY : query;
        this.triggerOnce = triggerOnce;
    }

    /**
     * Waits for an ability carrying a tag, and not another, to commit — Unreal's {@code WaitForAbilityCommit}.
     *
     * @param owningAbility the ability it waits in
     * @param withTag       one of its asset tags must be this, or under it; none, any
     * @param withoutTag    and none may be this, or under it; none, nothing is ruled out
     * @param triggerOnce   stop after the first
     * @return the task
     */
    @ScriptCallable(displayName = "Wait For New Ability Commit")
    public static WaitAbilityCommitTask waitForAbilityCommit(@ScriptPin(hidden = true) AbilityActivation owningAbility,
                                                             @Nullable GameplayTag withTag,
                                                             @Nullable GameplayTag withoutTag,
                                                             @ScriptPin(defaultValue = "true") boolean triggerOnce) {
        return new WaitAbilityCommitTask(owningAbility, withTag, withoutTag, null, triggerOnce);
    }

    /**
     * Waits for an ability whose asset tags match a query to commit — Unreal's {@code WaitForAbilityCommit_Query}.
     *
     * @param owningAbility the ability it waits in
     * @param query         what its asset tags must match
     * @param triggerOnce   stop after the first
     * @return the task
     */
    @ScriptCallable(displayName = "Wait For New Ability Commit Query")
    public static WaitAbilityCommitTask waitForAbilityCommitQuery(@ScriptPin(hidden = true) AbilityActivation owningAbility,
                                                                  @Nullable GameplayTagQuery query,
                                                                  @ScriptPin(defaultValue = "true") boolean triggerOnce) {
        return new WaitAbilityCommitTask(owningAbility, null, null, query, triggerOnce);
    }

    @Override
    public void activate() {
        listening = run.system().onAbilityCommitted(this::committed);
    }

    /**
     * Unreal's {@code OnAbilityCommit}: filtered, broadcast while this ability runs, then {@code EndTask} when only once —
     * and once is once, as {@code Wait Gameplay Event}'s is.
     */
    private void committed(AbilityActivation committed) {
        if (answered && triggerOnce) {
            return;
        }
        GameplayTagContainer tags = committed.spec().def().settings().assetTags();
        if ((!withTag.isNone() && !tags.hasTag(withTag)) || (!withoutTag.isNone() && tags.hasTag(withoutTag))) {
            return;
        }
        if (!query.isEmpty() && !query.matches(tags)) {
            return;
        }
        answered = true;
        if (run.shouldBroadcastTaskDelegates()) {
            onCommit.broadcast(new Committed(committed));
        }
        if (triggerOnce) {
            run.endTask(this);
        }
    }

    @Override
    public void cancel() {
        if (listening != null) {
            listening.run();
            listening = null;
        }
    }
}
