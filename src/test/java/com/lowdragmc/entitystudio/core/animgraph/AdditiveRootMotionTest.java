package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileResult;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.AdditiveBasePose;
import com.lowdragmc.entitystudio.core.clip.AdditiveRootMotion;
import com.lowdragmc.entitystudio.core.clip.AdditiveSettings;
import com.lowdragmc.entitystudio.core.clip.AdditiveType;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.RootMotionTrack;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageRootMotion;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import java.util.List;
import java.util.Map;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * Root motion of additive clips, as Unreal extracts an additive sequence's: only with the clip's own Enable Root
 * Motion, and the travel of its delta ({@code UAnimSequence::ExtractRootMotionFromRange} reads the additive root track).
 * The base clips that should move the owner here have the flag on too: under any mode, Everything included, a clip
 * without it moves nothing.
 */
class AdditiveRootMotionTest {

    private static final float EPS = 1e-3f;

    /** A 1 s clip whose root walks {@code distance} along +Z, travel lifted into its root motion track. */
    private static Clip walker(String name, float distance) {
        Track inPlace = new Track(
                "root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0, 1}, new float[] {0, 0, 0, 0, 0, 0
                });
        Track travel = new Track("root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0, 1}, new float[] {
            0, 0, 0, 0, 0, distance
        });
        return new Clip(name, 1f, true, new Track[] {inPlace}, Clip.NO_NOTIFIES, new RootMotionTrack(travel, 1f));
    }

    private static AdditiveSettings againstScaled(String base) {
        return new AdditiveSettings(AdditiveType.LOCAL_SPACE, AdditiveBasePose.ANIM_SCALED, base, 0);
    }

    /** Base → Apply Additive ← additive, under Root Motion from Everything. */
    private static float travelOver(float seconds, Clip base, Clip additive, Clip... more) {
        AnimGraphInstance instance = applied(RootMotionMode.ROOT_MOTION_FROM_EVERYTHING, base, additive, more);
        float travelled = 0f;
        float[] delta = new float[4];
        for (float t = 0f; t < seconds - 1e-4f; t += 0.1f) {
            instance.update(0.1f);
            instance.consumeRootMotion(delta);
            travelled += delta[2];
        }
        return travelled;
    }

    /** Base → Apply Additive (alpha 1) ← additive, under {@code mode}. */
    private static AnimGraphInstance applied(RootMotionMode mode, Clip base, Clip additive, Clip... more) {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode apply = g.add(NodeTypeIds.APPLY_ADDITIVE);
        g.wire(g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", base.name())), "pose", apply, "base");
        g.wire(g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", additive.name())), "pose", apply, "additive");
        g.wire(apply, "pose", out, "result");
        CompileResult result = AnimGraphCompiler.compile(g.build().withRootMotionMode(mode));
        assertTrue(result.success(), () -> "compile failed: " + result.report().messages());
        Clip[] clips = new Clip[2 + more.length];
        clips[0] = base;
        clips[1] = additive;
        System.arraycopy(more, 0, clips, 2, more.length);
        return AnimGraphBinding.bind(result.graph(), skeleton3(), resolver(clips))
                .newInstance();
    }

    private static float rootZAfter(float seconds, AnimGraphInstance instance) {
        instance.update(seconds);
        LocalPose pose = new LocalPose(3);
        instance.evaluate(pose);
        return pose.tz(0);
    }

    /**
     * An additive's travel stays in its delta unless it is taken out, as an ordinary clip's stays in its pose (Unreal
     * resets an additive's root only when it extracts from the sequence, {@code AnimSequence.cpp:1862}). Not taken, the
     * delta moves the base's root by the lunge; it used to be lifted out whatever the mode and the flag.
     */
    @Test
    void anAdditivesTravelStaysInItsDeltaUnlessItIsTaken() {
        Clip still = walker("still", 0f);
        Clip lunge = walker("lunge", 2f).withAdditive(AdditiveSettings.againstRefPose());

        assertEquals(
                1f,
                rootZAfter(0.5f, applied(RootMotionMode.ROOT_MOTION_FROM_MONTAGES_ONLY, still, lunge)),
                EPS,
                "under the default: half a second of the lunge, in the pose");
        assertEquals(
                1f,
                rootZAfter(0.5f, applied(RootMotionMode.ROOT_MOTION_FROM_EVERYTHING, still, lunge)),
                EPS,
                "under Everything without the flag too: nothing takes it");
        assertEquals(
                0f,
                rootZAfter(
                        0.5f,
                        applied(RootMotionMode.ROOT_MOTION_FROM_EVERYTHING, still, lunge.withRootMotionEnabled(true))),
                EPS,
                "taken: it moves the owner instead");
    }

    @Test
    void anAdditiveWithoutEnableRootMotionAddsNoTravelEvenUnderEverything() {
        Clip still = walker("still", 0f);
        Clip lunge = walker("lunge", 2f).withAdditive(AdditiveSettings.againstRefPose());

        assertEquals(0f, travelOver(0.5f, still, lunge), EPS);
    }

    @Test
    void withItOnAnAdditiveAgainstAStillPoseTravelsAsItsClipDoes() {
        Clip still = walker("still", 0f);
        Clip lunge = walker("lunge", 2f)
                .withAdditive(AdditiveSettings.againstRefPose())
                .withRootMotionEnabled(true);

        assertEquals(1f, travelOver(0.5f, still, lunge), EPS, "half a second of a 2-per-second lunge");
    }

    /**
     * "The walk, leaning", measured against the walk: its delta does not travel, so the body walks once. Before, the
     * lean added a walk of its own on top: twice as far at an alpha of 1.
     */
    @Test
    void anAdditiveAgainstTheAnimationItLeansTravelsOnlyByWhatItAddsToIt() {
        Clip walk = walker("walk", 2f).withRootMotionEnabled(true);
        Clip leaning = walker("leaning", 2f).withAdditive(againstScaled("walk")).withRootMotionEnabled(true);
        assertEquals(1f, travelOver(0.5f, walk, leaning), EPS, "the walk's own travel, once");

        Clip faster = walker("faster", 3f).withAdditive(againstScaled("walk")).withRootMotionEnabled(true);
        assertEquals(1.5f, travelOver(0.5f, walk, faster), EPS, "the walk's 1, and the 0.5 it adds to it");
    }

    /** The base is read at the same fraction of its own length (Unreal's Selected Animation Scaled). */
    @Test
    void theBaseIsReadAtTheSameFractionOfItsOwnLength() {
        Track twoSeconds = new Track(
                "root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0, 2}, new float[] {0, 0, 0, 0, 0, 4
                });
        RootMotionTrack longBase = new RootMotionTrack(twoSeconds, 2f);
        Vector3f delta = new Vector3f(0f, 0f, 3f);
        AdditiveRootMotion.subtractBase(longBase, 1f, 0f, 0.5f, false, delta, 0f);
        assertEquals(1f, delta.z, EPS, "3 less the 2 the base covers over the first half of its 2 s");
    }

    /** A montage's additive segment travels the same way, through every reader of a montage's travel. */
    @Test
    void anAdditiveMontageSegmentTravelsByItsDelta() {
        Clip walk = walker("walk", 2f);
        Clip faster = walker("faster", 3f).withAdditive(againstScaled("walk")).withRootMotionEnabled(true);
        Map<String, Clip> library = Map.of("walk", walk, "faster", faster);
        List<MontageSegment> segments = List.of(new MontageSegment("faster", 0f, 1f));
        Montage montage = new Montage(
                "faster_m",
                Montage.DEFAULT_GROUP,
                List.of(new MontageSlotTrack(MontageSlotTrack.DEFAULT_SLOT, segments)),
                Montage.defaultSections(),
                new MontageBlend(0f, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(0f, AlphaBlendOption.LINEAR, ""),
                -1f,
                false,
                "",
                0,
                Clip.NO_NOTIFIES);

        float[] out = new float[4];
        MontageRootMotion.accumulate(
                montage, MontageRootMotion.SegmentClips.of(segments, library::get), 0f, 0.5f, out, new Vector3f());
        assertEquals(0.5f, out[2], EPS, "the 1.5 it covers less the walk's 1");

        float[] noBase = new float[4];
        MontageRootMotion.accumulate(montage, i -> faster, 0f, 0.5f, noBase, new Vector3f());
        assertEquals(1.5f, noBase[2], EPS, "a reader that cannot find the base takes the clip's own travel");
    }
}
