package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileResult;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Root motion through a Blend Space — the parity a locomotion blend space needs and that a
 * Sequence Player already had: a walk↔run blend must move the owner at the blended speed,
 * and must put the blended travel back into the pose when the mode keeps it there.
 *
 * <p>Without this, a graph that plays its locomotion through a blend space silently refuses to move
 * while the same clips played through a Sequence Player do.
 */
public class BlendSpaceRootMotionTest {

    private static final int ROOT = 0;
    private static final float EPS = 1e-3f;

    /**
     * A looping clip of {@code duration} whose root travels {@code distance} along +Z per cycle,
     * in the shape the importer produces: the pose track is pinned, the travel lives in the track.
     */
    private static Clip walker(String name, float distance, float duration) {
        Track inPlace =
                new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0, duration}, new float[] {
                    0, 0, 0, 0, 0, 0
                });
        Track travel =
                new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0, duration}, new float[] {
                    0, 0, 0, 0, 0, distance
                });
        return new Clip(
                name, duration, true, new Track[] {inPlace}, Clip.NO_NOTIFIES, new RootMotionTrack(travel, duration));
    }

    /** Two samples on a Speed axis: slow travels 1/cycle, fast travels 4/cycle. */
    private static BlendSpace space() {
        return new BlendSpace(
                "locomotion",
                new BlendSpace.Axis("Speed", 0f, 100f),
                null,
                List.of(new BlendSpace.Sample("slow", 0f, 0f), new BlendSpace.Sample("fast", 100f, 0f)));
    }

    private static AnimGraphInstance instance(RootMotionMode mode, Clip... clips) {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.var("Speed", VarType.FLOAT, 0f);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blendSpace = g.add(NodeTypeIds.BLEND_SPACE, opts("blendSpace", "locomotion"));
        IRNode speed = g.add(NodeTypeIds.VAR_GET, opts("var", "Speed"));
        g.wire(speed, "out", blendSpace, "x");
        g.wire(blendSpace, "pose", out, "result");

        CompileResult result = AnimGraphCompiler.compile(g.build().withRootMotionMode(mode));
        assertTrue(result.success(), () -> "compile failed: " + result.report().messages());
        Map<String, Clip> byName = new HashMap<>();
        for (Clip clip : clips) {
            byName.put(clip.name(), clip);
        }
        BlendSpace space = space();
        AnimGraphBinding binding = AnimGraphBinding.bind(
                result.graph(), skeleton3(), byName::get, name -> name.equals(space.name()) ? space : null);
        assertTrue(binding.diagnostics().isEmpty(), () -> "binding: " + binding.diagnostics());
        return binding.newInstance();
    }

    private static void setSpeed(AnimGraphInstance instance, float speed) {
        instance.setFloat(instance.paramIndex("Speed"), speed);
    }

    /** Accumulated owner travel along +Z over {@code steps} frames of {@code dt}. */
    private static float travel(AnimGraphInstance instance, float dt, int steps) {
        float[] delta = new float[4];
        float total = 0f;
        for (int i = 0; i < steps; i++) {
            instance.update(dt);
            instance.consumeRootMotion(delta);
            total += delta[2];
        }
        return total;
    }

    private static float poseRootZ(AnimGraphInstance instance) {
        LocalPose pose = new LocalPose(3);
        instance.evaluate(pose);
        return pose.tz(ROOT);
    }

    // ---- driving the owner

    @Test
    void singleSampleDrivesOwnerLikeASequencePlayer() {
        AnimGraphInstance instance = instance(
                RootMotionMode.ROOT_MOTION_FROM_EVERYTHING,
                walker("slow", 1f, 1f).withRootMotionEnabled(true),
                walker("fast", 4f, 1f).withRootMotionEnabled(true));
        setSpeed(instance, 0f);
        // exactly one cycle of the slow sample: one cycle of its travel reaches the owner
        assertEquals(1f, travel(instance, 0.1f, 10), EPS);
    }

    @Test
    void blendedSpeedIsTheWeightedSpeed() {
        AnimGraphInstance instance = instance(
                RootMotionMode.ROOT_MOTION_FROM_EVERYTHING,
                walker("slow", 1f, 1f).withRootMotionEnabled(true),
                walker("fast", 4f, 1f).withRootMotionEnabled(true));
        setSpeed(instance, 50f); // half and half
        // both cycles are 1s long, so one cycle of the blend = 0.5×1 + 0.5×4
        assertEquals(2.5f, travel(instance, 0.1f, 10), EPS);
    }

    /** Under Everything too, a sample adds its share only with its own Enable Root Motion (Unreal's per-sequence rule). */
    @Test
    void everythingTakesOnlyTheSamplesThatEnableRootMotion() {
        AnimGraphInstance instance = instance(
                RootMotionMode.ROOT_MOTION_FROM_EVERYTHING,
                walker("slow", 1f, 1f),
                walker("fast", 4f, 1f).withRootMotionEnabled(true));
        setSpeed(instance, 50f);
        assertEquals(2f, travel(instance, 0.1f, 10), EPS, "the fast half only: 0.5 × 4");
    }

    /**
     * The blended cycle is longer than the fast clip's own, so a fixed dt covers less of the fast
     * sample's travel than it would alone — the owner speed has to follow the phase, not the clip.
     */
    @Test
    void unequalDurationsMoveAtTheBlendedRateNotEitherClipsRate() {
        AnimGraphInstance instance = instance(
                RootMotionMode.ROOT_MOTION_FROM_EVERYTHING,
                walker("slow", 1f, 2f).withRootMotionEnabled(true),
                walker("fast", 4f, 1f).withRootMotionEnabled(true));
        setSpeed(instance, 50f);
        // blended duration = 1.5s; over one blended cycle each sample contributes its own full
        // cycle of travel at its own weight: 0.5×1 + 0.5×4 = 2.5
        assertEquals(2.5f, travel(instance, 0.05f, 30), EPS);
    }

    @Test
    void modesThatDoNotDriveTheOwnerContributeNothing() {
        AnimGraphInstance instance =
                instance(RootMotionMode.IGNORE_ROOT_MOTION, walker("slow", 1f, 1f), walker("fast", 4f, 1f));
        setSpeed(instance, 50f);
        assertEquals(0f, travel(instance, 0.1f, 10), EPS);
    }

    /** The default mode extracts only from montages, so an AnimGraph blend space must not move the owner. */
    @Test
    void montagesOnlyLeavesTheBlendSpaceAlone() {
        AnimGraphInstance instance =
                instance(RootMotionMode.ROOT_MOTION_FROM_MONTAGES_ONLY, walker("slow", 1f, 1f), walker("fast", 4f, 1f));
        setSpeed(instance, 50f);
        assertEquals(0f, travel(instance, 0.1f, 10), EPS);
    }

    /**
     * ...but the blend space still hands its blended travel to the graph, where a Stride Warping in Graph mode reads
     * it — Unreal's root motion attribute, sampled whatever the mode ({@code UAnimSequence::GetAnimationPose}).
     */
    @Test
    void montagesOnlyStillHandsTheBlendedTravelToTheGraph() {
        AnimGraphInstance instance = instance(
                RootMotionMode.ROOT_MOTION_FROM_MONTAGES_ONLY,
                walker("slow", 1f, 1f).withRootMotionEnabled(true),
                walker("fast", 4f, 1f).withRootMotionEnabled(true));
        setSpeed(instance, 50f);
        instance.update(0f);
        instance.update(0.1f);
        float[] seen = new float[4];
        instance.peekRootMotion(seen);
        assertEquals(0.25f, seen[2], EPS, "a tenth of the blended 2.5 a cycle");
        assertFalse(instance.consumeRootMotion(new float[4]), "none of it for the owner");

        // a sample that leaves Enable Root Motion off hands the graph nothing — Unreal's HasRootMotion
        AnimGraphInstance half = instance(
                RootMotionMode.ROOT_MOTION_FROM_MONTAGES_ONLY,
                walker("slow", 1f, 1f),
                walker("fast", 4f, 1f).withRootMotionEnabled(true));
        setSpeed(half, 50f);
        half.update(0f);
        half.update(0.1f);
        half.peekRootMotion(seen);
        assertEquals(0.2f, seen[2], EPS, "the fast half alone: 0.5 × 4 × 0.1");
    }

    // ---- keeping it in the pose

    @Test
    void montagesOnlyPutsBlendedTravelBackIntoThePose() {
        AnimGraphInstance instance =
                instance(RootMotionMode.ROOT_MOTION_FROM_MONTAGES_ONLY, walker("slow", 1f, 1f), walker("fast", 4f, 1f));
        setSpeed(instance, 50f);
        instance.update(0.5f); // half a cycle
        // halfway through, slow is at 0.5 and fast at 2.0; the blend is their weighted sum
        assertEquals(1.25f, poseRootZ(instance), EPS);
    }

    /**
     * A Force Root Lock sample's share of the blend stays at its first frame (Unreal's
     * {@code bForceRootLock}) while an unlocked sample beside it still puts its travel back: with fast
     * locked, halfway through the cycle the root is slow's half of 0.5, not 1.25.
     */
    @Test
    void aForceLockedSampleKeepsItsShareOfTheBlendOnTheSpot() {
        AnimGraphInstance instance = instance(
                RootMotionMode.ROOT_MOTION_FROM_MONTAGES_ONLY,
                walker("slow", 1f, 1f),
                walker("fast", 4f, 1f).withForceRootLock(true));
        setSpeed(instance, 50f);
        instance.update(0.5f);
        assertEquals(0.25f, poseRootZ(instance), EPS);

        AnimGraphInstance both = instance(
                RootMotionMode.ROOT_MOTION_FROM_MONTAGES_ONLY,
                walker("slow", 1f, 1f).withForceRootLock(true),
                walker("fast", 4f, 1f).withForceRootLock(true));
        setSpeed(both, 50f);
        both.update(0.5f);
        assertEquals(0f, poseRootZ(both), EPS, "every sample locked: on the spot");
    }

    /**
     * And a locked sample's climb — what a source that keeps the height in the pose still moves on the root —
     * is held as the sample is taken, before it is blended: with fast locked, half way through, the root is at slow's
     * half of its climb only.
     */
    @Test
    void aForceLockedSampleHoldsItsClimbBeforeItIsBlended() {
        AnimGraphInstance free = instance(
                RootMotionMode.ROOT_MOTION_FROM_MONTAGES_ONLY, climber("slow", 2f, 1f), climber("fast", 4f, 1f));
        setSpeed(free, 50f);
        free.update(0.5f);
        assertEquals(0.5f * 1f + 0.5f * 2f, poseRootY(free), EPS, "the control: both climbing");

        AnimGraphInstance locked = instance(
                RootMotionMode.ROOT_MOTION_FROM_MONTAGES_ONLY,
                climber("slow", 2f, 1f),
                climber("fast", 4f, 1f).withForceRootLock(true));
        setSpeed(locked, 50f);
        locked.update(0.5f);
        assertEquals(0.5f * 1f, poseRootY(locked), EPS);
    }

    /** A looping clip whose root climbs {@code rise} in its pose each cycle, travelling nowhere — a height-kept import. */
    private static Clip climber(String name, float rise, float duration) {
        Track inPose =
                new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0, duration}, new float[] {
                    0, 0, 0, 0, rise, 0
                });
        Track travel =
                new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0, duration}, new float[] {
                    0, 0, 0, 0, 0, 0
                });
        return new Clip(
                name, duration, true, new Track[] {inPose}, Clip.NO_NOTIFIES, new RootMotionTrack(travel, duration));
    }

    private static float poseRootY(AnimGraphInstance instance) {
        LocalPose pose = new LocalPose(3);
        instance.evaluate(pose);
        return pose.ty(ROOT);
    }

    @Test
    void drivingTheOwnerRemovesTravelFromThePose() {
        AnimGraphInstance instance = instance(
                RootMotionMode.ROOT_MOTION_FROM_EVERYTHING,
                walker("slow", 1f, 1f).withRootMotionEnabled(true),
                walker("fast", 4f, 1f).withRootMotionEnabled(true));
        setSpeed(instance, 50f);
        instance.update(0.5f);
        // extracted means extracted: the character stays put inside the component
        assertEquals(0f, poseRootZ(instance), EPS);
    }

    /** A blend space previewed in place keeps the whole blend on the spot, as it did when the preview forced Ignore. */
    @Test
    void anInstanceHoldingItsRootsKeepsTheBlendOnTheSpot() {
        AnimGraphInstance instance =
                instance(RootMotionMode.ROOT_MOTION_FROM_MONTAGES_ONLY, walker("slow", 1f, 1f), walker("fast", 4f, 1f));
        instance.setRootsHeldInPlace(true);
        setSpeed(instance, 50f);
        instance.update(0.5f);
        assertEquals(0f, poseRootZ(instance), EPS);
    }

    /**
     * A sample without Enable Root Motion is not extracted from, so its share of the travel stays in the pose under
     * Everything too (Unreal's root reset needs the sequence's {@code bEnableRootMotion}); the one with it is held.
     */
    @Test
    void aSampleWithoutEnableRootMotionKeepsItsTravelInThePoseUnderEverything() {
        AnimGraphInstance instance = instance(
                RootMotionMode.ROOT_MOTION_FROM_EVERYTHING,
                walker("slow", 1f, 1f).withRootMotionEnabled(true),
                walker("fast", 4f, 1f));
        setSpeed(instance, 50f);
        instance.update(0.5f);
        // halfway: the fast one's 2.0 at half the blend; the slow one is held at its first frame
        assertEquals(1f, poseRootZ(instance), EPS);
    }
}
