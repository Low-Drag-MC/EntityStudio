package com.lowdragmc.entitystudio.runtime.cue;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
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
     * Plays a cue once on a body. On a body with an ability system it plays only when called on the authority — the
     * server, for an entity — which sends it to every client; on a body without one it plays on this copy alone.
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
        } else {
            notOnAClient("Execute GameplayCue On Actor (Burst)", gameplayCueTag);
        }
    }

    /** Said once per node: a cue asked for on a client, of a body whose cues its server sends. */
    private static void notOnAClient(String node, @Nullable GameplayTag tag) {
        WarnOnce.warn(
                "cue-on-actor-client-" + node,
                "{} ran on a client for a body with an Ability System ('{}'): it does nothing there. Run it on the "
                        + "server, which sends the cue to every client",
                node,
                tag == null ? "" : tag.name());
    }

    /**
     * Puts a cue on a body until it is taken off. On a body with an ability system it works only when called on the
     * authority — the server, for an entity — which sends it to every client; on a body without one it plays on this
     * copy alone. Added twice, it is to be taken off twice.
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
        } else {
            notOnAClient("Add GameplayCue On Actor (Looping)", gameplayCueTag);
        }
    }

    /**
     * Takes a cue off a body. On a body with an ability system it works only when called on the authority — the server,
     * for an entity; on a body without one it takes it off this copy alone.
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
        } else {
            notOnAClient("Remove GameplayCue On Actor (Looping)", gameplayCueTag);
        }
    }

    /**
     * Parameters for a cue played where something was hit: the cue plays at the impact point of a blocking hit,
     * otherwise at the hit's location, facing along the surface's normal. The hit itself is kept in the effect context
     * too.
     *
     * @param hitResult the hit
     * @return the parameters
     * @implNote Unreal's {@code MakeGameplayCueParametersFromHitResult}, which does not keep the hit in the effect
     *           context.
     */
    @ScriptCallable(pure = true)
    public static GameplayCueParameters makeGameplayCueParametersFromHitResult(@Nullable HitResult hitResult) {
        return GameplayCueParameters.of(hitResult);
    }

    /**
     * Whether what a cue was told meets two tag requirements: the source requirements by its source tags — the
     * effect's, with what its formula marked the hit with, a critical hit's effect.critical among them — and the target
     * requirements by the tags of the body it landed on. Empty requirements pass.
     *
     * @param parameters            what the cue was told
     * @param sourceTagRequirements what its source tags must hold
     * @param targetTagRequirements what its target tags must hold
     * @return whether both are met
     * @implNote Unreal's {@code DoesGameplayCueMeetTagRequirements}, which checks the target requirements against the
     *           source tags as well ({@code AbilitySystemBlueprintLibrary.cpp}); here each set answers its own.
     */
    @ScriptCallable(pure = true)
    public static boolean doesGameplayCueMeetTagRequirements(
            @Nullable GameplayCueParameters parameters,
            @Nullable GameplayTagRequirements sourceTagRequirements,
            @Nullable GameplayTagRequirements targetTagRequirements) {
        return (parameters == null ? GameplayCueParameters.NONE : parameters)
                .meets(sourceTagRequirements, targetTagRequirements);
    }
}
