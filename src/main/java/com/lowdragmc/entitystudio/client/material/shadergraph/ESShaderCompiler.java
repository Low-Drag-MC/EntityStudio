package com.lowdragmc.entitystudio.client.material.shadergraph;

import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph;
import com.lowdragmc.kilagraph.rendertype.compiler.GlslType;
import com.lowdragmc.kilagraph.rendertype.compiler.ShaderExpr;
import com.lowdragmc.kilagraph.rendertype.compiler.ShaderGraphCompiler;
import com.lowdragmc.kilagraph.rendertype.format.KGVertexElement;
import com.lowdragmc.kilagraph.rendertype.format.KGVertexElements;

/** Compiles a KilaGraph {@link RenderTypeGraph} for EntityStudio's mesh vertex factories (design doc 75). */
public final class ESShaderCompiler extends ShaderGraphCompiler {

    private static final String VERTEX_DATA = "es_vd";

    public static final String SCENE_COLOR = "ES_SceneColor";
    public static final String SCENE_DEPTH = "ES_SceneDepth";

    public ESShaderCompiler(RenderTypeGraph graph) {
        super(graph);
    }

    private boolean isAnyPreview() {
        return isPreview() || isEditorPreview();
    }

    @Override
    protected String vertexInputsBlock() {
        if (isAnyPreview()) {
            return super.vertexInputsBlock();
        }
        return "#moj_import <es:es_vertex.glsl>\n";
    }

    @Override
    protected String vertexPrologue() {
        if (isAnyPreview()) {
            return super.vertexPrologue();
        }
        return "    ESVertexData " + VERTEX_DATA + " = getESVertexData();\n";
    }

    @Override
    protected String attributeRef(KGVertexElement element) {
        if (isAnyPreview()) {
            return super.attributeRef(element);
        }
        if (element == KGVertexElements.POSITION) return VERTEX_DATA + ".Position";
        if (element == KGVertexElements.NORMAL) return VERTEX_DATA + ".Normal";
        if (element == KGVertexElements.COLOR) return VERTEX_DATA + ".Color";
        if (element == KGVertexElements.UV0) return VERTEX_DATA + ".UV0";
        if (element == KGVertexElements.UV1) return VERTEX_DATA + ".OverlayCoord";
        if (element == KGVertexElements.UV2) return VERTEX_DATA + ".LightCoord";
        return super.attributeRef(element);
    }

    @Override
    protected ShaderExpr objectToViewMatrix() {
        if (isAnyPreview()) {
            return super.objectToViewMatrix();
        }
        return new ShaderExpr(
                "(" + useBuiltinUniform("ModelViewMat", GlslType.MAT4) + " * "
                        + objectToWorldMatrix().code() + ")",
                GlslType.MAT4);
    }

    @Override
    protected ShaderExpr viewToObjectMatrix() {
        if (isAnyPreview()) {
            return super.viewToObjectMatrix();
        }
        return new ShaderExpr(
                "(" + worldToObjectMatrix().code() + " * "
                        + transformField("IModelViewMat", GlslType.MAT4).code() + ")",
                GlslType.MAT4);
    }

    private ShaderExpr objectToWorldMatrix() {
        return varyingInput(
                "es_o2w",
                GlslType.MAT4,
                () -> new ShaderExpr("es_objectToWorld()", GlslType.MAT4),
                new ShaderExpr("mat4(1.0)", GlslType.MAT4));
    }

    private ShaderExpr worldToObjectMatrix() {
        return varyingInput(
                "es_w2o",
                GlslType.MAT4,
                () -> new ShaderExpr("es_worldToObject()", GlslType.MAT4),
                new ShaderExpr("mat4(1.0)", GlslType.MAT4));
    }

    @Override
    protected ShaderExpr objectSpacePosition() {
        if (isAnyPreview()) {
            return super.objectSpacePosition();
        }
        return varyingInput(
                "es_objectPos",
                GlslType.VEC3,
                () -> new ShaderExpr(VERTEX_DATA + ".ObjectPosition", GlslType.VEC3),
                new ShaderExpr("vec3(0.0)", GlslType.VEC3));
    }

    @Override
    protected ShaderExpr objectSpaceNormal() {
        if (isAnyPreview()) {
            return super.objectSpaceNormal();
        }
        return varyingInput(
                "es_objectNormal",
                GlslType.VEC3,
                () -> new ShaderExpr(VERTEX_DATA + ".ObjectNormal", GlslType.VEC3),
                new ShaderExpr("vec3(0.0, 1.0, 0.0)", GlslType.VEC3));
    }

    @Override
    protected ShaderExpr viewSpaceNormal() {
        if (isAnyPreview()) {
            return super.viewSpaceNormal();
        }
        String mv = useBuiltinUniform("ModelViewMat", GlslType.MAT4);
        return new ShaderExpr(
                "normalize(mat3(" + mv + ") * " + worldSpaceNormal().code() + ")", GlslType.VEC3);
    }

    @Override
    protected String sceneColorSamplerName() {
        return isAnyPreview() ? super.sceneColorSamplerName() : SCENE_COLOR;
    }

    @Override
    protected String sceneDepthSamplerName() {
        return isAnyPreview() ? super.sceneDepthSamplerName() : SCENE_DEPTH;
    }
}
