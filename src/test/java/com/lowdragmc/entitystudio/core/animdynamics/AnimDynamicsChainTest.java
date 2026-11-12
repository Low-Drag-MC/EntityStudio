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
 * <b>The Anim Dynamics solver, on its own</b>.
 *
 * <p>⚠️ A unit test, which is the whole point of not using a physics engine. The solver is arithmetic
 * over arrays: no level, no native library, no thread, no registry. Every behaviour a player would
 * complain about — a tail that does not fall, one that falls through the body, one that never settles,
 * one that flies off after a teleport — is a number that can be checked here in milliseconds instead
 * of a screenshot somebody has to look at.
 *
 * <h2>The rig under test</h2>
 *
 * <p>Four joints: a root, then a three-bone chain running along <b>+X</b> in half-block steps. Along
 * X rather than along the gravity axis on purpose — a chain hanging straight down a vertical gravity
 * is at an equilibrium, and whether it topples is then decided by floating-point noise rather than by
 * the solver.
 *
 * <p>The per-body setup is one prototype row with no bone on it — the cone opened right up and a
 * thin link — which every bone of the chain borrows, exactly as a node authored with one row runs.
 * Tests about the per-body table build their own rows.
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
            // ⚠️ The animated pose is recomputed each frame, exactly as the real frame does: the
            // chain must be stepped against the animation, never against its own previous output.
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
     * ⭐⭐⭐ <b>A simulated chain is still the same bones.</b>
     *
     * <p>The joints are held by {@code positionNailed}, so every bone has to come out of the solver
     * the length it went in at: a chain is a rig, not a rope, and a skinned mesh stretches with it.
     * Checked on the <b>pose</b> rather than on the bodies, because that is what the renderer and
     * every other reader sees.
     *
     * <p>⚠️⚠️⚠️ <b>At garment scale, which is where this stops being free.</b> The angular spring is an
     * explicit force integrated per substep and a body's inertia goes with the <i>square</i> of its
     * bone, so the same constant that is gentle on a tail is violent on a hem and the chain comes
     * apart. Measured on this fixture at 32 blocks/s², as a multiple of the bone it should be:
     *
     * <pre>
     *   bone 0.16, 60 Hz:   spring 30 → 1.02x    45 → 1.54x    60 → 8.8x
     *   bone 0.16, 120 Hz:  spring 30 → 1.01x    45 → 1.00x    60 → 1.00x
     *   bone 0.10, 60 Hz:   spring 15 → 1.05x    30 → 14.5x
     *   bone 0.10, 120 Hz:  spring 30 → 1.01x
     * </pre>
     *
     * <p>So the cure for a chain that comes apart is a shorter step, not a softer spring — which is
     * why the skirt example's twelve chains run at 120 Hz. This test pins the two corners that recipe
     * stands on; the ones above it are a note rather than an assertion, because asserting that
     * something explodes would freeze the wart.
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
     * ⭐⭐⭐ <b>It falls.</b>
     *
     * <p>The one behaviour the whole feature is: a chain held out sideways, with nothing holding it
     * up, ends up hanging. Everything else here is about it doing so <i>tidily</i>.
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
     * ⭐⭐⭐ <b>Stiffness holds it up.</b>
     *
     * <p>The cone is a wall and gravity leans on it: with nothing else, a chain sags to the limit and
     * stays there, which looks like a broken tail rather than a swinging one. Unreal's answer is an
     * angular spring ({@code bAngularSpring} / {@code AngularSpringConstant}, off by default), a
     * torque back towards the pose proportional to how far off it is — and it is the difference
     * between a tail that follows a walk cycle and one that hangs off the animal.
     *
     * <p>⚠️ Measured against the SAME chain with the spring off, not against a number: how far a
     * chain sags depends on the cone, the damping and the bone length, so "it ends up above −0.9"
     * would be a statement about this fixture rather than about the spring.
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
     * ⭐⭐ <b>And turning it up holds it closer.</b>
     *
     * <p>The one property that makes the number tunable at all: an author turns it up until the
     * chain follows the animation as closely as the look wants. A spring that helped but did not
     * <i>keep</i> helping — because the cone took over, or because the solver saturated — would
     * leave them turning a knob that has stopped doing anything, which is worse than no knob.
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
        // ⚠️ And the range is USEFUL, not merely ordered: off, the tip hangs most of the chain's
        // own length; at the value the fox demo is authored with it is within a tenth of it. A
        // spring that only ever moved the tip by a hair would satisfy the loop above and would be
        // a knob an author could not reach a look with. Chain length here is 3 × BONE.
        assertTrue(sag[0] > 1.5f * 0.5f, "off, it hangs: " + seen);
        assertTrue(sag[2] < 1.5f * 0.1f, "at 120 it holds within a tenth of its length: " + seen);
    }

    /**
     * ⭐⭐⭐ <b>Every link's cone is measured from the ANIMATION, not from the link above it.</b>
     *
     * <p>The difference is what a tail looks like. Measured against the parent <i>body</i>, three
     * 30° links compose into 90° of fold and nothing anywhere pulls the chain back towards the pose
     * — the tail curls up on itself and then wanders, which is exactly the "it knots and drifts"
     * this was reported as. Measured against the animated bone, 30° means what an author reads it
     * as: this bone may be up to 30° from where the animation has it, and the chain as a whole
     * cannot leave the pose by more than that however many links it has.
     *
     * <p>⚠️ No spring here on purpose. With one, the cone would not be the only thing holding the
     * chain and a folded chain could still be dragged back, so this would pass either way.
     */
    @Test
    void aConeIsMeasuredFromTheAnimationNotFromTheLinkAbove() {
        AnimDynamicsSettings settings = free();
        body.coneAngle = 30f;
        settings.angularSpringConstant = 0f;

        run(chain(settings), settings, 2f, null);

        // The animated chain runs along +X. Held against the animation the whole thing leans to the
        // cone and no further — the tip comes to rest about 31° below the pose. Composed link by
        // link it is 30° then 60°, which puts the tip at 45°.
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
     * ⭐⭐ <b>A planar limit is a floor</b> — Unreal's {@code PlanarLimits}, through the whole
     * authoring path: a plane bound to a bone, read off the pose by {@code AnimDynamicsSim} each
     * frame, and handed to the solver as the one-sided constraint it already had. The chain is
     * dropped onto it and must land on it rather than fall through — and must actually land, so
     * that a plane that held the chain up by mistake would fail too.
     */
    @Test
    void aPlanarLimitIsAFloor() {
        AnimDynamicsSettings settings = free();
        AnimDynamicsSim sim = new AnimDynamicsSim();
        sim.measure(new Matrix4f(), new Matrix4f(), 9.8f, settings);
        // ⚠️ Below the first link's reach and above the second's. A plane constrains body CENTRES
        // (Unreal's ConstrainPlanar does the same), so a floor closer than the first link would
        // hold the centres up while the joints between them hung below it — a jammed chain, not a
        // resting one. Free, the tip joint hangs at −1.0; on this floor the last link lies along
        // it and the joint above it ends up around −0.82.
        List<AnimPhysPlanarLimit> floor = List.of(new AnimPhysPlanarLimit("root", 0f, -0.8f, 0f, 0f, 1f, 0f));
        for (int i = 0; i < 120; i++) {
            // ⚠️ against the ANIMATION each frame — the bind pose here — never against the chain's
            // own previous output, exactly as the node hands the source pose in fresh every frame
            skeleton.copyBindPoseTo(local);
            pose.computeFrom(skeleton, local);
            assertTrue(
                    sim.apply(1f / 60f, skeleton, pose, local, "tail1", "tail3", settings, bodies, List.of(), floor),
                    "the chain built and stepped");
        }
        // ⚠️ Read off the BODIES, which is what the plane constrains — a joint between two links
        // can sit below a floor the links' centres are resting on. Free, the last body's centre
        // hangs at −1.25.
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
     * ⭐⭐⭐ <b>The same authored numbers look the same on a rig of a different size.</b>
     *
     * <p>glTF carries no unit convention, so one rig's model space is a hundred times another's, and
     * {@code copyScaledInto} — with {@code AnimPhysBodyDefinition.scaled} for the per-body lengths —
     * is what stops an author having to know which. A length is easy to see being converted;
     * {@link AnimDynamicsSettings#angularSpringConstant} is an angular momentum and carries the
     * length <i>squared</i>, and it went unconverted at first — on a rig in its own units the tail
     * would have hung a different amount from the identical settings, which reads as the setting
     * not working rather than as a unit slipping.
     *
     * <p>Measured as a <b>fraction of the chain's own length</b>, because that is what "looks the
     * same" means for something judged by eye.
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
     * ⭐⭐ <b>And it stays attached.</b>
     *
     * <p>The chain's root bone is nailed to wherever the animation put it. A chain that fell off
     * would pass the test above perfectly.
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
     * ⭐⭐⭐ <b>The cone limit holds.</b>
     *
     * <p>The parameter an author reaches for first, and the one that is meaningless if it is not
     * enforced: a tight cone must produce a stiff chain that barely droops, where {@link #freeBody()}
     * lets the same chain fall all the way over.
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
     * ⭐⭐ <b>It settles.</b>
     *
     * <p>A solver that never comes to rest is the classic failure of this kind of chain and it is
     * invisible in a screenshot: the tail simply never stops shivering. Damping is what stops it, and
     * this is what says the damping is reaching the solver.
     *
     * <p>⚠️ Written as <b>decay</b> rather than as an absolute threshold, after the first version
     * measured at six seconds and failed by two centimetres. Measured over twenty seconds this chain
     * goes 0.61 → 0.024 → 0.0005 → 0.00001 blocks off centre, which is a textbook exponential and
     * exactly right; a fixed cut-off just picks an arbitrary point on that curve and calls anything
     * to the left of it a bug.
     */
    @Test
    void itComesToRest() {
        AnimDynamicsSettings settings = free();
        AnimDynamicsChain chain = chain(settings);

        run(chain, settings, 1f, null);
        Vector3f earlyFrom = tip(pose);
        run(chain, settings, 0.25f, null);
        float early = earlyFrom.distance(tip(pose));

        // ⚠️ Twenty seconds, not six, and the length is the assertion. A real swing decays
        // exponentially — measured over twenty seconds this chain goes 0.61 → 0.024 → 0.0005 →
        // 0.00001 blocks off centre — so by now honest motion is a hundredth of a millimetre per
        // quarter second. Bias-driven residual does not decay at all: it is a steady shiver that
        // gravity refills every step, and it sat at a centimetre per quarter second at six seconds
        // and would still be there at sixty. A mutation sweep found the shorter version of this test
        // passing with the bias-removal pass deleted — the exact bug it was written to catch.
        run(chain, settings, 19f, null);
        Vector3f lateFrom = tip(pose);
        run(chain, settings, 0.25f, null);
        Vector3f lateTo = tip(pose);
        float late = lateFrom.distance(lateTo);

        assertTrue(
                late < early * 0.001f, "the swing has decayed by a thousand times or more: " + early + " -> " + late);
        assertTrue(late < 0.0005f, "and is now imperceptible: " + lateFrom + " -> " + lateTo);
        assertEquals(-1.0f, lateTo.y, 0.02f, "hanging straight down, at " + lateTo);

        // ⚠️⚠️ <b>At rest means no momentum</b>, and that is a different claim from "it has stopped
        // moving much". A chain whose constraints keep injecting correction velocity settles to a
        // position and never settles to a <i>stillness</i>: the solver hands it speed on every step
        // and the damping takes it back on the next, for ever. Watching the position cannot see that
        // — the movement it produces does eventually decay below any threshold worth writing — and
        // two mutation entries survived a position-only version of this test for exactly that reason.
        float momentum = 0f;
        for (int i = 0; i < chain.bodyCount(); i++) {
            momentum += chain.body(i).linearMomentum.length();
        }
        System.out.printf("[anim dynamics] settled: moved %.7f in a quarter second, momentum %.7f%n", late, momentum);
        assertTrue(momentum < 1.0E-4f, "the bodies carry no momentum left: " + momentum);
    }

    /**
     * ⭐⭐⭐ <b>A sphere limit pushes it out</b> — this is P2, and the whole of "the braid does not go
     * through the head".
     */
    @Test
    void aSphereLimitKeepsTheChainOutOfIt() {
        AnimDynamicsSettings settings = free();
        AnimDynamicsChain chain = chain(settings);
        AnimDynamicsColliders colliders = new AnimDynamicsColliders();
        // ⚠️ Sitting in the hanging chain's way, but a little off its axis: a sphere centred exactly
        // on the rest line leaves the chain no reason to prefer one side, and which way it goes is
        // then decided by rounding rather than by the solver.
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
     * ⭐⭐ <b>A teleport snaps rather than stretches.</b>
     *
     * <p>The catch-all. Changing dimension, mounting, or the model being swapped all look the same to
     * the solver: the anchor is suddenly somewhere else entirely. Left to the constraints, the chain
     * is dragged across that gap over the next second — visibly, and across the whole map.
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
     * ⭐⭐ <b>Everything hanging off the chain moves with it.</b>
     *
     * <p>{@code ModelPose} is fully composed, so writing a bone leaves its descendants holding
     * matrices derived from where that bone used to be. A tail ending at a leaf hides this
     * completely; a bell on the end of it does not.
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
     * ⭐⭐⭐ <b>Starting to turn throws the chain sideways</b> — "转身辫子会甩", and the whole reason the
     * fictitious forces are ported at all.
     *
     * <p>The simulation runs in the rig's own space, so a character that spins where it stands has
     * not moved as far as the solver can see, and a chain would sit perfectly still. Without this
     * term {@code simSpaceAngularAlpha} would be a setting that does nothing.
     *
     * <p>⚠️ The force that matters is <b>Euler</b>, {@code -α × r}, which needs an angular
     * <i>acceleration</i> — a character beginning or ending a turn. A constant spin gives only
     * centrifugal, which for a chain lying along its own radius points straight down its length and
     * moves it nowhere. The first version of this test asserted sideways motion under a constant spin
     * and measured 1.3 cm of Coriolis, which is the solver being right and the test being wrong.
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
        // ⚠️ It must LAG, not lead, and which way that is takes working out rather than guessing:
        // turning about +Y carries the rig's own +X axis towards -Z, so a chain lying along +X and
        // failing to keep up is left behind at +Z. Asserted because a sign error here would give a
        // braid that swings the wrong way — which reads as "the animation is odd", not as a bug.
        assertTrue(tip.z > 0f, "trailing the turn rather than leading it, tip at " + tip);

        // and with the response switched off entirely, nothing happens at all
        //
        // ⚠️ The pose is put back first. `writeInto` wrote the bent chain into it, and a second chain
        // built from that starts already bent — which made this control "fail" with exactly the
        // first chain's answer, and looked for a moment like the injection being impossible to turn
        // off. The shared pose is the test harness, not the solver.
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
     * <b>An empty tip name follows the rig down to the leaf.</b>
     *
     * <p>The friendly default: an author who names the top of a braid should not also have to find
     * the name of the last bone in it.
     */
    @Test
    void anEmptyTipFollowsTheChainToItsLeaf() {
        AnimDynamicsChain chain = new AnimDynamicsChain();
        assertTrue(chain.build(skeleton, pose, "tail1", "", true, free(), bodies));
        assertEquals(3, chain.bodyCount(), "root to leaf is three bones");
        assertEquals(3, chain.jointOf(2), "and the last of them is the leaf");
    }

    /**
     * <b>The editor and the solver agree about which bones the chain is</b> — the editor keeps one
     * body row per bone through the same call, so a disagreement would be a row for a bone the
     * solver never simulates.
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
     * ⭐⭐ <b>With the chain off, the bound bone is the whole simulation</b> — Unreal's
     * {@code bChain} false: one body, on one bone, and everything under it follows that bone the
     * way it would follow any animated bone. A pouch, a bell, an earring.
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
     * ⭐⭐ <b>Each bone finds its own row; a bone without one borrows the first</b> — the prototype
     * rule of Unreal's {@code UpdateChainPhysicsBodyDefinitions}, applied at build time so that a
     * node authored with one row runs the whole chain on it, and a node with rows for some bones
     * runs the others on the first.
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
     * ⭐⭐⭐ <b>A cone is that body's own</b> — the whole point of a table with a row per bone. The
     * first link is free to hang and the two below it are held within five degrees of the
     * animation, so the chain hangs one link down and then runs on horizontally: a shape no single
     * cone can make, and one a lookup that handed every bone the same row would never produce.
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
     * ⭐⭐⭐ <b>An angular range bounds the swing per axis</b> — Unreal's {@code Angular} constraint
     * type ({@code ConstrainAngularRange}): the bone runs along X, gravity swings it about Z, and the
     * Z range is what it comes to rest against — thirty degrees holds like a thirty-degree cone,
     * eighty lets it hang.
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
     * ⭐⭐ <b>…and drives twist back to nothing</b>, which a cone cannot: a cone only says how far the
     * bone's axis may lean, and a link spun about its own length is inside every cone. Unreal's
     * range always locks the twist ({@code TargetTwist = JointBias · 2 · −Twist / dt}, whatever the
     * limits say about the twist axis), and so does this.
     */
    @Test
    void anAngularRangeDrivesTwistBackToZero() {
        AnimPhysBodyDefinition ranged = freeBody();
        ranged.angularConstraintType = AnimPhysAngularConstraintType.Angular;
        ranged.twistAxis = AnimPhysTwistAxis.AxisX;
        ranged.angularLimitsMin.set(-180f, -180f, -180f); // every swing free, so only the twist acts
        ranged.angularLimitsMax.set(180f, 180f, 180f);
        assertTrue(twistAfterASpinOf60Degrees(ranged) < 5f, "the twist is driven back");

        // ⚠️ the control: a cone, however wide, has nothing to say about twist and leaves it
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
     * ⭐⭐ <b>A free axis slides, and the linear spring is what brings it back</b> — Unreal's
     * {@code Linear … Limit Type = Free} with {@code bLinearSpring}. With the joint's Y axis freed
     * the whole chain simply falls away from its bone; with the spring on it hangs a little below and
     * stays there.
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
     * ⭐⭐ <b>A limited axis slides within its range and no further</b> — Unreal's
     * {@code ConstrainAlongDirection} with a range: the joint may drop a fifth of a block along its
     * Y and is caught there.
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

        // ⚠️ and INSIDE the range nothing holds it: weightless, a joint allowed a fifth of a block
        // either way stays where the animation put it, where a lock driven to either end would not
        skeleton.copyBindPoseTo(local);
        pose.computeFrom(skeleton, local);
        sliding.linearAxesMin.set(0f, -0.2f, 0f);
        sliding.linearAxesMax.set(0f, 0.2f, 0f);
        settings.gravityScale = 0f;
        run(chain(settings, List.of(sliding)), settings, 1f, null, NONE);
        assertEquals(0f, joint(1).y, 0.01f, "a range is free inside itself, root joint at " + joint(1));
    }

    /**
     * <b>An authored box, offset and collision type are used exactly as typed</b> — Unreal's
     * {@code BoxExtents}, {@code LocalJointOffset} and {@code CollisionType}, where a zero box and a
     * zero offset mean "fit the body to the bone".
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
     * ⚠️ <b>The same wall-clock time produces the same result at any frame rate.</b>
     *
     * <p>The reason for the fixed substep and the time debt. A chain that settles differently at 144
     * fps than at 30 is not a bug anybody reports — it is judged entirely by eye — so it has to be
     * asserted rather than noticed.
     */
    @Test
    void theFrameRateDoesNotChangeWhereItEndsUp() {
        AnimDynamicsSettings settings = free();
        // ⚠️⚠️ <b>Exactly the same total time on both sides</b>, and twelve times apart in rate, and
        // measured mid-swing.
        //
        // Two nearby rates two seconds into the fall agree whatever the solver does, because by then
        // the chain is hanging and there is nothing left to disagree about — a sweep found the first
        // version of this passing with the fixed substep deleted entirely. And the second version
        // compared 8 frames of 1/15 against 120 of 1/240, which is 0.533 seconds against 0.5: it
        // "failed" by measuring two different amounts of simulation.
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
