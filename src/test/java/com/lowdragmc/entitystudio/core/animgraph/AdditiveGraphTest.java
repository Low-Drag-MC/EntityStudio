package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.clip.AdditiveBasePose;
import com.lowdragmc.entitystudio.core.clip.AdditiveSettings;
import com.lowdragmc.entitystudio.core.clip.AdditiveType;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipCurve;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.joml.Quaternionf;
import org.junit.jupiter.api.Test;

/**
 * Additive through the whole pipe: a clip marked additive, a sequence player that samples it as a
 * delta, and an Apply Additive node that puts it on a base pose — design doc 30 §3.3.
 *
 * <p>Asserted on the <b>posed skeleton</b> for the same reason the blend profile tests are: deltas
 * that are computed perfectly and then never applied look exactly like success.
 */
class AdditiveGraphTest {

    private static final int ROOT = 0;
    private static final int SPINE = 1;
    private static final int ARM = 2;
    private static final float EPS = 1e-4f;

    /** {@code base} at x=1 on the spine; {@code lean} an additive that adds another 2. */
    private static Clip additiveX(String name, String joint, float value, AdditiveSettings settings) {
        return constX(name, joint, value, 1f, true).withAdditive(settings);
    }

    /**
     * root → spine → arm with the spine <b>half a unit along x in the bind pose</b>.
     *
     * <p>⚠️ Not {@code skeleton3()}, whose bind pose is all zeroes — and a zero base pose makes an
     * additive clip's delta equal to its own absolute value, so every assertion below would pass
     * just as well against a build that never subtracted the base pose at all. The offset is the
     * fixture's whole job.
     */
    private static Skeleton rigWithBindPose() {
        LocalPose bind = new LocalPose(3);
        bind.setTranslation(SPINE, 0.5f, 0f, 0f);
        return new Skeleton(
                new com.lowdragmc.entitystudio.core.skeleton.Joint[] {
                    new com.lowdragmc.entitystudio.core.skeleton.Joint("root", -1),
                    new com.lowdragmc.entitystudio.core.skeleton.Joint("spine", 0),
                    new com.lowdragmc.entitystudio.core.skeleton.Joint("arm", 1)
                },
                bind);
    }

    private static IRGraph applyAdditive(String baseClip, String additiveClip, float alpha, boolean meshSpace) {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        // an unwired value pin reads the node's own "pin.<port>" option — the compiler's literal form
        IRNode apply = g.add(
                meshSpace ? NodeTypeIds.APPLY_MESH_SPACE_ADDITIVE : NodeTypeIds.APPLY_ADDITIVE,
                opts("pin.alpha", alpha));
        IRNode base = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", baseClip));
        IRNode additive = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", additiveClip));
        g.wire(base, "pose", apply, "base");
        g.wire(additive, "pose", apply, "additive");
        g.wire(apply, "pose", out, "result");
        return g.build();
    }

    private static LocalPose evaluate(AnimGraphBinding binding) {
        AnimGraphInstance instance = new AnimGraphInstance(binding);
        instance.update(0.1f);
        LocalPose pose = new LocalPose(binding.skeleton().jointCount());
        instance.evaluate(pose);
        return pose;
    }

    // ============================================================ the delta lands on the base

    @Test
    void anAdditiveClipIsAddedOnTopOfTheBasePose() {
        Skeleton rig = rigWithBindPose();
        Clip base = constX("stand", "spine", 1f, 1f, true);
        Clip lean = additiveX("lean", "spine", 2f, AdditiveSettings.againstRefPose());

        LocalPose pose = evaluate(
                AnimGraphBinding.bind(compileOk(applyAdditive("stand", "lean", 1f, false)), rig, resolver(base, lean)));

        assertEquals(
                2.5f,
                pose.tx(SPINE),
                EPS,
                "the base's 1 plus a delta of 2 - 0.5: the clip says 2, the bind pose it is measured from says 0.5");
        assertEquals(0f, pose.tx(ROOT), EPS, "a joint neither clip touches stays put");
    }

    @Test
    void halfAnAlphaIsHalfTheDelta() {
        Skeleton rig = rigWithBindPose();
        Clip base = constX("stand", "spine", 1f, 1f, true);
        Clip lean = additiveX("lean", "spine", 3.5f, AdditiveSettings.againstRefPose());

        LocalPose pose = evaluate(AnimGraphBinding.bind(
                compileOk(applyAdditive("stand", "lean", 0.5f, false)), rig, resolver(base, lean)));

        assertEquals(2.5f, pose.tx(SPINE), EPS, "1 + (3.5 - 0.5) * 0.5");
    }

    @Test
    void anAlphaOfZeroLeavesTheBasePoseExactlyAsItWas() {
        Skeleton rig = rigWithBindPose();
        Clip base = constX("stand", "spine", 1f, 1f, true);
        Clip lean = additiveX("lean", "spine", 3f, AdditiveSettings.againstRefPose());

        LocalPose pose = evaluate(
                AnimGraphBinding.bind(compileOk(applyAdditive("stand", "lean", 0f, false)), rig, resolver(base, lean)));

        assertEquals(1f, pose.tx(SPINE), EPS);
    }

    /**
     * ⚠️ The <b>same clip</b> is a delta when marked additive and an absolute pose when not, and the
     * node accumulates whatever it is handed either way — Unreal has no way to refuse the wrong kind
     * either (its {@code bExpectsAdditivePose} is a debug check, doc 30 §4). So the difference shows
     * up as a different number, which is what pins the subtraction: {@code 2 - 0.5} against {@code 2}.
     */
    @Test
    void thatSameClipUnmarkedContributesItsAbsolutePoseInstead() {
        Skeleton rig = rigWithBindPose();
        Clip base = constX("stand", "spine", 1f, 1f, true);
        Clip plain = constX("lean", "spine", 2f, 1f, true);

        LocalPose pose = evaluate(AnimGraphBinding.bind(
                compileOk(applyAdditive("stand", "lean", 1f, false)), rig, resolver(base, plain)));

        assertEquals(
                3f,
                pose.tx(SPINE),
                EPS,
                "1 + 2, with nothing subtracted — a plain clip's pose is not a delta from anything");
    }

    // ============================================================ mesh space

    private static Track turn(String joint, float degrees, float ax, float ay, float az) {
        Quaternionf q = new Quaternionf().fromAxisAngleDeg(ax, ay, az, degrees);
        return new Track(joint, TrackPath.ROTATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
            q.x, q.y, q.z, q.w, q.x, q.y, q.z, q.w
        });
    }

    private static float degrees(Quaternionf q) {
        return (float) Math.toDegrees(2 * Math.acos(Math.min(1f, Math.abs(q.w))));
    }

    /**
     * ⚠️⚠️ The distinguishing case, and the reason the two kinds are two nodes: the base pose turns
     * the <b>spine</b> 90° about Y and the offset asks for 30° about <b>X</b> on the arm. Applied in
     * mesh space that 30° is about X <i>of the rig</i>, so once it is carried back through the
     * turned spine the arm's own rotation is 30° about <b>Z</b>. Applied in local space the very same
     * delta stays 30° about X. Same magnitude, different axis — a fixture that turned everything
     * about one axis could not tell the two apart at all.
     */
    @Test
    void aMeshSpaceAdditiveAppliesItsDeltaInTheRigsFrameNotTheJointsParents() {
        Skeleton rig = skeleton3();
        Clip base = new Clip("stand", 1f, true, new Track[] {turn("spine", 90f, 0, 1, 0)}, Clip.NO_NOTIFIES, null);
        Clip offset = new Clip("aim", 1f, true, new Track[] {turn("arm", 30f, 1, 0, 0)}, Clip.NO_NOTIFIES, null)
                .withAdditive(AdditiveSettings.rotationOffsetAgainstRefPose());

        Quaternionf arm = evaluate(AnimGraphBinding.bind(
                        compileOk(applyAdditive("stand", "aim", 1f, true)), rig, resolver(base, offset)))
                .getRotation(ARM, new Quaternionf());

        assertEquals(30f, degrees(arm), 0.05f);
        assertEquals(0f, Math.abs(arm.x), 1e-3f, "not about X any more: " + arm);
        assertEquals(
                Math.sin(Math.toRadians(15)),
                Math.abs(arm.z),
                1e-3f,
                "the rig's X became the arm's Z on the way back through the turned spine: " + arm);
    }

    @Test
    void theSameOffsetInLocalSpaceStaysOnItsOwnAxis() {
        Skeleton rig = skeleton3();
        Clip base = new Clip("stand", 1f, true, new Track[] {turn("spine", 90f, 0, 1, 0)}, Clip.NO_NOTIFIES, null);
        Clip offset = new Clip("aim", 1f, true, new Track[] {turn("arm", 30f, 1, 0, 0)}, Clip.NO_NOTIFIES, null)
                .withAdditive(AdditiveSettings.againstRefPose());

        Quaternionf arm = evaluate(AnimGraphBinding.bind(
                        compileOk(applyAdditive("stand", "aim", 1f, false)), rig, resolver(base, offset)))
                .getRotation(ARM, new Quaternionf());

        assertEquals(30f, degrees(arm), 0.05f);
        assertEquals(
                Math.sin(Math.toRadians(15)),
                Math.abs(arm.x),
                1e-3f,
                "a local-space delta is about the axis it was authored on: " + arm);
    }

    // ============================================================ curves

    /** An additive clip's curves are deltas as well — doc 30 §3.2, Unreal {@code AnimSequence.cpp:1922}. */
    @Test
    void anAdditiveClipsCurveIsADeltaFromItsBasesCurve() {
        Skeleton rig = skeleton3();
        ClipCurve baseCurve =
                new ClipCurve("FootIK", Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {0.25f, 0.25f});
        Clip base = new Clip(
                "stand",
                1f,
                true,
                new Track[] {linearXTrack("spine", 0, 0, 1f)},
                Clip.NO_NOTIFIES,
                new ClipCurve[] {baseCurve},
                null);

        ClipCurve ownCurve = new ClipCurve("FootIK", Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {1f, 1f});
        Clip additive = new Clip(
                        "lean",
                        1f,
                        true,
                        new Track[] {linearXTrack("spine", 0, 0, 1f)},
                        Clip.NO_NOTIFIES,
                        new ClipCurve[] {ownCurve},
                        null)
                .withAdditive(new AdditiveSettings(AdditiveType.LOCAL_SPACE, AdditiveBasePose.ANIM_FRAME, "stand", 0));

        AnimGraphBinding binding = AnimGraphBinding.bind(
                compileOk(applyAdditive("stand", "lean", 1f, false)), rig, resolver(base, additive));
        AnimGraphInstance instance = new AnimGraphInstance(binding);
        instance.update(0.1f);

        // the base player contributes 0.25, the additive one contributes 1 - 0.25 = 0.75
        assertEquals(
                1f,
                instance.curveValue("FootIK"),
                1e-3f,
                "the additive clip's own 1.0 would double-count its base's 0.25 without the subtraction");
    }

    // ============================================================ binding diagnostics

    @Test
    void aMissingBasePoseClipIsReportedByTheBindingRatherThanSwallowed() {
        Skeleton rig = skeleton3();
        Clip base = constX("stand", "spine", 1f, 1f, true);
        Clip lean = additiveX(
                "lean",
                "spine",
                2f,
                new AdditiveSettings(AdditiveType.LOCAL_SPACE, AdditiveBasePose.ANIM_FRAME, "not_here", 0));

        AnimGraphBinding binding =
                AnimGraphBinding.bind(compileOk(applyAdditive("stand", "lean", 1f, false)), rig, resolver(base, lean));

        assertTrue(
                binding.diagnostics().stream().anyMatch(d -> d.contains("not_here")),
                "diagnostics were " + binding.diagnostics());
        assertEquals(3f, evaluate(binding).tx(SPINE), EPS, "and it still plays, measured from the bind pose");
    }

    @Test
    void anOrdinaryGraphHasNoAdditiveSamplersAtAll() {
        Skeleton rig = skeleton3();
        Clip base = constX("stand", "spine", 1f, 1f, true);
        AnimGraphBinding binding = AnimGraphBinding.bind(compileOk(clipBody("stand")), rig, resolver(base));
        for (int i = 0; i < 1; i++) {
            assertNull(binding.additiveSampler(i), "a plain graph must not allocate an additive path");
        }
    }
}
