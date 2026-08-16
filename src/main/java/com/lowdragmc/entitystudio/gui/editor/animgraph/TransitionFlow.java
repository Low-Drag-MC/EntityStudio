package com.lowdragmc.entitystudio.gui.editor.animgraph;

/**
 * Marker type behind the TRANSITION wire {@link com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle}:
 * the state-to-state (and entry-to-state) connections of a state machine graph. Never carries
 * a value — transitions are structure; their rule/attrs live in the nested rule graph.
 */
public final class TransitionFlow {
    private TransitionFlow() {
    }
}
