package com.lowdragmc.entitystudio.client.render.iris.internal;

import com.lowdragmc.entitystudio.client.render.iris.GraphSurfacePrograms;
import com.lowdragmc.entitystudio.client.render.iris.IrisBridge;
import com.lowdragmc.kilagraph.rendertype.compiler.CompiledSurface;
import it.unimi.dsi.fastutil.objects.Object2IntFunction;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.irisshaders.iris.Iris;
import net.irisshaders.iris.api.v0.IrisApi;
import net.irisshaders.iris.gl.blending.BlendModeStorage;
import net.irisshaders.iris.gl.blending.DepthColorStorage;
import net.irisshaders.iris.pathways.HandRenderer;
import net.irisshaders.iris.pipeline.IrisRenderingPipeline;
import net.irisshaders.iris.pipeline.ShaderRenderingPipeline;
import net.irisshaders.iris.pipeline.WorldRenderingPhase;
import net.irisshaders.iris.pipeline.WorldRenderingPipeline;
import net.irisshaders.iris.pipeline.programs.ShaderKey;
import net.irisshaders.iris.shaderpack.materialmap.NamespacedId;
import net.irisshaders.iris.shaderpack.materialmap.WorldRenderingSettings;
import net.irisshaders.iris.shaderpack.properties.PackShadowDirectives;
import net.irisshaders.iris.shadows.ShadowRenderer;
import net.irisshaders.iris.uniforms.CapturedRenderingState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.lwjgl.opengl.GL20;

/**
 * The only EntityStudio class, with what it makes and asks in this package ({@link GraphSurfaceProgramsImpl}, {@link
 * BlendedEntityPrograms}), allowed to import {@code net.irisshaders.**}. Instantiated reflectively by
 * {@code IrisCompat}, once, and only when Iris is on the classpath.
 */
public final class IrisBridgeImpl implements IrisBridge {

    private int alphaProgram = -1;
    private int alphaGeneration = -1;
    private int alphaLocation = -1;

    @Override
    public boolean isModInstalled() {
        return true;
    }

    @Override
    public boolean isUsingShaderPack() {
        return IrisApi.getInstance().isShaderPackInUse();
    }

    @Override
    public boolean isShadowPass() {
        // The field, not IrisApi#isRenderingShadowPass (true only with a pack in use, the same answer
        // here): this is the value Iris itself branches on, so it cannot drift from the renderer.
        return ShadowRenderer.ACTIVE;
    }

    /**
     * Whether Iris made the pipeline a shadow renderer, which {@code shouldDisableVanillaEntityShadows} is the public
     * answer to ({@code shadowRenderer != null}). Not {@code hasShadowRenderTargets}: a pack with no shadow program
     * (Potato) has the targets and never runs a shadow pass.
     */
    @Override
    public boolean hasShadowPass() {
        return pipelineHasShadowPass();
    }

    static boolean pipelineHasShadowPass() {
        return Iris.getPipelineManager().getPipelineNullable() instanceof IrisRenderingPipeline pipeline
                && pipeline.shouldDisableVanillaEntityShadows();
    }

    @Override
    public boolean shadowRendersEntities() {
        PackShadowDirectives directives = shadowDirectives();
        return directives != null && directives.shouldRenderEntities();
    }

    @Override
    public float entityShadowDistanceMul() {
        PackShadowDirectives directives = shadowDirectives();
        return directives == null ? 0f : directives.getEntityShadowDistanceMul();
    }

    /** The active pack's shadow directives for the dimension being rendered, or null. */
    @Nullable
    private static PackShadowDirectives shadowDirectives() {
        return Iris.getCurrentPack()
                .map(pack -> pack.getProgramSet(Iris.lastDimension))
                .map(set -> set.getPackDirectives().getShadowDirectives())
                .orElse(null);
    }

    @Override
    public String packName() {
        String name = Iris.getCurrentPackName();
        return name == null ? "" : name;
    }

    @Override
    public String irisVersion() {
        String version = Iris.getVersion();
        return version == null ? "" : version;
    }

    /**
     * The counter {@code PipelineManager#destroyPipeline} bumps, the one place Iris deletes its programs. Pipelines
     * kept per dimension are not deleted on a dimension change, so that does not move it. And KilaGraph's, which moves as
     * it deletes a graph's.
     */
    @Override
    public int pipelineGeneration() {
        return Iris.getPipelineManager().getVersionCounterForSodiumShaderReload()
                + GraphSurfaceProgramsImpl.deletions();
    }

    @Override
    public GraphSurfacePrograms surfacePrograms(CompiledSurface surface) {
        return new GraphSurfaceProgramsImpl(surface);
    }

    /**
     * What Iris's own {@code ShaderAccess} does to hand Immersive Engineering a program for its VBO. The entity keys
     * of the {@link ShaderKey}-keyed {@code ShaderMap} are all compiled against {@code IrisVertexFormats.ENTITY}, the
     * format {@code IrisMeshData} arranges our meshes in.
     *
     * <p>When, as Iris answers for vanilla's own entity shaders ({@code MixinGameRenderer.override}): the shadow
     * variant in the shadow pass; otherwise only while it draws the level into the main target. A pack's program binds
     * the pack's own framebuffer as it is applied, so used anywhere else (an editor's viewport, drawn into a target of
     * its own) the mesh went into the level's buffers and the viewport showed nothing.
     */
    @Override
    @Nullable
    public ShaderInstance entityShader(boolean translucent) {
        ShaderRenderingPipeline pipeline = overridingPipeline();
        if (pipeline == null) {
            return null;
        }
        ShaderKey key;
        if (ShadowRenderer.ACTIVE) {
            key = ShaderKey.SHADOW_ENTITIES_CUTOUT;
        } else if (HandRenderer.INSTANCE.isActive()) {
            // by the pass and not by the blend, as Iris picks for the entity render types of vanilla's hands
            key = HandRenderer.INSTANCE.isRenderingSolid()
                    ? ShaderKey.HAND_CUTOUT_DIFFUSE
                    : ShaderKey.HAND_WATER_DIFFUSE;
        } else {
            ShaderInstance water = translucent ? BlendedEntityPrograms.now() : null;
            if (water != null) {
                return water;
            }
            key = translucent ? ShaderKey.ENTITIES_TRANSLUCENT : ShaderKey.ENTITIES_CUTOUT;
        }
        return pipeline.getShaderMap().getShader(key);
    }

    @Override
    public boolean blendedEntitiesWait() {
        return BlendedEntityPrograms.waits();
    }

    @Override
    @Nullable
    public ShaderInstance waitingEntityShader() {
        return BlendedEntityPrograms.waiting();
    }

    /**
     * {@code ShaderKey.ENTITIES_EYES_TRANS}: the program Iris draws vanilla's {@code eyes} render type with, full-bright,
     * compiled against {@code IrisVertexFormats.ENTITY} as the entity keys are. The {@code _TRANS} key for opaque
     * materials too: the same program as {@code ENTITIES_EYES}, but cutting out below one tenth unless the pack's
     * properties say otherwise, as the entity keys do, where the other cuts only at zero.
     */
    @Override
    @Nullable
    public ShaderInstance unlitShader() {
        ShaderRenderingPipeline pipeline = overridingPipeline();
        if (pipeline == null) {
            return null;
        }
        if (ShadowRenderer.ACTIVE) {
            return entityShader(false);
        }
        return pipeline.getShaderMap().getShader(ShaderKey.ENTITIES_EYES_TRANS);
    }

    @Override
    public boolean glowIsOurs(boolean blends) {
        ShaderInstance eyes = unlitShader();
        // linking leaves out a uniform nothing drawn depends on
        return eyes != null
                && (eyes.getUniform("ColorModulator") == null || BlendedEntityPrograms.unlitShowsNoGlow(blends));
    }

    @Override
    public void releaseProgramBlend() {
        BlendModeStorage.restoreBlend();
    }

    @Override
    public void cutOutBelow(ShaderInstance applied, float alpha) {
        if (applied.getUniform("ColorModulator") != null) {
            // Iris keeps what is greater than its reference, our programs what is no less than theirs
            setAlphaReference(applied, alpha - 1e-4f);
        }
    }

    @Override
    public void cutOutAsBefore(ShaderInstance applied) {
        if (applied.getUniform("ColorModulator") != null) {
            // Iris sends a value only when it is another than the last it sent
            setAlphaReference(applied, CapturedRenderingState.INSTANCE.getCurrentAlphaTest());
        }
    }

    /** The uniform Iris gives every program it adds an alpha test to; a pack that turned the test off has none. */
    private void setAlphaReference(ShaderInstance applied, float reference) {
        int generation = pipelineGeneration();
        if (alphaProgram != applied.getId() || alphaGeneration != generation) {
            alphaProgram = applied.getId();
            alphaGeneration = generation;
            alphaLocation = GL20.glGetUniformLocation(alphaProgram, "iris_currentAlphaTest");
        }
        if (alphaLocation >= 0) {
            GL20.glUniform1f(alphaLocation, reference);
        }
    }

    /** The key Iris's own {@code iris$overrideGlintShader} returns for every vanilla glint render type. */
    @Override
    @Nullable
    public ShaderInstance glintShader() {
        ShaderRenderingPipeline pipeline = overridingPipeline();
        if (ShadowRenderer.ACTIVE || pipeline == null) {
            return null;
        }
        return pipeline.getShaderMap().getShader(ShaderKey.GLINT);
    }

    /** The pack's pipeline while it puts its programs in place of vanilla's ({@link #entityShader}); null otherwise. */
    @Nullable
    private static ShaderRenderingPipeline overridingPipeline() {
        return Iris.getPipelineManager().getPipelineNullable() instanceof ShaderRenderingPipeline pipeline
                        && (ShadowRenderer.ACTIVE || pipeline.shouldOverrideShaders())
                ? pipeline
                : null;
    }

    @Override
    public boolean drawsLevel() {
        if (ShadowRenderer.ACTIVE) {
            return true;
        }
        ShaderRenderingPipeline pipeline = overridingPipeline();
        if (pipeline == null) {
            return false;
        }
        WorldRenderingPhase phase = pipeline.getPhase();
        return phase != WorldRenderingPhase.HAND_SOLID && phase != WorldRenderingPhase.HAND_TRANSLUCENT;
    }

    @Override
    public boolean drawsHands() {
        return HandRenderer.INSTANCE.isActive()
                && HandRenderer.INSTANCE.isRenderingSolid()
                && overridingPipeline() != null;
    }

    @Override
    public boolean drawsHandsAgain() {
        return HandRenderer.INSTANCE.isActive() && !HandRenderer.INSTANCE.isRenderingSolid();
    }

    @Override
    public int currentEntityId() {
        return CapturedRenderingState.INSTANCE.getCurrentRenderedEntity();
    }

    @Override
    public void setCurrentEntityId(int id) {
        CapturedRenderingState.INSTANCE.setCurrentEntity(id);
    }

    @Override
    public Matrix4f poseView(Matrix4f dest) {
        if (ShadowRenderer.ACTIVE) {
            Matrix4f view = ShadowRenderer.MODELVIEW;
            return view != null ? dest.set(view) : dest.identity();
        }
        return HandRenderer.INSTANCE.isActive()
                ? dest.rotation(Minecraft.getInstance()
                        .gameRenderer
                        .getMainCamera()
                        .rotation()
                        .conjugate(new Quaternionf()))
                : dest.identity();
    }

    @Override
    public boolean disablesVanillaEntityShadows() {
        WorldRenderingPipeline pipeline = Iris.getPipelineManager().getPipelineNullable();
        return pipeline != null && pipeline.shouldDisableVanillaEntityShadows();
    }

    /**
     * The numbers already looked up, for the table they came from — a pack reload makes a new table.
     * Render thread only, as the draws asking are.
     */
    private final Object2IntOpenHashMap<ResourceLocation> itemIds = new Object2IntOpenHashMap<>();

    @Nullable
    private Object2IntFunction<NamespacedId> itemIdsFrom;

    {
        itemIds.defaultReturnValue(Integer.MIN_VALUE);
    }

    /** {@code MixinHumanoidArmorLayer#changeId}: the pack's {@code item.properties} number for the item. */
    @Override
    public int itemId(ResourceLocation item) {
        Object2IntFunction<NamespacedId> ids = WorldRenderingSettings.INSTANCE.getItemIds();
        if (ids == null) {
            return 0;
        }
        if (ids != itemIdsFrom) {
            itemIds.clear();
            itemIdsFrom = ids;
        }
        int known = itemIds.getInt(item);
        if (known == Integer.MIN_VALUE) {
            known = ids.applyAsInt(new NamespacedId(item.getNamespace(), item.getPath()));
            itemIds.put(item, known);
        }
        return known;
    }

    @Override
    public void unlockDepthColorIfLocked() {
        if (DepthColorStorage.isDepthColorLocked()) {
            DepthColorStorage.unlockDepthColor();
        }
    }
}
