package com.lowdragmc.entitystudio.runtime.player;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipBinding;
import com.lowdragmc.entitystudio.core.clip.SampleCursors;
import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.core.cloth.ClothBones;
import com.lowdragmc.entitystudio.core.cloth.ClothBuild;
import com.lowdragmc.entitystudio.core.cloth.ClothRenderMapping;
import com.lowdragmc.entitystudio.core.cloth.ClothSimulation;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.HashMap;
import java.util.Map;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * The built-in player's cape (doc 72 §9) on the model's own skeleton, clips and body boxes, the body moved as a player
 * moves: at rest it hangs tipped out as vanilla's does, it streams out behind a walk and further behind a sprint about as
 * far as vanilla swings its own, it settles again, and crouched it lies over the back instead of cutting into it. Its
 * drawn box, rebuilt off the sheet as the drawing does, never goes into the body. Then what it costs a frame.
 */
class PlayerCapeTest {

    private static final float DT = 1 / 60f;
    /** Minecraft's, as a player falls: 0.08 blocks a tick, squared. */
    private static final Vector3f GRAVITY = new Vector3f(0, -32, 0);

    private static final Vector3f STILL_AIR = new Vector3f();

    private static final float WALK = 4.317f;
    private static final float SPRINT = 5.612f;

    /** What the drawn box may sink into a body box, pixels: float noise, not a face inside the body. */
    private static final float SINK = 0.05f;

    @Test
    void itHangsStreamsSettlesAndLiesOverABentBack() {
        Body body = new Body();
        Phase rest = body.phase("idle", 0, 2f);
        assertTrue(rest.endAngle > 2f && rest.endAngle < 8f, "at rest tipped out as vanilla's 6: " + rest);

        Phase walk = body.phase("trot_forward", WALK, 2f);
        assertTrue(walk.meanAngle > 25f && walk.meanAngle < 55f, "streams out behind a walk: " + walk);
        Phase stopped = body.phase("idle", 0, 1.5f);
        assertTrue(stopped.endAngle < 12f, "and falls back once the body stops: " + stopped);

        Phase sprint = body.phase("sprint_forward", SPRINT, 2f);
        assertTrue(sprint.meanAngle > walk.meanAngle + 5f && sprint.meanAngle < 75f, "further at a sprint: " + sprint);
        body.phase("idle", 0, 1.5f);

        // crouched, the chest leans 44 degrees into the cape: a board standing off the back would be 50 out
        Phase crouched = body.phase("sneak_idle", 0, 2f);
        Phase crouchWalk = body.phase("sneak_forward", 1.3f, 2f);
        assertTrue(crouched.endAngle < 40f && crouchWalk.meanAngle < 40f, "lies over the bent back: " + crouched);

        for (Phase phase : new Phase[] {rest, walk, stopped, sprint, crouched, crouchWalk}) {
            assertTrue(phase.drawnClearance > -SINK, "the drawn cape stays out of the body: " + phase);
        }
    }

    /**
     * A frame of the cape — the step with its five body boxes — allocates nothing, and what it costs a player is
     * printed: the cape is simulated only while it is drawn, so a player with no cape, or wearing an elytra, costs none.
     */
    @Test
    void aFrameOfItAllocatesNothing() {
        ThreadMXBean threads = ManagementFactory.getThreadMXBean() instanceof ThreadMXBean bean ? bean : null;
        Assumptions.assumeTrue(
                threads != null && threads.isThreadAllocatedMemoryEnabled(),
                "this JVM cannot measure per-thread allocation");
        Body body = new Body();
        body.phase("trot_forward", WALK, 5f);
        long id = Thread.currentThread().threadId();
        long before = threads.getThreadAllocatedBytes(id);
        long allocated = 0;
        long nanos = 0;
        for (int f = 0; f < 1000; f++) {
            body.pose(f * DT);
            body.z -= WALK * DT;
            long start = System.nanoTime();
            long bytes = threads.getThreadAllocatedBytes(id);
            body.step();
            allocated += threads.getThreadAllocatedBytes(id) - bytes;
            nanos += System.nanoTime() - start;
        }
        System.out.printf(
                "[player cape] %d particles, %d body boxes: %d ns a frame, %d bytes in 1000 frames (%d with posing)%n",
                body.sim.particleCount(),
                body.collision.bodies.size(),
                nanos / 1000,
                allocated,
                threads.getThreadAllocatedBytes(id) - before);
        assertTrue(allocated < 8_000, "a thousand frames allocated " + allocated + " bytes");
    }

    private record Phase(String name, float meanAngle, float endAngle, float drawnClearance) {
        @Override
        public String toString() {
            return String.format(
                    "%s: mean %.1f, at the end %.1f degrees out from the back; drawn %.2f px off the body",
                    name, meanAngle, endAngle, drawnClearance);
        }
    }

    /** The cape on the model's rig, posed by its clips, its origin moved forward as a player walks. */
    private static final class Body {
        final Skeleton skeleton = PlayerModelAssets.INSTANCE.skeleton();
        final Mesh mesh =
                PlayerModelAssets.INSTANCE.find(ESAssetKinds.MESH, PlayerModelAssets.meshRef(PlayerModelAssets.CLOAK));
        final ClothAsset cape = PlayerModelAssets.INSTANCE.find(ESAssetKinds.CLOTH, PlayerModelAssets.CLOAK_CLOTH);
        final PhysicsAsset collision =
                PlayerModelAssets.INSTANCE.find(ESAssetKinds.PHYSICS_ASSET, PlayerModelAssets.CLOAK_COLLISION);
        final ClothBuild build = ClothBuild.of(cape, mesh, skeleton);
        final ClothSimulation sim = new ClothSimulation(build);
        final String[] names = new String[skeleton.jointCount()];
        final Matrix4f[] matrices = new Matrix4f[skeleton.jointCount()];
        final ClothBones bones = ClothBones.of(names, matrices);
        final LocalPose pose = new LocalPose(skeleton.jointCount());
        final ModelPose model = new ModelPose(skeleton.jointCount());
        final Map<String, ClipBinding> bindings = new HashMap<>();
        final Map<String, SampleCursors> cursors = new HashMap<>();
        final Matrix4f modelToSim = new Matrix4f();
        final Matrix4f[] inverse = new Matrix4f[skeleton.jointCount()];
        final float[] rebuilt = new float[6];
        final int top, bottom;
        Clip clip;
        double z;
        float clock;

        Body() {
            for (int i = 0; i < names.length; i++) {
                names[i] = skeleton.joint(i).name();
                matrices[i] = new Matrix4f();
                inverse[i] = new Matrix4f();
            }
            sim.setPhysicsAsset(collision);
            top = middle(true);
            bottom = middle(false);
        }

        /** Seconds of a clip, moving forward ({@code -Z}: the cape hangs at {@code +Z}) at {@code speed}. */
        Phase phase(String clipName, float speed, float seconds) {
            clip = PlayerModelAssets.INSTANCE.clips().get(clipName);
            bindings.computeIfAbsent(clipName, n -> ClipBinding.bind(clip, skeleton));
            cursors.computeIfAbsent(clipName, n -> new SampleCursors(clip));
            int frames = Math.round(seconds / DT);
            float sum = 0, angle = 0, clearance = Float.MAX_VALUE;
            for (int f = 0; f < frames; f++) {
                clock += DT;
                z -= speed * DT;
                pose(clock);
                step();
                angle = angle();
                sum += angle;
                if (f > 5) {
                    clearance = Math.min(clearance, drawnClearance());
                }
            }
            return new Phase(clipName, sum / frames, angle, clearance / PlayerCape.PIXEL);
        }

        void pose(float time) {
            skeleton.copyBindPoseTo(pose);
            String name = clip.name();
            clip.sample(time, bindings.get(name), pose, cursors.get(name));
            model.computeFrom(skeleton, pose);
            for (int i = 0; i < names.length; i++) {
                matrices[i].set(model.matrix(i));
            }
        }

        void step() {
            sim.prepare(DT, modelToSim, 0, 0, z, GRAVITY, STILL_AIR);
            sim.simulate(bones);
        }

        /** How far out from straight down the cape's foot is from its top, degrees; out behind is positive. */
        float angle() {
            float[] at = sim.positions();
            float down = at[3 * top + 1] - at[3 * bottom + 1];
            float out = at[3 * bottom + 2] - at[3 * top + 2];
            return (float) Math.toDegrees(Math.atan2(out, down));
        }

        /** How far the drawn box, rebuilt off the sheet, is outside the body's boxes at its deepest, blocks. */
        float drawnClearance() {
            for (int i = 0; i < names.length; i++) {
                matrices[i].invert(inverse[i]);
            }
            ClothRenderMapping mapping = build.renderMapping();
            float worst = Float.MAX_VALUE;
            for (int v = 0; v < mapping.vertexCount(); v++) {
                mapping.reconstruct(sim.positions(), sim.normals(), 1f, v, rebuilt);
                worst = Math.min(worst, clearance(rebuilt[0], rebuilt[1], rebuilt[2]));
            }
            return worst;
        }

        float clearance(float x, float y, float zIn) {
            float worst = Float.MAX_VALUE;
            Vector3f local = new Vector3f();
            for (PhysicsBody part : collision.bodies) {
                int joint = skeleton.indexOf(part.bone);
                for (PhysicsShape shape : part.shapes) {
                    inverse[joint].transformPosition(x, y, zIn, local).sub(shape.center);
                    float dx = Math.abs(local.x) - shape.halfExtents.x;
                    float dy = Math.abs(local.y) - shape.halfExtents.y;
                    float dz = Math.abs(local.z) - shape.halfExtents.z;
                    float outside = (float) Math.sqrt(sq(Math.max(dx, 0)) + sq(Math.max(dy, 0)) + sq(Math.max(dz, 0)));
                    worst = Math.min(worst, outside + Math.min(Math.max(dx, Math.max(dy, dz)), 0));
                }
            }
            return worst;
        }

        /** The particle in the middle of the cape's top or bottom edge, by where it rests. */
        int middle(boolean ofTop) {
            float[] rest = build.positions();
            float high = Float.NEGATIVE_INFINITY, low = Float.POSITIVE_INFINITY;
            for (int i = 1; i < rest.length; i += 3) {
                high = Math.max(high, rest[i]);
                low = Math.min(low, rest[i]);
            }
            float y = ofTop ? high : low;
            int best = 0;
            float nearest = Float.MAX_VALUE;
            for (int i = 0; i < rest.length / 3; i++) {
                float d = Math.abs(rest[3 * i]) + Math.abs(rest[3 * i + 1] - y);
                if (d < nearest) {
                    nearest = d;
                    best = i;
                }
            }
            return best;
        }

        private static float sq(float v) {
            return v * v;
        }
    }
}
