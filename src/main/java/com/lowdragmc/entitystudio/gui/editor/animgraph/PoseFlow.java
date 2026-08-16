package com.lowdragmc.entitystudio.gui.editor.animgraph;

/**
 * Marker type behind the {@code POSE} wire {@link com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle}.
 * Never instantiated — pose values exist only in the compiled runtime (core LocalPose), not in
 * the edit-time graph; the wire type exists purely for connection validation and styling.
 */
public final class PoseFlow {
    private PoseFlow() {
    }
}
