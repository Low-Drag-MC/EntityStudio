package com.lowdragmc.entitystudio.runtime.cue;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import org.jetbrains.annotations.Nullable;

/**
 * Cues on any body, from a script — Unreal's {@code UGameplayCueFunctionLibrary}: a body with an ability system plays
 * them through it — from the authority, sent to everybody; one without plays them on this copy alone.
 */
@ScriptClass(category = "es_gameplay_cue")
public final class GameplayCueLibrary {

    private GameplayCueLibrary() {}

    /**
     * Plays a cue once on a body — Unreal's {@code Execute GameplayCue On Actor (Burst)}. On a body with an ability
     * system it plays only when called on the authority — the server, for an entity — which sends it to every client;
     * on a body without one it plays on this copy alone.
     *
     * @param actor          the body; unwired, this script's own
     * @param gameplayCueTag the cue
     * @param parameters     what it is told
     */
    @ScriptCallable(displayName = "Execute GameplayCue On Actor (Burst)")
    public static void executeGameplayCueOnActor(
            @ScriptPin(name = "Target", defaultToSelf = true) @Nullable ESObject actor,
            GameplayTag gameplayCueTag,
            @Nullable GameplayCueParameters parameters) {
        GameplayCueParameters told = parameters == null ? GameplayCueParameters.NONE : parameters;
        AbilitySystemComponent system = AbilitySystems.of(actor);
        if (system == null) {
            GameplayCueManager.executeNonReplicated(actor, gameplayCueTag, told);
        } else if (system.isAuthority()) {
            system.executeGameplayCue(gameplayCueTag, told);
        }
    }

    /**
     * Puts a cue on a body until it is taken off — Unreal's {@code Add GameplayCue On Actor (Looping)}. On a body with an
     * ability system it works only when called on the authority — the server, for an entity — which sends it to every
     * client; on a body without one it plays on this copy alone.
     *
     * @param actor          the body; unwired, this script's own
     * @param gameplayCueTag the cue
     * @param parameters     what it is told
     */
    @ScriptCallable(displayName = "Add GameplayCue On Actor (Looping)")
    public static void addGameplayCueOnActor(
            @ScriptPin(name = "Target", defaultToSelf = true) @Nullable ESObject actor,
            GameplayTag gameplayCueTag,
            @Nullable GameplayCueParameters parameters) {
        GameplayCueParameters told = parameters == null ? GameplayCueParameters.NONE : parameters;
        AbilitySystemComponent system = AbilitySystems.of(actor);
        if (system == null) {
            GameplayCueManager.addNonReplicated(actor, gameplayCueTag, told);
        } else if (system.isAuthority()) {
            system.addGameplayCue(gameplayCueTag, told);
        }
    }

    /**
     * Takes a cue off a body — Unreal's {@code Remove GameplayCue On Actor (Looping)}. On a body with an ability system
     * it works only when called on the authority — the server, for an entity; on a body without one it takes it off this
     * copy alone.
     *
     * @param actor          the body; unwired, this script's own
     * @param gameplayCueTag the cue
     * @param parameters     what its removal is told, on a body without an ability system
     */
    @ScriptCallable(displayName = "Remove GameplayCue On Actor (Looping)")
    public static void removeGameplayCueOnActor(
            @ScriptPin(name = "Target", defaultToSelf = true) @Nullable ESObject actor,
            GameplayTag gameplayCueTag,
            @Nullable GameplayCueParameters parameters) {
        AbilitySystemComponent system = AbilitySystems.of(actor);
        if (system == null) {
            GameplayCueManager.removeNonReplicated(
                    actor, gameplayCueTag, parameters == null ? GameplayCueParameters.NONE : parameters);
        } else if (system.isAuthority()) {
            system.removeGameplayCue(gameplayCueTag);
        }
    }

    /**
     * Parameters for a cue played where something was hit — Unreal's {@code MakeGameplayCueParametersFromHitResult}:
     * the cue plays at the impact point of a blocking hit, otherwise at the hit's location, facing along the surface's
     * normal. Unlike Unreal's, the hit itself is kept in the effect context too.
     *
     * @param hitResult the hit
     * @return the parameters
     */
    @ScriptCallable(pure = true)
    public static GameplayCueParameters makeGameplayCueParametersFromHitResult(@Nullable HitResult hitResult) {
        return GameplayCueParameters.of(hitResult);
    }
}
