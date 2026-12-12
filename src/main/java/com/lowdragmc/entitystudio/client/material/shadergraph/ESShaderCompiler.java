package com.lowdragmc.entitystudio.client.material.shadergraph;

import com.lowdragmc.entitystudio.core.material.MaterialParam;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph;
import com.lowdragmc.kilagraph.rendertype.compiler.CompiledShaderGraph;
import com.lowdragmc.kilagraph.rendertype.compiler.GlslType;
import com.lowdragmc.kilagraph.rendertype.compiler.ShaderExpr;
import com.lowdragmc.kilagraph.rendertype.compiler.ShaderGraphCompiler;
import com.lowdragmc.kilagraph.rendertype.format.KGVertexElement;
import com.lowdragmc.kilagraph.rendertype.format.KGVertexElements;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.IVariable;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * Compiles a shader graph over our vertex stages ({@code es_vertex.glsl}): a vertex is fetched the way the drawing
 * variant fetches it (rigid, skinned, deformed, one subject or a crowd), and the graph reads it from there (design
 * doc 77 §3.1). The editor's previews draw KilaGraph's own geometry and keep KilaGraph's inputs.
 */
public final class ESShaderCompiler extends ShaderGraphCompiler {

    private static final String VERTEX_DATA = "es_vd";

    public static final String SCENE_COLOR = "ES_SceneColor";
    public static final String SCENE_DEPTH = "ES_SceneDepth";

    /** The uniform a material's cutoff goes up through, as it does for every shader of ours. */
    public static final String ALPHA_CUTOFF = "AlphaCutoff";

    /** Where the generated fragment writes its colour, the line the cutoff test goes in front of. */
    static final String FRAGMENT_OUTPUT = "    fragColor = vec4(kg_baseColor, kg_alpha);\n";

    static final String FRAGMENT_OUTPUT_DECLARATION = "\nout vec4 fragColor;\n";

    /** The flat varying the fragment stage reads custom primitive data at (es_custom_data.glsl). */
    private static final String CUSTOM_DATA_ROW = "es_customDataRow";

    private static final String LANES = "xyzw";

    @Nullable
    private final ESShaderGraph shaderGraph;

    /** {@link ESShaderGraph#customPrimitiveDataTexels()}: the same count its shader declares, so the batch agrees. */
    private final int customDataTexels;

    public ESShaderCompiler(RenderTypeGraph graph) {
        super(graph);
        this.shaderGraph = graph instanceof ESShaderGraph esGraph ? esGraph : null;
        this.customDataTexels = shaderGraph == null ? 0 : shaderGraph.customPrimitiveDataTexels();
    }

    /**
     * A variable read from the drawn object's custom primitive data: its floats from where it says, and 0 for any past
     * the last, as Unreal reads one (doc 77 §9). The previews keep it a material field, so its value on the blackboard
     * is what they show.
     */
    @Nullable
    @Override
    protected ShaderExpr exposedVariable(IVariable variable, GlslType type) {
        if (isAnyPreview() || shaderGraph == null || !(variable instanceof ESShaderVariable shaderVariable)) {
            return null;
        }
        int index = shaderGraph.primitiveDataIndexOf(variable);
        if (index < 0) {
            return null;
        }
        GlslType declared = GlslType.of(shaderVariable.getDataTypeHandle());
        // what the program declares, never past the 36th
        int readable = Math.min(customDataTexels * 4, MaterialParam.CUSTOM_PRIMITIVE_DATA_FLOATS);
        if (index >= readable) {
            return new ShaderExpr(declared.glsl() + "(0.0)", declared);
        }
        String row = varyingInput(
                        CUSTOM_DATA_ROW,
                        GlslType.INT,
                        () -> new ShaderExpr("es_customRow()", GlslType.INT),
                        new ShaderExpr("0", GlslType.INT))
                .code();
        int count = declared.components();
        String[] floats = new String[count];
        int firstTexel = index / 4;
        boolean oneTexel = (index + count - 1) / 4 == firstTexel && index + count <= readable;
        if (oneTexel) {
            StringBuilder lanes = new StringBuilder();
            for (int i = 0; i < count; i++) {
                lanes.append(LANES.charAt((index + i) % 4));
            }
            return new ShaderExpr("es_customData(" + row + ", " + firstTexel + ")." + lanes, declared);
        }
        for (int i = 0; i < count; i++) {
            int at = index + i;
            floats[i] = at < readable ? "es_customData(" + row + ", " + at / 4 + ")." + LANES.charAt(at % 4) : "0.0";
        }
        return new ShaderExpr(declared.glsl() + "(" + String.join(", ", floats) + ")", declared);
    }

    private boolean isAnyPreview() {
        return isPreview() || isEditorPreview();
    }

    /**
     * The graph's GLSL, with a material's cutoff: a pixel below it is discarded, as in every shader of ours, so a
     * material's Blend and Cutoff mean the same on a graph (doc 77 §3.1).
     *
     * @throws IllegalStateException when the fragment KilaGraph wrote no longer has the shape this edits
     */
    @Override
    public CompiledShaderGraph compile() {
        CompiledShaderGraph compiled = super.compile();
        if (isAnyPreview()) {
            return compiled;
        }
        String fragment = compiled.fragmentSource();
        int output = fragment.lastIndexOf(FRAGMENT_OUTPUT);
        int declaration = fragment.indexOf(FRAGMENT_OUTPUT_DECLARATION);
        if (output < 0 || declaration < 0) {
            throw new IllegalStateException("the generated fragment stage has no colour output to cut off before");
        }
        fragment = fragment.substring(0, output)
                + "    if (kg_alpha < " + ALPHA_CUTOFF + ") discard;\n"
                + fragment.substring(output);
        String customData = customDataTexels > 0
                ? "\n#define ES_CUSTOM_DATA_TEXELS " + customDataTexels
                        + "\n#define ES_CUSTOM_DATA_FRAGMENT\n#moj_import <es:es_custom_data.glsl>"
                : "";
        fragment = fragment.substring(0, declaration)
                + "\nuniform float " + ALPHA_CUTOFF + ";"
                + customData
                + fragment.substring(declaration);
        Map<String, GlslType> builtins = new LinkedHashMap<>(compiled.builtinUniforms());
        builtins.put(ALPHA_CUTOFF, GlslType.FLOAT);
        return new CompiledShaderGraph(
                compiled.vertexSource(),
                fragment,
                compiled.layout(),
                builtins,
                compiled.stageErrors(),
                compiled.settings(),
                compiled.uniformDefaults(),
                compiled.samplerDefaults(),
                compiled.uniformFields(),
                compiled.variableSamplers(),
                compiled.usesOverlay(),
                compiled.usesLightmap(),
                compiled.usesSceneColor(),
                compiled.usesSceneDepth(),
                compiled.missingAttributes(),
                compiled.tangentBasisDegraded());
    }

    /**
     * The position the vertex stage transforms: the camera-relative one our vertex stage fetched — what every shader of
     * ours transforms — or what a Position block drives, which is in object space as in KilaGraph's and Unity's graphs
     * (the Position node's Object output, moved), so it goes through the object's transform. KilaGraph's own adds
     * {@code ModelOffset}, a terrain uniform nothing sets for us.
     */
    @Override
    protected ShaderExpr modelPosition() {
        if (isAnyPreview()) {
            return super.modelPosition();
        }
        if (isPositionDisplaced()) {
            return new ShaderExpr(
                    "(" + VERTEX_DATA + ".ObjectToWorld * vec4("
                            + super.modelPosition().code() + ", 1.0)).xyz",
                    GlslType.VEC3);
        }
        return new ShaderExpr(VERTEX_DATA + ".Position", GlslType.VEC3);
    }

    /**
     * From the camera-relative position, as {@code gl_Position} is: KilaGraph's derives it from the object position,
     * which is its vertex input but not ours.
     */
    @Override
    protected ShaderExpr viewSpacePosition() {
        if (isAnyPreview()) {
            return super.viewSpacePosition();
        }
        String mv = useBuiltinUniform("ModelViewMat", GlslType.MAT4);
        return new ShaderExpr("(" + mv + " * vec4(" + meshPosition().code() + ", 1.0)).xyz", GlslType.VEC3);
    }

    /** The camera-relative position plus the camera's: see {@link #viewSpacePosition()}. */
    @Override
    protected ShaderExpr worldSpacePosition() {
        if (isAnyPreview()) {
            return super.worldSpacePosition();
        }
        String iView = transformField("IViewMat", GlslType.MAT4).code();
        return new ShaderExpr(
                "((" + iView + " * vec4(" + viewSpacePosition().code() + ", 1.0)).xyz + "
                        + cameraWorldPos().code() + ")",
                GlslType.VEC3);
    }

    /**
     * The built-in shaders' {@code gl_Position}: the same macro of {@code es_vertex.glsl}, so a glint drawn over a
     * graph's pass with depth test EQUAL lands on it (doc 77 §3.3).
     */
    @Override
    protected ShaderExpr defaultClipPosition() {
        if (isAnyPreview()) {
            return super.defaultClipPosition();
        }
        useBuiltinUniform("ProjMat", GlslType.MAT4);
        useBuiltinUniform("ModelViewMat", GlslType.MAT4);
        return new ShaderExpr("es_clipPosition(" + modelPosition().code() + ")", GlslType.VEC4);
    }

    @Override
    protected String vertexInputsBlock() {
        if (isAnyPreview()) {
            return super.vertexInputsBlock();
        }
        // before the import: es_vertex.glsl lays out an instance by it
        return customDataTexels > 0
                ? "#define ES_CUSTOM_DATA_TEXELS " + customDataTexels + "\n#moj_import <es:es_vertex.glsl>\n"
                : "#moj_import <es:es_vertex.glsl>\n";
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
                () -> new ShaderExpr(VERTEX_DATA + ".ObjectToWorld", GlslType.MAT4),
                new ShaderExpr("mat4(1.0)", GlslType.MAT4));
    }

    private ShaderExpr worldToObjectMatrix() {
        return varyingInput(
                "es_w2o",
                GlslType.MAT4,
                () -> new ShaderExpr("inverse(" + VERTEX_DATA + ".ObjectToWorld)", GlslType.MAT4),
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
        return asSeen(varyingInput(
                "es_objectNormal",
                GlslType.VEC3,
                () -> new ShaderExpr(VERTEX_DATA + ".ObjectNormal", GlslType.VEC3),
                new ShaderExpr("vec3(0.0, 1.0, 0.0)", GlslType.VEC3)));
    }

    @Override
    protected ShaderExpr objectNormal() {
        return isAnyPreview() ? super.objectNormal() : asSeen(super.objectNormal());
    }

    /** The world normal an unconnected normal port reads (a Fresnel's), as seen: see {@link #asSeen}. */
    @Override
    protected ShaderExpr meshNormal() {
        return isAnyPreview() ? super.meshNormal() : asSeen(super.meshNormal());
    }

    /** The vertex colour lit as the side seen: a back face's is lit in the vertex stage too, the normal turned round. */
    @Override
    protected ShaderExpr litVertexColor() {
        ShaderExpr front = super.litVertexColor();
        if (isAnyPreview() || !isFragmentStage()) {
            return front;
        }
        ShaderExpr back = varyingInput(
                "es_vertexColorBack",
                GlslType.VEC4,
                () -> {
                    addInclude("minecraft:light.glsl");
                    useBuiltinUniform("Light0_Direction", GlslType.VEC3);
                    useBuiltinUniform("Light1_Direction", GlslType.VEC3);
                    ShaderExpr color = attribute(
                            KGVertexElements.COLOR, GlslType.VEC4, new ShaderExpr("vec4(1.0)", GlslType.VEC4));
                    return new ShaderExpr(
                            "minecraft_mix_light(Light0_Direction, Light1_Direction, -("
                                    + modelNormal().code() + "), " + color.code() + ")",
                            GlslType.VEC4);
                },
                new ShaderExpr("vec4(1.0)", GlslType.VEC4));
        return new ShaderExpr("(gl_FrontFacing ? " + front.code() + " : " + back.code() + ")", GlslType.VEC4);
    }

    /**
     * A normal the fragment stage reads, turned round on a back face: a two-sided material's back is lit as the side
     * seen (doc 37 §10). Not in the vertex stage, where it moves vertices out along the surface whichever side shows.
     */
    private ShaderExpr asSeen(ShaderExpr normal) {
        if (!isFragmentStage()) {
            return normal;
        }
        return new ShaderExpr("(gl_FrontFacing ? " + normal.code() + " : -(" + normal.code() + "))", GlslType.VEC3);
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
