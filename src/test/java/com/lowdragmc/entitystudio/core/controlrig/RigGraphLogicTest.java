package com.lowdragmc.entitystudio.core.controlrig;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.RigCompiler;
import com.lowdragmc.entitystudio.core.rigvm.RigSpace;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.RigVmDebug;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraphBuilder;
import com.lowdragmc.entitystudio.core.rigvm.units.RigArrayUnits;
import java.lang.management.ManagementFactory;
import java.util.List;
import org.joml.Vector3f;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * A rig whose logic is a graph: that the graph's nodes read and write the rig's elements as a logic written in Java
 * would, through the same rig, with its events, its variables and its failures.
 *
 * <p>What the executor does with a graph is {@code RigVmTest}'s; what the hierarchy does with what is written to it
 * is {@code RigHierarchyTest}'s. Here it is the joining of the two.
 */
class RigGraphLogicTest {

    private static final float EPS = 1e-5f;

    private static Trs move(float x, float y, float z) {
        Trs t = new Trs();
        t.translation.set(x, y, z);
        return t;
    }

    /** root, with an arm of three bones each one unit along x from the last, and a control. */
    private static ControlRigDefinition.Builder arm() {
        return ControlRigDefinition.builder().hierarchy(h -> {
            var root = h.addBone("root", null, move(0f, 1f, 0f));
            var upper = h.addBone("upper", root, move(1f, 0f, 0f));
            var lower = h.addBone("lower", upper, move(1f, 0f, 0f));
            h.addBone("hand", lower, move(1f, 0f, 0f));
            h.addCurve("Reach", 0f);
        });
    }

    private static Vector3f global(ControlRig rig, String bone) {
        RigHierarchy h = rig.hierarchy();
        return new Vector3f(h.getGlobalTransform(h.findBone(bone), new Trs()).translation);
    }

    private static ControlRig rig(ControlRigDefinition definition) {
        assertEquals(List.of(), definition.graphMessages(), "the graph compiled clean");
        return new ControlRig(definition);
    }

    @Test
    void aGraphReadsAnElementAndWritesAnotherEveryFrame() {
        RigGraphBuilder g = new RigGraphBuilder();
        // the hand goes to wherever the root is, raised by the Lift variable
        var root = g.unit("hierarchy.get_transform").set("item", RigElementKey.bone("root"));
        var parts = g.unit("math.transform.break").in("transform", root.out("transform"));
        var up = g.unit("math.vector.make").in("y", g.getVariable("Lift").out("value"));
        var raised = g.unit("math.vector.add").in("a", parts.out("translation")).in("b", up.out("result"));
        var target = g.unit("math.transform.make")
                .in("translation", raised.out("result"))
                .in("rotation", parts.out("rotation"));
        g.event(RigEvents.FORWARDS_SOLVE)
                .then(g.unit("hierarchy.set_transform")
                        .set("item", RigElementKey.bone("hand"))
                        .in("transform", target.out("result")));
        ControlRig rig = rig(arm().variables(v -> v.input("Lift", RigType.FLOAT, 2f))
                .graph(g.build())
                .build());
        rig.evaluate();
        assertEquals(new Vector3f(0f, 3f, 0f), global(rig, "hand"));
        rig.variables().setFloat(rig.variables().index("Lift"), 5f);
        rig.evaluate();
        assertEquals(new Vector3f(0f, 6f, 0f), global(rig, "hand"), "the variable is read each frame");
        assertEquals(new Vector3f(2f, 1f, 0f), global(rig, "lower"), "and nothing else moved");
        assertTrue(rig.logic() instanceof RigGraphLogic);
    }

    @Test
    void aConstructionMakesElementsTheSolveThenUses() {
        RigGraphBuilder g = new RigGraphBuilder();
        // a null at the hand's place when the rig is made, hung under the root
        var hand = g.unit("hierarchy.get_transform")
                .set("item", RigElementKey.bone("hand"))
                .set("initial", true);
        var spawn = g.unit("hierarchy.spawn_null")
                .set("name", "goal")
                .set("parent", RigElementKey.bone("root"))
                .set("space", RigSpace.GLOBAL)
                .in("transform", hand.out("transform"));
        g.event(RigEvents.CONSTRUCTION).then(spawn);
        // and every frame the arm's chain reaches for that null, wherever the root has carried it
        var chain = g.unit("hierarchy.get_chain")
                .set("first", RigElementKey.bone("upper"))
                .set("last", RigElementKey.bone("hand"));
        var goal = g.unit("hierarchy.get_transform").set("item", RigElementKey.nul("goal"));
        g.event(RigEvents.FORWARDS_SOLVE)
                .then(g.unit("ik.fabrik")
                        .in("items", chain.out("items"))
                        .in("effector", goal.out("transform"))
                        .set("maxIterations", 40));
        ControlRig rig = rig(arm().graph(g.build()).build());
        rig.evaluate();
        RigHierarchy h = rig.hierarchy();
        assertNotNull(h.findNull("goal"));
        assertEquals(new Vector3f(3f, 1f, 0f), global(rig, "hand"), "the goal is where the hand already was");

        // the arm is bent straight up at the shoulder, as a pose coming in might have it: the null, under the root,
        // stays where it is, and the solve brings the hand back to it
        Trs bent = move(1f, 0f, 0f);
        bent.rotation.rotationZ((float) Math.toRadians(90));
        h.setLocalTransform(h.findBone("upper"), bent, true);
        assertEquals(0f, global(rig, "hand").distance(new Vector3f(1f, 3f, 0f)), 1e-4f, "bent away");
        rig.evaluate();
        Vector3f goalAt = new Vector3f(h.getGlobalTransform(h.findNull("goal"), new Trs()).translation);
        assertEquals(0f, goalAt.distance(new Vector3f(3f, 1f, 0f)), 1e-4f);
        assertEquals(0f, global(rig, "hand").distance(goalAt), 0.02f, "the hand reached it");
    }

    @Test
    void aGraphLoopsOverTheElementsOfAChain() {
        RigGraphBuilder g = new RigGraphBuilder();
        var chain = g.unit("hierarchy.get_chain")
                .set("first", RigElementKey.bone("upper"))
                .set("last", RigElementKey.bone("hand"));
        var each = g.forEach(RigElementKey.TYPE).in("array", chain.out("items"));
        // each bone of the arm is lifted by its place in the chain, where it is, what hangs under it left alone
        var at = g.unit("hierarchy.get_transform").in("item", each.out("element"));
        var parts = g.unit("math.transform.break").in("transform", at.out("transform"));
        var lift = g.unit("math.vector.make")
                .in(
                        "y",
                        g.unit("math.int.to_float")
                                .in("value", each.out("index"))
                                .out("result"));
        var moved = g.unit("math.vector.add").in("a", parts.out("translation")).in("b", lift.out("result"));
        var to = g.unit("math.transform.make").in("translation", moved.out("result"));
        g.event(RigEvents.FORWARDS_SOLVE).then(each);
        each.on(
                "body",
                g.unit("hierarchy.set_transform")
                        .in("item", each.out("element"))
                        .in("transform", to.out("result"))
                        .set("propagateToChildren", false));
        var count = g.unit(RigArrayUnits.NUM, RigElementKey.TYPE).in("array", chain.out("items"));
        each.on("completed", g.setVariable("Bones").in("value", count.out("result")));
        ControlRig rig = rig(arm().variables(v -> v.output("Bones", RigType.INT))
                .graph(g.build())
                .build());
        rig.evaluate();
        assertEquals(3, rig.variables().getInt(rig.variables().index("Bones")));
        assertEquals(new Vector3f(1f, 1f, 0f), global(rig, "upper"));
        assertEquals(new Vector3f(2f, 2f, 0f), global(rig, "lower"));
        assertEquals(new Vector3f(3f, 3f, 0f), global(rig, "hand"));
    }

    @Test
    void curvesAndControlsAreTheGraphsToReadAndSet() {
        RigGraphBuilder g = new RigGraphBuilder();
        var reach = g.unit("hierarchy.get_curve_value").set("curve", "Reach");
        var doubled = g.unit("math.float.multiply").in("a", reach.out("value")).set("b", 2f);
        var result = g.ifElse(RigType.FLOAT)
                .in("condition", reach.out("valid"))
                .in("true", doubled.out("result"))
                .set("false", -1f);
        g.event(RigEvents.FORWARDS_SOLVE)
                .then(g.unit("control.set_float").set("control", "dial").in("value", result.out("result")))
                .then(g.unit("hierarchy.set_curve_value").set("curve", "Reach").in("value", result.out("result")));
        ControlRig rig = rig(arm().hierarchy(h -> h.addControl(
                        "dial",
                        null,
                        new com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlSettings(
                                com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType.FLOAT),
                        null,
                        null,
                        null))
                .graph(g.build())
                .build());
        rig.constructIfRequired();
        RigHierarchy h = rig.hierarchy();
        // a host does this each frame: the curves start with no value, and the animation's are written in
        h.unsetCurveValues();
        rig.evaluate();
        assertEquals(-1f, rig.getControlFloat("dial", 0f), EPS, "with no value the graph takes the other side");
        h.unsetCurveValues();
        h.setCurveValue(h.findCurve("Reach"), 0.75f);
        rig.evaluate();
        assertEquals(1.5f, rig.getControlFloat("dial", 0f), EPS);
        assertEquals(1.5f, h.getCurveValue(h.findCurve("Reach")), EPS);
    }

    @Test
    void anEventOfTheGraphsOwnNamingIsTheRigsToRun() {
        RigGraphBuilder g = new RigGraphBuilder();
        g.event("Recoil")
                .then(g.setVariable("Hits")
                        .in(
                                "value",
                                g.unit("math.int.add")
                                        .in("a", g.getVariable("Hits").out("value"))
                                        .set("b", 1)
                                        .out("result")));
        ControlRigDefinition definition = arm().variables(v -> v.output("Hits", RigType.INT))
                .graph(g.build())
                .build();
        assertEquals(List.of("Recoil"), definition.userEvents(), "declared from the graph, for an editor to offer");
        ControlRig rig = rig(definition);
        rig.evaluate();
        assertEquals(0, rig.variables().getInt(0), "no forwards solve in this graph, and the queue's does nothing");
        assertTrue(rig.execute("Recoil"));
        assertTrue(rig.execute("Recoil"));
        assertEquals(2, rig.variables().getInt(0));
        assertFalse(rig.execute("Nothing"));
    }

    @Test
    void aGraphThatDidNotCompileStopsTheRigAndSaysWhy() {
        RigGraphBuilder g = new RigGraphBuilder();
        var missing = g.getVariable("Missing");
        g.event(RigEvents.FORWARDS_SOLVE).then(g.unit("hierarchy.set_transform").in("transform", missing.out("value")));
        ControlRigDefinition definition = arm().graph(g.build()).build();
        assertNull(definition.program());
        List<RigCompiler.Message> errors = definition.graphMessages();
        assertEquals(missing.id(), errors.get(0).node(), "said at the node that names the variable");
        ControlRig rig = new ControlRig(definition);
        rig.evaluate();
        assertTrue(rig.hasFailed());
        assertEquals(1, rig.context().messages().size());
        assertTrue(
                rig.context().messages().get(0).text().contains("Missing"),
                rig.context().messages().toString());
        assertEquals(new Vector3f(3f, 1f, 0f), global(rig, "hand"), "and its elements are as they were");
    }

    @Test
    void aLoopThatWouldNotEndStopsTheRigNamingTheNode() {
        RigGraphBuilder g = new RigGraphBuilder();
        // a loop with no end in sight: the executor stops it, and the rig stops with it
        var loop = g.forLoop().set("count", 10_000_000);
        g.event(RigEvents.FORWARDS_SOLVE).then(loop);
        loop.on("body", g.setVariable("Turns").in("value", loop.out("index")));
        ControlRig rig = rig(arm().variables(v -> v.output("Turns", RigType.INT))
                .graph(g.build())
                .build());
        rig.evaluate();
        assertTrue(rig.hasFailed());
        String said = rig.context().messages().get(0).text();
        assertTrue(said.contains("node " + loop.id()), said);
        rig.evaluate();
        assertEquals(1, rig.context().messages().size(), "said once, and not run again");
    }

    @Test
    void aNamedElementThatIsNotThereIsSaidOnceAndTheRestGoesOn() {
        RigGraphBuilder g = new RigGraphBuilder();
        var hand = g.unit("hierarchy.get_transform").set("item", RigElementKey.bone("hand"));
        g.event(RigEvents.FORWARDS_SOLVE)
                .then(g.unit("hierarchy.set_transform")
                        .set("item", RigElementKey.bone("tail"))
                        .in("transform", hand.out("transform")))
                .then(g.setVariable("Done").set("value", true));
        ControlRig rig = rig(arm().variables(v -> v.output("Done", RigType.BOOL))
                .graph(g.build())
                .build());
        for (int i = 0; i < 3; i++) {
            rig.evaluate();
        }
        assertFalse(rig.hasFailed());
        assertTrue(rig.variables().getBool(0));
        assertEquals(1, rig.context().messages().size());
        assertTrue(rig.context().messages().get(0).text().contains("Bone(tail)"));
    }

    @Test
    void steppingStopsTheRigWhereItIsToldAndTheRestOfTheFrameWithIt() {
        RigGraphBuilder g = new RigGraphBuilder();
        var first = g.unit("hierarchy.set_transform")
                .set("item", RigElementKey.bone("upper"))
                .set("space", RigSpace.LOCAL)
                .set("transform", "0, 5, 0, 0, 0, 0, 1, 1, 1, 1");
        var second = g.unit("hierarchy.set_transform")
                .set("item", RigElementKey.bone("lower"))
                .set("space", RigSpace.LOCAL)
                .set("transform", "0, 7, 0, 0, 0, 0, 1, 1, 1, 1");
        g.event(RigEvents.FORWARDS_SOLVE).then(first).then(second);
        g.event(RigEvents.POST_FORWARDS_SOLVE).then(g.setVariable("After").set("value", true));
        ControlRig rig = rig(arm().variables(v -> v.output("After", RigType.BOOL))
                .graph(g.build())
                .build());
        RigGraphLogic logic = (RigGraphLogic) rig.logic();
        rig.constructIfRequired();
        logic = (RigGraphLogic) rig.logic();
        RigVmDebug debug = new RigVmDebug(logic.program());
        // stopped after the first of the two has run
        for (int pc = 0; pc < logic.program().instructionCount(); pc++) {
            if (logic.program().instructionNode(pc) == first.id()
                    && logic.program().instructionLabel(pc).equals("hierarchy.set_transform")) {
                debug.haltAfter = pc;
            }
        }
        assertTrue(debug.haltAfter >= 0);
        logic.setDebug(debug);
        RigHierarchy h = rig.hierarchy();
        for (int frame = 0; frame < 2; frame++) {
            rig.evaluate();
            assertTrue(logic.isHalted(), "frame " + frame);
            assertEquals(5f, h.getLocalTransform(h.findBone("upper"), new Trs()).translation.y, EPS);
            assertEquals(0f, h.getLocalTransform(h.findBone("lower"), new Trs()).translation.y, EPS, "not reached");
            assertFalse(rig.variables().getBool(0), "nor the event after it");
        }
        // let go, it runs to the end again
        debug.haltAfter = -1;
        rig.evaluate();
        assertFalse(logic.isHalted());
        assertEquals(7f, h.getLocalTransform(h.findBone("lower"), new Trs()).translation.y, EPS);
        assertTrue(rig.variables().getBool(0));
        assertTrue(debug.visits[0] > 0, "and its instructions were counted");
    }

    @Test
    void aFrameOfAGraphRigAllocatesNothing() {
        RigGraphBuilder g = new RigGraphBuilder();
        var chain = g.unit("hierarchy.get_chain")
                .set("first", RigElementKey.bone("upper"))
                .set("last", RigElementKey.bone("hand"));
        var root = g.unit("hierarchy.get_transform").set("item", RigElementKey.bone("root"));
        var parts = g.unit("math.transform.break").in("transform", root.out("transform"));
        var reach = g.unit("math.vector.make")
                .set("x", 1.5f)
                .in("y", g.getVariable("Lift").out("value"));
        var goal = g.unit("math.transform.make")
                .in(
                        "translation",
                        g.unit("math.vector.add")
                                .in("a", parts.out("translation"))
                                .in("b", reach.out("result"))
                                .out("result"));
        var each = g.forEach(RigElementKey.TYPE).in("array", chain.out("items"));
        g.event(RigEvents.FORWARDS_SOLVE)
                .then(g.unit("ik.fabrik").in("items", chain.out("items")).in("effector", goal.out("result")))
                .then(each);
        each.on(
                "body",
                g.unit("hierarchy.set_curve_value")
                        .set("curve", "Reach")
                        .in(
                                "value",
                                g.unit("math.int.to_float")
                                        .in("value", each.out("index"))
                                        .out("result")));
        ControlRig rig = rig(arm().variables(v -> v.input("Lift", RigType.FLOAT, 1f))
                .graph(g.build())
                .build());
        var threads = ManagementFactory.getThreadMXBean();
        Assumptions.assumeTrue(threads instanceof com.sun.management.ThreadMXBean);
        var bean = (com.sun.management.ThreadMXBean) threads;
        Assumptions.assumeTrue(bean.isThreadAllocatedMemorySupported());
        RigHierarchy h = rig.hierarchy();
        for (int i = 0; i < 20; i++) {
            h.resetPoseToInitial(com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementType.BONE.mask);
            rig.evaluate();
        }
        long id = Thread.currentThread().getId();
        long before = bean.getThreadAllocatedBytes(id);
        for (int i = 0; i < 2000; i++) {
            h.resetPoseToInitial(com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementType.BONE.mask);
            rig.variables().setFloat(0, 1f + (i % 7) * 0.1f);
            rig.evaluate();
        }
        long allocated = bean.getThreadAllocatedBytes(id) - before;
        assertFalse(rig.hasFailed());
        // the last frame's Lift is 1 + (1999 % 7) / 10, over the root's height of one
        assertEquals(0f, global(rig, "hand").distance(new Vector3f(1.5f, 2.4f, 0f)), 0.02f, "it was solving");
        assertTrue(allocated < 4_000, "allocated " + allocated + " bytes over 2000 frames");
    }
}
