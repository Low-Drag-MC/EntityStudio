package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.clip.AdditiveSettings;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Interpolation;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.clip.TrackPath;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import org.joml.Quaternionf;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Aim Offset and Make Dynamic Additive — design doc 30 §3.3, Unreal's
 * {@code FAnimNode_RotationOffsetBlendSpace} and {@code FAnimNode_MakeDynamicAdditive}.
 *
 * <p>The aim offset is asserted by <b>where the arm ends up</b> at two different aim values, which
 * is the only thing an author cares about and the only thing that fails when the blend space is
 * evaluated but never accumulated.
 */
class AimOffsetGraphTest {

    private static final int SPINE = 1;
    private static final int ARM = 2;

    private static Track turn(String joint, float degrees, float ax, float ay, float az) {
        Quaternionf q = new Quaternionf().fromAxisAngleDeg(ax, ay, az, degrees);
        return new Track(joint, TrackPath.ROTATION, Interpolation.LINEAR, new float[]{0f, 1f},
                new float[]{q.x, q.y, q.z, q.w, q.x, q.y, q.z, q.w});
    }

    private static float degrees(Quaternionf q) {
        return (float) Math.toDegrees(2 * Math.acos(Math.min(1f, Math.abs(q.w))));
    }

    /** Two samples: aim at -1 turns the arm 40° one way, at +1 the other way. */
    private static BlendSpace aimSpace() {
        return new BlendSpace("aim", new BlendSpace.Axis("Aim", -1f, 1f, 0f), null,
                List.of(new BlendSpace.Sample("aim_left", -1f, 0f),
                        new BlendSpace.Sample("aim_right", 1f, 0f)));
    }

    private static Clip aimSample(String name, float degrees) {
        return new Clip(name, 1f, true, new Track[]{turn("arm", degrees, 0, 1, 0)}, Clip.NO_NOTIFIES, null)
                .withAdditive(AdditiveSettings.rotationOffsetAgainstRefPose());
    }

    private static IRGraph aimGraph(String blendSpace) {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.var("Aim", VarType.FLOAT, 0f);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode aim = g.add(NodeTypeIds.AIM_OFFSET, opts("blendSpace", blendSpace));
        IRNode stand = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "stand"));
        IRNode value = g.add(NodeTypeIds.VAR_GET, opts("var", "Aim"));
        g.wire(stand, "pose", aim, "base");
        g.wire(value, "out", aim, "x");
        g.wire(aim, "pose", out, "result");
        return g.build();
    }

    private static AnimGraphBinding bind(IRGraph ir, BlendSpace space, Clip... clips) {
        Map<String, Clip> byName = new java.util.HashMap<>();
        for (Clip clip : clips) {
            byName.put(clip.name(), clip);
        }
        return AnimGraphBinding.bind(compileOk(ir), skeleton3(), byName::get,
                name -> space != null && name.equals(space.name()) ? space : null);
    }

    private static Quaternionf armAt(AnimGraphBinding binding, float aim) {
        AnimGraphInstance instance = binding.newInstance();
        instance.setFloat(instance.paramIndex("Aim"), aim);
        instance.update(0.1f);
        LocalPose pose = new LocalPose(3);
        instance.evaluate(pose);
        return pose.getRotation(ARM, new Quaternionf());
    }

    // ============================================================ aim offset

    @Test
    void anAimOffsetTurnsTheJointByWhicheverSampleTheAimAsksFor() {
        Clip stand = constX("stand", "spine", 0f, 1f, true);
        AnimGraphBinding binding = bind(aimGraph("aim"), aimSpace(), stand,
                aimSample("aim_left", -40f), aimSample("aim_right", 40f));
        assertTrue(binding.diagnostics().isEmpty(), () -> "binding: " + binding.diagnostics());

        Quaternionf left = armAt(binding, -1f);
        Quaternionf right = armAt(binding, 1f);
        Quaternionf middle = armAt(binding, 0f);

        assertEquals(40f, degrees(left), 0.1f);
        assertEquals(40f, degrees(right), 0.1f);
        assertTrue(left.y * right.y < 0f, "the two extremes turn opposite ways: " + left + " / " + right);
        assertEquals(0f, degrees(middle), 0.5f, "halfway between two opposite offsets is no offset");
    }

    /** ⚠️ The base pose has to survive: an aim offset adds to the animation, it does not replace it. */
    @Test
    void theBasePoseIsStillThereUnderTheOffset() {
        Clip stand = new Clip("stand", 1f, true,
                new Track[]{turn("spine", 25f, 1, 0, 0), linearXTrack("spine", 3f, 3f, 1f)},
                Clip.NO_NOTIFIES, null);
        AnimGraphBinding binding = bind(aimGraph("aim"), aimSpace(), stand,
                aimSample("aim_left", -40f), aimSample("aim_right", 40f));

        AnimGraphInstance instance = binding.newInstance();
        instance.setFloat(instance.paramIndex("Aim"), 1f);
        instance.update(0.1f);
        LocalPose pose = new LocalPose(3);
        instance.evaluate(pose);

        assertEquals(3f, pose.tx(SPINE), 1e-4f, "the base pose's own translation is untouched");
        assertEquals(25f, degrees(pose.getRotation(SPINE, new Quaternionf())), 0.1f,
                "and so is its rotation — the offset was asked for on the arm");
    }

    // ============================================================ diagnostics

    /**
     * ⚠️⚠️ The check that makes the node worth having over hand-wiring: a blend space of ordinary
     * clips plugged into an aim offset is <b>reported</b>, not silently added to the character.
     */
    @Test
    void aBlendSpaceOfOrdinaryClipsUnderAnAimOffsetIsReported() {
        Clip stand = constX("stand", "spine", 0f, 1f, true);
        Clip plainLeft = new Clip("aim_left", 1f, true, new Track[]{turn("arm", -40f, 0, 1, 0)},
                Clip.NO_NOTIFIES, null);
        AnimGraphBinding binding = bind(aimGraph("aim"), aimSpace(), stand, plainLeft,
                aimSample("aim_right", 40f));

        assertTrue(binding.diagnostics().stream()
                        .anyMatch(d -> d.contains("aim_left") && d.contains("not marked additive")),
                "diagnostics were " + binding.diagnostics());
    }

    @Test
    void aLocalSpaceAdditiveUnderAMeshSpaceNodeIsReported() {
        Clip stand = constX("stand", "spine", 0f, 1f, true);
        Clip wrongKind = new Clip("aim_left", 1f, true, new Track[]{turn("arm", -40f, 0, 1, 0)},
                Clip.NO_NOTIFIES, null).withAdditive(AdditiveSettings.againstRefPose());
        AnimGraphBinding binding = bind(aimGraph("aim"), aimSpace(), stand, wrongKind,
                aimSample("aim_right", 40f));

        assertTrue(binding.diagnostics().stream()
                        .anyMatch(d -> d.contains("aim_left") && d.contains("local-space")),
                "diagnostics were " + binding.diagnostics());
    }

    @Test
    void anAimOffsetWithNoBlendSpaceFailsToCompileRatherThanPlayingNothing() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode aim = g.add(NodeTypeIds.AIM_OFFSET);
        IRNode stand = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "stand"));
        g.wire(stand, "pose", aim, "base");
        g.wire(aim, "pose", out, "result");

        var result = com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler.compile(g.build());
        assertFalse(result.success());
        assertTrue(result.report().messages().stream().anyMatch(m -> m.text().contains("Aim Offset")),
                "report was " + result.report().messages());
    }

    // ============================================================ make dynamic additive

    /**
     * {@code source - base} at runtime: the reaction was authored against the idle, so subtracting
     * the idle and adding the result back onto the idle has to give the reaction exactly.
     */
    @Test
    void makeDynamicAdditiveSubtractsOnePoseFromAnotherAndTheDeltaAddsBackToIt() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode apply = g.add(NodeTypeIds.APPLY_ADDITIVE, opts("pin.alpha", 1f));
        IRNode make = g.add(NodeTypeIds.MAKE_DYNAMIC_ADDITIVE);
        IRNode idleForApply = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "idle"));
        IRNode idleForMake = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "idle"));
        IRNode react = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "react"));
        g.wire(idleForMake, "pose", make, "base");
        g.wire(react, "pose", make, "source");
        g.wire(idleForApply, "pose", apply, "base");
        g.wire(make, "pose", apply, "additive");
        g.wire(apply, "pose", out, "result");

        AnimGraphBinding binding = bind(g.build(), null,
                constX("idle", "spine", 2f, 1f, true), constX("react", "spine", 5f, 1f, true));
        assertTrue(binding.diagnostics().isEmpty(), () -> "binding: " + binding.diagnostics());

        AnimGraphInstance instance = binding.newInstance();
        instance.update(0.1f);
        LocalPose pose = new LocalPose(3);
        instance.evaluate(pose);

        assertEquals(5f, pose.tx(SPINE), 1e-4f,
                "idle + (react - idle) is react — and it is 5, not 7, only if the subtraction happened");
    }

    /** A Make Dynamic Additive's own children are ordinary poses, and must not be reported as mistakes. */
    @Test
    void theOrdinaryPosesUnderAMakeDynamicAdditiveAreNotReported() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode apply = g.add(NodeTypeIds.APPLY_ADDITIVE, opts("pin.alpha", 1f));
        IRNode make = g.add(NodeTypeIds.MAKE_DYNAMIC_ADDITIVE);
        IRNode a = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "idle"));
        IRNode b = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "react"));
        IRNode base = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "idle"));
        g.wire(a, "pose", make, "base");
        g.wire(b, "pose", make, "source");
        g.wire(base, "pose", apply, "base");
        g.wire(make, "pose", apply, "additive");
        g.wire(apply, "pose", out, "result");

        AnimGraphBinding binding = bind(g.build(), null,
                constX("idle", "spine", 2f, 1f, true), constX("react", "spine", 5f, 1f, true));

        assertTrue(binding.diagnostics().isEmpty(),
                "a dynamic additive's inputs are meant to be ordinary: " + binding.diagnostics());
    }

    @Test
    void aDynamicAdditiveOfTheWrongKindForItsApplyNodeIsReported() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode apply = g.add(NodeTypeIds.APPLY_MESH_SPACE_ADDITIVE, opts("pin.alpha", 1f));
        IRNode make = g.add(NodeTypeIds.MAKE_DYNAMIC_ADDITIVE, opts("meshSpace", false));
        IRNode a = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "idle"));
        IRNode b = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "react"));
        IRNode base = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "idle"));
        g.wire(a, "pose", make, "base");
        g.wire(b, "pose", make, "source");
        g.wire(base, "pose", apply, "base");
        g.wire(make, "pose", apply, "additive");
        g.wire(apply, "pose", out, "result");

        AnimGraphBinding binding = bind(g.build(), null,
                constX("idle", "spine", 2f, 1f, true), constX("react", "spine", 5f, 1f, true));

        assertTrue(binding.diagnostics().stream().anyMatch(d -> d.contains("Make Dynamic Additive")),
                "diagnostics were " + binding.diagnostics());
    }
}
