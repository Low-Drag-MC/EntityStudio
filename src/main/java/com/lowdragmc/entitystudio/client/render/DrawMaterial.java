package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.client.material.MaterialDrawContext;
import com.lowdragmc.entitystudio.client.material.ResolvedTexture;
import com.lowdragmc.entitystudio.client.material.ShaderProgram;
import com.lowdragmc.entitystudio.client.material.ShaderPrograms;
import com.lowdragmc.entitystudio.client.material.TextureSourceResolvers;
import com.lowdragmc.entitystudio.client.material.shadergraph.ESShaderCompiler;
import com.lowdragmc.entitystudio.client.render.iris.GraphSurface;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.client.render.iris.IrisLateTarget;
import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialParam;
import com.lowdragmc.entitystudio.core.material.MaterialParamType;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.ShaderDescription;
import com.lowdragmc.kilagraph.rendertype.iris.PackSurfaceProgram;
import com.lowdragmc.kilagraph.rendertype.runtime.SurfaceValues;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.systems.RenderSystem;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;

/**
 * What one pass of a material means to one draw: the shader's program, every texture parameter resolved for this
 * draw, the parameter values, the tint and the state. Resolved once per pass, with the GL state and uniforms set from
 * it, so the batched path, the single-subject path and the pack path cannot disagree about what a material said
 * (design doc 48 §5.3, §5.4). The record of one texture, a tint and three switches it replaced never read the shader
 * (an unlit material was lit) and dropped every parameter after the base colour.
 *
 * @see #discardBelow where a blend mode becomes a number, the one place the fragment stage is kept
 *      free of a mode enum
 */
public final class DrawMaterial {

    /** What every cutout and translucent entity shader in the game discards below. */
    static final float BLEND_FLOOR = 0.1f;

    /** {@link #applyLayerAlpha}: what Photon takes for less than all, and thirty over each other hide four percent. */
    private static final float SEEN_PAST_ADDED = 0.9985f;

    private static final float[] NO_FOG_COLOR = {0f, 0f, 0f, 1f};

    /**
     * What an unassigned material slot draws as: the missing texture, untinted, two-sided.
     *
     * <p>Unassigned renders visibly unassigned rather than silently falling back to whatever the mesh file carried
     * (Unity {@code sharedMaterials} semantics), so the point is to be seen: two-sided, because a slot wrong on one
     * side and invisible on the other is harder to notice than one that is simply wrong.
     */
    private static final MaterialData UNASSIGNED =
            MaterialData.defaultMaterial("").withTwoSided(true).withCutoff(BLEND_FLOOR);

    private static final ResolvedTexture[] NO_TEXTURES = new ResolvedTexture[0];

    /**
     * What never changes for a shader (its texture parameters and their rectangle uniforms, the parameters that go up
     * as values, and the uniform each goes up through), worked out once, so resolving a pass every frame is the
     * textures and nothing else.
     */
    private record Layout(
            MaterialParam[] textures,
            String[] samplers,
            String[] rects,
            MaterialParam[] values,
            String[] valueUniforms) {

        static Layout of(ShaderDescription shader) {
            ShaderProgram program = ShaderPrograms.program(shader);
            List<MaterialParam> textures = new ArrayList<>();
            List<MaterialParam> values = new ArrayList<>();
            for (MaterialParam param : shader.params()) {
                if (param.type() == MaterialParamType.TEXTURE) {
                    textures.add(param);
                } else if (!param.name().equals(shader.tintParam()) && !param.usesCustomPrimitiveData()) {
                    // the tint goes up per draw or per instance, not as a uniform here; one read from the drawn
                    // object's custom primitive data is the object's, and no part of the material at all
                    values.add(param);
                }
            }
            String[] samplers = new String[textures.size()];
            String[] rects = new String[textures.size()];
            for (int i = 0; i < rects.length; i++) {
                samplers[i] = program.uniformOf(textures.get(i).name());
                rects[i] = samplers[i] + "Rect";
            }
            String[] valueUniforms = new String[values.size()];
            for (int i = 0; i < valueUniforms.length; i++) {
                valueUniforms[i] = program.uniformOf(values.get(i).name());
            }
            return new Layout(
                    textures.toArray(MaterialParam[]::new),
                    samplers,
                    rects,
                    values.toArray(MaterialParam[]::new),
                    valueUniforms);
        }
    }

    /**
     * By shader identity, weakly: a registered description lives as long as the game, a shader graph's until the graph
     * is saved again (doc 77 §3.1).
     */
    private static final Map<ShaderDescription, Layout> LAYOUTS = Collections.synchronizedMap(new WeakHashMap<>());

    /** See {@link #writeDepthForMasks}. Render thread. */
    private static boolean depthForMasks;

    private final ShaderDescription shader;
    private final ShaderProgram program;
    private final MaterialData material;
    private final Layout layout;
    private final ResolvedTexture[] textures;
    private final ResolvedTexture packTexture;

    @Nullable
    private final ResolvedTexture packNormal;

    @Nullable
    private final ResolvedTexture packSpecular;

    private final float r;
    private final float g;
    private final float b;
    private final float a;
    private final BlendMode blend;
    private final boolean twoSided;
    private final float cutoff;
    private final boolean backThenFront;
    private final boolean overlay;

    @Nullable
    private final ResourceLocation packItem;

    private final int order;

    private final boolean fixed;

    private final BatchKey batchKey;

    // the program's answers, asked per section per frame, held here rather than a load further away
    private final ShaderProgram.PackProgram packKind;
    private final boolean samplesScene;
    private final boolean depthWrite;

    private final boolean glowPass;

    /** A glow's: its pass leaves no pixel out, or what draws it cuts the same ones out itself ({@link #applyState}). */
    private final boolean glowOverWhole;

    private final boolean baseBlends;
    private final boolean depthOnly;
    private final boolean withoutGlow;
    private final ShaderDescription.DepthTest depthTest;

    @Nullable
    private SurfaceValues packValues;

    /**
     * A glow's: whether it is drawn from its texture's copy that is clear where it does not glow ({@link GlowMasks}).
     * Not a texture that changes from draw to draw (a World UI's picture), which a copy would freeze.
     */
    private final boolean glowMasked;

    @Nullable
    private final DrawMaterial glowDepth;

    /** Its glow under a shader pack, made the first time a pack asks; null with none. */
    @Nullable
    private DrawMaterial glow;

    private boolean glowAsked;

    @Nullable
    private DrawMaterial lateGlow;

    /** The last {@link #depthFor} made, which holds the one before it. */
    @Nullable
    private DrawMaterial depth;

    @Nullable
    private DrawMaterial depthAlone;

    @Nullable
    private DrawMaterial onDepth;

    @Nullable
    private DrawMaterial standIn;

    private final boolean refracts;
    private final ShaderPrograms.Purpose purpose;

    @Nullable
    private DrawMaterial refraction;

    /** The group this pass last joined in a batch, kept so a pass kept between frames does not make its key again. */
    @Nullable
    InstanceBatcher.GroupKey groupKey;

    /**
     * @param given what the texture parameters of these names sample instead of their bindings, for a pass drawn by
     *              another's program than its own
     */
    private DrawMaterial(
            MaterialData material,
            ShaderDescription shader,
            MaterialDrawContext context,
            boolean overlay,
            @Nullable ResourceLocation packItem,
            int order,
            Map<String, ResolvedTexture> given) {
        this.material = material;
        this.shader = shader;
        this.program = ShaderPrograms.program(shader);
        this.layout = LAYOUTS.computeIfAbsent(shader, Layout::of);
        MaterialParam[] params = layout.textures();
        this.textures = params.length == 0 ? NO_TEXTURES : new ResolvedTexture[params.length];
        String packParam = program.packTexture() != null ? program.packTexture() : BuiltinShaders.BASE_COLOR;
        String normalParam = program.packNormal() != null ? program.packNormal() : BuiltinShaders.NORMAL;
        String specularParam = program.packSpecular() != null ? program.packSpecular() : BuiltinShaders.SPECULAR;
        int packIndex = -1;
        ResolvedTexture resolvedNormal = null;
        ResolvedTexture resolvedSpecular = null;
        boolean allFixed = true;
        for (int i = 0; i < params.length; i++) {
            MaterialParam param = params[i];
            var binding = material.texture(param.name());
            // whatever its binding means (a file by name, or a source the game supplies for this draw),
            // asked per draw and never cached by binding: the same one on two bodies is two
            ResolvedTexture instead = given.get(param.name());
            textures[i] = instead != null ? instead : TextureSourceResolvers.resolve(binding, param.unbound(), context);
            allFixed &= instead != null || TextureSourceResolvers.fixed(binding);
            if (packIndex < 0 && param.name().equals(packParam)) {
                packIndex = i;
            }
            if (resolvedNormal == null && param.name().equals(normalParam) && !binding.isEmpty()) {
                resolvedNormal = textures[i];
            }
            if (resolvedSpecular == null && param.name().equals(specularParam) && !binding.isEmpty()) {
                resolvedSpecular = textures[i];
            }
        }
        this.packTexture = packIndex >= 0
                ? textures[packIndex]
                : textures.length > 0
                        ? textures[0]
                        : TextureSourceResolvers.whole(TextureSourceResolvers.white(), ResolvedTexture.Filter.AS_IS);
        this.packNormal = resolvedNormal;
        this.packSpecular = resolvedSpecular;
        MaterialValue tint = shader.tintParam() == null ? null : material.param(shader.tintParam());
        boolean tinted = tint != null && tint.type() == MaterialParamType.COLOR;
        this.r = tinted ? tint.component(0) : 1f;
        this.g = tinted ? tint.component(1) : 1f;
        this.b = tinted ? tint.component(2) : 1f;
        this.a = tinted ? tint.component(3) : 1f;
        this.blend = material.blend();
        this.twoSided = material.twoSided();
        this.cutoff = discardBelow(blend, material.cutoff());
        this.backThenFront = material.backThenFront();
        this.overlay = overlay;
        this.packItem = packItem;
        this.order = order;
        this.fixed = allFixed;
        this.glowPass = false;
        this.glowOverWhole = false;
        this.glowMasked = false;
        this.glowDepth = null;
        this.baseBlends = blends();
        this.depthOnly = false;
        this.withoutGlow = false;
        this.packKind = program.pack();
        this.samplesScene = program.samplesScene();
        this.depthWrite =
                shader.depthWrite() && (!blends() || blends(shader.defaults().blend()));
        this.depthTest = shader.depthTest();
        this.refracts = blends() && program.refracts();
        this.purpose = ShaderPrograms.Purpose.SURFACE;
        this.batchKey = new BatchKey(this);
    }

    /** A pass drawn over another's, of the same material: a glow, a depth alone, what bends the picture behind it. */
    private DrawMaterial(Derived made) {
        DrawMaterial base = made.base;
        this.material = base.material;
        this.shader = base.shader;
        this.program = base.program;
        this.layout = base.layout;
        this.textures = base.textures;
        this.packTexture = made.packTexture;
        this.packNormal = null;
        this.packSpecular = null;
        this.r = made.r;
        this.g = made.g;
        this.b = made.b;
        this.a = base.a;
        this.blend = made.blend;
        this.twoSided = base.twoSided;
        this.cutoff = made.cutoff;
        this.backThenFront = false;
        this.overlay = true;
        this.packItem = base.packItem;
        this.order = made.order;
        this.fixed = base.fixed;
        this.packKind = made.packKind;
        this.samplesScene = made.samplesScene;
        this.depthWrite = made.depthOnly;
        this.glowPass = made.glowPass;
        this.glowOverWhole = made.glowOverWhole;
        this.glowMasked = made.glowMasked;
        this.glowDepth = made.glowDepth;
        this.baseBlends = !made.depthOnly && base.blends();
        this.depthOnly = made.depthOnly;
        this.withoutGlow = made.withoutGlow;
        this.depthTest = made.depthTest;
        this.refracts = false;
        this.purpose = made.purpose;
        this.batchKey = new BatchKey(this);
    }

    /** What may set a pass made of another apart from it: the other's until it is changed. */
    private static final class Derived {
        final DrawMaterial base;
        ResolvedTexture packTexture;
        float r;
        float g;
        float b;
        BlendMode blend;
        float cutoff;
        int order;
        ShaderProgram.PackProgram packKind;
        boolean samplesScene;
        ShaderDescription.DepthTest depthTest;
        boolean glowPass;
        boolean glowOverWhole;
        boolean glowMasked;

        @Nullable
        DrawMaterial glowDepth;

        boolean depthOnly;
        boolean withoutGlow;
        ShaderPrograms.Purpose purpose = ShaderPrograms.Purpose.SURFACE;

        Derived(DrawMaterial base) {
            this.base = base;
            this.packTexture = base.packTexture;
            this.r = base.r;
            this.g = base.g;
            this.b = base.b;
            this.blend = base.blend;
            this.cutoff = base.cutoff;
            this.order = base.order;
            this.packKind = base.packKind;
            this.samplesScene = base.samplesScene;
            this.depthTest = base.depthTest;
        }
    }

    /**
     * Resolves one pass for this draw.
     *
     * @param overlay  whether it is an overlay, which the overlay rules (no shadow, a draw distance) apply to
     * @param packItem the item a shader pack is told this pass is, or null
     * @param order    the pass's place among the section's passes, the order a batch draws them in
     */
    public static DrawMaterial of(
            MaterialData material,
            boolean overlay,
            @Nullable ResourceLocation packItem,
            MaterialDrawContext context,
            int order) {
        return new DrawMaterial(material, material.shader(), context, overlay, packItem, order, Map.of());
    }

    /** An unassigned slot as a pass. */
    public static DrawMaterial ofUnassigned(MaterialDrawContext context) {
        return new DrawMaterial(UNASSIGNED, UNASSIGNED.shader(), context, false, null, 0, Map.of());
    }

    /**
     * This pass as {@code es:lit} draws it (its main texture and its tint), for when its own shader's program could not
     * be built. Drawn rather than dropped: a material whose GLSL is broken should look plain, not vanish. A glow is what
     * only that program tells from the rest, and adds nothing.
     */
    public DrawMaterial asLit(MaterialDrawContext context) {
        if (shader == BuiltinShaders.LIT) {
            return this;
        }
        RenderPaths.countPlainFallback();
        MaterialData lit = plain(glowPass ? MaterialValue.color(0f, 0f, 0f, a) : MaterialValue.color(r, g, b, a));
        DrawMaterial drawn = new DrawMaterial(
                depthOnly ? lit.withBlend(material.blend()) : lit,
                BuiltinShaders.LIT,
                context,
                overlay,
                packItem,
                order,
                Map.of(BuiltinShaders.BASE_COLOR, packTexture));
        if (depthOnly) {
            return drawn.depthFor(order);
        }
        return depthTest != shader.depthTest() ? drawn.onDepthUnder(withoutGlow) : drawn;
    }

    /** What {@code es:lit} takes of this pass's material, tinted {@code tint}. */
    private MaterialData plain(MaterialValue tint) {
        return MaterialData.defaultMaterial(material.name())
                .withParam(BuiltinShaders.TINT, tint)
                .withBlend(blend)
                .withTwoSided(twoSided)
                .withCutoff(material.cutoff())
                .withBackThenFront(backThenFront);
    }

    // ---- what it is

    /** The texture a shader pack's program and the CPU fallback draw with, and what a recording notes. */
    public ResourceLocation texture() {
        return packTexture.texture();
    }

    /** Render thread: a glow's is its texture's copy clear where it does not glow, made when first asked. */
    public ResolvedTexture packTexture() {
        return glowMasked ? GlowMasks.of(packTexture) : packTexture;
    }

    /** Explicit LabPBR normal map ({@code _n}) for a shader pack's {@code normals} sampler, or null when unbound. */
    @Nullable
    public ResolvedTexture packNormal() {
        return packNormal;
    }

    /** Explicit LabPBR specular map ({@code _s}) for a shader pack's {@code specular} sampler, or null when unbound. */
    @Nullable
    public ResolvedTexture packSpecular() {
        return packSpecular;
    }

    public ShaderDescription shader() {
        return shader;
    }

    /**
     * The texels of the drawn object's custom primitive data its program reads: what each instance of its batch
     * carries after its header ({@link ShaderDescription#customPrimitiveDataTexels()}).
     */
    public int customDataTexels() {
        return shader.customPrimitiveDataTexels();
    }

    public ShaderProgram program() {
        return program;
    }

    public float r() {
        return r;
    }

    public float g() {
        return g;
    }

    public float b() {
        return b;
    }

    public float a() {
        return a;
    }

    public BlendMode blend() {
        return blend;
    }

    public boolean twoSided() {
        return twoSided;
    }

    public boolean backThenFront() {
        return backThenFront;
    }

    /** The alpha below which a pixel is discarded, already reduced by {@link #discardBelow}. */
    public float cutoff() {
        return cutoff;
    }

    @Nullable
    public ResourceLocation packItem() {
        return packItem;
    }

    public int order() {
        return order;
    }

    /**
     * Whether every texture it binds resolves the same for every draw and every body until the resources reload
     * ({@link TextureSourceResolvers#fixed}): one that is may be kept between frames ({@code MaterialPassCache}).
     */
    public boolean fixed() {
        return fixed;
    }

    /**
     * Whether our own program draws this pass under a shader pack, over the frame once the pack has lit it (doc 77
     * §3.4): one no light reaches, or one whose program in the pack is still being built or cannot be. The answer is for
     * the pass the pack is drawing now. Render thread.
     */
    public boolean ownUnderPack() {
        return switch (packKind) {
            case OWN -> true;
            case SURFACE -> (waitsUnderPack() ? waitingPackProgram() : packProgram()) == null;
            case ENTITIES -> waitsUnderPack() && IrisCompat.waitingEntityShader() == null;
            case UNLIT, GLINT -> false;
        };
    }

    /**
     * What the pack draws right under this pass, which is {@linkplain #ownUnderPack ours} and goes over its picture: the
     * same with its program for what glows. Behind its water and glass, where ours is hidden, that is what is seen, and
     * its reflections and its blur by distance find the object there. Null for one that blends, which would show twice,
     * and for one that program {@linkplain ShaderProgram#wholeUnderPack cannot stand in for}.
     */
    @Nullable
    public DrawMaterial standIn() {
        if (packKind != ShaderProgram.PackProgram.OWN
                || !program.wholeUnderPack()
                || blends()
                || !writesDepthUnderPack()) {
            return null;
        }
        if (standIn == null) {
            Derived made = new Derived(this);
            made.packKind = ShaderProgram.PackProgram.UNLIT;
            standIn = new DrawMaterial(made);
        }
        return standIn;
    }

    /**
     * Whether a shader pack draws this pass later than it is asked for, once it starts on what is see-through ({@code
     * IrisBatch.flushWaiting}): one that is lit and blends, in a pack that would otherwise have it cover what is behind
     * it whatever its alpha ({@link IrisCompat#blendedEntitiesWait}). Asked as {@link #ownUnderPack} is.
     */
    public boolean waitsUnderPack() {
        if (!blends() || glowPass) {
            return false;
        }
        return switch (packKind) {
            case ENTITIES -> IrisCompat.blendedEntitiesWait();
            case SURFACE -> packSurface() != null && packSurface().waits();
            case OWN, UNLIT, GLINT -> false;
        };
    }

    /**
     * Whether this pass, over one that {@linkplain #waitsUnderPack waits}, is drawn as it is asked for all the same: one
     * the pack lights that hides what is under it. Nearer than what waits it stays in front, and a pack's program for
     * what is see-through need not leave anything solid.
     */
    public boolean hidesWaiting() {
        return litByPack() && !blends() && shader.depthTest() != ShaderDescription.DepthTest.EQUAL && !ownUnderPack();
    }

    /**
     * {@code passes} without those from {@code from}, the first that waits, that a later one {@linkplain #hidesWaiting
     * hides} whole: drawn after it they could still show, as a pack may pull what is see-through towards the camera. The
     * same list when there are none.
     */
    public static List<DrawMaterial> withoutHidden(List<DrawMaterial> passes, int from) {
        for (int over = passes.size() - 1; over > from; over--) {
            if (passes.get(over).covers(passes.subList(from, over))) {
                List<DrawMaterial> seen = new ArrayList<>(passes.subList(0, from));
                seen.addAll(passes.subList(over, passes.size()));
                return seen;
            }
        }
        return passes;
    }

    private boolean covers(List<DrawMaterial> under) {
        if (!hidesWaiting() || !coversWhole() || displaces()) {
            return false;
        }
        for (DrawMaterial pass : under) {
            // a program of ours may move its vertices without saying so
            if (pass.packKind == ShaderProgram.PackProgram.OWN
                    || pass.displaces()
                    || pass.twoSided && !twoSided
                    || pass.shader.depthTest() == ShaderDescription.DepthTest.ALWAYS) {
                return false;
            }
        }
        return true;
    }

    /**
     * Whether the pack draws this pass over one that {@linkplain #waitsUnderPack waits}, with the same program. What it
     * does not light (a glint, an unlit overlay) our own programs draw after the pack: its other programs mostly write
     * what it is no longer going to light by then.
     */
    public boolean drawnOverWaiting() {
        if (packKind == ShaderProgram.PackProgram.ENTITIES) {
            return IrisCompat.waitingEntityShader() != null;
        }
        return (blends() || shader.depthTest() == ShaderDescription.DepthTest.EQUAL) && waitingPackProgram() != null;
    }

    /** {@link #packProgram} for one that {@linkplain #waitsUnderPack waits}. */
    @Nullable
    public PackSurfaceProgram waitingPackProgram() {
        GraphSurface surface = packSurface();
        return surface == null ? null : surface.waiting();
    }

    /** Which of a shader pack's programs draws this pass; a glow's is not its shader's. */
    public ShaderProgram.PackProgram packKind() {
        return packKind;
    }

    /**
     * The pack's program with this pass's graph in it, for what the pack is drawing now (the level, the hands, its
     * shadow map). Null while it is being built or when it cannot be, for a graph no light reaches but in the shadow
     * map, and for a pass that is no graph's.
     */
    @Nullable
    public PackSurfaceProgram packProgram() {
        if (glowPass) {
            return packKind == ShaderProgram.PackProgram.SURFACE
                    ? program.packSurface().emission(baseBlends)
                    : null;
        }
        GraphSurface surface = packSurface();
        return surface == null ? null : surface.program(blends());
    }

    @Nullable
    private GraphSurface packSurface() {
        return packKind == ShaderProgram.PackProgram.SURFACE && !glowPass ? program.packSurface() : null;
    }

    /** Whether this pass blends, or for a glow the pass it lies over. */
    public boolean baseBlends() {
        return baseBlends;
    }

    public SurfaceValues packValues() {
        if (packValues == null) {
            packValues = new SurfaceMaterialValues(
                    Objects.requireNonNull(program.packSurface()),
                    material,
                    layout.textures(),
                    textures,
                    layout.values());
        }
        return packValues;
    }

    /** Whether a shader pack lights this pass, and so its back faces as the side seen ({@code PackBackFaces}). */
    public boolean litByPack() {
        GraphSurface surface = packSurface();
        return !depthOnly && (packKind == ShaderProgram.PackProgram.ENTITIES || surface != null && surface.lit());
    }

    /**
     * This pass's depth alone, drawn right before the section's pass of that {@code order} and as far towards the
     * camera: for one drawn by another program than those under it, whose depth is then not exact enough for a decal or a
     * glint to be drawn only where they were.
     */
    public DrawMaterial depthFor(int order) {
        for (DrawMaterial made = depth; made != null; made = made.depth) {
            if (made.order == order) {
                return made;
            }
        }
        // the pack's own programs cut out below that, whatever the material says
        float cutoff = packKind == ShaderProgram.PackProgram.ENTITIES || packKind == ShaderProgram.PackProgram.UNLIT
                ? Math.min(this.cutoff, BLEND_FLOOR)
                : this.cutoff;
        DrawMaterial made = depthOnly(order, cutoff, program.besidePack());
        made.depth = depth;
        depth = made;
        return made;
    }

    /** This pass's depth alone, exactly as our own program leaves it with its colour. */
    DrawMaterial depthAlone() {
        if (depthAlone == null) {
            depthAlone = depthOnly(order, cutoff, purpose);
        }
        return depthAlone;
    }

    private DrawMaterial depthOnly(int order, float cutoff, ShaderPrograms.Purpose purpose) {
        Derived made = new Derived(this);
        made.purpose = purpose;
        made.order = order;
        made.cutoff = cutoff;
        made.blend = BlendMode.OPAQUE;
        made.depthOnly = true;
        made.depthTest = ShaderDescription.DepthTest.LEQUAL;
        return new DrawMaterial(made);
    }

    /**
     * This pass once more, by our own program and only where a pass of ours under it left its depth: for one the pack
     * drew before that pass, which covered it. In our own light, not the pack's.
     *
     * @param withoutGlow when its glow is drawn late by itself, over all of this
     */
    public DrawMaterial onDepthUnder(boolean withoutGlow) {
        if (onDepth == null || onDepth.withoutGlow != withoutGlow) {
            Derived made = new Derived(withoutGlow ? withGlowApart() : this);
            made.withoutGlow = withoutGlow;
            made.purpose = withoutGlow ? made.base.program.besidePack() : purpose;
            made.depthTest = ShaderDescription.DepthTest.EQUAL;
            onDepth = new DrawMaterial(made);
        }
        return onDepth;
    }

    public boolean isDepthOnly() {
        return depthOnly;
    }

    /**
     * Whether this pass bends what is seen through it: its shader has a program for that, and it blends. One that does
     * not blend hides what is behind it.
     */
    public boolean refracts() {
        return refracts;
    }

    /** What this pass, which {@linkplain #refracts refracts}, draws into the offsets the picture is bent by. */
    public DrawMaterial refraction() {
        if (refraction == null) {
            Derived made = new Derived(this);
            made.packKind = ShaderProgram.PackProgram.OWN;
            made.samplesScene = program.samplesScene(ShaderPrograms.Purpose.REFRACTION);
            made.purpose = ShaderPrograms.Purpose.REFRACTION;
            if (depthTest != ShaderDescription.DepthTest.ALWAYS) {
                // never equal: another program than the surface's need not put it at exactly the same depth
                made.depthTest = ShaderDescription.DepthTest.LEQUAL;
            }
            refraction = new DrawMaterial(made);
        }
        return refraction;
    }

    /**
     * Which of its shader's programs draws this pass. {@link #asLit} cannot stand in for a {@link
     * ShaderPrograms.Purpose#REFRACTION}: its colours would be read as offsets.
     */
    public ShaderPrograms.Purpose purpose() {
        return purpose;
    }

    private boolean isRefraction() {
        return purpose == ShaderPrograms.Purpose.REFRACTION;
    }

    /** Whether this pass leaves a depth of its own under a shader pack, where one that blends does ({@link #depthWrite()}). */
    public boolean writesDepthUnderPack() {
        return !glowPass && shader.depthWrite() && shader.depthTest() != ShaderDescription.DepthTest.EQUAL;
    }

    /** Whether it draws every pixel its triangles cover. */
    private boolean coversWhole() {
        return blend == BlendMode.OPAQUE && shader.depthTest() == ShaderDescription.DepthTest.LEQUAL;
    }

    /**
     * Whether a pack that draws this over another pass writes its depth, where the others leave the one under them for
     * what tests for it (a glint, a decal). One that moves its vertices (a lit shell around a body) does not lie there,
     * and many packs paint the sky over what has no depth of its own.
     */
    public boolean ownDepthUnderPack() {
        return !glowPass && !blends() && order > 0 && displaces();
    }

    private boolean displaces() {
        GraphSurface surface = program.packSurface();
        return surface != null && surface.displaces();
    }

    /**
     * Whether this is a pass's glow. One a pack draws ({@link #packGlow()}) is in the pack's blend for glowing eyes, not
     * its own.
     */
    public boolean isPackGlow() {
        return glowPass;
    }

    /**
     * What a shader pack's entity program leaves out of this pass: its glow ({@link ShaderProgram#packGlowTexture()}),
     * which our own program adds on top of the light and the pack's does not read. Drawn after it with the pack's
     * glowing-eyes program, full-bright in whatever the pack makes of it, as vanilla draws a spider's eyes. A lit
     * graph's is its Emission block's colour, which some packs are told of with the rest of it instead ({@link
     * GraphSurface#emission}). Null when the pack does not light it, or its glow colour is black.
     */
    @Nullable
    public DrawMaterial packGlow() {
        if (glowAsked) {
            return glow;
        }
        glowAsked = true;
        GraphSurface surface = packSurface();
        if (surface != null) {
            if (surface.lit() && surface.emits()) {
                glow = glow(packTexture, false, r, g, b, false);
            }
            return glow;
        }
        if (packKind != ShaderProgram.PackProgram.ENTITIES) {
            return null;
        }
        String colorParam = program.packGlowColor() != null ? program.packGlowColor() : BuiltinShaders.EMISSION_COLOR;
        MaterialValue color = material.param(colorParam);
        if (color == null
                || color.type() != MaterialParamType.COLOR
                || color.component(0) <= 0f && color.component(1) <= 0f && color.component(2) <= 0f) {
            return null;
        }
        String textureParam = program.packGlowTexture() != null ? program.packGlowTexture() : BuiltinShaders.EMISSION;
        MaterialParam[] params = layout.textures();
        for (int i = 0; i < params.length; i++) {
            if (params[i].name().equals(textureParam)) {
                boolean masked = TextureSourceResolvers.fixed(material.texture(textureParam));
                glow = glow(textures[i], masked, color.component(0), color.component(1), color.component(2), false);
                return glow;
            }
        }
        return null;
    }

    /**
     * This pass's glow, added over it as vanilla adds a spider's eyes over the spider. Writes no depth and casts no
     * shadow; its alpha is this one's tint's.
     *
     * @param late drawn by this pass's own program ({@link #lateGlow()}), which works the glow out itself from its
     *             texture and tint; the pack's is given the glow's texture and colour
     */
    private DrawMaterial glow(ResolvedTexture texture, boolean masked, float r, float g, float b, boolean late) {
        boolean surface = packKind == ShaderProgram.PackProgram.SURFACE;
        Derived made = new Derived(this);
        made.packTexture = texture;
        made.r = r;
        made.g = g;
        made.b = b;
        made.blend = BlendMode.ADDITIVE;
        made.packKind = late
                ? ShaderProgram.PackProgram.OWN
                : surface ? ShaderProgram.PackProgram.SURFACE : ShaderProgram.PackProgram.UNLIT;
        made.samplesScene = false;
        made.purpose = late ? program.besidePack() : ShaderPrograms.Purpose.SURFACE;
        made.glowPass = true;
        made.glowMasked = masked;
        if (late && !blends() && depthTest == ShaderDescription.DepthTest.LEQUAL && writesDepthUnderPack()) {
            made.glowDepth = depthFor(order);
        } else if (late || surface) {
            made.glowOverWhole = depthTest != ShaderDescription.DepthTest.EQUAL;
        } else {
            made.glowOverWhole = coversWhole();
            made.cutoff = BLEND_FLOOR;
        }
        return new DrawMaterial(made);
    }

    /**
     * Whether {@link #lateGlow} draws the glow of this pass, which the pack draws: it cannot be told that the pass glows
     * ({@link GraphSurface#glowsLate}), or its program for glowing eyes would show it wrong ({@link
     * IrisCompat#glowIsOurs}).
     */
    public boolean glowsLate() {
        if (!LatePass.takesOurs() || packGlow() == null) {
            return false;
        }
        GraphSurface surface = packSurface();
        return surface != null
                ? surface.glowsLate(blends()) && !ownUnderPack()
                : IrisCompat.glowIsOurs(blends()) && IrisCompat.entityShader(blends()) != null;
    }

    /**
     * This pass's glow as our own program draws it over the finished frame, for one that {@linkplain #waitsUnderPack
     * waited} or {@linkplain #glowsLate glows late}: a pack's water glows by which block it is, not by what the surface
     * says, and over it many a pack's glowing-eyes program shows nothing.
     */
    @Nullable
    public DrawMaterial lateGlow() {
        DrawMaterial pack = packGlow();
        if (lateGlow == null && pack != null) {
            lateGlow = withGlowApart().glow(packTexture, false, r, g, b, true);
        }
        return lateGlow;
    }

    /**
     * What is to be drawn right before this {@linkplain #lateGlow late glow}, as far towards the camera: the depth of the
     * pass that glows, which it is then added at alone. As far forward as it takes to be over what the pack drew, a
     * surface just under another would add its glow to that one (an eye, through its pupil). Another that does not glow
     * itself is not known of here, and within those millimetres the glow does show over it. Null for one that goes by the
     * depth it finds.
     */
    @Nullable
    public DrawMaterial glowDepth() {
        return glowDepth;
    }

    /**
     * This pass by a program of ours that can draw its glow alone or leave it out: a graph's own, or {@code es:lit}'s
     * given what a pack is given of another shader's material. For one with a {@linkplain #packGlow() glow}.
     */
    private DrawMaterial withGlowApart() {
        if (packKind == ShaderProgram.PackProgram.SURFACE
                || shader == BuiltinShaders.LIT
                || shader == BuiltinShaders.LIT_DECAL) {
            return this;
        }
        DrawMaterial pack = Objects.requireNonNull(packGlow());
        boolean decal = shader.depthTest() == ShaderDescription.DepthTest.EQUAL;
        return new DrawMaterial(
                plain(MaterialValue.color(r, g, b, a))
                        .withParam(BuiltinShaders.EMISSION_COLOR, MaterialValue.color(pack.r, pack.g, pack.b, 1f)),
                decal ? BuiltinShaders.LIT_DECAL : BuiltinShaders.LIT,
                MaterialDrawContext.NONE,
                overlay,
                packItem,
                order,
                Map.of(BuiltinShaders.BASE_COLOR, packTexture, BuiltinShaders.EMISSION, pack.packTexture));
    }

    /**
     * {@code passes} with each one's {@linkplain #packGlow() glow} right after it, but those that {@linkplain
     * #glowsLate glow late}: what a shader pack draws of them. The same list when none glows.
     */
    public static List<DrawMaterial> withPackGlows(List<DrawMaterial> passes) {
        List<DrawMaterial> with = null;
        for (int p = 0; p < passes.size(); p++) {
            DrawMaterial pass = passes.get(p);
            DrawMaterial glow = pass.glowsLate() ? null : pass.packGlow();
            if (glow != null && glow.packKind == ShaderProgram.PackProgram.SURFACE && glow.packProgram() == null) {
                glow = null; // the pack draws it with its pass, or our own program does both
            }
            if (glow != null && with == null) {
                with = new ArrayList<>(passes.size() + 1);
                with.addAll(passes.subList(0, p));
            }
            if (with != null) {
                with.add(pass);
                if (glow != null) {
                    with.add(glow);
                }
            }
        }
        return with == null ? passes : with;
    }

    /**
     * {@code waiting}, those of a section's {@code passes} that {@linkplain #waitsUnderPack wait}, with {@link #depthFor}
     * of what is under a decal right before it. Less-or-equal in place of equal would draw it over the pixels cut out
     * under it too. The same list where none needs that.
     *
     * <p>Only between passes the pack's own program draws: one with a graph in it is another program again.
     */
    public static List<DrawMaterial> withDepthUnderDecals(List<DrawMaterial> passes, List<DrawMaterial> waiting) {
        List<DrawMaterial> with = null;
        for (int p = 0; p < waiting.size(); p++) {
            DrawMaterial pass = waiting.get(p);
            List<DrawMaterial> depths = pass.packKind == ShaderProgram.PackProgram.ENTITIES
                            && pass.depthTest() == ShaderDescription.DepthTest.EQUAL
                    ? depthsUnder(passes, pass.order)
                    : List.of();
            if (!depths.isEmpty() && with == null) {
                with = new ArrayList<>(waiting.size() + depths.size());
                with.addAll(waiting.subList(0, p));
            }
            if (with != null) {
                with.addAll(depths);
                with.add(pass);
            }
        }
        return with == null ? waiting : with;
    }

    /** The depths to draw for the one of that {@code order}; none when it needs none, or not all can be. */
    private static List<DrawMaterial> depthsUnder(List<DrawMaterial> passes, int order) {
        List<DrawMaterial> depths = new ArrayList<>();
        for (DrawMaterial pass : passes) {
            if (pass.order >= order) {
                break;
            }
            if (!pass.writesDepthUnderPack()) {
                continue;
            }
            if (pass.coversWhole()
                    || pass.packKind != ShaderProgram.PackProgram.ENTITIES
                            && pass.packKind != ShaderProgram.PackProgram.UNLIT) {
                return List.of();
            }
            depths.add(pass.depthFor(order));
        }
        return depths;
    }

    /** Whether this pass reads what is behind it (a shader graph's Scene Color or Scene Depth): drawn late. */
    public boolean samplesScene() {
        return samplesScene;
    }

    /** Whether what it draws is made of the colours of what is behind it (a shader graph's Scene Color). */
    public boolean readsSceneColor() {
        return samplesScene && !depthOnly && !isRefraction() && program.readsSceneColor();
    }

    /**
     * Whether a draw writes depth: the shader's say, but none where a material turns blending on over a shader that
     * does not blend. A see-through surface that wrote depth would stand in for what is behind it in everything that reads the
     * depth buffer afterwards — the lights a deferred pass adds, a later see-through surface's test — so a headlight
     * seen through a windscreen lit the glass rather than the road. Unreal's translucent never writes scene depth
     * either. A shader made to blend that still writes depth was made so and keeps it.
     *
     * <p>Not in a picture a shader pack has yet to finish: there the shader's say holds ({@link #applyState()}), as
     * vanilla's translucent entities write depth. Seven packs of twenty-two read a pixel with no depth as sky and paint
     * over it, and the see-through prop vanished whole (doc 77 §8.15).
     */
    public boolean depthWrite() {
        return depthWrite;
    }

    public ShaderDescription.DepthTest depthTest() {
        return depthTest;
    }

    /**
     * Whether this pass reaches a shader pack's shadow map: no overlay (a glow is one) or glint, nor one that is not lit
     * and writes no depth, which would leave nothing there.
     */
    public boolean castsShadow() {
        return !overlay && packKind != ShaderProgram.PackProgram.GLINT && (shader.depthWrite() || litByPack());
    }

    /** Whether this material blends with what is behind it: what a batcher and a pack program choose by. */
    public boolean blends() {
        return blends(blend);
    }

    public static boolean blends(BlendMode mode) {
        return mode == BlendMode.TRANSLUCENT || mode == BlendMode.ADDITIVE;
    }

    /** What may share an instanced draw with this: everything but the per-instance tint. */
    public Object batchKey() {
        return batchKey;
    }

    /** The vanilla render type the CPU fallback draws this pass through. */
    public RenderType cpuRenderType() {
        return program.cpuFallback(texture(), blends());
    }

    /**
     * The alpha a pixel has to reach to survive, for a mode: Minecraft's own table.
     *
     * <p>Of the entity shaders the game ships, only the three genuinely opaque ones ({@code rendertype_entity_solid},
     * {@code _alpha}, {@code _no_outline}) keep every pixel; every cutout and every translucent one opens with
     * {@code if (color.a < 0.1) discard;}. So "it blends" does not mean "it keeps its invisible pixels" here.
     *
     * <p>Sending zero for translucent ("a mode that does not mask discards nothing") was wrong: an undiscarded pixel
     * still writes depth, so the invisible half of every quad hid whatever was drawn after it, such as the water behind
     * a character and the shadow under its own feet. It reads as a depth bug and is not one; depth writes are what the
     * game does with its own translucent entities. Six of the nine glTF sources in the dev library say
     * {@code alphaMode: BLEND}.
     */
    static float discardBelow(BlendMode blend, float cutoff) {
        return switch (blend) {
            case OPAQUE -> 0f;
            case CUTOUT -> cutoff;
            case TRANSLUCENT, ADDITIVE -> BLEND_FLOOR;
        };
    }

    // ---- what it does to GL

    /**
     * Sets the fixed-function state a pass runs with: the material's culling and blending, the shader's depth test and
     * depth write, then whatever the shader's program sets up beyond them (a glint's texture matrix and blend
     * function). Undone by {@link #clearState()}.
     *
     * <p>The depth state is the shader's, never the material's: a material that could turn off depth testing could
     * draw a character through a wall. Unreal draws the same line: {@code FMaterialInstanceBasePropertyOverrides}
     * covers blend mode, two-sidedness, the mask clip value and some shading options, but nothing about depth. What
     * the blend mode it does override takes with it is the depth write ({@link #depthWrite()}), as in Unreal, where
     * an instance made translucent draws in the translucent pass and writes no depth. In a shader pack's picture, its
     * shadow map included, it is the shader's again, as {@link #depthWrite()} says why; not in a layer that goes over
     * one ({@link LatePass#overPicture()}), where a pack would leave the sky out behind it.
     */
    public void applyState() {
        if (twoSided) {
            RenderSystem.disableCull();
        } else {
            RenderSystem.enableCull();
        }
        if (isRefraction()) {
            // offsets add up and the nearest depth is kept (Refraction), whatever the order they are drawn in
            RenderSystem.enableBlend();
            RenderSystem.blendFunc(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE);
            GL20.glBlendEquationSeparate(GL14.GL_FUNC_ADD, GL14.GL_MIN);
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(depthTest == ShaderDescription.DepthTest.ALWAYS ? GL11.GL_ALWAYS : GL11.GL_LEQUAL);
            RenderSystem.depthMask(false);
            program.setup();
            return;
        }
        switch (blend) {
            case TRANSLUCENT -> {
                RenderSystem.enableBlend();
                RenderSystem.defaultBlendFunc();
            }
            case ADDITIVE -> {
                // our own glow over a pass that does not blend is added as it is, whatever alpha the pixel has
                boolean whole = glowPass && packKind == ShaderProgram.PackProgram.OWN && !baseBlends;
                RenderSystem.enableBlend();
                RenderSystem.blendFuncSeparate(
                        whole ? GlStateManager.SourceFactor.ONE : GlStateManager.SourceFactor.SRC_ALPHA,
                        GlStateManager.DestFactor.ONE,
                        GlStateManager.SourceFactor.ZERO,
                        GlStateManager.DestFactor.ONE);
            }
            default -> RenderSystem.disableBlend();
        }
        RenderSystem.enableDepthTest();
        if (glowPass) {
            // Over a pass that may leave pixels out (cut out, see-through, a decal that failed its test), only where it
            // wrote depth, which under a pack it does whatever it blends: equal, as a glint lies over its base. Some
            // packs (SEUS PTGI, Sundial) put the glowing-eyes program's depth off the entity program's, where equal
            // draws nothing at all; over a pass that covers its triangles whole there is nothing to leave out, and
            // less-or-equal lights it there too, as vanilla's eyes are drawn (doc 77 §8.16)
            RenderSystem.depthFunc(glowOverWhole ? GL11.GL_LEQUAL : GL11.GL_EQUAL);
            RenderSystem.depthMask(false);
            return;
        }
        if (depthOnly) {
            program.setup();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(true);
            RenderSystem.colorMask(false, false, false, false);
            return;
        }
        RenderSystem.depthFunc(
                switch (depthTest) {
                    case LEQUAL -> GL11.GL_LEQUAL;
                    case EQUAL -> GL11.GL_EQUAL;
                    case ALWAYS -> GL11.GL_ALWAYS;
                });
        RenderSystem.depthMask(depthWrite
                || depthForMasks
                || shader.depthWrite() && IrisCompat.isUsingShaderPack() && !LatePass.overPicture());
        program.setup();
    }

    /**
     * After {@link #applyState()}, in a target laid over the frame later, its alpha how much of the frame is still seen
     * past what was drawn into it ({@link IrisLateTarget}): as much as this pass leaves of the colour under it. None
     * where it does not blend, whatever alpha its texture has; a trace less than all where it only adds, as all of it is
     * what Photon's lights know a surface by that glows itself.
     */
    public void applyLayerAlpha() {
        if (depthOnly || glowPass) {
            return;
        }
        int source;
        int under;
        if (program.setsUp()) {
            boolean blends = GL11.glIsEnabled(GL11.GL_BLEND); // its own way, whatever the material says
            source = blends ? GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB) : GL11.GL_ONE;
            under = blends ? GL11.glGetInteger(GL14.GL_BLEND_DST_RGB) : GL11.GL_ZERO;
        } else {
            source = blends() ? GL11.GL_SRC_ALPHA : GL11.GL_ONE;
            under = blend == BlendMode.ADDITIVE ? GL11.GL_ONE : blends() ? GL11.GL_ONE_MINUS_SRC_ALPHA : GL11.GL_ZERO;
        }
        boolean byAlpha = under == GL11.GL_ZERO || under == GL11.GL_ONE_MINUS_SRC_ALPHA || under == GL11.GL_SRC_ALPHA;
        if (!byAlpha) {
            GL14.glBlendColor(0f, 0f, 0f, SEEN_PAST_ADDED);
        }
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(source, under, GL11.GL_ZERO, byAlpha ? under : GL14.GL_CONSTANT_ALPHA);
    }

    /**
     * While on, every pass writes depth whatever its shader says: an editor drawing which pixels a body covers (its
     * picking, its selection outline), where a pass that blends covers them as much as one that does not.
     */
    public static void writeDepthForMasks(boolean on) {
        depthForMasks = on;
    }

    /** Puts back what {@link #applyState()} changed: the state every entity draw expects to find. */
    public void clearState() {
        if (!glowPass) {
            program.clear();
        }
        if (depthOnly) {
            RenderSystem.colorMask(true, true, true, true);
        }
        if (isRefraction()) {
            RenderSystem.blendEquation(GL14.GL_FUNC_ADD);
        }
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        RenderSystem.defaultBlendFunc();
    }

    /**
     * Hands the program this pass's textures and parameter values. Every parameter, every draw:
     * programs are shared between materials, and one that only set what it changed would draw with
     * whatever the material before it left behind.
     */
    public void upload(ShaderInstance instance) {
        var textureManager = Minecraft.getInstance().getTextureManager();
        MaterialParam[] textureParams = layout.textures();
        for (int i = 0; i < textureParams.length; i++) {
            ResolvedTexture texture = textures[i];
            instance.setSampler(
                    layout.samplers()[i], texture.prepare(textureManager).getId());
            Uniform rect = instance.getUniform(layout.rects()[i]);
            if (rect != null) {
                rect.set(texture.u0(), texture.v0(), texture.u1(), texture.v1());
            }
        }
        MaterialParam[] values = layout.values();
        for (int i = 0; i < values.length; i++) {
            MaterialParam param = values[i];
            Uniform uniform = instance.getUniform(layout.valueUniforms()[i]);
            MaterialValue value = material.param(param.name());
            if (uniform == null || value == null) {
                continue;
            }
            value = asDeclared(param, value);
            switch (param.type()) {
                case INT -> uniform.set(value.asInt());
                case BOOL -> uniform.set(value.asBool() ? 1 : 0);
                case FLOAT -> uniform.set(value.component(0));
                case VEC2 -> uniform.set(value.component(0), value.component(1));
                case VEC3 -> uniform.set(value.component(0), value.component(1), value.component(2));
                default -> uniform.set(value.component(0), value.component(1), value.component(2), value.component(3));
            }
        }
        Uniform alphaCutoff = instance.getUniform(ESShaderCompiler.ALPHA_CUTOFF);
        if (alphaCutoff != null) {
            alphaCutoff.set(cutoff);
        }
        Uniform emissionMode = instance.getUniform(ESShaderCompiler.EMISSION_MODE);
        if (emissionMode != null) {
            emissionMode.set(glowPass ? 1 : withoutGlow ? -1 : 0);
        }
        if (instance.FOG_COLOR != null) {
            // what is added over what is behind it fades out in the fog, as vanilla's glowing eyes do: mixed towards
            // the fog's colour it would add that too. A graph that asks for that colour is told black there as well
            instance.FOG_COLOR.set(blend == BlendMode.ADDITIVE ? NO_FOG_COLOR : RenderSystem.getShaderFogColor());
        }
        program.bind(instance);
    }

    /**
     * The value if it is of the parameter's type, else the parameter's default. An override kept from another shader
     * (withShader keeps them) or written by an older version of this one can be of another type, and a uniform set with
     * more components than it has overflows its buffer: what the shader declares is what goes up.
     */
    static MaterialValue asDeclared(MaterialParam param, MaterialValue value) {
        return value.type() == param.type() ? value : param.defaultValue();
    }

    /**
     * What may share an instanced draw: the same shader, textures as resolved, state, place among the passes, and
     * parameter values except the tint, which every instance carries for itself, so a crowd one script tints one by one
     * is still one draw.
     */
    private static final class BatchKey {
        private final DrawMaterial of;
        private final int hash;

        BatchKey(DrawMaterial of) {
            this.of = of;
            // by hand rather than Objects.hash: a key is made per pass per frame, and varargs box
            int h = of.shader.id().hashCode();
            h = 31 * h + Arrays.hashCode(of.textures);
            h = 31 * h + of.blend.hashCode();
            h = 31 * h + Boolean.hashCode(of.twoSided);
            h = 31 * h + Float.hashCode(of.cutoff);
            h = 31 * h + Boolean.hashCode(of.backThenFront);
            h = 31 * h + of.order;
            h = 31 * h + Boolean.hashCode(of.overlay);
            h = 31 * h + Boolean.hashCode(of.glowPass);
            h = 31 * h + Boolean.hashCode(of.glowOverWhole);
            h = 31 * h + Boolean.hashCode(of.baseBlends);
            h = 31 * h + Boolean.hashCode(of.depthOnly);
            h = 31 * h + Boolean.hashCode(of.withoutGlow);
            h = 31 * h + of.purpose.ordinal();
            h = 31 * h + of.depthTest.ordinal();
            this.hash = h;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof BatchKey other) || hash != other.hash) {
                return false;
            }
            DrawMaterial x = of;
            DrawMaterial y = other.of;
            return x.shader == y.shader
                    && Arrays.equals(x.textures, y.textures)
                    && x.blend == y.blend
                    && x.twoSided == y.twoSided
                    && x.cutoff == y.cutoff
                    && x.backThenFront == y.backThenFront
                    && x.order == y.order
                    && x.overlay == y.overlay
                    && x.glowPass == y.glowPass
                    && x.glowOverWhole == y.glowOverWhole
                    && x.baseBlends == y.baseBlends
                    && x.depthOnly == y.depthOnly
                    && x.withoutGlow == y.withoutGlow
                    && x.purpose == y.purpose
                    && x.depthTest == y.depthTest
                    && sameValuesButTint(x, y);
        }

        @Override
        public int hashCode() {
            return hash;
        }

        /** Textures are compared resolved and the tint is per instance, so the values left. */
        private static boolean sameValuesButTint(DrawMaterial x, DrawMaterial y) {
            if (x.material == y.material) {
                return true;
            }
            for (MaterialParam param : x.layout.values()) {
                if (!Objects.equals(x.material.param(param.name()), y.material.param(param.name()))) {
                    return false;
                }
            }
            return true;
        }
    }
}
