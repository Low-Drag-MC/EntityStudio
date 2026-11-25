package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.joml.Quaternionf;
import org.junit.jupiter.api.Test;

/**
 * Aim Offset and Make Dynamic Additive — design doc 30 §3.3, Unreal's
 * {@code FAnimNode_RotationOffsetBlendSpace} and {@code FAnimNode_MakeDynamicAdditive}.
 *
 * <p>The aim offset is asserted by where the arm ends up at two different aim values, which
 * is the only thing an author cares about and the only thing that fails when the blend space is
 * evaluated but never accumulated.
 */
class AimOffsetGraphTest {

    private static final int SPINE = 1;
    private static final int ARM = 2;

    private static Track turn(String joint, float degrees, float ax, float ay, float az) {
        Quaternionf q = new Quaternionf().fromAxisAngleDeg(ax, ay, az, degrees);
        return new Track(joint, TrackPath.ROTATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
            q.x, q.y, q.z, q.w, q.x, q.y, q.z, q.w
        });
    }

    private static float degrees(Quaternionf q) {
        return (float) Math.toDegrees(2 * Math.acos(Math.min(1f, Math.abs(q.w))));
    }

    /** Two samples: aim at -1 turns the arm 40° one way, at +1 the other way. */
    private static BlendSpace aimSpace() {
        return new BlendSpace(
                "aim",
                new BlendSpace.Axis("Aim", -1f, 1f),
                null,
                List.of(new BlendSpace.Sample("aim_left", -1f, 0f), new BlendSpace.Sample("aim_right", 1f, 0f)));
    }

    private static Clip aimSample(String name, float degrees) {
        return new Clip(name, 1f, true, new Track[] {turn("arm", degrees, 0, 1, 0)}, Clip.NO_NOTIFIES, null)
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
        Map<String, Clip> byName = new HashMap<>();
        for (Clip clip : clips) {
            byName.put(clip.name(), clip);
        }
        return AnimGraphBinding.bind(
                compileOk(ir),
                skeleton3(),
                byName::get,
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
        AnimGraphBinding binding =
                bind(aimGraph("aim"), aimSpace(), stand, aimSample("aim_left", -40f), aimSample("aim_right", 40f));
        assertTrue(binding.diagnostics().isEmpty(), () -> "binding: " + binding.diagnostics());

        Quaternionf left = armAt(binding, -1f);
        Quaternionf right = armAt(binding, 1f);
        Quaternionf middle = armAt(binding, 0f);

        assertEquals(40f, degrees(left), 0.1f);
        assertEquals(40f, degrees(right), 0.1f);
        assertTrue(left.y * right.y < 0f, "the two extremes turn opposite ways: " + left + " / " + right);
        assertEquals(0f, degrees(middle), 0.5f, "halfway between two opposite offsets is no offset");
    }

    /**
     * An Aim Offset's blend space can be driven by a variable too — design doc 39 §8.
     *
     * <p>Its own test, because an Aim Offset is two compiled nodes: a blend space player
     * inside an Apply Mesh Space Additive. The Blend Space Player's own driven case says nothing
     * about the one built here, and "compiles" says nothing about what the arm does.
     *
     * <p>The declared default is what drives it — no {@code setRef} anywhere — and the two spaces
     * turn the arm by different amounts, so a wire that were ignored could not pass.
     */
    @Test
    void anAimOffsetsBlendSpaceCanComeFromAVariable() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.var("Aim", VarType.FLOAT, 0f);
        g.varRef("Which", SPACE, "wide");
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode aim = g.add(NodeTypeIds.AIM_OFFSET, opts("blendSpace", "never_used"));
        IRNode stand = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "stand"));
        IRNode value = g.add(NodeTypeIds.VAR_GET, opts("var", "Aim"));
        IRNode which = g.add(NodeTypeIds.VAR_GET, opts("var", "Which"));
        g.wire(stand, "pose", aim, "base");
        g.wire(value, "out", aim, "x");
        g.wire(which, "out", aim, "blendSpace");
        g.wire(aim, "pose", out, "result");

        BlendSpace wide = new BlendSpace(
                "wide",
                new BlendSpace.Axis("Aim", -1f, 1f),
                null,
                List.of(new BlendSpace.Sample("wide_left", -1f, 0f), new BlendSpace.Sample("wide_right", 1f, 0f)));
        Map<String, BlendSpace> spaces = Map.of("wide", wide, "aim", aimSpace());
        AnimGraphBinding binding = AnimGraphBinding.bind(
                compileOk(g.build()),
                skeleton3(),
                name -> switch (name) {
                    case "stand" -> constX("stand", "spine", 0f, 1f, true);
                    case "wide_left" -> aimSample("wide_left", -70f);
                    case "wide_right" -> aimSample("wide_right", 70f);
                    case "aim_left" -> aimSample("aim_left", -40f);
                    case "aim_right" -> aimSample("aim_right", 40f);
                    default -> null;
                },
                spaces::get);
        assertTrue(binding.diagnostics().isEmpty(), () -> "binding: " + binding.diagnostics());

        assertEquals(
                70f,
                degrees(armAt(binding, 1f)),
                0.1f,
                "the variable's own default picked the wide space, not the node's setting");

        // and moving the variable moves the arm, without rebuilding anything
        AnimGraphInstance instance = binding.newInstance();
        instance.setRef(instance.refIndex("Which"), "aim");
        instance.setFloat(instance.paramIndex("Aim"), 1f);
        instance.update(0.1f);
        LocalPose pose = new LocalPose(3);
        instance.evaluate(pose);
        assertEquals(
                40f,
                degrees(pose.getRotation(ARM, new Quaternionf())),
                0.1f,
                "pointing it at the other space turns the arm by that space's amount");
    }

    /** A blend space reference, the way an asset variable is declared (doc 39 §4.1). */
    private static final VarType SPACE = VarType.reference("test:blend_space", "Blend Space", String.class, 0xFFD9A55B);

    /** The base pose has to survive: an aim offset adds to the animation, it does not replace it. */
    @Test
    void theBasePoseIsStillThereUnderTheOffset() {
        Clip stand = new Clip(
                "stand",
                1f,
                true,
                new Track[] {turn("spine", 25f, 1, 0, 0), linearXTrack("spine", 3f, 3f, 1f)},
                Clip.NO_NOTIFIES,
                null);
        AnimGraphBinding binding =
                bind(aimGraph("aim"), aimSpace(), stand, aimSample("aim_left", -40f), aimSample("aim_right", 40f));

        AnimGraphInstance instance = binding.newInstance();
        instance.setFloat(instance.paramIndex("Aim"), 1f);
        instance.update(0.1f);
        LocalPose pose = new LocalPose(3);
        instance.evaluate(pose);

        assertEquals(3f, pose.tx(SPINE), 1e-4f, "the base pose's own translation is untouched");
        assertEquals(
                25f,
                degrees(pose.getRotation(SPINE, new Quaternionf())),
                0.1f,
                "and so is its rotation — the offset was asked for on the arm");
    }

    /**
     * The samples are added as their deltas from the rig's rest pose, not as the poses they were keyed in.
     *
     * <p>The tests above use a rig whose rest pose is all identity, where a pose and its delta from rest are the same
     * numbers, so sampling the clip as it is passed them. Here the arm rests turned 30° about X and each sample is
     * keyed as that rest turned 40° more: the delta is the 40°, and added to a base that leaves the arm at rest it
     * gives back the keyed pose. Added whole, the rest turn came in twice.
     */
    @Test
    void anAimOffsetAddsEachSamplesDeltaFromRestNotTheWholeKeyedPose() {
        Quaternionf rest = new Quaternionf().fromAxisAngleDeg(1, 0, 0, 30f);
        LocalPose restPose = new LocalPose(3);
        restPose.setRotation(ARM, rest.x, rest.y, rest.z, rest.w);
        // skeleton3's joints, resting differently
        com.lowdragmc.entitystudio.core.skeleton.Skeleton rig = new com.lowdragmc.entitystudio.core.skeleton.Skeleton(
                new com.lowdragmc.entitystudio.core.skeleton.Joint[] {
                    new com.lowdragmc.entitystudio.core.skeleton.Joint("root", -1),
                    new com.lowdragmc.entitystudio.core.skeleton.Joint("spine", 0),
                    new com.lowdragmc.entitystudio.core.skeleton.Joint("arm", 1)
                },
                restPose);
        Map<String, Clip> byName = new HashMap<>();
        byName.put("stand", constX("stand", "spine", 0f, 1f, true));
        for (var side : Map.of("aim_left", -40f, "aim_right", 40f).entrySet()) {
            Quaternionf keyed =
                    new Quaternionf().fromAxisAngleDeg(0, 1, 0, side.getValue()).mul(rest);
            Track arm = new Track("arm", TrackPath.ROTATION, Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {
                keyed.x, keyed.y, keyed.z, keyed.w, keyed.x, keyed.y, keyed.z, keyed.w
            });
            byName.put(
                    side.getKey(),
                    new Clip(side.getKey(), 1f, true, new Track[] {arm}, Clip.NO_NOTIFIES, null)
                            .withAdditive(AdditiveSettings.rotationOffsetAgainstRefPose()));
        }
        BlendSpace space = aimSpace();
        AnimGraphBinding binding = AnimGraphBinding.bind(
                compileOk(aimGraph("aim")), rig, byName::get, name -> name.equals(space.name()) ? space : null);
        assertTrue(binding.diagnostics().isEmpty(), () -> "binding: " + binding.diagnostics());

        Quaternionf right = armAt(binding, 1f);
        Quaternionf keyedRight =
                new Quaternionf().fromAxisAngleDeg(0, 1, 0, 40f).mul(rest);
        assertEquals(
                0f,
                degrees(new Quaternionf(keyedRight).conjugate().mul(right)),
                0.1f,
                "full aim gives back the pose the sample was keyed in: " + right + " vs " + keyedRight);
        assertEquals(
                40f,
                degrees(new Quaternionf(rest).conjugate().mul(right)),
                0.1f,
                "and that is 40° from rest, not 40° plus the rest turn again");
        assertEquals(
                0f,
                degrees(new Quaternionf(rest).conjugate().mul(armAt(binding, 0f))),
                0.5f,
                "halfway, the two deltas cancel and the arm is at rest");
    }

    // ============================================================ diagnostics

    /**
     * The check that makes the node worth having over hand-wiring: a blend space of ordinary
     * clips plugged into an aim offset is reported, not silently added to the character.
     */
    @Test
    void aBlendSpaceOfOrdinaryClipsUnderAnAimOffsetIsReported() {
        Clip stand = constX("stand", "spine", 0f, 1f, true);
        Clip plainLeft =
                new Clip("aim_left", 1f, true, new Track[] {turn("arm", -40f, 0, 1, 0)}, Clip.NO_NOTIFIES, null);
        AnimGraphBinding binding = bind(aimGraph("aim"), aimSpace(), stand, plainLeft, aimSample("aim_right", 40f));

        assertTrue(
                binding.diagnostics().stream()
                        .anyMatch(d -> d.contains("aim_left") && d.contains("not marked additive")),
                "diagnostics were " + binding.diagnostics());
    }

    @Test
    void aLocalSpaceAdditiveUnderAMeshSpaceNodeIsReported() {
        Clip stand = constX("stand", "spine", 0f, 1f, true);
        Clip wrongKind = new Clip(
                        "aim_left", 1f, true, new Track[] {turn("arm", -40f, 0, 1, 0)}, Clip.NO_NOTIFIES, null)
                .withAdditive(AdditiveSettings.againstRefPose());
        AnimGraphBinding binding = bind(aimGraph("aim"), aimSpace(), stand, wrongKind, aimSample("aim_right", 40f));

        assertTrue(
                binding.diagnostics().stream().anyMatch(d -> d.contains("aim_left") && d.contains("local-space")),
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

        var result = AnimGraphCompiler.compile(g.build());
        assertFalse(result.success());
        assertTrue(
                result.report().messages().stream().anyMatch(m -> m.text().contains("Aim Offset")),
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

        AnimGraphBinding binding =
                bind(g.build(), null, constX("idle", "spine", 2f, 1f, true), constX("react", "spine", 5f, 1f, true));
        assertTrue(binding.diagnostics().isEmpty(), () -> "binding: " + binding.diagnostics());

        AnimGraphInstance instance = binding.newInstance();
        instance.update(0.1f);
        LocalPose pose = new LocalPose(3);
        instance.evaluate(pose);

        assertEquals(
                5f,
                pose.tx(SPINE),
                1e-4f,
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

        AnimGraphBinding binding =
                bind(g.build(), null, constX("idle", "spine", 2f, 1f, true), constX("react", "spine", 5f, 1f, true));

        assertTrue(
                binding.diagnostics().isEmpty(),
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

        AnimGraphBinding binding =
                bind(g.build(), null, constX("idle", "spine", 2f, 1f, true), constX("react", "spine", 5f, 1f, true));

        assertTrue(
                binding.diagnostics().stream().anyMatch(d -> d.contains("Make Dynamic Additive")),
                "diagnostics were " + binding.diagnostics());
    }
}
