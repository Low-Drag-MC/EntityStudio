package com.lowdragmc.entitystudio.runtime.eventgraph;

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
 *   <li>a <b>mover</b> — the one wired in, and <b>nothing when nothing is</b>, as Unreal's Target pin on a
 *       {@code UMoverComponent} function in an Animation Blueprint has no self to fall back on. The pin takes a mover
 *       reference — {@code Get Owning Movement}, Unreal's {@code TryGetPawnOwner()->GetMovementComponent()}, or an ABP
 *       variable holding one — not an entity, as the old movement nodes' did. No default, by the user's ruling
 *       (doc 14 §7.4.3: 「target 的默认值就是 null 不就行了?」): a fallback would turn "read my mount" into "read
 *       myself" the moment the mount is gone. A mover moving no body is nothing too — an unticked one reports the
 *       airborne numbers it was built with, and is built lazily on first use, which must not happen on a worker;</li>
 *   <li>the <b>blueprint</b> itself — Unreal's AnimInstance {@code self}: no pin, the component running the graph.</li>
 * </ul>
 *
 * <p>Both are quiet: an editor preview has no mover with a body behind it every frame it draws, and a read that finds
 * nothing answers the type's zero, as the old nodes answered it.
 *
 * <p>⚠️ Called on workers: a graph whose nodes are all thread-safe runs there ({@code EsEventGraph.unsafeNodeName}),
 * while the game thread waits at the frame's join — which is what makes a mover's state safe to read from there.
 */
public final class AnimationBlueprintTargets {

    private AnimationBlueprintTargets() {}

    /** The mover wired in, when it is moving a body. */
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
        public Object target(
                @Nullable Object wired,
                @Nullable ScriptContext context,
                Class<?> owner,
                MemberTargets.TargetCache cache) {
            return wired instanceof MovementView view && view.hasBody() && owner.isInstance(view) ? view : null;
        }

        @Override
        public boolean quiet() {
            return true;
        }

        @Override
        public boolean ownWhenUnwired(Class<?> owner) {
            return false;
        }

        @Override
        public Component describe(Class<?> owner, boolean each) {
            return Component.translatable("es.node.member.target.mover", MemberDocs.name(owner));
        }
    };

    // the run's latent host: the blueprint hosts every run of its graph, a wait come back and an event as much as the
    // update
    private static final MemberTargets.Rule BLUEPRINT = MemberTargets.onlyIn(
            EsEventGraph.class,
            MemberTargets.fromRun(com.lowdragmc.entitystudio.runtime.script.ScriptContext::latent, true));
}
