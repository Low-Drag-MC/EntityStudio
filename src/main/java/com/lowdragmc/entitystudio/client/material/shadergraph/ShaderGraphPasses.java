package com.lowdragmc.entitystudio.client.material.shadergraph;

import com.lowdragmc.entitystudio.client.material.CustomShader;
import com.lowdragmc.entitystudio.client.material.MaterialDrawContext;
import com.lowdragmc.entitystudio.client.material.MaterialPass;
import com.lowdragmc.entitystudio.client.material.MaterialPassProviders;
import com.lowdragmc.entitystudio.client.material.ResolvedTexture;
import com.lowdragmc.entitystudio.client.material.ShaderPrograms;
import com.lowdragmc.entitystudio.client.material.TextureSourceResolvers;
import com.lowdragmc.entitystudio.client.render.iris.IrisCustomPass;
import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialParam;
import com.lowdragmc.entitystudio.core.material.MaterialParamType;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.ShaderDescription;
import com.lowdragmc.entitystudio.runtime.material.ShaderGraphMaterial;
import com.lowdragmc.kilagraph.rendertype.RenderTypeGraph;
import com.lowdragmc.kilagraph.rendertype.compiler.CompiledShaderGraph;
import com.lowdragmc.kilagraph.rendertype.runtime.KGBuiltinUniforms;
import com.lowdragmc.kilagraph.rendertype.runtime.KGMaterialValues;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/** Client pass provider for {@link ShaderGraphMaterial} ({@code es:shader_graph}, design doc 75). */
public final class ShaderGraphPasses implements MaterialPassProviders.Provider<ShaderGraphMaterial> {

    public static final ShaderGraphPasses INSTANCE = new ShaderGraphPasses();

    private ShaderGraphPasses() {}

    @Override
    public void passes(ShaderGraphMaterial material, MaterialDrawContext context, Consumer<MaterialPass> out) {
        ESShaderGraphRuntime.Entry entry = ESShaderGraphRuntime.get(material.graphRef());
        RenderTypeGraph.Settings graphSettings = entry != null && entry.graph() != null
                ? entry.graph().getSettings()
                : RenderTypeGraph.Settings.defaults();
        BlendMode effectiveBlend = material.blend() != null ? material.blend() : defaultBlend(graphSettings);
        boolean effectiveTwoSided = material.twoSided() != null ? material.twoSided() : !graphSettings.cull();
        ShaderDescription.DepthTest effectiveDepthTest =
                material.depthTest() != null ? material.depthTest() : defaultDepthTest(graphSettings);
        boolean effectiveDepthWrite =
                material.depthWrite() != null ? material.depthWrite() : graphSettings.depthWrite();

        MaterialData carrier = MaterialData.defaultMaterial(material.name())
                .withBlend(effectiveBlend)
                .withTwoSided(effectiveTwoSided)
                .withCutoff(material.cutoff());
        if (entry == null || !entry.isValid()) {
            out.accept(MaterialPass.of(carrier));
            return;
        }
        Map<String, MaterialValue> scalarOverrides = Map.of();
        Map<String, ResolvedTexture> resolvedTextures = Map.of();
        if (!material.overrides().isEmpty()) {
            Map<String, MaterialValue> scalars = null;
            Map<String, ResolvedTexture> textures = null;
            for (Map.Entry<String, MaterialValue> e : material.overrides().entrySet()) {
                MaterialValue v = e.getValue();
                if (v.type() == MaterialParamType.TEXTURE) {
                    if (textures == null) {
                        textures = new LinkedHashMap<>();
                    }
                    textures.put(
                            e.getKey(),
                            TextureSourceResolvers.resolve(v.asTexture(), MaterialParam.UnboundTexture.WHITE, context));
                } else {
                    if (scalars == null) {
                        scalars = new LinkedHashMap<>();
                    }
                    scalars.put(e.getKey(), v);
                }
            }
            if (scalars != null) {
                scalarOverrides = scalars;
            }
            if (textures != null) {
                resolvedTextures = textures;
            }
        }
        CustomShader custom = new GraphCustomShader(
                entry,
                entry.compiled(),
                scalarOverrides,
                resolvedTextures,
                effectiveDepthTest,
                effectiveDepthWrite,
                material.castShadow());
        out.accept(MaterialPass.ofCustom(carrier, custom));
    }

    public static BlendMode defaultBlend(@Nullable RenderTypeGraph.Settings settings) {
        if (settings == null) {
            return BlendMode.OPAQUE;
        }
        return switch (settings.blend()) {
            case OPAQUE -> BlendMode.OPAQUE;
            case ADDITIVE, LIGHTNING, GLINT -> BlendMode.ADDITIVE;
            default -> BlendMode.TRANSLUCENT;
        };
    }

    public static ShaderDescription.DepthTest defaultDepthTest(@Nullable RenderTypeGraph.Settings settings) {
        if (settings == null) {
            return ShaderDescription.DepthTest.LEQUAL;
        }
        return switch (settings.depthTest()) {
            case EQUAL -> ShaderDescription.DepthTest.EQUAL;
            case ALWAYS, NONE -> ShaderDescription.DepthTest.ALWAYS;
            default -> ShaderDescription.DepthTest.LEQUAL;
        };
    }

    private static final class GraphCustomShader implements CustomShader {

        private final ESShaderGraphRuntime.Entry entry;
        private final CompiledShaderGraph compiled;
        private final Map<String, MaterialValue> scalarOverrides;
        private final Map<String, ResolvedTexture> resolvedTextures;
        private final ShaderDescription.DepthTest depthTest;
        private final boolean depthWrite;
        private final boolean castsShadow;
        private final int hash;

        GraphCustomShader(
                ESShaderGraphRuntime.Entry entry,
                CompiledShaderGraph compiled,
                Map<String, MaterialValue> scalarOverrides,
                Map<String, ResolvedTexture> resolvedTextures,
                ShaderDescription.DepthTest depthTest,
                boolean depthWrite,
                boolean castsShadow) {
            this.entry = entry;
            this.compiled = compiled;
            this.scalarOverrides = scalarOverrides;
            this.resolvedTextures = resolvedTextures;
            this.depthTest = depthTest;
            this.depthWrite = depthWrite;
            this.castsShadow = castsShadow;
            int h = compiled.contentHash().hashCode();
            h = 31 * h + scalarOverrides.hashCode();
            h = 31 * h + resolvedTextures.hashCode();
            h = 31 * h + depthTest.hashCode();
            h = 31 * h + Boolean.hashCode(depthWrite);
            h = 31 * h + Boolean.hashCode(castsShadow);
            this.hash = h;
        }

        @Override
        @Nullable
        public ShaderInstance shader(ShaderPrograms.Variant variant) {
            return entry.variant(variant);
        }

        @Override
        public void upload(ShaderInstance shader) {
            KGBuiltinUniforms.bind(shader, compiled.builtinUniforms());

            KGMaterialValues values = new KGMaterialValues(compiled);
            for (Map.Entry<String, MaterialValue> override : scalarOverrides.entrySet()) {
                applyScalarOverride(values, override.getKey(), override.getValue());
            }
            if (!resolvedTextures.isEmpty()) {
                var textures = Minecraft.getInstance().getTextureManager();
                for (Map.Entry<String, ResolvedTexture> override : resolvedTextures.entrySet()) {
                    override.getValue().prepare(textures);
                    values.setTexture(override.getKey(), override.getValue().texture());
                }
            }
            values.apply(shader);

            if (compiled.fragmentSource().contains(ESShaderCompiler.SCENE_COLOR)) {
                int sceneColor = IrisCustomPass.activeSceneColorTexture();
                if (sceneColor == 0) {
                    sceneColor = Minecraft.getInstance().getMainRenderTarget().getColorTextureId();
                }
                shader.setSampler(ESShaderCompiler.SCENE_COLOR, sceneColor);
            }
            if (compiled.fragmentSource().contains(ESShaderCompiler.SCENE_DEPTH)) {
                int sceneDepth = IrisCustomPass.activeSceneDepthTexture();
                if (sceneDepth == 0) {
                    sceneDepth = Minecraft.getInstance().getMainRenderTarget().getDepthTextureId();
                }
                shader.setSampler(ESShaderCompiler.SCENE_DEPTH, sceneDepth);
            }
        }

        @Override
        public ShaderDescription.DepthTest depthTest() {
            return depthTest;
        }

        @Override
        public boolean depthWrite() {
            return depthWrite;
        }

        @Override
        public boolean castsShadow() {
            return castsShadow;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof GraphCustomShader other) || hash != other.hash) {
                return false;
            }
            return compiled.contentHash().equals(other.compiled.contentHash())
                    && depthTest == other.depthTest
                    && depthWrite == other.depthWrite
                    && castsShadow == other.castsShadow
                    && Objects.equals(scalarOverrides, other.scalarOverrides)
                    && Objects.equals(resolvedTextures, other.resolvedTextures);
        }

        @Override
        public int hashCode() {
            return hash;
        }
    }

    private static void applyScalarOverride(KGMaterialValues values, String name, MaterialValue value) {
        switch (value.type()) {
            case FLOAT -> values.setUniform(name, value.asFloat());
            case INT -> values.setUniform(name, (float) value.asInt());
            case BOOL -> values.setUniform(name, value.asBool() ? 1f : 0f);
            case VEC2 -> values.setUniform(name, new Vector2f(value.component(0), value.component(1)));
            case VEC3 ->
                values.setUniform(name, new Vector3f(value.component(0), value.component(1), value.component(2)));
            case VEC4, COLOR ->
                values.setUniform(
                        name,
                        new Vector4f(value.component(0), value.component(1), value.component(2), value.component(3)));
            default -> {}
        }
    }
}
