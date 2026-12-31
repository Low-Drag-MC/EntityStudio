package com.lowdragmc.entitystudio.client.material.shadergraph;

import com.lowdragmc.kilagraph.rendertype.RenderTypeGraphTypes;
import com.lowdragmc.kilagraph.rendertype.compiler.GlslType;
import com.lowdragmc.kilagraph.rendertype.compiler.ShaderCompileContext;
import com.lowdragmc.kilagraph.rendertype.compiler.ShaderExpr;
import com.lowdragmc.kilagraph.rendertype.compiler.ShaderNode;
import com.lowdragmc.kilagraph.rendertype.compiler.StageAffinity;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;

/**
 * The way to push a vertex out, in object space, for a hull with no gaps ({@code es_hull.glsl}): the normal where the
 * surface is smooth, and at a hard edge one direction for all the faces that meet there, longer at a corner so that each
 * of them moves out by the same distance.
 */
@NodeAttribute(name = "es_hull_normal", group = "rendertype_input", graphTypes = ESShaderGraph.class)
public class HullNormalNode extends ShaderNode {

    @Override
    public StageAffinity stageAffinity() {
        return StageAffinity.VERTEX_ONLY;
    }

    @Override
    public void onDefinePorts(IPortDefinitionContext context) {
        context.addOutputPort("out", RenderTypeGraphTypes.VEC3);
    }

    @Override
    public void compile(ShaderCompileContext ctx) {
        String hull = ctx.isPreview() ? "normalize(vNormal)" : ctx.attributeRef(ESShaderCompiler.HULL_NORMAL);
        ctx.output("out", new ShaderExpr(hull, GlslType.VEC3));
    }

    @Override
    public String glslExample() {
        return """
                n = normalize(n1 + n2 + n3);
                out = n / min(dot(n, n1), dot(n, n2), dot(n, n3));""";
    }
}
