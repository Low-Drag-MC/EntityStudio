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
 * <p>The active instance lives on the ability system, keyed by this handle.
 */
public final class AbilitySpec {

    /** No input — Unreal's {@code INDEX_NONE} for {@code InputID}. */
    public static final int NO_INPUT = -1;

    private final int handle;
    private final AbilityDef def;
    private final int inputId;
    private int level;
    private boolean active;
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

    /** Whether it is running right now — between activation and the body ending it. */
    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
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

    @Override
    public String toString() {
        return "AbilitySpec{" + def.id() + " #" + handle + (inputId == NO_INPUT ? "" : " input " + inputId)
                + (active ? " active" : "") + "}";
    }
}
