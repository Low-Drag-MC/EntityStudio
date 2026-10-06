package com.lowdragmc.entitystudio.core.ability;

/**
 * <b>The ability system's cheats</b> — Unreal's {@code AbilitySystem.IgnoreCooldowns}, {@code AbilitySystem.IgnoreCosts}
 * and {@code AbilitySystem.GlobalAbilityScale} ({@code AbilitySystemGlobals.cpp:34-42}): switches for testing and
 * iterating, never for play. Process-wide, as Unreal's are.
 *
 * <p>⚠️ Set by the server's {@code /es ability} commands and sent to every client as they change and as a player joins
 * (doc 33 §37.13), where Unreal's live in each process's own console: a client asks its own gate before it predicts, and
 * one that had not been told would refuse what the server allows — and ours have no console to be told at.
 */
public final class AbilitySystemCheats {

    /**
     * Cooldowns neither stop an ability starting nor are asked of its commit — Unreal's {@code ShouldIgnoreCooldowns}
     * ({@code AbilitySystemGlobals.cpp:677-680}). ⚠️ As Unreal's, a commit still starts the cooldown
     * ({@code GameplayAbility.cpp:600, 684-689}); committing the cooldown alone starts none ({@code :611-616}).
     */
    public static volatile boolean ignoreCooldowns;

    /**
     * Costs neither stop an ability starting nor are asked of its commit — {@code ShouldIgnoreCosts} ({@code :682-685}).
     * ⚠️ As Unreal's, a commit still pays it; committing the cost alone pays nothing ({@code GameplayAbility.cpp:631-636}).
     */
    public static volatile boolean ignoreCosts;

    /**
     * What the montages ability tasks play are sped up by, and their waits shortened by — {@code AbilitySystemGlobalScaler},
     * 1 by default; read as each task is made, as Unreal's is.
     */
    public static volatile float globalAbilityScale = 1f;

    private AbilitySystemCheats() {
    }

    /** A montage's play rate, scaled — Unreal's {@code NonShipping_ApplyGlobalAbilityScaler_Rate} ({@code :735-740}). */
    public static float scaleRate(float rate) {
        return rate * globalAbilityScale;
    }

    /**
     * A wait's length, scaled — {@code NonShipping_ApplyGlobalAbilityScaler_Duration} ({@code :742-750}): only by a scale
     * above 0, which a length is divided by.
     */
    public static float scaleDuration(float duration) {
        float scale = globalAbilityScale;
        return scale > 0f ? duration / scale : duration;
    }
}
