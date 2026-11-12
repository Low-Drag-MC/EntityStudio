package com.lowdragmc.entitystudio.core.ability;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import org.jetbrains.annotations.Nullable;

/**
 * The ability system's project-wide switches — Unreal's {@code UGameplayAbilitiesDeveloperSettings}, which a
 * project sets once. Defaults are Unreal's; a mod changes them from its setup, on both sides alike.
 */
public final class AbilitySystemSettings {

    /**
     * Whether an ability's activation-owned tags reach other clients — Unreal's {@code ReplicateActivationOwnedTags},
     * default true ({@code GameplayAbilitiesDeveloperSettings.h:71-76}): held as {@link TagReplicationState#COUNT_TO_OWNER}.
     */
    public static boolean replicateActivationOwnedTags = true;

    /**
     * Whether a client predicts the effects its abilities put on other bodies as well as on its own — Unreal's
     * {@code PredictTargetGameplayEffects}, default true ({@code GameplayAbilitiesDeveloperSettings.h:69}).
     */
    public static boolean predictTargetGameplayEffects = true;

    // ---- why an activation failed: the tags its relevant tags are given (GameplayAbilitiesDeveloperSettings.h:78-100)
    // ----
    //
    // ⚠️ None by default, as in Unreal: the engine sets none of them, a project names them in its ini, and a tag left
    // unset is simply not added ({@code FGameplayTagContainer::AddTag} ignores an invalid one).

    /**
     * Added when the ability's own Can Activate Ability said no — a graph's entry or a Java override — and, by the
     * start that was refused, when nothing else said why — Unreal's {@code ActivateFailCanActivateAbilityTag}.
     */
    @Nullable
    public static GameplayTag activateFailCanActivateAbilityTag;

    /** Added when it is cooling down, with the cooldown tags the body holds — {@code ActivateFailCooldownTag}. */
    @Nullable
    public static GameplayTag activateFailCooldownTag;

    /** Added when the body cannot pay — {@code ActivateFailCostTag}. */
    @Nullable
    public static GameplayTag activateFailCostTag;

    /**
     * Added when the copy asked is not where it runs — a locally run one off its player's client, a server-run one off
     * the server — {@code ActivateFailNetworkingTag}. ⚠️ Those two refusals are told only when this is set, as in Unreal.
     */
    @Nullable
    public static GameplayTag activateFailNetworkingTag;

    /** Added when a tag blocks it, with the tags that did — {@code ActivateFailTagsBlockedTag}. */
    @Nullable
    public static GameplayTag activateFailTagsBlockedTag;

    /** Added when a tag it requires is missing, with the ones missing — {@code ActivateFailTagsMissingTag}. */
    @Nullable
    public static GameplayTag activateFailTagsMissingTag;

    /**
     * Ours: added when what it would cancel is playing a montage whose interruptible windows do not let it, now
     * ({@link InterruptWindows}). None by default, as Unreal's are.
     */
    @Nullable
    public static GameplayTag activateFailInterruptWindowTag;

    /**
     * Ours: how far outside an interruptible window the server still counts a client's start as inside it, seconds — the
     * client started the move's montage first, so its playhead is ahead of the server's by about the time its request
     * took to arrive, and a press it made as a window opened finds the server's still shut. Asked of a start a client
     * started already — Unreal's request, with a key or, for one the server runs, without — and of what is started under
     * a client's key. Not of one the client waits on ({@link AbilitySettings#bufferSeconds}): that is held until the
     * server's own play reaches the window, as the client's did.
     */
    public static float interruptWindowSlackSeconds = 0.25f;

    private AbilitySystemSettings() {}
}
