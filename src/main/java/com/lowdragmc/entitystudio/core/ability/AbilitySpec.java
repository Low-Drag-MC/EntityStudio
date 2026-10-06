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

    // ---- what the grant puts into the effects its ability makes (doc 33 §36.1) ----

    /** See {@link #sourceObject}. */
    @org.jetbrains.annotations.Nullable
    private java.lang.ref.WeakReference<Object> sourceObject;

    /**
     * What this grant came from — Unreal's {@code SourceObject} ({@code GameplayAbilitySpec.h:209-211}): a weapon, a
     * pickup, the effect's own source when an effect granted it. Held weakly, as Unreal's is; it goes into the context of
     * every effect the ability makes ({@code MakeEffectContext}) and gives them its tags when it has any
     * ({@link com.lowdragmc.entitystudio.core.tags.GameplayTagAssetInterface}). Told to the owner's client with the grant
     * when it can cross the wire. Null for none, and once it is gone
     * ({@link com.lowdragmc.entitystudio.core.effects.EffectContext#liveSource}).
     */
    @org.jetbrains.annotations.Nullable
    public Object sourceObject() {
        return com.lowdragmc.entitystudio.core.effects.EffectContext.liveSource(sourceObject);
    }

    /**
     * Set as it is granted, or told. Unreal's is a public field a project may change afterwards; a change made here is
     * told to the owner's client once the grant is marked changed ({@code AbilitySystemComponent.markAbilitySpecDirty}).
     * ⚠️ Held weakly: something somebody else keeps alive.
     */
    public void setSourceObject(@org.jetbrains.annotations.Nullable Object source) {
        this.sourceObject = source == null ? null : new java.lang.ref.WeakReference<>(source);
    }

    /**
     * The reference {@link #sourceObject} is read through — a new one each time it is set: what how it crosses the wire
     * is kept against, written once for each, so a source removed or collected later does not change what was sent.
     */
    @org.jetbrains.annotations.Nullable
    public java.lang.ref.WeakReference<Object> sourceObjectReference() {
        return sourceObject;
    }

    private final com.lowdragmc.entitystudio.core.tags.GameplayTagContainer dynamicSpecSourceTags =
            new com.lowdragmc.entitystudio.core.tags.GameplayTagContainer();

    /**
     * Tags every effect this grant's ability makes carries as its source's — Unreal's {@code GetDynamicSpecSourceTags}
     * ({@code GameplayAbilitySpec.h:241-249}), told to the owner's client with the grant. Changed in place, as Unreal's is,
     * and then the grant is marked changed so its owner hears ({@code AbilitySystemComponent.markAbilitySpecDirty}).
     * ⚠️ Only the effects' source tags: not the ability's own tags, as no query or block reads them in Unreal either.
     */
    public com.lowdragmc.entitystudio.core.tags.GameplayTagContainer dynamicSpecSourceTags() {
        return dynamicSpecSourceTags;
    }

    private final java.util.Map<com.lowdragmc.entitystudio.core.tags.GameplayTag, Float> setByCallerTagMagnitudes =
            new java.util.LinkedHashMap<>(0);

    /**
     * The set-by-caller numbers every effect this grant's ability makes starts with — Unreal's
     * {@code SetByCallerTagMagnitudes} ({@code GameplayAbilitySpec.h:271-272}): what the effect that granted it carried,
     * or what its granter put in. Changed in place. ⚠️ Not told to the owner's client, as Unreal's is not replicated: a
     * client's prediction makes its effects without them.
     */
    public java.util.Map<com.lowdragmc.entitystudio.core.tags.GameplayTag, Float> setByCallerTagMagnitudes() {
        return setByCallerTagMagnitudes;
    }

    /**
     * <b>A grant to be given</b> — what Unreal's caller builds as an {@code FGameplayAbilitySpec} before
     * {@code GiveAbility} ({@code GameplayAbilityTypes.cpp:316-342}): everything a grant starts with, so its ability is
     * told it was given with all of it in place.
     *
     * @param ability                  the ability
     * @param level                    its level; at least 1
     * @param inputId                  the input it answers to, or {@link #NO_INPUT}
     * @param sourceObject             what it came from, or null — ⚠️ held weakly once granted, so something somebody
     *                                 else keeps alive: a body, an item, an object of a tree
     * @param dynamicSpecSourceTags    tags its effects carry as their source's
     * @param setByCallerTagMagnitudes numbers its effects start with
     * @param dynamicAbilityTriggers   triggers beyond its ability's own
     */
    public record Grant(AbilityDef ability, int level, int inputId, @org.jetbrains.annotations.Nullable Object sourceObject,
                        com.lowdragmc.entitystudio.core.tags.GameplayTagContainer dynamicSpecSourceTags,
                        java.util.Map<com.lowdragmc.entitystudio.core.tags.GameplayTag, Float> setByCallerTagMagnitudes,
                        java.util.List<AbilityTrigger> dynamicAbilityTriggers) {

        public Grant {
            level = Math.max(1, level);
            inputId = inputId < 0 ? NO_INPUT : inputId;
            dynamicSpecSourceTags = dynamicSpecSourceTags == null
                    ? new com.lowdragmc.entitystudio.core.tags.GameplayTagContainer()
                    : dynamicSpecSourceTags.copy();
            setByCallerTagMagnitudes = setByCallerTagMagnitudes == null ? java.util.Map.of()
                    : java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(setByCallerTagMagnitudes));
            dynamicAbilityTriggers = dynamicAbilityTriggers == null ? java.util.List.of()
                    : java.util.List.copyOf(dynamicAbilityTriggers);
        }

        /** {@code ability} at level 1, on no input, from nothing — Unreal's spec constructor's defaults. */
        public static Grant of(AbilityDef ability) {
            return new Grant(ability, 1, NO_INPUT, null, null, null, null);
        }

        public Grant withLevel(int newLevel) {
            return new Grant(ability, newLevel, inputId, sourceObject, dynamicSpecSourceTags, setByCallerTagMagnitudes,
                    dynamicAbilityTriggers);
        }

        public Grant withInputId(int newInputId) {
            return new Grant(ability, level, newInputId, sourceObject, dynamicSpecSourceTags, setByCallerTagMagnitudes,
                    dynamicAbilityTriggers);
        }

        public Grant withSourceObject(@org.jetbrains.annotations.Nullable Object source) {
            return new Grant(ability, level, inputId, source, dynamicSpecSourceTags, setByCallerTagMagnitudes,
                    dynamicAbilityTriggers);
        }

        public Grant withDynamicSpecSourceTags(
                @org.jetbrains.annotations.Nullable com.lowdragmc.entitystudio.core.tags.GameplayTagContainer tags) {
            return new Grant(ability, level, inputId, sourceObject, tags, setByCallerTagMagnitudes, dynamicAbilityTriggers);
        }

        public Grant withSetByCallerTagMagnitudes(@org.jetbrains.annotations.Nullable
                                                  java.util.Map<com.lowdragmc.entitystudio.core.tags.GameplayTag, Float> magnitudes) {
            return new Grant(ability, level, inputId, sourceObject, dynamicSpecSourceTags, magnitudes, dynamicAbilityTriggers);
        }

        public Grant withDynamicAbilityTriggers(@org.jetbrains.annotations.Nullable java.util.List<AbilityTrigger> triggers) {
            return new Grant(ability, level, inputId, sourceObject, dynamicSpecSourceTags, setByCallerTagMagnitudes,
                    triggers);
        }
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
