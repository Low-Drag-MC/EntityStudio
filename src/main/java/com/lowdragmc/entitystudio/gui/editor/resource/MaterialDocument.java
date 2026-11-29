package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.client.material.shadergraph.ESShaderGraph;
import com.lowdragmc.entitystudio.client.material.shadergraph.ESShaderGraphRuntime;
import com.lowdragmc.entitystudio.client.material.shadergraph.ShaderGraphPasses;
import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.Material;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialParam;
import com.lowdragmc.entitystudio.core.material.MaterialParamType;
import com.lowdragmc.entitystudio.core.material.MaterialType;
import com.lowdragmc.entitystudio.core.material.MaterialTypes;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.RenderState;
import com.lowdragmc.entitystudio.core.material.RenderStateOverrides;
import com.lowdragmc.entitystudio.core.material.ShaderDescription;
import com.lowdragmc.entitystudio.core.material.Shaders;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.core.material.TextureSource;
import com.lowdragmc.entitystudio.core.material.TextureSourceType;
import com.lowdragmc.entitystudio.core.material.TextureSourceTypes;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.gui.editor.input.StructureChanging;
import com.lowdragmc.entitystudio.runtime.material.ShaderGraphMaterial;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph;
import com.lowdragmc.kilagraph.rendertype.compiler.CompiledShaderGraph;
import com.lowdragmc.kilagraph.rendertype.compiler.GlslType;
import com.lowdragmc.kilagraph.rendertype.compiler.MaterialUniformLayout;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.HDRColorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import com.lowdragmc.lowdraglib2.math.HDRColor;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector4f;

/**
 * A material as the editor edits it: rows generated from the shader's parameter schema, plus the render state a
 * material may override (doc 26 §C.3.5). Unity's material inspector and Unreal's material instance panel are both
 * built this way; a fixed list of fields, as this class once was, needs a new field for every parameter a
 * hand-written shader declares.
 *
 * <p>Values are edited as effective values (what the material draws with) and stored as overrides: a value set back
 * to the shader's default is an override no more, and {@link #toData} hands out a material that says only what
 * differs from its shader.
 *
 * <p>Switching the shader changes which rows exist, which is what {@link StructureChanging} is for: the host rebuilds
 * the rows from the new schema. Overrides already recorded are kept, as {@link MaterialData#withShader} keeps them.
 */
public final class MaterialDocument implements IConfigurable, StructureChanging {

    /**
     * Where a texture parameter's pixels come from, as its Source row offers it: a texture file by name
     * ({@link #FILE}), or a registered kind of {@link TextureSource} by id, every kind in {@link TextureSourceTypes},
     * an add-on's included (doc 48 §5.1).
     */
    public record SourceChoice(String typeId) {
        public static final SourceChoice FILE = new SourceChoice("");

        public boolean isFile() {
            return typeId.isEmpty();
        }
    }

    /** Which kind of material this is, as the Type row offers it: every kind in {@link MaterialTypes} (doc 48 §5.2). */
    public record KindChoice(String typeId) {}

    private final String name;
    /** The kind; {@code es:shader} for a {@link MaterialData}, whose rows are the rest of this class. */
    private String typeId = MaterialTypes.SHADER.id();
    /**
     * The settings of any other kind, as its own rows edit them: a copy, never the library's, and always an
     * {@link IConfigurable} (a kind that draws no rows of its own is not offered).
     */
    @Nullable
    private Material configured;
    /** A material of a kind this build lacks, or cannot edit: shown, never edited, saved back as it was read. */
    @Nullable
    private Material unknown;
    /** A kind's settings switched away from, so switching back restores them. */
    private final Map<String, Material> rememberedKinds = new HashMap<>();

    private String shaderRef = BuiltinShaders.LIT_ID;
    private final Map<String, MaterialValue> params = new LinkedHashMap<>();
    /**
     * The source a texture parameter is bound to, as the rows edit it: a copy the source's own rows write into,
     * turned back into a binding by {@link #toData}. Keyed by parameter name; a parameter bound to a file or to
     * nothing is not here.
     */
    private final Map<String, TextureSource> editingSources = new HashMap<>();

    @Nullable
    private BlendMode blend;

    @Nullable
    private Boolean twoSided;

    @Nullable
    private Float cutoff;
    /** A texture name typed while the source was something else, so switching back restores it. */
    private final Map<String, String> rememberedFiles = new HashMap<>();
    /** A source set up and then switched away from, by parameter and kind, so switching back restores it. */
    private final Map<String, TextureSource> rememberedSources = new HashMap<>();

    @Nullable
    private Runnable onStructureChanged;

    private MaterialDocument(String name) {
        this.name = name;
    }

    /** A document over any kind of material. */
    public static MaterialDocument of(Material material) {
        if (material instanceof MaterialData data) {
            return of(data);
        }
        MaterialDocument document = new MaterialDocument(material.name());
        document.typeId = material.materialType().id();
        // the copy through the kind's own codec: whatever the kind is, the library's object stays untouched
        MaterialType<?> type = MaterialTypes.byId(document.typeId);
        Material copy = type == null ? null : type.read(material.name(), MaterialTypes.write(material));
        if (copy instanceof IConfigurable) {
            document.configured = copy;
        } else {
            document.unknown = material;
        }
        return document;
    }

    public static MaterialDocument of(MaterialData data) {
        MaterialDocument document = new MaterialDocument(data.name());
        document.shaderRef = data.shaderRef();
        document.params.putAll(data.params());
        data.params().forEach((parameter, value) -> {
            TextureSource source = value.type() == MaterialParamType.TEXTURE
                    ? value.asTexture().source()
                    : null;
            if (source != null) {
                document.editingSources.put(parameter, source.copy());
            }
        });
        document.blend = data.state().blend();
        document.twoSided = data.state().twoSided();
        document.cutoff = data.state().cutoff();
        return document;
    }

    /** The material this describes, of whichever kind it is. */
    public Material toMaterial() {
        if (configured != null && !typeId.equals(MaterialTypes.SHADER.id())) {
            return configured.withName(name);
        }
        if (unknown != null) {
            return unknown;
        }
        return toData();
    }

    /** The shader part this describes: only what differs from the shader is carried. */
    public MaterialData toData() {
        if (Shaders.byId(shaderRef) == null) {
            // a shader this build lacks: its defaults are unknown, so every override is kept as it was
            Map<String, MaterialValue> kept = new LinkedHashMap<>();
            params.forEach((parameter, value) -> kept.put(parameter, current(parameter, value)));
            return new MaterialData(name, shaderRef, kept, new RenderStateOverrides(blend, twoSided, cutoff));
        }
        MaterialData material = MaterialData.defaultMaterial(name).withShader(shaderRef);
        for (Map.Entry<String, MaterialValue> entry : params.entrySet()) {
            MaterialParam declared = material.shader().param(entry.getKey());
            if (declared != null && declared.type() != entry.getValue().type()) {
                continue; // an override recorded under a shader that typed the name differently
            }
            material = material.withParam(entry.getKey(), current(entry.getKey(), entry.getValue()));
        }
        // a source the shader binds by default and the rows have been editing: an override when it
        // now differs, agreement (and so nothing stored) when it does not
        for (Map.Entry<String, TextureSource> entry : editingSources.entrySet()) {
            MaterialParam declared = material.shader().param(entry.getKey());
            if (!params.containsKey(entry.getKey())
                    && declared != null
                    && declared.type() == MaterialParamType.TEXTURE
                    && declared.defaultValue().asTexture().isSource()) {
                material =
                        material.withParam(entry.getKey(), MaterialValue.texture(TextureBinding.of(entry.getValue())));
            }
        }
        return material.withBlend(blend).withTwoSided(twoSided).withCutoff(cutoff);
    }

    public String name() {
        return name;
    }

    public String shaderRef() {
        return shaderRef;
    }

    public ShaderDescription shader() {
        return Shaders.resolve(shaderRef);
    }

    /** A parameter as the material draws it: the override, else the shader's default. */
    public MaterialValue effective(MaterialParam param) {
        MaterialValue own = params.get(param.name());
        return current(param.name(), own != null && own.type() == param.type() ? own : param.defaultValue());
    }

    /** A recorded value with a source's rows' edits folded in — the binding as it stands now. */
    private MaterialValue current(String parameter, MaterialValue recorded) {
        TextureSource editing = editingSources.get(parameter);
        return editing != null && recorded.type() == MaterialParamType.TEXTURE
                ? MaterialValue.texture(TextureBinding.of(editing))
                : recorded;
    }

    public RenderState renderState() {
        return toData().renderState();
    }

    @Override
    public void onStructureChanged(Runnable listener) {
        onStructureChanged = listener;
    }

    // ---- the rows

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        List<KindChoice> kinds = editableKinds();
        // a kind this build lacks or cannot edit (this one, or one switched away from) is shown so it can be
        // switched back to, but never offered fresh
        for (String kept : rememberedKinds.keySet()) {
            if (!kinds.contains(new KindChoice(kept))) {
                kinds.add(new KindChoice(kept));
            }
        }
        if (!kinds.contains(new KindChoice(typeId))) {
            kinds.add(new KindChoice(typeId));
        }
        father.addConfigurator(new SelectorConfigurator<>(
                        "es.material.type",
                        () -> new KindChoice(typeId),
                        this::chooseKind,
                        new KindChoice(MaterialTypes.SHADER.id()),
                        false,
                        kinds,
                        MaterialDocument::kindName)
                .setTips("es.material.type.tip"));
        if (!typeId.equals(MaterialTypes.SHADER.id())) {
            if (configured instanceof ShaderGraphMaterial sg) {
                buildShaderGraphConfigurator(father, sg);
            } else if (configured instanceof IConfigurable rows) {
                rows.buildConfigurator(father);
            }
            return;
        }
        List<String> shaders = new ArrayList<>(
                Shaders.all().stream().map(ShaderDescription::id).toList());
        boolean installed = shaders.contains(shaderRef);
        if (!installed) {
            shaders.add(shaderRef);
        }
        father.addConfigurator(new SelectorConfigurator<>(
                        "es.material.shader",
                        () -> shaderRef,
                        id -> {
                            if (id != null && !id.equals(shaderRef)) {
                                shaderRef = id;
                                // a copy of the old shader's default source is not an override under the new one
                                editingSources.keySet().removeIf(parameter -> !params.containsKey(parameter));
                                if (onStructureChanged != null) {
                                    onStructureChanged.run();
                                }
                            }
                        },
                        BuiltinShaders.LIT_ID,
                        false,
                        shaders,
                        MaterialDocument::shaderName)
                .setTips("es.material.shader.tip"));
        if (!installed) {
            return; // its parameters and defaults are unknown here; toData keeps the overrides as they are
        }

        ConfiguratorGroup parameters = new ConfiguratorGroup("es.material.parameters");
        parameters.setCollapse(false);
        for (MaterialParam param : shader().params()) {
            addRows(parameters, param);
        }
        father.addConfigurator(parameters);

        ConfiguratorGroup state = new ConfiguratorGroup("es.material.render_state");
        state.setCollapse(false);
        RenderState defaults = shader().defaults();
        state.addConfigurator(new SelectorConfigurator<>(
                        "es.material.blend",
                        () -> blend != null ? blend : defaults.blend(),
                        value -> blend = value == null || value == defaults.blend() ? null : value,
                        defaults.blend(),
                        false,
                        List.of(BlendMode.values()),
                        EnumAccessor::getEnumDisplayKey)
                .setTips("es.material.blend.tip"));
        state.addConfigurator(new BooleanConfigurator(
                        "es.material.two_sided",
                        () -> twoSided != null ? twoSided : defaults.twoSided(),
                        value -> twoSided = value == null || value == defaults.twoSided() ? null : value,
                        defaults.twoSided(),
                        false)
                .setTips("es.material.two_sided.tip"));
        state.addConfigurator(new NumberConfigurator(
                        "es.material.cutoff",
                        () -> cutoff != null ? cutoff : defaults.cutoff(),
                        value -> {
                            float f = value.floatValue();
                            cutoff = f == defaults.cutoff() ? null : f;
                        },
                        defaults.cutoff(),
                        false)
                .setRange(0f, 1f)
                .setWheel(0.05f)
                .setTips("es.material.cutoff.tip"));
        father.addConfigurator(state);
    }

    /** Inspector for {@link ShaderGraphMaterial}: asset picker dialog, dynamic exposed-variable overrides, and Option C render-state overrides. */
    private void buildShaderGraphConfigurator(ConfiguratorGroup father, ShaderGraphMaterial sg) {
        father.addConfigurator(
                AssetPickers.row("es.material.shader_graph.graph", ESAssetKinds.SHADER_GRAPH, sg::graphRef, ref -> {
                            String next = ref == null ? "" : ref;
                            if (!next.equals(sg.graphRef())) {
                                sg.setGraphRef(next);
                                if (onStructureChanged != null) {
                                    onStructureChanged.run();
                                }
                            }
                        })
                        .setTips("es.material.shader_graph.graph.tip"));

        ESShaderGraphRuntime.Entry entry = ESShaderGraphRuntime.getFresh(sg.graphRef());
        RenderTypeGraph.Settings graphSettings = entry != null && entry.graph() != null
                ? entry.graph().getSettings()
                : RenderTypeGraph.Settings.defaults();

        if (entry != null && entry.graph() != null) {
            Map<String, ESShaderGraph.ExposedVar> vars = new LinkedHashMap<>();
            if (entry.graph() instanceof ESShaderGraph esGraph) {
                for (ESShaderGraph.ExposedVar v : esGraph.exposedVariables()) {
                    vars.putIfAbsent(v.name(), v);
                }
            }
            if (entry.compiled() != null) {
                CompiledShaderGraph compiled = entry.compiled();
                for (Map.Entry<String, MaterialUniformLayout.Field> fe :
                        compiled.uniformFields().entrySet()) {
                    float[] def = compiled.uniformDefaults().get(fe.getValue().name());
                    vars.putIfAbsent(
                            fe.getKey(),
                            new ESShaderGraph.ExposedVar(
                                    fe.getKey(), fe.getValue().type(), def != null ? def : new float[0]));
                }
                for (String samplerVar : compiled.variableSamplers().keySet()) {
                    vars.putIfAbsent(
                            samplerVar, new ESShaderGraph.ExposedVar(samplerVar, GlslType.SAMPLER2D, new float[0]));
                }
            }
            if (!vars.isEmpty()) {
                ConfiguratorGroup parameters = new ConfiguratorGroup("es.material.parameters");
                parameters.setCollapse(false);
                for (ESShaderGraph.ExposedVar v : vars.values()) {
                    if (v.type() == GlslType.SAMPLER2D) {
                        addShaderGraphTextureRow(parameters, sg, v.name());
                    } else {
                        addShaderGraphUniformRow(parameters, sg, v.name(), v.type(), v.defaultComponents());
                    }
                }
                father.addConfigurator(parameters);
            }
        }

        ConfiguratorGroup state = new ConfiguratorGroup("es.material.render_state");
        state.setCollapse(false);
        BlendMode defaultBlend = ShaderGraphPasses.defaultBlend(graphSettings);
        boolean defaultTwoSided = !graphSettings.cull();
        ShaderDescription.DepthTest defaultDepthTest = ShaderGraphPasses.defaultDepthTest(graphSettings);
        boolean defaultDepthWrite = graphSettings.depthWrite();

        state.addConfigurator(new SelectorConfigurator<>(
                        "es.material.blend",
                        () -> sg.blend() != null ? sg.blend() : defaultBlend,
                        value -> sg.setBlend(value == null || value == defaultBlend ? null : value),
                        defaultBlend,
                        false,
                        List.of(BlendMode.values()),
                        EnumAccessor::getEnumDisplayKey)
                .setTips("es.material.blend.tip"));
        state.addConfigurator(new BooleanConfigurator(
                        "es.material.two_sided",
                        () -> sg.twoSided() != null ? sg.twoSided() : defaultTwoSided,
                        value -> sg.setTwoSided(value == null || value == defaultTwoSided ? null : value),
                        defaultTwoSided,
                        false)
                .setTips("es.material.two_sided.tip"));
        state.addConfigurator(new SelectorConfigurator<>(
                        "es.material.depth_test",
                        () -> sg.depthTest() != null ? sg.depthTest() : defaultDepthTest,
                        value -> sg.setDepthTest(value == null || value == defaultDepthTest ? null : value),
                        defaultDepthTest,
                        false,
                        List.of(ShaderDescription.DepthTest.values()),
                        EnumAccessor::getEnumDisplayKey)
                .setTips("es.material.depth_test.tip"));
        state.addConfigurator(new BooleanConfigurator(
                        "es.material.depth_write",
                        () -> sg.depthWrite() != null ? sg.depthWrite() : defaultDepthWrite,
                        value -> sg.setDepthWrite(value == null || value == defaultDepthWrite ? null : value),
                        defaultDepthWrite,
                        false)
                .setTips("es.material.depth_write.tip"));
        state.addConfigurator(new NumberConfigurator(
                        "es.material.cutoff", sg::cutoff, value -> sg.setCutoff(value.floatValue()), 0.1f, false)
                .setRange(0f, 1f)
                .setWheel(0.05f)
                .setTips("es.material.cutoff.tip"));
        state.addConfigurator(
                new BooleanConfigurator("es.material.cast_shadow", sg::castShadow, sg::setCastShadow, true, false)
                        .setTips("es.material.cast_shadow.tip"));
        father.addConfigurator(state);
    }

    private static void addShaderGraphUniformRow(
            ConfiguratorGroup group,
            ShaderGraphMaterial sg,
            String varName,
            GlslType type,
            @Nullable float[] defaults) {
        float d0 = defaults != null && defaults.length > 0 ? defaults[0] : 0f;
        float d1 = defaults != null && defaults.length > 1 ? defaults[1] : 0f;
        float d2 = defaults != null && defaults.length > 2 ? defaults[2] : 0f;
        float d3 = defaults != null && defaults.length > 3 ? defaults[3] : 1f;
        switch (type) {
            case FLOAT ->
                group.addConfigurator(new NumberConfigurator(
                                varName,
                                () -> {
                                    MaterialValue v = sg.overrides().get(varName);
                                    return v != null ? v.asFloat() : d0;
                                },
                                num -> sg.setOverride(varName, MaterialValue.scalar(num.floatValue())),
                                d0,
                                false)
                        .setWheel(0.05f));
            case INT ->
                group.addConfigurator(new NumberConfigurator(
                        varName,
                        () -> {
                            MaterialValue v = sg.overrides().get(varName);
                            return v != null ? v.asInt() : Math.round(d0);
                        },
                        num -> sg.setOverride(varName, MaterialValue.integer(num.intValue())),
                        Math.round(d0),
                        false));
            case BOOL ->
                group.addConfigurator(new BooleanConfigurator(
                        varName,
                        () -> {
                            MaterialValue v = sg.overrides().get(varName);
                            return v != null ? v.asBool() : d0 > 0.5f;
                        },
                        flag -> sg.setOverride(varName, MaterialValue.bool(Boolean.TRUE.equals(flag))),
                        d0 > 0.5f,
                        false));
            case VEC4 ->
                group.addConfigurator(new HDRColorConfigurator(
                        varName,
                        () -> {
                            MaterialValue v = sg.overrides().get(varName);
                            return v != null
                                    ? hdr(new float[] {v.component(0), v.component(1), v.component(2), v.component(3)})
                                    : hdr(new float[] {d0, d1, d2, d3});
                        },
                        color -> {
                            Vector4f v4 = color.toVector4f();
                            sg.setOverride(varName, MaterialValue.color(v4.x, v4.y, v4.z, v4.w));
                        },
                        hdr(new float[] {d0, d1, d2, d3}),
                        false));
            case VEC3 -> {
                ConfiguratorGroup vec = new ConfiguratorGroup(varName);
                vec.setCollapse(false);
                String[] axes = {"X", "Y", "Z"};
                float[] defs = {d0, d1, d2};
                for (int i = 0; i < 3; i++) {
                    int idx = i;
                    vec.addConfigurator(new NumberConfigurator(
                                    axes[i],
                                    () -> {
                                        MaterialValue v = sg.overrides().get(varName);
                                        return v != null ? v.component(idx) : defs[idx];
                                    },
                                    num -> {
                                        MaterialValue cur = sg.overrides().get(varName);
                                        float[] next = {
                                            cur != null ? cur.component(0) : d0,
                                            cur != null ? cur.component(1) : d1,
                                            cur != null ? cur.component(2) : d2
                                        };
                                        next[idx] = num.floatValue();
                                        sg.setOverride(varName, MaterialValue.vec3(next[0], next[1], next[2]));
                                    },
                                    defs[i],
                                    false)
                            .setWheel(0.05f));
                }
                group.addConfigurator(vec);
            }
            case VEC2 -> {
                ConfiguratorGroup vec = new ConfiguratorGroup(varName);
                vec.setCollapse(false);
                String[] axes = {"X", "Y"};
                float[] defs = {d0, d1};
                for (int i = 0; i < 2; i++) {
                    int idx = i;
                    vec.addConfigurator(new NumberConfigurator(
                                    axes[i],
                                    () -> {
                                        MaterialValue v = sg.overrides().get(varName);
                                        return v != null ? v.component(idx) : defs[idx];
                                    },
                                    num -> {
                                        MaterialValue cur = sg.overrides().get(varName);
                                        float[] next = {
                                            cur != null ? cur.component(0) : d0, cur != null ? cur.component(1) : d1
                                        };
                                        next[idx] = num.floatValue();
                                        sg.setOverride(varName, MaterialValue.vec2(next[0], next[1]));
                                    },
                                    defs[i],
                                    false)
                            .setWheel(0.05f));
                }
                group.addConfigurator(vec);
            }
            default -> {}
        }
    }

    private static void addShaderGraphTextureRow(ConfiguratorGroup group, ShaderGraphMaterial sg, String varName) {
        group.addConfigurator(new StringConfigurator(
                varName,
                () -> {
                    MaterialValue v = sg.overrides().get(varName);
                    return v != null && v.type() == MaterialParamType.TEXTURE
                            ? v.asTexture().ref()
                            : "";
                },
                ref -> sg.setOverride(varName, ref == null || ref.isBlank() ? null : MaterialValue.texture(ref.trim())),
                "",
                false));
    }

    private void addRows(ConfiguratorGroup group, MaterialParam param) {
        String label = label(param);
        switch (param.type()) {
            case TEXTURE -> addTextureRows(group, label, param);
            // the HDR picker: a colour parameter is Unreal's FLinearColor, and an emission past 1 is what makes it glow
            case COLOR ->
                group.addConfigurator(new HDRColorConfigurator(
                                label,
                                () -> hdr(effective(param).floats()),
                                value -> {
                                    Vector4f rgba = value.toVector4f();
                                    set(param, MaterialValue.color(new float[] {rgba.x, rgba.y, rgba.z, rgba.w}));
                                },
                                hdr(param.defaultValue().floats()),
                                false,
                                true)
                        .setTips(tip(param)));
            case FLOAT -> {
                NumberConfigurator row = new NumberConfigurator(
                        label,
                        () -> effective(param).asFloat(),
                        value -> set(param, MaterialValue.scalar(value.floatValue())),
                        param.defaultValue().asFloat(),
                        false);
                if (param.max() > param.min()) {
                    row.setRange(param.min(), param.max()).setWheel((param.max() - param.min()) / 20f);
                }
                group.addConfigurator(row.setTips(tip(param)));
            }
            case INT ->
                group.addConfigurator(new NumberConfigurator(
                                label,
                                () -> effective(param).asInt(),
                                value -> set(param, MaterialValue.integer(value.intValue())),
                                param.defaultValue().asInt(),
                                false)
                        .setTips(tip(param)));
            case BOOL ->
                group.addConfigurator(new BooleanConfigurator(
                                label,
                                () -> effective(param).asBool(),
                                value -> set(param, MaterialValue.bool(value)),
                                param.defaultValue().asBool(),
                                false)
                        .setTips(tip(param)));
            case VEC2, VEC3, VEC4 -> {
                String[] axes = {"x", "y", "z", "w"};
                for (int i = 0; i < param.type().floats(); i++) {
                    int axis = i;
                    group.addConfigurator(new NumberConfigurator(
                            label + "." + axes[i],
                            () -> effective(param).floats()[axis],
                            value -> {
                                float[] floats = effective(param).floats();
                                floats[axis] = value.floatValue();
                                set(param, MaterialValue.numeric(param.type(), floats));
                            },
                            param.defaultValue().floats()[axis],
                            false));
                }
            }
        }
    }

    /** Records an override, or drops it when the value is the shader's own. */
    private void set(MaterialParam param, MaterialValue value) {
        if (value.equals(param.defaultValue())) {
            params.remove(param.name());
        } else {
            params.put(param.name(), value);
        }
    }

    /**
     * A texture parameter's rows: the Source (a file by name, or any registered kind), then either the name or the
     * chosen source's own rows (its {@code @Configurable} fields, drawn by the source itself). Picking another kind
     * changes which rows exist, so it rebuilds them.
     */
    private void addTextureRows(ConfiguratorGroup group, String label, MaterialParam param) {
        // a shader may bind a source by default (the glint's texture): show that source, and edit a copy of it;
        // toData stores it only once it differs
        TextureSource byDefault = param.defaultValue().asTexture().source();
        if (byDefault != null && !params.containsKey(param.name()) && !editingSources.containsKey(param.name())) {
            editingSources.put(param.name(), byDefault.copy());
        }
        List<SourceChoice> choices = new ArrayList<>();
        choices.add(SourceChoice.FILE);
        for (TextureSourceType<?> type : TextureSourceTypes.all()) {
            choices.add(new SourceChoice(type.id()));
        }
        // a kind this build has not registered (the current one, or one switched away from) is shown so it can be
        // switched back to, but never offered fresh
        String rememberedPrefix = param.name() + "|";
        for (String kept : rememberedSources.keySet()) {
            SourceChoice remembered = new SourceChoice(kept.substring(rememberedPrefix.length()));
            if (kept.startsWith(rememberedPrefix) && !choices.contains(remembered)) {
                choices.add(remembered);
            }
        }
        SourceChoice chosen = choiceOf(param);
        if (!choices.contains(chosen)) {
            choices.add(chosen);
        }
        group.addConfigurator(new SelectorConfigurator<>(
                        label,
                        () -> choiceOf(param),
                        choice -> choose(param, choice),
                        SourceChoice.FILE,
                        false,
                        choices,
                        MaterialDocument::choiceName)
                .setTips("es.material.texture_source.tip"));
        if (chosen.isFile()) {
            group.addConfigurator(new StringConfigurator(
                            "es.material.texture",
                            () -> effective(param).asTexture().ref(),
                            typed -> {
                                String value = typed == null ? "" : typed.trim();
                                rememberedFiles.put(param.name(), value);
                                set(param, MaterialValue.texture(TextureBinding.named(value)));
                            },
                            "",
                            false)
                    .setTips("es.material.texture.tip"));
            return;
        }
        TextureSource editing = editingSources.get(param.name());
        if (editing instanceof IConfigurable configurable) {
            configurable.buildConfigurator(group);
        }
    }

    private SourceChoice choiceOf(MaterialParam param) {
        TextureSource editing = editingSources.get(param.name());
        return editing == null
                ? SourceChoice.FILE
                : new SourceChoice(editing.type().id());
    }

    /** Binds a parameter to a file by name, or to a fresh or remembered source of a kind. */
    private void choose(MaterialParam param, SourceChoice choice) {
        if (choice == null || choice.equals(choiceOf(param))) {
            return;
        }
        TextureSource previous = editingSources.remove(param.name());
        if (previous != null) {
            rememberedSources.put(param.name() + "|" + previous.type().id(), previous);
        } else {
            rememberedFiles.put(param.name(), effective(param).asTexture().ref());
        }
        if (choice.isFile()) {
            set(param, MaterialValue.texture(TextureBinding.named(rememberedFiles.getOrDefault(param.name(), ""))));
        } else {
            TextureSource source = rememberedSources.remove(param.name() + "|" + choice.typeId());
            if (source == null) {
                TextureSourceType<?> type = TextureSourceTypes.byId(choice.typeId());
                if (type == null) {
                    return;
                }
                source = type.create();
            }
            editingSources.put(param.name(), source);
            params.put(param.name(), MaterialValue.texture(TextureBinding.of(source)));
        }
        if (onStructureChanged != null) {
            onStructureChanged.run();
        }
    }

    /**
     * Makes this material another kind. The shader part is kept as it is and comes back on switching
     * back; another kind's settings start from that kind's defaults, or from where they were left.
     */
    private void chooseKind(KindChoice choice) {
        if (choice == null || choice.typeId().equals(typeId)) {
            return;
        }
        Material next = null;
        if (!choice.typeId().equals(MaterialTypes.SHADER.id())) {
            Material remembered = rememberedKinds.get(choice.typeId());
            // a remembered material of a kind with no rows comes back as it was read, uneditable
            next = remembered != null ? remembered : freshOf(choice.typeId());
            if (remembered == null && !(next instanceof IConfigurable)) {
                return; // a kind with no rows to edit it with: not offered, see editableKinds
            }
        }
        if (configured != null) {
            rememberedKinds.put(typeId, configured);
        } else if (unknown != null) {
            rememberedKinds.put(typeId, unknown);
        }
        rememberedKinds.remove(choice.typeId());
        configured = next instanceof IConfigurable ? next : null;
        unknown = next instanceof IConfigurable ? null : next;
        typeId = choice.typeId();
        if (onStructureChanged != null) {
            onStructureChanged.run();
        }
    }

    /** A kind's material at its defaults, or null for a kind this build lacks or cannot make from nothing. */
    @Nullable
    private Material freshOf(String typeId) {
        MaterialType<?> type = MaterialTypes.byId(typeId);
        if (type == null) {
            return null;
        }
        try {
            return type.read(name, new CompoundTag());
        } catch (RuntimeException e) {
            // an add-on's reader is only promised what its writer wrote, and empty settings may not be that
            WarnOnce.warn(
                    "material-kind-fresh:" + typeId,
                    "material kind '{}' cannot be made from empty settings, so it is not offered: {}",
                    typeId,
                    e.toString());
            return null;
        }
    }

    /**
     * The kinds the Type row offers: the shader kind, and every registered kind whose material draws its own rows
     * ({@link IConfigurable}; {@code ConfiguredMaterial} is the ready-made base). A kind that does not can be
     * registered and drawn, and is authored in code.
     */
    private List<KindChoice> editableKinds() {
        List<KindChoice> kinds = new ArrayList<>();
        for (MaterialType<?> type : MaterialTypes.all()) {
            if (type == MaterialTypes.SHADER || freshOf(type.id()) instanceof IConfigurable) {
                kinds.add(new KindChoice(type.id()));
            }
        }
        return kinds;
    }

    /** A shader's display name: its lang key when there is one, else its id. */
    private static String shaderName(String id) {
        ShaderDescription shader = Shaders.byId(id);
        String key = shader == null ? "" : shader.langKey();
        return I18n.exists(key) ? I18n.get(key) : id;
    }

    private static String kindName(KindChoice choice) {
        MaterialType<?> type = MaterialTypes.byId(choice.typeId());
        String key = type == null ? "" : type.langKey();
        return I18n.exists(key) ? I18n.get(key) : choice.typeId();
    }

    /** A kind's display name: its lang key when there is one, else its id; the file choice is "Texture". */
    private static String choiceName(SourceChoice choice) {
        if (choice.isFile()) {
            return I18n.get("es.material.texture_source.file");
        }
        TextureSourceType<?> type = TextureSourceTypes.byId(choice.typeId());
        String key = type == null ? "" : type.langKey();
        return I18n.exists(key) ? I18n.get(key) : choice.typeId();
    }

    /** A lang key when one exists for the parameter, else the name as the shader wrote it. */
    private static String label(MaterialParam param) {
        String key = "es.material.param." + param.name();
        return I18n.exists(key) ? key : param.name();
    }

    private static String tip(MaterialParam param) {
        String key = "es.material.param." + param.name() + ".tip";
        return I18n.exists(key) ? key : "";
    }

    /** A colour parameter's four floats as the HDR picker edits them: past 1 is an intensity. */
    private static HDRColor hdr(float[] rgba) {
        return HDRColor.fromPremultiplied(rgba[0], rgba[1], rgba[2], rgba.length > 3 ? rgba[3] : 1f);
    }

    @Override
    public String toString() {
        return "MaterialDocument(" + name + " on " + shaderRef + ", overrides " + params.keySet() + ", state "
                + Arrays.asList(blend, twoSided, cutoff) + ")";
    }
}
