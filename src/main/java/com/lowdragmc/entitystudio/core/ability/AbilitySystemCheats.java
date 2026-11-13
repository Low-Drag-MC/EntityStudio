package com.lowdragmc.entitystudio.core.ability;

/**
 * The ability system's cheats — Unreal's {@code AbilitySystem.IgnoreCooldowns}, {@code AbilitySystem.IgnoreCosts}
 * and {@code AbilitySystem.GlobalAbilityScale} console variables: for testing, never for play. Process-wide, as
 * Unreal's are.
 *
 * <p>Differs: set by the server's {@code /es ability} commands and sent to every client as they change and as a player
 * joins (doc 33 §37.13), where Unreal's live in each process's console. A client asks its own gate before it predicts,
 * so it must be told.
 */
public final class AbilitySystemCheats {

    /**
     * Cooldowns neither stop an ability starting nor are asked of its commit — Unreal's {@code ShouldIgnoreCooldowns}.
     * As Unreal's, a full commit still starts the cooldown ({@code CommitExecute}); committing the cooldown alone
     * starts none ({@code CommitAbilityCooldown}).
     */
    public static volatile boolean ignoreCooldowns;

    /**
     * Costs neither stop an ability starting nor are asked of its commit — {@code ShouldIgnoreCosts}. As Unreal's, a
     * full commit still pays it; committing the cost alone pays nothing ({@code CommitAbilityCost}).
     */
    public static volatile boolean ignoreCosts;

    /**
     * What the montages ability tasks play are sped up by, and their waits shortened by — {@code AbilitySystemGlobalScaler},
     * 1 by default; read as each task is made, as Unreal's is.
     */
    public static volatile float globalAbilityScale = 1f;

    private AbilitySystemCheats() {}

    /** A montage's play rate, scaled — Unreal's {@code NonShipping_ApplyGlobalAbilityScaler_Rate}. */
    public static float scaleRate(float rate) {
        return rate * globalAbilityScale;
    }

    /**
     * A wait's length, scaled — {@code NonShipping_ApplyGlobalAbilityScaler_Duration}: only by a scale above 0, which a
     * length is divided by.
     */
    public static float scaleDuration(float duration) {
        float scale = globalAbilityScale;
        return scale > 0f ? duration / scale : duration;
    }
}
