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
import java.util.List;
import java.util.function.Consumer;
import org.joml.Matrix4f;

/**
 * <b>A run of bones that swings</b> — a braid, a tail, a cape, a skirt — or one body on one bone.
 *
 * <p>Unreal's {@code FAnimNode_AnimDynamics}, and like it this is a <b>node in the graph</b>:
 * {@code FAnimNode_AnimDynamics : FAnimNode_SkeletalControlBase}, which takes an input pose
 * ({@code FComponentSpacePoseLink ComponentPose}) and carries an {@code Alpha} pin, and whose
 * {@code EvaluateComponentSpace_AnyThread} blends what the solver produced back over what came in
 * ({@code Output.Pose.LocalBlendCSBoneTransforms(BoneTransforms, BlendWeight)}).
 *
 * <p>⚠️ It was a component here first, which is the wrong shape and was mine rather than Unreal's: a
 * component runs unconditionally, cannot be blended out, and cannot be driven by a variable — so a
 * cape that should go rigid while a character is frozen, or fade in as it is drawn, had nowhere to
 * say so. As a node it is ordered by the graph, takes its alpha from a pin like everything else, and
 * can sit under a state machine that only reaches it in some states.
 *
 * <h2>⚠️ The half that cannot run here</h2>
 *
 * <p>The solver needs the rig's <b>world</b> matrix and the world's gravity, and this method runs on
 * a worker while the game thread is free to be writing both. So the reading is done for it, once per
 * frame, by whoever owns the graph — {@link #preUpdate} — exactly as Unreal splits
 * {@code PreUpdate} (game thread) from {@code EvaluateSkeletalControl_AnyThread}.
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
        // ⚠️ Kept only when there is something to blend BACK to. At alpha 1 — the ordinary case — a
        // full pose copy and a full lerp per frame would be the whole cost of the feature twice over.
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
     * <b>The game-thread half</b>: hand the simulation the rig's place in the world.
     *
     * <p>Called by whoever owns the graph, once per frame, before it is evaluated. A frame that never
     * gets this still evaluates — the chain simply measures no travel and no turn, which is what a
     * rig standing still looks like, rather than a chain flung across the map by a stale matrix.
     *
     * @param rigToWorld   the rig root's full matrix into the level, entity and all
     * @param modelToActor the rig root's matrix into its prefab — Unreal's Actor space
     * @param gravity      blocks per second squared, positive
     */
    public void preUpdate(AnimGraphInstance instance, Matrix4f rigToWorld, Matrix4f modelToActor, float gravity) {
        state(instance).sim.measure(rigToWorld, modelToActor, gravity, settings);
    }

    /**
     * The other game-thread reading: where the rig has moved to since the last time this was
     * called, over {@code seconds}. ⚠️ On a ticked host this is called <b>once a tick</b> with the
     * tick's own transform, not once a frame with the interpolated one — see
     * {@link AnimDynamicsSim#sampleMotion} for what happens otherwise.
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
     * Replaces a list on a graph that is already running.
     *
     * <p>⚠️ The mutable things on a compiled node, and they are here for the same reason Unreal's
     * details panel edits a live {@code FAnimNode_AnimDynamics} rather than rebuilding the blueprint:
     * a limit is tuned by watching the chain, and recompiling the whole graph on every keystroke
     * would throw the simulation's state away on each one — which is exactly the thing being looked
     * at. Every instance of this graph shares the list, which is what "a property of the node"
     * means; a new list is a new identity, which is how the simulation knows to rebuild its bodies.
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
