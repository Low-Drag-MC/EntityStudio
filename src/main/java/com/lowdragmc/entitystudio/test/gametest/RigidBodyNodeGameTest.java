package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneTransforms;
import com.lowdragmc.entitystudio.core.animgraph.control.RigidBodySettings;
import com.lowdragmc.entitystudio.core.animgraph.control.RigidBodySimulationSpace;
import com.lowdragmc.entitystudio.core.animgraph.control.RigidBodySolver;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsType;
import com.lowdragmc.entitystudio.core.physics.gen.GeneratorSettings;
import com.lowdragmc.entitystudio.core.physics.gen.PhysicsAssetGenerator;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodySimulation;
import com.lowdragmc.entitystudio.runtime.prefab.FrameTime;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.Geometry;
import com.lowdragmc.minebox3d.physics.ShapeDef;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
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

        double time;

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
            time += FRAME;
            feed.time = time;
            feed.anchor.set(Math.floor(at.x), Math.floor(at.y), Math.floor(at.z));
            feed.rigToAnchor.translation(
                    (float) (at.x - feed.anchor.x), (float) (at.y - feed.anchor.y), (float) (at.z - feed.anchor.z));
            feed.sample(feed.anchor, feed.rigToAnchor, time);
            feed.frameSeconds = FRAME;
            sim.gather(settings, feed);
            out.clear();
            sim.evaluate(settings, skeleton, 0, input, FRAME, feed, null, out);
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
        try (Run run = new Run(RigidBodySimulationSpace.ComponentSpace)) {
            run.frame();
            run.frames(20, 0.1);
            Vector3f carried = run.offset("braid_5");
            assertTrue(
                    helper, "with World Alpha 0 it moves as one with the body: " + carried, carried.length() < 0.02f);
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
}
