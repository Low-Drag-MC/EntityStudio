package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneTransforms;
import com.lowdragmc.entitystudio.core.animgraph.control.RigidBodySettings;
import com.lowdragmc.entitystudio.core.animgraph.control.RigidBodySolver;
import com.lowdragmc.entitystudio.core.animgraph.control.RigidBodyTeleportType;
import com.lowdragmc.entitystudio.core.physics.PhysicalMaterial;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4fc;
import org.joml.Vector3dc;
import org.joml.Vector3fc;

/**
 * <b>Hair, clothes and charms swung by physics</b> — Unreal's {@code FAnimNode_RigidBody} (RBAN, {@code AnimNode_RigidBody.cpp}),
 * doc 56 §18: a physics asset's bodies on the bones of the pose flowing through, its Simulated bodies (and its Default ones
 * with Use Default As Simulated) swinging, the rest following the animation; the simulated bones written back, blended by
 * the alpha.
 *
 * <p>Unreal's two halves: {@link #preUpdate} on the game thread reads the world — the asset, where the rig is, gravity, the
 * clock — and the evaluation steps a physics world of the node's own ({@link RigidBodySolver}) on whichever thread evaluates
 * the pose. With no solver installed (a server, which evaluates no pose anyway) the pose passes through.
 */
public final class RigidBodyNode extends SkeletalControlNode<RigidBodyNode.State> {

    private final RigidBodySettings settings;
    /** Unreal's {@code OverridePhysicsAsset}: a reference, or empty */
    private final String overrideAsset;
    /** The reference variable a wired Override Physics Asset pin reads, or -1 */
    private final int overrideLane;

    public RigidBodyNode(
            Links links,
            RigidBodySettings settings,
            SettingsPins pins,
            String overrideAsset,
            int overrideLane,
            int stateSlot) {
        super(links, settings, pins, stateSlot);
        this.settings = settings;
        this.overrideAsset = overrideAsset;
        this.overrideLane = overrideLane;
    }

    public static final class State extends SkeletalControlNode.State {
        final RigidBodySolver.Feed feed = new RigidBodySolver.Feed();

        @Nullable
        RigidBodySolver solver;

        boolean solverAsked;
        int baseBone = -1;
        /** Unreal's {@code AccumulatedDeltaTime} */
        float accumulated;
        /** Unreal's {@code bSimulationStarted}: the node has been updated since it was made */
        boolean started;
        /** A reset asked from outside — a jump, another asset — so the incoming pose is not held through it */
        boolean resetAsked;
        /** Unreal's {@code CapturedFrozenPose} */
        @Nullable
        LocalPose frozen;

        boolean frozenHeld;
        /** Unreal's {@code CapturedBoneVelocityPose} */
        @Nullable
        ModelPose velocityPose;

        boolean velocityPoseHeld;

        State(int jointCount) {
            super(jointCount);
        }
    }

    @Override
    protected State newState(AnimGraphBinding binding) {
        return new State(binding.skeleton().jointCount());
    }

    @Override
    protected void initializeBoneReferences(Skeleton skeleton, State state) {
        // Unreal's empty BaseBoneRef is the root
        String name = settings.baseBoneRef.name();
        state.baseBone = name.isEmpty() ? 0 : skeleton.indexOf(name);
    }

    @Override
    protected boolean isValidToEvaluate(Skeleton skeleton, State state) {
        return state.baseBone >= 0;
    }

    @Override
    protected void updateInternal(AnimGraphInstance instance, State state, float dt) {
        state.accumulated += dt;
        // ⚠️ only once it simulates — Unreal's UpdateInternal returns before this while !bEnabled (no asset, switched
        // off): a node that simulates nothing (a server's pose, no asset, out of worlds) must not freeze what comes in
        RigidBodySolver solver = state.solver;
        if (solver != null && solver.isRunning()) {
            state.started = true;
        }
    }

    /** Freeze Incoming Pose On Start: once running, what comes in is not updated — a zero-time update catches it first. */
    @Override
    protected void updateSource(AnimGraphInstance instance, State state, float weight, float dt) {
        if (settings.freezeIncomingPoseOnStart && state.started && !state.resetAsked) {
            if (!state.frozenHeld) {
                super.updateSource(instance, state, weight, 0f);
            }
            return;
        }
        super.updateSource(instance, state, weight, dt);
    }

    @Override
    protected void evaluateSource(AnimGraphInstance instance, State state, LocalPose out) {
        if (settings.freezeIncomingPoseOnStart && state.started) {
            if (!state.resetAsked && state.frozenHeld) {
                out.copyFrom(state.frozen);
            } else {
                super.evaluateSource(instance, state, out);
                if (state.frozen == null) {
                    state.frozen = new LocalPose(out.size());
                }
                state.frozen.copyFrom(out);
                state.frozenHeld = true;
            }
        } else {
            super.evaluateSource(instance, state, out);
        }
        // until it starts, what comes in is kept: the bodies start at the speed it moved at
        if (this.<RigidBodySettings>settings(state).transferBoneVelocities && !state.started) {
            Skeleton skeleton = instance.binding().skeleton();
            if (state.velocityPose == null) {
                state.velocityPose = new ModelPose(skeleton.jointCount());
            }
            state.velocityPose.computeFrom(skeleton, out);
            state.velocityPoseHeld = true;
        }
    }

    @Override
    protected void evaluateSkeletalControl(
            AnimGraphInstance instance,
            Skeleton skeleton,
            State state,
            ModelPose model,
            LocalPose local,
            BoneTransforms out) {
        float dt = state.accumulated;
        state.accumulated = 0f;
        // never told where it is (a server's pose, a graph nobody feeds): the pose passes through, nothing is made
        RigidBodySolver solver = state.feed.fed ? solver(state) : null;
        if (solver == null) {
            return;
        }
        solver.evaluate(
                settings(state),
                skeleton,
                state.baseBone,
                model,
                dt,
                state.feed,
                state.velocityPoseHeld ? state.velocityPose : null,
                out);
        state.resetAsked = false;
        if (state.started) {
            state.velocityPoseHeld = false; // Unreal empties it once the simulation has had it
        }
    }

    @Nullable
    private static RigidBodySolver solver(State state) {
        if (!state.solverAsked) {
            state.solverAsked = true;
            state.solver = RigidBodySolver.Provider.create();
        }
        return state.solver;
    }

    // ---- the game thread

    /**
     * <b>The game-thread half</b> — Unreal's {@code PreUpdate}, by whoever owns the graph, every frame, whether or not the
     * node is reached: the asset (Unreal makes the simulation again when it changes), where the rig is, gravity and the
     * clock.
     */
    public void preUpdate(
            AnimGraphInstance instance,
            @Nullable PhysicsAsset asset,
            Map<String, PhysicalMaterial> materials,
            Vector3dc anchor,
            Matrix4fc rigToAnchor,
            Vector3fc gravity,
            double time) {
        State state = state(instance);
        RigidBodySolver.Feed feed = state.feed;
        if (feed.asset != asset) {
            state.resetAsked = true;
        }
        feed.fed = true;
        feed.asset = asset;
        feed.materials = materials;
        feed.anchor.set(anchor);
        feed.rigToAnchor.set(rigToAnchor);
        feed.gravity.set(gravity);
        feed.time = time;
    }

    /**
     * The world around, last in the game-thread half: what it is gathered from — the level and the host, opaque here — and
     * gathered now when the node is set to meet it (Enable World Geometry).
     */
    public void gatherWorld(
            AnimGraphInstance instance,
            @Nullable Object level,
            @Nullable Object host,
            float partialTick,
            float frameSeconds) {
        State state = state(instance);
        RigidBodySolver.Feed feed = state.feed;
        feed.level = level;
        feed.host = host;
        feed.partialTick = partialTick;
        feed.frameSeconds = frameSeconds;
        RigidBodySolver solver = solver(state);
        if (solver != null) {
            solver.gather(settings(state), feed);
        }
    }

    /** Radial pushes on the pose source, for the node's bodies too (Unreal's {@code PendingRadialForces}); the next step takes them. */
    public void radialForces(AnimGraphInstance instance, List<RigidBodySolver.RadialForce> forces) {
        state(instance).feed.radialForces.addAll(forces);
    }

    /** Where the rig was at {@code time} — once a tick for a host that moves per tick, once a frame otherwise. */
    public void sampleMotion(AnimGraphInstance instance, Vector3dc anchor, Matrix4fc rigToAnchor, double time) {
        state(instance).feed.sample(anchor, rigToAnchor, time);
    }

    /**
     * The host jumped — Unreal's {@code ResetDynamics(TeleportPhysics)}: the bodies are carried along with it, the space's
     * moving forgotten.
     */
    public void teleported(AnimGraphInstance instance) {
        resetDynamics(instance, RigidBodyTeleportType.TeleportPhysics);
    }

    /**
     * Unreal's {@code ResetDynamics}, as {@code ResetAnimInstanceDynamics} calls it: carried along with a jump, or back to
     * the animation, at the next evaluation.
     */
    public void resetDynamics(AnimGraphInstance instance, RigidBodyTeleportType type) {
        State state = state(instance);
        if (type == RigidBodyTeleportType.ResetPhysics) {
            state.feed.reset = true;
        } else {
            state.feed.teleport = true;
        }
        state.feed.samples = 0;
        state.resetAsked = true;
    }

    /**
     * Switched off — Unreal's {@code bDisableRigidBodyAnimNode} or the client's setting: the pose passes through and the
     * simulation is let go, until the next {@link #preUpdate} switches it back on.
     */
    public void disable(AnimGraphInstance instance) {
        State state = state(instance);
        if (state.feed.fed || state.solver != null) {
            release(instance);
            state.feed.fed = false;
        }
    }

    /** The asset this node names for itself — the reference its pin reads when wired — or empty for the pose source's. */
    public String overrideAssetRef(AnimGraphInstance instance) {
        if (overrideLane >= 0) {
            return instance.getRef(overrideLane) instanceof String ref ? ref : "";
        }
        return overrideAsset;
    }

    /** The asset the last {@link #preUpdate} handed in. */
    @Nullable
    public PhysicsAsset asset(AnimGraphInstance instance) {
        return state(instance).feed.asset;
    }

    /** Lets this instance's bodies go — when the graph instance is dropped or its component switched off. */
    public void release(AnimGraphInstance instance) {
        State state = state(instance);
        RigidBodySolver solver = state.solver;
        state.solver = null;
        state.solverAsked = false;
        state.started = false;
        state.frozenHeld = false;
        state.velocityPoseHeld = false;
        state.feed.samples = 0;
        if (solver != null) {
            solver.close();
        }
    }

    /** This instance's simulation, or null before its first evaluation or where none is installed. */
    @Nullable
    public RigidBodySolver solver(AnimGraphInstance instance) {
        return state(instance).solver;
    }

    public RigidBodySettings settings() {
        return settings;
    }
}
