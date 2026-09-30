package com.lowdragmc.entitystudio.runtime.eventgraph;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.runtime.animation.EsVarTypes;
import com.lowdragmc.entitystudio.runtime.movement.MovementView;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.member.MemberDocs;
import com.lowdragmc.entitystudio.runtime.script.member.MemberTargets;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * <b>What a script member is called on from an Animation Blueprint's Event Graph</b> (doc 47) — the two classes an
 * animation graph aims at differently from a script ({@link MemberTargets#perGraph}):
 *
 * <ul>
 *   <li>a <b>mover</b> — the one the blueprint animates, Unreal's {@code TryGetPawnOwner()->GetMovementComponent()}:
 *       the nearest mover above the blueprint in its own tree, and only while it is moving a body — a prefab open in
 *       the editor has a mover that never ticks and reports the airborne numbers it was built with. Its pin takes a
 *       mover reference (an ABP variable, {@code Get Owning Movement}), not an entity, as the old movement nodes' did,
 *       so a rider's blueprint reads its mount's mover by wiring it;</li>
 *   <li>the <b>blueprint</b> itself — Unreal's AnimInstance {@code self}: no pin, the component running the graph.</li>
 * </ul>
 *
 * <p>Both are quiet: an editor preview has no mover with a body behind it every frame it draws, and a read that finds
 * nothing answers the type's zero, as the old nodes answered it.
 *
 * <p>⚠️ Called on workers: a graph whose nodes are all thread-safe runs there ({@code EsEventGraph.unsafeNodeName}).
 * Both read fields the frame's update does not write — the instance's bound mover and component, set before the
 * update on the render thread ({@code AnimationBlueprintComponent.bindGraphToTree}).
 */
public final class AnimationBlueprintTargets {

    private AnimationBlueprintTargets() {
    }

    /** The mover a blueprint animates, or the one wired in. */
    public static MemberTargets.Rule mover() {
        return MOVER;
    }

    /** The blueprint's run the graph is — no pin, and in an Animation Blueprint's graph alone. */
    public static MemberTargets.Rule blueprint() {
        return BLUEPRINT;
    }

    private static final MemberTargets.Rule MOVER = new MemberTargets.Rule() {
        @Override
        public TypeHandle pin(Class<?> owner) {
            return EsVarTypes.handleFor(MovementView.class);
        }

        @Override
        @Nullable
        public Object target(@Nullable Object wired, @Nullable ScriptContext context, Class<?> owner,
                             MemberTargets.TargetCache cache) {
            if (wired != null) {
                return owner.isInstance(wired) ? wired : null;
            }
            AnimationBlueprintRun run = context == null ? null : context.extra(AnimationBlueprintRun.class);
            AnimGraphInstance instance = run == null ? null : run.instance();
            Object source = instance == null ? null : instance.movementSource();
            return source instanceof MovementView view && view.hasBody() && owner.isInstance(view) ? view : null;
        }

        @Override
        public boolean quiet() {
            return true;
        }

        @Override
        public String ownLabel() {
            return "es.node.member.target.owning_movement";
        }

        @Override
        public Component describe(Class<?> owner, boolean each) {
            return Component.translatable("es.node.member.target.animated_mover", MemberDocs.name(owner));
        }
    };

    private static final MemberTargets.Rule BLUEPRINT = MemberTargets.onlyIn(EsEventGraph.class,
            MemberTargets.fromRun(context -> context.extra(AnimationBlueprintRun.class), true));
}
