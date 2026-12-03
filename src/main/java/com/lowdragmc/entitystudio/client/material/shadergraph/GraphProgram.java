package com.lowdragmc.entitystudio.client.material.shadergraph;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.material.ShaderProgram;
import com.lowdragmc.entitystudio.client.material.ShaderPrograms;
import com.lowdragmc.kilagraph.rendertype.compiler.CompiledShaderGraph;
import com.lowdragmc.kilagraph.rendertype.compiler.GlslType;
import com.lowdragmc.kilagraph.rendertype.compiler.KGSamplerGl;
import com.lowdragmc.kilagraph.rendertype.runtime.KGBuiltinUniforms;
import com.lowdragmc.kilagraph.rendertype.runtime.KGMaterialValues;
import com.lowdragmc.kilagraph.rendertype.runtime.KGSamplerBinder;
import com.lowdragmc.kilagraph.rendertype.runtime.KGShaderManifest;
import com.lowdragmc.kilagraph.rendertype.runtime.KGShaderResourceProvider;
import com.lowdragmc.lowdraglib2.client.shader.ILDShaderInstance;
import com.lowdragmc.lowdraglib2.client.shader.LDProgramDefineManager;
import com.lowdragmc.lowdraglib2.client.shader.LDShaderInstance;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;

/**
 * A compiled shader graph's programs: its GLSL built, a variant at a time, the first time a draw asks for one, on the
 * render thread (design doc 77 §3.1). Apart from {@link GraphShader} because that is what a graph compiles to on any
 * side and thread; this is the client's GL alone.
 */
final class GraphProgram implements ShaderProgram.Generated {

    /** The managed uniforms KilaGraph fills itself ({@link KGBuiltinUniforms}); vanilla fills the rest. */
    private static final Set<String> KILAGRAPH_MANAGED = Set.of(
            "ModelOffset",
            "kg_Time",
            "kg_IProjMat",
            "kg_ViewMat",
            "kg_IModelViewMat",
            "kg_IViewMat",
            "kg_CameraBlockPos",
            "kg_CameraOffset");

    private final GraphShader shader;

    private final ShaderProgram program;

    /** What each built program reads besides the parameters, worked out once per program. Render thread. */
    private final Map<ShaderInstance, Bindings> bindings = new WeakHashMap<>();

    /** Why the driver refused the GLSL, once it has; read by the editor. */
    @Nullable
    private volatile Component error;

    private record Bindings(Map<String, GlslType> managed, List<KGSamplerGl.Binding> samplers) {}

    GraphProgram(GraphShader shader) {
        this.shader = shader;
        this.program = ShaderProgram.generated(this).build();
    }

    ShaderProgram program() {
        return program;
    }

    /** Why a variant did not compile or link, or null while every one built so far has. */
    @Nullable
    Component error() {
        return error;
    }

    @Nullable
    @Override
    public ShaderInstance build(ShaderPrograms.Variant variant) {
        CompiledShaderGraph compiled = shader.compiled();
        if (compiled == null || shader.error() != null) {
            return null;
        }
        String vertex = compiled.vertexSource();
        if (variant.needsCompute()) {
            // the deformation pool is a storage buffer, GLSL 4.30's; the fragment stage keeps the graph's version
            vertex = vertex.replaceFirst("#version\\s+\\d+", "#version 430");
        }
        // unique per graph and variant: vanilla keeps compiled stages by name, and the variants differ by their define
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(
                EntityStudio.MODID,
                "graph/" + compiled.contentHash() + "/" + variant.name().toLowerCase(Locale.ROOT));
        try {
            JsonObject manifest = manifest(compiled, id, variant);
            int samplers = manifest.getAsJsonArray("samplers").size();
            if (samplers > ShaderPrograms.MAX_SAMPLERS) {
                // vanilla would bind them past the units it tracks and throw mid-draw
                error = Component.translatable("es.shader_graph.error.samplers", samplers, ShaderPrograms.MAX_SAMPLERS);
                return null;
            }
            LDShaderInstance instance = LDShaderInstance.create(
                    new KGShaderResourceProvider(
                            id,
                            manifest.toString(),
                            vertex,
                            compiled.fragmentSource(),
                            Minecraft.getInstance().getResourceManager()),
                    id,
                    variant.format(),
                    Set.of(variant.define()));
            if (instance == null) {
                return null;
            }
            // vanilla hands back a program the driver refused to link, and says so only in the log
            if (GL20.glGetProgrami(instance.getId(), GL20.GL_LINK_STATUS) != GL11.GL_TRUE) {
                error = Component.translatable(
                        "es.shader_graph.error.glsl", GL20.glGetProgramInfoLog(instance.getId()));
                instance.close();
                return null;
            }
            // what no material sets — a gradient, a curve, a texture node — goes up once: the program is this graph's
            // alone, so nothing else changes it
            new KGMaterialValues(compiled).apply(instance);
            return instance;
        } catch (Throwable e) {
            error = Component.translatable(
                    "es.shader_graph.error.glsl", e.getMessage() == null ? e.toString() : e.getMessage());
            EntityStudio.LOGGER.warn(
                    "[studio] shader graph '{}' ({}) did not compile:\n{}\n--- vertex ---\n{}\n--- fragment ---\n{}",
                    shader.description().id(),
                    variant,
                    e,
                    vertex,
                    compiled.fragmentSource());
            return null;
        } finally {
            LDProgramDefineManager.removeProgramDefine(variant.define());
        }
    }

    /**
     * KilaGraph's description of the program, with the uniforms of our vertex stage the variant reads per subject —
     * the instanced ones read theirs from the instance buffer.
     */
    private static JsonObject manifest(
            CompiledShaderGraph compiled, ResourceLocation id, ShaderPrograms.Variant variant) {
        JsonObject json = JsonParser.parseString(KGShaderManifest.json(compiled, id.toString()))
                .getAsJsonObject();
        JsonArray uniforms = json.getAsJsonArray("uniforms");
        Set<String> declared = new HashSet<>();
        uniforms.forEach(
                uniform -> declared.add(uniform.getAsJsonObject().get("name").getAsString()));
        if (variant.instanced()) {
            add(uniforms, declared, "InstanceStride", "int", 5);
        } else {
            add(uniforms, declared, "ModelMat", "matrix4x4", 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1);
            add(uniforms, declared, "VertexColor", "float", 1, 1, 1, 1);
            add(uniforms, declared, "LightCoord", "int", 240, 240);
            add(uniforms, declared, "OverlayCoord", "int", 0, 10);
            if (variant.needsCompute()) {
                add(uniforms, declared, "PoolBase", "int", 0);
            }
        }
        return json;
    }

    private static void add(JsonArray uniforms, Set<String> declared, String name, String type, float... values) {
        if (!declared.add(name)) {
            return;
        }
        JsonObject uniform = new JsonObject();
        uniform.addProperty("name", name);
        uniform.addProperty("type", type);
        uniform.addProperty("count", values.length);
        JsonArray array = new JsonArray();
        for (float value : values) {
            if (type.equals("int")) {
                array.add((int) value);
            } else {
                array.add(value);
            }
        }
        uniform.add("values", array);
        uniforms.add(uniform);
    }

    @Override
    public String uniformOf(String parameter) {
        return shader.uniformOf(parameter);
    }

    @Override
    public boolean samplesScene() {
        return shader.samplesScene();
    }

    /**
     * The graph's clock and camera, and its samplers' filtering and wrapping: KilaGraph's sampler objects, bound
     * around the coming draw by its own {@code ShaderInstance} hooks, so they never outlive it.
     */
    @Override
    public void bind(ShaderInstance instance) {
        CompiledShaderGraph compiled = shader.compiled();
        if (compiled == null) {
            return;
        }
        Bindings bound = bindings.computeIfAbsent(instance, built -> bindingsOf(compiled, built));
        if (!bound.managed().isEmpty()) {
            KGBuiltinUniforms.bind(instance, bound.managed());
        }
        if (!bound.samplers().isEmpty()) {
            KGSamplerBinder.stage(instance, bound.samplers());
        }
        if (compiled.usesSceneColor()) {
            instance.setSampler(ESShaderCompiler.SCENE_COLOR, SceneTextures.color());
        }
        if (compiled.usesSceneDepth()) {
            instance.setSampler(ESShaderCompiler.SCENE_DEPTH, SceneTextures.depth());
        }
    }

    private static Bindings bindingsOf(CompiledShaderGraph compiled, ShaderInstance instance) {
        Map<String, GlslType> managed = new LinkedHashMap<>();
        compiled.builtinUniforms().forEach((name, type) -> {
            if (KILAGRAPH_MANAGED.contains(name) && instance.getUniform(name) != null) {
                managed.put(name, type);
            }
        });
        List<KGSamplerGl.Binding> samplers = instance instanceof ILDShaderInstance ld
                ? KGSamplerGl.resolveBindings(
                        ld.getShaderInstanceAccessor().getSamplerNames(), compiled.samplerDefaults())
                : List.of();
        return new Bindings(managed, samplers);
    }
}
