package com.lowdragmc.entitystudio.core.animdynamics;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.List;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * The Anim Dynamics solver on its own. It is arithmetic over arrays (no level, native library, thread or registry),
 * which is the point of not using a physics engine: a tail that does not fall, falls through the body, never settles
 * or flies off after a teleport is a number checked here in milliseconds rather than a screenshot.
 *
 * <p>The rig: a root, then a three-bone chain along +X in half-block steps. Along X rather than the gravity axis on
 * purpose: a chain hanging straight down is at an equilibrium, and whether it topples is then decided by
 * floating-point noise rather than by the solver.
 *
 * <p>Every bone borrows one prototype row with no bone on it (cone opened right up, a thin link), as a node authored
 * with one row runs. Tests about the per-body table build their own rows.
 */
class AnimDynamicsChainTest {

    private static final float BONE = 0.5f;
    private static final Vector3f DOWN = new Vector3f(0f, -9.8f, 0f);
    private static final Vector3f NONE = new Vector3f();

    private final Skeleton skeleton = buildSkeleton();
    private final LocalPose local = new LocalPose(4);
    private final ModelPose pose = new ModelPose(4);
    /** The prototype row: no angular limit at all, and a thin link. */
    private final AnimPhysBodyDefinition body = freeBody();

    private final List<AnimPhysBodyDefinition> bodies = List.of(body);

    AnimDynamicsChainTest() {
        skeleton.copyBindPoseTo(local);
        pose.computeFrom(skeleton, local);
    }

    private static Skeleton buildSkeleton() {
        return buildSkeleton(BONE);
    }

    private static Skeleton buildSkeleton(float bone) {
        Joint[] joints = {
            new Joint("root", -1), new Joint("tail1", 0), new Joint("tail2", 1), new Joint("tail3", 2),
        };
        LocalPose bind = new LocalPose(4);
        bind.identity();
        bind.setTranslation(2, bone, 0f, 0f);
        bind.setTranslation(3, bone, 0f, 0f);
        return new Skeleton(joints, bind);
    }

    private AnimDynamicsChain chain(AnimDynamicsSettings settings) {
        return chain(settings, bodies);
    }

    private AnimDynamicsChain chain(AnimDynamicsSettings settings, List<AnimPhysBodyDefinition> rows) {
        AnimDynamicsChain chain = new AnimDynamicsChain();
        assertTrue(chain.build(skeleton, pose, "tail1", "tail3", true, settings, rows), "the chain builds");
        assertEquals(3, chain.bodyCount(), "three bones are simulated");
        return chain;
    }

    private static AnimDynamicsSettings free() {
        return new AnimDynamicsSettings();
    }

    private static AnimPhysBodyDefinition freeBody() {
        AnimPhysBodyDefinition body = new AnimPhysBodyDefinition();
        body.coneAngle = 180f; // no angular limit at all
        body.sphereCollisionRadius = 0.02f;
        return body;
    }

    /** Runs {@code seconds} of simulation at 60 fps under gravity and leaves the result in {@link #pose}. */
    private void run(
            AnimDynamicsChain chain, AnimDynamicsSettings settings, float seconds, AnimDynamicsColliders colliders) {
        run(chain, settings, seconds, colliders, DOWN);
    }

    private void run(
            AnimDynamicsChain chain,
            AnimDynamicsSettings settings,
            float seconds,
            AnimDynamicsColliders colliders,
            Vector3f gravity) {
        int frames = Math.round(seconds * 60f);
        for (int i = 0; i < frames; i++) {
            // The animated pose is recomputed each frame, as the real frame does: the chain must be stepped
            // against the animation, never against its own previous output.
            pose.computeFrom(skeleton, local);
            chain.step(1f / 60f, pose, settings, gravity, NONE, NONE, NONE, colliders);
            chain.writeInto(skeleton, pose, local);
        }
    }

    private Vector3f tip(ModelPose modelPose) {
        return modelPose.matrix(3).getTranslation(new Vector3f());
    }

    private Vector3f joint(int index) {
        return pose.matrix(index).getTranslation(new Vector3f());
    }

    /**
     * A simulated chain is still the same bones. The joints are held by {@code positionNailed}, so every bone must
     * come out of the solver the length it went in at: a chain is a rig, not a rope, and a skinned mesh stretches
     * with it. Checked on the pose rather than the bodies, because that is what the renderer and every reader sees.
     *
     * <p>At garment scale this stops being free. The angular spring is an explicit force integrated per substep and a
     * body's inertia goes with the square of its bone, so a constant gentle on a tail is violent on a hem and the
     * chain comes apart. Measured on this fixture at 32 blocks/s², as a multiple of the bone it should be:
     *
     * <pre>
     *   bone 0.16, 60 Hz:   spring 30 → 1.02x    45 → 1.54x    60 → 8.8x
     *   bone 0.16, 120 Hz:  spring 30 → 1.01x    45 → 1.00x    60 → 1.00x
     *   bone 0.10, 60 Hz:   spring 15 → 1.05x    30 → 14.5x
     *   bone 0.10, 120 Hz:  spring 30 → 1.01x
     * </pre>
     *
     * <p>So the cure for a chain that comes apart is a shorter step, not a softer spring, which is why the skirt
     * example's chains run above the default 60 Hz (at 240 now; {@code SkirtExample.SUBSTEP_HZ} says why 120 stopped
     * being enough once the character walked). This pins the two 120 Hz corners; the rows that come apart are a note
     * rather than an assertion, because asserting that something explodes would freeze the wart.
     */
    @Test
    void aSimulatedChainKeepsItsBoneLengthsAtGarmentScale() {
        for (float bone : new float[] {0.16f, 0.10f}) {
            Skeleton rig = buildSkeleton(bone);
            LocalPose localPose = new LocalPose(4);
            ModelPose modelPose = new ModelPose(4);
            rig.copyBindPoseTo(localPose);
            modelPose.computeFrom(rig, localPose);

            AnimDynamicsSettings settings = free();
            settings.angularSpringConstant = 30f;
            settings.substepHz = 120;
            AnimDynamicsChain chain = new AnimDynamicsChain();
            assertTrue(chain.build(rig, modelPose, "tail1", "tail3", true, settings, bodies));
            for (int i = 0; i < 180; i++) {
                modelPose.computeFrom(rig, localPose);
                chain.step(1f / 60f, modelPose, settings, new Vector3f(0f, -32f, 0f), NONE, NONE, NONE, null);
                chain.writeInto(rig, modelPose, localPose);
            }
            for (int i = 2; i <= 3; i++) {
                float length = modelPose
                        .matrix(i)
                        .getTranslation(new Vector3f())
                        .distance(modelPose.matrix(i - 1).getTranslation(new Vector3f()));
                assertEquals(
                        bone,
                        length,
                        bone * 0.05f,
                        "bone " + i + " of a " + bone + " chain came out " + length + " long");
            }
        }
    }

    /**
     * It falls: a chain held out sideways with nothing holding it up ends up hanging. The one behaviour the feature
     * is; everything else here is about it doing so tidily.
     */
    @Test
    void aFreeChainFallsUnderGravity() {
        AnimDynamicsSettings settings = free();
        AnimDynamicsChain chain = chain(settings);
        assertEquals(0f, tip(pose).y, 1.0E-4, "it starts level");

        run(chain, settings, 2f, null);

        Vector3f tip = tip(pose);
        assertTrue(tip.y < -0.9f, "after two seconds the tip hangs below the root, at " + tip);
        assertTrue(tip.x < 0.4f, "and it is no longer stuck out sideways, at " + tip);
    }

    /**
     * Stiffness holds it up. The cone is a wall gravity leans on: with nothing else a chain sags to the limit and
     * stays there, a broken tail rather than a swinging one. Unreal's answer is an angular spring
     * ({@code bAngularSpring} / {@code AngularSpringConstant}, off by default), a torque back towards the pose
     * proportional to how far off it is.
     *
     * <p>Measured against the same chain with the spring off, not against a number: how far a chain sags depends on
     * the cone, damping and bone length, so "it ends up above −0.9" would be about this fixture, not the spring.
     */
    @Test
    void stiffnessHoldsTheChainNearTheAnimation() {
        AnimDynamicsSettings loose = free();
        run(chain(loose), loose, 2f, null);
        float sagged = tip(pose).y;

        // the fixture is rebuilt from the bind pose for the second run, exactly as the first started
        skeleton.copyBindPoseTo(local);
        pose.computeFrom(skeleton, local);
        AnimDynamicsSettings sprung = free();
        sprung.angularSpringConstant = 40f;
        run(chain(sprung), sprung, 2f, null);
        float held = tip(pose).y;

        assertTrue(sagged < -0.9f, "without a spring it hangs, at y=" + sagged);
        assertTrue(
                held > sagged * 0.5f, "with one it is held near the pose: sagged to " + sagged + ", held at " + held);
        assertTrue(Math.abs(held) < 0.35f, "and near the animated height of 0, at y=" + held);
    }

    /**
     * And turning it up holds it closer, which is what makes the number tunable: a spring that helped but stopped
     * helping (the cone took over, the solver saturated) would leave an author turning a knob that does nothing.
     */
    @Test
    void moreStiffnessSagsLess() {
        float[] stiffness = {0f, 40f, 120f, 240f};
        float[] sag = new float[stiffness.length];
        for (int i = 0; i < stiffness.length; i++) {
            skeleton.copyBindPoseTo(local);
            pose.computeFrom(skeleton, local);
            AnimDynamicsSettings settings = free();
            settings.angularSpringConstant = stiffness[i];
            run(chain(settings), settings, 2f, null);
            sag[i] = -tip(pose).y;
        }
        StringBuilder seen = new StringBuilder();
        for (int i = 0; i < sag.length; i++) {
            seen.append(stiffness[i]).append(" -> ").append(sag[i]).append("  ");
        }
        for (int i = 1; i < sag.length; i++) {
            assertTrue(sag[i] < sag[i - 1] - 0.01f, "each step up holds the tip higher than the last: " + seen);
        }
        // And the range is useful, not merely ordered: off, the tip hangs most of the chain's length (3 × BONE); at
        // the fox example's 120 it is within a tenth of it. A spring that only moved the tip by a hair would pass the
        // loop above.
        assertTrue(sag[0] > 1.5f * 0.5f, "off, it hangs: " + seen);
        assertTrue(sag[2] < 1.5f * 0.1f, "at 120 it holds within a tenth of its length: " + seen);
    }

    /**
     * Every link's cone is measured from the animation, not from the link above it. Against the parent body, three
     * 30° links compose into 90° of fold and nothing pulls the chain back towards the pose: the tail curls up and
     * wanders, as was reported ("it knots and drifts"). Against the animated bone, 30° means what an author reads: this
     * bone may be up to 30° from where the animation has it, however many links the chain has.
     *
     * <p>No spring on purpose: with one, a folded chain could still be dragged back and this would pass either way.
     */
    @Test
    void aConeIsMeasuredFromTheAnimationNotFromTheLinkAbove() {
        AnimDynamicsSettings settings = free();
        body.coneAngle = 30f;
        settings.angularSpringConstant = 0f;

        run(chain(settings), settings, 2f, null);

        // Held against the animation the whole chain leans to the cone and no further: the tip rests about 31° below
        // the pose. Composed link by link it would be 30° then 60°, the tip at 45°.
        Vector3f tip = tip(pose);
        float droop = (float) Math.toDegrees(Math.atan2(-tip.y, tip.x));
        assertTrue(
                droop < 38f,
                "the whole chain leans to the cone rather than folding link by link, tip at " + tip + " = " + droop
                        + " degrees below the pose");
        // …and it got there by leaning, not by collapsing: two bones of reach, still reaching
        assertEquals(2f * BONE, tip.length(), 0.05f, "the chain has not shortened, tip at " + tip);
    }

    /**
     * A planar limit is a floor: Unreal's {@code PlanarLimits}, through the whole authoring path (a plane bound to a
     * bone, read off the pose by {@code AnimDynamicsSim} each frame, handed to the solver as a one-sided constraint).
     * The chain must land on it rather than fall through, and must actually land, so a plane that held it up by
     * mistake fails too.
     */
    @Test
    void aPlanarLimitIsAFloor() {
        AnimDynamicsSettings settings = free();
        AnimDynamicsSim sim = new AnimDynamicsSim();
        sim.measure(new Matrix4f(), new Matrix4f(), 9.8f, settings);
        // Below the first link's reach and above the second's. A plane constrains body centres (as Unreal's
        // ConstrainPlanar does), so a floor closer than the first link would hold the centres up while the joints
        // hung below it: a jammed chain, not a resting one. Free, the tip joint hangs at −1.0; on this floor the last
        // link lies along it and the joint above ends up around −0.82.
        List<AnimPhysPlanarLimit> floor = List.of(new AnimPhysPlanarLimit("root", 0f, -0.8f, 0f, 0f, 1f, 0f));
        for (int i = 0; i < 120; i++) {
            // against the animation (the bind pose) each frame, never the chain's own previous output, as the node
            // hands the source pose in fresh every frame
            skeleton.copyBindPoseTo(local);
            pose.computeFrom(skeleton, local);
            assertTrue(
                    sim.apply(1f / 60f, skeleton, pose, local, "tail1", "tail3", settings, bodies, List.of(), floor),
                    "the chain built and stepped");
        }
        // Read off the bodies, which is what the plane constrains: a joint between two links can sit below a floor
        // their centres rest on. Free, the last body's centre hangs at −1.25.
        AnimDynamicsChain chain = sim.chain();
        float lowest = Float.POSITIVE_INFINITY;
        for (int i = 0; i < chain.bodyCount(); i++) {
            lowest = Math.min(lowest, chain.body(i).position.y);
        }
        float floorY = -0.8f - body.sphereCollisionRadius;
        assertTrue(lowest > floorY - 0.05f, "no link is below the floor at " + floorY + "; the lowest is at " + lowest);
        assertTrue(
                lowest < floorY + 0.1f,
                "and the chain came down onto it rather than being held up; the lowest is at " + lowest);
    }

    /**
     * The same authored numbers look the same on a rig of a different size. glTF carries no unit convention, so one
     * rig's model space can be a hundred times another's; {@code copyScaledInto} (with
     * {@code AnimPhysBodyDefinition.scaled} for per-body lengths) is what spares the author knowing which.
     * {@link AnimDynamicsSettings#angularSpringConstant} is an angular momentum carrying the length squared, and it
     * once went unconverted: the identical settings hung differently, which reads as the setting not working.
     *
     * <p>Measured as a fraction of the chain's own length, since that is what "looks the same" means by eye.
     */
    @Test
    void theSettingsMeanTheSameThingOnARigOfAnotherSize() {
        float small = relativeSag(BONE, 1f);
        float large = relativeSag(BONE * 4f, 4f);
        assertEquals(
                small,
                large,
                0.02f,
                "the same settings hang the same fraction of the chain: " + small + " vs " + large);
        // and the fixture is actually doing something — two chains that both hang nothing would pass
        assertTrue(small > 0.02f, "and they do hang, at " + small);
    }

    /**
     * Sags a chain of {@code bone}-long links for two seconds under settings authored in blocks and
     * converted for a rig with {@code units} model units to the block, and returns how far the tip
     * ends up below the pose as a fraction of the chain's own length.
     */
    private static float relativeSag(float bone, float units) {
        Skeleton skeleton = buildSkeleton(bone);
        LocalPose local = new LocalPose(4);
        ModelPose pose = new ModelPose(4);
        skeleton.copyBindPoseTo(local);
        pose.computeFrom(skeleton, local);

        AnimDynamicsSettings authored = free();
        authored.angularSpringConstant = 120f;
        AnimDynamicsSettings settings = new AnimDynamicsSettings();
        authored.copyScaledInto(settings, units);
        // an acceleration crosses the same way a length does — AnimDynamicsSim.measure divides the
        // world's gravity by the rig's scale before handing it over
        Vector3f gravity = new Vector3f(0f, -9.8f * units, 0f);

        AnimDynamicsChain chain = new AnimDynamicsChain();
        assertTrue(
                chain.build(
                        skeleton,
                        pose,
                        "tail1",
                        "tail3",
                        true,
                        settings,
                        List.of(freeBody().scaled(units))),
                "the chain builds");
        for (int i = 0; i < 120; i++) {
            pose.computeFrom(skeleton, local);
            chain.step(1f / 60f, pose, settings, gravity, NONE, NONE, NONE, null);
            chain.writeInto(skeleton, pose, local);
        }
        return -pose.matrix(3).getTranslation(new Vector3f()).y / (3f * bone);
    }

    /**
     * And it stays attached: the chain's root bone is nailed to wherever the animation put it. A chain that fell off
     * would pass {@link #aFreeChainFallsUnderGravity} perfectly.
     */
    @Test
    void theChainStaysAttachedToItsRoot() {
        AnimDynamicsSettings settings = free();
        AnimDynamicsChain chain = chain(settings);

        run(chain, settings, 2f, null);

        Vector3f root = joint(1);
        assertTrue(root.length() < 0.05f, "the first bone of the chain is still at its animated place, at " + root);
        // and the links have not stretched: each bone is still its own length apart
        Vector3f a = joint(1);
        Vector3f b = joint(2);
        Vector3f c = joint(3);
        assertEquals(BONE, a.distance(b), 0.05f, "first link kept its length");
        assertEquals(BONE, b.distance(c), 0.05f, "second link kept its length");
    }

    /**
     * The cone limit holds: a tight cone gives a stiff chain that barely droops, where {@link #freeBody()} lets the
     * same chain fall all the way over.
     */
    @Test
    void aTightConeKeepsTheChainStraight() {
        AnimDynamicsSettings settings = free();
        body.coneAngle = 5f;
        AnimDynamicsChain chain = chain(settings);

        run(chain, settings, 2f, null);

        Vector3f tip = tip(pose);
        assertTrue(tip.y > -0.35f, "a five-degree cone over three links barely droops, tip at " + tip);
        assertTrue(tip.x > 0.85f, "and the chain is still pointing along its own length, tip at " + tip);
    }

    /**
     * It settles. A solver that never comes to rest is the classic failure of this kind of chain, and invisible in a
     * screenshot: the tail never stops shivering. Damping is what stops it, and this says the damping reaches the
     * solver.
     *
     * <p>Written as decay rather than an absolute threshold: over twenty seconds this chain goes 0.61 → 0.024 →
     * 0.0005 → 0.00001 blocks off centre, a textbook exponential, and a fixed cut-off just picks a point on that curve
     * (a six-second fixed-threshold version failed by two centimetres).
     */
    @Test
    void itComesToRest() {
        AnimDynamicsSettings settings = free();
        AnimDynamicsChain chain = chain(settings);

        run(chain, settings, 1f, null);
        Vector3f earlyFrom = tip(pose);
        run(chain, settings, 0.25f, null);
        float early = earlyFrom.distance(tip(pose));

        // Twenty seconds, not six, and the length is the assertion. By now honest motion is a hundredth of a
        // millimetre per quarter second; residual driven by the constraint bias does not decay at all (a steady
        // shiver gravity refills every step, a centimetre per quarter second at six seconds and still there at
        // sixty). A six-second decay version passed with the bias-removal pass deleted, the bug it exists to catch.
        run(chain, settings, 19f, null);
        Vector3f lateFrom = tip(pose);
        run(chain, settings, 0.25f, null);
        Vector3f lateTo = tip(pose);
        float late = lateFrom.distance(lateTo);

        assertTrue(
                late < early * 0.001f, "the swing has decayed by a thousand times or more: " + early + " -> " + late);
        assertTrue(late < 0.0005f, "and is now imperceptible: " + lateFrom + " -> " + lateTo);
        assertEquals(-1.0f, lateTo.y, 0.02f, "hanging straight down, at " + lateTo);

        // At rest means no momentum, a different claim from "it has stopped moving much". A chain whose constraints
        // keep injecting correction velocity settles to a position but never to stillness: the solver hands it
        // speed every step and the damping takes it back the next. The position cannot see that (the movement does
        // decay below any threshold worth writing), and two mutations survived a position-only version.
        float momentum = 0f;
        for (int i = 0; i < chain.bodyCount(); i++) {
            momentum += chain.body(i).linearMomentum.length();
        }
        System.out.printf("[anim dynamics] settled: moved %.7f in a quarter second, momentum %.7f%n", late, momentum);
        assertTrue(momentum < 1.0E-4f, "the bodies carry no momentum left: " + momentum);
    }

    /** A sphere limit pushes it out: the whole of "the braid does not go through the head". */
    @Test
    void aSphereLimitKeepsTheChainOutOfIt() {
        AnimDynamicsSettings settings = free();
        AnimDynamicsChain chain = chain(settings);
        AnimDynamicsColliders colliders = new AnimDynamicsColliders();
        // In the hanging chain's way but a little off its axis: centred exactly on the rest line, which side the
        // chain goes is decided by rounding rather than by the solver.
        Vector3f centre = new Vector3f(0.15f, -0.7f, 0f);
        float radius = 0.45f;

        for (int i = 0; i < 360; i++) {
            colliders.clear();
            colliders.addSphere(centre, radius, false);
            pose.computeFrom(skeleton, local);
            chain.step(1f / 60f, pose, settings, DOWN, NONE, NONE, NONE, colliders);
            chain.writeInto(skeleton, pose, local);
        }

        for (int i = 0; i < chain.bodyCount(); i++) {
            float distance = chain.body(i).position.distance(centre);
            assertTrue(
                    distance > radius - 0.02f, "body " + i + " is outside the sphere: " + distance + " vs " + radius);
        }
        // ...and it really was in the way: without the sphere the same chain hangs straight through it
        AnimDynamicsChain unblocked = freshChain(settings);
        assertTrue(
                unblocked.body(1).position.distance(centre) < radius,
                "without the limit the middle link is inside the sphere (" + unblocked.body(1).position
                        + "), which is what makes this bite");
    }

    /** The same chain, run for the same time with nothing in its way. */
    private AnimDynamicsChain freshChain(AnimDynamicsSettings settings) {
        LocalPose spareLocal = new LocalPose(4);
        skeleton.copyBindPoseTo(spareLocal);
        ModelPose sparePose = new ModelPose(4);
        sparePose.computeFrom(skeleton, spareLocal);
        AnimDynamicsChain chain = new AnimDynamicsChain();
        chain.build(skeleton, sparePose, "tail1", "tail3", true, settings, bodies);
        for (int i = 0; i < 360; i++) {
            sparePose.computeFrom(skeleton, spareLocal);
            chain.step(1f / 60f, sparePose, settings, DOWN, NONE, NONE, NONE, null);
            chain.writeInto(skeleton, sparePose, spareLocal);
        }
        return chain;
    }

    /**
     * A teleport snaps rather than stretches. Changing dimension, mounting or a swapped model all look the same to the
     * solver: the anchor is suddenly somewhere else. Left to the constraints, the chain would be dragged across that
     * gap over the next second, visibly.
     */
    @Test
    void aTeleportSnapsTheChainBackToTheAnimation() {
        AnimDynamicsSettings settings = free();
        AnimDynamicsChain chain = chain(settings);
        run(chain, settings, 1f, null);

        // the rig is now a hundred blocks away
        local.setTranslation(0, 100f, 0f, 0f);
        pose.computeFrom(skeleton, local);
        chain.step(1f / 60f, pose, settings, DOWN, NONE, NONE, NONE, null);

        Vector3f rootBone = joint(1);
        assertTrue(
                chain.body(0).position.distance(rootBone) < 0.5f,
                "one frame later the chain is at the new place, not on the way to it");
    }

    /**
     * Everything hanging off the chain moves with it. {@code ModelPose} is fully composed, so writing a bone leaves its
     * descendants holding matrices from where it used to be; a tail ending at a leaf hides this, a bell on it does not.
     */
    @Test
    void aBoneHangingOffTheChainFollowsIt() {
        Joint[] joints = {
            new Joint("root", -1),
            new Joint("tail1", 0),
            new Joint("tail2", 1),
            new Joint("tail3", 2),
            new Joint("bell", 3),
        };
        LocalPose bind = new LocalPose(5);
        bind.identity();
        bind.setTranslation(2, BONE, 0f, 0f);
        bind.setTranslation(3, BONE, 0f, 0f);
        bind.setTranslation(4, 0.2f, 0f, 0f);
        Skeleton withBell = new Skeleton(joints, bind);
        LocalPose localPose = new LocalPose(5);
        withBell.copyBindPoseTo(localPose);
        ModelPose modelPose = new ModelPose(5);
        modelPose.computeFrom(withBell, localPose);

        AnimDynamicsSettings settings = free();
        AnimDynamicsChain chain = new AnimDynamicsChain();
        assertTrue(chain.build(withBell, modelPose, "tail1", "tail3", true, settings, bodies));
        for (int i = 0; i < 120; i++) {
            modelPose.computeFrom(withBell, localPose);
            chain.step(1f / 60f, modelPose, settings, DOWN, NONE, NONE, NONE, null);
            chain.writeInto(withBell, modelPose, localPose);
        }

        Vector3f tipBone = modelPose.matrix(3).getTranslation(new Vector3f());
        Vector3f bell = modelPose.matrix(4).getTranslation(new Vector3f());
        assertEquals(
                0.2f, tipBone.distance(bell), 0.02f, "the bell is still 0.2 from the tip it hangs off, at " + bell);
        assertTrue(bell.y < -0.5f, "and it came down with the tail rather than staying up, at " + bell);
    }

    /**
     * Starting to turn throws the chain sideways ("转身辫子会甩"), the reason the fictitious forces are ported at all.
     * The simulation runs in the rig's own space, so a character spinning where it stands has not moved as far as the
     * solver can see; without this term {@code simSpaceAngularAlpha} would be a setting that does nothing.
     *
     * <p>The force that matters is Euler, {@code -α × r}, which needs an angular acceleration (beginning or ending a
     * turn). A constant spin gives only centrifugal, which for a chain along its own radius points down its length and
     * moves it nowhere: asserting sideways motion under a constant spin measured only 1.3 cm of Coriolis, the test
     * being wrong rather than the solver.
     */
    @Test
    void startingToTurnThrowsTheChainSideways() {
        AnimDynamicsSettings settings = free();
        settings.gravityScale = 0f; // so that the only force in play is the turn
        AnimDynamicsChain chain = chain(settings);
        Vector3f spin = new Vector3f();
        Vector3f spinUp = new Vector3f(0f, 12f, 0f); // radians per second per second, about up

        for (int i = 0; i < 15; i++) { // a quarter of a second of accelerating into the turn
            spin.fma(1f / 60f, spinUp);
            pose.computeFrom(skeleton, local);
            chain.step(1f / 60f, pose, settings, NONE, NONE, spin, spinUp, null);
            chain.writeInto(skeleton, pose, local);
        }

        Vector3f tip = tip(pose);
        assertTrue(Math.abs(tip.z) > 0.15f, "the chain was left behind by the turn, tip at " + tip);
        // It must lag, not lead: turning about +Y carries the rig's +X axis towards -Z, so a chain along +X failing to
        // keep up is left behind at +Z. A sign error here swings the braid the wrong way, which reads as "the
        // animation is odd", not as a bug.
        assertTrue(tip.z > 0f, "trailing the turn rather than leading it, tip at " + tip);

        // and with no turn injected, nothing happens at all
        //
        // The pose is put back first: `writeInto` wrote the bent chain into it, and a chain built from that starts
        // already bent, so this control would report the first chain's answer.
        pose.computeFrom(skeleton, local);
        AnimDynamicsChain still = chain(settings);
        for (int i = 0; i < 15; i++) {
            pose.computeFrom(skeleton, local);
            still.step(1f / 60f, pose, settings, NONE, NONE, NONE, NONE, null);
            still.writeInto(skeleton, pose, local);
        }
        assertEquals(0f, tip(pose).z, 1.0E-4, "no turn injected, no swing");
    }

    /** Nothing the solver does may produce a not-a-number, however violently it is driven. */
    @Test
    void aViolentFrameLeavesTheChainFinite() {
        AnimDynamicsSettings settings = free();
        AnimDynamicsChain chain = chain(settings);
        Vector3f huge = new Vector3f(0f, -100000f, 0f);
        Vector3f spin = new Vector3f(500f, -500f, 500f);

        for (int i = 0; i < 30; i++) {
            pose.computeFrom(skeleton, local);
            chain.step(1f / 60f, pose, settings, huge, huge, spin, spin, null);
            chain.writeInto(skeleton, pose, local);
        }

        for (int i = 0; i < chain.bodyCount(); i++) {
            assertTrue(chain.body(i).isFinite(), "body " + i + " is still a number");
        }
        Vector3f tip = tip(pose);
        assertTrue(
                Float.isFinite(tip.x) && Float.isFinite(tip.y) && Float.isFinite(tip.z),
                "and so is the pose it wrote, " + tip);
    }

    /** A chain named after bones that are not there builds nothing rather than throwing. */
    @Test
    void anUnknownBoneBuildsNoChain() {
        AnimDynamicsChain chain = new AnimDynamicsChain();
        assertFalse(chain.build(skeleton, pose, "nope", "", true, free(), bodies), "no such root");
        assertFalse(
                chain.build(skeleton, pose, "tail1", "root", true, free(), bodies), "a tip that is not under the root");
        assertFalse(chain.isBuilt());
        // and stepping an unbuilt chain is a no-op rather than a crash
        assertEquals(0, chain.step(1f / 60f, pose, free(), DOWN, NONE, NONE, NONE, null));
    }

    /**
     * An empty tip name follows the rig down to the leaf, so an author who names the top of a braid need not also find
     * its last bone.
     */
    @Test
    void anEmptyTipFollowsTheChainToItsLeaf() {
        AnimDynamicsChain chain = new AnimDynamicsChain();
        assertTrue(chain.build(skeleton, pose, "tail1", "", true, free(), bodies));
        assertEquals(3, chain.bodyCount(), "root to leaf is three bones");
        assertEquals(3, chain.jointOf(2), "and the last of them is the leaf");
    }

    /**
     * The editor and the solver agree about which bones the chain is: the editor keeps one body row per bone through
     * the same call, so a disagreement would be a row for a bone the solver never simulates.
     */
    @Test
    void chainJointsIsTheOneAnswerToWhichBonesTheChainIs() {
        assertArrayEquals(new int[] {1, 2, 3}, AnimDynamicsChain.chainJoints(skeleton, "tail1", "tail3", true));
        assertArrayEquals(
                new int[] {1, 2, 3},
                AnimDynamicsChain.chainJoints(skeleton, "tail1", "", true),
                "no chain end: down to the leaf");
        assertArrayEquals(
                new int[] {2},
                AnimDynamicsChain.chainJoints(skeleton, "tail2", "tail3", false),
                "chain off: the bound bone alone, whatever the chain end says");
        assertNull(AnimDynamicsChain.chainJoints(skeleton, "tail2", "tail1", true), "a chain end above the bound bone");
        assertNull(AnimDynamicsChain.chainJoints(skeleton, "nope", "", true), "no such bound bone");
        assertNull(AnimDynamicsChain.chainJoints(skeleton, "nope", "", false), "…chain or not");
    }

    /**
     * With the chain off (Unreal's {@code bChain} false) the bound bone is the whole simulation: one body, and
     * everything under it follows that bone as it would any animated bone. A pouch, a bell, an earring.
     */
    @Test
    void chainOffSimulatesTheBoundBoneAlone() {
        AnimDynamicsSettings settings = free();
        AnimDynamicsChain chain = new AnimDynamicsChain();
        assertTrue(chain.build(skeleton, pose, "tail1", "tail3", false, settings, bodies));
        assertEquals(1, chain.bodyCount(), "one body");
        assertEquals(1, chain.jointOf(0), "on the bound bone");

        run(chain, settings, 2f, null);

        // the one simulated bone swung down, and the two bones under it — not simulated at all —
        // came with it, still their own length apart
        Vector3f tail2 = joint(2);
        Vector3f tail3 = joint(3);
        assertTrue(tail2.y < -0.3f, "the bone under the simulated one hangs with it, at " + tail2);
        assertEquals(BONE, tail2.distance(tail3), 0.02f, "and the rest of the rig follows rigidly, tip at " + tail3);
    }

    /**
     * Each bone finds its own row and a bone without one borrows the first: the prototype rule of Unreal's
     * {@code UpdateChainPhysicsBodyDefinitions}, applied at build time, so a node authored with one row runs the whole
     * chain on it.
     */
    @Test
    void aBodyFindsItsOwnRowAndTheRestBorrowTheFirst() {
        AnimPhysBodyDefinition first = freeBody();
        first.boundBone = BoneName.of("tail1");
        AnimPhysBodyDefinition last = freeBody();
        last.boundBone = BoneName.of("tail3");
        last.coneAngle = 5f;
        AnimDynamicsChain chain = chain(free(), List.of(first, last));
        assertSame(first, chain.definition(0), "tail1 has its own row");
        assertSame(first, chain.definition(1), "tail2 has none and borrows the first");
        assertSame(last, chain.definition(2), "tail3 has its own row");

        // and with no rows at all, every body runs on the class's own defaults
        AnimDynamicsChain bare = chain(free(), List.of());
        for (int i = 0; i < bare.bodyCount(); i++) {
            assertNotNull(bare.definition(i));
            assertEquals(new AnimPhysBodyDefinition().coneAngle, bare.definition(i).coneAngle, 1.0E-6f);
        }
    }

    /**
     * A cone is that body's own, the point of a row per bone. The first link hangs free and the two below are held
     * within five degrees of the animation, so the chain hangs one link down and runs on horizontally: a shape no
     * single cone makes, and one a lookup handing every bone the same row would never produce.
     */
    @Test
    void aPerBodyConeIsThatBodysOwn() {
        AnimPhysBodyDefinition hinge = freeBody();
        hinge.boundBone = BoneName.of("tail1");
        AnimPhysBodyDefinition stiff = freeBody();
        stiff.boundBone = BoneName.of("tail2");
        stiff.coneAngle = 5f;
        AnimPhysBodyDefinition stiffToo = stiff.copy();
        stiffToo.boundBone = BoneName.of("tail3");
        AnimDynamicsSettings settings = free();

        run(chain(settings, List.of(hinge, stiff, stiffToo)), settings, 2f, null);

        Vector3f tail2 = joint(2);
        Vector3f tail3 = joint(3);
        assertTrue(tail2.y < -0.3f, "the free first link hangs, its end at " + tail2);
        Vector3f along = new Vector3f(tail3).sub(tail2).normalize();
        assertTrue(along.x > 0.95f, "and the stiff links below it still run along the animation's +X: " + along);
    }

    /**
     * An angular range bounds the swing per axis (Unreal's {@code Angular} type, {@code ConstrainAngularRange}): the
     * bone runs along X, gravity swings it about Z, and it rests against the Z range. Thirty degrees holds like a
     * thirty-degree cone; eighty lets it hang.
     */
    @Test
    void anAngularRangeBoundsTheSwingPerAxis() {
        float held = droopWithZRange(30f);
        float loose = droopWithZRange(80f);
        assertTrue(held > 20f && held < 38f, "held at the thirty-degree range: " + held + " degrees");
        assertTrue(loose > 55f, "and free to hang past an eighty-degree one: " + loose + " degrees");
    }

    private float droopWithZRange(float degrees) {
        skeleton.copyBindPoseTo(local);
        pose.computeFrom(skeleton, local);
        AnimPhysBodyDefinition ranged = freeBody();
        ranged.angularConstraintType = AnimPhysAngularConstraintType.Angular;
        ranged.twistAxis = AnimPhysTwistAxis.AxisX;
        ranged.angularLimitsMin.set(0f, 0f, -degrees);
        ranged.angularLimitsMax.set(0f, 0f, degrees);
        AnimDynamicsSettings settings = free();
        run(chain(settings, List.of(ranged)), settings, 2f, null);
        Vector3f tip = tip(pose);
        return (float) Math.toDegrees(Math.atan2(-tip.y, tip.x));
    }

    /**
     * An angular range also drives twist back to nothing, which a cone cannot: a cone only bounds how far the axis
     * leans, and a link spun about its own length is inside every cone. Unreal's range always locks the twist
     * ({@code TargetTwist = JointBias · 2 · −Twist / dt}, whatever the limits say about the twist axis), and so does
     * ours.
     */
    @Test
    void anAngularRangeDrivesTwistBackToZero() {
        AnimPhysBodyDefinition ranged = freeBody();
        ranged.angularConstraintType = AnimPhysAngularConstraintType.Angular;
        ranged.twistAxis = AnimPhysTwistAxis.AxisX;
        ranged.angularLimitsMin.set(-180f, -180f, -180f); // every swing free, so only the twist acts
        ranged.angularLimitsMax.set(180f, 180f, 180f);
        assertTrue(twistAfterASpinOf60Degrees(ranged) < 5f, "the twist is driven back");

        // the control: a cone, however wide, has nothing to say about twist and leaves it
        assertTrue(twistAfterASpinOf60Degrees(freeBody()) > 50f, "a cone leaves the twist where it was");
    }

    /** Twists every link sixty degrees about its own length, runs two weightless seconds, and reads the first link's twist back. */
    private float twistAfterASpinOf60Degrees(AnimPhysBodyDefinition row) {
        skeleton.copyBindPoseTo(local);
        pose.computeFrom(skeleton, local);
        AnimDynamicsSettings settings = free();
        settings.gravityScale = 0f;
        AnimDynamicsChain chain = chain(settings, List.of(row));
        for (int i = 0; i < chain.bodyCount(); i++) {
            chain.body(i).orientation.rotateX((float) Math.toRadians(60));
        }
        run(chain, settings, 2f, null, NONE);
        return twistAboutX(chain.body(0).orientation);
    }

    /** The turn about X in a swing-twist split of {@code q}, in degrees. */
    private static float twistAboutX(Quaternionf q) {
        return (float) Math.toDegrees(2.0 * Math.atan2(Math.abs(q.x), Math.abs(q.w)));
    }

    /**
     * A free axis slides and the linear spring brings it back (Unreal's {@code Linear … Limit Type = Free} with
     * {@code bLinearSpring}): with the joint's Y freed the chain falls away from its bone; with the spring on it hangs
     * a little below and stays there.
     */
    @Test
    void aFreeAxisSlidesAndTheLinearSpringBringsItBack() {
        AnimPhysBodyDefinition sliding = freeBody();
        sliding.linearYLimitType = AnimPhysLinearConstraintType.Free;
        AnimDynamicsSettings settings = free();
        run(chain(settings, List.of(sliding)), settings, 1f, null);
        Vector3f fallen = joint(1);
        assertTrue(fallen.y < -1f, "with Y free and nothing to hold it, the root joint falls away, to " + fallen);

        skeleton.copyBindPoseTo(local);
        pose.computeFrom(skeleton, local);
        settings.linearSpringConstant = 60f;
        run(chain(settings, List.of(sliding)), settings, 1f, null);
        Vector3f held = joint(1);
        // gravity against the spring: g / K of sag, about a sixth of a block
        assertTrue(
                held.y < -0.02f && held.y > -0.5f,
                "with the spring it hangs a little below its bone and no further, at " + held);
    }

    /**
     * A limited axis slides within its range and no further (Unreal's {@code ConstrainAlongDirection} with a range):
     * the joint may drop a fifth of a block along its Y and is caught there.
     */
    @Test
    void aLimitedAxisSlidesOnlyWithinItsRange() {
        AnimPhysBodyDefinition sliding = freeBody();
        sliding.linearAxesMin.set(0f, -0.2f, 0f);
        sliding.linearAxesMax.set(0f, 0f, 0f);
        assertFalse(sliding.linearFullyLocked(), "a range is not a ball joint");
        AnimDynamicsSettings settings = free();

        run(chain(settings, List.of(sliding)), settings, 1f, null);

        Vector3f root = joint(1);
        assertEquals(-0.2f, root.y, 0.06f, "the root joint dropped to the end of its range, at " + root);
        assertEquals(0f, root.x, 0.03f, "and slid along nothing else, at " + root);

        // and inside the range nothing holds it: weightless, a joint allowed a fifth of a block either way stays
        // where the animation put it, where a lock driven to either end would not
        skeleton.copyBindPoseTo(local);
        pose.computeFrom(skeleton, local);
        sliding.linearAxesMin.set(0f, -0.2f, 0f);
        sliding.linearAxesMax.set(0f, 0.2f, 0f);
        settings.gravityScale = 0f;
        run(chain(settings, List.of(sliding)), settings, 1f, null, NONE);
        assertEquals(0f, joint(1).y, 0.01f, "a range is free inside itself, root joint at " + joint(1));
    }

    /**
     * An authored box, offset and collision type are used as typed (Unreal's {@code BoxExtents},
     * {@code LocalJointOffset}, {@code CollisionType}); a zero box and zero offset mean "fit the body to the bone".
     */
    @Test
    void authoredBoxOffsetAndCollisionTypeAreUsedAsTyped() {
        AnimPhysBodyDefinition typed = freeBody();
        typed.boxExtents.set(0.1f, 0.2f, 0.4f);
        typed.localJointOffset.set(0f, -0.15f, 0f);
        typed.collisionType = AnimPhysCollisionType.OuterSphere;
        AnimDynamicsChain chain = chain(free(), List.of(typed));
        AnimPhysBody first = chain.body(0);
        assertEquals(0.2f, first.collisionRadius, 1.0E-6f, "the outer sphere is half the box's longest side");
        assertEquals(
                new Vector3f(0f, -0.15f, 0f), first.position, "the body sits at its authored offset from the joint");

        typed.collisionType = AnimPhysCollisionType.InnerSphere;
        assertEquals(
                0.05f,
                chain(free(), List.of(typed)).body(0).collisionRadius,
                1.0E-6f,
                "the inner sphere is half the shortest");
        typed.collisionType = AnimPhysCollisionType.CoM;
        assertEquals(
                0f, chain(free(), List.of(typed)).body(0).collisionRadius, 1.0E-6f, "a centre of mass has no size");
        typed.collisionType = AnimPhysCollisionType.CustomSphere;
        assertEquals(
                0.02f,
                chain(free(), List.of(typed)).body(0).collisionRadius,
                1.0E-6f,
                "a custom sphere is the radius as typed");

        // and the fitted default: half a bone down its own +X, as thick as the radius
        AnimPhysBody fitted = chain(free()).body(0);
        assertEquals(new Vector3f(BONE * 0.5f, 0f, 0f), fitted.position, "a fitted body hangs half a bone down");
        assertEquals(0.02f, fitted.collisionRadius, 1.0E-6f);
    }

    /** A body row survives the trip through the text the option carries, and a damaged row degrades a field rather than the graph. */
    @Test
    void aBodyDefinitionSurvivesItsRowAsText() {
        AnimPhysBodyDefinition row = new AnimPhysBodyDefinition();
        row.boundBone = BoneName.of("tail2");
        row.boxExtents.set(0.1f, 0.2f, 0.3f);
        row.localJointOffset.set(0.01f, -0.02f, 0.03f);
        row.angularConstraintType = AnimPhysAngularConstraintType.Angular;
        row.twistAxis = AnimPhysTwistAxis.AxisZ;
        row.coneAngle = 12.5f;
        row.angularLimitsMin.set(-1f, -2f, -3f);
        row.angularLimitsMax.set(4f, 5f, 6f);
        row.linearXLimitType = AnimPhysLinearConstraintType.Free;
        row.linearZLimitType = AnimPhysLinearConstraintType.Free;
        row.linearAxesMin.set(-0.1f, -0.2f, -0.3f);
        row.linearAxesMax.set(0.4f, 0.5f, 0.6f);
        row.collisionType = AnimPhysCollisionType.InnerSphere;
        row.sphereCollisionRadius = 0.07f;

        AnimPhysBodyDefinition back = AnimPhysBodyDefinition.parse(AnimPhysBodyDefinition.write(row));
        assertEquals("tail2", back.boundBone.name());
        assertEquals(row.boxExtents, back.boxExtents);
        assertEquals(row.localJointOffset, back.localJointOffset);
        assertEquals(AnimPhysAngularConstraintType.Angular, back.angularConstraintType);
        assertEquals(AnimPhysTwistAxis.AxisZ, back.twistAxis);
        assertEquals(12.5f, back.coneAngle, 1.0E-6f);
        assertEquals(row.angularLimitsMin, back.angularLimitsMin);
        assertEquals(row.angularLimitsMax, back.angularLimitsMax);
        assertEquals(AnimPhysLinearConstraintType.Free, back.linearXLimitType);
        assertEquals(AnimPhysLinearConstraintType.Limited, back.linearYLimitType);
        assertEquals(AnimPhysLinearConstraintType.Free, back.linearZLimitType);
        assertEquals(row.linearAxesMin, back.linearAxesMin);
        assertEquals(row.linearAxesMax, back.linearAxesMax);
        assertEquals(AnimPhysCollisionType.InnerSphere, back.collisionType);
        assertEquals(0.07f, back.sphereCollisionRadius, 1.0E-6f);

        // a hand-edited row with one unreadable number keeps the default for that field only
        AnimPhysBodyDefinition damaged = AnimPhysBodyDefinition.parse("tail1|x,y,z|0,0,0|Nope|AxisY|abc");
        assertEquals("tail1", damaged.boundBone.name());
        assertEquals(new Vector3f(), damaged.boxExtents, "an unreadable vector stays at its default");
        assertEquals(
                AnimPhysAngularConstraintType.Cone,
                damaged.angularConstraintType,
                "an unknown type stays at its default");
        assertEquals(AnimPhysTwistAxis.AxisY, damaged.twistAxis, "while the readable fields around it arrive");
        assertEquals(30f, damaged.coneAngle, 1.0E-6f, "an unreadable number stays at its default");
        // and a row cut short is the defaults from there on
        AnimPhysBodyDefinition shortRow = AnimPhysBodyDefinition.parse("tail3");
        assertEquals("tail3", shortRow.boundBone.name());
        assertEquals(0.06f, shortRow.sphereCollisionRadius, 1.0E-6f);
    }

    /**
     * The same wall-clock time produces the same result at any frame rate: the reason for the fixed substep and the
     * time debt. A chain that settles differently at 144 fps than at 30 is judged by eye and never reported, so it has
     * to be asserted.
     */
    @Test
    void theFrameRateDoesNotChangeWhereItEndsUp() {
        AnimDynamicsSettings settings = free();
        // Exactly the same total time on both sides, twelve times apart in rate, measured mid-swing. Two nearby
        // rates two seconds into the fall agree whatever the solver does (the chain is hanging by then); that
        // version passed with the fixed substep deleted. And unequal totals (8 × 1/15 = 0.533 s against 0.5) fail by
        // measuring two different amounts of simulation.
        Vector3f at240 = tipAfter(settings, 1f / 240f, 120); // 0.5 s
        Vector3f at20 = tipAfter(settings, 1f / 20f, 10); // 0.5 s

        assertEquals(at240.x, at20.x, 0.03f, "x agrees: " + at240 + " vs " + at20);
        assertEquals(at240.y, at20.y, 0.03f, "y agrees: " + at240 + " vs " + at20);
        assertEquals(at240.z, at20.z, 0.03f, "z agrees: " + at240 + " vs " + at20);
    }

    private Vector3f tipAfter(AnimDynamicsSettings settings, float step, int frames) {
        LocalPose localPose = new LocalPose(4);
        skeleton.copyBindPoseTo(localPose);
        ModelPose modelPose = new ModelPose(4);
        modelPose.computeFrom(skeleton, localPose);
        AnimDynamicsChain chain = new AnimDynamicsChain();
        chain.build(skeleton, modelPose, "tail1", "tail3", true, settings, bodies);
        for (int i = 0; i < frames; i++) {
            modelPose.computeFrom(skeleton, localPose);
            chain.step(step, modelPose, settings, DOWN, NONE, NONE, NONE, null);
            chain.writeInto(skeleton, modelPose, localPose);
        }
        return modelPose.matrix(3).getTranslation(new Vector3f());
    }
}
