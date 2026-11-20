package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneTransforms;
import com.lowdragmc.entitystudio.core.animgraph.control.RigidBodySettings;
import com.lowdragmc.entitystudio.core.animgraph.control.RigidBodySimulationSpace;
import com.lowdragmc.entitystudio.core.animgraph.control.RigidBodySimulationTiming;
import com.lowdragmc.entitystudio.core.animgraph.control.RigidBodySolver;
import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.DriveSettings;
import com.lowdragmc.entitystudio.core.physics.JointAngles;
import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.entitystudio.core.physics.LimitSettings;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsConstraint;
import com.lowdragmc.entitystudio.core.physics.PhysicsType;
import com.lowdragmc.entitystudio.core.physics.gen.GeneratorSettings;
import com.lowdragmc.entitystudio.core.physics.gen.PhysicsAssetGenerator;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.Rotations;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsAssetInstance;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsHandle;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodySimulation;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.Geometry;
import com.lowdragmc.minebox3d.physics.ShapeDef;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * The Rigid Body node's simulation (doc 56 §18, 3a): a braid on a head, the head following the animation and the
 * braid simulated, driven a frame at a time as the node drives it — World Space trails and hangs back, Component Space with
 * its space settings off moves as one with the body and with them on feels the moving, a gap starts again from the
 * animation, and only the simulated bones are written.
 */
@GameTestHolder(EntityStudio.MODID)
public final class RigidBodyNodeGameTest {

    private static final float FRAME = 1 / 60f;

    private RigidBodyNodeGameTest() {}

    /** A braid model with its asset: the head Kinematic, the braid Simulated, as UE's Rigid Body takes them. */
    private static final class Run implements AutoCloseable {
        final Skeleton skeleton;
        final ModelPose input;
        final RigidBodySimulation sim = new RigidBodySimulation();
        final RigidBodySettings settings = new RigidBodySettings();
        final RigidBodySolver.Feed feed = new RigidBodySolver.Feed();
        final BoneTransforms out;
        /** Where the rig stands, far from spawn so a float would be centimetres off */
        final Vector3d at = new Vector3d(1_000_000.5, 80, -2_000_000.25);
        /** Which way it faces, radians about Y */
        double yaw;

        double time;
        float frameSeconds = FRAME;

        Run(RigidBodySimulationSpace space) {
            PhysicsTestModels.Model model = PhysicsTestModels.braid();
            skeleton = model.skeleton();
            LocalPose bind = new LocalPose(skeleton.jointCount());
            skeleton.copyBindPoseTo(bind);
            input = new ModelPose(skeleton.jointCount());
            input.computeFrom(skeleton, bind);
            out = new BoneTransforms(skeleton.jointCount());
            GeneratorSettings generator = new GeneratorSettings();
            generator.minBoneSize = 0.05f;
            PhysicsAsset asset = PhysicsAssetGenerator.generate(skeleton, model.meshes(), generator);
            for (PhysicsBody body : asset.bodies) {
                body.physicsType = body.bone.equals("head") ? PhysicsType.KINEMATIC : PhysicsType.SIMULATED;
                // UE's damping (0.01, 0) leaves a pendulum swinging for many seconds; a hanging chain's swing is its
                // bodies' linear speed, so it is the linear damping that settles it in a test's three
                body.linearDamping = 3f;
                body.angularDamping = 1f;
            }
            settings.simulationSpace = space;
            feed.fed = true;
            feed.asset = asset;
        }

        /** One frame with the rig at {@link #at}, sampled as a preview's is; the world gathered first, as the node does. */
        void frame() {
            time += frameSeconds;
            feed.time = time;
            feed.anchor.set(Math.floor(at.x), Math.floor(at.y), Math.floor(at.z));
            feed.rigToAnchor
                    .translation((float) (at.x - feed.anchor.x), (float) (at.y - feed.anchor.y), (float)
                            (at.z - feed.anchor.z))
                    .rotateY((float) yaw);
            feed.sample(feed.anchor, feed.rigToAnchor, time);
            feed.frameSeconds = frameSeconds;
            sim.gather(settings, feed);
            out.clear();
            sim.evaluate(settings, skeleton, 0, input, frameSeconds, feed, null, out);
        }

        /** Every joint a {@code degrees} cone with a {@code twist} either way, put back on them as a chain's are. */
        void limited(float degrees, float twist, float projection) {
            for (PhysicsConstraint constraint : feed.asset.constraints) {
                ConstraintProfile p = constraint.profile;
                p.swing1Motion = JointMotion.LIMITED;
                p.swing2Motion = JointMotion.LIMITED;
                p.swing1Limit = degrees;
                p.swing2Limit = degrees;
                p.twistMotion = JointMotion.LIMITED;
                p.lowerTwistLimit = -twist;
                p.upperTwistLimit = twist;
                p.projectionAngularAlpha = projection;
            }
        }

        /** Every joint free to turn and nothing pulling it back: where the braid goes, gravity takes it. */
        void free() {
            for (PhysicsConstraint constraint : feed.asset.constraints) {
                ConstraintProfile p = constraint.profile;
                p.swing1Motion = JointMotion.FREE;
                p.swing2Motion = JointMotion.FREE;
                p.twistMotion = JointMotion.FREE;
                p.projectionAngularAlpha = 0;
                for (DriveSettings drive : new DriveSettings[] {p.slerpDrive, p.twistDrive, p.swingDrive}) {
                    drive.positionDrive = false;
                    drive.velocityDrive = false;
                }
            }
        }

        /** The lowest any simulated body reaches, world y: its shapes' bounds, which Box3D keeps 0.02 out on every side. */
        double lowest() {
            double[] low = {Double.MAX_VALUE};
            float[] box = new float[6];
            sim.inWorld(bodies -> {
                for (int i = 0; i < bodies.bodyCount(); i++) {
                    if (bodies.isSimulating(i)) {
                        bodies.body(i).bounds(box);
                        low[0] = Math.min(low[0], box[1]);
                    }
                }
            });
            return low[0];
        }

        /** Where the body on {@code bone} is in the world, its world held. */
        Vector3d at(String bone) {
            Vector3d where = new Vector3d(Double.NaN, Double.NaN, Double.NaN);
            sim.inWorld(bodies -> {
                int i = bodies.indexOf(bone);
                if (i >= 0) {
                    bodies.body(i).position(where);
                }
            });
            return where;
        }

        /** How far the body on {@code bone} is turned off where the animation has the bone, degrees. */
        float turnOff(String bone) {
            Quaternionf body = new Quaternionf();
            if (!sim.inWorld(bodies -> bodies.body(bodies.indexOf(bone)).rotation(body))) {
                return Float.NaN;
            }
            Quaternionf animated = new Quaternionf()
                    .rotationY((float) yaw)
                    .mul(Rotations.of(input.matrix(skeleton.indexOf(bone)), new Quaternionf()));
            return (float) Math.toDegrees(2 * Math.acos(Math.min(1, Math.abs(body.dot(animated)))));
        }

        /** The head turned {@code degrees} about Z: at 90 the braid sticks out sideways. */
        void headTurned(float degrees) {
            LocalPose local = new LocalPose(skeleton.jointCount());
            skeleton.copyBindPoseTo(local);
            float half = (float) Math.toRadians(degrees) / 2;
            local.setRotation(0, 0, 0, (float) Math.sin(half), (float) Math.cos(half));
            input.computeFrom(skeleton, local);
        }

        /** The joint on {@code bone}'s swing now, degrees. */
        float swing(String bone) {
            PhysicsAssetInstance bodies = sim.bodies();
            JointAngles angles = new JointAngles();
            int joint = bodies == null ? -1 : bodies.jointIndexOf(bone);
            return joint >= 0 && bodies.jointAngles(joint, angles) ? (float) Math.toDegrees(angles.swing) : Float.NaN;
        }

        /** In {@code helper}'s level at {@code relative}, meeting the world. */
        Run in(GameTestHelper helper, Vec3 relative) {
            at.set(helper.absoluteVec(relative).x, helper.absoluteVec(relative).y, helper.absoluteVec(relative).z);
            feed.level = helper.getLevel();
            settings.enableWorldGeometry = true;
            return this;
        }

        void frames(int count, double dx) {
            for (int i = 0; i < count; i++) {
                at.x += dx;
                frame();
            }
        }

        /** The bind pose with the root, so every bone, scaled by {@code scale}. */
        void scaled(float scale) {
            LocalPose local = new LocalPose(skeleton.jointCount());
            skeleton.copyBindPoseTo(local);
            local.setScale(0, scale, scale, scale);
            input.computeFrom(skeleton, local);
        }

        /** How far apart the bodies on two bones are, in the world; NaN without both. */
        double apart(String one, String other) {
            var bodies = sim.bodies();
            Vector3d a = null, b = null;
            for (int i = 0; bodies != null && i < bodies.bodyCount(); i++) {
                String bone = skeleton.joint(bodies.boneOf(i)).name();
                if (bone.equals(one)) {
                    a = bodies.body(i).position(new Vector3d());
                } else if (bone.equals(other)) {
                    b = bodies.body(i).position(new Vector3d());
                }
            }
            return a == null || b == null ? Double.NaN : a.distance(b);
        }

        boolean written(String bone) {
            return out.slot(skeleton.indexOf(bone)) >= 0;
        }

        /** Whether the bodies simulating are exactly those on the bones {@code bones} accepts. */
        boolean simulatingAre(Predicate<String> bones) {
            boolean[] all = {true};
            return sim.inWorld(bodies -> {
                        for (int i = 0; i < bodies.bodyCount(); i++) {
                            all[0] &= bodies.isSimulating(i) == bones.test(bodies.bodySource(i).bone);
                        }
                    })
                    && all[0];
        }

        /** From one simulated bone to another as the simulation has them, model space, unit length. */
        Vector3f along(String from, String to) {
            Vector3f a = out.transform(out.slot(skeleton.indexOf(from))).getTranslation(new Vector3f());
            return out.transform(out.slot(skeleton.indexOf(to)))
                    .getTranslation(new Vector3f())
                    .sub(a)
                    .normalize();
        }

        /** How far the simulation has a bone from where the animation has it, model space. */
        Vector3f offset(String bone) {
            int joint = skeleton.indexOf(bone);
            int slot = out.slot(joint);
            Vector3f now = slot >= 0
                    ? out.transform(slot).getTranslation(new Vector3f())
                    : input.matrix(joint).getTranslation(new Vector3f());
            return now.sub(input.matrix(joint).getTranslation(new Vector3f()));
        }

        @Override
        public void close() {
            sim.close();
        }
    }

    @GameTest(template = "empty", batch = "es_rigid_body_world")
    @PrefixGameTestTemplate(false)
    public static void inWorldSpaceTheBraidTrailsTheHeadAndHangsBackDown(GameTestHelper helper) {
        try (Run run = new Run(RigidBodySimulationSpace.WorldSpace)) {
            run.frame();
            assertTrue(
                    helper,
                    "the first frame is the animation: " + run.offset("braid_5"),
                    run.offset("braid_5").length() < 1e-3f);
            assertTrue(
                    helper,
                    "only the simulated bones are written",
                    run.written("braid_1") && run.written("braid_5") && !run.written("head"));
            // six blocks a second along +x for a third of a second
            run.frames(20, 0.1);
            Vector3f trailing = run.offset("braid_5");
            assertTrue(helper, "the tip trails behind along -x: " + trailing, trailing.x < -0.05f);
            StringBuilder path = new StringBuilder();
            for (int i = 0; i < 6; i++) {
                run.frames(30, 0);
                path.append(' ').append(run.offset("braid_5").x).append('/').append(run.offset("braid_1").x);
            }
            Vector3f hanging = run.offset("braid_5");
            assertTrue(
                    helper, "standing still it hangs back down: " + hanging + " path" + path, hanging.length() < 0.05f);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "es_rigid_body_component")
    @PrefixGameTestTemplate(false)
    public static void inComponentSpaceTheBraidMovesWithTheBodyUnlessTheSpaceSettingsGiveTheMovingBack(
            GameTestHelper helper) {
        for (RigidBodySimulationTiming timing :
                new RigidBodySimulationTiming[] {RigidBodySimulationTiming.Default, RigidBodySimulationTiming.Deferred
                }) {
            try (Run run = new Run(RigidBodySimulationSpace.ComponentSpace)) {
                run.settings.simulationTiming = timing;
                run.frame();
                run.frames(20, 0.1);
                Vector3f carried = run.offset("braid_5");
                assertTrue(
                        helper,
                        timing + ", with World Alpha 0 it moves as one with the body: " + carried,
                        carried.length() < 0.02f);
            }
        }
        try (Run run = new Run(RigidBodySimulationSpace.ComponentSpace)) {
            run.settings.simSpaceWorldAlpha = 1;
            run.frame();
            run.frames(3, 0);
            // from still to six blocks a second: the change of speed is felt as in the world
            run.frames(20, 0.1);
            Vector3f felt = run.offset("braid_5");
            assertTrue(helper, "with World Alpha 1 the start of the moving swings it back: " + felt, felt.x < -0.02f);
        }
        helper.succeed();
    }

    /**
     * Air around where the braid hangs, {@code y} to {@code y + 3}: the framework leaves barriers beside a one-block test
     * area, and a braid hanging into one is pushed up by it.
     */
    private static void clear(GameTestHelper helper, int y) {
        for (int x = -1; x <= 3; x++) {
            for (int z = -1; z <= 3; z++) {
                for (int dy = 0; dy < 4; dy++) {
                    helper.setBlock(new BlockPos(x, y + dy, z), Blocks.AIR);
                }
            }
        }
    }

    @GameTest(template = "empty", batch = "es_rigid_body_blocks")
    @PrefixGameTestTemplate(false)
    public static void sunkIntoTheGroundTheBraidIsPushedUpOutOfTheBlocks(GameTestHelper helper) {
        clear(helper, 4);
        for (int x = 0; x < 3; x++) {
            for (int z = 0; z < 3; z++) {
                helper.setBlock(new BlockPos(x, 4, z), Blocks.STONE);
            }
        }
        // the feet at the stone's bottom: the braid's tip, hanging to 0.69 above them, is in the stone
        try (Run run = new Run(RigidBodySimulationSpace.WorldSpace).in(helper, new Vec3(1.5, 4, 1.5))) {
            run.frames(120, 0);
            // straight up, nothing to tip it over: the braid is squeezed rather than folded, so the tip rises less than
            // the stone's top is above it — through it, it would be where it hangs
            Vector3f lifted = run.offset("braid_5");
            assertTrue(helper, "the stone pushes the tip up: " + lifted, lifted.y > 0.1f);
            assertTrue(
                    helper,
                    "the stone came in as sections: " + run.sim.stats(),
                    run.sim.stats().terrainSections() > 0);
        }
        try (Run run = new Run(RigidBodySimulationSpace.WorldSpace).in(helper, new Vec3(1.5, 4, 1.5))) {
            run.settings.enableWorldGeometry = false;
            run.frames(120, 0);
            assertTrue(
                    helper,
                    "without world geometry it hangs through: " + run.offset("braid_5"),
                    Math.abs(run.offset("braid_5").y) < 0.05f);
        }
        // outside the one-block area the framework clears: left, the stone is in the next test's way
        clear(helper, 4);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "es_rigid_body_entities")
    @PrefixGameTestTemplate(false)
    public static void anEntityBesideTheBraidPushesItAsideUnlessItIsTheHost(GameTestHelper helper) {
        clear(helper, 4);
        // a stand beside the braid, overlapping it from -x: its box reaches 0.05 past the braid's middle
        ArmorStand stand = helper.spawn(EntityType.ARMOR_STAND, new Vec3(1.3, 4, 1.5 - 0.31));
        stand.setNoGravity(true);
        try (Run run = new Run(RigidBodySimulationSpace.WorldSpace).in(helper, new Vec3(1.5, 4, 1.5))) {
            run.frames(120, 0);
            Vector3f pushed = run.offset("braid_5");
            assertTrue(helper, "pushed out along +x: " + pushed + " " + run.sim.stats(), pushed.x > 0.05f);
        }
        try (Run run = new Run(RigidBodySimulationSpace.WorldSpace).in(helper, new Vec3(1.5, 4, 1.5))) {
            run.feed.host = stand;
            run.frames(120, 0);
            assertTrue(
                    helper,
                    "the host's own box is not met: " + run.offset("braid_5"),
                    run.offset("braid_5").length() < 0.03f);
        }
        stand.discard();
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "es_rigid_body_level_bodies")
    @PrefixGameTestTemplate(false)
    public static void aLevelRigidBodyBesideTheBraidPushesItAside(GameTestHelper helper) {
        clear(helper, 4);
        // the stand's place again, a box of MineBox3D's level physics there instead
        Vec3 at = helper.absoluteVec(new Vec3(1.3, 5, 1.5 - 0.31));
        Body box = LevelPhysics.of(helper.getLevel())
                .createBody(new BodyDef().type(BodyType.STATIC).position(at.x, at.y, at.z));
        try {
            box.createShape(new ShapeDef(), Geometry.Box.of(0.25f, 1f, 0.25f));
            try (Run run = new Run(RigidBodySimulationSpace.WorldSpace).in(helper, new Vec3(1.5, 4, 1.5))) {
                run.frames(120, 0);
                Vector3f pushed = run.offset("braid_5");
                assertTrue(
                        helper,
                        "pushed out along +x by the box's copy: " + pushed + " " + run.sim.stats(),
                        pushed.x > 0.05f && run.sim.stats().bodyCopies() == 1);
            }
        } finally {
            box.destroy();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "es_rigid_body_idle")
    @PrefixGameTestTemplate(false)
    public static void notEvaluatedForFiveSecondsItsWorldIsGivenBackAndMadeAgainWhenItIs(GameTestHelper helper) {
        try (Run run = new Run(RigidBodySimulationSpace.WorldSpace)) {
            run.frame();
            run.frames(20, 0.1);
            int held = RigidBodySimulation.liveWorlds();
            assertTrue(helper, "simulating, it holds a world", run.sim.isRunning() && held > 0);
            // what the client's frame driver does every frame, seen or not: five seconds of world time pass unevaluated
            FrameTime.advanceWorld(6f);
            RigidBodySimulation.sweepIdle();
            assertTrue(
                    helper,
                    "idle, its world is given back: " + RigidBodySimulation.liveWorlds() + " of " + held,
                    !run.sim.isRunning() && RigidBodySimulation.liveWorlds() == held - 1);
            run.time += 6;
            run.frame();
            assertTrue(
                    helper,
                    "evaluated again, made again from the animation: " + run.offset("braid_5"),
                    run.sim.isRunning() && run.offset("braid_5").length() < 1e-3f);
        }
        helper.succeed();
    }

    /**
     * The snow sword's special hides the whole body by scaling every bone to 0 for half a second. A rotation read off such
     * a bone was NaN; the world faulted and was made again from that pose with NaN in it, and the braid was never simulated
     * again. Both lengths: what the frame after it finds depends on whether the last hidden frame faulted or made again.
     * In the base bone's space, the hidden bone's space is no space: the bodies were carried into one point.
     */
    @GameTest(template = "empty", batch = "es_rigid_body_hidden")
    @PrefixGameTestTemplate(false)
    public static void scaledToNothingForAWhileTheBraidIsSimulatedAgainAfter(GameTestHelper helper) {
        for (RigidBodySimulationSpace space : RigidBodySimulationSpace.values()) {
            for (int hidden : new int[] {29, 30}) {
                try (Run run = new Run(space)) {
                    run.frame();
                    run.frames(10, 0.05);
                    double length = run.apart("braid_1", "braid_5");
                    double least = length;
                    run.scaled(0);
                    for (int i = 0; i < hidden; i++) {
                        run.frames(1, 0.05);
                        least = Math.min(least, run.apart("braid_1", "braid_5"));
                    }
                    run.scaled(1);
                    run.frames(90, 0);
                    Vector3f tip = run.offset("braid_5");
                    assertTrue(
                            helper,
                            space + ", hidden " + hidden + " frames: the braid is simulated again and hangs: " + tip,
                            run.sim.isRunning() && run.written("braid_5") && tip.isFinite() && tip.length() < 0.1f);
                    assertTrue(
                            helper,
                            space + ", hidden " + hidden + " frames: the braid kept its length while hidden: " + least
                                    + " of " + length,
                            least > length / 2);
                }
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "es_rigid_body_reset")
    @PrefixGameTestTemplate(false)
    public static void notEvaluatedForAWhileItStartsAgainFromTheAnimation(GameTestHelper helper) {
        try (Run run = new Run(RigidBodySimulationSpace.WorldSpace)) {
            run.frame();
            run.frames(20, 0.1);
            assertTrue(
                    helper,
                    "swinging before the gap: " + run.offset("braid_5"),
                    run.offset("braid_5").length() > 0.05f);
            // a second unseen (Unreal's EvaluationResetTime is a hundredth)
            run.time += 1;
            run.at.x += 3;
            run.frame();
            assertTrue(
                    helper,
                    "after the gap the animation's pose again: " + run.offset("braid_5"),
                    run.offset("braid_5").length() < 1e-3f);
        }
        helper.succeed();
    }

    /**
     * A chain held past its limits by gravity rests on them: the head turned so the braid sticks out sideways, each joint
     * a 10° cone with the angular projection a generated chain has. Put back on its limit without being stopped, a link
     * kept the speed that took it out and shook — a wide sleeve hanging off a raised arm did, every frame.
     */
    @GameTest(template = "empty", batch = "es_rigid_body_held")
    @PrefixGameTestTemplate(false)
    public static void aChainHeldPastItsLimitsRestsOnThem(GameTestHelper helper) {
        try (Run run = new Run(RigidBodySimulationSpace.ComponentSpace)) {
            run.limited(10, 5, 1);
            run.headTurned(90);
            run.frames(180, 0);
            float swing = run.swing("braid_2");
            assertTrue(helper, "gravity holds it on its limit: " + swing + "°", swing > 9.5f && swing < 10.5f);

            Vector3f was = run.along("braid_1", "braid_5");
            float most = 0, total = 0;
            for (int i = 0; i < 120; i++) {
                run.frame();
                Vector3f now = run.along("braid_1", "braid_5");
                float turned = (float) Math.toDegrees(now.angle(was));
                most = Math.max(most, turned);
                total += turned;
                was = now;
            }
            float mean = total / 120;
            assertTrue(
                    helper,
                    "resting, not shaking: " + mean + "° a frame on average, " + most + "° at most",
                    mean < 0.1f && most < 0.5f);
        }
        helper.succeed();
    }

    /**
     * The same chain sags as far at 30 fps as at 60: Box3D softens its joints to what a sub-step holds, so a frame cut
     * into four at 30 fps held them at half the stiffness and the chain hung four times as far past its limits.
     */
    @GameTest(template = "empty", batch = "es_rigid_body_fps")
    @PrefixGameTestTemplate(false)
    public static void aChainSagsAsFarAtThirtyFramesASecondAsAtSixty(GameTestHelper helper) {
        float[] sag = new float[2];
        for (int k = 0; k < 2; k++) {
            try (Run run = new Run(RigidBodySimulationSpace.ComponentSpace)) {
                run.frameSeconds = k == 0 ? 1 / 60f : 1 / 30f;
                run.limited(10, 5, 0);
                run.headTurned(90);
                run.frames(k == 0 ? 240 : 120, 0);
                sag[k] = run.swing("braid_2");
            }
        }
        assertTrue(helper, "held past its limit by gravity: " + sag[0] + "°", sag[0] > 10.5f);
        assertTrue(
                helper,
                "as far at 30 fps as at 60: " + sag[1] + "° against " + sag[0] + "°",
                Math.abs(sag[1] - sag[0]) < 1);
        helper.succeed();
    }

    /**
     * Walked at a low wall in Component Space, the head passing over it, the braid hanging behind the head meets it on the
     * way and is pushed up over it: its bodies go along with the space by velocity through the step, so the wall stops
     * them. Carried before the step, they were put inside it a frame at a time — at a walk the tip was dragged a fifth of
     * a block in, at nine blocks a second it went through.
     */
    @GameTest(template = "empty", batch = "es_rigid_body_sweep")
    @PrefixGameTestTemplate(false)
    public static void walkedAtALowWallInComponentSpaceTheBraidGoesOverIt(GameTestHelper helper) {
        clearForWall(helper);
        for (int x = 0; x < 3; x++) {
            helper.setBlock(new BlockPos(x, 4, 0), Blocks.STONE);
        }
        Vec3 corner = helper.absoluteVec(new Vec3(0, 4, 0));
        double top = corner.y + 1, near = corner.z + 1, far = corner.z;
        // the braid hangs from 0.69 to 1.63 above the feet behind the head, the head 1.5 to 2 above them: the wall
        // reaches the braid's lower half only
        try (Run run = new Run(RigidBodySimulationSpace.ComponentSpace).in(helper, new Vec3(1.5, 3.75, 2.6))) {
            run.frames(30, 0);
            double deepest = 0;
            boolean climbed = false;
            for (int i = 0; i < 45; i++) {
                run.at.z -= 0.072;
                run.frame();
                for (String bone : new String[] {"braid_3", "braid_4", "braid_5"}) {
                    Vector3d at = run.at(bone);
                    if (at.y < top && at.z > far) {
                        deepest = Math.max(deepest, near - at.z);
                    }
                    climbed |= bone.equals("braid_5") && at.y > top && at.z > far && at.z < near;
                }
            }
            assertTrue(helper, "met at the wall's face: in by " + deepest + " at most", deepest < 0.03);
            Vector3d tip = run.at("braid_5");
            assertTrue(helper, "and over it, not through it: the tip at " + (tip.z - far), climbed && tip.z < far);
        } finally {
            clearForWall(helper);
        }
        helper.succeed();
    }

    private static void clearForWall(GameTestHelper helper) {
        for (int x = -1; x <= 3; x++) {
            for (int z = -2; z <= 4; z++) {
                for (int y = 3; y <= 7; y++) {
                    helper.setBlock(new BlockPos(x, y, z), Blocks.AIR);
                }
            }
        }
    }

    /**
     * Turned about itself in Component Space, a chain held out on its limits turns as one with the body: swept round with
     * the space and put back on its joints while every speed is still the world's — the head turns with the space, and a
     * link with the turn taken off would read as going out. A right angle in a frame, more than a step sweeps, puts it
     * there at once.
     */
    @GameTest(template = "empty", batch = "es_rigid_body_turning")
    @PrefixGameTestTemplate(false)
    public static void turnedInComponentSpaceAChainTurnsAsOneWithTheBody(GameTestHelper helper) {
        try (Run run = new Run(RigidBodySimulationSpace.ComponentSpace)) {
            run.limited(10, 5, 1);
            run.headTurned(90);
            run.frames(180, 0);
            Vector3f rest = run.offset("braid_5");
            float most = 0;
            // 270° a second for a second
            for (int i = 0; i < 60; i++) {
                run.yaw += Math.toRadians(4.5);
                run.frame();
                most = Math.max(most, run.offset("braid_5").distance(rest));
            }
            assertTrue(helper, "turning, it stays where it rested on the body: " + most + " off at most", most < 0.02f);
            run.yaw += Math.PI / 2;
            run.frame();
            float jumped = run.offset("braid_5").distance(rest);
            assertTrue(helper, "turned a right angle in a frame, it is put there: " + jumped + " off", jumped < 0.02f);
        }
        helper.succeed();
    }

    /**
     * A head turned 80° in a 30 fps frame, past the 45° a step Box3D lets a simulated body turn, is followed by its body:
     * what hangs off it is not simulated against a body lagging behind its bone.
     */
    @GameTest(template = "empty", batch = "es_rigid_body_fast_turn")
    @PrefixGameTestTemplate(false)
    public static void aHeadTurnedFastIsFollowedByItsBody(GameTestHelper helper) {
        try (Run run = new Run(RigidBodySimulationSpace.WorldSpace)) {
            run.frameSeconds = 1 / 30f;
            run.frames(3, 0);
            run.headTurned(80);
            run.frame();
            float off = run.turnOff("head");
            // Box3D aims a kinematic body's turn to first order: 80° in one step comes to some 72°; held to 45° a step,
            // it would be 35° behind
            assertTrue(helper, "its body turned with it: " + off + "° behind", off < 15);
        }
        helper.succeed();
    }

    /**
     * Gravity Falloff: at 1 a body pointing where its bone points feels no gravity, so the braid the head holds out sideways
     * stays out; without it the braid falls to hang; knocked away, it falls too, as gravity comes back past a right angle.
     */
    @GameTest(template = "empty", batch = "es_rigid_body_falloff")
    @PrefixGameTestTemplate(false)
    public static void withGravityFalloffTheBraidHoldsTheShapeItIsAnimatedIn(GameTestHelper helper) {
        float[] tip = new float[3];
        float[] falloff = {0, 1, 1};
        for (int k = 0; k < 3; k++) {
            try (Run run = new Run(RigidBodySimulationSpace.ComponentSpace)) {
                run.free();
                for (PhysicsBody body : run.feed.asset.bodies) {
                    body.gravityFalloff = falloff[k];
                }
                run.headTurned(90);
                run.frame();
                if (k == 2) {
                    // a push down from above the braid's middle, as a blow would knock it
                    Vector3d middle = run.at("braid_3");
                    run.feed.radialForces.add(new RigidBodySolver.RadialForce(
                            middle.x, middle.y + 0.5, middle.z, 2, 6, false, true, true, run.time));
                }
                run.frames(150, 0);
                tip[k] = run.offset("braid_5").length();
            }
        }
        assertTrue(helper, "without it the braid falls: its tip " + tip[0] + " from the animation", tip[0] > 0.3f);
        assertTrue(helper, "with it the braid stays out: " + tip[1], tip[1] < 0.02f);
        assertTrue(helper, "knocked away it falls all the same: " + tip[2], tip[2] > 0.3f);
        helper.succeed();
    }

    /**
     * What the physics asset editor steers a Rigid Body node by: only the bodies it picks simulate, the asset edited in place
     * reaches the running bodies, a floor holds them up and a handle stepped with the node pulls one (doc 56 §33).
     */
    @GameTest(template = "empty", batch = "es_rigid_body_steered")
    @PrefixGameTestTemplate(false)
    public static void steeredFromOutsideItsBodiesDoWhatTheEditorAsks(GameTestHelper helper) {
        try (Run run = new Run(RigidBodySimulationSpace.ComponentSpace)) {
            run.sim.setSimulatingOnly(bone -> bone.equals("braid_5"));
            run.frames(2, 0);
            assertTrue(helper, "only the body picked simulates", run.simulatingAre(bone -> bone.equals("braid_5")));
            run.sim.setSimulatingOnly(null);
            run.frames(1, 0);
            assertTrue(
                    helper,
                    "none picked, each simulates as its type says again",
                    run.simulatingAre(bone -> !bone.equals("head")));

            PhysicsAssetInstance made = run.sim.bodies();
            for (PhysicsBody body : run.feed.asset.bodies) {
                body.enableGravity = false;
            }
            run.sim.refresh();
            run.frames(1, 0);
            float[] gravity = {1};
            run.sim.inWorld(bodies ->
                    gravity[0] = bodies.body(bodies.indexOf("braid_5")).gravityScale());
            assertTrue(helper, "an edit in place reaches the bodies: gravity " + gravity[0], gravity[0] == 0);
            assertTrue(helper, "where they are, not made again", run.sim.bodies() == made);
            for (PhysicsBody body : run.feed.asset.bodies) {
                body.enableGravity = true;
            }
            run.sim.refresh();

            Vector3d from = run.at("braid_5");
            PhysicsHandle hand = new PhysicsHandle(run.sim.participants());
            run.sim.inWorld(
                    bodies -> hand.grab(bodies.body(bodies.indexOf("braid_5")), from, new Quaternionf(), false));
            hand.setTargetLocation(new Vector3d(from).add(0.5, 0, 0));
            run.frames(30, 0);
            Vector3d pulled = run.at("braid_5");
            run.sim.inWorld(bodies -> hand.release());
            assertTrue(
                    helper, "a handle stepped with it pulls the tip: " + (pulled.x - from.x), pulled.x - from.x > 0.2);
        }
        // the braid held out sideways and let fall onto a floor a little under it: it lies there
        try (Run run = new Run(RigidBodySimulationSpace.ComponentSpace)) {
            run.free();
            run.headTurned(90);
            run.frame();
            double floor = run.lowest() - 0.15;
            run.sim.setFloor((float) floor);
            run.frames(90, 0);
            assertTrue(helper, "a floor under it holds it up: " + (run.lowest() - floor), run.lowest() > floor - 0.03);
        }
        helper.succeed();
    }

    /**
     * A soft limit as it comes holds as firmly as a hard one, and rests without shaking: its old 4 Hz let the root of a
     * braid held sideways sag 68° past a 10° limit.
     */
    @GameTest(template = "empty", batch = "es_rigid_body_soft_limit")
    @PrefixGameTestTemplate(false)
    public static void aSoftLimitAsItComesHoldsAsFirmlyAsAHardOne(GameTestHelper helper) {
        // hard, soft as it comes, soft at the old 4 Hz
        float[] root = new float[3];
        for (int k = 0; k < 3; k++) {
            try (Run run = new Run(RigidBodySimulationSpace.ComponentSpace)) {
                run.limited(10, 5, 0);
                for (PhysicsConstraint constraint : run.feed.asset.constraints) {
                    for (LimitSettings limit : new LimitSettings[] {
                        constraint.profile.swingLimitSettings, constraint.profile.twistLimitSettings
                    }) {
                        limit.soft = k > 0;
                        if (k == 2) {
                            limit.spring.frequency = 4;
                        }
                    }
                }
                run.headTurned(90);
                run.frames(240, 0);
                root[k] = run.swing("braid_1");
                if (k == 1) {
                    Vector3f was = run.along("braid_1", "braid_5");
                    float most = 0;
                    for (int i = 0; i < 60; i++) {
                        run.frame();
                        Vector3f now = run.along("braid_1", "braid_5");
                        most = Math.max(most, (float) Math.toDegrees(now.angle(was)));
                        was = now;
                    }
                    assertTrue(helper, "resting, not shaking: " + most + "° a frame at most", most < 0.1f);
                }
            }
        }
        assertTrue(
                helper,
                "as far past its limit as a hard one: " + root[1] + "° against " + root[0] + "°",
                Math.abs(root[1] - root[0]) < 1);
        assertTrue(
                helper, "and its spring is the joint's: at 4 Hz it sags to " + root[2] + "°", root[2] > root[0] + 20);
        helper.succeed();
    }
}
