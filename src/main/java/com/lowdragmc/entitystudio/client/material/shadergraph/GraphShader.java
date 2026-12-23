package com.lowdragmc.entitystudio.client.material.shadergraph;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.MaterialParam;
import com.lowdragmc.entitystudio.core.material.MaterialParamType;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.RenderState;
import com.lowdragmc.entitystudio.core.material.ShaderDescription;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.runtime.material.GameTextureSource;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraphTypes;
import com.lowdragmc.kilagraph.rendertype.compiler.CompiledShaderGraph;
import com.lowdragmc.kilagraph.rendertype.compiler.CompiledSurface;
import com.lowdragmc.kilagraph.rendertype.compiler.GlslType;
import com.lowdragmc.kilagraph.rendertype.compiler.MaterialUniformLayout;
import com.lowdragmc.kilagraph.rendertype.compiler.SamplerDefault;
import com.lowdragmc.kilagraph.rendertype.compiler.StageAffinity;
import com.lowdragmc.kilagraph.rendertype.compiler.StageError;
import com.lowdragmc.kilagraph.rendertype.iris.PackSurfaceInjector;
import com.lowdragmc.lowdraglib2.LDLib2;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * A shader graph as a shader: the parameters a material on it sets, the state it draws with unless the material says
 * otherwise, and the GLSL — the graph's, over our vertex stages (design doc 77 §3.1). What
 * {@link ShaderGraphs#COMPILED} derives from a graph asset, once per asset as saved. Its programs are
 * {@link GraphProgram}'s, the client's; this is CPU work alone, and nothing here is a client class.
 *
 * <p>A graph that does not compile is still a shader: it declares what it can, says why in {@link #error()}, and no
 * program is built from it, so a material on it draws as {@code es:lit} would and the editor shows the reason.
 */
public final class GraphShader {

    private final ShaderDescription description;

    @Nullable
    private final CompiledShaderGraph compiled;

    @Nullable
    private final Component error;

    /** Parameter name to the uniform or sampler the generated GLSL reads it through. */
    private final Map<String, String> uniforms;

    private final boolean readsObjectSpace;

    @Nullable
    private final CompiledSurface surface;

    private GraphShader(
            ShaderDescription description,
            @Nullable CompiledShaderGraph compiled,
            @Nullable CompiledSurface surface,
            @Nullable Component error,
            Map<String, String> uniforms) {
        this.description = description;
        this.compiled = compiled;
        this.surface = surface;
        this.error = error;
        this.uniforms = Map.copyOf(uniforms);
        this.readsObjectSpace = compiled != null && ESShaderCompiler.readsObjectSpace(compiled);
    }

    /**
     * The graph compiled for the shader {@code id} names: what {@link ShaderGraphs#COMPILED} derives. A graph that
     * compiled with errors keeps what it declares; one that could not be compiled at all declares nothing.
     */
    public static GraphShader compile(String id, ESShaderGraph graph) {
        CompiledShaderGraph compiled;
        try {
            compiled = graph.createCompiler().compile();
        } catch (RuntimeException e) {
            EntityStudio.LOGGER.warn("[studio] shader graph '{}' did not compile", id, e);
            return failed(id, graph.getSettings(), Component.translatable("es.shader_graph.error.compile", message(e)));
        }
        Component error = null;
        if (compiled.hasStageErrors()) {
            StageError stage = compiled.stageErrors().get(0);
            error = Component.translatable(
                    "es.shader_graph.error.stage",
                    stage.nodeName(),
                    Component.translatable(
                            stage.affinity() == StageAffinity.VERTEX_ONLY
                                    ? "es.shader_graph.stage.vertex"
                                    : "es.shader_graph.stage.fragment"));
        }
        // Scene Color and Scene Depth on an opaque graph are no error, where Unreal refuses Scene Depth on one: a pass
        // that reads the scene is drawn late over a copy of the frame whatever its blend (LatePass; one that does not
        // blend once the opaque world is drawn), so there is something behind it to read (doc 77 §8.7)
        try {
            Map<String, String> uniforms = new HashMap<>();
            List<MaterialParam> params = params(graph, compiled, uniforms);
            CompiledSurface surface = error == null && LDLib2.isIrisLoaded() ? surfaceOf(id, graph) : null;
            return new GraphShader(describe(id, params, compiled.settings()), compiled, surface, error, uniforms);
        } catch (RuntimeException e) {
            // a derived asset that throws is asked for again on every draw, and throws on every one
            EntityStudio.LOGGER.warn("[studio] shader graph '{}' declares nothing a material can set", id, e);
            return failed(id, compiled.settings(), Component.translatable("es.shader_graph.error.compile", message(e)));
        }
    }

    /** A graph that could not be read or compiled at all: a shader with nothing to set, drawn as {@code es:lit}. */
    public static GraphShader failed(String id, RenderTypeGraph.Settings settings, Component error) {
        return new GraphShader(describe(id, List.of(), settings), null, null, error, Map.of());
    }

    /**
     * The graph as a surface for a shader pack's own programs (design doc 85), an unlit one's for its shadow alone; or
     * null for one only ours can draw: it reads the scene, which the pack is still drawing then; it tests depth its own
     * way (seen through walls, or only where it lies on something), which in a pack's buffers would light and fog what
     * is behind it as if it were the surface; it is not lit and writes no depth, which leaves a shadow map nothing of it
     * either; or KilaGraph has no way to put it into a pack's program. A lit one that writes no depth is given one
     * there, the pack having to light it.
     */
    @Nullable
    public static CompiledSurface surfaceOf(String id, ESShaderGraph graph) {
        RenderTypeGraph.Settings settings = graph.getSettings();
        RenderTypeGraph.Settings.DepthTest depthTest = settings.depthTest();
        if (depthTest != RenderTypeGraph.Settings.DepthTest.LEQUAL
                && depthTest != RenderTypeGraph.Settings.DepthTest.LESS) {
            return null;
        }
        if (!settings.isLit() && !settings.depthWrite()) {
            return null;
        }
        try {
            CompiledSurface surface = graph.createCompiler().compileSurface();
            return PackSurfaceInjector.unsupportedReason(surface) == null ? surface : null;
        } catch (RuntimeException e) {
            EntityStudio.LOGGER.warn(
                    "[studio] shader graph '{}' does not go into a shader pack's programs; it is drawn by ours", id, e);
            return null;
        }
    }

    private static String message(Throwable e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    // ---- what it declares

    /**
     * The blackboard's exposed variables a material may set, in the blackboard's order: those the graph reads, as the
     * types a material's rows edit. A matrix, gradient or curve has no row; it draws with its value on the graph.
     * Two variables of one name are one parameter: KilaGraph looks either up by that name and finds the same one.
     *
     * <p>One read from the drawn object's custom primitive data is declared whether the graph reads it or not: every
     * such variable is in the texels its programs read ({@link ESShaderGraph#customPrimitiveDataTexels}), and the
     * shader's count of them is worked out from its parameters, so the two agree.
     */
    private static List<MaterialParam> params(
            ESShaderGraph graph, CompiledShaderGraph compiled, Map<String, String> uniforms) {
        List<MaterialParam> params = new ArrayList<>();
        Set<String> named = new HashSet<>();
        for (ESShaderGraph.ExposedVar variable : graph.exposedVariables()) {
            if (named.contains(variable.name())) {
                continue;
            }
            MaterialParam param = param(variable, compiled, uniforms);
            if (param != null) {
                params.add(param);
                named.add(variable.name());
            }
        }
        return params;
    }

    @Nullable
    private static MaterialParam param(
            ESShaderGraph.ExposedVar variable, CompiledShaderGraph compiled, Map<String, String> uniforms) {
        String name = variable.name();
        if (variable.usesCustomPrimitiveData()) {
            MaterialParamType type =
                    switch (variable.type()) {
                        case FLOAT -> MaterialParamType.FLOAT;
                        case VEC2 -> MaterialParamType.VEC2;
                        case VEC3 -> MaterialParamType.VEC3;
                        default -> variable.color() ? MaterialParamType.COLOR : MaterialParamType.VEC4;
                    };
            float[] values = new float[type.floats()];
            float[] given = variable.primitiveDataDefault();
            System.arraycopy(given, 0, values, 0, Math.min(given.length, values.length));
            // no uniform: what the program reads is the object's, and the value is only what filling an object's
            // defaults from its materials gives it
            return new MaterialParam(
                    name,
                    type,
                    MaterialValue.numeric(type, values),
                    0f,
                    0f,
                    null,
                    variable.tip(),
                    variable.primitiveDataIndex());
        }
        if (variable.type() == GlslType.SAMPLER2D) {
            String sampler = compiled.variableSamplers().get(name);
            if (sampler == null) {
                return null; // declared, never read
            }
            uniforms.put(name, sampler);
            SamplerDefault texture = compiled.samplerDefaults().get(sampler);
            MaterialValue value = MaterialValue.texture(
                    texture == null
                            ? TextureBinding.NONE
                            : TextureBinding.of(new GameTextureSource(
                                    texture.texture(), texture.filter() == RenderTypeGraphTypes.SamplerFilter.LINEAR)));
            return new MaterialParam(
                    name,
                    MaterialParamType.TEXTURE,
                    value,
                    0f,
                    0f,
                    MaterialParam.UnboundTexture.MISSING,
                    variable.tip());
        }
        MaterialUniformLayout.Field field = compiled.uniformFields().get(name);
        if (field == null) {
            return null;
        }
        MaterialParamType type =
                switch (field.type()) {
                    case FLOAT -> MaterialParamType.FLOAT;
                    case INT -> MaterialParamType.INT;
                    case BOOL -> MaterialParamType.BOOL;
                    case VEC2 -> MaterialParamType.VEC2;
                    case VEC3 -> MaterialParamType.VEC3;
                    case VEC4 -> variable.color() ? MaterialParamType.COLOR : MaterialParamType.VEC4;
                    default -> null;
                };
        if (type == null) {
            return null;
        }
        uniforms.put(name, field.name());
        float[] given = compiled.uniformDefaults().get(field.name());
        float[] values = new float[Math.max(1, type.floats())];
        for (int i = 0; given != null && i < Math.min(given.length, values.length); i++) {
            values[i] = given[i];
        }
        MaterialValue value =
                switch (type) {
                    case INT -> MaterialValue.integer((int) values[0]);
                    case BOOL -> MaterialValue.bool(values[0] != 0f);
                    default -> MaterialValue.numeric(type, values);
                };
        // a graph gives a number no range, so none is made up: a material may set any value
        return new MaterialParam(name, type, value, 0f, 0f, null, variable.tip());
    }

    private static ShaderDescription describe(
            String id, List<MaterialParam> params, RenderTypeGraph.Settings settings) {
        return new ShaderDescription(
                id,
                params,
                new RenderState(blendOf(settings), !settings.cull(), 0.5f),
                switch (settings.depthTest()) {
                    case EQUAL -> ShaderDescription.DepthTest.EQUAL;
                    case ALWAYS, NONE -> ShaderDescription.DepthTest.ALWAYS;
                    case LEQUAL, LESS -> ShaderDescription.DepthTest.LEQUAL;
                },
                settings.depthWrite(),
                null);
    }

    /** A graph's blend as a material's: the modes a material has, the nearest one for the rest. */
    static BlendMode blendOf(RenderTypeGraph.Settings settings) {
        return switch (settings.blend()) {
            case OPAQUE -> BlendMode.OPAQUE;
            case ADDITIVE, LIGHTNING, GLINT -> BlendMode.ADDITIVE;
            default -> BlendMode.TRANSLUCENT;
        };
    }

    // ---- what it is

    public ShaderDescription description() {
        return description;
    }

    /** The compiled graph, or null when it could not be compiled. */
    @Nullable
    public CompiledShaderGraph compiled() {
        return compiled;
    }

    /** See {@link #surfaceOf}; null as well with no Iris, whose packs are what draws one. */
    @Nullable
    public CompiledSurface surface() {
        return surface;
    }

    /**
     * Why it does not draw — it could not be read or compiled, or breaks a rule a shader keeps — or null when nothing
     * here stops it. The driver may still refuse its GLSL: {@link ShaderGraphs#errorOf} says that as well.
     */
    @Nullable
    public Component error() {
        return error;
    }

    /** The uniform or sampler the generated GLSL reads a parameter through: {@code kg_<name>}, as KilaGraph names it. */
    public String uniformOf(String parameter) {
        return uniforms.getOrDefault(parameter, parameter);
    }

    /** Whether it reads what is behind it: Scene Color or Scene Depth. */
    public boolean samplesScene() {
        return compiled != null && (compiled.usesSceneColor() || compiled.usesSceneDepth());
    }

    /** Whether it reads the drawn object's position, normal or transform: Object space, or a Position block. */
    public boolean readsObjectSpace() {
        return readsObjectSpace;
    }
}
