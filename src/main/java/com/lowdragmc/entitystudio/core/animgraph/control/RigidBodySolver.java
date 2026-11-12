package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.entitystudio.core.physics.PhysicalMaterial;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.Vector3f;

/**
 * <b>What steps a Rigid Body node's bodies</b> (doc 56 §18) — Unreal's ImmediatePhysics simulation behind a seam: core has
 * no physics engine, the client installs MineBox3D's ({@code RigidBodySimulation}). With none installed — a server, a unit
 * test — the node passes its pose through: it runs on clients only (the user's ruling, §18.4).
 */
public interface RigidBodySolver extends AutoCloseable {

    /** Where solvers come from: one per node per graph instance, made the first time it is evaluated. */
    final class Provider {
        @Nullable
        private static volatile Supplier<RigidBodySolver> factory;
        /** Unreal's {@code p.RigidBodyNode}: whether Rigid Body nodes simulate at all here (a client's setting) */
        private static volatile BooleanSupplier enabled = () -> true;

        private Provider() {}

        public static void install(@Nullable Supplier<RigidBodySolver> made) {
            factory = made;
        }

        public static void installSwitch(BooleanSupplier on) {
            enabled = on;
        }

        /** Whether Rigid Body nodes may simulate here now. */
        public static boolean enabled() {
            return factory != null && enabled.getAsBoolean();
        }

        @Nullable
        public static RigidBodySolver create() {
            Supplier<RigidBodySolver> made = factory;
            return made == null ? null : made.get();
        }
    }

    /** How many tick samples of the rig's place a feed keeps: a speed needs two, a change of speed three. */
    int SAMPLES = 3;

    /**
     * One radial push — Unreal's {@code FPendingRadialForces}: from a world point, within a radius, {@code linear} fading to
     * nothing at the edge; an impulse or a force (lasting a tick, as Unreal's lasts its tick); {@code ignoreMass} a change
     * of speed (or an acceleration) for each body rather than the strength shared out by mass. {@code time}: the feed's
     * clock when it was handed over, so one no step took in time is let go.
     */
    record RadialForce(
            double x,
            double y,
            double z,
            float radius,
            float strength,
            boolean linear,
            boolean ignoreMass,
            boolean impulse,
            double time) {}

    /**
     * What the game thread tells a node before it is evaluated — Unreal's {@code PreUpdate}: the asset to build from, the
     * rig's place in the world, gravity, the world's clock. Written on the game thread, read by the evaluation that follows
     * in the same frame; a deferred step copies what it needs.
     */
    final class Feed {
        public boolean fed;

        @Nullable
        public PhysicsAsset asset;
        /** The asset's physical materials by reference, looked up when the asset was */
        public Map<String, PhysicalMaterial> materials = Map.of();
        /**
         * The rig's place this frame: a whole block near it, double, and the rig from there. ⚠️ Not one float matrix: a
         * float's resolution a million blocks out is 6 cm (see {@code PrefabInstance.hostToWorld}).
         */
        public final Vector3d anchor = new Vector3d();

        public final Matrix4f rigToAnchor = new Matrix4f();
        /** The world's gravity, blocks/s² — Unreal's movement component's */
        public final Vector3f gravity = new Vector3f(0, -32, 0);
        /** Unreal's {@code WorldTimeSeconds}, for {@code EvaluationResetTime} */
        public double time;
        /** Unreal's {@code ResetDynamics(ETeleportType::TeleportPhysics)}: the host jumped; taken by the next evaluation */
        public boolean teleport;
        /** Unreal's {@code ResetDynamics(ETeleportType::ResetPhysics)}: back to the animation; taken by the next evaluation */
        public boolean reset;
        /**
         * What the world around is gathered from (Enable World Geometry, 3b): the level, or null in a preview; the entity the
         * graph is on, or null — it, what it rides and what rides it are never met. Opaque here: core has no Minecraft.
         */
        @Nullable
        public Object level;

        @Nullable
        public Object host;
        /** The frame's place between ticks: where the level's moving bodies are drawn */
        public float partialTick = 1;
        /** How long this frame is, seconds: what a copy of a moving body is driven to its place over */
        public float frameSeconds;
        /**
         * The radial pushes the pose source was given, until a step takes them — Unreal's {@code PendingRadialForces},
         * which a node applies to its own bodies too. ⚠️ Kept to the step, not the frame: a frame that does not step (a reset,
         * a node not reached) would lose an impulse
         */
        public final List<RadialForce> radialForces = new ArrayList<>();

        /**
         * The rig's place once a tick (a preview's once a frame), newest last — what the space's speed and change of speed
         * are worked out from. ⚠️ Not from the frames: a host moves per tick and is drawn on a straight line between, and
         * the frame clock is not the tick clock, so speeds read off frames jitter by the difference (the lesson
         * {@code AnimDynamicsSim.sampleMotion} learnt).
         */
        public final Vector3d[] sampleAnchors = {new Vector3d(), new Vector3d(), new Vector3d()};

        public final Matrix4f[] sampleRigs = {new Matrix4f(), new Matrix4f(), new Matrix4f()};
        public final double[] sampleTimes = new double[SAMPLES];
        /** How many of the samples are real, up to {@link #SAMPLES}; 0 after a jump */
        public int samples;

        /** Takes a sample: the oldest falls off. */
        public void sample(Vector3dc anchor, Matrix4fc rigToAnchor, double time) {
            Vector3d a = sampleAnchors[0];
            Matrix4f m = sampleRigs[0];
            for (int i = 0; i < SAMPLES - 1; i++) {
                sampleAnchors[i] = sampleAnchors[i + 1];
                sampleRigs[i] = sampleRigs[i + 1];
                sampleTimes[i] = sampleTimes[i + 1];
            }
            sampleAnchors[SAMPLES - 1] = a.set(anchor);
            sampleRigs[SAMPLES - 1] = m.set(rigToAnchor);
            sampleTimes[SAMPLES - 1] = time;
            samples = Math.min(samples + 1, SAMPLES);
        }
    }

    /**
     * Unreal's {@code PreUpdate} world half, on the game thread after the feed is written: what of the world the bodies may
     * meet gathered into the simulation — Enable World Geometry ({@code UpdateWorldGeometry}, {@code CollectWorldObjects}).
     */
    default void gather(RigidBodySettings settings, Feed feed) {}

    /**
     * Unreal's {@code EvaluateSkeletalControl_AnyThread} past the node's gates: reset or step, then the simulated bones'
     * matrices into {@code out}, model space. On the evaluating thread.
     *
     * @param baseBone     the joint {@code BaseBoneRef} names, for Base Bone Space
     * @param dt           what the node's updates added up to since it was last evaluated (Unreal's
     *                     {@code AccumulatedDeltaTime})
     * @param velocityPose the pose kept for Transfer Bone Velocities, model space, or null
     */
    void evaluate(
            RigidBodySettings settings,
            Skeleton skeleton,
            int baseBone,
            ModelPose input,
            float dt,
            Feed feed,
            @Nullable ModelPose velocityPose,
            BoneTransforms out);

    /** What a debugger shows: the bodies, the last frame's steps and their time, and what of the world is in. */
    record Stats(
            int bodies,
            int simulated,
            int steps,
            float stepMillis,
            boolean deferred,
            int terrainSections,
            int entityProxies,
            int bodyCopies) {
        public static final Stats NONE = new Stats(0, 0, 0, 0, false, 0, 0, 0);
    }

    Stats stats();

    /** Unreal's {@code bEnabled}: there are bodies to simulate, so the node's evaluation runs physics. */
    default boolean isRunning() {
        return false;
    }

    /** Lets the bodies go; any thread. */
    @Override
    void close();
}
