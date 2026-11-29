package com.lowdragmc.entitystudio.client.material.shadergraph;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.material.ShaderPrograms;
import com.lowdragmc.entitystudio.client.render.ESVertexFormats;
import com.lowdragmc.entitystudio.client.render.GlCaps;
import com.lowdragmc.entitystudio.client.render.InstanceBatcher;
import com.lowdragmc.entitystudio.client.render.MeshDrawCall;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ESShaderGraphResource;
import com.lowdragmc.kilagraph.editor.RenderTypeGraphResource;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph;
import com.lowdragmc.kilagraph.rendertype.compiler.CompiledShaderGraph;
import com.lowdragmc.kilagraph.rendertype.runtime.DynamicShaderSourceRegistry;
import com.lowdragmc.kilagraph.rendertype.runtime.KGShaderManifest;
import com.lowdragmc.kilagraph.rendertype.runtime.KGShaderResourceProvider;
import com.lowdragmc.lowdraglib2.client.shader.LDProgramDefineManager;
import com.lowdragmc.lowdraglib2.client.shader.LDShaderInstance;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Shared compile cache for KilaGraph {@link RenderTypeGraph} assets compiled for EntityStudio meshes (design doc 75).
 *
 * <p>Supports both editor-authored {@link RenderTypeGraphResource} paths (recompiled automatically when the stored
 * {@link CompoundTag} identity changes on save) and in-memory graphs registered by code or tests via
 * {@link #registerRuntimeGraph}.
 */
public final class ESShaderGraphRuntime {

    private static final Map<String, Entry> CACHE = new HashMap<>();
    private static final Map<String, RenderTypeGraph> RUNTIME_GRAPHS = new HashMap<>();

    private ESShaderGraphRuntime() {}

    /** Registers an in-memory graph under {@code id} (e.g. {@code "es:test_dissolve"}) for code-built materials/tests. */
    public static void registerRuntimeGraph(String id, RenderTypeGraph graph) {
        RUNTIME_GRAPHS.put(id, graph);
        Entry old = CACHE.remove(id);
        if (old != null) {
            old.close();
        }
    }

    public static void unregisterRuntimeGraph(String id) {
        RUNTIME_GRAPHS.remove(id);
        Entry old = CACHE.remove(id);
        if (old != null) {
            old.close();
        }
    }

    /** Resolves and compiles a graph referenced by either a runtime id or an asset ref. */
    @Nullable
    public static Entry get(@Nullable String graphRef) {
        return get(graphRef, false);
    }

    /** Like {@link #get(String)}, but rescans the resource provider first so recent editor saves appear immediately. */
    @Nullable
    public static Entry getFresh(@Nullable String graphRef) {
        return get(graphRef, true);
    }

    @Nullable
    private static Entry get(@Nullable String graphRef, boolean rescan) {
        if (graphRef == null || graphRef.isBlank()) {
            return null;
        }
        RenderTypeGraph runtime = RUNTIME_GRAPHS.get(graphRef);
        if (runtime != null) {
            Entry cached = CACHE.get(graphRef);
            if (cached != null && cached.graph == runtime && cached.graphVersion == runtime.getChangeVersion()) {
                return cached;
            }
            if (cached != null) {
                cached.close();
            }
            Entry fresh = compileGraph(null, runtime);
            CACHE.put(graphRef, fresh);
            return fresh;
        }
        CompoundTag tag = rescan
                ? AssetLookup.findByRef(ESShaderGraphResource.INSTANCE, graphRef)
                : AssetLookup.findKnown(ESShaderGraphResource.INSTANCE, graphRef);
        if (tag == null && !rescan) {
            tag = AssetLookup.findByRef(ESShaderGraphResource.INSTANCE, graphRef);
        }
        if (tag == null) {
            IResourcePath path = IResourcePath.parse(graphRef);
            if (path != null) {
                tag = ESShaderGraphResource.INSTANCE.getResourceInstance().getResource(path);
                if (tag == null) {
                    tag = RenderTypeGraphResource.INSTANCE.getResourceInstance().getResource(path);
                }
            }
        }
        Entry cached = CACHE.get(graphRef);
        if (cached != null && cached.sourceTag == tag) {
            return cached;
        }
        if (cached != null) {
            cached.close();
        }
        Entry fresh = compileTag(tag);
        CACHE.put(graphRef, fresh);
        return fresh;
    }

    public static void releaseAll() {
        CACHE.values().forEach(Entry::close);
        CACHE.clear();
    }

    private static Entry compileTag(@Nullable CompoundTag tag) {
        if (tag == null) {
            return new Entry(null, null, null, "Shader graph resource not found");
        }
        try {
            RenderTypeGraph graph = (RenderTypeGraph) ESShaderGraphResource.INSTANCE.deserializeGraph(tag, null);
            return compileGraph(tag, graph);
        } catch (Throwable e) {
            EntityStudio.LOGGER.warn("[es] failed to load RenderTypeGraph", e);
            return new Entry(tag, null, null, e.getMessage() == null ? e.toString() : e.getMessage());
        }
    }

    private static Entry compileGraph(@Nullable CompoundTag tag, RenderTypeGraph graph) {
        try {
            CompiledShaderGraph compiled = new ESShaderCompiler(graph).compile();
            if (compiled.hasStageErrors()) {
                String msg = compiled.stageErrors().get(0).message();
                EntityStudio.LOGGER.warn("[es] shader graph compile error: {}", msg);
                return new Entry(tag, graph, null, msg);
            }
            return new Entry(tag, graph, compiled, "");
        } catch (Throwable e) {
            EntityStudio.LOGGER.warn("[es] shader graph compilation failed", e);
            return new Entry(tag, graph, null, e.getMessage() == null ? e.toString() : e.getMessage());
        }
    }

    /** One compiled graph and its lazily built ES vertex-factory variants. */
    public static final class Entry {

        @Nullable
        final CompoundTag sourceTag;

        @Nullable
        private final RenderTypeGraph graph;

        private final long graphVersion;

        @Nullable
        private final CompiledShaderGraph compiled;

        private final String errorMessage;
        private final Map<ShaderPrograms.Variant, LDShaderInstance> variants =
                new EnumMap<>(ShaderPrograms.Variant.class);
        private final Set<ShaderPrograms.Variant> failed = new HashSet<>();

        Entry(
                @Nullable CompoundTag sourceTag,
                @Nullable RenderTypeGraph graph,
                @Nullable CompiledShaderGraph compiled,
                String errorMessage) {
            this.sourceTag = sourceTag;
            this.graph = graph;
            this.graphVersion = graph != null ? graph.getChangeVersion() : -1L;
            this.compiled = compiled;
            this.errorMessage = errorMessage;
        }

        public boolean isValid() {
            return compiled != null;
        }

        @Nullable
        public RenderTypeGraph graph() {
            return graph;
        }

        @Nullable
        public CompiledShaderGraph compiled() {
            return compiled;
        }

        public String errorMessage() {
            return errorMessage;
        }

        @Nullable
        public LDShaderInstance variant(ShaderPrograms.Variant variant) {
            if (compiled == null || failed.contains(variant)) {
                return null;
            }
            LDShaderInstance existing = variants.get(variant);
            if (existing != null) {
                return existing;
            }
            LDShaderInstance built = buildVariant(compiled, variant);
            if (built == null) {
                failed.add(variant);
                return null;
            }
            variants.put(variant, built);
            return built;
        }

        void close() {
            if (!variants.isEmpty()) {
                variants.values().forEach(LDShaderInstance::close);
                variants.clear();
                // GL recycles deleted program ids; drop cached uniform locations in both draw paths.
                InstanceBatcher.invalidateProgramCache();
                MeshDrawCall.invalidateProgramCache();
            }
            failed.clear();
        }
    }

    @Nullable
    private static LDShaderInstance buildVariant(CompiledShaderGraph compiled, ShaderPrograms.Variant variant) {
        String define;
        VertexFormat format;
        boolean needsCompute = false;
        boolean instanced = false;
        switch (variant) {
            case RIGID -> {
                define = "ES_RIGID";
                format = ESVertexFormats.MESH;
            }
            case RIGID_INSTANCED -> {
                define = "ES_RIGID_INSTANCED";
                format = ESVertexFormats.MESH;
                instanced = true;
            }
            case SKINNED -> {
                define = "ES_SKINNED";
                format = ESVertexFormats.SKINNED;
            }
            case SKINNED_INSTANCED -> {
                define = "ES_SKINNED_INSTANCED";
                format = ESVertexFormats.SKINNED;
                instanced = true;
            }
            case DEFORMED -> {
                define = "ES_DEFORMED";
                format = ESVertexFormats.DEFORMED;
                needsCompute = true;
            }
            case DEFORMED_INSTANCED -> {
                define = "ES_DEFORMED_INSTANCED";
                format = ESVertexFormats.DEFORMED;
                needsCompute = true;
                instanced = true;
            }
            default -> {
                return null;
            }
        }
        if (needsCompute && !GlCaps.canDeformOnGpu()) {
            return null;
        }
        Set<String> defines = Set.of(define);
        String vsh = compiled.vertexSource();
        if (needsCompute) {
            // SSBO requires GLSL 430; upgrade KilaGraph's #version 330 header for the deformed variant
            vsh = vsh.replaceFirst("#version\\s+330", "#version 430");
        }
        String fsh = compiled.fragmentSource();
        ResourceLocation id = DynamicShaderSourceRegistry.shaderId(compiled.contentHash() + "_" + define);
        String json = augmentManifest(KGShaderManifest.json(compiled, id.toString()), needsCompute, instanced, fsh);
        try {
            var provider = new KGShaderResourceProvider(
                    id, json, vsh, fsh, Minecraft.getInstance().getResourceManager());
            return LDShaderInstance.create(provider, id, format, defines);
        } catch (Throwable e) {
            EntityStudio.LOGGER.warn(
                    "[es] failed to build shader graph variant {} ({}): {}", id, define, e.getMessage());
            return null;
        } finally {
            defines.forEach(LDProgramDefineManager::removeProgramDefine);
        }
    }

    /** Adds ES vertex-factory uniforms and optional scene samplers to KilaGraph's generated shader JSON. */
    static String augmentManifest(String baseJson, boolean deformed, String fragmentSource) {
        return augmentManifest(baseJson, deformed, false, fragmentSource);
    }

    static String augmentManifest(String baseJson, boolean deformed, boolean instanced, String fragmentSource) {
        JsonObject root = JsonParser.parseString(baseJson).getAsJsonObject();
        JsonArray uniforms = root.has("uniforms") ? root.getAsJsonArray("uniforms") : new JsonArray();
        Set<String> declaredUniforms = new HashSet<>();
        uniforms.forEach(
                e -> declaredUniforms.add(e.getAsJsonObject().get("name").getAsString()));

        if (instanced) {
            addInts(uniforms, declaredUniforms, "InstanceStride", 5);
        } else {
            addMat4(uniforms, declaredUniforms, "ModelMat");
            addFloats(uniforms, declaredUniforms, "VertexColor", 1f, 1f, 1f, 1f);
            addInts(uniforms, declaredUniforms, "LightCoord", 240, 240);
            addInts(uniforms, declaredUniforms, "OverlayCoord", 0, 10);
            if (deformed) {
                addInts(uniforms, declaredUniforms, "PoolBase", 0);
            }
        }
        root.add("uniforms", uniforms);

        JsonArray samplers = root.has("samplers") ? root.getAsJsonArray("samplers") : new JsonArray();
        Set<String> declaredSamplers = new HashSet<>();
        samplers.forEach(
                e -> declaredSamplers.add(e.getAsJsonObject().get("name").getAsString()));
        if (fragmentSource.contains(ESShaderCompiler.SCENE_COLOR)
                && declaredSamplers.add(ESShaderCompiler.SCENE_COLOR)) {
            JsonObject s = new JsonObject();
            s.addProperty("name", ESShaderCompiler.SCENE_COLOR);
            samplers.add(s);
        }
        if (fragmentSource.contains(ESShaderCompiler.SCENE_DEPTH)
                && declaredSamplers.add(ESShaderCompiler.SCENE_DEPTH)) {
            JsonObject s = new JsonObject();
            s.addProperty("name", ESShaderCompiler.SCENE_DEPTH);
            samplers.add(s);
        }
        root.add("samplers", samplers);
        return root.toString();
    }

    private static void addMat4(JsonArray uniforms, Set<String> declared, String name) {
        if (!declared.add(name)) return;
        JsonObject u = new JsonObject();
        u.addProperty("name", name);
        u.addProperty("type", "matrix4x4");
        u.addProperty("count", 16);
        JsonArray vals = new JsonArray();
        float[] id = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
        for (float v : id) vals.add(v);
        u.add("values", vals);
        uniforms.add(u);
    }

    private static void addFloats(JsonArray uniforms, Set<String> declared, String name, float... values) {
        if (!declared.add(name)) return;
        JsonObject u = new JsonObject();
        u.addProperty("name", name);
        u.addProperty("type", "float");
        u.addProperty("count", values.length);
        JsonArray vals = new JsonArray();
        for (float v : values) vals.add(v);
        u.add("values", vals);
        uniforms.add(u);
    }

    private static void addInts(JsonArray uniforms, Set<String> declared, String name, int... values) {
        if (!declared.add(name)) return;
        JsonObject u = new JsonObject();
        u.addProperty("name", name);
        u.addProperty("type", "int");
        u.addProperty("count", values.length);
        JsonArray vals = new JsonArray();
        for (int v : values) vals.add(v);
        u.add("values", vals);
        uniforms.add(u);
    }
}
