package com.lowdragmc.entitystudio.core.ability;

/**
 * <b>The ability system's project-wide switches</b> — Unreal's {@code UGameplayAbilitiesDeveloperSettings}, which a
 * project sets once. Defaults are Unreal's; a mod changes them from its setup, on both sides alike.
 */
public final class AbilitySystemSettings {

    /**
     * Whether an ability's activation-owned tags reach other clients — Unreal's {@code ReplicateActivationOwnedTags},
     * default true ({@code GameplayAbilitiesDeveloperSettings.h:71-76}): held as {@link TagReplicationState#COUNT_TO_OWNER}.
     */
    public static boolean replicateActivationOwnedTags = true;

    /**
     * Whether a client predicts the effects its abilities put on <b>other</b> bodies as well as on its own — Unreal's
     * {@code PredictTargetGameplayEffects}, default true ({@code GameplayAbilitiesDeveloperSettings.h:69}).
     */
    public static boolean predictTargetGameplayEffects = true;

    private AbilitySystemSettings() {
    }
}
