package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileResult;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRLayer;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.clip.*;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Animation Layers (design doc 06 §5.15): a named, reusable {@code input pose → processing →
 * output pose} function, callable from the pose graph and overridable at runtime by another
 * blueprint.
 *
 * <p>The fixture throughout is the shape the feature exists for: a base graph animating the root
 * joint (locomotion) calling an {@code UpperBody} layer that only touches spine and below it
 * (a weapon pose). Reading {@code root.tx} therefore reads the base and {@code spine.tx} reads
 * the layer, in one evaluated pose — which is what makes "the walk cycle did not restart"
 * something a test can actually assert.
 */
public class AnimationLayerTest {

    private static final int ROOT = 0;
    private static final int SPINE = 1;
    private static final float EPS = 1e-3f;

    private static final Skeleton SKELETON = skeleton3();

    private static AnimGraphInstance instance(IRGraph ir, Clip... clips) {
        return AnimGraphBinding.bind(compileOk(ir), SKELETON, resolver(clips)).newInstance();
    }

    private static LocalPose evaluated(AnimGraphInstance inst) {
        LocalPose pose = new LocalPose(SKELETON.jointCount());
        inst.evaluate(pose);
        return pose;
    }

    // ---- fixtures

    /** A layer body that passes its input straight through: {@code Input Pose → Output Pose}. */
    private static IRGraph passthroughLayerBody() {
        GB g = new GB(IRGraph.LAYER);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode in = g.add(NodeTypeIds.LAYER_INPUT_POSE, opts("index", 0));
        g.wire(in, "pose", out, "result");
        return g.build();
    }

    /** A layer body that keeps the input below the spine and plays {@code clip} from the spine up. */
    private static IRGraph upperBodyLayerBody(String clip) {
        GB g = new GB(IRGraph.LAYER);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode in = g.add(NodeTypeIds.LAYER_INPUT_POSE, opts("index", 0));
        IRNode layered = g.add(
                NodeTypeIds.LAYERED_BLEND_PER_BONE,
                opts(
                        "layers", 1,
                        "layer0.bones", new String[] {"spine"},
                        "layer0.depths", new int[] {0}));
        IRNode player = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", clip));
        g.wire(in, "pose", layered, "base");
        g.wire(player, "pose", layered, "blend0");
        g.wire(layered, "pose", out, "result");
        return g.build();
    }

    /** A layer body that ignores its input entirely — a full-body override. */
    private static IRGraph fullBodyLayerBody(String clip) {
        GB g = new GB(IRGraph.LAYER);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode player = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", clip));
        g.wire(player, "pose", out, "result");
        return g.build();
    }

    /** Main: {@code baseClip → Linked Anim Layer("UpperBody") → Output}. */
    private static GB callerGraph(String baseClip) {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode call = g.add(NodeTypeIds.LINKED_ANIM_LAYER, opts("layer", "UpperBody"));
        IRNode base = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", baseClip));
        g.wire(base, "pose", call, "in0");
        g.wire(call, "pose", out, "result");
        return g;
    }

    /** A blueprint that only exists to implement {@code UpperBody} — the weapon overlay shape. */
    private static IRGraph implementationOnly(IRGraph body) {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.add(NodeTypeIds.OUTPUT_POSE); // its own Main is unused while it serves as a layer
        g.layer("UpperBody", body, "Base");
        return g.build();
    }

    // ---- the function itself

    @Test
    void aLayerPassesItsInputPoseThrough() {
        GB g = callerGraph("walk");
        g.layer("UpperBody", passthroughLayerBody(), "Base");
        AnimGraphInstance inst = instance(g.build(), constX("walk", "root", 7f, 1f, true));
        inst.update(0f);
        assertEquals(7f, evaluated(inst).tx(ROOT), EPS);
    }

    @Test
    void aLayerProcessesTheInputAndOutputsAPose() {
        GB g = callerGraph("walk");
        g.layer("UpperBody", upperBodyLayerBody("aim"), "Base");
        AnimGraphInstance inst =
                instance(g.build(), constX("walk", "root", 7f, 1f, true), constX("aim", "spine", 3f, 1f, true));
        inst.update(0f);
        LocalPose pose = evaluated(inst);
        assertEquals(7f, pose.tx(ROOT), EPS); // below the mask: the caller's pose survives
        assertEquals(3f, pose.tx(SPINE), EPS); // above it: the layer's own animation
    }

    @Test
    void aLayerMayIgnoreItsInput() {
        GB g = callerGraph("walk");
        g.layer("UpperBody", fullBodyLayerBody("override"), "Base");
        AnimGraphInstance inst =
                instance(g.build(), constX("walk", "root", 7f, 1f, true), constX("override", "root", 1f, 1f, true));
        inst.update(0f);
        assertEquals(1f, evaluated(inst).tx(ROOT), EPS);
    }

    @Test
    void aLayerWithNoInputsCompilesAndRuns() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode call = g.add(NodeTypeIds.LINKED_ANIM_LAYER, opts("layer", "Generator"));
        g.wire(call, "pose", out, "result");
        g.layer("Generator", fullBodyLayerBody("solo"));
        AnimGraphInstance inst = instance(g.build(), constX("solo", "root", 4f, 1f, true));
        inst.update(0f);
        assertEquals(4f, evaluated(inst).tx(ROOT), EPS);
    }

    /**
     * The property that makes it a function rather than a shared singleton: the body is compiled
     * once per call site, so two calls have two playheads. A cached-pose-shaped implementation
     * would have handed both call sites one memoised result.
     */
    @Test
    void twoCallSitesOfOneLayerKeepSeparatePlayheads() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blend = g.add(NodeTypeIds.BLEND);
        IRNode left = g.add(NodeTypeIds.LINKED_ANIM_LAYER, opts("layer", "Ramp"));
        IRNode right = g.add(NodeTypeIds.LINKED_ANIM_LAYER, opts("layer", "Ramp"));
        IRNode alpha = g.add(NodeTypeIds.VAR_GET, opts("var", "alpha"));
        g.wire(left, "pose", blend, "a");
        g.wire(right, "pose", blend, "b");
        g.wire(alpha, "out", blend, "alpha");
        g.wire(blend, "pose", out, "result");
        g.var("alpha", VarType.FLOAT, 0f);
        g.layer("Ramp", fullBodyLayerBody("ramp"));

        AnimGraphInstance inst = instance(g.build(), linearX("ramp", "root", 0f, 10f, 10f, true));
        int slot = inst.paramIndex("alpha");
        inst.setFloat(slot, 0f); // only the LEFT call site is relevant
        inst.update(1f);
        inst.update(1f);
        assertEquals(2f, evaluated(inst).tx(ROOT), EPS);

        // hand it over to the right one: its playhead was pruned all along, so it starts at zero
        inst.setFloat(slot, 1f);
        inst.update(0f);
        assertEquals(0f, evaluated(inst).tx(ROOT), EPS);
    }

    // ---- an input runs only when the layer reaches it (Unreal's FAnimNode_LinkedInputPose)

    /** Main: {@code ramp → UpperBody}, whose body blends its input (A) with its own clip (B) by the {@code alpha} var. */
    private static AnimGraphInstance blendingOutItsInput() {
        GB body = new GB(IRGraph.LAYER);
        IRNode out = body.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blend = body.add(NodeTypeIds.BLEND);
        IRNode in = body.add(NodeTypeIds.LAYER_INPUT_POSE, opts("index", 0));
        IRNode own = body.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "override"));
        IRNode alpha = body.add(NodeTypeIds.VAR_GET, opts("var", "alpha"));
        body.wire(in, "pose", blend, "a");
        body.wire(own, "pose", blend, "b");
        body.wire(alpha, "out", blend, "alpha");
        body.wire(blend, "pose", out, "result");
        GB g = callerGraph("ramp");
        g.var("alpha", VarType.FLOAT, 1f);
        g.layer("UpperBody", body.build(), "Base");
        return instance(
                g.build(), linearX("ramp", "root", 0f, 10f, 10f, true), constX("override", "root", -1f, 1f, true));
    }

    @Test
    void anInputTheLayerBlendsOutIsNotAdvanced() {
        AnimGraphInstance inst = blendingOutItsInput();
        inst.update(2f);
        assertEquals(-1f, evaluated(inst).tx(ROOT), EPS);
        assertEquals(0, inst.pool().outstanding());

        inst.setFloat(inst.paramIndex("alpha"), 0f);
        inst.update(0f);
        assertEquals(0f, evaluated(inst).tx(ROOT), EPS, "the ramp stood still while the layer did not use it");
        inst.update(1f);
        assertEquals(1f, evaluated(inst).tx(ROOT), EPS, "and runs again once it does");
    }

    @Test
    void anInputReadByTwoInputPoseNodesIsAdvancedOnce() {
        GB body = new GB(IRGraph.LAYER);
        IRNode out = body.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blend = body.add(NodeTypeIds.BLEND, opts("pin.alpha", 0.5f));
        IRNode first = body.add(NodeTypeIds.LAYER_INPUT_POSE, opts("index", 0));
        IRNode second = body.add(NodeTypeIds.LAYER_INPUT_POSE, opts("index", 0));
        body.wire(first, "pose", blend, "a");
        body.wire(second, "pose", blend, "b");
        body.wire(blend, "pose", out, "result");
        GB g = callerGraph("ramp");
        g.layer("UpperBody", body.build(), "Base");
        AnimGraphInstance inst = instance(g.build(), linearX("ramp", "root", 0f, 10f, 10f, true));
        inst.update(1f);
        assertEquals(1f, evaluated(inst).tx(ROOT), EPS);
    }

    /** A layer calling another with its own input: the inner one reads the outer call's input, in the outer's call. */
    @Test
    void aLayerPassingItsInputToAnotherLayerReadsTheOuterCallersPose() {
        GB outer = new GB(IRGraph.LAYER);
        IRNode out = outer.add(NodeTypeIds.OUTPUT_POSE);
        IRNode in = outer.add(NodeTypeIds.LAYER_INPUT_POSE, opts("index", 0));
        IRNode call = outer.add(NodeTypeIds.LINKED_ANIM_LAYER, opts("layer", "UpperBody"));
        outer.wire(in, "pose", call, "in0");
        outer.wire(call, "pose", out, "result");
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode main = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode outerCall = g.add(NodeTypeIds.LINKED_ANIM_LAYER, opts("layer", "Outer"));
        IRNode ramp = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "ramp"));
        g.wire(ramp, "pose", outerCall, "in0");
        g.wire(outerCall, "pose", main, "result");
        g.layer("Outer", outer.build(), "Base");
        g.layer("UpperBody", upperBodyLayerBody("aim"), "Base");
        AnimGraphInstance inst =
                instance(g.build(), linearX("ramp", "root", 0f, 10f, 10f, true), constX("aim", "spine", 3f, 1f, true));

        inst.update(1f);
        LocalPose pose = evaluated(inst);
        assertEquals(1f, pose.tx(ROOT), EPS);
        assertEquals(3f, pose.tx(SPINE), EPS);
        inst.update(1f);
        assertEquals(2f, evaluated(inst).tx(ROOT), EPS);
        assertEquals(0, inst.pool().outstanding());
    }

    @Test
    void aLinkedLayerThatIgnoresItsInputLeavesItStanding() {
        GB g = callerGraph("ramp");
        g.layer("UpperBody", passthroughLayerBody(), "Base");
        AnimGraphInstance base = instance(g.build(), linearX("ramp", "root", 0f, 10f, 10f, true));
        AnimGraphInstance overlay =
                instance(implementationOnly(fullBodyLayerBody("override")), constX("override", "root", -1f, 1f, true));
        assertEquals(1, base.linkLayers(overlay));
        base.update(2f);
        assertEquals(-1f, evaluated(base).tx(ROOT), EPS);

        base.linkLayers(null);
        base.update(0f);
        assertEquals(0f, evaluated(base).tx(ROOT), EPS, "the ramp under the full-body layer never ran");
    }

    /**
     * One layer called again in its own input, both call sites linked to one implementation: the shared root runs
     * once, the inner call's input is still advanced, and the root is never evaluated inside itself.
     */
    @Test
    void aLayerCalledInItsOwnInputAndLinkedAdvancesAndEvaluatesInTurn() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode outerCall = g.add(NodeTypeIds.LINKED_ANIM_LAYER, opts("layer", "UpperBody"));
        IRNode innerCall = g.add(NodeTypeIds.LINKED_ANIM_LAYER, opts("layer", "UpperBody"));
        IRNode ramp = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "ramp"));
        g.wire(ramp, "pose", innerCall, "in0");
        g.wire(innerCall, "pose", outerCall, "in0");
        g.wire(outerCall, "pose", out, "result");
        g.layer("UpperBody", passthroughLayerBody(), "Base");
        AnimGraphInstance host = instance(g.build(), linearX("ramp", "root", 0f, 10f, 10f, true));
        AnimGraphInstance sword = instance(
                implementationOnly(upperBodyLayerBody("swordIdle")), constX("swordIdle", "spine", 8f, 1f, true));
        assertEquals(2, host.linkLayers(sword));

        host.update(1f);
        LocalPose pose = evaluated(host);
        assertEquals(1f, pose.tx(ROOT), EPS, "the ramp under both calls advanced once");
        assertEquals(8f, pose.tx(SPINE), EPS);
        assertEquals(0, host.pool().outstanding());
        assertEquals(0, sword.pool().outstanding());
    }

    // ---- linking another blueprint's implementation

    @Test
    void linkingSwapsTheImplementationWithoutRestartingTheBase() {
        GB g = callerGraph("walk");
        g.layer("UpperBody", upperBodyLayerBody("aim"), "Base");
        AnimGraphInstance base =
                instance(g.build(), linearX("walk", "root", 0f, 10f, 10f, true), constX("aim", "spine", 3f, 1f, true));
        AnimGraphInstance sword = instance(
                implementationOnly(upperBodyLayerBody("swordIdle")), constX("swordIdle", "spine", 8f, 1f, true));

        base.update(2f);
        LocalPose before = evaluated(base);
        assertEquals(2f, before.tx(ROOT), EPS);
        assertEquals(3f, before.tx(SPINE), EPS);

        assertEquals(1, base.linkLayers(sword));

        base.update(1f);
        LocalPose after = evaluated(base);
        // THE point of the feature: the locomotion playhead kept counting from 2s, not from zero
        assertEquals(3f, after.tx(ROOT), EPS);
        assertEquals(8f, after.tx(SPINE), EPS);
    }

    @Test
    void unlinkingReturnsToTheBlueprintsOwnImplementation() {
        GB g = callerGraph("walk");
        g.layer("UpperBody", upperBodyLayerBody("aim"), "Base");
        AnimGraphInstance base =
                instance(g.build(), constX("walk", "root", 7f, 1f, true), constX("aim", "spine", 3f, 1f, true));
        AnimGraphInstance sword = instance(
                implementationOnly(upperBodyLayerBody("swordIdle")), constX("swordIdle", "spine", 8f, 1f, true));

        base.linkLayers(sword);
        base.update(0f);
        assertEquals(8f, evaluated(base).tx(SPINE), EPS);

        base.linkLayers(null);
        base.update(0f);
        assertEquals(3f, evaluated(base).tx(SPINE), EPS);
    }

    /**
     * A linked layer's Event Graph is about the same pawn as its host's — Unreal's {@code TryGetPawnOwner} answers the
     * same in a linked instance — so a member there that reads "the mover this blueprint animates" finds it, whether
     * the host was told before the link or after.
     */
    @Test
    void aLinkedLayerIsAboutTheSameMoverAndComponentAsItsHost() {
        GB g = callerGraph("walk");
        g.layer("UpperBody", upperBodyLayerBody("aim"), "Base");
        AnimGraphInstance base =
                instance(g.build(), constX("walk", "root", 7f, 1f, true), constX("aim", "spine", 3f, 1f, true));
        AnimGraphInstance sword = instance(
                implementationOnly(upperBodyLayerBody("swordIdle")), constX("swordIdle", "spine", 8f, 1f, true));
        Object mover = new Object();
        Object component = new Object();
        base.setMovementSource(mover);
        base.setBlueprint(component);

        base.linkLayers(sword);
        assertSame(mover, sword.movementSource(), "told before the link");
        assertSame(component, sword.blueprint());

        Object mount = new Object();
        base.setMovementSource(mount);
        assertSame(mount, sword.movementSource(), "and told again every frame after it");
        Object otherComponent = new Object();
        base.setBlueprint(otherComponent);
        assertSame(otherComponent, sword.blueprint());
        // the host too: a layer is linked on the component's first frame, before it names the host, so adopting
        // it at the link hands the layer a null for good — its members' context then has no object to aim at
        Object host = new Object();
        base.setHost(host);
        assertSame(host, sword.host(), "a host named after the link reaches the layer");
    }

    @Test
    void anImplementationMayItselfPassTheInputThrough() {
        GB g = callerGraph("walk");
        g.layer("UpperBody", fullBodyLayerBody("override"), "Base");
        AnimGraphInstance base =
                instance(g.build(), constX("walk", "root", 7f, 1f, true), constX("override", "root", 1f, 1f, true));
        AnimGraphInstance overlay = instance(implementationOnly(passthroughLayerBody()));

        base.update(0f);
        assertEquals(1f, evaluated(base).tx(ROOT), EPS); // our own body ignores the input

        base.linkLayers(overlay);
        base.update(0f);
        // the input pose crossed the blueprint boundary and came back unchanged
        assertEquals(7f, evaluated(base).tx(ROOT), EPS);
    }

    @Test
    void aMismatchedSignatureIsNotLinked() {
        GB g = callerGraph("walk");
        g.layer("UpperBody", passthroughLayerBody(), "Base");

        GB other = new GB(IRGraph.ANIMGRAPH);
        other.add(NodeTypeIds.OUTPUT_POSE);
        other.layer("UpperBody", passthroughLayerBody(), "Additive"); // same name, other input

        AnimGraphInstance base = instance(g.build(), constX("walk", "root", 7f, 1f, true));
        AnimGraphInstance impl = instance(other.build());
        assertEquals(0, base.linkLayers(impl));
        assertNull(base.linkedImplementation("UpperBody"));
    }

    @Test
    void aBlueprintThatDeclaresNothingWeCallIsNotLinked() {
        GB g = callerGraph("walk");
        g.layer("UpperBody", passthroughLayerBody(), "Base");

        GB other = new GB(IRGraph.ANIMGRAPH);
        other.add(NodeTypeIds.OUTPUT_POSE);
        other.layer("LowerBody", passthroughLayerBody(), "Base");

        AnimGraphInstance base = instance(g.build(), constX("walk", "root", 7f, 1f, true));
        assertEquals(0, base.linkLayers(instance(other.build())));
    }

    @Test
    void linkingAcrossSkeletonsIsRefused() {
        GB g = callerGraph("walk");
        g.layer("UpperBody", passthroughLayerBody(), "Base");
        AnimGraphInstance base = instance(g.build(), constX("walk", "root", 7f, 1f, true));

        Skeleton other = new Skeleton(new Joint[] {new Joint("root", -1)}, new LocalPose(1));
        AnimGraphInstance impl = AnimGraphBinding.bind(
                        compileOk(implementationOnly(passthroughLayerBody())), other, resolver())
                .newInstance();
        assertThrows(IllegalArgumentException.class, () -> base.linkLayers(impl));
    }

    /**
     * A linked layer runs on its own instance, so its sync groups are its own numbers. Matching
     * them onto the host's by name is what keeps a weapon layer's stride locked to the
     * locomotion it is riding on — without it the arms and the legs would each cycle correctly and
     * disagree with each other, which is the exact symptom Sync Groups were built to remove.
     */
    @Test
    void aLinkedLayerJoinsTheHostSyncGroupOfTheSameName() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode call = g.add(NodeTypeIds.LINKED_ANIM_LAYER, opts("layer", "UpperBody"));
        IRNode base = g.add(
                NodeTypeIds.SEQUENCE_PLAYER,
                opts("clip", "legs", "syncGroup", "Locomotion", "syncRole", "CAN_BE_LEADER"));
        g.wire(base, "pose", call, "in0");
        g.wire(call, "pose", out, "result");
        g.layer("UpperBody", passthroughLayerBody(), "Base");

        GB overlay = new GB(IRGraph.ANIMGRAPH);
        overlay.add(NodeTypeIds.OUTPUT_POSE);
        // the weapon overlay shape: keep the caller's legs, drive spine and up from its own clip
        GB body = new GB(IRGraph.LAYER);
        IRNode bodyOut = body.add(NodeTypeIds.OUTPUT_POSE);
        IRNode bodyIn = body.add(NodeTypeIds.LAYER_INPUT_POSE, opts("index", 0));
        IRNode layered = body.add(
                NodeTypeIds.LAYERED_BLEND_PER_BONE,
                opts(
                        "layers", 1,
                        "layer0.bones", new String[] {"spine"},
                        "layer0.depths", new int[] {0}));
        IRNode arms = body.add(
                NodeTypeIds.SEQUENCE_PLAYER,
                opts("clip", "arms", "syncGroup", "Locomotion", "syncRole", "ALWAYS_FOLLOWER"));
        body.wire(bodyIn, "pose", layered, "base");
        body.wire(arms, "pose", layered, "blend0");
        body.wire(layered, "pose", bodyOut, "result");
        overlay.layer("UpperBody", body.build(), "Base");

        // legs cycle in 4s, arms in 1s: unsynced, one second of arms is a whole cycle
        AnimGraphInstance host = instance(g.build(), linearX("legs", "root", 0f, 4f, 4f, true));
        AnimGraphInstance impl = instance(overlay.build(), linearX("arms", "spine", 0f, 8f, 1f, true));
        assertEquals(1, host.linkLayers(impl));

        host.update(0f); // first frame establishes the group's rate from the leader
        host.update(1f);
        LocalPose pose = evaluated(host);
        assertEquals(1f, pose.tx(ROOT), EPS);
        // a quarter of the shared cycle, mapped onto the arms' own 8-unit curve — not a full lap
        assertEquals(2f, pose.tx(SPINE), EPS);
    }

    @Test
    void rootMotionProducedInsideALinkedLayerReachesTheHost() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode call = g.add(NodeTypeIds.LINKED_ANIM_LAYER, opts("layer", "UpperBody"));
        g.wire(call, "pose", out, "result");
        g.layer("UpperBody", passthroughLayerBody(), "Base");

        GB overlay = new GB(IRGraph.ANIMGRAPH);
        overlay.add(NodeTypeIds.OUTPUT_POSE);
        overlay.layer("UpperBody", fullBodyLayerBody("travel"), "Base");

        IRGraph hostIr = withEverythingRootMotion(g.build());
        AnimGraphInstance host = instance(hostIr);
        AnimGraphInstance impl = AnimGraphBinding.bind(
                        compileOk(withEverythingRootMotion(overlay.build())),
                        SKELETON,
                        resolver(travelClip().withRootMotionEnabled(true)))
                .newInstance();
        assertEquals(1, host.linkLayers(impl));

        host.update(1f);
        float[] motion = new float[4];
        assertTrue(host.consumeRootMotion(motion), "the layer's root motion should reach the host");
        assertEquals(2f, motion[0], EPS);
    }

    /**
     * A layer's travel goes by the layer's own mode, as Unreal consumes each linked instance by its own
     * ({@code USkeletalMeshComponent::ConsumeRootMotion_Internal}) — whatever the graph that linked it is set to.
     * The graph still hands it on for the nodes above to read, under any mode.
     */
    @Test
    void aLinkedLayersTravelGoesByTheLayersOwnMode() {
        float[] motion = new float[4];

        AnimGraphInstance driving =
                linkedTravel(RootMotionMode.ROOT_MOTION_FROM_MONTAGES_ONLY, RootMotionMode.ROOT_MOTION_FROM_EVERYTHING);
        driving.update(1f);
        assertTrue(
                driving.consumeRootMotion(motion), "a layer that drives the owner moves it under a host that does not");
        assertEquals(2f, motion[0], EPS);

        AnimGraphInstance keeping =
                linkedTravel(RootMotionMode.ROOT_MOTION_FROM_EVERYTHING, RootMotionMode.ROOT_MOTION_FROM_MONTAGES_ONLY);
        keeping.update(1f);
        keeping.peekRootMotion(motion);
        assertEquals(2f, motion[0], EPS, "the graph has the layer's travel");
        assertFalse(
                keeping.consumeRootMotion(motion), "but a layer keeping it in its pose does not move the owner too");
    }

    /** An editor preview holding the roots of the graph it plays holds those of the layers that graph links too. */
    @Test
    void aLinkedLayerHoldsItsRootsWhenTheGraphLinkingItDoes() {
        AnimGraphInstance free = linkedTravel(
                RootMotionMode.ROOT_MOTION_FROM_MONTAGES_ONLY, RootMotionMode.ROOT_MOTION_FROM_MONTAGES_ONLY);
        free.update(0.5f);
        assertEquals(1f, evaluated(free).tx(ROOT), EPS, "the control: the layer's travel is in the pose");

        AnimGraphInstance held = linkedTravel(
                RootMotionMode.ROOT_MOTION_FROM_MONTAGES_ONLY, RootMotionMode.ROOT_MOTION_FROM_MONTAGES_ONLY);
        held.setRootsHeldInPlace(true);
        held.update(0.5f);
        assertEquals(0f, evaluated(held).tx(ROOT), EPS);
    }

    /** A host set to {@code hostMode} linking a full-body layer of {@link #travelClip} set to {@code layerMode}. */
    private static AnimGraphInstance linkedTravel(RootMotionMode hostMode, RootMotionMode layerMode) {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode call = g.add(NodeTypeIds.LINKED_ANIM_LAYER, opts("layer", "UpperBody"));
        g.wire(call, "pose", out, "result");
        g.layer("UpperBody", passthroughLayerBody(), "Base");
        GB overlay = new GB(IRGraph.ANIMGRAPH);
        overlay.add(NodeTypeIds.OUTPUT_POSE);
        overlay.layer("UpperBody", fullBodyLayerBody("travel"), "Base");
        AnimGraphInstance host = instance(g.build().withRootMotionMode(hostMode));
        // root motion enabled, so a layer keeping it in its pose still hands it on (Unreal's HasRootMotion)
        AnimGraphInstance impl = AnimGraphBinding.bind(
                        compileOk(overlay.build().withRootMotionMode(layerMode)),
                        SKELETON,
                        resolver(travelClip().withRootMotionEnabled(true)))
                .newInstance();
        assertEquals(1, host.linkLayers(impl));
        return host;
    }

    private static IRGraph withEverythingRootMotion(IRGraph ir) {
        return ir.withRootMotionMode(RootMotionMode.ROOT_MOTION_FROM_EVERYTHING);
    }

    /** 2 units of travel per second along +X, in the shape the importer produces. */
    private static Clip travelClip() {
        var inPlace = new Track(
                "root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0, 1}, new float[] {0, 0, 0, 0, 0, 0
                });
        var travel = new Track(
                "root", TrackPath.TRANSLATION, Interpolation.LINEAR, new float[] {0, 1}, new float[] {0, 0, 0, 2, 0, 0
                });
        return new Clip("travel", 1f, true, new Track[] {inPlace}, Clip.NO_NOTIFIES, new RootMotionTrack(travel, 1f));
    }

    // ---- link cycles and reset

    @Test
    void anInstanceCannotLinkToItself() {
        GB g = callerGraph("walk");
        g.layer("UpperBody", passthroughLayerBody(), "Base");
        AnimGraphInstance inst = instance(g.build(), constX("walk", "root", 7f, 1f, true));
        // it implements the layer it calls, so the signature check alone would let this through —
        // and then syncPhaseDelta and the frame lifecycle would each recurse until the stack ended
        assertEquals(0, inst.linkLayers(inst));
        assertNull(inst.linkedImplementation("UpperBody"));
        inst.update(0.1f);
        assertEquals(7f, evaluated(inst).tx(ROOT), EPS);
    }

    @Test
    void twoInstancesCannotLinkToEachOther() {
        GB a = callerGraph("walk");
        a.layer("UpperBody", passthroughLayerBody(), "Base");
        GB b = callerGraph("walk");
        b.layer("UpperBody", passthroughLayerBody(), "Base");
        AnimGraphInstance first = instance(a.build(), constX("walk", "root", 7f, 1f, true));
        AnimGraphInstance second = instance(b.build(), constX("walk", "root", 7f, 1f, true));

        assertEquals(1, first.linkLayers(second));
        assertEquals(0, second.linkLayers(first), "closing the ring must be refused");
        first.update(0.1f);
        assertEquals(7f, evaluated(first).tx(ROOT), EPS);
    }

    /** Stop rewinds the character, and a linked weapon layer is part of the character. */
    @Test
    void resetToInitialRewindsLinkedImplementationsToo() {
        GB g = callerGraph("walk");
        g.layer("UpperBody", passthroughLayerBody(), "Base");
        AnimGraphInstance base = instance(g.build(), constX("walk", "root", 0f, 1f, true));
        AnimGraphInstance overlay =
                instance(implementationOnly(fullBodyLayerBody("ramp")), linearX("ramp", "root", 0f, 10f, 10f, true));
        assertEquals(1, base.linkLayers(overlay));

        base.update(2f);
        assertEquals(2f, evaluated(base).tx(ROOT), EPS);

        base.resetToInitial();
        base.update(0f);
        assertEquals(0f, evaluated(base).tx(ROOT), EPS);
    }

    /**
     * A call site inside a Save Cached Pose subtree is updated by the cache pass, which runs before
     * the main tree — so the implementation's frame has to be open by then. It was not: its own
     * {@code beginFrame} came afterwards and cleared the root motion and events that update had
     * just produced, every frame, silently.
     */
    @Test
    void aLinkedLayerInsideAPoseCacheStillDeliversRootMotion() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode save = g.add(NodeTypeIds.SAVE_CACHED_POSE, opts("name", "Upper"));
        IRNode use = g.add(NodeTypeIds.USE_CACHED_POSE, opts("name", "Upper"));
        IRNode call = g.add(NodeTypeIds.LINKED_ANIM_LAYER, opts("layer", "UpperBody"));
        g.wire(call, "pose", save, "pose");
        g.wire(use, "pose", out, "result");
        g.layer("UpperBody", passthroughLayerBody(), "Base");

        GB overlay = new GB(IRGraph.ANIMGRAPH);
        overlay.add(NodeTypeIds.OUTPUT_POSE);
        overlay.layer("UpperBody", fullBodyLayerBody("travel"), "Base");

        AnimGraphInstance host = instance(withEverythingRootMotion(g.build()));
        AnimGraphInstance impl = AnimGraphBinding.bind(
                        compileOk(withEverythingRootMotion(overlay.build())),
                        SKELETON,
                        resolver(travelClip().withRootMotionEnabled(true)))
                .newInstance();
        assertEquals(1, host.linkLayers(impl));

        float[] motion = new float[4];
        // frame 1 primes the cache's update gate (it is fed by last frame's user weights)
        host.update(1f);
        host.evaluate(new LocalPose(SKELETON.jointCount()));
        host.consumeRootMotion(motion);
        host.update(1f);
        assertTrue(host.consumeRootMotion(motion), "the cached layer's root motion must reach the host");
        assertEquals(2f, motion[0], EPS);
    }

    /**
     * A linked implementation has ONE root per layer, so two call sites must not advance it twice.
     * The Self path has the opposite property by construction (two inlined bodies, two playheads),
     * which is what makes this easy to get wrong: it looks right until you link.
     */
    @Test
    void twoCallSitesDoNotDoubleAdvanceOneLinkedImplementation() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blend = g.add(NodeTypeIds.BLEND, opts("pin.alpha", 0.5f));
        IRNode left = g.add(NodeTypeIds.LINKED_ANIM_LAYER, opts("layer", "Ramp"));
        IRNode right = g.add(NodeTypeIds.LINKED_ANIM_LAYER, opts("layer", "Ramp"));
        g.wire(left, "pose", blend, "a");
        g.wire(right, "pose", blend, "b");
        g.wire(blend, "pose", out, "result");
        g.layer("Ramp", fullBodyLayerBody("ramp"));

        GB overlay = new GB(IRGraph.ANIMGRAPH);
        overlay.add(NodeTypeIds.OUTPUT_POSE);
        overlay.layer("Ramp", fullBodyLayerBody("ramp"));

        AnimGraphInstance host = instance(g.build(), linearX("ramp", "root", 0f, 10f, 10f, true));
        AnimGraphInstance impl = instance(overlay.build(), linearX("ramp", "root", 0f, 10f, 10f, true));
        assertEquals(2, host.linkLayers(impl), "both call sites should link");

        host.update(1f);
        // one second of a 10s ramp over 10 units: 1.0, not 2.0
        assertEquals(1f, evaluated(host).tx(ROOT), EPS);
    }

    /**
     * A Blend inside a linked layer reads its Curve alpha off the whole graph's curves of the update before —
     * Unreal copies the main instance's curves into every linked one ({@code LinkedInstance->CopyCurveValues} in
     * {@code USkeletalMeshComponent::PostAnimEvaluation}). The curve here is played only by the host's own
     * locomotion, which the layer's table never sees: read off that, the overlay would stay at A for ever.
     */
    @Test
    void aBlendInALinkedLayerReadsTheHostsCurves() {
        GB body = new GB(IRGraph.LAYER);
        IRNode out = body.add(NodeTypeIds.OUTPUT_POSE);
        IRNode in = body.add(NodeTypeIds.LAYER_INPUT_POSE, opts("index", 0));
        IRNode blend = body.add(NodeTypeIds.BLEND, opts("alphaInputType", "Curve", "alphaCurveName", "Raise"));
        IRNode raised = body.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "raised"));
        body.wire(in, "pose", blend, "a");
        body.wire(raised, "pose", blend, "b");
        body.wire(blend, "pose", out, "result");
        GB caller = callerGraph("walk");
        caller.layer("UpperBody", passthroughLayerBody(), "Base");
        AnimGraphInstance host = instance(
                caller.build(),
                new Clip(
                        "walk",
                        1f,
                        true,
                        new Track[] {linearXTrack("spine", 0f, 0f, 1f)},
                        Clip.NO_NOTIFIES,
                        new ClipCurve[] {
                            new ClipCurve("Raise", Interpolation.LINEAR, new float[] {0f, 1f}, new float[] {0.6f, 0.6f})
                        },
                        null));
        AnimGraphInstance overlay =
                instance(implementationOnly(body.build()), constX("raised", "spine", 10f, 1f, true));
        assertEquals(1, host.linkLayers(overlay));

        host.update(0.1f);
        assertEquals(0f, evaluated(host).tx(SPINE), EPS, "nothing finished before the first update");
        host.update(0.1f);
        assertEquals(6f, evaluated(host).tx(SPINE), EPS, "the host's Raise, through the layer's Blend");
    }

    // ---- compile errors

    private static String errorsOf(IRGraph ir) {
        CompileResult result = AnimGraphCompiler.compile(ir);
        assertFalse(result.success(), "expected a compile error");
        return String.valueOf(result.report().errors());
    }

    @Test
    void callingAnUndeclaredLayerIsAnError() {
        GB g = callerGraph("walk");
        assertTrue(errorsOf(g.build()).contains("unknown animation layer"));
    }

    @Test
    void inputPoseOutsideALayerIsAnError() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode in = g.add(NodeTypeIds.LAYER_INPUT_POSE, opts("index", 0));
        g.wire(in, "pose", out, "result");
        assertTrue(errorsOf(g.build()).contains("only available inside an animation layer"));
    }

    @Test
    void inputPoseNamingAnInputThatIsGoneIsAnError() {
        // what the front-end emits when the node's chosen input is not in the signature any more —
        // reading input 0 instead would be somebody else's pose under a label naming a pose that
        // no longer exists
        GB g = callerGraph("walk");
        GB body = new GB(IRGraph.LAYER);
        IRNode out = body.add(NodeTypeIds.OUTPUT_POSE);
        IRNode in = body.add(NodeTypeIds.LAYER_INPUT_POSE, opts("index", -1));
        body.wire(in, "pose", out, "result");
        g.layer("UpperBody", body.build(), "Base");
        assertTrue(errorsOf(g.build()).contains("no longer declares"));
    }

    /** One mistake in a layer body reported once, not once per call site plus once for the root. */
    @Test
    void aLayerBodysDiagnosticIsNotRepeatedPerCallSite() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blend = g.add(NodeTypeIds.BLEND);
        IRNode left = g.add(NodeTypeIds.LINKED_ANIM_LAYER, opts("layer", "Broken"));
        IRNode right = g.add(NodeTypeIds.LINKED_ANIM_LAYER, opts("layer", "Broken"));
        g.wire(left, "pose", blend, "a");
        g.wire(right, "pose", blend, "b");
        g.wire(blend, "pose", out, "result");
        GB body = new GB(IRGraph.LAYER);
        IRNode bodyOut = body.add(NodeTypeIds.OUTPUT_POSE);
        IRNode player = body.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", ""));
        body.wire(player, "pose", bodyOut, "result");
        g.layer("Broken", body.build());

        CompileResult result = AnimGraphCompiler.compile(g.build());
        long clipErrors = result.report().errors().stream()
                .filter(m -> m.text().contains("Sequence Player has no clip"))
                .count();
        assertEquals(
                1,
                clipErrors,
                () -> "expected one report, got " + result.report().errors());
    }

    @Test
    void inputPoseBeyondTheSignatureIsAnError() {
        GB g = callerGraph("walk");
        GB body = new GB(IRGraph.LAYER);
        IRNode out = body.add(NodeTypeIds.OUTPUT_POSE);
        IRNode in = body.add(NodeTypeIds.LAYER_INPUT_POSE, opts("index", 3));
        body.wire(in, "pose", out, "result");
        g.layer("UpperBody", body.build(), "Base");
        assertTrue(errorsOf(g.build()).contains("out of range"));
    }

    @Test
    void aLayerThatCallsItselfIsAnError() {
        GB g = callerGraph("walk");
        GB body = new GB(IRGraph.LAYER);
        IRNode out = body.add(NodeTypeIds.OUTPUT_POSE);
        IRNode call = body.add(NodeTypeIds.LINKED_ANIM_LAYER, opts("layer", "UpperBody"));
        body.wire(call, "pose", out, "result");
        g.layer("UpperBody", body.build(), "Base");
        assertTrue(errorsOf(g.build()).contains("calls itself"));
    }

    @Test
    void aLayerNamedMainIsAnError() {
        GB g = callerGraph("walk");
        g.layer("UpperBody", passthroughLayerBody(), "Base");
        g.layer("Main", passthroughLayerBody(), "Base");
        assertTrue(errorsOf(g.build()).contains("reserved"));
    }

    @Test
    void twoLayersWithOneNameIsAnError() {
        GB g = callerGraph("walk");
        g.layer("UpperBody", passthroughLayerBody(), "Base");
        // the nested key collides too, so only the signature can carry the duplicate
        IRGraph built = g.build();
        IRGraph duplicated = new IRGraph(
                built.irVersion(),
                built.graphType(),
                built.nodes(),
                built.wires(),
                built.variables(),
                built.nested(),
                built.rootMotionMode(),
                List.of(IRLayer.of("UpperBody", "Base"), IRLayer.of("UpperBody", "Base")));
        assertTrue(errorsOf(duplicated).contains("duplicate animation layer name"));
    }

    @Test
    void aLayerWithNoBodyIsAnError() {
        GB g = callerGraph("walk");
        IRGraph built = g.build();
        IRGraph noBody = new IRGraph(
                built.irVersion(),
                built.graphType(),
                built.nodes(),
                built.wires(),
                built.variables(),
                built.nested(),
                built.rootMotionMode(),
                List.of(IRLayer.of("UpperBody", "Base")));
        assertTrue(errorsOf(noBody).contains("has no body graph"));
    }

    @Test
    void inputPoseInsideACachedPoseSubtreeIsAnError() {
        GB g = callerGraph("walk");
        GB body = new GB(IRGraph.LAYER);
        IRNode out = body.add(NodeTypeIds.OUTPUT_POSE);
        IRNode save = body.add(NodeTypeIds.SAVE_CACHED_POSE, opts("name", "C"));
        IRNode use = body.add(NodeTypeIds.USE_CACHED_POSE, opts("name", "C"));
        IRNode in = body.add(NodeTypeIds.LAYER_INPUT_POSE, opts("index", 0));
        body.wire(in, "pose", save, "pose");
        body.wire(use, "pose", out, "result");
        g.layer("UpperBody", body.build(), "Base");
        assertTrue(errorsOf(g.build()).contains("cannot be read inside a Save Cached Pose subtree"));
    }

    // ---- the compiled artifact

    @Test
    void everyDeclaredLayerBecomesALinkableRoot() {
        GB g = callerGraph("walk");
        g.layer("UpperBody", passthroughLayerBody(), "Base");
        g.layer("Face", fullBodyLayerBody("walk"));
        CompiledAnimGraph graph = compileOk(g.build());
        assertEquals(Set.of("UpperBody", "Face"), graph.layerNames());
        assertNotNull(graph.root("UpperBody"));
        assertNotNull(graph.root(CompiledAnimGraph.MAIN_ROOT));
        assertEquals(List.of("Base"), graph.layerInputs("UpperBody"));
        assertEquals(List.of(), graph.layerInputs("Face"));
        assertEquals(3, graph.roots().size());
    }

    /**
     * A clip used only inside a layer still has to be resolved: the layer is dormant in its own
     * blueprint but is exactly what a linking blueprint will evaluate.
     */
    @Test
    void aClipUsedOnlyInsideALayerIsStillBound() {
        IRGraph ir = implementationOnly(fullBodyLayerBody("swordIdle"));
        AnimGraphBinding binding =
                AnimGraphBinding.bind(compileOk(ir), SKELETON, resolver(constX("swordIdle", "spine", 8f, 1f, true)));
        assertTrue(binding.diagnostics().isEmpty(), () -> String.valueOf(binding.diagnostics()));
        assertEquals(1, binding.graph().clipCount());
        assertEquals("swordIdle", binding.graph().clipName(0));
    }

    // ---- a call site's state, and the main instance

    /**
     * Main: a two-pose list that restarts what comes back ({@code sel}: 0 = the {@code Land} layer, 1 = idle). The
     * layer takes no input and its own body plays {@code selfLand}.
     */
    private static IRGraph landingList() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode list = g.add(
                NodeTypeIds.BLEND_INT,
                opts("count", 2, "blendTime0", 0f, "blendTime1", 0f, "childUpdateMode", "ResetChildOnActivate"));
        IRNode land = g.add(NodeTypeIds.LINKED_ANIM_LAYER, opts("layer", "Land"));
        IRNode idle = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "idle"));
        g.wire(land, "pose", list, "pose0");
        g.wire(idle, "pose", list, "pose1");
        IRNode sel = g.add(NodeTypeIds.VAR_GET, opts("var", "sel"));
        g.wire(sel, "out", list, "index");
        g.wire(list, "pose", out, "result");
        g.var("sel", VarType.INT, 0f);
        g.layer("Land", fullBodyLayerBody("selfLand"));
        return g.build();
    }

    /** Leave the landing half-way, then come back to it: it starts again, whichever blueprint implements it. */
    @Test
    void aLinkedLayerStartsOverWhenTheStateCallingItComesBack() {
        Clip[] clips = {
            linearX("selfLand", "spine", 0f, 10f, 1f, false),
            linearX("swordLand", "spine", 100f, 110f, 1f, false),
            constX("idle", "spine", -1f, 1f, true)
        };
        for (boolean linked : new boolean[] {false, true}) {
            AnimGraphInstance inst = instance(landingList(), clips);
            float start = 0f;
            if (linked) {
                GB overlay = new GB(IRGraph.ANIMGRAPH);
                overlay.add(NodeTypeIds.OUTPUT_POSE);
                overlay.layer("Land", fullBodyLayerBody("swordLand"));
                assertEquals(1, inst.linkLayers(instance(overlay.build(), clips)));
                start = 100f;
            }
            int sel = inst.paramIndex("sel");
            inst.update(0f);
            inst.update(0.5f);
            assertEquals(start + 5f, evaluated(inst).tx(SPINE), EPS, "half-way, linked: " + linked);
            inst.setInt(sel, 1);
            inst.update(0.25f);
            inst.setInt(sel, 0);
            inst.update(0f);
            assertEquals(start, evaluated(inst).tx(SPINE), EPS, "from its start again, linked: " + linked);
        }
    }

    /**
     * A layer declared with nothing wired to its Output Pose — one of an interface, not filled — is not an
     * implementation: linking leaves the call site on its own body instead of putting the reference pose there.
     */
    @Test
    void anEmptyLayerIsNotLinked() {
        GB g = callerGraph("walk");
        g.layer("UpperBody", upperBodyLayerBody("aim"), "Base");
        AnimGraphInstance main =
                instance(g.build(), constX("walk", "root", 7f, 1f, true), constX("aim", "spine", 3f, 1f, true));
        GB stub = new GB(IRGraph.LAYER);
        stub.add(NodeTypeIds.OUTPUT_POSE);
        stub.add(NodeTypeIds.LAYER_INPUT_POSE, opts("index", 0));
        AnimGraphInstance empty = instance(implementationOnly(stub.build()));
        assertEquals(0, main.linkLayers(empty), "nothing to link");
        main.update(0f);
        assertEquals(3f, evaluated(main).tx(SPINE), EPS, "the call site's own body still runs");
        assertEquals(7f, evaluated(main).tx(ROOT), EPS);
    }

    @Test
    void theMainInstanceIsTheTopOfTheLinks() {
        Clip walk = constX("walk", "root", 7f, 1f, true);
        Clip aim = constX("aim", "spine", 3f, 1f, true);
        GB mainGraph = callerGraph("walk");
        mainGraph.layer("UpperBody", passthroughLayerBody(), "Base");
        AnimGraphInstance main = instance(mainGraph.build(), walk, aim);
        // the overlay calls a layer of its own, which a second overlay implements
        GB middleGraph = new GB(IRGraph.ANIMGRAPH);
        middleGraph.add(NodeTypeIds.OUTPUT_POSE);
        GB middleBody = new GB(IRGraph.LAYER);
        IRNode out = middleBody.add(NodeTypeIds.OUTPUT_POSE);
        IRNode in = middleBody.add(NodeTypeIds.LAYER_INPUT_POSE, opts("index", 0));
        IRNode inner = middleBody.add(NodeTypeIds.LINKED_ANIM_LAYER, opts("layer", "Grip"));
        middleBody.wire(in, "pose", inner, "in0");
        middleBody.wire(inner, "pose", out, "result");
        middleGraph.layer("UpperBody", middleBody.build(), "Base");
        middleGraph.layer("Grip", passthroughLayerBody(), "Base");
        AnimGraphInstance middle = instance(middleGraph.build(), walk, aim);
        GB innerGraph = new GB(IRGraph.ANIMGRAPH);
        innerGraph.add(NodeTypeIds.OUTPUT_POSE);
        innerGraph.layer("Grip", upperBodyLayerBody("aim"), "Base");
        AnimGraphInstance grip = instance(innerGraph.build(), walk, aim);

        assertSame(grip, grip.mainInstance(), "on its own, an instance is its own main");
        assertEquals(1, middle.linkLayers(grip));
        assertEquals(1, main.linkLayers(middle));
        assertSame(main, middle.mainInstance());
        assertSame(main, grip.mainInstance(), "two links down, still the one at the top");
        main.update(0f);
        assertEquals(3f, evaluated(main).tx(SPINE), EPS, "and the chain is really the one evaluated");

        main.linkLayers(null);
        assertSame(middle, middle.mainInstance(), "unlinked, it is its own main again");
    }
}
