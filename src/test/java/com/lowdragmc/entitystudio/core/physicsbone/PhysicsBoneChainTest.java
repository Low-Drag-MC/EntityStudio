package com.lowdragmc.entitystudio.core.physicsbone;

import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>The physics-bone solver, on its own</b>.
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
 */
class PhysicsBoneChainTest {

    private static final float BONE = 0.5f;
    private static final Vector3f DOWN = new Vector3f(0f, -9.8f, 0f);
    private static final Vector3f NONE = new Vector3f();

    private final Skeleton skeleton = buildSkeleton();
    private final LocalPose local = new LocalPose(4);
    private final ModelPose pose = new ModelPose(4);

    PhysicsBoneChainTest() {
        skeleton.copyBindPoseTo(local);
        pose.computeFrom(skeleton, local);
    }

    private static Skeleton buildSkeleton() {
        Joint[] joints = {
                new Joint("root", -1),
                new Joint("tail1", 0),
                new Joint("tail2", 1),
                new Joint("tail3", 2),
        };
        LocalPose bind = new LocalPose(4);
        bind.identity();
        bind.setTranslation(2, BONE, 0f, 0f);
        bind.setTranslation(3, BONE, 0f, 0f);
        return new Skeleton(joints, bind);
    }

    private PhysicsBoneChain chain(PhysicsBoneSettings settings) {
        PhysicsBoneChain chain = new PhysicsBoneChain();
        assertTrue(chain.build(skeleton, pose, "tail1", "tail3", settings), "the chain builds");
        assertEquals(3, chain.bodyCount(), "three bones are simulated");
        return chain;
    }

    private static PhysicsBoneSettings free() {
        PhysicsBoneSettings settings = new PhysicsBoneSettings();
        settings.coneAngle = 180f;   // no angular limit at all
        settings.thickness = 0.02f;
        return settings;
    }

    /** Runs {@code seconds} of simulation at 60 fps and leaves the result in {@link #pose}. */
    private void run(PhysicsBoneChain chain, PhysicsBoneSettings settings, float seconds,
                     PhysicsBoneColliders colliders) {
        int frames = Math.round(seconds * 60f);
        for (int i = 0; i < frames; i++) {
            // ⚠️ The animated pose is recomputed each frame, exactly as the real frame does: the
            // chain must be stepped against the animation, never against its own previous output.
            pose.computeFrom(skeleton, local);
            chain.step(1f / 60f, pose, settings, DOWN, NONE, NONE, NONE, colliders);
            chain.writeInto(skeleton, pose, local);
        }
    }

    private Vector3f tip(ModelPose modelPose) {
        return modelPose.matrix(3).getTranslation(new Vector3f());
    }

    /**
     * ⭐⭐⭐ <b>It falls.</b>
     *
     * <p>The one behaviour the whole feature is: a chain held out sideways, with nothing holding it
     * up, ends up hanging. Everything else here is about it doing so <i>tidily</i>.
     */
    @Test
    void aFreeChainFallsUnderGravity() {
        PhysicsBoneSettings settings = free();
        PhysicsBoneChain chain = chain(settings);
        assertEquals(0f, tip(pose).y, 1.0E-4, "it starts level");

        run(chain, settings, 2f, null);

        Vector3f tip = tip(pose);
        assertTrue(tip.y < -0.9f, "after two seconds the tip hangs below the root, at " + tip);
        assertTrue(tip.x < 0.4f, "and it is no longer stuck out sideways, at " + tip);
    }

    /**
     * ⭐⭐ <b>And it stays attached.</b>
     *
     * <p>The chain's root bone is nailed to wherever the animation put it. A chain that fell off
     * would pass the test above perfectly.
     */
    @Test
    void theChainStaysAttachedToItsRoot() {
        PhysicsBoneSettings settings = free();
        PhysicsBoneChain chain = chain(settings);

        run(chain, settings, 2f, null);

        Vector3f root = pose.matrix(1).getTranslation(new Vector3f());
        assertTrue(root.length() < 0.05f,
                "the first bone of the chain is still at its animated place, at " + root);
        // and the links have not stretched: each bone is still its own length apart
        Vector3f a = pose.matrix(1).getTranslation(new Vector3f());
        Vector3f b = pose.matrix(2).getTranslation(new Vector3f());
        Vector3f c = pose.matrix(3).getTranslation(new Vector3f());
        assertEquals(BONE, a.distance(b), 0.05f, "first link kept its length");
        assertEquals(BONE, b.distance(c), 0.05f, "second link kept its length");
    }

    /**
     * ⭐⭐⭐ <b>The cone limit holds.</b>
     *
     * <p>The parameter an author reaches for first, and the one that is meaningless if it is not
     * enforced: a tight cone must produce a stiff chain that barely droops, where {@link #free()}
     * lets the same chain fall all the way over.
     */
    @Test
    void aTightConeKeepsTheChainStraight() {
        PhysicsBoneSettings settings = free();
        settings.coneAngle = 5f;
        PhysicsBoneChain chain = chain(settings);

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
        PhysicsBoneSettings settings = free();
        PhysicsBoneChain chain = chain(settings);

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

        assertTrue(late < early * 0.001f,
                "the swing has decayed by a thousand times or more: " + early + " -> " + late);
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
        System.out.printf("[physics bone] settled: moved %.7f in a quarter second, momentum %.7f%n",
                late, momentum);
        assertTrue(momentum < 1.0E-4f, "the bodies carry no momentum left: " + momentum);
    }

    /**
     * ⭐⭐⭐ <b>A sphere limit pushes it out</b> — this is P2, and the whole of "the braid does not go
     * through the head".
     */
    @Test
    void aSphereLimitKeepsTheChainOutOfIt() {
        PhysicsBoneSettings settings = free();
        PhysicsBoneChain chain = chain(settings);
        PhysicsBoneColliders colliders = new PhysicsBoneColliders();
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
            assertTrue(distance > radius - 0.02f,
                    "body " + i + " is outside the sphere: " + distance + " vs " + radius);
        }
        // ...and it really was in the way: without the sphere the same chain hangs straight through it
        PhysicsBoneChain unblocked = freshChain(settings);
        assertTrue(unblocked.body(1).position.distance(centre) < radius,
                "without the limit the middle link is inside the sphere ("
                        + unblocked.body(1).position + "), which is what makes this bite");
    }

    /** The same chain, run for the same time with nothing in its way. */
    private PhysicsBoneChain freshChain(PhysicsBoneSettings settings) {
        LocalPose spareLocal = new LocalPose(4);
        skeleton.copyBindPoseTo(spareLocal);
        ModelPose sparePose = new ModelPose(4);
        sparePose.computeFrom(skeleton, spareLocal);
        PhysicsBoneChain chain = new PhysicsBoneChain();
        chain.build(skeleton, sparePose, "tail1", "tail3", settings);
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
        PhysicsBoneSettings settings = free();
        PhysicsBoneChain chain = chain(settings);
        run(chain, settings, 1f, null);

        // the rig is now a hundred blocks away
        local.setTranslation(0, 100f, 0f, 0f);
        pose.computeFrom(skeleton, local);
        chain.step(1f / 60f, pose, settings, DOWN, NONE, NONE, NONE, null);

        Vector3f rootBone = pose.matrix(1).getTranslation(new Vector3f());
        assertTrue(chain.body(0).position.distance(rootBone) < 0.5f,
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

        PhysicsBoneSettings settings = free();
        PhysicsBoneChain chain = new PhysicsBoneChain();
        assertTrue(chain.build(withBell, modelPose, "tail1", "tail3", settings));
        for (int i = 0; i < 120; i++) {
            modelPose.computeFrom(withBell, localPose);
            chain.step(1f / 60f, modelPose, settings, DOWN, NONE, NONE, NONE, null);
            chain.writeInto(withBell, modelPose, localPose);
        }

        Vector3f tipBone = modelPose.matrix(3).getTranslation(new Vector3f());
        Vector3f bell = modelPose.matrix(4).getTranslation(new Vector3f());
        assertEquals(0.2f, tipBone.distance(bell), 0.02f,
                "the bell is still 0.2 from the tip it hangs off, at " + bell);
        assertTrue(bell.y < -0.5f, "and it came down with the tail rather than staying up, at " + bell);
    }

    /**
     * ⭐⭐⭐ <b>Starting to turn throws the chain sideways</b> — "转身辫子会甩", and the whole reason the
     * fictitious forces are ported at all.
     *
     * <p>The simulation runs in the rig's own space, so a character that spins where it stands has
     * not moved as far as the solver can see, and a chain would sit perfectly still. Without this
     * term {@code turnResponse} would be a setting that does nothing.
     *
     * <p>⚠️ The force that matters is <b>Euler</b>, {@code -α × r}, which needs an angular
     * <i>acceleration</i> — a character beginning or ending a turn. A constant spin gives only
     * centrifugal, which for a chain lying along its own radius points straight down its length and
     * moves it nowhere. The first version of this test asserted sideways motion under a constant spin
     * and measured 1.3 cm of Coriolis, which is the solver being right and the test being wrong.
     */
    @Test
    void startingToTurnThrowsTheChainSideways() {
        PhysicsBoneSettings settings = free();
        settings.gravityScale = 0f;   // so that the only force in play is the turn
        PhysicsBoneChain chain = chain(settings);
        Vector3f spin = new Vector3f();
        Vector3f spinUp = new Vector3f(0f, 12f, 0f);   // radians per second per second, about up

        for (int i = 0; i < 15; i++) {   // a quarter of a second of accelerating into the turn
            spin.fma(1f / 60f, spinUp);
            pose.computeFrom(skeleton, local);
            chain.step(1f / 60f, pose, settings, NONE, NONE, spin, spinUp, null);
            chain.writeInto(skeleton, pose, local);
        }

        Vector3f tip = tip(pose);
        assertTrue(Math.abs(tip.z) > 0.15f,
                "the chain was left behind by the turn, tip at " + tip);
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
        PhysicsBoneChain still = chain(settings);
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
        PhysicsBoneSettings settings = free();
        PhysicsBoneChain chain = chain(settings);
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
        assertTrue(Float.isFinite(tip.x) && Float.isFinite(tip.y) && Float.isFinite(tip.z),
                "and so is the pose it wrote, " + tip);
    }

    /** A chain named after bones that are not there builds nothing rather than throwing. */
    @Test
    void anUnknownBoneBuildsNoChain() {
        PhysicsBoneChain chain = new PhysicsBoneChain();
        assertFalse(chain.build(skeleton, pose, "nope", "", free()), "no such root");
        assertFalse(chain.build(skeleton, pose, "tail1", "root", free()),
                "a tip that is not under the root");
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
        PhysicsBoneChain chain = new PhysicsBoneChain();
        assertTrue(chain.build(skeleton, pose, "tail1", "", free()));
        assertEquals(3, chain.bodyCount(), "root to leaf is three bones");
        assertEquals(3, chain.jointOf(2), "and the last of them is the leaf");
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
        PhysicsBoneSettings settings = free();
        // ⚠️⚠️ <b>Exactly the same total time on both sides</b>, and twelve times apart in rate, and
        // measured mid-swing.
        //
        // Two nearby rates two seconds into the fall agree whatever the solver does, because by then
        // the chain is hanging and there is nothing left to disagree about — a sweep found the first
        // version of this passing with the fixed substep deleted entirely. And the second version
        // compared 8 frames of 1/15 against 120 of 1/240, which is 0.533 seconds against 0.5: it
        // "failed" by measuring two different amounts of simulation.
        Vector3f at240 = tipAfter(settings, 1f / 240f, 120);   // 0.5 s
        Vector3f at20 = tipAfter(settings, 1f / 20f, 10);      // 0.5 s

        assertEquals(at240.x, at20.x, 0.03f, "x agrees: " + at240 + " vs " + at20);
        assertEquals(at240.y, at20.y, 0.03f, "y agrees: " + at240 + " vs " + at20);
        assertEquals(at240.z, at20.z, 0.03f, "z agrees: " + at240 + " vs " + at20);
    }

    private Vector3f tipAfter(PhysicsBoneSettings settings, float step, int frames) {
        LocalPose localPose = new LocalPose(4);
        skeleton.copyBindPoseTo(localPose);
        ModelPose modelPose = new ModelPose(4);
        modelPose.computeFrom(skeleton, localPose);
        PhysicsBoneChain chain = new PhysicsBoneChain();
        chain.build(skeleton, modelPose, "tail1", "tail3", settings);
        for (int i = 0; i < frames; i++) {
            modelPose.computeFrom(skeleton, localPose);
            chain.step(step, modelPose, settings, DOWN, NONE, NONE, NONE, null);
            chain.writeInto(skeleton, modelPose, localPose);
        }
        return modelPose.matrix(3).getTranslation(new Vector3f());
    }

}