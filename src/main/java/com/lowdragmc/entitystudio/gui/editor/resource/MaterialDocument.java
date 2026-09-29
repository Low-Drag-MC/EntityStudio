package com.lowdragmc.entitystudio.gui.editor.resource;

import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialParam;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.RenderState;
import com.lowdragmc.entitystudio.core.material.ShaderDescription;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.gui.editor.input.StructureChanging;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.accessors.EnumAccessor;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ColorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.StringConfigurator;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A material as the editor edits it: <b>rows generated from the shader's parameter schema</b>,
 * plus the render state a material may override (design doc 26 §C.3.5). Unity's material
 * inspector and Unreal's material instance panel are both built this way; the previous version of
 * this class was a fixed list of fields, one per member of the old record, and would have needed
 * a new field for every parameter a hand-written shader declares.
 *
 * <p>Values are edited <b>as effective values</b> — what the material draws with — and stored as
 * overrides: a value set back to the shader's default is an override no more, and
 * {@link #toData} hands out a material that says only what differs from its shader.
 *
 * <p>Switching the shader changes which rows exist, which is what {@link StructureChanging} is
 * for: the host rebuilds the rows from the new schema. Overrides already recorded are kept, as
 * {@link MaterialData#withShader} keeps them.
 */
public final class MaterialDocument implements IConfigurable, StructureChanging {

    /** Where a texture parameter's pixels come from. */
    public enum TextureSource {
        FILE(null),
        PLAYER_SKIN(TextureBinding.PLAYER_SKIN),
        WORLD_UI(TextureBinding.WORLD_UI),
        WHITE(TextureBinding.WHITE);

        /** The engine source this means, or null for a file. */
        @Nullable
        private final TextureBinding engine;

        TextureSource(@Nullable TextureBinding engine) {
            this.engine = engine;
        }

        static TextureSource of(TextureBinding binding) {
            for (TextureSource source : values()) {
                if (source.engine != null && source.engine.equals(binding)) {
                    return source;
                }
            }
            return FILE;
        }
    }

    private final String name;
    private String shaderRef;
    private final Map<String, MaterialValue> params = new LinkedHashMap<>();
    @Nullable
    private BlendMode blend;
    @Nullable
    private Boolean twoSided;
    @Nullable
    private Float cutoff;
    /** A texture name typed while the source was the player skin, so switching back restores it. */
    private final Map<String, String> rememberedFiles = new HashMap<>();
    @Nullable
    private Runnable onStructureChanged;

    private MaterialDocument(String name) {
        this.name = name;
    }

    public static MaterialDocument of(MaterialData data) {
        MaterialDocument document = new MaterialDocument(data.name());
        document.shaderRef = data.shaderRef();
        document.params.putAll(data.params());
        document.blend = data.state().blend();
        document.twoSided = data.state().twoSided();
        document.cutoff = data.state().cutoff();
        return document;
    }

    /** The material this describes: only what differs from the shader is carried. */
    public MaterialData toData() {
        MaterialData material = MaterialData.defaultMaterial(name).withShader(shaderRef);
        for (Map.Entry<String, MaterialValue> entry : params.entrySet()) {
            MaterialParam declared = material.shader().param(entry.getKey());
            if (declared != null && declared.type() != entry.getValue().type()) {
                continue;   // an override recorded under a shader that typed the name differently
            }
            material = material.withParam(entry.getKey(), entry.getValue());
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
        return BuiltinShaders.resolve(shaderRef);
    }

    /** A parameter as the material draws it: the override, else the shader's default. */
    public MaterialValue effective(MaterialParam param) {
        MaterialValue own = params.get(param.name());
        return own != null && own.type() == param.type() ? own : param.defaultValue();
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
        List<String> shaders = BuiltinShaders.all().stream().map(ShaderDescription::id).toList();
        father.addConfigurator(new SelectorConfigurator<>("es.material.shader",
                () -> shaderRef,
                id -> {
                    if (id != null && !id.equals(shaderRef)) {
                        shaderRef = id;
                        if (onStructureChanged != null) {
                            onStructureChanged.run();
                        }
                    }
                },
                BuiltinShaders.LIT_ID, false, shaders, id -> id).setTips("es.material.shader.tip"));

        ConfiguratorGroup parameters = new ConfiguratorGroup("es.material.parameters");
        parameters.setCollapse(false);
        for (MaterialParam param : shader().params()) {
            addRows(parameters, param);
        }
        father.addConfigurator(parameters);

        ConfiguratorGroup state = new ConfiguratorGroup("es.material.render_state");
        state.setCollapse(false);
        RenderState defaults = shader().defaults();
        state.addConfigurator(new SelectorConfigurator<>("es.material.blend",
                () -> blend != null ? blend : defaults.blend(),
                value -> blend = value == null || value == defaults.blend() ? null : value,
                defaults.blend(), false, List.of(BlendMode.values()), EnumAccessor::getEnumDisplayKey)
                .setTips("es.material.blend.tip"));
        state.addConfigurator(new BooleanConfigurator("es.material.two_sided",
                () -> twoSided != null ? twoSided : defaults.twoSided(),
                value -> twoSided = value == null || value == defaults.twoSided() ? null : value,
                defaults.twoSided(), false).setTips("es.material.two_sided.tip"));
        state.addConfigurator(new NumberConfigurator("es.material.cutoff",
                () -> cutoff != null ? cutoff : defaults.cutoff(),
                value -> {
                    float f = value.floatValue();
                    cutoff = f == defaults.cutoff() ? null : f;
                },
                defaults.cutoff(), false).setRange(0f, 1f).setWheel(0.05f).setTips("es.material.cutoff.tip"));
        father.addConfigurator(state);
    }

    private void addRows(ConfiguratorGroup group, MaterialParam param) {
        String label = label(param);
        switch (param.type()) {
            case TEXTURE -> {
                group.addConfigurator(new SelectorConfigurator<>(label,
                        () -> TextureSource.of(effective(param).asTexture()),
                        source -> {
                            TextureBinding current = effective(param).asTexture();
                            if (source.engine != null) {
                                if (!current.isEngineSource()) {
                                    rememberedFiles.put(param.name(), current.ref());
                                }
                                set(param, MaterialValue.texture(source.engine));
                            } else {
                                set(param, MaterialValue.texture(TextureBinding.of(rememberedFiles.getOrDefault(param.name(), ""))));
                            }
                        },
                        TextureSource.FILE, false, List.of(TextureSource.values()),
                        source -> I18n.get("es.material.texture_source." + source.name().toLowerCase()))
                        .setTips("es.material.texture_source.tip"));
                group.addConfigurator(new StringConfigurator("es.material.texture",
                        () -> fileName(param),
                        typed -> {
                            String value = typed == null ? "" : typed.trim();
                            rememberedFiles.put(param.name(), value);
                            if (!effective(param).asTexture().isEngineSource()) {
                                set(param, MaterialValue.texture(TextureBinding.of(value)));
                            }
                        },
                        "", false).setTips("es.material.texture.tip"));
            }
            case COLOR -> group.addConfigurator(new ColorConfigurator(label,
                    () -> argb(effective(param).floats()),
                    value -> set(param, MaterialValue.color(rgba(value))),
                    argb(param.defaultValue().floats()), false).setTips(tip(param)));
            case FLOAT -> {
                NumberConfigurator row = new NumberConfigurator(label,
                        () -> effective(param).asFloat(),
                        value -> set(param, MaterialValue.scalar(value.floatValue())),
                        param.defaultValue().asFloat(), false);
                if (param.max() > param.min()) {
                    row.setRange(param.min(), param.max()).setWheel((param.max() - param.min()) / 20f);
                }
                group.addConfigurator(row.setTips(tip(param)));
            }
            case INT -> group.addConfigurator(new NumberConfigurator(label,
                    () -> effective(param).asInt(),
                    value -> set(param, MaterialValue.integer(value.intValue())),
                    param.defaultValue().asInt(), false).setTips(tip(param)));
            case BOOL -> group.addConfigurator(new BooleanConfigurator(label,
                    () -> effective(param).asBool(),
                    value -> set(param, MaterialValue.bool(value)),
                    param.defaultValue().asBool(), false).setTips(tip(param)));
            case VEC2, VEC3, VEC4 -> {
                String[] axes = {"x", "y", "z", "w"};
                for (int i = 0; i < param.type().floats(); i++) {
                    int axis = i;
                    group.addConfigurator(new NumberConfigurator(label + "." + axes[i],
                            () -> effective(param).floats()[axis],
                            value -> {
                                float[] floats = effective(param).floats();
                                floats[axis] = value.floatValue();
                                set(param, MaterialValue.numeric(param.type(), floats));
                            },
                            param.defaultValue().floats()[axis], false));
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

    /** The texture name a FILE source shows: the binding when it is a name, else what was last typed. */
    private String fileName(MaterialParam param) {
        TextureBinding binding = effective(param).asTexture();
        return binding.isEngineSource() ? rememberedFiles.getOrDefault(param.name(), "") : binding.ref();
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

    static int argb(float[] rgba) {
        float a = rgba.length > 3 ? rgba[3] : 1f;
        int r = Mth.clamp(Math.round(rgba[0] * 255), 0, 255);
        int g = Mth.clamp(Math.round(rgba[1] * 255), 0, 255);
        int b = Mth.clamp(Math.round(rgba[2] * 255), 0, 255);
        int alpha = Mth.clamp(Math.round(a * 255), 0, 255);
        return (alpha << 24) | (r << 16) | (g << 8) | b;
    }

    static float[] rgba(int argb) {
        return new float[]{channel(argb, 16), channel(argb, 8), channel(argb, 0), channel(argb, 24)};
    }

    private static float channel(int argb, int shift) {
        return ((argb >>> shift) & 0xFF) / 255f;
    }

    @Override
    public String toString() {
        return "MaterialDocument(" + name + " on " + shaderRef + ", overrides " + params.keySet()
                + ", state " + Arrays.asList(blend, twoSided, cutoff) + ")";
    }
}
