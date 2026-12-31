package com.lowdragmc.entitystudio.client.material;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.material.shadergraph.ESShaderCompiler;
import com.lowdragmc.entitystudio.client.render.ESVertexFormats;
import com.lowdragmc.entitystudio.client.render.GlCaps;
import com.lowdragmc.entitystudio.client.render.HullSampler;
import com.lowdragmc.entitystudio.client.render.InstanceBatcher;
import com.lowdragmc.entitystudio.client.render.MeshDrawCall;
import com.lowdragmc.entitystudio.client.render.light.LevelLightVolume;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData;
import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialParam;
import com.lowdragmc.entitystudio.core.material.MaterialParamType;
import com.lowdragmc.entitystudio.core.material.ShaderDescription;
import com.lowdragmc.entitystudio.runtime.material.RuntimeMaterials;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.FileUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceProvider;
import net.neoforged.neoforge.client.ClientHooks;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;

/**
 * The client half of the shader registry: each shader's {@link ShaderProgram}, and the programs
 * built from it — one per way a vertex reaches the screen (design doc 48 §5.3).
 *
 * <p>A program is put together here, not shipped. The vertex stage is one of ours ({@link Variant}); the fragment
 * stage is the shader's own; the program's description — which samplers and uniforms it has — is written from the
 * shader's parameter list, so a shader declares a parameter once and its GLSL reads a uniform of that name. Vanilla's
 * {@code ShaderInstance} reads a description from a resource, so it is handed one from memory.
 *
 * <p>Built on first use and kept until the resources reload, or until the shader's GLSL is
 * registered again. A program that does not compile or does not link is remembered as missing — a log
 * line for each way it was asked to draw — and the drawer then draws that material with {@code es:lit}
 * rather than not at all; but for a {@link Purpose#REFRACTION}, which only that program can draw.
 */
public final class ShaderPrograms {

    /** What a program draws of a surface: another fragment stage over the same vertices, so one program each. */
    public enum Purpose {
        /** The surface itself. */
        SURFACE,
        /**
         * The surface with what its graph has for shader packs, of which part (its glow, its depth) goes over what a
         * pack's program drew. Only a shader that {@linkplain ShaderProgram#besidePack() differs} there has one.
         */
        BESIDE_PACK,
        /**
         * How far what is seen through it is moved, for the picture to be bent by once it is finished ({@code
         * Refraction}). Only a {@linkplain ShaderProgram#refracts() refracting} shader has one.
         */
        REFRACTION
    }

    /** Where a vertex comes from, and whether the draw is one subject or a crowd — one program each. */
    public enum Variant {
        RIGID("es_mesh", ESVertexFormats.MESH, false),
        SKINNED("es_skinned", ESVertexFormats.SKINNED, false),
        DEFORMED("es_deformed", ESVertexFormats.DEFORMED, true),
        RIGID_INSTANCED("es_mesh_instanced", ESVertexFormats.MESH, false),
        SKINNED_INSTANCED("es_skinned_instanced", ESVertexFormats.SKINNED, false),
        DEFORMED_INSTANCED("es_deformed_instanced", ESVertexFormats.DEFORMED, true);

        final String vertex;
        final VertexFormat format;
        /** GLSL 4.30 — reads the deformation pool as a storage buffer; absent without compute. */
        final boolean needsCompute;

        Variant(String vertex, VertexFormat format, boolean needsCompute) {
            this.vertex = vertex;
            this.format = format;
            this.needsCompute = needsCompute;
        }

        public VertexFormat format() {
            return format;
        }

        public boolean needsCompute() {
            return needsCompute;
        }

        public boolean instanced() {
            return this == RIGID_INSTANCED || this == SKINNED_INSTANCED || this == DEFORMED_INSTANCED;
        }

        /** The define {@code es_vertex.glsl} picks this way of fetching a vertex by: {@code ES_RIGID} and so on. */
        public String define() {
            return "ES_" + name();
        }

        /** Whether {@code es_vertex.glsl} declares this per-subject uniform in this variant. */
        private boolean declares(String uniform) {
            return switch (uniform) {
                case "InstanceStride", "InstanceBase" -> instanced();
                case "PoolBase" -> needsCompute && !instanced();
                default -> !instanced();
            };
        }

        public static Variant of(MeshRenderData.Binding binding, boolean instanced) {
            return switch (binding) {
                case RIGID -> instanced ? RIGID_INSTANCED : RIGID;
                case SKINNED -> instanced ? SKINNED_INSTANCED : SKINNED;
                case DEFORMED -> instanced ? DEFORMED_INSTANCED : DEFORMED;
            };
        }
    }

    private static final Map<String, ShaderProgram> PROGRAMS = new ConcurrentHashMap<>();
    /**
     * Samplers a program may declare. Vanilla binds a program's samplers to units 0, 1, 2… in order and
     * tracks twelve ({@code GlStateManager.TEXTURES}); one past that throws mid-draw.
     */
    public static final int MAX_SAMPLERS = 12;
    /**
     * Built programs by shader id, with the GLSL they were built from — a registration after the build
     * is noticed by that, so an add-on that registers late is not drawn with what came before it. A slot
     * holds {@link #FAILED} once a build has failed. Render thread only.
     */
    private static final Map<String, Built> BUILT = new HashMap<>();

    private static int epoch;

    /** How many times built programs have been thrown away: what a kept pass compares ({@code MaterialPassCache}). */
    public static int epoch() {
        return epoch;
    }

    private static final Object FAILED = new Object();

    /** @param slots one for each purpose and variant ({@link #slot}) */
    private record Built(@Nullable ShaderProgram from, Object[] slots) {

        private static final int VARIANTS = Variant.values().length;
        private static final int SLOTS = Purpose.values().length * VARIANTS;

        static int slot(Purpose purpose, Variant variant) {
            return purpose.ordinal() * VARIANTS + variant.ordinal();
        }
    }

    /** The uniforms every variant may declare, with vanilla's JSON type, count and default. */
    private static final Map<String, UniformSpec> BASE_UNIFORMS = new LinkedHashMap<>();
    /** Vanilla's own uniforms a fragment may read, filled as vanilla fills them for its shaders. */
    private static final Map<String, UniformSpec> VANILLA_UNIFORMS = new LinkedHashMap<>();

    static {
        base("ModelViewMat", UniformSpec.matrix());
        base("ModelMat", UniformSpec.matrix());
        base("ProjMat", UniformSpec.matrix());
        base("ColorModulator", UniformSpec.floats(1f, 1f, 1f, 1f));
        base("VertexColor", UniformSpec.floats(1f, 1f, 1f, 1f));
        base("LightCoord", UniformSpec.ints(240, 240));
        base("OverlayCoord", UniformSpec.ints(0, 10));
        base("Light0_Direction", UniformSpec.floats(0f, 0f, 0f));
        base("Light1_Direction", UniformSpec.floats(0f, 0f, 0f));
        base("FogStart", UniformSpec.floats(0f));
        base("FogEnd", UniformSpec.floats(1f));
        base("FogColor", UniformSpec.floats(0f, 0f, 0f, 0f));
        base("FogShape", UniformSpec.ints(0));
        base(ESShaderCompiler.ALPHA_CUTOFF, UniformSpec.floats(0.1f));
        base(ESShaderCompiler.EMISSION_MODE, UniformSpec.ints(0));
        base("PoolBase", UniformSpec.ints(0));
        base("InstanceStride", UniformSpec.ints(5));
        base("InstanceBase", UniformSpec.ints(0));
        VANILLA_UNIFORMS.put("TextureMat", UniformSpec.matrix());
        VANILLA_UNIFORMS.put("GlintAlpha", UniformSpec.floats(1f));
        VANILLA_UNIFORMS.put("GameTime", UniformSpec.floats(0f));
        VANILLA_UNIFORMS.put("ScreenSize", UniformSpec.floats(1f, 1f));

        // the built-ins, here rather than from client setup: the first resource load builds the lit
        // programs, and it can run before client setup does
        register(
                BuiltinShaders.LIT,
                ShaderProgram.builder(own("es_lit")).wholeUnderPack().build());
        register(
                BuiltinShaders.UNLIT,
                ShaderProgram.builder(own("es_unlit"))
                        .pack(ShaderProgram.PackProgram.OWN, null)
                        .wholeUnderPack()
                        .build());
        register(
                BuiltinShaders.LIT_DECAL,
                ShaderProgram.builder(own("es_lit")).wholeUnderPack().build());
        // vanilla's armorEntityGlint, piece by piece: its texture matrix (ENTITY_GLINT_TEXTURING) and
        // its blend (GLINT_TRANSPARENCY). Depth is the shader's own declaration — see RuntimeMaterials
        register(
                RuntimeMaterials.GLINT,
                ShaderProgram.builder(own("es_glint"))
                        .setup(
                                () -> {
                                    RenderStateShard.setupGlintTexturing(0.16f);
                                    RenderSystem.enableBlend();
                                    RenderSystem.blendFuncSeparate(
                                            GlStateManager.SourceFactor.SRC_COLOR,
                                            GlStateManager.DestFactor.ONE,
                                            GlStateManager.SourceFactor.ZERO,
                                            GlStateManager.DestFactor.ONE);
                                },
                                () -> {
                                    RenderSystem.resetTextureMatrix();
                                    RenderSystem.defaultBlendFunc();
                                })
                        .pack(ShaderProgram.PackProgram.GLINT, null)
                        // entityGlintDirect, not armorEntityGlint: the armor one carries the view-offset layering
                        // armorCutoutNoCull has and the fallback's entityCutoutNoCull base does not, so its EQUAL
                        // depth test would never pass over our base
                        .cpuFallback((texture, blends) -> RenderType.entityGlintDirect())
                        .build());
    }

    private static ResourceLocation own(String path) {
        return ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, path);
    }

    private ShaderPrograms() {}

    private static void base(String name, UniformSpec spec) {
        BASE_UNIFORMS.put(name, spec);
    }

    /**
     * The uniforms {@code es_vertex.glsl} reads a subject's transform, tint, light and pool offset through, by the
     * variant rather than by the text: the include names every variant's, and a uniform described that the program
     * lacks is a warning from vanilla for each program built.
     */
    private static final Set<String> SUBJECT_UNIFORMS = Set.of(
            "ModelMat", "VertexColor", "LightCoord", "OverlayCoord", "PoolBase", "InstanceStride", "InstanceBase");

    /**
     * Adds the per-subject uniforms of our vertex stage the variant declares to a program's description, those not
     * declared already — for a program whose description is not written here (a shader graph's).
     */
    public static void describeSubjectUniforms(Variant variant, JsonArray uniforms, Set<String> declared) {
        for (String name : SUBJECT_UNIFORMS) {
            if (variant.declares(name) && declared.add(name)) {
                uniforms.add(BASE_UNIFORMS.get(name).json(name));
            }
        }
    }

    /**
     * Registers a shader's GLSL — from client setup, beside {@code Shaders.register}. Registering again
     * replaces it; programs already built from the old GLSL are rebuilt at their next draw.
     */
    public static void register(ShaderDescription shader, ShaderProgram program) {
        PROGRAMS.put(shader.id(), program);
        memoEpoch = -1;
    }

    /**
     * The GLSL of shaders found rather than registered ({@code Shaders.Source}): asked, in the order added, for a
     * shader no GLSL is registered for. A shader graph's program is its compiled graph's (doc 77 §3.1).
     */
    @FunctionalInterface
    public interface Source {

        /** The shader's program, or null when the shader is not one of this source's. */
        @Nullable
        ShaderProgram find(ShaderDescription shader);
    }

    private static final List<Source> SOURCES = new java.util.concurrent.CopyOnWriteArrayList<>();

    public static void addSource(Source source) {
        SOURCES.add(source);
    }

    /** The shader's GLSL, or {@code es:lit}'s for a shader whose GLSL this client does not have. */
    public static ShaderProgram program(ShaderDescription shader) {
        ShaderProgram program = own(shader);
        return program != null ? program : PROGRAMS.get(BuiltinShaders.LIT_ID);
    }

    @Nullable
    private static ShaderProgram own(ShaderDescription shader) {
        ShaderProgram program = PROGRAMS.get(shader.id());
        for (int i = 0; program == null && i < SOURCES.size(); i++) {
            program = SOURCES.get(i).find(shader);
        }
        return program;
    }

    /**
     * The program for drawing that shader that way, built now if it has not been — or null when it
     * cannot be: no GLSL registered, it did not link, or the variant needs compute this client lacks.
     */
    @Nullable
    public static ShaderInstance get(ShaderDescription shader, Variant variant) {
        return get(shader, Purpose.SURFACE, variant);
    }

    /** {@link #get(ShaderDescription, Variant)} of the program for {@code purpose}; null too when it has none. */
    @Nullable
    public static ShaderInstance get(ShaderDescription shader, Purpose purpose, Variant variant) {
        RenderSystem.assertOnRenderThread();
        Built built = built(shader);
        int at = Built.slot(purpose, variant);
        Object slot = built.slots()[at];
        if (slot == null) {
            ShaderInstance made = build(
                    shader,
                    built.from(),
                    purpose,
                    variant,
                    Minecraft.getInstance().getResourceManager());
            slot = made == null ? FAILED : made;
            built.slots()[at] = slot;
        }
        return slot == FAILED ? null : (ShaderInstance) slot;
    }

    /**
     * The shader's built programs, as {@link #own} has its GLSL now; asked by id once a frame per shader, and by
     * identity after that ({@link #MEMO_SIZE}).
     */
    private static Built built(ShaderDescription shader) {
        int frame = ESFrameDriver.drawnFrame();
        if (frame != memoFrame || epoch != memoEpoch) {
            forgetMemo(frame);
        }
        for (int i = 0; i < MEMO_SIZE; i++) {
            if (memoShaders[i] == shader) {
                return memoBuilt[i];
            }
        }
        ShaderProgram current = own(shader);
        Built built = BUILT.get(shader.id());
        if (built == null || built.from() != current) {
            if (built != null) {
                close(built);
                forgetMemo(frame);
            }
            built = new Built(current, new Object[Built.SLOTS]);
            BUILT.put(shader.id(), built);
        }
        memoShaders[memoNext] = shader;
        memoBuilt[memoNext] = built;
        memoNext = (memoNext + 1) % MEMO_SIZE;
        return built;
    }

    private static void forgetMemo(int frame) {
        Arrays.fill(memoShaders, null);
        Arrays.fill(memoBuilt, null);
        memoNext = 0;
        memoFrame = frame;
        memoEpoch = epoch;
    }

    /**
     * {@link #built} for the shaders asked about this frame, found by identity, the oldest replaced when it is full.
     * Asked once per section drawn and once per group flushed, the two lookups by id were a tenth of the render thread
     * in a level of two thousand sections (doc 79 §6.12); a frame draws a handful of shaders. Only for a frame: a shader
     * graph's program is noticed changed only when its {@link Source} is asked, and a registration is not announced.
     * Not by {@code System.identityHashCode}, measured slow enough here to undo the saving.
     */
    private static final int MEMO_SIZE = 8;

    private static final ShaderDescription[] memoShaders = new ShaderDescription[MEMO_SIZE];
    private static final Built[] memoBuilt = new Built[MEMO_SIZE];
    private static int memoNext;
    private static int memoFrame;
    private static int memoEpoch = -1;

    /**
     * Throws every built program away — the resources reloaded, so the GLSL may have changed — and
     * builds the built-in lit ones again at once, with the reload's own resources, so a client whose
     * GPU path is broken says so at load rather than at the first character.
     */
    public static void rebuild(ResourceProvider provider) {
        RenderSystem.assertOnRenderThread();
        // every built program freed first. Not from ESRenderCaches: a program is not a session's data,
        // and vanilla keeps its own across a logout for the same reason
        BUILT.values().forEach(ShaderPrograms::close);
        BUILT.clear();
        epoch++;
        ShaderDescription lit = BuiltinShaders.LIT;
        Object[] slots = new Object[Built.SLOTS];
        for (Variant variant : Variant.values()) {
            ShaderInstance made = build(lit, PROGRAMS.get(lit.id()), Purpose.SURFACE, variant, provider);
            slots[Built.slot(Purpose.SURFACE, variant)] = made == null ? FAILED : made;
        }
        BUILT.put(lit.id(), new Built(PROGRAMS.get(lit.id()), slots));
    }

    /**
     * Deletes a shader's programs, on a resource reload or when its GLSL was registered again. GL hands their names to
     * the next programs made, so a uniform location cached against one would answer for the wrong program: the caches
     * keyed on a program name go with them.
     */
    private static void close(Built built) {
        for (Object slot : built.slots()) {
            if (slot instanceof ShaderInstance instance) {
                instance.close();
            }
        }
        InstanceBatcher.invalidateProgramCache();
        MeshDrawCall.invalidateProgramCache();
        LevelLightVolume.invalidateProgramCache();
        HullSampler.invalidateProgramCache();
        epoch++;
    }

    @Nullable
    private static ShaderInstance build(
            ShaderDescription shader,
            @Nullable ShaderProgram program,
            Purpose purpose,
            Variant variant,
            ResourceProvider resources) {
        if (variant.needsCompute && !GlCaps.canDeformOnGpu()) {
            return null;
        }
        if (program == null || purpose == Purpose.REFRACTION && !program.refracts()) {
            return null;
        }
        if (program.generated() != null) {
            return linked(shader, purpose, variant, program.generated().build(purpose, variant));
        }
        // Everything inside the try, the names included: a shader id an add-on registered with a
        // capital letter makes no ResourceLocation, and that has to be "not available", not a crash
        try {
            String name = shader.id().replace(':', '/') + "/" + variant.name().toLowerCase();
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "generated/" + name);
            ResourceLocation jsonLocation = ResourceLocation.fromNamespaceAndPath(
                    EntityStudio.MODID, "shaders/core/generated/" + name + ".json");
            String vertexSources = withImports(resources, stageFile(own(variant.vertex), ".vsh"), new HashMap<>());
            Map<ResourceLocation, String> fragmentFiles = new LinkedHashMap<>();
            String fragmentSources = withImports(resources, stageFile(program.fragment(), ".fsh"), fragmentFiles);
            Stages stages = stages(shader, program, variant, resources, fragmentFiles, fragmentSources);
            JsonObject description =
                    describe(shader, variant, stages, vertexSources + fragmentSources, fragmentSources);
            if (description.getAsJsonArray("samplers").size() > MAX_SAMPLERS) {
                EntityStudio.LOGGER.warn(
                        "[studio] shader '{}' samples {} textures; a program here can bind {}",
                        shader.id(),
                        description.getAsJsonArray("samplers").size(),
                        MAX_SAMPLERS);
                return null;
            }
            Map<ResourceLocation, byte[]> served = new HashMap<>();
            stages.sources().forEach((file, text) -> served.put(file, text.getBytes(StandardCharsets.UTF_8)));
            served.put(jsonLocation, description.toString().getBytes(StandardCharsets.UTF_8));
            ResourceProvider withDescription = location -> {
                byte[] bytes = served.get(location);
                return bytes != null
                        ? Optional.of(new Resource(
                                Minecraft.getInstance().getVanillaPackResources(),
                                () -> new ByteArrayInputStream(bytes)))
                        : resources.getResource(location);
            };
            return linked(shader, purpose, variant, new ShaderInstance(withDescription, id, variant.format));
        } catch (Exception e) {
            EntityStudio.LOGGER.warn("[studio] shader '{}' ({}) unavailable", shader.id(), variant, e);
            return null;
        }
    }

    private static ResourceLocation stageFile(ResourceLocation stage, String extension) {
        return ResourceLocation.fromNamespaceAndPath(
                stage.getNamespace(), "shaders/core/" + stage.getPath() + extension);
    }

    /**
     * The stages a program is built from, as its description names them, and the text served for those not read as
     * they are from the resources.
     */
    private record Stages(ResourceLocation vertex, ResourceLocation fragment, Map<ResourceLocation, String> sources) {}

    /** The number the next fragment stage made here is named with: vanilla keeps a compiled stage by its name. */
    private static int stagesMade;

    /**
     * The variant's vertex stage and the shader's fragment stage, or for a shader whose parameters read the drawn
     * object's custom primitive data, the two made to read it: the vertex stage with the count defined, and the
     * fragment stage with those parameters' declarations replaced in whichever of its files they are
     * ({@link CustomDataGlsl}). The fragment stage keeps the directory of its file, so relative imports find theirs.
     */
    private static Stages stages(
            ShaderDescription shader,
            ShaderProgram program,
            Variant variant,
            ResourceProvider resources,
            Map<ResourceLocation, String> fragmentFiles,
            String fragmentSources)
            throws IOException {
        Stages plain = new Stages(own(variant.vertex), program.fragment(), Map.of());
        int texels = shader.customPrimitiveDataTexels();
        if (texels == 0) {
            return plain;
        }
        Map<String, MaterialParam> reads = new LinkedHashMap<>();
        for (MaterialParam param : shader.params()) {
            // one named as a framework uniform is ignored, as describe() ignores any such parameter and says so
            if (param.usesCustomPrimitiveData() && !isFrameworkName(param.name())) {
                reads.put(param.name(), param);
            }
        }
        ResourceLocation fragmentFile = stageFile(program.fragment(), ".fsh");
        ResourceLocation fragment = program.fragment().withSuffix(".custom_data_" + stagesMade);
        Map<ResourceLocation, String> sources = new HashMap<>();
        Set<String> replaced = new HashSet<>();
        fragmentFiles.forEach((file, text) -> {
            String made = CustomDataGlsl.declarationsReplaced(text, reads.keySet(), replaced);
            if (file.equals(fragmentFile)) {
                sources.put(stageFile(fragment, ".fsh"), made);
            } else if (!made.equals(text)) {
                sources.put(file, made);
            }
        });
        for (String name : reads.keySet()) {
            if (!replaced.contains(name) && mentions(fragmentSources, name)) {
                EntityStudio.LOGGER.warn(
                        "[studio] shader '{}' reads '{}' from the drawn object's custom primitive data, but its"
                                + " fragment stage has no line declaring it alone, as `uniform <type> {};`: it reads 0",
                        shader.id(),
                        name,
                        name);
            }
        }
        if (replaced.isEmpty()) {
            return plain;
        }
        stagesMade++;
        ResourceLocation vertex = own(variant.vertex + "_custom_data_" + texels);
        sources.put(
                stageFile(vertex, ".vsh"),
                CustomDataGlsl.vertexStage(read(resources, stageFile(own(variant.vertex), ".vsh")), texels));
        List<MaterialParam> readHere = new ArrayList<>();
        reads.forEach((name, param) -> {
            if (replaced.contains(name)) {
                readHere.add(param);
            }
        });
        sources.put(
                ResourceLocation.parse(CustomDataGlsl.INCLUDE).withPrefix("shaders/include/"),
                CustomDataGlsl.fragmentInclude(texels, variant.define(), readHere));
        return new Stages(vertex, fragment, sources);
    }

    /** Whether it is a sampler or uniform the program has whatever the shader: a parameter so named is ignored. */
    private static boolean isFrameworkName(String name) {
        return name.equals("Sampler1")
                || name.equals("Sampler2")
                || BASE_UNIFORMS.containsKey(name)
                || VANILLA_UNIFORMS.containsKey(name);
    }

    /**
     * The instance if its program linked. ShaderInstance hands back an instance whose program the driver refused to
     * LINK, and every draw with it then fails silently with GL_INVALID_OPERATION — so ask.
     */
    @Nullable
    private static ShaderInstance linked(
            ShaderDescription shader, Purpose purpose, Variant variant, @Nullable ShaderInstance instance) {
        if (instance == null) {
            return null;
        }
        String way = purpose == Purpose.SURFACE ? variant.name() : variant + " " + purpose;
        if (GL20.glGetProgrami(instance.getId(), GL20.GL_LINK_STATUS) != GL11.GL_TRUE) {
            EntityStudio.LOGGER.warn(
                    "[studio] shader '{}' ({}) did not link: {}",
                    shader.id(),
                    way,
                    GL20.glGetProgramInfoLog(instance.getId()));
            instance.close();
            return null;
        }
        // the level light's samplers and the hull's are none of the description's, so vanilla never points them
        // anywhere (doc 82)
        LevelLightVolume.pointSamplers(instance.getId());
        HullSampler.pointSampler(instance.getId());
        EntityStudio.LOGGER.info("[studio] shader '{}' ({}) ready", shader.id(), way);
        return instance;
    }

    /**
     * The program's description as vanilla's JSON: the shader's fragment over our vertex stage, the
     * lightmap and overlay samplers the vertex stage reads, then one sampler per texture parameter and
     * one uniform per other parameter.
     *
     * <p>A uniform is declared only when the GLSL, with its {@code #moj_import}s, mentions it: vanilla looks every
     * declared one up after linking and logs each it cannot find, so declaring the whole contract would print a page
     * of warnings per program. It still logs a uniform the source names and the linker then drops (an unlit fragment
     * never reads the lit colour, so the light directions the vertex stage spends on it go) — a line per such uniform
     * per build, and true.
     *
     * <p>A parameter read from the drawn object's custom primitive data is no uniform: it is the object's, read where
     * the stages put it ({@link #stages}).
     */
    private static JsonObject describe(
            ShaderDescription shader, Variant variant, Stages stages, String sources, String fragmentSources) {
        JsonObject json = new JsonObject();
        json.addProperty("vertex", stages.vertex().toString());
        json.addProperty("fragment", stages.fragment().toString());
        JsonArray samplers = new JsonArray();
        JsonArray uniforms = new JsonArray();
        Set<String> declared = new HashSet<>();
        for (String sampler : new String[] {"Sampler1", "Sampler2"}) {
            if (mentions(sources, sampler)) {
                samplers.add(sampler(sampler));
                declared.add(sampler);
            }
        }
        BASE_UNIFORMS.forEach((name, spec) -> {
            boolean declares = SUBJECT_UNIFORMS.contains(name) ? variant.declares(name) : mentions(sources, name);
            if (declares && declared.add(name)) {
                uniforms.add(spec.json(name));
            }
        });
        VANILLA_UNIFORMS.forEach((name, spec) -> {
            if (mentions(sources, name) && declared.add(name)) {
                uniforms.add(spec.json(name));
            }
        });
        for (MaterialParam param : shader.params()) {
            String name = param.name();
            // Material parameters are declared for the fragment stage; checking the vertex stage would
            // false-match vertex attributes like `in vec3 Normal`.
            if (name.equals(shader.tintParam()) || !mentions(fragmentSources, name)) {
                continue;
            }
            if (!declared.add(name)) {
                EntityStudio.LOGGER.warn(
                        "[studio] shader '{}' declares a parameter '{}' that is one of the framework's own; ignored",
                        shader.id(),
                        name);
                continue;
            }
            if (param.usesCustomPrimitiveData()) {
                continue;
            }
            if (param.type() == MaterialParamType.TEXTURE) {
                samplers.add(sampler(name));
                if (mentions(sources, name + "Rect") && declared.add(name + "Rect")) {
                    uniforms.add(UniformSpec.floats(0f, 0f, 1f, 1f).json(name + "Rect"));
                }
            } else {
                uniforms.add(UniformSpec.of(param).json(name));
            }
        }
        json.add("samplers", samplers);
        json.add("uniforms", uniforms);
        return json;
    }

    private static JsonObject sampler(String name) {
        JsonObject sampler = new JsonObject();
        sampler.addProperty("name", name);
        return sampler;
    }

    /** Whether the GLSL names it as a whole word — a parameter called {@code Color} is not {@code vertexColor}. */
    private static boolean mentions(String sources, String name) {
        return Pattern.compile("\\b" + Pattern.quote(name) + "\\b")
                .matcher(sources)
                .find();
    }

    /**
     * A shader file with the text of everything it imports appended, nested imports included, resolved
     * the way the program's own compile resolves them ({@code ShaderInstance} through NeoForge's
     * {@code ClientHooks.getShaderImportLocation}): {@code <file.glsl>} from {@code shaders/include/},
     * {@code "file.glsl"} beside the shader — so a parameter used only inside an include is still declared.
     *
     * @param files filled with each file's own text, the shader's first
     */
    private static String withImports(
            ResourceProvider resources, ResourceLocation file, Map<ResourceLocation, String> files) throws IOException {
        StringBuilder all = new StringBuilder();
        String text = read(resources, file);
        files.put(file, text);
        appendWithImports(resources, text, FileUtil.getFullResourcePath(file.getPath()), files, all);
        return all.toString();
    }

    private static void appendWithImports(
            ResourceProvider resources,
            String source,
            String basePath,
            Map<ResourceLocation, String> files,
            StringBuilder all) {
        all.append(source).append('\n');
        Matcher imports = IMPORT.matcher(source);
        while (imports.find()) {
            boolean relative = imports.group(2) != null;
            ResourceLocation file;
            try {
                file = ClientHooks.getShaderImportLocation(
                        basePath, relative, relative ? imports.group(2) : imports.group(1));
            } catch (RuntimeException unparsable) {
                continue; // the compiler will say so, with the line
            }
            if (files.containsKey(file)) {
                continue;
            }
            try {
                String text = read(resources, file);
                files.put(file, text);
                appendWithImports(resources, text, basePath, files, all);
            } catch (IOException missing) {
                // the compiler will say so, with the line; the scan only loses the names in it
            }
        }
    }

    private static final Pattern IMPORT = Pattern.compile("#moj_import\\s*(?:<([^>]+)>|\"([^\"]+)\")");

    private static String read(ResourceProvider resources, ResourceLocation location) throws IOException {
        try (InputStream in = resources.getResourceOrThrow(location).open()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** A uniform as vanilla's JSON declares it. */
    private record UniformSpec(String type, float[] values) {

        static UniformSpec matrix() {
            return new UniformSpec("matrix4x4", new float[] {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1});
        }

        static UniformSpec floats(float... values) {
            return new UniformSpec("float", values);
        }

        static UniformSpec ints(float... values) {
            return new UniformSpec("int", values);
        }

        static UniformSpec of(MaterialParam param) {
            return switch (param.type()) {
                case INT -> ints(param.defaultValue().asInt());
                case BOOL -> ints(param.defaultValue().asBool() ? 1 : 0);
                default -> floats(param.defaultValue().floats());
            };
        }

        JsonObject json(String name) {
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
            return uniform;
        }
    }
}
