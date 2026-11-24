package com.lowdragmc.entitystudio.gui.editor.example;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.RigDebugger;
import com.lowdragmc.entitystudio.core.controlrig.RigDrawInterface;
import com.lowdragmc.entitystudio.core.controlrig.RigSelectedDrawing;
import com.lowdragmc.entitystudio.core.controlrig.RigWorld;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.units.FullBodyIkBoneSetting;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraph;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * The Full Body IK arm's rig on its own, swept round its path as the world runs it: the elbow never bends past its
 * limits, the hand keeps up with the target, and the path is one where an elbow with no limit does fold backwards.
 */
class FullBodyIkArmExampleTest {

    private static final float FRAME = 1f / 60f;

    /** One sweep and a bit: the path's slowest part goes round once in {@code 2π / 0.55} seconds. */
    private static final int FRAMES = 60 * 14;

    private record Sweep(float leastElbow, float mostElbow, float worstReach, float meanReach) {}

    private static Sweep sweep(ControlRigDefinition definition) {
        ControlRig rig = new ControlRig(definition);
        rig.context().setWorld(RigWorld.NONE);
        rig.variables().setBool(rig.variables().index(FullBodyIkArmExample.SWEEP), true);
        RigHierarchy h = rig.hierarchy();
        float least = Float.MAX_VALUE;
        float most = -Float.MAX_VALUE;
        float worst = 0f;
        double sum = 0;
        for (int frame = 0; frame < FRAMES; frame++) {
            // as the component does before each frame: the bones back as made
            h.resetPoseToInitial(RigElementType.BONE.mask);
            rig.setDeltaTime(FRAME);
            rig.evaluate();
            assertFalse(rig.hasFailed(), "frame " + frame);
            float elbow = elbowDegrees(rig);
            least = Math.min(least, elbow);
            most = Math.max(most, elbow);
            Vector3f hand = global(h, RigElementKey.bone(FullBodyIkArmExample.HAND)).translation;
            Vector3f target = global(h, RigElementKey.control(FullBodyIkArmExample.TARGET)).translation;
            float miss = hand.distance(target);
            worst = Math.max(worst, miss);
            sum += miss;
        }
        return new Sweep(least, most, worst, (float) (sum / FRAMES));
    }

    private static Trs global(RigHierarchy h, RigElementKey key) {
        return h.getGlobalTransform(h.findTransform(key), new Trs());
    }

    /**
     * How far the elbow is turned about its own X axis from how it is made, in degrees: the lower bone's turn from its
     * initial local rotation, the right-hand way.
     */
    private static float elbowDegrees(ControlRig rig) {
        RigHierarchy h = rig.hierarchy();
        var lower = h.findBone(FullBodyIkArmExample.LOWER);
        Quaternionf now = h.getLocalTransform(lower, new Trs()).rotation;
        Quaternionf made = h.getInitialLocalTransform(lower, new Trs()).rotation;
        Quaternionf turn = new Quaternionf(made).conjugate().mul(now);
        if (turn.w < 0f) {
            turn.set(-turn.x, -turn.y, -turn.z, -turn.w);
        }
        return (float) Math.toDegrees(2.0 * Math.atan2(turn.x, turn.w));
    }

    @Test
    void theRigCompilesAndSaysNothing() {
        ControlRigDefinition definition = FullBodyIkArmExample.definition();
        assertEquals(List.of(), definition.graphMessages());
    }

    @Test
    void sweptRoundItsPathTheElbowStaysWithinItsLimitsAndTheHandKeepsUp() {
        Sweep limited = sweep(FullBodyIkArmExample.definition());
        assertTrue(limited.leastElbow() >= FullBodyIkArmExample.ELBOW_MIN - 0.5f, "least " + limited);
        assertTrue(limited.mostElbow() <= FullBodyIkArmExample.ELBOW_MAX + 0.5f, "most " + limited);
        // the path is all within reach: the hand is on the target every frame
        assertTrue(limited.worstReach() < 0.01f, "reach " + limited);
    }

    @Test
    void theTargetMovesOnEveryFrameWhileSweepingAndStaysWhereItIsPutOtherwise() {
        ControlRig rig = new ControlRig(FullBodyIkArmExample.definition());
        rig.context().setWorld(RigWorld.NONE);
        RigHierarchy h = rig.hierarchy();
        RigElementKey target = RigElementKey.control(FullBodyIkArmExample.TARGET);
        // off, as in the editor: where it was put, for a drag to move
        for (int frame = 0; frame < 30; frame++) {
            rig.setDeltaTime(FRAME);
            rig.evaluate();
            assertTrue(global(h, target).translation.distance(FullBodyIkArmExample.TARGET_START) < 1e-5f);
        }
        // on: a small step on every frame drawn, by the rig's own clock, and none waits for a game tick
        rig.variables().setBool(rig.variables().index(FullBodyIkArmExample.SWEEP), true);
        Vector3f last = null;
        for (int frame = 0; frame < 240; frame++) {
            rig.setDeltaTime(FRAME);
            rig.evaluate();
            Vector3f now = global(h, target).translation;
            if (last != null) {
                float step = now.distance(last);
                assertTrue(step > 1e-3f && step < 0.05f, "frame " + frame + " moved " + step);
            }
            last = now;
        }
    }

    /**
     * What the Full Body IK node draws while it is selected, as a rig editor asks for it: through the debugger watching
     * the rig, the node's state, after the frame it ran on.
     */
    private static float[] selectedDrawing(ControlRigDefinition definition) {
        ControlRig rig = new ControlRig(definition);
        rig.context().setWorld(RigWorld.NONE);
        RigDebugger debugger = new RigDebugger();
        debugger.attach(rig);
        rig.setDeltaTime(FRAME);
        rig.evaluate();
        debugger.sample();
        int id = -1;
        for (RigGraph.Node node : definition.graph().nodes()) {
            if (node.ref().equals("ik.full_body")) {
                id = node.id();
            }
        }
        RigDrawInterface draw = new RigDrawInterface();
        List<Object> states = new ArrayList<>();
        debugger.states(new RigDebugger.Node("", id), states::add);
        assertEquals(1, states.size());
        ((RigSelectedDrawing) states.get(0)).drawSelected(draw);
        int count = draw.instructionCount();
        assertTrue(count > 0, "the elbow's limits are drawn");
        int vertices = draw.firstVertex(count - 1) + draw.vertexCount(count - 1);
        return Arrays.copyOf(draw.vertices(), vertices * 3);
    }

    @Test
    void selectedItDrawsTheElbowsRangeAndAnotherMaxDrawsAnotherFan() {
        float[] made = selectedDrawing(FullBodyIkArmExample.definition());
        RigArray wider = FullBodyIkArmExample.boneSettings();
        wider.<FullBodyIkBoneSetting>get(0).maxX = 150f;
        float[] changed = selectedDrawing(FullBodyIkArmExample.definition(wider));
        assertFalse(Arrays.equals(made, changed), "the fan follows the most angle");
    }

    @Test
    void anElbowWithNoLimitFoldsBackwardsSomewhereOnThePath() {
        Sweep free = sweep(FullBodyIkArmExample.definition(new RigArray(FullBodyIkBoneSetting.TYPE)));
        // measured: down to about -113 degrees, past straight by eighty, as the target goes up behind the shoulder
        assertTrue(free.leastElbow() < FullBodyIkArmExample.ELBOW_MIN - 30f, "the free elbow " + free);
        assertTrue(free.worstReach() < 0.01f, "reach " + free);
    }
}
