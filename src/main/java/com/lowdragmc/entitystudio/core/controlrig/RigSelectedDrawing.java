package com.lowdragmc.entitystudio.core.controlrig;

/**
 * A node's state that can draw what the node did on its last run, for a tool to show while that node is the one
 * being looked at: a rig editor draws it while the node is selected. Drawn in the rig's space, after the run; what a
 * node draws for everybody every frame is the rig's own drawing ({@link RigContext#draw}), not this.
 */
public interface RigSelectedDrawing {

    /** Draws what the node did on its last run. Nothing before it has run. */
    void drawSelected(RigDrawInterface draw);
}
