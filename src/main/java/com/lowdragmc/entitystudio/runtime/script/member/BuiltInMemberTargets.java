package com.lowdragmc.entitystudio.runtime.script.member;

import com.lowdragmc.entitystudio.core.effects.ExecutionContext;
import com.lowdragmc.entitystudio.core.effects.ExecutionOutput;
import com.lowdragmc.entitystudio.core.movement.MovementSettings;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsType;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsTypes;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystems;
import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.CollisionLease;
import com.lowdragmc.entitystudio.runtime.combat.DamageEvents;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import com.lowdragmc.entitystudio.runtime.fx.FxPlayer;
import com.lowdragmc.entitystudio.runtime.input.ScriptInputHost;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.prefab.ESTimers;
import com.lowdragmc.entitystudio.runtime.prefab.ESTransform;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.script.BoundEvents;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsCalculationGraph;
import com.lowdragmc.entitystudio.runtime.script.EsCalculationNodes;
import com.lowdragmc.entitystudio.runtime.script.EsFunctionGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.LatentHost;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptTaskHost;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpings;
import com.lowdragmc.entitystudio.runtime.warp.WarpEvents;
import com.lowdragmc.kilagraph.graph.type.KGTypeHandles;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;

/**
 * The targets of this mod's own script classes that are not simply "the component, found at or below the
 * object" ({@link MemberTargets}). Registered in common setup, before a script can run; another mod
 * registers its classes' the same way, in its own setup.
 */
public final class BuiltInMemberTargets {

    private BuiltInMemberTargets() {}

    public static void register() {
        // the run's own queries — which copy, which object, which world — are asked of the run itself, Unreal's
        // hidden WorldContext; with no run behind a pull, of the standalone context, as the nodes answered before
        MemberTargets.register(ScriptContext.class, MemberTargets.fromRun(context -> context, true));
        // what a graph bound is its host's — the script component's, or an ability activation's — as the run's own
        MemberTargets.register(
                BoundEvents.class,
                MemberTargets.fromRun(
                        context -> {
                            LatentHost host = context.latent();
                            return host == null ? null : host.boundEvents();
                        },
                        false));
        // a sense written as a graph is its graph's run — Unreal's self in a Blueprint sense — and nowhere else
        MemberTargets.register(
                com.lowdragmc.entitystudio.runtime.ai.perception.ScriptSense.class,
                MemberTargets.onlyIn(
                        com.lowdragmc.entitystudio.runtime.script.EsSenseGraph.class,
                        MemberTargets.fromRun(
                                context -> {
                                    com.lowdragmc.entitystudio.runtime.script.EsSenseNodes.Run run = context.extra(
                                            com.lowdragmc.entitystudio.runtime.script.EsSenseNodes.Run.class);
                                    return run == null ? null : run.sense();
                                },
                                true)));
        // a tree's timers are the tree the script runs on — there is no other one to aim at, as Unreal's timer
        // functions take a hidden WorldContext; off a tree (the editor drawing pins) there are none, silently
        MemberTargets.register(
                ESTimers.class,
                MemberTargets.fromRun(
                        context -> {
                            PrefabInstance tree = context.tree();
                            return tree == null ? null : tree.timers();
                        },
                        true));
        // an object's transform is aimed at by the object — or a component, meaning the object it sits on — as the
        // transform nodes always were; unwired, the script's own
        MemberTargets.register(
                ESTransform.class,
                MemberTargets.adapted(
                        EsScriptTypeHandles.TARGET,
                        value -> value instanceof ESTarget target && target.targetObject() != null
                                ? target.targetObject().transform()
                                : null,
                        context ->
                                context.owner() == null ? null : context.owner().transform(),
                        Component.translatable("es.node.member.target.transform")));
        // a body is picked by its entity, as Unreal's actor-level collision functions are aimed at the actor;
        // unwired, the body this script runs on
        MemberTargets.register(
                Body.class,
                MemberTargets.adapted(
                        KGTypeHandles.ENTITY,
                        value -> value instanceof Entity entity ? Body.of(entity) : null,
                        context -> context.hostEntity(),
                        Component.translatable("es.node.member.target.body")));
        // FX exist only where something draws: a server's tree has an UnknownComponent in the player's place
        // and hands out no playbacks, and a node aimed at either there is a deliberate no-op, not a mistake
        MemberTargets.register(FxPlayer.class, MemberTargets.components(true));
        MemberTargets.register(FxHandle.class, MemberTargets.plain(true));
        // a renderer's bounds and culling, the FX player's among them — which is the same no-op on a server
        MemberTargets.register(
                com.lowdragmc.entitystudio.runtime.prefab.BoundedRenderer.class, MemberTargets.components(true));
        // returning a lease that is not there is harmless by the lease's own contract
        MemberTargets.register(CollisionLease.class, MemberTargets.plain(true));
        // a body's motion warping is its own, wherever on it the script is: a weapon's warps its wearer, as the
        // warp nodes always found it — Unreal's is on the actor, beside the character movement it bends
        MemberTargets.register(
                MotionWarpingComponent.class,
                MemberTargets.searched(MotionWarpings::of, "add the Motion Warping component to the prefab"));
        // a body's ability system the same way: a weapon's script asks its wearer's tags and applies its wearer's
        // effects, as every ability, tag and effect node found it — Unreal's is on the actor
        MemberTargets.register(
                AbilitySystemComponent.class,
                MemberTargets.searched(
                        AbilitySystems::of,
                        "add the Ability System component to the prefab whose gameplay state this is meant to touch"));
        // an ability's functions as Unreal's UGameplayAbility has them (doc 52 §4.18.7): each — Get Cooldown Time
        // Remaining,
        // Commit Ability, End Ability, Send Gameplay Event alike, as a native function's C++ protected section
        // restricts
        // nothing in a Blueprint (EdGraphSchema_K2.cpp:773-778) — is called on any ability wired into its Target pin,
        // from
        // any graph, and on the run's own in an ability's graph when the pin is left alone (Unreal's self); the
        // activation
        // an ability task waits in is the run's own, with no pin, in an ability's graph alone — quiet with no
        // activation
        // behind the run (the editor drawing pins)
        java.util.function.Function<com.lowdragmc.entitystudio.runtime.script.ScriptContext, Object> running =
                context -> context.latent() instanceof AbilityActivation run ? run : null;
        MemberTargets.register(
                AbilityActivation.class,
                MemberTargets.perGraph(
                        EsAbilityGraph.class, MemberTargets.pinOrRun(running), MemberTargets.plain(false)));
        MemberTargets.registerOwn(
                AbilityActivation.class,
                MemberTargets.onlyIn(EsAbilityGraph.class, MemberTargets.fromRun(running, true)));
        // what holds a run's tasks — Unreal's IGameplayTaskOwnerInterface — in the graphs whose runs hold them: where a
        // task function is offered at all (ScriptMembers.holdsTasks), and what a task of another mod's takes, hidden,
        // to
        // end itself by. An ability's activation, a character script's component, a state tree task's or evaluator's
        // node
        // run; not a function graph's run — a calculation's, a state tree condition's or consideration's — which runs
        // through and is gone, as Unreal offers no latent node in a function
        MemberTargets.register(
                ScriptTaskHost.class,
                MemberTargets.onlyIn(
                        EsScriptGraph.class,
                        MemberTargets.notIn(
                                EsFunctionGraph.class,
                                MemberTargets.fromRun(
                                        context -> context.latent() instanceof ScriptTaskHost host ? host : null,
                                        true))));
        // what a formula reads and what it writes are its run's, in a calculation's graph alone — Unreal's execution
        // parameters and output, handed to Execute
        MemberTargets.register(
                ExecutionContext.class,
                MemberTargets.onlyIn(
                        EsCalculationGraph.class,
                        MemberTargets.fromRun(
                                context -> {
                                    EsCalculationNodes.Run run = context.extra(EsCalculationNodes.Run.class);
                                    return run == null ? null : run.context();
                                },
                                true)));
        MemberTargets.register(
                ExecutionOutput.class,
                MemberTargets.onlyIn(
                        EsCalculationGraph.class,
                        MemberTargets.fromRun(
                                context -> {
                                    EsCalculationNodes.Run run = context.extra(EsCalculationNodes.Run.class);
                                    return run == null ? null : run.output();
                                },
                                true)));
        // the two questions a warp asks a script are answered by the run of the entry that asked them; anywhere
        // else there is nothing to answer, and saying so is the rule's own warning
        MemberTargets.register(
                WarpEvents.RootMotionCall.class,
                MemberTargets.fromRun(context -> context.extra(WarpEvents.RootMotionCall.class), false));
        MemberTargets.register(
                WarpEvents.ConditionCall.class,
                MemberTargets.fromRun(context -> context.extra(WarpEvents.ConditionCall.class), false));
        // the damage an On Damage Incoming offers is refused or changed there alone — and a call anywhere else is said
        MemberTargets.register(
                DamageEvents.Incoming.class,
                MemberTargets.fromRun(context -> context.extra(DamageEvents.Incoming.class), false));
        // the input component a handler runs for is its own, wherever in the tree the script is; elsewhere one at or
        // below the script's object, as any component's
        MemberTargets.register(
                PlayerInputComponent.class,
                MemberTargets.runFirst(
                        context -> context.extra(ScriptInputHost.class), MemberTargets.components(false)));
        // what steers a body is found from the body — wired, else the one the hit this run answers struck, else the
        // run's own — on every call, as the movement nodes aim: steering changes hands with what is mounted. A rider
        // keeps theirs, as the input and /es lock find it: the view is still theirs to aim, and to lock
        MemberTargets.register(
                ControllerComponent.class,
                MemberTargets.drivingBody(
                        (body, owner) -> ESEntityRuntime.drivingController(body),
                        "add a Controller component to the prefab (Player Input brings one)"));
        // the mover driving a body, the same way: a knock-up, a cleanse, a question about the air are all asked of
        // "that body", and which mover drives it is its mounts' business
        // — except in an Animation Blueprint's graph, whose pin takes the mover itself, as Unreal's takes a
        // UMoverComponent: Get Owning Movement (TryGetPawnOwner()->GetMovementComponent()) or a variable holding one
        MemberTargets.register(
                MovementComponent.class,
                MemberTargets.perGraph(
                        com.lowdragmc.entitystudio.runtime.eventgraph.EsEventGraph.class,
                        com.lowdragmc.entitystudio.runtime.eventgraph.AnimationBlueprintTargets.mover(),
                        MemberTargets.drivingBody(
                                (body, owner) -> DrivenEntities.drivingMover(body),
                                "add a movement component to the prefab (a body riding something is moved by what it rides, "
                                        + "not its own)")));
        // what an Animation Blueprint asks about itself is its run's, in its own graph alone — Unreal's AnimInstance
        // self, no pin
        MemberTargets.register(
                com.lowdragmc.entitystudio.runtime.eventgraph.AnimationBlueprintRun.class,
                com.lowdragmc.entitystudio.runtime.eventgraph.AnimationBlueprintTargets.blueprint());
        // a mover's settings bundle of the member's own class — Unreal's FindSharedSettings_Mutable, and then its
        // BlueprintReadWrite fields — found through the mover driving the body
        MemberTargets.register(
                MovementSettings.class,
                MemberTargets.drivingBody(
                        (body, owner) -> {
                            MovementComponent mover = DrivenEntities.drivingMover(body);
                            MovementSettingsType<?> type = mover == null ? null : MovementSettingsTypes.byClass(owner);
                            return type == null ? null : mover.settings().get(type);
                        },
                        "add a movement component to the prefab, with a mode that uses these settings (a body riding something "
                                + "is moved by what it rides, not its own)"));
    }
}
