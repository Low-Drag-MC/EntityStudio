package com.lowdragmc.entitystudio.gui.editor.controlrig.graph;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.controlrig.units.ControlRigUnits;
import com.lowdragmc.entitystudio.core.rigvm.RigUnits;
import org.junit.jupiter.api.Test;

/**
 * The nodes a control dragged onto a graph is offered ({@link RigDropNodes}): for every kind of control there is,
 * they are nodes the library has, and they read the control as the kind of value it holds.
 */
class RigDropNodesTest {

    @Test
    void everyKindOfControlIsOfferedNodesTheLibraryHasForItsKindOfValue() {
        ControlRigUnits.ensureRegistered();
        for (RigControlType type : RigControlType.values()) {
            String value = RigDropNodes.valueOf(type);
            assertNotNull(RigUnits.get("control.get_" + value), type + ": no node control.get_" + value);
            if (!value.equals("transform")) {
                assertNotNull(RigUnits.get("control.set_" + value), type + ": no node control.set_" + value);
            }
        }
        // a control that keeps angles is read as angles: the nodes for a vector read a place
        assertEquals("rotator", RigDropNodes.valueOf(RigControlType.ROTATOR));
        assertEquals("vector", RigDropNodes.valueOf(RigControlType.POSITION));
        assertEquals("vector", RigDropNodes.valueOf(RigControlType.SCALE));
    }
}
