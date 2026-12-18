package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRLayerBlend;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.AnimNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.DeadBlendingNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.InertializationNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.LinkedAnimLayerNode;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.Track;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfile;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * A layer switching implementation asks for a blend (design doc 92 §3): the old implementation's Blend Out Time and
 * the new one's Blend In Time become requests, delivered to the nearest Inertialization or Dead Blending node after the
 * call site, through pose caches and out of nested layers; with neither set, or no node to answer, the switch cuts.
 *
 * <p>The fixture is a main blueprint calling {@code UpperBody} (no inputs) whose own body holds every bone at x = 0,
 * and overlays whose bodies hold it at 10, 20 or 5. With no velocity, a blend over {@code T} is at
 * {@code 10 · (1 − f(t/T))} after {@code t}, {@code f(τ) = 1 − 10τ³ + 15τ⁴ − 6τ⁵} — Unreal's quintic, worked out
 * here, not read back from the node.
 */
class LayerSwitchBlendTest {

    private static final int ROOT = 0;
    private static final int ARM = 2;
    private static final float EPS = 1e-4f;
    private static final float DT = 0.05f;

    private static double f(double tau) {
        return tau >= 1 ? 0 : 1 - 10 * Math.pow(tau, 3) + 15 * Math.pow(tau, 4) - 6 * Math.pow(tau, 5);
    }

    private static Clip held(String name, float x) {
        return new Clip(
                name,
                1f,
                true,
                new Track[] {
                    linearXTrack("root", x, x, 1f), linearXTrack("spine", x, x, 1f), linearXTrack("arm", x, x, 1f)
                },
                Clip.NO_NOTIFIES,
                null);
    }

    private static final Clip[] CLIPS = {held("own", 0f), held("sword", 10f), held("bow", 20f), held("mid", 5f)};

    private static Skeleton rig() {
        BlendProfile fastArm = new BlendProfile(
                "fastArm", BlendProfileMode.TIME_FACTOR, List.of(new BlendProfile.Entry("arm", 0.5f, true)));
        Joint[] joints = {new Joint("root", -1), new Joint("spine", 0), new Joint("arm", 1)};
        return new Skeleton(joints, new LocalPose(3), Map.of("fastArm", fastArm));
    }

    private static final Skeleton SKELETON = rig();

    private static AnimGraphInstance instance(IRGraph ir) {
        return AnimGraphBinding.bind(compileOk(ir), SKELETON, resolver(CLIPS)).newInstance();
    }

    private static IRGraph body(String clip) {
        GB g = new GB(IRGraph.LAYER);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        g.wire(g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", clip)), "pose", out, "result");
        return g.build();
    }

    /** Main: {@code Linked Anim Layer(UpperBody) → [node] → Output}; its own UpperBody plays {@code own}. */
    private static final class Main {
        final AnimGraphInstance inst;
        final AnimNode node;
        final IRNode call;
        final CompiledAnimGraph graph;

        Main(String nodeType, IRLayerBlend ownBlend) {
            GB g = new GB(IRGraph.ANIMGRAPH);
            IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
            call = g.add(NodeTypeIds.LINKED_ANIM_LAYER, opts("layer", "UpperBody"));
            IRNode n = null;
            if (nodeType == null) {
                g.wire(call, "pose", out, "result");
            } else {
                n = g.add(nodeType);
                g.wire(call, "pose", n, "source");
                g.wire(n, "pose", out, "result");
            }
            g.layer("UpperBody", ownBlend, body("own"));
            graph = compileOk(g.build());
            inst = AnimGraphBinding.bind(graph, SKELETON, resolver(CLIPS)).newInstance();
            node = n == null ? null : graph.debugNodes(n.id()).getFirst();
        }

        LocalPose frame() {
            inst.update(DT);
            LocalPose pose = new LocalPose(3);
            inst.evaluate(pose);
            return pose;
        }

        void frames(int n) {
            for (int i = 0; i < n; i++) {
                frame();
            }
        }

        boolean blending() {
            return node instanceof InertializationNode in
                    ? in.isBlending(inst)
                    : ((DeadBlendingNode) node).isBlending(inst);
        }

        float duration() {
            return ((InertializationNode) node).duration(inst);
        }
    }

    private static Main main(IRLayerBlend ownBlend) {
        return new Main(NodeTypeIds.INERTIALIZATION, ownBlend);
    }

    /** A blueprint implementing only {@code UpperBody}, playing {@code clip}, with the fades given. */
    private static AnimGraphInstance overlay(String clip, IRLayerBlend blend) {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.add(NodeTypeIds.OUTPUT_POSE);
        g.layer("UpperBody", blend, body(clip));
        return instance(g.build());
    }

    private static IRLayerBlend in(float time) {
        return IRLayerBlend.NONE.withBlendIn(time, "");
    }

    private static IRLayerBlend out(float time) {
        return IRLayerBlend.NONE.withBlendOut(time, "");
    }

    // ================================================================== the two sides

    @Test
    void linkingAnOverlayWithABlendInTimeFadesItIn() {
        Main main = main(IRLayerBlend.NONE);
        main.frames(2);
        assertEquals(1, main.inst.linkLayers(overlay("sword", in(0.2f))));
        for (int frame = 1; frame <= 3; frame++) {
            float expected = (float) (10 - 10 * f(frame * DT / 0.2));
            assertEquals(expected, main.frame().tx(ROOT), EPS, "frame " + frame);
        }
        assertEquals(10f, main.frame().tx(ROOT), 0f);
        assertFalse(main.blending());
    }

    @Test
    void unlinkingFadesOutByTheOldImplementationsBlendOutTime() {
        Main main = main(IRLayerBlend.NONE);
        main.frames(2);
        main.inst.linkLayers(overlay("sword", out(0.4f)));
        assertEquals(10f, main.frame().tx(ROOT), 0f, "a blend-out time says nothing about fading in");
        main.inst.linkLayers(null);
        assertEquals((float) (10 * f(DT / 0.4)), main.frame().tx(ROOT), EPS);
        assertEquals(0.4f, main.duration(), EPS);
    }

    @Test
    void whenBothSidesSetATimeTheShorterOneIsUsed() {
        Main main = main(in(0.1f)); // our own implementation's blend in
        main.frames(2);
        main.inst.linkLayers(overlay("sword", out(0.4f)));
        main.frames(10);
        main.inst.linkLayers(null);
        assertEquals((float) (10 * f(DT / 0.1)), main.frame().tx(ROOT), EPS);
        assertEquals(0.1f, main.duration(), EPS);
    }

    @Test
    void swappingOneOverlayForAnotherUsesTheOldOnesOutAndTheNewOnesIn() {
        Main main = main(IRLayerBlend.NONE);
        main.frames(2);
        main.inst.linkLayers(overlay("sword", out(0.3f)));
        main.frames(2);
        main.inst.linkLayers(overlay("bow", in(0.15f)));
        assertEquals((float) (20 - 10 * f(DT / 0.15)), main.frame().tx(ROOT), EPS);
        assertEquals(0.15f, main.duration(), EPS);
    }

    @Test
    void neitherSideSettingATimeIsACut() {
        String key = "layer-switch-test-" + UUID.randomUUID();
        Main main = main(IRLayerBlend.NONE);
        main.inst.setLinkKey(key);
        main.frames(2);
        main.inst.linkLayers(overlay("sword", IRLayerBlend.NONE));
        assertEquals(10f, main.frame().tx(ROOT), 0f);
        assertFalse(main.blending());
        assertFalse(WarnOnce.said(LinkedAnimLayerNode.unansweredKey(key, "UpperBody")), "nothing asked, nothing said");
    }

    @Test
    void aBlendProfileOnTheLayerGivesBonesTheirOwnTimes() {
        Main main = main(IRLayerBlend.NONE);
        main.frames(2);
        main.inst.linkLayers(overlay("sword", new IRLayerBlend(0.2f, "fastArm", -1f, "")));
        LocalPose pose = main.frame();
        assertEquals((float) (10 - 10 * f(DT / 0.2)), pose.tx(ROOT), EPS);
        assertEquals((float) (10 - 10 * f(DT / 0.1)), pose.tx(ARM), EPS, "the arm at a time factor of 0.5");
    }

    // ================================================================== what counts as a switch

    @Test
    void theSameImplementationRebuiltIsNotASwitch() {
        Main main = main(IRLayerBlend.NONE);
        main.frames(2);
        AnimGraphInstance first = overlay("sword", in(0.2f));
        first.setLinkKey("es:sword");
        main.inst.linkLayers(first);
        main.frames(6);
        assertFalse(main.blending());
        // what a host does when the asset is re-saved: a new instance under the same key, relinked in one run
        AnimGraphInstance rebuilt = overlay("sword", in(0.2f));
        rebuilt.setLinkKey("es:sword");
        main.inst.beginLinkChanges();
        main.inst.linkLayers(null);
        main.inst.linkLayers(rebuilt);
        main.inst.endLinkChanges();
        assertEquals(10f, main.frame().tx(ROOT), 0f);
        assertFalse(main.blending());
        // and linked straight over the old one
        AnimGraphInstance again = overlay("sword", in(0.2f));
        again.setLinkKey("es:sword");
        main.inst.linkLayers(again);
        assertEquals(10f, main.frame().tx(ROOT), 0f);
        assertFalse(main.blending());
    }

    @Test
    void goingThereAndBackInOneRunAsksForNothing() {
        Main main = main(in(0.2f).withBlendOut(0.2f, ""));
        main.frames(2);
        AnimGraphInstance sword = overlay("sword", in(0.2f).withBlendOut(0.2f, ""));
        main.inst.beginLinkChanges();
        main.inst.linkLayers(sword);
        main.inst.linkLayers(null);
        main.inst.endLinkChanges();
        LinkedAnimLayerNode site =
                (LinkedAnimLayerNode) main.graph.debugNodes(main.call.id()).getFirst();
        assertFalse(site.hasPendingBlend(main.inst));
        assertEquals(0f, main.frame().tx(ROOT), 0f);
        assertFalse(main.blending());
    }

    @Test
    void aSwitchIsDeliveredAtTheCallSitesNextUpdate() {
        Main main = main(IRLayerBlend.NONE);
        main.frames(2);
        main.inst.linkLayers(overlay("sword", in(0.2f)));
        LinkedAnimLayerNode site =
                (LinkedAnimLayerNode) main.graph.debugNodes(main.call.id()).getFirst();
        assertTrue(site.hasPendingBlend(main.inst));
        assertEquals(0, ((InertializationNode) main.node).pendingRequests(main.inst), "not before the update");
        main.inst.update(DT);
        assertFalse(site.hasPendingBlend(main.inst));
        assertEquals(1, ((InertializationNode) main.node).pendingRequests(main.inst));
    }

    @Test
    void aLaterSwitchAskingForNothingReplacesOneNotYetDelivered() {
        Main main = main(IRLayerBlend.NONE);
        main.frames(2);
        main.inst.linkLayers(overlay("sword", in(0.2f)));
        LinkedAnimLayerNode site =
                (LinkedAnimLayerNode) main.graph.debugNodes(main.call.id()).getFirst();
        assertTrue(site.hasPendingBlend(main.inst));
        main.inst.linkLayers(overlay("bow", IRLayerBlend.NONE));
        assertFalse(site.hasPendingBlend(main.inst), "the sword's fade-in went with the sword");
        assertEquals(20f, main.frame().tx(ROOT), 0f, "a cut to the bow");
        assertFalse(main.blending());
    }

    // ================================================================== where the request goes

    @Test
    void withNoNodeAfterTheCallTheSwitchCutsAndSaysSoOnce() {
        String key = "layer-switch-test-" + UUID.randomUUID();
        Main main = new Main(null, IRLayerBlend.NONE);
        main.inst.setLinkKey(key);
        main.frames(2);
        main.inst.linkLayers(overlay("sword", in(0.2f)));
        assertEquals(10f, main.frame().tx(ROOT), 0f);
        assertTrue(WarnOnce.said(LinkedAnimLayerNode.unansweredKey(key, "UpperBody")));
    }

    @Test
    void aBlendTimeOfZeroWithNoNodeIsNotWarnedAbout() {
        String key = "layer-switch-test-" + UUID.randomUUID();
        Main main = new Main(null, IRLayerBlend.NONE);
        main.inst.setLinkKey(key);
        main.frames(2);
        main.inst.linkLayers(overlay("sword", in(0f)));
        assertEquals(10f, main.frame().tx(ROOT), 0f);
        assertFalse(WarnOnce.said(LinkedAnimLayerNode.unansweredKey(key, "UpperBody")));
    }

    @Test
    void deadBlendingAnswersTheSameRequest() {
        Main main = new Main(NodeTypeIds.DEAD_BLENDING, IRLayerBlend.NONE);
        main.frames(2);
        main.inst.linkLayers(overlay("sword", in(0.2f)));
        float x = main.frame().tx(ROOT);
        assertTrue(x > 0f && x < 10f, "fading: " + x);
        assertTrue(main.blending());
        assertEquals(0.2f, ((DeadBlendingNode) main.node).duration(main.inst), EPS);
    }

    /** {@code Linked(UpperBody) → Save Cached Pose(C)}, read by {@code readers} Use Cached Pose nodes each feeding a node. */
    private static Object[] cached(int readers) {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode call = g.add(NodeTypeIds.LINKED_ANIM_LAYER, opts("layer", "UpperBody"));
        IRNode save = g.add(NodeTypeIds.SAVE_CACHED_POSE, opts("name", "C"));
        g.wire(call, "pose", save, "pose");
        IRNode[] nodes = new IRNode[readers];
        for (int i = 0; i < readers; i++) {
            IRNode use = g.add(NodeTypeIds.USE_CACHED_POSE, opts("name", "C"));
            nodes[i] = g.add(NodeTypeIds.INERTIALIZATION);
            g.wire(use, "pose", nodes[i], "source");
        }
        if (readers == 1) {
            g.wire(nodes[0], "pose", out, "result");
        } else {
            IRNode blend = g.add(NodeTypeIds.BLEND, opts("pin.alpha", 0.5f));
            g.wire(nodes[0], "pose", blend, "a");
            g.wire(nodes[1], "pose", blend, "b");
            g.wire(blend, "pose", out, "result");
        }
        g.layer("UpperBody", body("own"));
        CompiledAnimGraph graph = compileOk(g.build());
        AnimGraphInstance inst =
                AnimGraphBinding.bind(graph, SKELETON, resolver(CLIPS)).newInstance();
        InertializationNode[] compiled = new InertializationNode[readers];
        for (int i = 0; i < readers; i++) {
            compiled[i] = (InertializationNode) graph.debugNodes(nodes[i].id()).getFirst();
        }
        return new Object[] {inst, compiled};
    }

    private static LocalPose frame(AnimGraphInstance inst) {
        inst.update(DT);
        LocalPose pose = new LocalPose(3);
        inst.evaluate(pose);
        return pose;
    }

    @Test
    void aRequestGoesThroughAPoseCache() {
        Object[] built = cached(1);
        AnimGraphInstance inst = (AnimGraphInstance) built[0];
        InertializationNode node = ((InertializationNode[]) built[1])[0];
        for (int i = 0; i < 3; i++) {
            frame(inst);
        }
        inst.linkLayers(overlay("sword", in(0.2f)));
        assertEquals((float) (10 - 10 * f(DT / 0.2)), frame(inst).tx(ROOT), EPS);
        assertTrue(node.isBlending(inst));
    }

    @Test
    void aCacheReadInTwoPlacesSendsToTheNearestNodeOfEach() {
        Object[] built = cached(2);
        AnimGraphInstance inst = (AnimGraphInstance) built[0];
        InertializationNode[] nodes = (InertializationNode[]) built[1];
        for (int i = 0; i < 3; i++) {
            frame(inst);
        }
        inst.linkLayers(overlay("sword", in(0.2f)));
        frame(inst);
        assertTrue(nodes[0].isBlending(inst));
        assertTrue(nodes[1].isBlending(inst));
    }

    @Test
    void aCallInsideALinkedLayerHandsItsRequestToTheCallersNode() {
        // main: Linked(Outer) → Inertialization → Output. The overlay implements Outer as Linked(UpperBody) → Output,
        // so its UpperBody call site sits in a layer root with nothing after it in its own graph
        GB outerHost = new GB(IRGraph.ANIMGRAPH);
        IRNode out = outerHost.add(NodeTypeIds.OUTPUT_POSE);
        IRNode call = outerHost.add(NodeTypeIds.LINKED_ANIM_LAYER, opts("layer", "Outer"));
        IRNode node = outerHost.add(NodeTypeIds.INERTIALIZATION);
        outerHost.wire(call, "pose", node, "source");
        outerHost.wire(node, "pose", out, "result");
        outerHost.layer("Outer", body("own"));
        CompiledAnimGraph hostGraph = compileOk(outerHost.build());
        AnimGraphInstance host =
                AnimGraphBinding.bind(hostGraph, SKELETON, resolver(CLIPS)).newInstance();
        InertializationNode hostNode =
                (InertializationNode) hostGraph.debugNodes(node.id()).getFirst();

        GB middle = new GB(IRGraph.ANIMGRAPH);
        middle.add(NodeTypeIds.OUTPUT_POSE);
        GB outerBody = new GB(IRGraph.LAYER);
        IRNode bodyOut = outerBody.add(NodeTypeIds.OUTPUT_POSE);
        IRNode inner = outerBody.add(NodeTypeIds.LINKED_ANIM_LAYER, opts("layer", "UpperBody"));
        outerBody.wire(inner, "pose", bodyOut, "result");
        middle.layer("Outer", outerBody.build());
        middle.layer("UpperBody", body("mid"));
        CompiledAnimGraph middleGraph = compileOk(middle.build());
        AnimGraphInstance middleInst =
                AnimGraphBinding.bind(middleGraph, SKELETON, resolver(CLIPS)).newInstance();

        for (AnimNode site : middleGraph.debugNodes(inner.id())) {
            assertTrue(((LinkedAnimLayerNode) site).requestTargets().isEmpty(), "nothing after it in its own graph");
        }
        assertEquals(1, host.linkLayers(middleInst));
        for (int i = 0; i < 6; i++) {
            frame(host);
        }
        assertEquals(5f, frame(host).tx(ROOT), 0f);
        assertFalse(hostNode.isBlending(host));

        middleInst.linkLayers(overlay("sword", in(0.2f)));
        assertEquals((float) (10 - 5 * f(DT / 0.2)), frame(host).tx(ROOT), EPS);
        assertTrue(hostNode.isBlending(host));
    }
}
