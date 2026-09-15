package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileResult;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.control.FootPlacementLegDefinition;
import com.lowdragmc.entitystudio.core.animgraph.control.GroundProbe;
import com.lowdragmc.entitystudio.core.animgraph.control.LegIKDefinition;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.FootPlacementNode;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.DoubleUnaryOperator;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Foot Placement through the compiler, on a leg bent so its foot hangs 0.2 above the rig's origin
 * plane (hip at 1, thigh and shin 0.5 each, the knee bent so hip→foot is 0.8), over a ground the
 * test moves: down, up, in a step, and under an entity that walks. Every test reads the IK foot
 * bone the node wrote — and the pelvis, once it moves — and the last ones read the FK foot a Leg
 * IK bent onto it.
 */
class FootPlacementNodeTest {

    private static final float EPS = 2e-3f;
    private static final float DT = 1f / 60f;
    /** The pelvis held where the animation has it: the tests about the legs alone. */
    private static final Map<String, Object> NO_PELVIS = Map.of("pelvisSettings/maxOffset", 0f, "pelvisSettings/horizontalRebalancingWeight", 0f);

    // ------------------------------------------------------------------ the ground under the foot

    @Test
    void theFootFollowsTheGroundDownKeepingTheHeightTheAnimationGaveIt() {
        Graph g = new Graph(Rig.ankle(), 0.8f);
        g.ground.height = -0.05f;
        g.footPlacement(NO_PELVIS);
        assertVector(0f, 0.15f, 0f, g.rig.position(g.pose(), "ik_foot"), "0.2 above a ground at -0.05");
        assertEquals(0.2f, g.node().bound(g.instance).leg(0).distanceToPlant(), EPS, "the animation's own height");
        assertTrue(g.node().bound(g.instance).leg(0).groundFound(), "the probe hit");
    }

    @Test
    void butNotPastWhatTheLegCanReach() {
        Graph g = new Graph(Rig.ankle(), 0.8f);
        g.ground.height = -0.5f;
        g.footPlacement(NO_PELVIS);
        // hip→foot would be 1.3 of a 1.0 leg; the animation reaches 0.8 and MaxExtensionRatio 0.5 allows half the rest
        assertVector(0f, 0.1f, 0f, g.rig.position(g.pose(), "ik_foot"), "pulled back to 0.9 from the hip");
        assertEquals(1f, g.node().bound(g.instance).leg(0).limbLength(), EPS, "thigh and shin");
    }

    @Test
    void aRaisedGroundLiftsTheFootAndAWallOfItStopsAtTheHipsMinimum() {
        Graph up = new Graph(Rig.ankle(), 0.8f);
        up.ground.height = 0.3f;
        up.footPlacement(NO_PELVIS);
        assertVector(0f, 0.5f, 0f, up.rig.position(up.pose(), "ik_foot"), "0.2 above a ground at 0.3");

        Graph wall = new Graph(Rig.ankle(), 0.8f);
        wall.ground.height = 0.9f;
        wall.footPlacement(NO_PELVIS);
        // 1.1 would leave 0.1 of leg; MinExtensionRatio 0.2 keeps 0.2, so the foot stops at 0.8
        assertVector(0f, 0.8f, 0f, wall.rig.position(wall.pose(), "ik_foot"), "held at the minimum extension");
    }

    @Test
    void noGroundWithinTheProbeMeansTheMoversFloor() {
        Graph g = new Graph(Rig.ankle(), 0.8f);
        g.ground.height = -3f;   // below the probe's end
        g.rigToWorld.translation(0f, 0.5f, 0f);   // the rig stands half a block up in the world
        g.footPlacement(Map.of());
        assertVector(0f, 0.2f, 0f, g.rig.position(g.pose(), "ik_foot"),
                "the floor the mover stands on is the rig's origin plane, wherever that is in the world");
        assertFalse(g.node().bound(g.instance).leg(0).groundFound());
    }

    @Test
    void aStepAppearingUnderTheFootIsSprungNotSnapped() {
        Graph g = new Graph(Rig.ankle(), 0.8f);
        g.ground.height = 0f;
        g.footPlacement(Map.of());
        g.pose();
        g.frame();
        assertVector(0f, 0.2f, 0f, g.rig.position(g.pose(), "ik_foot"), "on the ground");
        g.ground.height = 0.3f;
        Vector3f first = g.rig.position(g.pose(), "ik_foot");
        // the plane springs from 0 towards 0.3, and the penetration limit (0.1) keeps it within 0.1 of the ground
        assertEquals(0.4f, first.y, EPS, "one frame in: as deep into the step as MaxGroundPenetration allows: " + first);
        for (int i = 0; i < 90; i++) {
            g.frame();
        }
        assertVector(0f, 0.5f, 0f, g.rig.position(g.pose(), "ik_foot"), "settled on the step");

        Graph snap = new Graph(Rig.ankle(), 0.8f);
        snap.ground.height = 0f;
        snap.footPlacement(Map.of("interpolationSettings/enableFloorInterpolation", false));
        snap.pose();
        snap.ground.height = 0.3f;
        assertVector(0f, 0.5f, 0f, snap.rig.position(snap.pose(), "ik_foot"), "without the spring it is there at once");
    }

    @Test
    void withMoreRoomToSinkTheSpringShowsMoreOfItsCurve() {
        Graph g = new Graph(Rig.ankle(), 0.8f);
        g.ground.height = 0f;
        g.footPlacement(Map.of("traceSettings/maxGroundPenetration", -1f));
        g.pose();
        g.ground.height = 0.3f;
        float first = g.rig.position(g.pose(), "ik_foot").y;
        assertTrue(first > 0.2f && first < 0.4f, "one frame of a 1000-stiffness spring: " + first);
        float second = g.rig.position(g.pose(), "ik_foot").y;
        assertTrue(second > first, "still rising: " + second);
    }

    // ------------------------------------------------------------------ the lock

    @Test
    void aPlantedFootStaysInTheWorldWhileTheBodyWalksThenLetsGoAndReplants() {
        Graph g = new Graph(Rig.ankle(), 0.92f);   // the foot 0.08 above the ground: within DistanceToGround
        g.ground.height = 0f;
        g.footPlacement(with(NO_PELVIS, "plantSpeedMode", "Graph"));
        g.pose();
        FootPlacementNode.Leg leg = g.node().bound(g.instance).leg(0);
        assertEquals(FootPlacementNode.PlantType.Planted, leg.plantType(), "still, low: planted on the first frame");
        for (int step = 1; step <= 2; step++) {
            g.rigToWorld.translation(0.1f * step, 0f, 0f);
            assertVector(-0.1f * step, 0.08f, 0f, g.rig.position(g.pose(), "ik_foot"),
                    "the body moved " + step + " tenths, the foot stayed put in the world");
            assertEquals(FootPlacementNode.PlantType.Planted, leg.plantType());
        }
        // three tenths out the leg would be 0.968 long: past the 0.96 MaxExtensionRatio allows on a
        // 0.92 reach, so the heel lifts and the foot comes back towards the hip by the difference
        g.rigToWorld.translation(0.3f, 0f, 0f);
        Vector3f stretched = g.rig.position(g.pose(), "ik_foot");
        assertEquals(FootPlacementNode.PlantType.Planted, leg.plantType(), "still planted");
        assertEquals(0.96f, stretched.distance(0f, 1f, 0f), EPS, "held at the leg's allowed reach: " + stretched);
        assertTrue(stretched.x > -0.3f && stretched.x < -0.29f, "pulled a little towards the hip: " + stretched);
        g.rigToWorld.translation(0.4f, 0f, 0f);   // past the unplant radius of 0.35
        Vector3f released = g.rig.position(g.pose(), "ik_foot");
        assertEquals(FootPlacementNode.PlantType.Unplanted, leg.plantType(), "dragged too far: let go");
        assertTrue(released.x > -0.3f && released.x < -0.2f, "springing back from -0.3: " + released);
        for (int i = 0; i < 60; i++) {
            g.frame();
        }
        Vector3f settled = g.rig.position(g.pose(), "ik_foot");
        assertEquals(FootPlacementNode.PlantType.Replanted, leg.plantType(), "back within the replant radius: planted again");
        assertTrue(Math.abs(settled.x) <= 0.35f * 0.35f + 0.01f && Math.abs(settled.x) > 0.05f,
                "held where it replanted, inside the replant radius: " + settled);
    }

    @Test
    void aFastOrHighFootDoesNotPlant() {
        Graph high = new Graph(Rig.ankle(), 0.8f);   // 0.2 above: past DistanceToGround
        high.ground.height = 0f;
        high.footPlacement(Map.of("plantSpeedMode", "Graph"));
        high.pose();
        assertEquals(FootPlacementNode.PlantType.Unplanted, high.node().bound(high.instance).leg(0).plantType());
        high.rigToWorld.translation(0.1f, 0f, 0f);
        assertVector(0f, 0.2f, 0f, high.rig.position(high.pose(), "ik_foot"), "and follows the body");

        Graph manual = new Graph(Rig.ankle(), 0.92f);   // low, but Manual speed with no curve reads the threshold
        manual.ground.height = 0f;
        manual.footPlacement(Map.of());
        manual.pose();
        assertEquals(FootPlacementNode.PlantType.Unplanted, manual.node().bound(manual.instance).leg(0).plantType(),
                "no speed curve: assumed moving");

        Graph unlocked = new Graph(Rig.ankle(), 0.92f);
        unlocked.ground.height = 0f;
        unlocked.footPlacement(Map.of("plantSpeedMode", "Graph", "plantSettings/lockType", "Unlocked"));
        unlocked.pose();
        assertEquals(FootPlacementNode.PlantType.Unplanted, unlocked.node().bound(unlocked.instance).leg(0).plantType(),
                "Unlocked never plants");
    }

    @Test
    void aDisableLockCurveKeepsTheFootFreeAndADisableLegCurveHandsItBackToTheAnimation() {
        Rig rig = Rig.ankle();
        Clip clip = rig.bent(0.92f, new ClipCurve("NoLock", Interpolation.LINEAR, new float[]{0f, 1f}, new float[]{1f, 1f}));
        Graph g = new Graph(rig, clip);
        g.ground.height = 0f;
        FootPlacementLegDefinition leg = Graph.ankleLeg();
        leg.disableLockCurveName = "NoLock";
        g.footPlacement(with(NO_PELVIS, "plantSpeedMode", "Graph"), leg);
        g.pose();
        g.rigToWorld.translation(0.1f, 0f, 0f);
        assertVector(0f, 0.08f, 0f, g.rig.position(g.pose(), "ik_foot"), "lock alpha 0: the foot goes with the body");
        assertEquals(FootPlacementNode.PlantType.Unplanted, g.node().bound(g.instance).leg(0).plantType(),
                "and it never counted as planted — Unreal's WantsToPlant says no at lock alpha 0");

        Clip off = rig.bent(0.8f, new ClipCurve("NoLeg", Interpolation.LINEAR, new float[]{0f, 1f}, new float[]{1f, 1f}));
        Graph disabled = new Graph(rig, off);
        disabled.ground.height = -0.05f;
        FootPlacementLegDefinition legOff = Graph.ankleLeg();
        legOff.disableLegCurveName = "NoLeg";
        disabled.footPlacement(NO_PELVIS, legOff);
        assertVector(0f, 0.2f, 0f, disabled.rig.position(disabled.pose(), "ik_foot"), "the leg is the animation's");
    }

    @Test
    void goingIrrelevantAndBackStartsAfresh() {
        Graph g = new Graph(Rig.ankle(), 0.92f);
        g.ground.height = 0f;
        g.footPlacement(with(NO_PELVIS, "plantSpeedMode", "Graph", "lodThreshold", 0));
        g.pose();
        g.rigToWorld.translation(0.1f, 0f, 0f);
        g.pose();
        g.rigToWorld.translation(0.2f, 0f, 0f);
        assertVector(-0.2f, 0.08f, 0f, g.rig.position(g.pose(), "ik_foot"), "planted, the body two tenths on");
        g.instance.setLodLevel(1);   // gated off for a frame: the pose passes through
        assertVector(0f, 0.08f, 0f, g.rig.position(g.pose(), "ik_foot"));
        g.instance.setLodLevel(0);
        // back: a fresh start plants where the foot is NOW, not where it was held
        assertVector(0f, 0.08f, 0f, g.rig.position(g.pose(), "ik_foot"), "no memory of the old plant");
        assertEquals(FootPlacementNode.PlantType.Planted, g.node().bound(g.instance).leg(0).plantType());
    }

    // ------------------------------------------------------------------ the pelvis

    @Test
    void thePelvisDropsSoTheFootReachesALowerGround() {
        Graph g = new Graph(Rig.ankle(), 0.8f);
        g.ground.height = -0.5f;
        g.footPlacement(Map.of("pelvisSettings/enableInterpolation", false));
        ModelPose pose = g.pose();
        // the foot wants -0.3; the leg keeps its 0.8 reach only if the hips come down by the 0.5 the ground did
        assertVector(0f, 0.5f, 0f, g.rig.position(pose, "hips"), "the pelvis dropped by the step");
        assertVector(0f, -0.3f, 0f, g.rig.position(pose, "ik_foot"), "and the foot reached the ground");
        assertVector(0f, 0.5f, 0f, g.node().bound(g.instance).pelvisOut(new Vector3f()));

        Graph sprung = new Graph(Rig.ankle(), 0.8f);
        sprung.ground.height = -0.5f;
        sprung.footPlacement(Map.of());
        float first = sprung.rig.position(sprung.pose(), "hips").y;
        assertTrue(first < 1f && first > 0.5f, "the pelvis spring is on its way: " + first);
        for (int i = 0; i < 120; i++) {
            sprung.frame();
        }
        assertVector(0f, 0.5f, 0f, sprung.rig.position(sprung.pose(), "hips"), "and arrives");
        assertVector(0f, -0.3f, 0f, sprung.rig.position(sprung.pose(), "ik_foot"));
    }

    @Test
    void theMaxOffsetCapsTheDropAndTheFootStopsWhereTheLegRunsOut() {
        Graph capped = new Graph(Rig.ankle(), 0.8f);
        capped.ground.height = -0.7f;   // ⚠️ within the probe's reach of 1.0 below the foot; -0.9 would be a miss
        capped.footPlacement(Map.of("pelvisSettings/enableInterpolation", false));
        // ⚠️ the cap is applied by the interpolator; off, the solve is only limited by the legs themselves
        ModelPose pose = capped.pose();
        assertVector(0f, 0.3f, 0f, capped.rig.position(pose, "hips"), "the hips go down 0.7 to keep the 0.8 reach");
        assertVector(0f, -0.5f, 0f, capped.rig.position(pose, "ik_foot"));

        Graph limited = new Graph(Rig.ankle(), 0.8f);
        limited.ground.height = -0.7f;
        limited.footPlacement(Map.of());
        for (int i = 0; i < 180; i++) {
            limited.frame();
        }
        pose = limited.pose();
        assertVector(0f, 0.5f, 0f, limited.rig.position(pose, "hips"), "MaxOffset 0.5 stops the drop");
        assertVector(0f, -0.4f, 0f, limited.rig.position(pose, "ik_foot"), "and the foot stops 0.9 from the hip");
    }

    @Test
    void aRaisedGroundRaisesThePelvisToo() {
        Graph g = new Graph(Rig.ankle(), 0.8f);
        g.ground.height = 0.3f;
        g.footPlacement(Map.of("pelvisSettings/enableInterpolation", false));
        ModelPose pose = g.pose();
        assertVector(0f, 1.3f, 0f, g.rig.position(pose, "hips"), "up by the step, so the leg is not folded");
        assertVector(0f, 0.5f, 0f, g.rig.position(pose, "ik_foot"));
    }

    /** Doc 36 §6 I3's gate: one foot on the ground and one on a step below, the pelvis between them. */
    @Test
    void twoFeetOnDifferentStepsShareOnePelvis() {
        Graph g = new Graph(Rig.twoLegs(), 0.8f);
        g.ground.heightAt = x -> x < 0 ? 0.0 : -0.5;   // the left foot on the ground, the right foot over a drop
        g.footPlacement(Map.of("pelvisSettings/enableInterpolation", false), Graph.leg("l"), Graph.leg("r"));
        ModelPose pose = g.pose();
        // the right leg wants the hips 0.5 down and may extend to 0.9 (0.4 down); the left leg wants them where
        // they are. Johansen's blend: from the lowest wish (-0.5) back towards the tightest limit (-0.4) by
        // (avg - min) * (max - min) / ((avg - min) + (max - min)) = 0.25 * 0.1 / 0.35 — a drop of 0.429, the
        // right leg a little extended and the left leg compressed to make it so
        assertVector(0f, 0.5709f, 0f, g.rig.position(pose, "hips"), "between the lowest leg's wish and its limit");
        assertVector(-0.2f, 0.2f, 0f, g.rig.position(pose, "ik_l"), "the left foot where the animation had it");
        assertVector(0.2f, -0.3f, 0f, g.rig.position(pose, "ik_r"), "the right foot on its step");
    }

    /** The other bound: a foot up on a wall may not be crushed into its hip, whatever the low foot wants. */
    @Test
    void aFootHighOnAWallKeepsThePelvisFromCrushingItsLeg() {
        Graph g = new Graph(Rig.twoLegs(), 0.8f);
        g.ground.heightAt = x -> x < 0 ? 0.5 : -0.5;   // the left foot on a wall half a block up, the right over a drop
        g.footPlacement(Map.of("pelvisSettings/enableInterpolation", false), Graph.leg("l"), Graph.leg("r"));
        ModelPose pose = g.pose();
        // Johansen's blend would drop the hips 0.417; the left leg's minimum extension (0.2 of 1.0) lets them
        // drop 0.3 at most, and that bound wins
        assertVector(0f, 0.7f, 0f, g.rig.position(pose, "hips"), "held up by the high foot's minimum extension");
        assertVector(-0.2f, 0.5f, 0f, g.rig.position(pose, "ik_l"), "the left foot pushed down to the leg's minimum");
        assertVector(0.2f, -0.2f, 0f, g.rig.position(pose, "ik_r"), "the right foot as far down as the leg reaches");
    }

    @Test
    void thePelvisShiftsOverAPlantedFootAndADisableCurveHoldsIt() {
        Graph g = new Graph(Rig.ankle(), 0.92f);
        g.ground.height = 0f;
        g.footPlacement(Map.of("plantSpeedMode", "Graph", "pelvisSettings/enableInterpolation", false));
        g.pose();
        g.rigToWorld.translation(0.2f, 0f, 0f);
        ModelPose pose = g.pose();
        assertVector(-0.2f, 0.08f, 0f, g.rig.position(pose, "ik_foot"), "the foot held in the world");
        assertEquals(-0.06f, g.rig.position(pose, "hips").x, EPS, "the hips over it by the rebalancing weight (0.3)");
        // and down by what the held foot costs: the plant target is first pulled 0.075 towards the animation's
        // foot (half the 0.15 foot, HeelLiftRatio), leaving it 0.065 out from the shifted hip; a 0.92 reach then
        // meets the hip's vertical at 0.9977 above the foot's 0.08, half a millimetre under that by the nudge
        assertEquals(0.9972f, g.rig.position(pose, "hips").y, EPS, "the heel lifts before the hips drop");

        Graph none = new Graph(Rig.ankle(), 0.92f);
        none.ground.height = 0f;
        none.footPlacement(Map.of("plantSpeedMode", "Graph", "pelvisSettings/enableInterpolation", false,
                "pelvisSettings/horizontalRebalancingWeight", 0f));
        none.pose();
        none.rigToWorld.translation(0.2f, 0f, 0f);
        assertEquals(0f, none.rig.position(none.pose(), "hips").x, EPS, "weight 0: no shift");

        Rig rig = Rig.ankle();
        Clip clip = rig.bent(0.8f, new ClipCurve("NoPelvis", Interpolation.LINEAR, new float[]{0f, 1f}, new float[]{1f, 1f}));
        Graph held = new Graph(rig, clip);
        held.ground.height = -0.5f;
        held.footPlacement(Map.of("pelvisSettings/enableInterpolation", false, "pelvisSettings/disablePelvisCurveName", "NoPelvis"));
        pose = held.pose();
        assertVector(0f, 1f, 0f, held.rig.position(pose, "hips"), "the curve holds the pelvis");
        assertVector(0f, 0.1f, 0f, held.rig.position(pose, "ik_foot"), "so the foot stops where the leg runs out");
    }

    /** The other clamp: a leg that would have to fold keeps the pelvis up, whatever the lower leg wishes. */
    @Test
    void aLegThatWouldFoldKeepsThePelvisUp() {
        Graph g = new Graph(Rig.twoLegs(), 0.8f);
        g.ground.heightAt = x -> x < 0 ? 0.5 : -0.5;   // the left foot on a block, the right foot over a drop
        g.footPlacement(Map.of("pelvisSettings/enableInterpolation", false), Graph.leg("l"), Graph.leg("r"));
        ModelPose pose = g.pose();
        // the right leg wishes the hips 0.5 down (the blend would settle on 0.417); the left leg, its foot
        // lifted to 0.7, may compress to no less than 0.2 of leg above the 0.2 the animation holds it up:
        // a pelvis no lower than 0.7, and the left foot pushed down to the leg's minimum under it
        assertVector(0f, 0.7f, 0f, g.rig.position(pose, "hips"), "held up by the leg that would fold");
        assertVector(-0.2f, 0.5f, 0f, g.rig.position(pose, "ik_l"), "the left foot the minimum extension below the hips");
    }

    /** {@code MaxOffsetHorizontal}: a foot held far out sideways does not drag the hips down with it. */
    @Test
    void theHorizontalLimitKeepsTheHipsFromFollowingAFarFootDown() {
        Map<String, Object> options = Map.of("plantSpeedMode", "Graph", "pelvisSettings/enableInterpolation", false,
                "plantSettings/unplantRadius", 1f);
        Graph free = new Graph(Rig.ankle(), 0.92f);
        free.ground.height = 0f;
        free.footPlacement(options);
        free.pose();
        free.rigToWorld.translation(0.5f, 0f, 0f);
        float freeHips = free.rig.position(free.pose(), "hips").y;
        // the foot held 0.5 out: after the heel's 0.075 the target is 0.275 from the rebalanced hip, and a 0.92
        // reach meets the hip's vertical only 0.878 up — the hips come down by 0.042
        assertEquals(0.9575f, freeHips, 5e-3f, "with the default 0.1 the hips follow the foot down: " + freeHips);

        Graph limited = new Graph(Rig.ankle(), 0.92f);
        limited.ground.height = 0f;
        limited.footPlacement(with(options, "pelvisSettings/maxOffsetHorizontal", 0f));
        limited.pose();
        limited.rigToWorld.translation(0.5f, 0f, 0f);
        float limitedHips = limited.rig.position(limited.pose(), "hips").y;
        assertTrue(limitedHips > freeHips + 0.02f,
                "with no horizontal allowance the target is pulled under the hip and the hips stay up: " + limitedHips);
    }

    @Test
    void smoothRootBoneCarriesTheRootWithThePelvis() {
        Graph g = new Graph(Rig.rooted(), 0.8f);
        g.ground.height = -0.5f;
        g.footPlacement(Map.of("pelvisSettings/enableInterpolation", false, "interpolationSettings/smoothRootBone", true));
        ModelPose pose = g.pose();
        assertVector(0f, 0.5f, 0f, g.rig.position(pose, "hips"));
        assertVector(0f, -0.5f, 0f, g.rig.position(pose, "root"), "the root went down with the hips");

        Graph still = new Graph(Rig.rooted(), 0.8f);
        still.ground.height = -0.5f;
        still.footPlacement(Map.of("pelvisSettings/enableInterpolation", false));
        pose = still.pose();
        assertVector(0f, 0.5f, 0f, still.rig.position(pose, "hips"));
        assertVector(0f, 0f, 0f, still.rig.position(pose, "root"), "off: the root stays");
    }

    /**
     * ⭐ This project's rule, not Unreal's (doc 36 §4): an in-place walk under a body the mover
     * carries. The animation slides the foot back under the body at the body's own speed, so the
     * foot is still in the world — and Graph mode reads the body's speed off the mover. Unreal adds
     * the graph's root motion instead, which such a clip has none of, and would count the foot as
     * moving at the stride's speed: never planted, never aligned.
     */
    @Test
    void aFootTheAnimationSlidesBackUnderABodyTheMoverCarriesIsStillAndPlants() {
        Rig rig = Rig.ankle();
        float angle = (float) Math.acos(0.92f);
        Track[] sliding = {
                new Track("hips", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[]{0f, 1f},
                        new float[]{0f, 1f, 0f, -1f, 1f, 0f}),   // the whole rig slides back at 1 block/s
                track("thigh", TrackPath.ROTATION, (float) Math.sin(angle / 2), 0f, 0f, (float) Math.cos(angle / 2)),
                track("shin", TrackPath.ROTATION, (float) Math.sin(-angle), 0f, 0f, (float) Math.cos(-angle)),
                track("ik_foot", TrackPath.TRANSLATION, 0f, -0.92f, 0f)};
        Clip clip = new Clip("a", 1f, true, sliding, Clip.NO_NOTIFIES, null);

        Graph carried = new Graph(rig, clip);
        carried.ground.height = 0f;
        carried.ground.hasBody = true;
        carried.ground.velocity.set(1f, 0f, 0f);   // and the mover carries the body forward at 1 block/s
        carried.footPlacement(with(NO_PELVIS, "plantSpeedMode", "Graph"));
        for (int i = 0; i < 12; i++) {
            carried.frame();
        }
        carried.pose();
        FootPlacementNode.Leg foot = carried.node().bound(carried.instance).leg(0);
        assertTrue(foot.speed() < 0.05f, "the slide and the body's motion cancel: " + foot.speed());
        assertEquals(FootPlacementNode.PlantType.Planted, foot.plantType(), "a still foot plants");

        Graph standing = new Graph(rig, clip);
        standing.ground.height = 0f;
        standing.ground.hasBody = true;   // a body that goes nowhere: the same slide is a moving foot
        standing.footPlacement(with(NO_PELVIS, "plantSpeedMode", "Graph"));
        for (int i = 0; i < 12; i++) {
            standing.frame();
        }
        standing.pose();
        FootPlacementNode.Leg moving = standing.node().bound(standing.instance).leg(0);
        assertEquals(1f, moving.speed(), 0.05f, "the foot moves at the slide's speed: " + moving.speed());
        assertEquals(FootPlacementNode.PlantType.Unplanted, moving.plantType(), "and does not plant");
    }

    /**
     * Unreal's {@code SuddenMotionOnly}: the body steps up a block and the pelvis is held in the
     * world for the spring to catch up. ⚠️ Unreal's default, not ours: a Minecraft step is a whole
     * block, and a pelvis held a block under the body folds the legs into it (doc 36 §4), so the
     * default follows the body and this mode has to be asked for.
     */
    @Test
    void aStepUpOfTheBodyIsHeldInTheWorldAndSprungBack() {
        assertEquals(com.lowdragmc.entitystudio.core.animgraph.control.ActorMovementCompensationMode.ComponentSpace,
                new com.lowdragmc.entitystudio.core.animgraph.control.FootPlacementPelvisSettings().actorMovementCompensationMode,
                "the default follows the body");
        Graph g = new Graph(Rig.ankle(), 0.8f);
        g.ground.height = 0f;
        g.footPlacement(Map.of("pelvisSettings/actorMovementCompensationMode", "SuddenMotionOnly"));
        g.pose();
        g.pose();
        // the body and the ground under it rise 0.3 together — a step onto a block
        g.rigToWorld.translation(0f, 0.3f, 0f);
        g.ground.height = 0.3f;
        float held = g.rig.position(g.pose(), "hips").y;
        assertTrue(held < 0.95f && held > 0.6f, "the pelvis lagged behind the body, in the rig's frame: " + held);
        for (int i = 0; i < 120; i++) {
            g.frame();
        }
        assertEquals(1f, g.rig.position(g.pose(), "hips").y, EPS, "and the spring brought it back up");

        Graph follows = new Graph(Rig.ankle(), 0.8f);
        follows.ground.height = 0f;
        follows.footPlacement(Map.of("pelvisSettings/actorMovementCompensationMode", "ComponentSpace"));
        follows.pose();
        follows.pose();
        follows.rigToWorld.translation(0f, 0.3f, 0f);
        follows.ground.height = 0.3f;
        assertEquals(1f, follows.rig.position(follows.pose(), "hips").y, EPS, "ComponentSpace: the pelvis goes with the body");
    }

    // ------------------------------------------------------------------ the rigs and the pipeline

    @Test
    void aLegWhoseFootIsTheShinsTailIsPlacedTheSameWay() {
        Graph g = new Graph(Rig.marker(), 0.8f);
        g.ground.height = -0.05f;
        FootPlacementLegDefinition leg = new FootPlacementLegDefinition();
        leg.fkFootBone = BoneName.of("ik");
        leg.lowerBone = BoneName.of("shin");
        leg.ikFootBone = BoneName.of("ik");
        g.footPlacement(with(NO_PELVIS, "pelvisBone", "root"), leg);
        assertVector(0f, 0.15f, 0f, g.rig.position(g.pose(), "ik"), "the marker put 0.2 above the ground");
        FootPlacementNode.Leg bound = g.node().bound(g.instance).leg(0);
        assertEquals(1f, bound.limbLength(), EPS, "the tail counts as a link");
        assertVector(0f, 0.2f, 0f, bound.fkFoot(new Vector3f()), "the FK foot is the shin's tail");
    }

    @Test
    void aLegIKAfterItBendsTheLegOntoThePlacedFoot() {
        Graph g = new Graph(Rig.ankle(), 0.8f);
        g.ground.height = -0.5f;
        g.footPlacement(Map.of("pelvisSettings/enableInterpolation", false));
        LegIKDefinition leg = new LegIKDefinition();
        leg.ikFootBone = BoneName.of("ik_foot");
        leg.fkFootBone = BoneName.of("foot");
        g.legIK(leg);
        ModelPose pose = g.pose();
        assertVector(0f, -0.3f, 0f, g.rig.position(pose, "ik_foot"), "the goal, on the ground");
        assertVector(0f, -0.3f, 0f, g.rig.position(pose, "foot"), "and the foot, bent onto it from the lowered hips");
        assertVector(0f, 0.5f, 0f, g.rig.position(pose, "hips"));
    }

    @Test
    void aLegNamingABoneTheRigLacksIsAPassThrough() {
        Graph g = new Graph(Rig.ankle(), 0.8f);
        g.ground.height = -0.05f;
        FootPlacementLegDefinition leg = Graph.ankleLeg();
        leg.ikFootBone = BoneName.of("nothing");
        g.footPlacement(Map.of(), leg);
        assertVector(0f, 0.2f, 0f, g.rig.position(g.pose(), "ik_foot"), "untouched");

        Graph noPelvis = new Graph(Rig.ankle(), 0.8f);
        noPelvis.ground.height = -0.05f;
        noPelvis.footPlacement(Map.of("pelvisBone", ""), Graph.ankleLeg());
        assertVector(0f, 0.2f, 0f, noPelvis.rig.position(noPelvis.pose(), "ik_foot"), "no pelvis, no placement");
    }

    @Test
    void aFrameOfFootPlacementAllocatesNothing() {
        com.sun.management.ThreadMXBean threads = threadBean();
        Assumptions.assumeTrue(threads != null && threads.isThreadAllocatedMemoryEnabled(),
                "this JVM cannot measure per-thread allocation");
        Graph with = new Graph(Rig.twoLegs(), 0.92f);
        with.ground.heightAt = x -> x < 0 ? -0.05 : -0.2;
        with.footPlacement(Map.of("plantSpeedMode", "Graph", "plantSettings/separatingDistance", 0.05f,
                "interpolationSettings/smoothRootBone", true), Graph.leg("l"), Graph.leg("r"));
        Graph without = new Graph(Rig.twoLegs(), 0.92f);
        with.pose();
        without.pose();
        long id = Thread.currentThread().threadId();
        long baseline = measure(threads, id, without);
        long controls = measure(threads, id, with);
        long extra = controls - baseline;
        System.out.printf("[foot placement] %d bytes/1000 frames over a baseline of %d%n", extra, baseline);
        assertTrue(extra < 8_000, "a thousand frames allocated " + extra + " bytes over the baseline");
    }

    private static long measure(com.sun.management.ThreadMXBean threads, long thread, Graph g) {
        for (int i = 0; i < 500; i++) {
            g.frame();
        }
        long before = threads.getThreadAllocatedBytes(thread);
        for (int i = 0; i < 1000; i++) {
            g.frame();
        }
        return threads.getThreadAllocatedBytes(thread) - before;
    }

    private static com.sun.management.ThreadMXBean threadBean() {
        java.lang.management.ThreadMXBean bean = ManagementFactory.getThreadMXBean();
        return bean instanceof com.sun.management.ThreadMXBean sun ? sun : null;
    }

    // ------------------------------------------------------------------ fixtures

    /** A ground whose height the test moves — flat, or a function of x — standing in for the level. */
    static final class TestGround implements GroundProbe {
        float height;
        DoubleUnaryOperator heightAt;
        /** A body under the rig, and how fast it goes — none unless a test says so. */
        boolean hasBody;
        final Vector3f velocity = new Vector3f();

        private float heightAt(float x) {
            return heightAt == null ? height : (float) heightAt.applyAsDouble(x);
        }

        @Override
        public boolean sweep(Vector3fc start, Vector3fc direction, float length, float radius, Vector3f hitOut, Vector3f normalOut) {
            float endY = start.y() + direction.y() * length;
            float h = heightAt(start.x());
            if (h > Math.max(start.y(), endY) || h < Math.min(start.y(), endY)) {
                return false;
            }
            hitOut.set(start.x(), h, start.z());
            normalOut.set(0f, 1f, 0f);
            return true;
        }

        @Override
        public boolean isOnGround() {
            return true;
        }

        @Override
        public boolean floorLocation(Vector3f dest) {
            return false;
        }

        @Override
        public Vector3f floorNormal(Vector3f dest) {
            return dest.set(0f, 1f, 0f);
        }

        @Override
        public Vector3f velocity(Vector3f dest) {
            return dest.set(velocity);
        }

        @Override
        public boolean hasBody() {
            return hasBody;
        }
    }

    /** One leg of a rig: its thigh, shin and IK bone names, and where the IK bone sits under the hips. */
    private record LegNames(String thigh, String shin, String ik, float x) {
    }

    /** A rig and the clip that bends its leg(s). */
    private static final class Rig {
        final Skeleton skeleton;
        final List<LegNames> legs;

        private Rig(Skeleton skeleton, List<LegNames> legs) {
            this.skeleton = skeleton;
            this.legs = legs;
        }

        /** Unreal's shape: hips (0,1,0) → thigh → shin → foot → ball, plus an IK foot bone under the hips. */
        static Rig ankle() {
            Joint[] joints = {new Joint("hips", -1), new Joint("thigh", 0), new Joint("shin", 1),
                    new Joint("foot", 2), new Joint("ball", 3), new Joint("ik_foot", 0)};
            LocalPose bind = new LocalPose(joints.length);
            bind.setTranslation(0, 0f, 1f, 0f);
            bind.setTranslation(2, 0f, -0.5f, 0f);
            bind.setTranslation(3, 0f, -0.5f, 0f);
            bind.setTranslation(4, 0f, 0f, 0.15f);
            bind.setTranslation(5, 0f, -1f, 0f);
            return new Rig(new Skeleton(joints, bind), List.of(new LegNames("thigh", "shin", "ik_foot", 0f)));
        }

        /** The same under a root at the origin: root → hips → …, the IK foot under the hips. */
        static Rig rooted() {
            Joint[] joints = {new Joint("root", -1), new Joint("hips", 0), new Joint("thigh", 1), new Joint("shin", 2),
                    new Joint("foot", 3), new Joint("ball", 4), new Joint("ik_foot", 1)};
            LocalPose bind = new LocalPose(joints.length);
            bind.setTranslation(1, 0f, 1f, 0f);
            bind.setTranslation(3, 0f, -0.5f, 0f);
            bind.setTranslation(4, 0f, -0.5f, 0f);
            bind.setTranslation(5, 0f, 0f, 0.15f);
            bind.setTranslation(6, 0f, -1f, 0f);
            return new Rig(new Skeleton(joints, bind), List.of(new LegNames("thigh", "shin", "ik_foot", 0f)));
        }

        /** Two legs, 0.2 to each side of the hips: thigh_l/shin_l/foot_l/ball_l + ik_l, and the same on the right. */
        static Rig twoLegs() {
            Joint[] joints = {new Joint("hips", -1),
                    new Joint("thigh_l", 0), new Joint("shin_l", 1), new Joint("foot_l", 2), new Joint("ball_l", 3),
                    new Joint("thigh_r", 0), new Joint("shin_r", 5), new Joint("foot_r", 6), new Joint("ball_r", 7),
                    new Joint("ik_l", 0), new Joint("ik_r", 0)};
            LocalPose bind = new LocalPose(joints.length);
            bind.setTranslation(0, 0f, 1f, 0f);
            bind.setTranslation(1, -0.2f, 0f, 0f);
            bind.setTranslation(2, 0f, -0.5f, 0f);
            bind.setTranslation(3, 0f, -0.5f, 0f);
            bind.setTranslation(4, 0f, 0f, 0.15f);
            bind.setTranslation(5, 0.2f, 0f, 0f);
            bind.setTranslation(6, 0f, -0.5f, 0f);
            bind.setTranslation(7, 0f, -0.5f, 0f);
            bind.setTranslation(8, 0f, 0f, 0.15f);
            bind.setTranslation(9, -0.2f, -1f, 0f);
            bind.setTranslation(10, 0.2f, -1f, 0f);
            return new Rig(new Skeleton(joints, bind),
                    List.of(new LegNames("thigh_l", "shin_l", "ik_l", -0.2f), new LegNames("thigh_r", "shin_r", "ik_r", 0.2f)));
        }

        /** hf_man's shape: root (0,1,0) → thigh → shin (a leaf), and a marker under the root at the shin's tail. */
        static Rig marker() {
            Joint[] joints = {new Joint("root", -1), new Joint("thigh", 0), new Joint("shin", 1), new Joint("ik", 0)};
            LocalPose bind = new LocalPose(joints.length);
            bind.setTranslation(0, 0f, 1f, 0f);
            bind.setTranslation(2, 0f, -0.5f, 0f);
            bind.setTranslation(3, 0f, -1f, 0f);
            return new Rig(new Skeleton(joints, bind), List.of(new LegNames("thigh", "shin", "ik", 0f)));
        }

        /**
         * Every leg bent about X so its foot hangs straight under its hip at {@code 1 − cos}: the thigh
         * turned by the angle, the shin back by twice it; the IK bone put at the same spot.
         */
        Clip bent(float cos, ClipCurve... curves) {
            float angle = (float) Math.acos(cos);
            float half = angle / 2f;
            float sh = (float) Math.sin(half);
            float ch = (float) Math.cos(half);
            float sh2 = (float) Math.sin(-angle);
            float ch2 = (float) Math.cos(-angle);
            List<Track> tracks = new ArrayList<>();
            String root = skeleton.joint(0).name();
            String hips = skeleton.indexOf("hips") >= 0 ? "hips" : root;
            if (!hips.equals(root)) {
                tracks.add(track(root, TrackPath.TRANSLATION, 0f, 0f, 0f));
            }
            tracks.add(track(hips, TrackPath.TRANSLATION, 0f, 1f, 0f));
            for (LegNames leg : legs) {
                tracks.add(track(leg.thigh(), TrackPath.ROTATION, sh, 0f, 0f, ch));
                tracks.add(track(leg.shin(), TrackPath.ROTATION, sh2, 0f, 0f, ch2));
                tracks.add(track(leg.ik(), TrackPath.TRANSLATION, leg.x(), -cos, 0f));
            }
            return new Clip("a", 1f, true, tracks.toArray(new Track[0]), Clip.NO_NOTIFIES, curves, null);
        }

        Vector3f position(ModelPose pose, String bone) {
            return pose.matrix(skeleton.indexOf(bone)).getTranslation(new Vector3f());
        }
    }

    /** {@code Sequence Player(a) → Foot Placement [→ Leg IK] → Output}. */
    private static final class Graph {
        final GB g = new GB(IRGraph.ANIMGRAPH);
        final Rig rig;
        final Clip clip;
        final IRNode out;
        final TestGround ground = new TestGround();
        final Matrix4f rigToWorld = new Matrix4f();
        IRNode last;
        AnimGraphInstance instance;
        private final LocalPose local;
        private final ModelPose model;

        Graph(Rig rig, float cos) {
            this(rig, rig.bent(cos));
        }

        Graph(Rig rig, Clip clip) {
            this.rig = rig;
            this.clip = clip;
            out = g.add(NodeTypeIds.OUTPUT_POSE);
            last = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a"));
            local = new LocalPose(rig.skeleton.jointCount());
            model = new ModelPose(rig.skeleton.jointCount());
        }

        static FootPlacementLegDefinition ankleLeg() {
            FootPlacementLegDefinition leg = new FootPlacementLegDefinition();
            leg.fkFootBone = BoneName.of("foot");
            leg.ikFootBone = BoneName.of("ik_foot");
            leg.ballBone = BoneName.of("ball");
            return leg;
        }

        /** A leg of the two-legged rig by its side, {@code l} or {@code r}. */
        static FootPlacementLegDefinition leg(String side) {
            FootPlacementLegDefinition leg = new FootPlacementLegDefinition();
            leg.fkFootBone = BoneName.of("foot_" + side);
            leg.ikFootBone = BoneName.of("ik_" + side);
            leg.ballBone = BoneName.of("ball_" + side);
            return leg;
        }

        IRNode footPlacement(Map<String, Object> options) {
            return footPlacement(options, ankleLeg());
        }

        IRNode footPlacement(Map<String, Object> options, FootPlacementLegDefinition... legs) {
            StringBuilder rows = new StringBuilder();
            for (FootPlacementLegDefinition leg : legs) {
                if (!rows.isEmpty()) {
                    rows.append(';');
                }
                rows.append(FootPlacementLegDefinition.write(leg));
            }
            Map<String, Object> all = new java.util.LinkedHashMap<>();
            all.put("pelvisBone", "hips");
            all.putAll(options);
            all.put("legs", rows.toString());
            return control(NodeTypeIds.FOOT_PLACEMENT, all);
        }

        IRNode legIK(LegIKDefinition... legs) {
            StringBuilder rows = new StringBuilder();
            for (LegIKDefinition leg : legs) {
                if (!rows.isEmpty()) {
                    rows.append(';');
                }
                rows.append(LegIKDefinition.write(leg));
            }
            return control(NodeTypeIds.LEG_IK, Map.of("legs", rows.toString()));
        }

        private IRNode control(String type, Map<String, Object> options) {
            IRNode node = g.add(type, options);
            g.wire(last, "pose", node, "source");
            last = node;
            return node;
        }

        FootPlacementNode node() {
            return instance.nodesOf(FootPlacementNode.class).getFirst();
        }

        /** Runs one frame and hands back the model pose. */
        ModelPose pose() {
            frame();
            return model;
        }

        void frame() {
            if (instance == null) {
                g.wire(last, "pose", out, "result");
                CompileResult result = AnimGraphCompiler.compile(g.build());
                assertTrue(result.success(), () -> "compile failed: " + result.report().messages());
                instance = AnimGraphBinding.bind(result.graph(), rig.skeleton, resolver(clip)).newInstance();
                instance.setGroundProbe(ground);
            }
            instance.setRigToWorld(rigToWorld);
            instance.update(DT);
            instance.evaluate(local);
            model.computeFrom(rig.skeleton, local);
        }
    }

    private static Map<String, Object> with(Map<String, Object> base, Object... kv) {
        Map<String, Object> all = new java.util.LinkedHashMap<>(base);
        for (int i = 0; i < kv.length; i += 2) {
            all.put((String) kv[i], kv[i + 1]);
        }
        return all;
    }

    /** A constant track: the same value at 0 and at 1 s. */
    private static Track track(String joint, TrackPath path, float... value) {
        float[] values = new float[value.length * 2];
        System.arraycopy(value, 0, values, 0, value.length);
        System.arraycopy(value, 0, values, value.length, value.length);
        return new Track(joint, path, Interpolation.LINEAR, new float[]{0f, 1f}, values);
    }

    private static void assertVector(float x, float y, float z, Vector3f actual) {
        assertVector(x, y, z, actual, "");
    }

    private static void assertVector(float x, float y, float z, Vector3f actual, String what) {
        assertEquals(x, actual.x, EPS, what + ": x of " + actual);
        assertEquals(y, actual.y, EPS, what + ": y of " + actual);
        assertEquals(z, actual.z, EPS, what + ": z of " + actual);
    }
}
