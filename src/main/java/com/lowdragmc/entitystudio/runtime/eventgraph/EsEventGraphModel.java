package com.lowdragmc.entitystudio.runtime.eventgraph;

import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.Graph;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import com.lowdragmc.kilagraph.graph.type.KGGraphModel;

/**
 * Connection rules for the Event Graph.
 *
 * <p><b>Extends {@link KGGraphModel}, not {@code CustomGraphModelImpl}.</b> KilaGraph's model is
 * where Int↔Float, {@code UNKNOWN}↔anything and anything→String are relaxed, and its nodes are
 * written expecting those. Subclassing the plain model instead would make KilaGraph's own nodes
 * <i>stricter</i> inside EntityStudio than in KilaGraph's editor — the same node refusing a wire
 * here that it accepts there, with nothing to explain why.
 *
 * <p>The wide-to-wide rule EntityStudio used to add here moved into {@code KGGraphModel} along
 * with the vector types themselves, so this class now exists only to close the blackboard.
 */
public class EsEventGraphModel extends KGGraphModel {

    public EsEventGraphModel(Graph graph) {
        super(graph);
    }

    /**
     * Empty, overriding {@link KGGraphModel}'s exec-flow entry.
     *
     * <p>KilaGraph offers {@code EXECUTION_FLOW} in the blackboard so a subgraph can declare exec
     * pins. The Event Graph declares no variables at all — the ABP table is the only source — so
     * offering the picker at all would be offering a second place to declare one.
     */
    @Override
    public java.util.List<TypeHandle> getVariableSupportTypes() {
        return java.util.List.of();
    }

    // canAssignTo is inherited unchanged. The wide-to-wide rule EntityStudio used to add here now
    // lives in KGGraphModel, because the vector types and the nodes that read them interchangeably
    // do too. Keeping a copy would also have kept its bug: the ES version asked
    // EsTypeHandles.varTypeOf, whose table is only populated as a side effect of typing a pin for a
    // variable of that width — so a blueprint with no Vector3 variable refused VEC4 -> VEC3 until
    // some unrelated graph in the same session happened to declare one.
}
