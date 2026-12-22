package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.combat.BodyTags;
import com.lowdragmc.entitystudio.runtime.combat.KeptHit;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTransform;
import com.lowdragmc.entitystudio.runtime.rpc.ESRpc;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import java.util.List;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * The ability system's script library — Unreal's {@code UAbilitySystemBlueprintLibrary}: what is asked of a body
 * rather than of its component, and what a spec or an event is made of (doc 47). The component's own functions are
 * {@link AbilitySystemComponent}'s.
 */
@ScriptClass(category = "es_abilities")
public final class AbilitySystemLibrary {

    private AbilitySystemLibrary() {}

    /**
     * A body's Ability System component: the one on the prefabs it wears, the one on the prefab that moves the body
     * when several have one. Nothing for a body carrying none, a vanilla zombie's.
     *
     * @param actor the body
     * @implNote Unreal's {@code GetAbilitySystemComponent}.
     */
    @Nullable
    @ScriptCallable(pure = true)
    public static AbilitySystemComponent getAbilitySystemComponent(
            @ScriptPin(defaultToSelf = true) @Nullable Entity actor) {
        return AbilitySystems.of(actor);
    }

    /**
     * Every tag a body holds, whether or not it has an Ability System component: a vanilla zombie holds those of the
     * lasting effects on it. The same on the server and on a client that sees the body. Minecraft's own states, such as
     * burning, are among a vanilla mob's tags only while an effect is on it.
     *
     * @param actor the body
     * @return a set of its own, empty for a body that holds none
     * @implNote Unreal's {@code UBlueprintGameplayTagLibrary::GetOwnedGameplayTags}, on whatever answers
     *           {@code IGameplayTagAssetInterface}.
     */
    @ScriptCallable(name = "getOwnedGameplayTagsOfActor", pure = true, category = "es_tags", keywords = "owned tags")
    public static GameplayTagContainer getOwnedGameplayTags(@ScriptPin(defaultToSelf = true) @Nullable Entity actor) {
        return BodyTags.of(actor);
    }

    // ---- a grant's ability (doc 33 §35.35 E) ----

    /**
     * What Get Gameplay Ability From Spec Handle hands over: the grant's ability, and whether it is an instance.
     *
     * @param ability    the grant's ability: its one instance, or what stands for its class
     * @param isInstance whether it is an Instanced Per Actor grant's instance rather than what stands for its class
     * @implNote Unreal's return value and its {@code bIsInstance}.
     */
    @ScriptStruct
    @ScriptClass(category = "es_abilities")
    public record AbilityFromSpecHandle(
            @ScriptProperty @Nullable AbilityActivation ability, @ScriptProperty boolean isInstance) {}

    /**
     * A grant's ability: an Instanced Per Actor grant's one instance, with Is Instance true; otherwise what stands for
     * its class — the instance the grant keeps for questions, which never runs — with Is Instance false. Nothing, with
     * a warning logged once, for no ability system or a grant it has not got.
     *
     * @param abilitySystem     whose grant
     * @param abilitySpecHandle the grant — the handle Give Ability handed back
     * @implNote Unreal's {@code GetGameplayAbilityFromSpecHandle}; what stands for the class is where Unreal hands over
     *           its class default object.
     */
    @ScriptCallable(pure = true)
    @ScriptPin(split = true)
    public static AbilityFromSpecHandle getGameplayAbilityFromSpecHandle(
            @Nullable AbilitySystemComponent abilitySystem, int abilitySpecHandle) {
        if (abilitySystem == null) {
            WarnOnce.warn(
                    "ability-from-spec-handle-no-system",
                    "Get Gameplay Ability From Spec Handle was given no Ability System component");
            return new AbilityFromSpecHandle(null, false);
        }
        if (abilitySystem.ability(abilitySpecHandle) == null) {
            WarnOnce.warn(
                    "ability-from-spec-handle-no-grant",
                    "Get Gameplay Ability From Spec Handle was given a handle its Ability System component has no grant under");
            return new AbilityFromSpecHandle(null, false);
        }
        AbilityActivation primary = abilitySystem.primaryInstance(abilitySpecHandle);
        return primary != null
                ? new AbilityFromSpecHandle(primary, true)
                : new AbilityFromSpecHandle(abilitySystem.defaultInstance(abilitySpecHandle), false);
    }

    /**
     * Whether an ability is running: from its start through its own end — its On End, and who hears it end, still see
     * it active. Unwired, the ability whose graph asks. What stands for an ability's class — Get Gameplay Ability From
     * Spec Handle's with Is Instance false — never runs: asking it logs a warning once and answers no.
     *
     * @param gameplayAbility the ability
     * @implNote Unreal's {@code IsGameplayAbilityActive} ("Is Active"). Its {@code IsActive} also stays true through
     *           the ability's own end, and its class default object also warns and answers no.
     */
    @ScriptCallable(pure = true, displayName = "Is Active")
    public static boolean isGameplayAbilityActive(
            @ScriptPin(defaultToSelf = true) @Nullable AbilityActivation gameplayAbility) {
        if (gameplayAbility == null) {
            WarnOnce.warn("is-gameplay-ability-active-none", "Is Active was given no ability");
            return false;
        }
        if (gameplayAbility.system().isDefaultInstance(gameplayAbility)) {
            WarnOnce.warn(
                    "is-gameplay-ability-active-default",
                    "Is Active was given what stands for an ability's class "
                            + "- Get Gameplay Ability From Spec Handle with Is Instance false - which never runs");
            return false;
        }
        return gameplayAbility.isActive();
    }

    /**
     * Whether a body has been given any ability carrying an asset tag: of the abilities' own asset tags, the tag or one
     * under it.
     *
     * @param abilitySystemComponent whose grants
     * @param assetTag               the tag
     * @implNote Unreal's {@code HasAnyAbilitiesWithAssetTag}.
     */
    @ScriptCallable(pure = true)
    public static boolean hasAnyAbilitiesWithAssetTag(
            @Nullable AbilitySystemComponent abilitySystemComponent, @Nullable GameplayTag assetTag) {
        if (abilitySystemComponent == null) {
            return false;
        }
        for (AbilitySpec spec : abilitySystemComponent.abilities()) {
            if (spec.def().settings().assetTags().hasTag(assetTag)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Tells a body that something happened, named by a tag: abilities it triggers start, then whoever was waiting on it
     * is told. On whichever copy it is sent on: which of the abilities it triggers may start there is the ability
     * system's rule — a player's predicted ability on their own client, a server-run one on the server — and a Wait
     * Gameplay Event hears it on the copy it was sent to.
     *
     * <p>An instigator the payload leaves empty is this body, and an empty target is the body told — a payload left
     * unwired, both.
     *
     * @param actor    who to tell
     * @param eventTag what happened
     * @param payload  everything to carry — Make Gameplay Event Data; the tag is this call's, or its own when the call's
     *                 is left empty
     * @implNote Unreal's {@code SendGameplayEventToActor}. Unreal's passes the payload on as it is: there, a Make
     *           Gameplay Event Data that set only a magnitude reaches the ability with nobody in it. It also sends
     *           under the call's tag whatever the payload's is.
     */
    @ScriptCallable(category = "es_abilities")
    public static void sendGameplayEventToActor(
            ScriptContext context,
            @ScriptPin(defaultToSelf = true) @Nullable Entity actor,
            GameplayTag eventTag,
            @Nullable GameplayEventData payload) {
        AbilitySystemComponent system = AbilitySystems.of(actor);
        if (system == null) {
            if (actor != null) {
                ESRpc.warnOnce(
                        "send-event-no-asc:" + actor.getType(),
                        "Send Gameplay Event To Actor was aimed at a "
                                + "{}, which carries no Ability System component to tell",
                        actor.getType());
            }
            return;
        }
        system.handleGameplayEvent(eventFor(context, actor, eventTag, payload));
    }

    /**
     * The event a script sends: the payload under the call's tag, its empty instigator this body and its empty target
     * {@code told}.
     *
     * <p>The call's tag left empty, the payload's own is sent — a deviation from Unreal, pending the user's word
     * (doc 33 §35.16; §27.3 ruled on the instigator and the target): Unreal sends under the call's whatever the payload
     * says. With neither, it goes with none, as Unreal's {@code HandleGameplayEvent} takes it: it starts nothing and
     * reaches listeners with no tag.
     */
    static GameplayEventData eventFor(
            ScriptContext context,
            @Nullable Entity told,
            @Nullable GameplayTag eventTag,
            @Nullable GameplayEventData payload) {
        GameplayTag tag =
                eventTag != null && !eventTag.isNone() ? eventTag : payload != null ? payload.tag() : GameplayTag.NONE;
        if (payload == null) {
            return GameplayEventData.of(tag, context.hostEntity(), told, 0f);
        }
        return new GameplayEventData(
                tag,
                payload.instigator() != null ? payload.instigator() : context.hostEntity(),
                payload.target() != null ? payload.target() : told,
                payload.magnitude(),
                payload.instigatorTags(),
                payload.targetTags(),
                payload.context(),
                payload.targetData(),
                payload.optionalObject(),
                payload.optionalObject2());
    }

    /**
     * A parameter the effect reads under a tag: the blow a guard took, the distance a charge covered. Into the spec
     * itself, which it hands on.
     *
     * @param specHandle the spec, as Make Outgoing Spec made it
     * @param dataTag    the tag the effect reads it under
     * @param magnitude  the number
     * @return the same spec, with the number in it
     * @implNote Unreal's {@code AssignTagSetByCallerMagnitude}.
     */
    @Nullable
    @ScriptCallable(category = "es_effects", displayName = "Set Effect Parameter", keywords = "set by caller")
    public static EffectSpec assignTagSetByCallerMagnitude(
            @ScriptPin(name = "Spec") @Nullable EffectSpec specHandle, GameplayTag dataTag, float magnitude) {
        if (specHandle != null && dataTag.isValid()) {
            specHandle.setByCaller(dataTag, magnitude);
        } else if (specHandle != null) {
            ESRpc.warnOnce(
                    "assign-set-by-caller-no-tag",
                    "Set Effect Parameter has no tag, so the number it was given goes nowhere");
        }
        return specHandle;
    }

    // ---- a spec's own tags, length and stacks (doc 33 §26): Unreal's spec-handle functions ----

    /**
     * This application of the effect will grant {@code newGameplayTag} to the body it is applied to, for as long as it is
     * on and awake, beside the tags the effect itself grants. What makes one buff asset a buff "from the fire totem".
     *
     * @param specHandle     the spec, as Make Outgoing Spec made it
     * @param newGameplayTag the tag
     * @return the same spec, granting the tag
     * @implNote Unreal's {@code AddGrantedTag}.
     */
    @Nullable
    @ScriptCallable(category = "es_effects")
    public static EffectSpec addGrantedTag(
            @ScriptPin(name = "Spec") @Nullable EffectSpec specHandle, GameplayTag newGameplayTag) {
        if (specHandle != null && newGameplayTag.isValid()) {
            specHandle.addDynamicGrantedTags(GameplayTagContainer.of(newGameplayTag));
        }
        return specHandle;
    }

    /**
     * Add Granted Tag for several tags at once.
     *
     * @param specHandle      the spec
     * @param newGameplayTags the tags
     * @return the same spec, granting the tags
     * @implNote Unreal's {@code AddGrantedTags}.
     */
    @Nullable
    @ScriptCallable(category = "es_effects")
    public static EffectSpec addGrantedTags(
            @ScriptPin(name = "Spec") @Nullable EffectSpec specHandle, GameplayTagContainer newGameplayTags) {
        if (specHandle != null) {
            specHandle.addDynamicGrantedTags(newGameplayTags);
        }
        return specHandle;
    }

    /**
     * Every tag this application grants — the effect's own and the ones added to it.
     *
     * @param specHandle the spec
     * @return its granted tags; none for no spec
     * @implNote Unreal's {@code GetGrantedTags}.
     */
    @ScriptCallable(category = "es_effects")
    public static GameplayTagContainer getGrantedTags(@ScriptPin(name = "Spec") @Nullable EffectSpec specHandle) {
        return specHandle == null ? new GameplayTagContainer() : specHandle.allGrantedTags();
    }

    /**
     * Adds a tag to what this application is — its asset tags, which queries match and tag requirements read as the
     * source's: what an attack says a blow was, {@code attack.heavy}.
     *
     * @param specHandle     the spec
     * @param newGameplayTag the tag
     * @return the same spec, carrying the tag
     * @implNote Unreal's {@code AddAssetTag}.
     */
    @Nullable
    @ScriptCallable(category = "es_effects")
    public static EffectSpec addAssetTag(
            @ScriptPin(name = "Spec") @Nullable EffectSpec specHandle, GameplayTag newGameplayTag) {
        if (specHandle != null && newGameplayTag.isValid()) {
            specHandle.addDynamicAssetTags(GameplayTagContainer.of(newGameplayTag));
        }
        return specHandle;
    }

    /**
     * Add Asset Tag for several tags at once.
     *
     * @param specHandle      the spec
     * @param newGameplayTags the tags
     * @return the same spec, carrying the tags
     * @implNote Unreal's {@code AddAssetTags}.
     */
    @Nullable
    @ScriptCallable(category = "es_effects")
    public static EffectSpec addAssetTags(
            @ScriptPin(name = "Spec") @Nullable EffectSpec specHandle, GameplayTagContainer newGameplayTags) {
        if (specHandle != null) {
            specHandle.addDynamicAssetTags(newGameplayTags);
        }
        return specHandle;
    }

    /**
     * Every asset tag of this application — the effect's own and the ones added to it.
     *
     * @param specHandle the spec
     * @return its asset tags; none for no spec
     * @implNote Unreal's {@code GetAssetTags}.
     */
    @ScriptCallable(category = "es_effects")
    public static GameplayTagContainer getAssetTags(@ScriptPin(name = "Spec") @Nullable EffectSpec specHandle) {
        return specHandle == null ? new GameplayTagContainer() : specHandle.allAssetTags();
    }

    /**
     * How long this application lasts, whatever the effect's own duration says: once set, it is no longer worked out
     * from the effect. Only an effect with a duration has one to set.
     *
     * @param specHandle the spec
     * @param duration   seconds
     * @return the same spec, lasting that long
     * @implNote Unreal's {@code SetDuration}, which locks the duration there.
     */
    @Nullable
    @ScriptCallable(category = "es_effects")
    public static EffectSpec setDuration(@ScriptPin(name = "Spec") @Nullable EffectSpec specHandle, float duration) {
        if (specHandle != null) {
            specHandle.setDuration(duration);
        }
        return specHandle;
    }

    /**
     * How many stacks this one application is worth: one application of three stacks, which asks the stacking rules
     * once, not three applications.
     *
     * @param specHandle the spec
     * @param stackCount how many; below one is one
     * @return the same spec, worth that many
     * @implNote Unreal's {@code SetStackCount}.
     */
    @Nullable
    @ScriptCallable(category = "es_effects")
    public static EffectSpec setStackCount(@ScriptPin(name = "Spec") @Nullable EffectSpec specHandle, int stackCount) {
        if (specHandle != null) {
            specHandle.withStacks(stackCount);
        }
        return specHandle;
    }

    /**
     * Worth as many stacks as the effect allows. Nothing for an effect with no limit.
     *
     * @param specHandle the spec
     * @return the same spec, at its limit
     * @implNote Unreal's {@code SetStackCountToMax}.
     */
    @Nullable
    @ScriptCallable(category = "es_effects")
    public static EffectSpec setStackCountToMax(@ScriptPin(name = "Spec") @Nullable EffectSpec specHandle) {
        if (specHandle != null && specHandle.def().stackLimit() > 0) {
            specHandle.withStacks(specHandle.def().stackLimit());
        }
        return specHandle;
    }

    /**
     * Where this application came from: its effect context.
     *
     * @param specHandle the spec
     * @return its context; the empty one for no spec
     * @implNote Unreal's {@code GetEffectContext}.
     */
    @ScriptCallable(category = "es_effects")
    public static EffectContext getEffectContext(@ScriptPin(name = "Spec") @Nullable EffectSpec specHandle) {
        return specHandle == null ? EffectContext.NONE : specHandle.context();
    }

    // ---- target data: making one ----

    /**
     * Target data holding one hit. Its origin is where the trace started, turned toward where it went; its end point is
     * where the travelling shape was when it met.
     *
     * @param hitResult a trace's Blocking Hit, a Break of one of its Hits
     * @return one entry, or none for no hit
     * @implNote Unreal's {@code AbilityTargetDataFromHitResult}.
     */
    @ScriptCallable(category = "es_target_data", pure = true)
    public static TargetDataHandle abilityTargetDataFromHitResult(@Nullable HitResult hitResult) {
        return TargetDataHandle.fromHitResult(hitResult);
    }

    /**
     * Target data holding one entry per hit. Wire a trace's Hits straight in: applying an effect to it gives each body
     * its own hit.
     *
     * @param hitResults a trace's Hits
     * @return one entry per hit, in the same order
     * @implNote What Unreal's target actors make of a multi-trace ({@code MakeTargetDataHandleFromHitResults}); Unreal
     *           has no Blueprint function for it.
     */
    @ScriptCallable(category = "es_target_data", pure = true)
    public static TargetDataHandle abilityTargetDataFromHitResults(List<HitResult> hitResults) {
        return TargetDataHandle.fromHitResults(hitResults);
    }

    /**
     * Target data naming one body. It has no origin: Target Data Has Origin answers false for it.
     *
     * @param actor the body
     * @return one entry naming it
     * @implNote Unreal's {@code AbilityTargetDataFromActor}. Unlike Unreal's, it has no origin: Unreal's has the
     *           world's centre as one, so an effect reading its origin would push away from the level's zero.
     */
    @ScriptCallable(category = "es_target_data", pure = true)
    public static TargetDataHandle abilityTargetDataFromActor(@Nullable Entity actor) {
        return actor == null ? TargetDataHandle.EMPTY : TargetDataHandle.fromActor(actor);
    }

    /**
     * Target data naming a list of bodies: one entry for all of them, or one each.
     *
     * @param actorArray         the bodies — an overlap's Actors, Get All Actors From Target Data
     * @param oneTargetPerHandle one entry per body rather than one for all. A body that has left the world is then
     *                           left out
     * @return the entry, or the entries
     * @implNote Unreal's {@code AbilityTargetDataFromActorArray}.
     */
    @ScriptCallable(category = "es_target_data", pure = true)
    public static TargetDataHandle abilityTargetDataFromActorArray(
            List<Entity> actorArray, boolean oneTargetPerHandle) {
        return TargetDataHandle.fromActors(actorArray, oneTargetPerHandle);
    }

    /**
     * Target data of two points and no bodies: a ground target, a line from the hand. Filter Target Data always drops
     * it, because it names nobody.
     *
     * @param sourceLocation where from — its origin
     * @param targetLocation where to — its end point
     * @return one entry
     * @implNote Unreal's {@code AbilityTargetDataFromLocations}; Unreal's Filter Target Data drops it too.
     */
    @ScriptCallable(category = "es_target_data", pure = true)
    public static TargetDataHandle abilityTargetDataFromLocations(
            @Nullable TargetingLocation sourceLocation, @Nullable TargetingLocation targetLocation) {
        return TargetDataHandle.fromLocations(sourceLocation, targetLocation);
    }

    /**
     * A place to aim from or to: a point written down, or a body or an object of a tree that is read when the target
     * data is read, not when it is made.
     *
     * @param locationType    Literal: the position and rotation below. Actor: wherever Source Actor is, turned as it
     *                        faces. Object: wherever Source Object is — a hand, a muzzle. A body or object that is gone
     *                        reads as the world's centre
     * @param literalPosition for Literal: the point
     * @param literalRotation for Literal: the turn, as yaw, pitch and roll degrees
     * @param sourceActor     for Actor: the body
     * @param sourceObject    for Object: the object of a tree
     * @return the location
     * @implNote Unreal's {@code FGameplayAbilityTargetingLocationInfo}; Object is where Unreal has a socket.
     */
    @ScriptCallable(category = "es_target_data", pure = true)
    public static TargetingLocation makeTargetingLocation(
            @ScriptPin(defaultValue = "LITERAL") @Nullable TargetingLocation.Kind locationType,
            @Nullable Vector3d literalPosition,
            @Nullable Vector3f literalRotation,
            @Nullable Entity sourceActor,
            @Nullable ESObject sourceObject) {
        return new TargetingLocation(
                locationType,
                literalPosition == null ? Vec3.ZERO : new Vec3(literalPosition.x, literalPosition.y, literalPosition.z),
                literalRotation == null ? null : ESTransform.fromDegrees(literalRotation),
                sourceActor,
                sourceObject);
    }

    /**
     * The first target data's entries, then the second's. Neither input is changed.
     *
     * @param targetHandle the first
     * @param handleToAdd  the second
     * @return both, in order
     * @implNote Unreal's {@code AppendTargetDataHandle}.
     */
    @ScriptCallable(category = "es_target_data")
    public static TargetDataHandle appendTargetDataHandle(
            @Nullable TargetDataHandle targetHandle, @Nullable TargetDataHandle handleToAdd) {
        return (targetHandle == null ? TargetDataHandle.EMPTY : targetHandle).append(handleToAdd);
    }

    /**
     * Keeps the bodies a filter passes: an entry naming no body is dropped whatever the filter, one that loses every
     * body is dropped, and one that loses some keeps the rest.
     *
     * @param targetDataHandle what to filter
     * @param actorFilterClass from Make Filter Handle. Unwired keeps every body — and still drops the entries naming
     *                         none
     * @return what passed
     * @implNote Unreal's {@code FilterTargetData}, with its rules.
     */
    @ScriptCallable(category = "es_target_data", pure = true)
    public static TargetDataHandle filterTargetData(
            @Nullable TargetDataHandle targetDataHandle, @Nullable TargetDataFilter actorFilterClass) {
        return (targetDataHandle == null ? TargetDataHandle.EMPTY : targetDataHandle).filter(actorFilterClass);
    }

    /**
     * A filter for Filter Target Data, its fields as pins. The self test, then the type, and Reverse Filter flips the
     * whole answer: a reversed No Self keeps only self.
     *
     * @param selfFilter        Any: self or not. No Self: everyone but Filter Actor. No Others: Filter Actor alone
     * @param filterActor       who self is
     * @param requiredActorType keep only bodies of this type. Empty keeps every type
     * @param reverseFilter     keep exactly what would otherwise go
     * @return the filter
     * @implNote Unreal's {@code MakeFilterHandle} with the filter's fields as pins; Required Actor Type is its Required
     *           Actor Class.
     */
    @ScriptCallable(category = "es_target_data", pure = true)
    public static TargetDataFilter makeFilterHandle(
            @ScriptPin(defaultValue = "ANY") @Nullable TargetDataFilter.Self selfFilter,
            @ScriptPin(defaultToSelf = true) @Nullable Entity filterActor,
            @Nullable EntityType<?> requiredActorType,
            boolean reverseFilter) {
        return new TargetDataFilter(filterActor, selfFilter, requiredActorType, null, reverseFilter);
    }

    // ---- target data: reading one ----
    //
    // An index out of range reads as nothing. Rotations are yaw, pitch and roll degrees, the layout every rotation pin
    // takes, so an origin's turn wires straight into a sweep's.

    /**
     * How many entries the target data has. A sweep that met three bodies is three.
     *
     * @param targetData the target data
     * @implNote Unreal's {@code GetDataCountFromTargetData}.
     */
    @ScriptCallable(category = "es_target_data", pure = true)
    public static int getDataCountFromTargetData(@Nullable TargetDataHandle targetData) {
        return targetData == null ? 0 : targetData.size();
    }

    /**
     * The bodies one entry names.
     *
     * @param targetData the target data
     * @param index      which entry, from 0
     * @return the bodies it names that are still in the world
     * @implNote Unreal's {@code GetActorsFromTargetData}.
     */
    @ScriptCallable(category = "es_target_data", pure = true)
    public static List<Entity> getActorsFromTargetData(@Nullable TargetDataHandle targetData, int index) {
        return targetData == null ? List.of() : targetData.actors(index);
    }

    /**
     * Every entry's bodies in order. Repeats are kept: a body hit in two places is in the list twice.
     *
     * @param targetData the target data
     * @implNote Unreal's {@code GetAllActorsFromTargetData}, which keeps repeats too.
     */
    @ScriptCallable(category = "es_target_data", pure = true)
    public static List<Entity> getAllActorsFromTargetData(@Nullable TargetDataHandle targetData) {
        return targetData == null ? List.of() : targetData.allActors();
    }

    /**
     * Whether one entry names a body.
     *
     * @param targetData the target data
     * @param index      which entry, from 0
     * @param actor      the body
     * @implNote Unreal's {@code DoesTargetDataContainActor}.
     */
    @ScriptCallable(category = "es_target_data", pure = true)
    public static boolean doesTargetDataContainActor(
            @Nullable TargetDataHandle targetData, int index, @Nullable Entity actor) {
        return targetData != null && targetData.containsActor(index, actor);
    }

    /**
     * Whether one entry names any body.
     *
     * @param targetData the target data
     * @param index      which entry, from 0
     * @implNote Unreal's {@code TargetDataHasActor}.
     */
    @ScriptCallable(category = "es_target_data", pure = true)
    public static boolean targetDataHasActor(@Nullable TargetDataHandle targetData, int index) {
        return targetData != null && targetData.hasActor(index);
    }

    /**
     * Whether one entry holds a hit.
     *
     * @param targetData the target data
     * @param index      which entry, from 0
     * @implNote Unreal's {@code TargetDataHasHitResult}.
     */
    @ScriptCallable(category = "es_target_data", pure = true)
    public static boolean targetDataHasHitResult(@Nullable TargetDataHandle targetData, int index) {
        return targetData != null && targetData.hasHitResult(index);
    }

    /**
     * The hit one entry holds, or nothing. Break Hit Result reads the part, the point, the normal.
     *
     * @param targetData the target data
     * @param index      which entry, from 0
     * @implNote Unreal's {@code GetHitResultFromTargetData}.
     */
    @Nullable
    @ScriptCallable(category = "es_target_data", pure = true)
    public static HitResult getHitResultFromTargetData(@Nullable TargetDataHandle targetData, int index) {
        return targetData == null ? null : targetData.hitResult(index);
    }

    /**
     * Whether one entry has an origin. A hit always does.
     *
     * @param targetData the target data
     * @param index      which entry, from 0
     * @implNote Unreal's {@code TargetDataHasOrigin}.
     */
    @ScriptCallable(category = "es_target_data", pure = true)
    public static boolean targetDataHasOrigin(@Nullable TargetDataHandle targetData, int index) {
        return targetData != null && targetData.hasOrigin(index);
    }

    /**
     * Where one entry's aim came from, in the level: a hit's trace start, a list's source.
     *
     * @param targetData the target data
     * @param index      which entry, from 0
     * @implNote The position half of Unreal's {@code GetTargetDataOrigin}.
     */
    @ScriptCallable(category = "es_target_data", pure = true)
    public static Vector3d getTargetDataOrigin(@Nullable TargetDataHandle targetData, int index) {
        return targetData == null ? new Vector3d() : point(targetData.origin(index));
    }

    /**
     * Which way one entry pointed from its origin — toward the first body, for a list.
     *
     * @param targetData the target data
     * @param index      which entry, from 0
     * @implNote The rotation half of Unreal's {@code GetTargetDataOrigin}.
     */
    @ScriptCallable(category = "es_target_data", pure = true)
    public static Vector3f getTargetDataOriginRotation(@Nullable TargetDataHandle targetData, int index) {
        return targetData == null ? new Vector3f() : ESTransform.degrees(targetData.originRotation(index));
    }

    /**
     * Whether one entry has an end point. A hit always does.
     *
     * @param targetData the target data
     * @param index      which entry, from 0
     * @implNote Unreal's {@code TargetDataHasEndPoint}.
     */
    @ScriptCallable(category = "es_target_data", pure = true)
    public static boolean targetDataHasEndPoint(@Nullable TargetDataHandle targetData, int index) {
        return targetData != null && targetData.hasEndPoint(index);
    }

    /**
     * Where one entry lands, in the level: a hit's location, a list's first body.
     *
     * @param targetData the target data
     * @param index      which entry, from 0
     * @implNote Unreal's {@code GetTargetDataEndPoint}.
     */
    @ScriptCallable(category = "es_target_data", pure = true)
    public static Vector3d getTargetDataEndPoint(@Nullable TargetDataHandle targetData, int index) {
        return targetData == null ? new Vector3d() : point(targetData.endPoint(index));
    }

    /**
     * One entry's end's turn — only target data of two points carries one.
     *
     * @param targetData the target data
     * @param index      which entry, from 0
     * @implNote The rotation half of Unreal's {@code GetTargetDataEndPointTransform}.
     */
    @ScriptCallable(category = "es_target_data", pure = true)
    public static Vector3f getTargetDataEndPointRotation(@Nullable TargetDataHandle targetData, int index) {
        return targetData == null ? new Vector3f() : ESTransform.degrees(targetData.endPointRotation(index));
    }

    private static Vector3d point(Vec3 at) {
        return new Vector3d(at.x, at.y, at.z);
    }

    // ---- an effect's context ----
    //
    // Bodies are kept as ids and looked up where the run is; one that has left the world reads as nothing, as Unreal's
    // weak pointers do. In a calculation, which runs on no body, they are looked up in every level. The hit keeps its
    // numbers and its part's name whatever happened to the bodies since.

    /**
     * Who is responsible for the effect — the player who fired.
     *
     * @param effectContext an event's context, a calculation's Get Effect Context
     * @implNote Unreal's {@code EffectContextGetInstigatorActor}.
     */
    @Nullable
    @ScriptCallable(category = "es_effects", pure = true)
    public static Entity effectContextGetInstigatorActor(ScriptContext context, @Nullable EffectContext effectContext) {
        EffectContext of = orNone(effectContext);
        return of.instigator(levelFor(context, of));
    }

    /**
     * What physically did it — the arrow, the thrown weapon.
     *
     * @param effectContext the context
     * @implNote Unreal's {@code EffectContextGetEffectCauser}.
     */
    @Nullable
    @ScriptCallable(category = "es_effects", pure = true)
    public static Entity effectContextGetEffectCauser(ScriptContext context, @Nullable EffectContext effectContext) {
        EffectContext of = orNone(effectContext);
        return of.causer(levelFor(context, of));
    }

    /**
     * What the effect came from — a weapon, an item — when the applier said. Held weakly: nothing once it is gone.
     *
     * @param effectContext the context
     * @implNote Unreal's {@code EffectContextGetSourceObject}, held weakly as Unreal's is.
     */
    @Nullable
    @ScriptCallable(category = "es_effects", pure = true)
    public static Object effectContextGetSourceObject(@Nullable EffectContext effectContext) {
        return orNone(effectContext).sourceObject();
    }

    /**
     * The ability that applied the effect, by its id — empty when none did.
     *
     * @param effectContext the context
     * @implNote Unreal reads it off the context as {@code GetAbility}.
     */
    @ScriptCallable(category = "es_effects", pure = true)
    public static String effectContextGetAbility(@Nullable EffectContext effectContext) {
        return orNone(effectContext).abilityId();
    }

    /**
     * The level of the ability that applied the effect.
     *
     * @param effectContext the context
     * @implNote Unreal's {@code GetAbilityLevel} on the context.
     */
    @ScriptCallable(category = "es_effects", pure = true)
    public static int effectContextGetAbilityLevel(@Nullable EffectContext effectContext) {
        return orNone(effectContext).abilityLevel();
    }

    /**
     * Whether the effect carries the hit that brought it.
     *
     * @param effectContext the context
     * @implNote Unreal's {@code EffectContextHasHitResult}.
     */
    @ScriptCallable(category = "es_effects", pure = true)
    public static boolean effectContextHasHitResult(@Nullable EffectContext effectContext) {
        return orNone(effectContext).hit() != null;
    }

    /**
     * The hit that brought the effect — which part, which point, which way — or nothing. What makes a headshot a branch
     * in a formula.
     *
     * @param effectContext the context
     * @implNote Unreal's {@code EffectContextGetHitResult}.
     */
    @Nullable
    @ScriptCallable(category = "es_effects", pure = true)
    public static HitResult effectContextGetHitResult(ScriptContext context, @Nullable EffectContext effectContext) {
        EffectContext of = orNone(effectContext);
        KeptHit hit = of.hit();
        return hit == null ? null : hit.result(levelFor(context, of));
    }

    /**
     * Whether the effect says where it came from — an origin for Effect Context Get Origin to read.
     *
     * @param effectContext the context
     * @implNote Unreal's origin on the context.
     */
    @ScriptCallable(category = "es_effects", pure = true)
    public static boolean effectContextHasOrigin(@Nullable EffectContext effectContext) {
        return orNone(effectContext).hasOrigin();
    }

    /**
     * Where the effect came from, in the level: a hit's trace start, or the target data's origin; the level's zero when
     * it says nothing.
     *
     * @param effectContext the context
     * @implNote Unreal's {@code EffectContextGetOrigin}.
     */
    @ScriptCallable(category = "es_effects", pure = true)
    public static Vector3d effectContextGetOrigin(@Nullable EffectContext effectContext) {
        Vec3 origin = orNone(effectContext).origin();
        return origin == null ? new Vector3d() : point(origin);
    }

    /**
     * The bodies the aim named, when the applier added them.
     *
     * @param effectContext the context
     * @implNote Unreal's {@code GetActors} on the context.
     */
    @ScriptCallable(category = "es_effects", pure = true)
    public static List<Entity> effectContextGetActors(ScriptContext context, @Nullable EffectContext effectContext) {
        EffectContext of = orNone(effectContext);
        return of.actors(levelFor(context, of));
    }

    private static EffectContext orNone(@Nullable EffectContext context) {
        return context == null ? EffectContext.NONE : context;
    }

    /** The run's level, or — for a calculation, which has none — the one holding the instigator. */
    @Nullable
    private static Level levelFor(ScriptContext script, EffectContext context) {
        Level level = script.level();
        if (level != null) {
            return level;
        }
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return null;
        }
        // entity ids are one counter for the whole server, so the level that knows the id is the level
        int probe = context.instigatorId() != 0
                ? context.instigatorId()
                : context.hit() != null ? context.hit().targetId() : context.causerId();
        for (ServerLevel candidate : server.getAllLevels()) {
            if (probe != 0 && candidate.getEntity(probe) != null) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * A parameter the effect reads under a plain name rather than a tag. Set Effect Parameter is the one to use
     * normally: an effect made in the editor asks by tag, so only Java code that asks by name — a magnitude or a
     * formula written in Java — reads this.
     *
     * @param specHandle the spec, as Make Outgoing Spec made it
     * @param dataName   the name the effect reads it under
     * @param magnitude  the number
     * @return the same spec, with the number in it
     * @implNote Unreal's {@code AssignSetByCallerMagnitude}, which "the tag version should normally be used" over.
     */
    @Nullable
    @ScriptCallable(category = "es_effects", displayName = "Set Effect Parameter By Name", keywords = "set by caller")
    public static EffectSpec assignSetByCallerMagnitude(
            @ScriptPin(name = "Spec") @Nullable EffectSpec specHandle, String dataName, float magnitude) {
        if (specHandle != null && dataName != null && !dataName.isEmpty()) {
            specHandle.setByCallerName(dataName, magnitude);
        }
        return specHandle;
    }
}
