package com.lowdragmc.entitystudio.client.render;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.OptionalDouble;
import java.util.function.Function;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11C;

/**
 * EntityStudio's own render types: the ones vanilla, NeoForge and LDLib2 do not already have.
 *
 * <p>A {@link RenderType} subclass only because {@code RenderType.create} is protected, the same trick
 * {@code LDLibRenderTypes} plays. Nothing is ever instantiated.
 */
public final class ESRenderTypes extends RenderType {

    /**
     * LDLib2's {@code noDepthLines} at twice the width: the same x-ray lines, for the one bone the author has selected.
     *
     * <p>A second render type rather than a width on the first: a buffer source batches by type, so two widths in one
     * pass have to be two types. Everything else is copied on purpose: no depth test (a rig lives inside its mesh),
     * the view-offset layering that keeps the lines off the surface they cross, and the lines shader that reads the
     * vertex normal as the direction.
     */
    private static final RenderType THICK_NO_DEPTH_LINES = create(
            "es_thick_lines",
            DefaultVertexFormat.POSITION_COLOR_NORMAL,
            VertexFormat.Mode.LINES,
            256,
            false,
            false,
            RenderType.CompositeState.builder()
                    .setShaderState(RENDERTYPE_LINES_SHADER)
                    .setLineState(new RenderStateShard.LineStateShard(OptionalDouble.of(6f)))
                    .setLayeringState(VIEW_OFFSET_Z_LAYERING)
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setOutputState(ITEM_ENTITY_TARGET)
                    .setDepthTestState(NO_DEPTH_TEST)
                    .setWriteMaskState(COLOR_WRITE)
                    .setCullState(NO_CULL)
                    .createCompositeState(false));

    private ESRenderTypes(
            String name,
            VertexFormat format,
            VertexFormat.Mode mode,
            int bufferSize,
            boolean affectsCrumbling,
            boolean sortOnUpload,
            Runnable setupState,
            Runnable clearState) {
        super(name, format, mode, bufferSize, affectsCrumbling, sortOnUpload, setupState, clearState);
    }

    public static RenderType thickNoDepthLines() {
        return THICK_NO_DEPTH_LINES;
    }

    /**
     * What the viewport's gizmos are drawn with: x-ray lines, a little heavier than a rig's bones.
     *
     * <p>A third width rather than either of the others. LDLib2's {@code noDepthLines} (3px) is for a rig's bones,
     * where a hundred of them any thicker would be a solid mass; a collider outline is two or three
     * circles and has to be legible against a textured model at a distance. The selected bone's 6 is too heavy for a
     * shape made of arcs.
     */
    private static final RenderType GIZMO_LINES = create(
            "es_gizmo_lines",
            DefaultVertexFormat.POSITION_COLOR_NORMAL,
            VertexFormat.Mode.LINES,
            256,
            false,
            false,
            RenderType.CompositeState.builder()
                    .setShaderState(RENDERTYPE_LINES_SHADER)
                    .setLineState(new RenderStateShard.LineStateShard(OptionalDouble.of(3.5f)))
                    .setLayeringState(VIEW_OFFSET_Z_LAYERING)
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setOutputState(ITEM_ENTITY_TARGET)
                    .setDepthTestState(NO_DEPTH_TEST)
                    .setWriteMaskState(COLOR_WRITE)
                    .setCullState(NO_CULL)
                    .createCompositeState(false));

    public static RenderType gizmoLines() {
        return GIZMO_LINES;
    }

    /**
     * A mesh tile's wireframe: a pixel wide in its picture. Vanilla's lines are as wide as the window is large, two and
     * a half to five pixels, and in a picture a tile shows at a few dozen pixels a mesh's edges ran into one blot.
     * Drawn into whatever target is bound, which is the picture's: vanilla's go to the item-entity target under
     * Fabulous.
     */
    public static RenderType pictureLines() {
        return PICTURE_LINES;
    }

    private static final RenderType PICTURE_LINES = create(
            "es_picture_lines",
            DefaultVertexFormat.POSITION_COLOR_NORMAL,
            VertexFormat.Mode.LINES,
            1536,
            false,
            false,
            RenderType.CompositeState.builder()
                    .setShaderState(RENDERTYPE_LINES_SHADER)
                    .setLineState(new RenderStateShard.LineStateShard(OptionalDouble.of(1f)))
                    .setLayeringState(VIEW_OFFSET_Z_LAYERING)
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setOutputState(MAIN_TARGET)
                    .setWriteMaskState(COLOR_DEPTH_WRITE)
                    .setCullState(NO_CULL)
                    .createCompositeState(false));

    /**
     * The physics asset editor's outlines: vanilla's lines at three fifths of its width, which grows with the window (a
     * few hundred bodies at vanilla's are a solid mass on a 4K screen), with the depth test or through everything.
     *
     * <p>A type a width: a line state's width is fixed when it is made, so the width is rounded to a quarter pixel.
     */
    public static RenderType thinLines(boolean depthTest) {
        float width = Math.max(1.5f, Minecraft.getInstance().getWindow().getWidth() / 1920f * 1.5f);
        return THIN_LINES.apply(Math.round(width * 4) * (depthTest ? 1 : -1));
    }

    private static final Function<Integer, RenderType> THIN_LINES = Util.memoize(key -> create(
            "es_thin_lines_" + key,
            DefaultVertexFormat.POSITION_COLOR_NORMAL,
            VertexFormat.Mode.LINES,
            1536,
            false,
            false,
            RenderType.CompositeState.builder()
                    .setShaderState(RENDERTYPE_LINES_SHADER)
                    .setLineState(new RenderStateShard.LineStateShard(OptionalDouble.of(Math.abs(key) / 4f)))
                    .setLayeringState(VIEW_OFFSET_Z_LAYERING)
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setOutputState(ITEM_ENTITY_TARGET)
                    .setDepthTestState(key > 0 ? LEQUAL_DEPTH_TEST : NO_DEPTH_TEST)
                    .setWriteMaskState(key > 0 ? COLOR_DEPTH_WRITE : COLOR_WRITE)
                    .setCullState(NO_CULL)
                    .createCompositeState(false)));

    /**
     * A world UI that does not blend: its {@code MASKED} and {@code OPAQUE} modes.
     *
     * <p>Vanilla's text shader with the blending taken out, and the shader is the point. The obvious candidates,
     * {@code entityCutoutNoCull} and {@code entitySolid}, run {@code minecraft_mix_light} on the vertex normal: a flat
     * panel comes out at about three quarters brightness in the overworld, and a white label draws grey. The text
     * shader never shades, which is why all three modes draw through it ({@link #worldUiTransparent} for the blended
     * one), come out the same colours, and share one vertex format.
     *
     * <p>Its {@code alpha < 0.1} discard makes this a cut-out. {@code OPAQUE} gets its "every pixel" by clearing its
     * canvas at full alpha, so nothing reaches the discard ({@code WorldUIs}).
     *
     * <p>Memoised per texture name, like vanilla's {@code text}, so the set of names has to stay bounded;
     * {@code WorldUIs} reuses them for that reason.
     */
    private static final Function<ResourceLocation, RenderType> WORLD_UI_SOLID = Util.memoize(texture -> create(
            "es_world_ui_solid",
            DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP,
            VertexFormat.Mode.QUADS,
            256,
            false,
            false,
            RenderType.CompositeState.builder()
                    .setShaderState(RENDERTYPE_TEXT_SHADER)
                    .setTextureState(new RenderStateShard.TextureStateShard(texture, false, false))
                    .setTransparencyState(NO_TRANSPARENCY)
                    .setLightmapState(LIGHTMAP)
                    .createCompositeState(false)));

    /**
     * Through walls, and still a surface: the depth test always passes, and depth is written.
     *
     * <p>Not vanilla's see-through text, which turns the depth test off and with it every depth write. That made a
     * world UI invisible under the deferred shader packs (Bliss, Kappa, Nostalgia, Derivative): their composite passes
     * read the depth buffer to tell geometry from sky, found sky where the bar was, and drew sky over it
     * ({@code es_iris_world_ui}: 338 pixels changed under Bliss with the bar on and off, 7325 with the same bar
     * depth-tested). Written, the bar is a surface at its own distance. Also the better picture without a pack:
     * anything drawn after it (particles, clouds, rain) no longer paints over it from behind.
     *
     * <p>A layering shard because it runs after the depth-test shard has switched the test on with {@code LEQUAL},
     * which lets it change the function; vanilla's {@code NO_DEPTH_TEST} leaves the test off, and a switched-off test
     * writes nothing, whatever the mask says.
     */
    private static final RenderStateShard.LayeringStateShard DEPTH_ALWAYS_WRITTEN =
            new RenderStateShard.LayeringStateShard(
                    "es_depth_always_written",
                    () -> RenderSystem.depthFunc(GL11C.GL_ALWAYS),
                    () -> RenderSystem.depthFunc(GL11C.GL_LEQUAL));

    /** {@link #WORLD_UI_SOLID} through walls; see {@link #DEPTH_ALWAYS_WRITTEN}. */
    private static final Function<ResourceLocation, RenderType> WORLD_UI_SOLID_SEE_THROUGH =
            Util.memoize(texture -> create(
                    "es_world_ui_solid_see_through",
                    DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP,
                    VertexFormat.Mode.QUADS,
                    256,
                    false,
                    false,
                    RenderType.CompositeState.builder()
                            .setShaderState(RENDERTYPE_TEXT_SEE_THROUGH_SHADER)
                            .setTextureState(new RenderStateShard.TextureStateShard(texture, false, false))
                            .setTransparencyState(NO_TRANSPARENCY)
                            .setLightmapState(LIGHTMAP)
                            .setLayeringState(DEPTH_ALWAYS_WRITTEN)
                            .createCompositeState(false)));

    public static RenderType worldUiSolid(ResourceLocation texture, boolean depthTest) {
        return depthTest ? WORLD_UI_SOLID.apply(texture) : WORLD_UI_SOLID_SEE_THROUGH.apply(texture);
    }

    /**
     * Blending for a colour that is already multiplied by its alpha.
     *
     * <p>A world UI's canvas is exactly that: GUI drawing blends with {@code SRC_ALPHA} onto a canvas cleared
     * transparent, so what it stores is {@code rgb·a}. Vanilla's text type blends with {@code SRC_ALPHA} again and
     * applies alpha twice: a half-transparent white panel came out at a quarter brightness, and soft edges got dark
     * halos.
     */
    private static final RenderStateShard.TransparencyStateShard PREMULTIPLIED_TRANSPARENCY =
            new RenderStateShard.TransparencyStateShard(
                    "es_premultiplied_transparency",
                    () -> {
                        RenderSystem.enableBlend();
                        RenderSystem.blendFuncSeparate(
                                GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                                GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
                    },
                    () -> {
                        RenderSystem.disableBlend();
                        RenderSystem.defaultBlendFunc();
                    });

    /**
     * A world UI in its {@code TRANSPARENT} mode: vanilla's text type with {@link #PREMULTIPLIED_TRANSPARENCY} in place
     * of its own blending, and otherwise the same unshaded shader, depth write and sorting.
     */
    private static final Function<ResourceLocation, RenderType> WORLD_UI_TRANSPARENT = Util.memoize(texture -> create(
            "es_world_ui_transparent",
            DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP,
            VertexFormat.Mode.QUADS,
            256,
            false,
            true,
            RenderType.CompositeState.builder()
                    .setShaderState(RENDERTYPE_TEXT_SHADER)
                    .setTextureState(new RenderStateShard.TextureStateShard(texture, false, false))
                    .setTransparencyState(PREMULTIPLIED_TRANSPARENCY)
                    .setLightmapState(LIGHTMAP)
                    .createCompositeState(false)));

    /** {@link #WORLD_UI_TRANSPARENT} through walls; see {@link #DEPTH_ALWAYS_WRITTEN}. */
    private static final Function<ResourceLocation, RenderType> WORLD_UI_TRANSPARENT_SEE_THROUGH =
            Util.memoize(texture -> create(
                    "es_world_ui_transparent_see_through",
                    DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP,
                    VertexFormat.Mode.QUADS,
                    256,
                    false,
                    true,
                    RenderType.CompositeState.builder()
                            .setShaderState(RENDERTYPE_TEXT_SEE_THROUGH_SHADER)
                            .setTextureState(new RenderStateShard.TextureStateShard(texture, false, false))
                            .setTransparencyState(PREMULTIPLIED_TRANSPARENCY)
                            .setLightmapState(LIGHTMAP)
                            .setLayeringState(DEPTH_ALWAYS_WRITTEN)
                            .createCompositeState(false)));

    public static RenderType worldUiTransparent(ResourceLocation texture, boolean depthTest) {
        return depthTest ? WORLD_UI_TRANSPARENT.apply(texture) : WORLD_UI_TRANSPARENT_SEE_THROUGH.apply(texture);
    }

    /**
     * Vanilla's {@link RenderType#lines()} (its width, its layering) with no depth test: what the world's F3+B outlines
     * are drawn with ({@code ColliderOutlines}), since a volume sits inside the body it wraps.
     *
     * <p>A render type, because switching the test off around a flush does nothing: {@code lines()} carries the
     * default {@code LEQUAL} depth shard, whose setup turns the test back on as the batch is drawn, and the outlines
     * were hidden by every body they were inside.
     */
    private static final RenderType XRAY_LINES = create(
            "es_xray_lines",
            DefaultVertexFormat.POSITION_COLOR_NORMAL,
            VertexFormat.Mode.LINES,
            1536,
            false,
            false,
            RenderType.CompositeState.builder()
                    .setShaderState(RENDERTYPE_LINES_SHADER)
                    .setLineState(new RenderStateShard.LineStateShard(OptionalDouble.empty()))
                    .setLayeringState(VIEW_OFFSET_Z_LAYERING)
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setOutputState(ITEM_ENTITY_TARGET)
                    .setDepthTestState(NO_DEPTH_TEST)
                    .setWriteMaskState(COLOR_WRITE)
                    .setCullState(NO_CULL)
                    .createCompositeState(false));

    public static RenderType xrayLines() {
        return XRAY_LINES;
    }

    /**
     * Lines through everything, drawn into the level: {@link #xrayLines} that writes depth ({@link
     * #DEPTH_ALWAYS_WRITTEN}), as a see-through world UI does and for the same reason. A shader pack draws the level,
     * and the Kappa, Derivative, Solas and photon packs lose lines that write no depth altogether, over sky and over
     * blocks alike ({@code es_iris_helpers}: under 200 pixels changed with the outlines on, against BSL's 34 000). The
     * editor's viewports, which no pack draws, keep {@link #xrayLines}: what they draw after their lines tests against
     * depth.
     */
    private static final RenderType LEVEL_XRAY_LINES = levelXrayLines("es_level_xray_lines", OptionalDouble.empty());

    /** {@link #LEVEL_XRAY_LINES} at {@link #thickNoDepthLines}'s width. */
    private static final RenderType LEVEL_THICK_XRAY_LINES =
            levelXrayLines("es_level_thick_xray_lines", OptionalDouble.of(6f));

    private static RenderType levelXrayLines(String name, OptionalDouble width) {
        return create(
                name,
                DefaultVertexFormat.POSITION_COLOR_NORMAL,
                VertexFormat.Mode.LINES,
                1536,
                false,
                false,
                RenderType.CompositeState.builder()
                        .setShaderState(RENDERTYPE_LINES_SHADER)
                        .setLineState(new RenderStateShard.LineStateShard(width))
                        .setLayeringState(DEPTH_ALWAYS_WRITTEN)
                        .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                        .setOutputState(ITEM_ENTITY_TARGET)
                        .setDepthTestState(LEQUAL_DEPTH_TEST)
                        .setWriteMaskState(COLOR_DEPTH_WRITE)
                        .setCullState(NO_CULL)
                        .createCompositeState(false));
    }

    public static RenderType levelXrayLines() {
        return LEVEL_XRAY_LINES;
    }

    /**
     * A type whose own vertices draw nothing (one degenerate triangle) and which runs {@code onSubmit} as a buffer
     * source submits it: a way to be called back at the moment a pass's buffers go out, where the pass has no event of
     * its own (a shader pack's shadow pass, doc 37 §8). The callback runs while the type's state is being set, after its
     * shader is chosen; whatever it binds, it puts back.
     */
    public static RenderType submitHook(String name, Runnable onSubmit) {
        return create(
                name,
                DefaultVertexFormat.POSITION_COLOR,
                VertexFormat.Mode.TRIANGLES,
                256,
                false,
                false,
                RenderType.CompositeState.builder()
                        .setShaderState(POSITION_COLOR_SHADER)
                        .setTexturingState(new RenderStateShard.TexturingStateShard(name, onSubmit, () -> {}))
                        .createCompositeState(false));
    }

    public static RenderType levelThickXrayLines() {
        return LEVEL_THICK_XRAY_LINES;
    }

    /**
     * A physics body in the physics asset editor: coloured triangles, shaded before they are sent (a body looks the
     * same under any scene light), blended, writing no depth (the editor sorts its bodies far to near instead), and
     * with back faces culled, which leaves one layer a shape because every physics shape is convex.
     */
    private static final RenderType PHYSICS_FILL = physicsFillType("es_physics_fill", null);

    /** Where something already drawn is in front: only the part of a body that is inside the mesh, for its faint x-ray. */
    private static final RenderStateShard.LayeringStateShard DEPTH_GREATER = new RenderStateShard.LayeringStateShard(
            "es_depth_greater",
            () -> RenderSystem.depthFunc(GL11C.GL_GREATER),
            () -> RenderSystem.depthFunc(GL11C.GL_LEQUAL));

    private static final RenderType PHYSICS_FILL_BEHIND = physicsFillType("es_physics_fill_behind", DEPTH_GREATER);

    private static RenderType physicsFillType(String name, @Nullable RenderStateShard.LayeringStateShard layering) {
        var state = RenderType.CompositeState.builder()
                .setShaderState(POSITION_COLOR_SHADER)
                .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                .setDepthTestState(LEQUAL_DEPTH_TEST)
                .setCullState(CULL)
                .setWriteMaskState(COLOR_WRITE);
        if (layering != null) {
            state.setLayeringState(layering);
        }
        return create(
                name,
                DefaultVertexFormat.POSITION_COLOR,
                VertexFormat.Mode.TRIANGLES,
                1 << 18,
                false,
                false,
                state.createCompositeState(false));
    }

    /** @param inFront what the scene's depth leaves in view, or only what is behind it */
    public static RenderType physicsFill(boolean inFront) {
        return inFront ? PHYSICS_FILL : PHYSICS_FILL_BEHIND;
    }

    /**
     * See-through coloured triangles over everything, both faces: a joint's limit cone and twist fan, which sit at the
     * joint inside the mesh and are flat or open, so neither the depth test nor culling may take them.
     */
    private static final RenderType OVERLAY_FILL = create(
            "es_overlay_fill",
            DefaultVertexFormat.POSITION_COLOR,
            VertexFormat.Mode.TRIANGLES,
            1 << 16,
            false,
            false,
            RenderType.CompositeState.builder()
                    .setShaderState(POSITION_COLOR_SHADER)
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setDepthTestState(NO_DEPTH_TEST)
                    .setCullState(NO_CULL)
                    .setWriteMaskState(COLOR_WRITE)
                    .createCompositeState(false));

    public static RenderType overlayFill() {
        return OVERLAY_FILL;
    }

    /**
     * The cloth editor's painted surface: coloured triangles, both faces, depth-tested against and writing into a depth
     * the editor has just cleared — so the cloth hides its own far side but nothing of the body hides it (the cloth
     * drawn in front of everything, as one surface).
     */
    private static final RenderType CLOTH_PAINT_FILL = create(
            "es_cloth_paint_fill",
            DefaultVertexFormat.POSITION_COLOR,
            VertexFormat.Mode.TRIANGLES,
            1 << 16,
            false,
            false,
            RenderType.CompositeState.builder()
                    .setShaderState(POSITION_COLOR_SHADER)
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setDepthTestState(LEQUAL_DEPTH_TEST)
                    .setCullState(NO_CULL)
                    .setWriteMaskState(COLOR_DEPTH_WRITE)
                    .createCompositeState(false));

    public static RenderType clothPaintFill() {
        return CLOTH_PAINT_FILL;
    }

    /**
     * {@code debugQuads} kept on the GPU: drawn in no order, so writing no depth (a near square drawn first would hide
     * the one under it rather than show through).
     */
    private static final RenderType KEPT_DEBUG_QUADS = create(
            "es_kept_debug_quads",
            DefaultVertexFormat.POSITION_COLOR,
            VertexFormat.Mode.QUADS,
            256,
            false,
            false,
            RenderType.CompositeState.builder()
                    .setShaderState(POSITION_COLOR_SHADER)
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setDepthTestState(LEQUAL_DEPTH_TEST)
                    .setCullState(NO_CULL)
                    .setWriteMaskState(COLOR_WRITE)
                    .createCompositeState(false));

    public static RenderType keptDebugQuads() {
        return KEPT_DEBUG_QUADS;
    }
}
