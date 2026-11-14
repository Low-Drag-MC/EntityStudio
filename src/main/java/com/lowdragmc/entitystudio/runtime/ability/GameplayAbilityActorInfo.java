package com.lowdragmc.entitystudio.runtime.ability;

import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.script.ScriptStruct;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * What an ability acts through, as {@code Get Actor Info} hands it over: the body, and the parts of it an ability
 * reaches for. Each is null where the body has none.
 *
 * @param ownerActor             whose ability system it is — the body, as the ability system is on the body
 * @param avatarActor            what the ability acts in the world through — the same body
 * @param playerController       what steers the body while a player does — its controller; nothing for a body its AI
 *                               steers
 * @param abilitySystemComponent the body's ability system
 * @param skeletalMeshComponent  the body's skinned mesh — the first, if it has several
 * @param animInstance           the animation blueprint its montages play on
 * @param movementComponent      what moves the body
 * @implNote Unreal's {@code FGameplayAbilityActorInfo}. There is no Affected Anim Instance Tag: a body here has one
 *           animation blueprint montages play on. Player Controller is filled in only for a player, as Unreal's
 *           {@code PlayerController} is a pawn's controller only when that is a player's; the mesh is the first, as
 *           Unreal's is the first on the avatar.
 *           <p>Unlike Unreal's, Anim Instance is filled in. Unreal's struct never fills in its {@code AnimInstance}:
 *           {@code InitFromActor} sets the mesh and the movement component only, and its own code asks
 *           {@code GetAnimInstance()} instead, so a Blueprint reading it reads nothing.
 */
@ScriptStruct
@ScriptClass(category = "es_ability_graph")
public record GameplayAbilityActorInfo(
        @ScriptProperty @Nullable Entity ownerActor,
        @ScriptProperty @Nullable Entity avatarActor,
        @ScriptProperty @Nullable ControllerComponent playerController,
        @ScriptProperty @Nullable AbilitySystemComponent abilitySystemComponent,
        @ScriptProperty @Nullable SkinnedMeshRendererComponent skeletalMeshComponent,
        @ScriptProperty @Nullable AnimationBlueprintComponent animInstance,
        @ScriptProperty @Nullable MovementComponent movementComponent) {}
