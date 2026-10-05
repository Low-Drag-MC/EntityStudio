package com.lowdragmc.entitystudio.core.ability;

/**
 * <b>One ability, as granted to one body</b> — Unreal's {@code FGameplayAbilitySpec}
 * ({@code GameplayAbilitySpec.h:168}).
 *
 * <p>The distinction this exists to make: {@link AbilityDef} is the asset, shared by every body that
 * has it; this is that body's copy of the mutable part. Two characters with the same fireball have
 * one def and two specs, and it is the spec that remembers whose it is, what level it was granted
 * at, which input it answers to, and whether it is running right now.
 *
 * <p>⚠️ The <b>handle</b> is the identity everything else uses. A def's id would not do: a body can
 * legitimately be granted the same ability twice (a weapon and a trinket both granting it), and
 * revoking one of them must not take the other's away — which is the same reason an aggregator
 * removes modifiers by source rather than by value.
 *
 * <p>Its instances live on the ability system, keyed by this handle: the one a Per Actor grant keeps, and the runs
 * going now.
 */
public final class AbilitySpec {

    /** No input — Unreal's {@code INDEX_NONE} for {@code InputID}. */
    public static final int NO_INPUT = -1;

    private final int handle;
    private final AbilityDef def;
    private final int inputId;
    private int level;
    private int activeCount;
    private boolean inputPressed;

    public AbilitySpec(int handle, AbilityDef def, int level) {
        this(handle, def, level, NO_INPUT);
    }

    public AbilitySpec(int handle, AbilityDef def, int level, int inputId) {
        this.handle = handle;
        this.def = def;
        this.level = Math.max(1, level);
        this.inputId = inputId < 0 ? NO_INPUT : inputId;
    }

    /** What everything else names this grant by — see the class note. */
    public int handle() {
        return handle;
    }

    public AbilityDef def() {
        return def;
    }

    /** What it was granted at — the level every scalable magnitude of its costs and effects reads. */
    public int level() {
        return level;
    }

    /** What the owner's client is told when the server's grant changes level — Unreal's spec {@code Level}. */
    public void setLevel(int level) {
        this.level = Math.max(1, level);
    }

    /**
     * Which input it answers to — Unreal's {@code InputID} ({@code GameplayAbilitySpec.h:205-207}): a press of it
     * starts the ability, or tells the running one. {@link #NO_INPUT} for none. Chosen when it is granted, and told
     * to the owner's client with the grant.
     */
    public int inputId() {
        return inputId;
    }

    /**
     * Whether its input is held right now — Unreal's {@code InputPressed}, which each side keeps for itself and
     * never sends ({@code GameplayAbilitySpec.h:217-219}).
     */
    public boolean isInputPressed() {
        return inputPressed;
    }

    public void setInputPressed(boolean pressed) {
        this.inputPressed = pressed;
    }

    /**
     * Whether any activation of it is running right now — Unreal's {@code IsActive}, {@code ActiveCount > 0}
     * ({@code GameplayAbilitySpec.h}).
     */
    public boolean isActive() {
        return activeCount > 0;
    }

    /**
     * How many of its activations are running — Unreal's {@code ActiveCount}: never more than one for a Per Actor
     * ability, any number for a Per Execution one.
     */
    public int activeCount() {
        return activeCount;
    }

    /** One more activation running — Unreal's {@code ActiveCount++} in {@code PreActivate}. */
    public void addActive() {
        activeCount++;
    }

    /** One fewer — Unreal's {@code ActiveCount--} in {@code NotifyAbilityEnded}, which never goes below zero. */
    public void removeActive() {
        if (activeCount > 0) {
            activeCount--;
        }
    }

    /** See {@link #dynamicAbilityTriggers}. */
    private java.util.List<AbilityTrigger> dynamicAbilityTriggers = java.util.List.of();

    /**
     * The triggers this grant has beyond its ability's own — Unreal's {@code DynamicAbilityTriggers}
     * ({@code GameplayAbilitySpec.h}): what one body's grant answers that the asset does not, registered with the asset's
     * as it is given ({@code AbilitySystemComponent_Abilities.cpp:577-578}) and told to the owner's client with the
     * grant. Empty for none.
     */
    public java.util.List<AbilityTrigger> dynamicAbilityTriggers() {
        return dynamicAbilityTriggers;
    }

    /** Set as it is granted — the grant's are read from then on, as Unreal registers them only as it is given. */
    public void setDynamicAbilityTriggers(@org.jetbrains.annotations.Nullable java.util.List<AbilityTrigger> triggers) {
        this.dynamicAbilityTriggers = triggers == null ? java.util.List.of() : java.util.List.copyOf(triggers);
    }

    /**
     * Every trigger of this grant — its ability's, then its own ({@link #dynamicAbilityTriggers}): what Unreal registers
     * both of ({@code RegisterAbilityTriggers}, {@code AbilitySystemComponent_Abilities.cpp:577-578}).
     */
    public java.util.List<AbilityTrigger> triggers() {
        java.util.List<AbilityTrigger> own = def.settings().triggers();
        if (dynamicAbilityTriggers.isEmpty()) {
            return own;
        }
        java.util.List<AbilityTrigger> all = new java.util.ArrayList<>(own.size() + dynamicAbilityTriggers.size());
        all.addAll(own);
        all.addAll(dynamicAbilityTriggers);
        return all;
    }

    /**
     * Whether anything triggers this grant — Unreal's {@code IsTriggered} ({@code GameplayAbility.cpp:1930-1941}): its
     * ability's triggers or its own, whether or not a trigger is what started a given run.
     */
    public boolean isTriggered() {
        return def.settings().hasTriggers() || !dynamicAbilityTriggers.isEmpty();
    }

    private int gameplayEffectHandle;
    private boolean removeAfterActivation;

    /**
     * The active effect that granted it, or {@code 0} — Unreal's {@code GameplayEffectHandle}
     * ({@code GameplayAbilitySpec.h}): what a Grant Abilities component finds its own grants by, and takes back.
     */
    public int gameplayEffectHandle() {
        return gameplayEffectHandle;
    }

    public void setGameplayEffectHandle(int handle) {
        this.gameplayEffectHandle = handle;
    }

    /**
     * Whether the grant goes as soon as it stops running — Unreal's {@code RemoveAfterActivation}: what Give Ability
     * And Activate Once grants, and what an effect's removal policy of "remove on end" leaves on one still running.
     * A grant waiting to go is not started again.
     */
    public boolean removeAfterActivation() {
        return removeAfterActivation;
    }

    public void setRemoveAfterActivation(boolean remove) {
        this.removeAfterActivation = remove;
    }

    private boolean pendingRemove;

    /**
     * Whether the grant is being taken away right now — Unreal's {@code PendingRemove}: its runs are ending and it is
     * about to go. Nothing starts it, and a run ending on the way out does not take it away a second time.
     */
    public boolean isPendingRemove() {
        return pendingRemove;
    }

    public void setPendingRemove(boolean pending) {
        this.pendingRemove = pending;
    }

    private int activating;
    private boolean removedOnceActivated;

    /**
     * Whether a run of it is being activated right now: from the start of its setting up (its owned tags and its cancel
     * and block sets going on, before it is counted — {@link #isActive} — and nothing ends or cancels it) until its
     * {@code On Activate} has returned. A revoke made meanwhile waits for that ({@link #isRemovedOnceActivated}), as
     * Unreal's waits for its ability list lock.
     *
     * <p>⚠️ Unreal's lock starts earlier — at the top of {@code InternalTryActivateAbility}
     * ({@code AbilitySystemComponent_Abilities.cpp:1723-1724}), around the event question, the gates and a retrigger's
     * end too — and covers every grant of the body. A revoke made in those (a retriggered run's On End taking its own
     * grant away) goes at once here, and the run that would have begun is refused; Unreal begins it and ends it as the
     * lock is let go.
     */
    public boolean isActivating() {
        return activating > 0;
    }

    /** A run of it began being activated. */
    public void beginActivation() {
        activating++;
    }

    /** And its activation is through — begun and its On Activate returned, or given up on. */
    public void endActivation() {
        if (activating > 0) {
            activating--;
        }
    }

    /**
     * Whether it goes once the activations of it are through — a revoke made during one: Unreal's
     * {@code AbilityPendingRemoves}, what a {@code ClearAbility} inside the ability list lock leaves for the lock's end.
     */
    public boolean isRemovedOnceActivated() {
        return removedOnceActivated;
    }

    public void setRemovedOnceActivated(boolean removed) {
        this.removedOnceActivated = removed;
    }

    @Override
    public String toString() {
        return "AbilitySpec{" + def.id() + " #" + handle + (inputId == NO_INPUT ? "" : " input " + inputId)
                + (activeCount == 0 ? "" : activeCount == 1 ? " active" : " active x" + activeCount) + "}";
    }
}
