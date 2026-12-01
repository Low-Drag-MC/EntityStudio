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
     * default true: held as {@link TagReplicationState#COUNT_TO_OWNER}.
     */
    public static boolean replicateActivationOwnedTags = true;

    /**
     * Whether a client predicts the effects its abilities put on other bodies as well as on its own — Unreal's
     * {@code PredictTargetGameplayEffects}, default true.
     */
    public static boolean predictTargetGameplayEffects = true;

    // ---- why an activation failed: the tags its relevant tags are given ----
    //
    // The standard ability.activate_fail.* names by default, where Unreal sets none and a project names them in its
    // ini (Lyra names its own Ability.ActivateFail.*): a refusal that says why is what a prompt, a sound or an AI
    // picking another move reads, and every project would otherwise name its own. Null switches one off — a tag left
    // unset is simply not added (FGameplayTagContainer::AddTag ignores an invalid one).

    public static final GameplayTag ACTIVATE_FAIL = GameplayTag.of("ability.activate_fail");
    public static final GameplayTag ACTIVATE_FAIL_CAN_ACTIVATE = GameplayTag.of("ability.activate_fail.can_activate");
    public static final GameplayTag ACTIVATE_FAIL_COOLDOWN = GameplayTag.of("ability.activate_fail.cooldown");
    public static final GameplayTag ACTIVATE_FAIL_COST = GameplayTag.of("ability.activate_fail.cost");
    public static final GameplayTag ACTIVATE_FAIL_NETWORKING = GameplayTag.of("ability.activate_fail.networking");
    public static final GameplayTag ACTIVATE_FAIL_TAGS_BLOCKED = GameplayTag.of("ability.activate_fail.tags_blocked");
    public static final GameplayTag ACTIVATE_FAIL_TAGS_MISSING = GameplayTag.of("ability.activate_fail.tags_missing");
    public static final GameplayTag ACTIVATE_FAIL_INTERRUPT_WINDOW =
            GameplayTag.of("ability.activate_fail.interrupt_window");
    public static final GameplayTag ACTIVATE_FAIL_IS_DEAD = GameplayTag.of("ability.activate_fail.is_dead");

    /**
     * Added when the ability's own Can Activate Ability said no — a graph's entry or a Java override — and, by the
     * start that was refused, when nothing else said why — Unreal's {@code ActivateFailCanActivateAbilityTag}.
     */
    @Nullable
    public static GameplayTag activateFailCanActivateAbilityTag = ACTIVATE_FAIL_CAN_ACTIVATE;

    /** Added when it is cooling down, with the cooldown tags the body holds — {@code ActivateFailCooldownTag}. */
    @Nullable
    public static GameplayTag activateFailCooldownTag = ACTIVATE_FAIL_COOLDOWN;

    /** Added when the body cannot pay — {@code ActivateFailCostTag}. */
    @Nullable
    public static GameplayTag activateFailCostTag = ACTIVATE_FAIL_COST;

    /**
     * Added when the copy asked is not where it runs — a locally run one off its player's client, a server-run one off
     * the server — {@code ActivateFailNetworkingTag}. Those two refusals are told only when this is set, as in Unreal.
     */
    @Nullable
    public static GameplayTag activateFailNetworkingTag = ACTIVATE_FAIL_NETWORKING;

    /** Added when a tag blocks it, with the tags that did — {@code ActivateFailTagsBlockedTag}. */
    @Nullable
    public static GameplayTag activateFailTagsBlockedTag = ACTIVATE_FAIL_TAGS_BLOCKED;

    /** Added when a tag it requires is missing, with the ones missing — {@code ActivateFailTagsMissingTag}. */
    @Nullable
    public static GameplayTag activateFailTagsMissingTag = ACTIVATE_FAIL_TAGS_MISSING;

    /**
     * Ours: added when what it would cancel is playing a montage whose interruptible windows do not let it, now
     * ({@link InterruptWindows}).
     */
    @Nullable
    public static GameplayTag activateFailInterruptWindowTag = ACTIVATE_FAIL_INTERRUPT_WINDOW;

    /**
     * Ours: added when the body is dead ({@code state.dead}) and the ability is not a death ability
     * ({@code ability.death}) — a dead body starts nothing but its death (es-builtin-res sheet). Unreal declares an
     * {@code ActivateFailIsDeadTag} and has used it for nothing since 5.5 (deprecated, "not used in the codebase").
     */
    @Nullable
    public static GameplayTag activateFailIsDeadTag = ACTIVATE_FAIL_IS_DEAD;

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
