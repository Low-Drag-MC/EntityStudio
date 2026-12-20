package com.lowdragmc.entitystudio.runtime.event;

import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.target.WorldReticleComponent;
import com.lowdragmc.entitystudio.runtime.ai.AIControllerComponent;
import com.lowdragmc.entitystudio.runtime.ai.perception.AIPerceptionComponent;
import com.lowdragmc.entitystudio.runtime.animation.MontageEvents;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.combat.LockOnComponent;
import com.lowdragmc.entitystudio.runtime.controlrig.ControlRigComponent;
import com.lowdragmc.entitystudio.runtime.entity.EntityLifecycle;
import com.lowdragmc.entitystudio.runtime.entity.EntityRiding;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MoverEvents;
import com.lowdragmc.entitystudio.runtime.navigation.NavLinkComponent;
import com.lowdragmc.entitystudio.runtime.navigation.NavigationPath;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsConstraintComponent;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsWake;
import com.lowdragmc.entitystudio.runtime.prefab.ComponentEvents;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourceComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabEvents;
import com.lowdragmc.entitystudio.runtime.sequence.SequencePlayerEvents;
import com.lowdragmc.entitystudio.runtime.statetree.StateTreeComponent;
import com.lowdragmc.entitystudio.runtime.warp.WarpEvents;

/** EntityStudio's own events — each declared on the class that raises it, listed here to be registered. */
final class BuiltInEvents {

    private BuiltInEvents() {}

    static void register() {
        // the entity — Unreal's actor events
        ESEvents.register(Body.ON_HIT);
        ESEvents.register(Body.ON_TAKE_HIT);
        ESEvents.register(Body.ON_ACTOR_BEGIN_OVERLAP);
        ESEvents.register(Body.ON_ACTOR_END_OVERLAP);
        ESEvents.register(Body.ON_DAMAGE_INCOMING);
        ESEvents.register(Body.ON_POINT_DAMAGE);
        ESEvents.register(Body.ON_RADIAL_DAMAGE);
        ESEvents.register(Body.ON_ANY_DAMAGE);
        ESEvents.register(Body.ON_INSTIGATED_ANY_DAMAGE);
        // its life (doc 90): Unreal's actor and component delegates, and its mounts', which are ours
        ESEvents.register(EntityLifecycle.ON_END_PLAY);
        ESEvents.register(EntityLifecycle.ON_DESTROYED);
        ESEvents.register(EntityLifecycle.ON_MOUNT_BUILT);
        ESEvents.register(EntityLifecycle.ON_MOUNT_RELEASED);
        ESEvents.register(EntityLifecycle.ON_MOUNT_CHANGED);
        ESEvents.register(PrefabEvents.ON_END_PLAY);
        ESEvents.register(PrefabEvents.ON_DESTROYED);
        ESEvents.register(ComponentEvents.ON_COMPONENT_ACTIVATED);
        ESEvents.register(ComponentEvents.ON_COMPONENT_DEACTIVATED);
        ESEvents.register(EntityRiding.ON_PASSENGER_ADDED);
        ESEvents.register(EntityRiding.ON_PASSENGER_REMOVED);
        ESEvents.register(EntityRiding.ON_STARTED_RIDING);
        ESEvents.register(EntityRiding.ON_STOPPED_RIDING);
        ESEvents.register(EntityRiding.ON_DRIVER_CHANGED);
        ESEvents.register(SequencePlayerEvents.ON_PLAY);
        ESEvents.register(SequencePlayerEvents.ON_PAUSE);
        ESEvents.register(SequencePlayerEvents.ON_STOP);
        ESEvents.register(SequencePlayerEvents.ON_FINISHED);
        ESEvents.register(SequencePlayerEvents.ON_EVENT);
        ESEvents.register(MoverEvents.ON_PRE_SIMULATION_TICK);
        ESEvents.register(MoverEvents.ON_POST_SIMULATION_TICK);
        ESEvents.register(MoverEvents.ON_MOVEMENT_MODE_CHANGED);
        ESEvents.register(MoverEvents.ON_SIMULATION_ROLLBACK);
        ESEvents.register(MoverEvents.ON_TELEPORT_SUCCEEDED);
        ESEvents.register(MoverEvents.ON_TELEPORT_FAILED);
        ESEvents.register(MoverEvents.ON_TRANSITION_TRIGGERED);
        ESEvents.register(MoverEvents.ON_POST_FINALIZE);
        ESEvents.register(PhysicsWake.ON_COMPONENT_WAKE);
        ESEvents.register(PhysicsWake.ON_COMPONENT_SLEEP);
        // a prefab's volumes
        ESEvents.register(ColliderComponent.ON_COMPONENT_BEGIN_OVERLAP);
        ESEvents.register(ColliderComponent.ON_COMPONENT_END_OVERLAP);
        // montages
        ESEvents.register(MontageEvents.STARTED);
        ESEvents.register(MontageEvents.BLENDING_OUT);
        ESEvents.register(MontageEvents.BLENDED_IN);
        ESEvents.register(MontageEvents.ENDED);
        ESEvents.register(MontageEvents.SECTION_CHANGED);
        ESEvents.register(MontageEvents.NOTIFY_BEGIN);
        ESEvents.register(MontageEvents.NOTIFY_END);
        // the ability system
        ESEvents.register(AbilitySystemComponent.ON_TAG_CHANGED);
        ESEvents.register(AbilitySystemComponent.ON_GAMEPLAY_EFFECT_APPLIED_TO_SELF);
        ESEvents.register(AbilitySystemComponent.ON_GAMEPLAY_EFFECT_APPLIED_TO_TARGET);
        ESEvents.register(AbilitySystemComponent.ON_ACTIVE_GAMEPLAY_EFFECT_ADDED);
        ESEvents.register(AbilitySystemComponent.ON_GAMEPLAY_EFFECT_REMOVED);
        ESEvents.register(AbilitySystemComponent.ON_PERIODIC_GAMEPLAY_EFFECT_EXECUTED);
        ESEvents.register(AbilitySystemComponent.ON_GAMEPLAY_EFFECT_BLOCKED_BY_IMMUNITY);
        // the mover
        ESEvents.register(MovementComponent.ON_GAMEPLAY_TAG_ADDED);
        ESEvents.register(MovementComponent.ON_GAMEPLAY_TAG_REMOVED);
        ESEvents.register(MovementComponent.ON_MOVEMENT_IMPACT);
        ESEvents.register(MovementComponent.ON_BASED_MOVEMENT_APPLIED);
        ESEvents.register(WarpEvents.ON_WARP_BEGIN);
        ESEvents.register(WarpEvents.ON_WARP_UPDATE);
        ESEvents.register(WarpEvents.ON_WARP_END);
        ESEvents.register(WarpEvents.ON_ROOT_MOTION);
        ESEvents.register(WarpEvents.ON_WARP_CONDITION);
        // not PlayerInputComponent.ON_INPUT_ACTION: its entry is the Input Action node, with a pin per trigger
        // event — Unreal's K2Node_EnhancedInputAction, which is not a component event either
        // AI and navigation (doc 50 §5.11)
        ESEvents.register(AIControllerComponent.ON_MOVE_COMPLETED);
        ESEvents.register(NavigationPath.ON_PATH_UPDATED);
        ESEvents.register(NavLinkComponent.ON_SMART_LINK_REACHED);
        // perception (doc 50 §6)
        ESEvents.register(AIPerceptionComponent.ON_PERCEPTION_UPDATED);
        ESEvents.register(AIPerceptionComponent.ON_TARGET_PERCEPTION_UPDATED);
        ESEvents.register(AIPerceptionComponent.ON_TARGET_PERCEPTION_INFO_UPDATED);
        ESEvents.register(AIPerceptionComponent.ON_TARGET_PERCEPTION_FORGOTTEN);
        // a target lock (doc 87 §17)
        ESEvents.register(LockOnComponent.ON_LOCKED_ON);
        ESEvents.register(LockOnComponent.ON_LOCKED_OFF);
        // state trees (doc 52)
        ESEvents.register(StateTreeComponent.ON_STATE_TREE_RUN_STATUS_CHANGED);
        // a pose source's physics (doc 56 §20)
        ESEvents.register(PoseSourceComponent.ON_CONSTRAINT_BROKEN);
        ESEvents.register(PoseSourceComponent.ON_PLASTIC_DEFORMATION);
        // a physics constraint's (doc 56 §21.7 #8)
        ESEvents.register(PhysicsConstraintComponent.ON_CONSTRAINT_BROKEN);
        ESEvents.register(PhysicsConstraintComponent.ON_PLASTIC_DEFORMATION);
        // a Control Rig component's rig starting, building itself and solving (doc 70 §13.12)
        ControlRigComponent.events().forEach(ESEvents::register);
        // a target actor's reticle
        ESEvents.register(WorldReticleComponent.ON_VALID_TARGET_CHANGED);
        ESEvents.register(WorldReticleComponent.ON_TARGETING_AN_ACTOR);
        ESEvents.register(WorldReticleComponent.ON_PARAMETERS_INITIALIZED);
        ESEvents.register(WorldReticleComponent.ON_SET_MATERIAL_PARAM_FLOAT);
        ESEvents.register(WorldReticleComponent.ON_SET_MATERIAL_PARAM_VECTOR);
    }
}
