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
import com.lowdragmc.kilagraph.rendertype.compiler.ShaderGraphCompiler;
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
    private final CompiledShaderGraph refraction;

    @Nullable
    private final CompiledSurface surface;

    @Nullable
    private final CompiledShaderGraph besidePack;

    private GraphShader(
            ShaderDescription description,
            @Nullable CompiledShaderGraph compiled,
            @Nullable CompiledShaderGraph refraction,
            @Nullable CompiledSurface surface,
            @Nullable CompiledShaderGraph besidePack,
            @Nullable Component error,
            Map<String, String> uniforms) {
        this.description = description;
        this.compiled = compiled;
        this.refraction = refraction;
        this.surface = surface;
        this.besidePack = besidePack;
        this.error = error;
        this.uniforms = Map.copyOf(uniforms);
        this.readsObjectSpace = readsObjectSpace(compiled)
                || readsObjectSpace(refraction)
                || surface != null
                        && ESShaderCompiler.readsObjectSpace(surface.vertexSource(), surface.fragmentSource());
    }

    private static boolean readsObjectSpace(@Nullable CompiledShaderGraph compiled) {
        return compiled != null
                && ESShaderCompiler.readsObjectSpace(compiled.vertexSource(), compiled.fragmentSource());
    }

    /**
     * The graph compiled for the shader {@code id} names: what {@link ShaderGraphs#COMPILED} derives. A graph that
     * compiled with errors keeps what it declares; one that could not be compiled at all declares nothing.
     */
    public static GraphShader compile(String id, ESShaderGraph graph) {
        ShaderGraphCompiler compiler = graph.createCompiler();
        CompiledShaderGraph compiled;
        CompiledShaderGraph refraction;
        try {
            compiled = compiler.compile();
            refraction = graph.createCompiler().compileRefraction();
        } catch (RuntimeException e) {
            EntityStudio.LOGGER.warn("[studio] shader graph '{}' did not compile", id, e);
            return failed(id, graph.getSettings(), Component.translatable("es.shader_graph.error.compile", message(e)));
        }
        Component error = stageError(compiled);
        if (error == null && refraction != null) {
            error = stageError(refraction);
        }
        // Scene Color and Scene Depth on an opaque graph are no error, where Unreal refuses Scene Depth on one: a pass
        // that reads the scene is drawn late over a copy of the frame whatever its blend (LatePass; one that does not
        // blend once the opaque world is drawn), so there is something behind it to read (doc 77 §8.7)
        try {
            boolean forPacks = error == null && LDLib2.isIrisLoaded() && packsMayDraw(compiled.settings());
            // with no Iris too where the packs' side may read variables of its own: what a material can set must not
            // depend on what is installed
            CompiledSurface surface = forPacks || compiler.dependsOnEnvironment() ? compileSurface(id, graph) : null;
            List<Reads> reads = new ArrayList<>();
            reads.add(Reads.of(compiled));
            if (refraction != null) {
                reads.add(Reads.of(refraction));
            }
            if (surface != null) {
                reads.add(Reads.of(surface));
            }
            Map<String, String> uniforms = new HashMap<>();
            List<MaterialParam> params = params(graph, reads, uniforms);
            boolean packsDraw = forPacks && surface != null && packsDraw(surface);
            boolean differs = packsDraw
                    && compiler.dependsOnEnvironment()
                    && surface.settings().isLit();
            return new GraphShader(
                    describe(id, params, compiled.settings()),
                    compiled,
                    refraction,
                    packsDraw ? surface : null,
                    differs ? graph.createCompiler().besideShaderPack().compile() : null,
                    error,
                    uniforms);
        } catch (RuntimeException e) {
            // a derived asset that throws is asked for again on every draw, and throws on every one
            EntityStudio.LOGGER.warn("[studio] shader graph '{}' declares nothing a material can set", id, e);
            return failed(id, compiled.settings(), Component.translatable("es.shader_graph.error.compile", message(e)));
        }
    }

    /** The first rule of a shader's stages the graph breaks, or null when it breaks none. */
    @Nullable
    private static Component stageError(CompiledShaderGraph compiled) {
        if (!compiled.hasStageErrors()) {
            return null;
        }
        StageError stage = compiled.stageErrors().get(0);
        if (stage.reason() != null) {
            return Component.translatable("es.shader_graph.error.node", stage.nodeName(), stage.reason());
        }
        return Component.translatable(
                "es.shader_graph.error.stage",
                stage.nodeName(),
                Component.translatable(
                        stage.affinity() == StageAffinity.VERTEX_ONLY
                                ? "es.shader_graph.stage.vertex"
                                : "es.shader_graph.stage.fragment"));
    }

    /** A graph that could not be read or compiled at all: a shader with nothing to set, drawn as {@code es:lit}. */
    public static GraphShader failed(String id, RenderTypeGraph.Settings settings, Component error) {
        return new GraphShader(describe(id, List.of(), settings), null, null, null, null, error, Map.of());
    }

    /**
     * Whether a shader pack's own programs draw a graph compiled for them (design doc 85). Not one that tests depth its
     * own way (seen through walls, or only where it lies on something), which in a pack's buffers would light and fog
     * what is behind it as if it were the surface; and not one that is unlit, whose shadow alone is the pack's, and
     * writes no depth, which leaves a shadow map nothing of it. A lit one that writes no depth is given one there, the
     * pack having to light it.
     */
    public static boolean packsDraw(CompiledSurface surface) {
        return packsMayDraw(surface.settings()) && PackSurfaceInjector.unsupportedReason(surface) == null;
    }

    private static boolean packsMayDraw(RenderTypeGraph.Settings settings) {
        return switch (settings.depthTest()) {
            case LEQUAL, LESS -> settings.isLit() || settings.depthWrite();
            default -> false;
        };
    }

    @Nullable
    private static CompiledSurface compileSurface(String id, ESShaderGraph graph) {
        try {
            return graph.createCompiler().compileSurface();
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

    /** What one build of the graph reads, by the variable's name or, for the defaults, the GLSL's. */
    private record Reads(
            Map<String, MaterialUniformLayout.Field> fields,
            Map<String, float[]> values,
            Map<String, String> samplers,
            Map<String, SamplerDefault> textures) {

        static Reads of(CompiledShaderGraph compiled) {
            return new Reads(
                    compiled.uniformFields(),
                    compiled.uniformDefaults(),
                    compiled.variableSamplers(),
                    compiled.samplerDefaults());
        }

        static Reads of(CompiledSurface surface) {
            return new Reads(
                    surface.uniformFields(),
                    surface.uniformDefaults(),
                    surface.variableSamplers(),
                    surface.samplerDefaults());
        }

        boolean reads(ESShaderGraph.ExposedVar variable) {
            return (variable.type() == GlslType.SAMPLER2D ? samplers : fields).containsKey(variable.name());
        }
    }

    /**
     * The blackboard's exposed variables a material may set, in the blackboard's order: those a build of the graph reads
     * (a Render Environment switch leaves some to one build alone), as the types a material's rows edit. A matrix,
     * gradient or curve has no row; it draws with its value on the graph.
     * Two variables of one name are one parameter: KilaGraph looks either up by that name and finds the same one.
     *
     * <p>One read from the drawn object's custom primitive data is declared whether the graph reads it or not: every
     * such variable is in the texels its programs read ({@link ESShaderGraph#customPrimitiveDataTexels}), and the
     * shader's count of them is worked out from its parameters, so the two agree.
     */
    private static List<MaterialParam> params(ESShaderGraph graph, List<Reads> builds, Map<String, String> uniforms) {
        List<MaterialParam> params = new ArrayList<>();
        Set<String> named = new HashSet<>();
        for (ESShaderGraph.ExposedVar variable : graph.exposedVariables()) {
            if (named.contains(variable.name())) {
                continue;
            }
            MaterialParam param = param(variable, builds, uniforms);
            if (param != null) {
                params.add(param);
                named.add(variable.name());
            }
        }
        return params;
    }

    @Nullable
    private static MaterialParam param(
            ESShaderGraph.ExposedVar variable, List<Reads> builds, Map<String, String> uniforms) {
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
        Reads reads = builds.stream()
                .filter(build -> build.reads(variable))
                .findFirst()
                .orElse(null);
        if (reads == null) {
            return null;
        }
        if (variable.type() == GlslType.SAMPLER2D) {
            String sampler = reads.samplers().get(name);
            uniforms.put(name, sampler);
            SamplerDefault texture = reads.textures().get(sampler);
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
        MaterialUniformLayout.Field field = reads.fields().get(name);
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
        float[] given = reads.values().get(field.name());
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

    /** The program that bends what is seen through it, compiled; null for a graph with no Refraction block. */
    @Nullable
    public CompiledShaderGraph refraction() {
        return refraction;
    }

    /** The graph as a shader pack's programs draw it; null when none does ({@link #packsDraw}), or without Iris. */
    @Nullable
    public CompiledSurface surface() {
        return surface;
    }

    /**
     * A program of ours for the parts of {@link #surface()} drawn over what the pack drew of it; null where {@link
     * #compiled()} is the same, or no pack draws it.
     */
    @Nullable
    public CompiledShaderGraph besidePack() {
        return besidePack;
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

    /** Whether the surface reads what is behind it: Scene Color or Scene Depth. */
    public boolean samplesScene() {
        return samplesScene(compiled);
    }

    /** Whether a program compiled from it does; {@link #refraction()} may where the surface does not. */
    static boolean samplesScene(@Nullable CompiledShaderGraph compiled) {
        return compiled != null && (compiled.usesSceneColor() || compiled.usesSceneDepth());
    }

    /** Whether it reads the drawn object's position, normal or transform: Object space, or a Position block. */
    public boolean readsObjectSpace() {
        return readsObjectSpace;
    }
}
