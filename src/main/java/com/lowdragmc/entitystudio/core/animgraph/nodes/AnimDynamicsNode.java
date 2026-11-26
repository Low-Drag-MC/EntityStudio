package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animdynamics.AnimDynamicsSettings;
import com.lowdragmc.entitystudio.core.animdynamics.AnimDynamicsSim;
import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysBodyDefinition;
import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysPlanarLimit;
import com.lowdragmc.entitystudio.core.animdynamics.AnimPhysSphericalLimit;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.wind.WindQuery;
import java.util.List;
import java.util.function.Consumer;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * A run of bones that swings — a braid, a tail, a cape, a skirt — or one body on one bone.
 *
 * <p>Unreal's {@code FAnimNode_AnimDynamics}, and like it a node in the graph: there an
 * {@code FAnimNode_SkeletalControlBase}, which takes an input pose, carries an {@code Alpha} pin, and blends what the
 * solver produced back over what came in ({@code LocalBlendCSBoneTransforms}).
 *
 * <p>It was a component here first, which was the wrong shape: a component runs unconditionally, cannot be blended
 * out and cannot be driven by a variable, so a cape that should go rigid while a character is frozen, or fade in as it
 * is drawn, had nowhere to say so. As a node it is ordered by the graph, takes its alpha from a pin, and can sit under
 * a state machine that only reaches it in some states.
 *
 * <p>The solver needs the rig's world matrix and the world's gravity, and evaluation runs on a worker while the game
 * thread is free to be writing both. So whoever owns the graph does that reading once per frame ({@link #preUpdate}),
 * as Unreal splits {@code PreUpdate} (game thread) from {@code EvaluateSkeletalControl_AnyThread}.
 */
public final class AnimDynamicsNode extends AnimNode {

    private final AnimNode source;
    private final ValuePin alpha;
    private final String rootBone;
    private final String tipBone;
    private final AnimDynamicsSettings settings;
    private volatile List<AnimPhysBodyDefinition> bodies;
    private volatile List<AnimPhysSphericalLimit> sphericalLimits;
    private volatile List<AnimPhysPlanarLimit> planarLimits;

    public AnimDynamicsNode(
            AnimNode source,
            ValuePin alpha,
            String rootBone,
            String tipBone,
            AnimDynamicsSettings settings,
            List<AnimPhysBodyDefinition> bodies,
            List<AnimPhysSphericalLimit> sphericalLimits,
            List<AnimPhysPlanarLimit> planarLimits,
            int stateSlot) {
        super(stateSlot);
        this.source = source;
        this.alpha = alpha;
        this.rootBone = rootBone;
        this.tipBone = tipBone;
        this.settings = settings;
        this.bodies = List.copyOf(bodies);
        this.sphericalLimits = List.copyOf(sphericalLimits);
        this.planarLimits = List.copyOf(planarLimits);
    }

    /** Everything one chain has to remember, per graph instance. */
    public static final class State {
        public final AnimDynamicsSim sim = new AnimDynamicsSim();
        final ModelPose model;
        /** What the last {@link #updateNode} read off the pin, and how long that frame was. */
        float alpha = 1f;

        float deltaSeconds;

        State(int jointCount) {
            model = new ModelPose(jointCount);
        }
    }

    @Override
    protected Object createState(AnimGraphBinding binding) {
        return new State(binding.skeleton().jointCount());
    }

    @Override
    protected void reset(AnimGraphInstance instance) {
        state(instance).sim.reset();
    }

    @Override
    protected void visitChildren(Consumer<AnimNode> visitor) {
        visitor.accept(source);
    }

    @Override
    protected void updateNode(AnimGraphInstance instance, float weight, float dt) {
        State s = state(instance);
        float value = alpha.eval(instance);
        s.alpha = value <= 0f ? 0f : Math.min(value, 1f);
        s.deltaSeconds = dt;
        source.update(instance, weight, dt);
    }

    @Override
    public void evaluate(AnimGraphInstance instance, LocalPose out) {
        source.evaluate(instance, out);
        State s = state(instance);
        // switched off, by the pin or by Unreal's bDoEval: the animation's own pose stands, untouched
        if (!settings.doEval || s.alpha <= RELEVANCY_EPS || !(s.deltaSeconds > 0f)) {
            return;
        }
        Skeleton skeleton = instance.binding().skeleton();
        s.model.computeFrom(skeleton, out);
        // the animated pose is kept only when there is something to blend back to: at alpha 1, the ordinary case, a
        // full pose copy and lerp every frame would be paid for nothing
        LocalPose animated = s.alpha < 1f - RELEVANCY_EPS ? instance.pool().borrow() : null;
        if (animated != null) {
            animated.copyFrom(out);
        }
        boolean applied = s.sim.apply(
                s.deltaSeconds,
                skeleton,
                s.model,
                out,
                rootBone,
                tipBone,
                settings,
                bodies,
                sphericalLimits,
                planarLimits);
        if (animated != null) {
            if (applied) {
                // this pose is the simulated one; walk it back toward the animation by 1 − alpha,
                // which is the same lerp Unreal's LocalBlendCSBoneTransforms does per bone
                out.blendWith(animated, 1f - s.alpha);
            }
            instance.pool().release(animated);
        }
    }

    /**
     * The game-thread half: hands the simulation the rig's place in the world. Called by whoever owns the graph, once
     * per frame, before it is evaluated. A frame without it still evaluates, measuring no travel and no turn (a rig
     * standing still) rather than flinging the chain across the map with a stale matrix.
     *
     * @param rigToWorld   the rig root's full matrix into the level, entity and all
     * @param modelToActor the rig root's matrix into its prefab — Unreal's Actor space
     * @param gravity      blocks per second squared, positive
     */
    public void preUpdate(AnimGraphInstance instance, Matrix4f rigToWorld, Matrix4f modelToActor, float gravity) {
        preUpdate(instance, rigToWorld, modelToActor, gravity, null);
    }

    /**
     * The same, with the level's wind for a chain that feels it (Unreal's {@code bEnableWind}).
     *
     * @param wind the level's wind; null in no level
     */
    public void preUpdate(
            AnimGraphInstance instance,
            Matrix4f rigToWorld,
            Matrix4f modelToActor,
            float gravity,
            @Nullable WindQuery wind) {
        state(instance).sim.measure(rigToWorld, modelToActor, gravity, settings, wind);
    }

    /**
     * The other game-thread reading: where the rig has moved since the last call, over {@code seconds}. On a ticked
     * host it is called once a tick with the tick's own transform, not once a frame with the interpolated one —
     * {@link AnimDynamicsSim#sampleMotion} says what happens otherwise.
     */
    public void sampleMotion(AnimGraphInstance instance, Matrix4f rigToWorld, Matrix4f modelToActor, float seconds) {
        state(instance).sim.sampleMotion(rigToWorld, modelToActor, seconds, settings);
    }

    /** The simulation for one instance of this graph — for the editor's gizmo and for tests. */
    public AnimDynamicsSim sim(AnimGraphInstance instance) {
        return state(instance).sim;
    }

    public String rootBone() {
        return rootBone;
    }

    public String tipBone() {
        return tipBone;
    }

    public AnimDynamicsSettings settings() {
        return settings;
    }

    /** The per-body setup, root first — Unreal's {@code PhysicsBodyDefinitions}. */
    public List<AnimPhysBodyDefinition> bodies() {
        return bodies;
    }

    /** The balls the chain is kept out of (or inside) — Unreal's {@code SphericalLimits}. */
    public List<AnimPhysSphericalLimit> sphericalLimits() {
        return sphericalLimits;
    }

    /** The planes the chain is kept on one side of — Unreal's {@code PlanarLimits}. */
    public List<AnimPhysPlanarLimit> planarLimits() {
        return planarLimits;
    }

    /**
     * Replaces a list on a graph that is already running. Mutable on a compiled node for the reason Unreal's details
     * panel edits a live {@code FAnimNode_AnimDynamics}: a limit is tuned by watching the chain, and recompiling the
     * graph on every keystroke would throw away the simulation state being watched. Every instance of the graph shares
     * the list; a new list is a new identity, which is how the simulation knows to rebuild its bodies.
     */
    public void setBodies(List<AnimPhysBodyDefinition> next) {
        bodies = List.copyOf(next);
    }

    public void setSphericalLimits(List<AnimPhysSphericalLimit> next) {
        sphericalLimits = List.copyOf(next);
    }

    public void setPlanarLimits(List<AnimPhysPlanarLimit> next) {
        planarLimits = List.copyOf(next);
    }

    private State state(AnimGraphInstance instance) {
        return (State) instance.nodeState(stateSlot);
    }
}
