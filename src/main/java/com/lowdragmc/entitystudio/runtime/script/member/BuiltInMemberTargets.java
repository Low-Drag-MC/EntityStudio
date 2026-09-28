package com.lowdragmc.entitystudio.runtime.script.member;

import com.lowdragmc.entitystudio.runtime.collision.Body;
import com.lowdragmc.entitystudio.runtime.collision.CollisionLease;
import com.lowdragmc.entitystudio.runtime.fx.FxHandle;
import com.lowdragmc.entitystudio.runtime.fx.FxPlayer;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.prefab.ESTimers;
import com.lowdragmc.entitystudio.runtime.prefab.ESTransform;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.script.BoundEvents;
import com.lowdragmc.entitystudio.runtime.script.EsMotionWarpingNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptTypeHandles;
import com.lowdragmc.entitystudio.runtime.script.LatentHost;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpingComponent;
import com.lowdragmc.entitystudio.runtime.warp.MotionWarpings;
import com.lowdragmc.kilagraph.graph.type.KGTypeHandles;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;

/**
 * The targets of this mod's own script classes that are not simply "the component, found at or below the
 * object" ({@link MemberTargets}). Registered in common setup, before a script can run; another mod
 * registers its classes' the same way, in its own setup.
 */
public final class BuiltInMemberTargets {

    private BuiltInMemberTargets() {
    }

    public static void register() {
        // the run's own queries — which copy, which object, which world — are asked of the run itself, Unreal's
        // hidden WorldContext; with no run behind a pull, of the standalone context, as the nodes answered before
        MemberTargets.register(ScriptContext.class, MemberTargets.fromRun(context -> context, true));
        // what a graph bound is its host's — the script component's, or an ability activation's — as the run's own
        MemberTargets.register(BoundEvents.class, MemberTargets.fromRun(context -> {
            LatentHost host = context.latent();
            return host == null ? null : host.boundEvents();
        }, false));
        // a tree's timers are the tree the script runs on — there is no other one to aim at, as Unreal's timer
        // functions take a hidden WorldContext; off a tree (the editor drawing pins) there are none, silently
        MemberTargets.register(ESTimers.class, MemberTargets.fromRun(context -> {
            PrefabInstance tree = context.tree();
            return tree == null ? null : tree.timers();
        }, true));
        // an object's transform is aimed at by the object — or a component, meaning the object it sits on — as the
        // transform nodes always were; unwired, the script's own
        MemberTargets.register(ESTransform.class, MemberTargets.adapted(EsScriptTypeHandles.TARGET,
                value -> value instanceof ESTarget target && target.targetObject() != null
                        ? target.targetObject().transform() : null,
                context -> context.owner() == null ? null : context.owner().transform(),
                Component.translatable("es.node.member.target.transform")));
        // a body is picked by its entity, as Unreal's actor-level collision functions are aimed at the actor;
        // unwired, the body this script runs on
        MemberTargets.register(Body.class, MemberTargets.adapted(KGTypeHandles.ENTITY,
                value -> value instanceof Entity entity ? Body.of(entity) : null,
                context -> context.hostEntity(), Component.translatable("es.node.member.target.body")));
        // FX exist only where something draws: a server's tree has an UnknownComponent in the player's place
        // and hands out no playbacks, and a node aimed at either there is a deliberate no-op, not a mistake
        MemberTargets.register(FxPlayer.class, MemberTargets.components(true));
        MemberTargets.register(FxHandle.class, MemberTargets.plain(true));
        // returning a lease that is not there is harmless by the lease's own contract
        MemberTargets.register(CollisionLease.class, MemberTargets.plain(true));
        // a body's motion warping is its own, wherever on it the script is: a weapon's warps its wearer, as the
        // warp nodes always found it — Unreal's is on the actor, beside the character movement it bends
        MemberTargets.register(MotionWarpingComponent.class, MemberTargets.searched(MotionWarpings::of,
                "add the Motion Warping component to the prefab"));
        // the two questions a warp asks a script are answered by the run of the entry that asked them; anywhere
        // else there is nothing to answer, and saying so is the rule's own warning
        MemberTargets.register(EsMotionWarpingNodes.RootMotionCall.class,
                MemberTargets.fromRun(context -> context.extra(EsMotionWarpingNodes.RootMotionCall.class), false));
        MemberTargets.register(EsMotionWarpingNodes.ConditionCall.class,
                MemberTargets.fromRun(context -> context.extra(EsMotionWarpingNodes.ConditionCall.class), false));
    }
}
