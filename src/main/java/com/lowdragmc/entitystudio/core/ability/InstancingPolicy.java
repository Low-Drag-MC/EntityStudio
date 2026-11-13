package com.lowdragmc.entitystudio.core.ability;

/**
 * What an ability runs on, and for how long it lives — Unreal's {@code EGameplayAbilityInstancingPolicy}. Its third
 * value, {@code NonInstanced}, was deprecated in 5.5 and is turned into {@link #INSTANCED_PER_ACTOR} by Unreal itself
 * ({@code GetInstancingPolicy}), so it is not offered.
 */
public enum InstancingPolicy {
    /**
     * One instance for the grant, made as it is granted and used by every activation: one runs at a time, and what
     * it keeps — a graph's variables, a Java ability's fields — is still there the next time it starts ("State is
     * saved between activations"). Starting it while it runs is refused, unless it retriggers.
     */
    INSTANCED_PER_ACTOR,
    /**
     * A new instance for every activation: several may run at once, and each starts from its defaults ("no state is
     * saved between execution"). Unreal's default.
     */
    INSTANCED_PER_EXECUTION
}
