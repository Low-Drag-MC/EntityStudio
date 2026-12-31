package com.lowdragmc.entitystudio.client.material.shadergraph;

import com.lowdragmc.entitystudio.client.material.CustomDataGlsl;
import com.lowdragmc.entitystudio.core.material.MaterialParam;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph;
import com.lowdragmc.kilagraph.rendertype.compiler.GlslType;
import com.lowdragmc.kilagraph.rendertype.compiler.ShaderExpr;
import com.lowdragmc.kilagraph.rendertype.compiler.ShaderGraphCompiler;
import com.lowdragmc.kilagraph.rendertype.compiler.ShaderStage;
import com.lowdragmc.kilagraph.rendertype.compiler.TangentBasis;
import com.lowdragmc.kilagraph.rendertype.format.KGVertexElement;
import com.lowdragmc.kilagraph.rendertype.format.KGVertexElements;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.IVariable;
import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jetbrains.annotations.Nullable;

/**
 * Compiles a shader graph over our vertex stages ({@code es_vertex.glsl}): a vertex is fetched the way the drawing
 * variant fetches it (rigid, skinned, deformed, one subject or a crowd), and the graph reads it from there (design
 * doc 77 §3.1). The editor's previews draw KilaGraph's own geometry and keep KilaGraph's inputs.
 *
 * <p>As a surface ({@link #compileSurface()}) the same graph goes into a shader pack's own program, which places the
 * vertex and lights the surface: there it reads the vertex through {@code es_pack_vertex.glsl}, the same data in the
 * same spaces (design doc 85).
 */
public final class ESShaderCompiler extends ShaderGraphCompiler {

    private static final String VERTEX_DATA = "es_vd";

    public static final String SCENE_COLOR = "ES_SceneColor";
    public static final String SCENE_DEPTH = "ES_SceneDepth";

    /** The uniform a material's cutoff goes up through, as it does for every shader of ours. */
    public static final String ALPHA_CUTOFF = "AlphaCutoff";

    /** The uniform for where a lit graph's Emission block goes: with the rest (0), by itself (1) or left out (-1). */
    public static final String EMISSION_MODE = "EmissionMode";

    /** The buffer texture the drawn objects' rows are read from in a pack's program ({@code es_pack_subject.glsl}). */
    public static final String PACK_SUBJECT_DATA = "es_SubjectData";

    /** What {@link HullNormalNode} asks {@link #attributeRef} for: no attribute, but the vertex's as the rest are. */
    static final KGVertexElement HULL_NORMAL = new KGVertexElement("es_hull_normal", "es_HullNormal", "vec3", -1);

    @Nullable
    private final ESShaderGraph shaderGraph;

    /** {@link ESShaderGraph#customPrimitiveDataTexels()}: the same count its shader declares, so the batch agrees. */
    private final int customDataTexels;

    private boolean readsHullNormal;

    public ESShaderCompiler(RenderTypeGraph graph) {
        super(graph);
        this.shaderGraph = graph instanceof ESShaderGraph esGraph ? esGraph : null;
        this.customDataTexels = shaderGraph == null ? 0 : shaderGraph.customPrimitiveDataTexels();
    }

    /**
     * Whether GLSL it generated reads the drawn object's own space (its position, normal or transform), which a static
     * batch would change: there the object is the tree's root.
     */
    static boolean readsObjectSpace(String vertexSource, String fragmentSource) {
        String field = VERTEX_DATA + ".Object";
        return vertexSource.contains(field) || fragmentSource.contains(field);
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
        int readable = Math.min(customDataTexels * 4, MaterialParam.CUSTOM_PRIMITIVE_DATA_FLOATS);
        if (index >= readable) {
            return new ShaderExpr(declared.glsl() + "(0.0)", declared);
        }
        String row = varyingInput(
                        CustomDataGlsl.ROW,
                        GlslType.INT,
                        () -> new ShaderExpr("es_customRow()", GlslType.INT),
                        new ShaderExpr("0", GlslType.INT))
                .code();
        return new ShaderExpr(
                CustomDataGlsl.read(row, index, declared.glsl(), declared.components(), readable), declared);
    }

    private boolean isAnyPreview() {
        return isPreview() || isEditorPreview();
    }

    /**
     * A material's cutoff: a pixel below it is discarded, as in every shader of ours, so a material's Blend and Cutoff
     * mean the same on a graph (doc 77 §3.1). A graph may compute any alpha: the screen's own target clamps what is
     * blended into it, but the float ones drawn into under a shader pack would take it as it is.
     */
    @Override
    protected String fragmentEpilogue() {
        if (isAnyPreview()) {
            return super.fragmentEpilogue();
        }
        String cutoff;
        if (isSurfaceTarget()) {
            addInclude("es:es_pack_fragment.glsl");
            cutoff = "es_AlphaCutoff";
        } else {
            cutoff = useBuiltinUniform(ALPHA_CUTOFF, GlslType.FLOAT);
        }
        return "    if (kg_alpha < " + cutoff + ") discard;\n    kg_alpha = clamp(kg_alpha, 0.0, 1.0);\n";
    }

    /**
     * Over a surface a shader pack drew, our program draws the glow alone ({@code DrawMaterial.lateGlow}), or the rest
     * without it ({@code DrawMaterial.onDepthUnder}). A switch rather than programs of their own: only while a pack is
     * in use is it ever turned.
     */
    @Override
    protected String addEmission(ShaderExpr emission) {
        if (isAnyPreview() || !isLit()) {
            return super.addEmission(emission);
        }
        String mode = useBuiltinUniform(EMISSION_MODE, GlslType.INT);
        return "    if (" + mode + " > 0) kg_baseColor = vec3(0.0);\n"
                + "    if (" + mode + " >= 0) {\n"
                + super.addEmission(emission)
                + "    }\n";
    }

    @Override
    protected String hostPrelude(ShaderStage stage) {
        // a surface's custom data comes with its includes
        if (isAnyPreview() || isSurfaceTarget() || stage != ShaderStage.FRAGMENT || customDataTexels == 0) {
            return super.hostPrelude(stage);
        }
        return "\n#define ES_CUSTOM_DATA_TEXELS " + customDataTexels
                + "\n#define ES_CUSTOM_DATA_FRAGMENT\n#moj_import <es:es_custom_data.glsl>\n";
    }

    // ---- as a surface in a shader pack's program (design doc 85)

    @Override
    protected Collection<String> hostSamplers() {
        return List.of(PACK_SUBJECT_DATA);
    }

    /**
     * Our positions are camera-relative, so what turns them is the view alone. In a pack's program the model-view
     * matrix has the drawn object's transform in it as well (IrisDrawCall), and the view has a uniform of its own.
     */
    @Override
    protected String useBuiltinUniform(String name, GlslType type) {
        if (isSurfaceTarget()) {
            switch (name) {
                case "ModelViewMat":
                    return super.useBuiltinUniform("kg_ViewMat", type);
                case "kg_IModelViewMat":
                    return super.useBuiltinUniform("kg_IViewMat", type);
                default:
                    break;
            }
        }
        return super.useBuiltinUniform(name, type);
    }

    /** A material chooses the blend, and one that does not blend covers its pixels whatever the graph's alpha. */
    @Override
    protected String surfaceAlpha() {
        return "(es_Blends != 0 ? kg_alpha : 1.0)";
    }

    /**
     * The plain surface says nothing to the pack of its Emission block's colour, which goes to it in a program of its own
     * ({@code PackSurfaceOutput}), or is ours to add.
     */
    @Override
    protected boolean hostDrawsEmission() {
        return true;
    }

    @Override
    protected ShaderExpr surfacePosition() {
        if (!isPositionDisplaced()) {
            return new ShaderExpr(super.attributeRef(KGVertexElements.POSITION), GlslType.VEC3);
        }
        return new ShaderExpr(
                "es_packPosition(" + VERTEX_DATA + ", " + super.modelPosition().code() + ")", GlslType.VEC3);
    }

    @Override
    protected ShaderExpr surfaceVertexNormal() {
        if (!isNormalDisplaced()) {
            return new ShaderExpr(super.attributeRef(KGVertexElements.NORMAL), GlslType.VEC3);
        }
        return new ShaderExpr(
                "es_packNormal(" + VERTEX_DATA + ", " + super.modelNormal().code() + ")", GlslType.VEC3);
    }

    /** A pack is made to light a back face by drawing it as a front one ({@code PackBackFaces}). */
    @Override
    protected ShaderExpr frontFacing() {
        return isSurfaceTarget()
                ? new ShaderExpr("(gl_FrontFacing && es_BackFaces == 0)", GlslType.BOOL)
                : super.frontFacing();
    }

    // ---- the vertex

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

    /** The world normal, as {@link #modelPosition}: what a Normal block drives is in object space too. */
    @Override
    protected ShaderExpr modelNormal() {
        if (isAnyPreview() || !isNormalDisplaced()) {
            return super.modelNormal();
        }
        return new ShaderExpr(
                "esNormalToWorld(mat3(" + VERTEX_DATA + ".ObjectToWorld), "
                        + super.modelNormal().code() + ")",
                GlslType.VEC3);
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
        // before the import: es_vertex.glsl lays out an instance and fills in a vertex by them
        return (readsHullNormal ? "#define ES_HULL_NORMAL\n" : "")
                + (customDataTexels > 0 ? "#define ES_CUSTOM_DATA_TEXELS " + customDataTexels + "\n" : "")
                + "#moj_import <es:es_vertex.glsl>\n";
    }

    @Override
    protected String vertexPrologue() {
        if (isAnyPreview()) {
            return super.vertexPrologue();
        }
        if (isSurfaceTarget()) {
            addInclude("es:es_pack_vertex.glsl");
            return "    ESVertexData " + VERTEX_DATA + " = es_packVertex("
                    + Stream.of(
                                    KGVertexElements.POSITION,
                                    KGVertexElements.NORMAL,
                                    KGVertexElements.COLOR,
                                    KGVertexElements.UV0,
                                    KGVertexElements.UV1,
                                    KGVertexElements.UV2)
                            .map(super::attributeRef)
                            .collect(Collectors.joining(", "))
                    + ");\n";
        }
        return "    ESVertexData " + VERTEX_DATA + " = getESVertexData();\n";
    }

    @Override
    protected String attributeRef(KGVertexElement element) {
        if (isAnyPreview()) {
            return super.attributeRef(element == HULL_NORMAL ? KGVertexElements.NORMAL : element);
        }
        if (element == HULL_NORMAL) {
            if (isSurfaceTarget()) {
                // a pack's program has the mesh's vertices only, and nothing to look their neighbours up in
                return VERTEX_DATA + ".ObjectNormal";
            }
            readsHullNormal = true;
            return VERTEX_DATA + ".ObjectHullNormal";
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
        return new ShaderExpr(
                "(" + frontFacing().code() + " ? " + front.code() + " : " + back.code() + ")", GlslType.VEC4);
    }

    /**
     * A normal the fragment stage reads, turned round on a back face: a two-sided material's back is lit as the side
     * seen (doc 37 §10). Not in the vertex stage, where it moves vertices out along the surface whichever side shows.
     */
    private ShaderExpr asSeen(ShaderExpr normal) {
        if (!isFragmentStage()) {
            return normal;
        }
        return new ShaderExpr(
                "(" + frontFacing().code() + " ? " + normal.code() + " : -(" + normal.code() + "))", GlslType.VEC3);
    }

    /** The normal our vertex stage hands on is the world's already: KilaGraph's turns the object's by the draw's matrices. */
    @Override
    protected ShaderExpr worldSpaceNormal() {
        if (isAnyPreview()) {
            return super.worldSpaceNormal();
        }
        return new ShaderExpr("normalize(" + objectNormal().code() + ")", GlslType.VEC3);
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

    /**
     * The world's tangent frame is worked out in the world, along the mesh uv: KilaGraph's turns the object's by the
     * draw's matrices, which have no object transform of ours in them. The view's is the world's, turned.
     *
     * <p>In a pack's program both are the pack's own frame, as it is to read a normal back with: its tangent, and the
     * normal it is handed, turned round where {@code PackBackFaces} turns the pack's and nowhere else. The object's is
     * that one too, taken back through the transform.
     */
    @Override
    protected TangentBasis buildTangentBasis(String space) {
        if (isAnyPreview() || ("object".equals(space) && !isSurfaceTarget())) {
            return super.buildTangentBasis(space);
        }
        return switch (space) {
            case "view" -> {
                String view = useBuiltinUniform("ModelViewMat", GlslType.MAT4);
                yield rotate(
                        tangentBasis("world"),
                        v -> new ShaderExpr("(mat3(" + view + ") * " + v.code() + ")", GlslType.VEC3));
            }
            case "object" -> {
                String objectToWorld = objectToWorldMatrix().code();
                yield rotate(
                        tangentBasis("world"),
                        v -> new ShaderExpr(
                                "normalize(transpose(mat3(" + objectToWorld + ")) * " + v.code() + ")", GlslType.VEC3));
            }
            default ->
                isSurfaceTarget()
                        ? packFrame()
                        : meshTangentBasis(
                                hoist(GlslType.VEC3, worldSpaceNormal().code()), this::meshPosition);
        };
    }

    private TangentBasis packFrame() {
        ShaderExpr tangent = varyingInput(
                "es_packTangent",
                GlslType.VEC4,
                () -> new ShaderExpr("es_packTangent(" + surfaceTangentInput() + ")", GlslType.VEC4),
                new ShaderExpr("vec4(1.0, 0.0, 0.0, 1.0)", GlslType.VEC4));
        String normal = "normalize(" + super.objectNormal().code() + ")";
        if (!isFragmentStage()) {
            return packTangentBasis(hoist(GlslType.VEC3, normal), tangent);
        }
        ShaderExpr side = hoist(GlslType.FLOAT, "(es_BackFaces != 0 ? -1.0 : 1.0)");
        return packTangentBasis(
                hoist(GlslType.VEC3, "(" + side.code() + " * " + normal + ")"),
                hoist(
                        GlslType.VEC4,
                        "vec4(" + side.code() + " * " + tangent.code() + ".xyz, " + tangent.code() + ".w)"));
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
