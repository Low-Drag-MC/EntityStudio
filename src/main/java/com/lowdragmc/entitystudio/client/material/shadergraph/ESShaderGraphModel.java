package com.lowdragmc.entitystudio.client.material.shadergraph;

import com.lowdragmc.kilagraph.rendertype.RenderTypeGraphModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.Graph;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModel;

/** A shader graph's model: KilaGraph's, with our own variables ({@link ESShaderVariable}). */
public class ESShaderGraphModel extends RenderTypeGraphModel {

    public ESShaderGraphModel(Graph graph) {
        super(graph);
    }

    @Override
    public Class<? extends VariableDeclarationModel> getVariableDeclarationModelType() {
        return ESShaderVariable.class;
    }
}
