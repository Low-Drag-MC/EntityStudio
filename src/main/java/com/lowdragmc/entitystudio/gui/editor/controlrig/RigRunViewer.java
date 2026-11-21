package com.lowdragmc.entitystudio.gui.editor.controlrig;

import com.lowdragmc.entitystudio.core.controlrig.RigDebugger;

/**
 * What a pane that shows a rig's run needs of whoever it is in: the run, the rig's graphs as they are drawn, and a
 * way to bring one of their nodes into view. The rig editor is one; so is the view that shows a rig something else
 * is running ({@link RigRunView}).
 */
public interface RigRunViewer {

    /** The rig's run, watched. */
    RigDebugSession debug();

    /** The rig's graphs as they are drawn. */
    ControlRigDocument document();

    /** Brings a node of the rig as it runs into view, where it is drawn; nothing for one that is drawn nowhere. */
    void reveal(RigDebugger.Node node);
}
