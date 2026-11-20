package com.lowdragmc.entitystudio.core.controlrig.locomotion;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.controlrig.RigWorld;
import com.lowdragmc.entitystudio.core.ik.Trs;
import java.lang.management.ManagementFactory;
import org.joml.Vector3f;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * {@link RigLocomotor} walking a six-legged body over a floor: what a walk is made of, stated as properties of the
 * feet rather than as numbers read back from it.
 */
class RigLocomotorTest {

    private static final float FLOOR = 64f;
    private static final float DT = 1f / 60f;

    /**
     * Three pairs of legs, left then right, front to back. Each pair is a set, whose two feet alternate; the middle
     * pair runs half a stride behind the other two, which makes the classic two tripods: front-left, middle-right and
     * rear-left step together, and so do the other three.
     */
    private static final float[][] HOMES = {
        {-0.6f, -0.6f}, {0.6f, -0.6f},
        {-0.6f, 0f}, {0.6f, 0f},
        {-0.6f, 0.6f}, {0.6f, 0.6f},
    };

    private static boolean inFirstTripod(int foot) {
        return foot == 0 || foot == 3 || foot == 4;
    }

    private static final class Walker {
        final RigLocomotor locomotor = new RigLocomotor();
        final RigLocomotor.Settings settings = new RigLocomotor.Settings();
        final Trs goal = new Trs();
        final RigWorld world = RigWorld.flat(FLOOR);

        Walker() {
            goal.translation.set(0f, FLOOR, 0f);
            Trs pelvis = new Trs();
            pelvis.translation.set(0f, FLOOR + 0.5f, 0f);
            locomotor.reset(goal, pelvis);
            int[] pairs = {locomotor.addFootSet(0f), locomotor.addFootSet(0.5f), locomotor.addFootSet(0f)};
            Trs foot = new Trs();
            for (int i = 0; i < HOMES.length; i++) {
                foot.translation.set(HOMES[i][0], FLOOR, HOMES[i][1]);
                locomotor.addFoot(pairs[i / 2], foot, 0.05f, new Vector3f());
            }
        }

        void step() {
            locomotor.simulate(settings, goal, DT, world);
        }
    }

    @Test
    void aStandingWalkerStandsStill() {
        Walker w = new Walker();
        for (int i = 0; i < 120; i++) {
            w.step();
        }
        assertTrue(w.locomotor.isFullyAtRest());
        for (int i = 0; i < HOMES.length; i++) {
            Vector3f p = w.locomotor.foot(i).currentWorld().translation;
            assertEquals(HOMES[i][0], p.x, 1e-4f);
            assertEquals(FLOOR, p.y, 1e-4f);
            assertEquals(HOMES[i][1], p.z, 1e-4f);
            assertFalse(w.locomotor.foot(i).isInSwingPhase());
        }
        assertEquals(FLOOR + 0.5f, w.locomotor.pelvisWorld().translation.y, 1e-3f, "no bob while nothing walks");
    }

    @Test
    void aWalkIsPlantedFeetThatDoNotSlideAndStepsThatAlternate() {
        Walker w = new Walker();
        // in the air for under half a stride at any speed, so the two tripods never have to overlap
        w.settings.stepping.airExtensionAtMaxSpeed = 0f;
        int feet = w.locomotor.footCount();
        Vector3f[] plantedAt = new Vector3f[feet];
        boolean[] wasPlanted = new boolean[feet];
        int[] steps = new int[feet];
        float[] highest = new float[feet];
        int bothTripodsInTheAir = 0;
        int frames = 600;
        for (int frame = 0; frame < frames; frame++) {
            w.goal.translation.z -= 0.6f * DT;
            w.step();
            boolean anyA = false;
            boolean anyB = false;
            for (int i = 0; i < feet; i++) {
                RigLocomotor.Foot foot = w.locomotor.foot(i);
                Vector3f p = foot.currentWorld().translation;
                if (foot.isInSwingPhase()) {
                    anyA |= inFirstTripod(i);
                    anyB |= !inFirstTripod(i);
                    if (wasPlanted[i]) {
                        steps[i]++;
                    }
                    wasPlanted[i] = false;
                    highest[i] = Math.max(highest[i], p.y - FLOOR);
                    assertTrue(p.y >= FLOOR - 1e-4f, "a foot in the air is not under the floor");
                } else {
                    if (wasPlanted[i]) {
                        assertEquals(0f, plantedAt[i].distance(p), 1e-5f, "a planted foot does not slide");
                    } else {
                        plantedAt[i] = new Vector3f(p);
                        assertEquals(FLOOR, p.y, 1e-3f, "a foot comes down on the floor");
                    }
                    wasPlanted[i] = true;
                }
            }
            if (anyA && anyB) {
                bothTripodsInTheAir++;
            }
        }
        for (int i = 0; i < feet; i++) {
            assertTrue(steps[i] >= 3, "foot " + i + " took " + steps[i] + " steps in ten seconds");
            assertTrue(highest[i] > 0.01f, "foot " + i + " lifted to " + highest[i]);
            assertTrue(highest[i] <= w.settings.stepping.stepHeight + 1e-3f);
        }
        assertTrue(
                bothTripodsInTheAir < frames / 10,
                "the two tripods take turns: both in the air on " + bothTripodsInTheAir + " frames of " + frames);
        // six metres walked: the body went along, and is somewhere among its feet
        Vector3f body = w.locomotor.bodyWorld().translation;
        assertTrue(body.z < -4f, "the body got to z = " + body.z);
        assertTrue(
                Math.abs(body.z - w.goal.translation.z) < 1.5f,
                "and is within a body length of where it is meant to be");
        assertEquals(0f, body.x, 0.15f);
    }

    @Test
    void fromAStandstillEachTripodLiftsTogetherAndNoFootWaitsAStrideForItsTurn() {
        Walker w = new Walker();
        int feet = w.locomotor.footCount();
        int[] firstLift = new int[feet];
        java.util.Arrays.fill(firstLift, -1);
        for (int frame = 0; frame < 240; frame++) {
            w.goal.translation.z -= 0.6f * DT;
            w.step();
            for (int i = 0; i < feet; i++) {
                if (firstLift[i] < 0 && w.locomotor.foot(i).isInSwingPhase()) {
                    firstLift[i] = frame;
                }
            }
        }
        int firstTripod = -1;
        int secondTripod = -1;
        for (int i = 0; i < feet; i++) {
            assertTrue(firstLift[i] >= 0, "foot " + i + " never lifted");
            if (inFirstTripod(i)) {
                firstTripod = firstTripod < 0 ? firstLift[i] : firstTripod;
                assertEquals(firstTripod, firstLift[i], 1, "foot " + i + " lifts with its tripod");
            } else {
                secondTripod = secondTripod < 0 ? firstLift[i] : secondTripod;
                // the middle foot of this tripod is in the group that steps half a stride off: left to catch its
                // turn up it stands a whole stride longer than the two it should lift with
                assertEquals(secondTripod, firstLift[i], 1, "foot " + i + " lifts with its tripod");
            }
        }
        assertTrue(firstTripod < secondTripod, "one tripod, then the other");
    }

    /**
     * Groups a third of a stride apart, which is a turn that falls in the middle of a step for some feet as the walk
     * starts. A foot standing still is not in the middle of a step: each lifts from the start of its own.
     */
    @Test
    void fromAStandstillNoFootStartsPartwayThroughAStepWhateverTheGroupsOffsets() {
        for (float[] offsets : new float[][] {{0f, 1f / 3f, 2f / 3f}, {0f, 0.25f, 0.4f}, {0.1f, 0.45f, 0.8f}}) {
            RigLocomotor locomotor = new RigLocomotor();
            RigLocomotor.Settings settings = new RigLocomotor.Settings();
            Trs goal = new Trs();
            goal.translation.set(0f, FLOOR, 0f);
            Trs pelvis = new Trs();
            pelvis.translation.set(0f, FLOOR + 0.5f, 0f);
            locomotor.reset(goal, pelvis);
            int[] pairs = new int[offsets.length];
            for (int i = 0; i < offsets.length; i++) {
                pairs[i] = locomotor.addFootSet(offsets[i]);
            }
            Trs at = new Trs();
            for (int i = 0; i < HOMES.length; i++) {
                at.translation.set(HOMES[i][0], FLOOR, HOMES[i][1]);
                locomotor.addFoot(pairs[i / 2], at, 0.05f, new Vector3f());
            }
            RigWorld world = RigWorld.flat(FLOOR);
            int feet = locomotor.footCount();
            boolean[] lifted = new boolean[feet];
            Vector3f[] before = new Vector3f[feet];
            for (int i = 0; i < feet; i++) {
                before[i] = new Vector3f(locomotor.foot(i).currentWorld().translation);
            }
            for (int frame = 0; frame < 360; frame++) {
                goal.translation.z -= 0.6f * DT;
                locomotor.simulate(settings, goal, DT, world);
                for (int i = 0; i < feet; i++) {
                    RigLocomotor.Foot foot = locomotor.foot(i);
                    Vector3f now = foot.currentWorld().translation;
                    if (foot.isInSwingPhase() && !lifted[i]) {
                        lifted[i] = true;
                        float through = foot.phase() / foot.phaseWhenSwingEnds();
                        String which = "offsets " + java.util.Arrays.toString(offsets) + ", foot " + i;
                        assertTrue(through < 0.5f, which + " began its first step " + through + " of the way through");
                    }
                    // and nothing crosses a step's worth of ground in a frame, lifting or landing
                    assertTrue(
                            now.distance(before[i]) < 0.12f,
                            "foot " + i + " moved " + now.distance(before[i]) + " in one frame");
                    before[i].set(now);
                }
            }
            for (int i = 0; i < feet; i++) {
                assertTrue(
                        lifted[i], "offsets " + java.util.Arrays.toString(offsets) + ": foot " + i + " never lifted");
            }
        }
    }

    /**
     * A walker moved on a call too short for a step to be due (a paused frame hands no time at all; a fast display
     * hands less than a step) is still moved: the caller says "teleport" on the one call it happened in.
     */
    @Test
    void aTeleportOnACallTooShortToStepStillHappens() {
        for (float shortCall : new float[] {0f, 0.001f}) {
            Walker w = new Walker();
            for (int i = 0; i < 30; i++) {
                w.step();
            }
            w.goal.translation.set(100f, FLOOR, -40f);
            w.locomotor.simulate(w.settings, w.goal, shortCall, w.world, true);
            for (int frame = 0; frame < 3; frame++) {
                for (int i = 0; i < HOMES.length; i++) {
                    Vector3f p = w.locomotor.foot(i).currentWorld().translation;
                    assertEquals(100f + HOMES[i][0], p.x, 1e-3f, "after a call of " + shortCall + " s, frame " + frame);
                    assertEquals(-40f + HOMES[i][1], p.z, 1e-3f);
                    assertFalse(w.locomotor.foot(i).isInSwingPhase());
                }
                assertTrue(w.locomotor.isFullyAtRest());
                // said once, on the call it moved in, as a host says it
                w.step();
            }
        }
    }

    @Test
    void theWalkerComesToRestWithEveryFootNearHome() {
        Walker w = new Walker();
        for (int frame = 0; frame < 300; frame++) {
            w.goal.translation.z -= 0.6f * DT;
            w.step();
        }
        for (int frame = 0; frame < 600 && !w.locomotor.isFullyAtRest(); frame++) {
            w.step();
        }
        assertTrue(w.locomotor.isFullyAtRest(), "ten seconds after the goal stopped");
        for (int i = 0; i < HOMES.length; i++) {
            Vector3f p = w.locomotor.foot(i).currentWorld().translation;
            float dx = p.x - (w.goal.translation.x + HOMES[i][0]);
            float dz = p.z - (w.goal.translation.z + HOMES[i][1]);
            assertTrue(
                    Math.sqrt(dx * dx + dz * dz) <= w.settings.movement.minimumStepLength + 1e-3f,
                    "foot " + i + " rests " + Math.sqrt(dx * dx + dz * dz) + " from home");
        }
    }

    @Test
    void aTeleportPutsEveryFootHomeAtOnce() {
        Walker w = new Walker();
        w.step();
        w.goal.translation.set(100f, FLOOR, -50f);
        w.settings.movement.teleport = true;
        w.step();
        w.settings.movement.teleport = false;
        for (int i = 0; i < HOMES.length; i++) {
            Vector3f p = w.locomotor.foot(i).currentWorld().translation;
            assertEquals(100f + HOMES[i][0], p.x, 1e-3f);
            assertEquals(-50f + HOMES[i][1], p.z, 1e-3f);
            assertFalse(w.locomotor.foot(i).isInSwingPhase());
        }
        assertEquals(100f, w.locomotor.bodyWorld().translation.x, 1e-3f);
        w.step();
        assertTrue(w.locomotor.isFullyAtRest(), "nothing left to walk off");
    }

    @Test
    void feetComeDownOnWhateverTheGroundIs() {
        Walker w = new Walker();
        // a step up of 0.2 across the walker's path, at z = -1.5
        RigWorld stepped = (start, end, radius, hit) ->
                RigWorld.flat(start.z() < -1.5f ? FLOOR + 0.2f : FLOOR).sweepSphere(start, end, radius, hit);
        boolean anyOnTheStep = false;
        for (int frame = 0; frame < 600; frame++) {
            w.goal.translation.z -= 0.6f * DT;
            w.locomotor.simulate(w.settings, w.goal, DT, stepped);
            for (int i = 0; i < HOMES.length; i++) {
                RigLocomotor.Foot foot = w.locomotor.foot(i);
                if (foot.isInSwingPhase()) {
                    continue;
                }
                Vector3f p = foot.currentWorld().translation;
                float ground = p.z < -1.5f ? FLOOR + 0.2f : FLOOR;
                assertEquals(ground, p.y, 0.02f, "a planted foot at z = " + p.z + " stands on the ground there");
                anyOnTheStep |= p.z < -1.5f;
            }
        }
        assertTrue(anyOnTheStep, "the walker got onto the step");
    }

    @Test
    void aStepOfTheSimulationAllocatesNothing() {
        var threads = ManagementFactory.getThreadMXBean();
        Assumptions.assumeTrue(threads instanceof com.sun.management.ThreadMXBean);
        var bean = (com.sun.management.ThreadMXBean) threads;
        Assumptions.assumeTrue(bean.isThreadAllocatedMemorySupported());
        Walker w = new Walker();
        w.settings.stepping.enableFootCollision = true;
        for (int frame = 0; frame < 2000; frame++) {
            w.goal.translation.z -= 0.6f * DT;
            w.step();
        }
        long id = Thread.currentThread().getId();
        long before = bean.getThreadAllocatedBytes(id);
        for (int frame = 0; frame < 2000; frame++) {
            w.goal.translation.z -= 0.6f * DT;
            w.step();
        }
        long allocated = bean.getThreadAllocatedBytes(id) - before;
        assertTrue(allocated < 4096, "allocated " + allocated + " bytes over 2000 frames");
    }
}
