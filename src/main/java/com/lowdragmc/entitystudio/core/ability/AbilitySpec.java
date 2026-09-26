package com.lowdragmc.entitystudio.core.ability;

/**
 * <b>One ability, as granted to one body</b> — Unreal's {@code FGameplayAbilitySpec}
 * ({@code GameplayAbilitySpec.h:168}).
 *
 * <p>The distinction this exists to make: {@link AbilityDef} is the asset, shared by every body that
 * has it; this is that body's copy of the mutable part. Two characters with the same fireball have
 * one def and two specs, and it is the spec that remembers whose it is, what level it was granted
 * at, and whether it is running right now.
 *
 * <p>⚠️ The <b>handle</b> is the identity everything else uses. A def's id would not do: a body can
 * legitimately be granted the same ability twice (a weapon and a trinket both granting it), and
 * revoking one of them must not take the other's away — which is the same reason an aggregator
 * removes modifiers by source rather than by value.
 *
 * <p>M1 carries what M1 can use. Unreal's spec also holds the active instances, the input id, the
 * predicted activation state and the "should be active but is not yet" flag; those arrive with the
 * machinery that reads them (doc 33 §6.1b, M4).
 */
public final class AbilitySpec {

    private final int handle;
    private final AbilityDef def;
    private int level;
    private boolean active;

    public AbilitySpec(int handle, AbilityDef def, int level) {
        this.handle = handle;
        this.def = def;
        this.level = Math.max(1, level);
    }

    /** What everything else names this grant by — see the class note. */
    public int handle() {
        return handle;
    }

    public AbilityDef def() {
        return def;
    }

    /**
     * What it was granted at. ⚠️ Nothing reads it yet: it is the input to the scalable magnitudes
     * that arrive in M2, and carrying it from the start is cheaper than adding it to a wire later.
     */
    public int level() {
        return level;
    }

    /** What the owner's client is told when the server's grant changes level — Unreal's spec {@code Level}. */
    public void setLevel(int level) {
        this.level = Math.max(1, level);
    }

    /** Whether it is running right now — between activation and the body ending it. */
    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    @Override
    public String toString() {
        return "AbilitySpec{" + def.id() + " #" + handle + (active ? " active" : "") + "}";
    }
}
