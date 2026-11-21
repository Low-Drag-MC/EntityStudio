package com.lowdragmc.entitystudio.core.controlrig;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.controlrig.locomotion.RigLocomotor;
import com.lowdragmc.entitystudio.core.rigvm.RigProgram;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraphBuilder;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * A rig that runs a graph says which graph ({@link ControlRigDefinition#graph}), and the graph can be had back as an
 * asset ({@link ControlRigAsset#of}): what a debugger opens to show a rig written in Java on its graph. Whether the rig
 * it is shown on runs that graph is told by its steps ({@link RigProgram#sameStepsAs}).
 */
class RigGraphOfARigTest {

    private static RigGraphBuilder sums(float b) {
        RigGraphBuilder g = new RigGraphBuilder();
        var add = g.unit("math.float.add")
                .in("a", g.getVariable("In").out("value"))
                .set("b", b);
        g.event(RigEvents.FORWARDS_SOLVE).then(g.setVariable("Out").in("value", add.out("result")));
        return g;
    }

    private static ControlRigDefinition rig(RigGraphBuilder g) {
        ControlRigDefinition definition = ControlRigDefinition.builder()
                .variables(v -> v.input("In", RigType.FLOAT, 1f).output("Out", RigType.FLOAT))
                .graph(g.build())
                .build();
        assertEquals(List.of(), definition.graphMessages());
        return definition;
    }

    @Test
    void aRigThatRunsAGraphIsHadBackAsTheAssetItWouldBeSavedAs() {
        ControlRigDefinition definition = rig(sums(1f));
        assertNotNull(definition.graph());
        ControlRigAsset asset = ControlRigAsset.of(definition);
        assertNotNull(asset);
        assertEquals(definition.variables().variables(), asset.variables());
        ControlRigDefinition again = asset.define();
        assertTrue(again.program().sameStepsAs(definition.program()), "compiled again, it is the same steps");

        // and it runs as the rig it came from
        ControlRig first = new ControlRig(definition);
        ControlRig second = new ControlRig(again);
        first.evaluate();
        second.evaluate();
        int out = first.variables().index("Out");
        assertEquals(first.variables().getFloat(out), second.variables().getFloat(out));
        // a rig made otherwise has the same graph: its elements are its own and changing them changes nothing of it
        assertSame(
                definition.graph(),
                definition.withHierarchy(definition.hierarchy()).graph());
    }

    @Test
    void anotherGraphIsOtherSteps() {
        RigProgram one = rig(sums(1f)).program();
        RigProgram other = rig(sums(2f)).program();
        // a typed number is a constant, not a step: the same steps, which is what a debugger names nodes by
        assertTrue(one.sameStepsAs(other));
        RigGraphBuilder longer = sums(1f);
        longer.event(RigEvents.CONSTRUCTION).then(longer.unit("debug.report").set("text", "built"));
        assertFalse(one.sameStepsAs(rig(longer).program()));
        assertTrue(one.sameStepsAs(one));
    }

    @Test
    void aRigWrittenInJavaHasNoGraphToShow() {
        ControlRigDefinition java = ControlRigDefinition.builder().build();
        assertNull(java.graph());
        assertNull(ControlRigAsset.of(java));
    }

    /** A bundle of settings has no text of its own: it is shown as nothing, not as what Java calls the object. */
    @Test
    void aValueWithNoTextOfItsOwnIsNotShownAsAJavaObject() {
        assertNull(RigDebugger.describe(RigLocomotor.MovementSettings.TYPE, new RigLocomotor.MovementSettings()));
        assertEquals("1.5", RigDebugger.describe(RigType.FLOAT, 1.5f));
        assertEquals("true", RigDebugger.describe(RigType.BOOL, true));
    }
}
