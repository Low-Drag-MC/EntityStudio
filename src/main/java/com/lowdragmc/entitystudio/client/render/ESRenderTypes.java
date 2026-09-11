package com.lowdragmc.entitystudio.client.render;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;

import java.util.OptionalDouble;

/**
 * The editor's own render types — the ones LDLib2 does not already have.
 *
 * <p>⚠️ A {@link RenderType} subclass because {@code RenderType.create} is protected: this class
 * exists to be inside the type it is calling into, which is the same trick
 * {@code LDLibRenderTypes} plays. Nothing is ever instantiated.
 */
public final class ESRenderTypes extends RenderType {

    /**
     * LDLib2's {@code noDepthLines} at twice the width — the same x-ray lines, for the one bone the
     * author has selected.
     *
     * <p>⚠️ A second render type rather than a width on the first: a buffer source batches by type,
     * so two widths in one pass have to be two types. Everything else is copied deliberately —
     * no depth test (a rig lives inside its mesh), the view-offset layering that keeps the lines off
     * the surface they cross, and the lines shader that reads the vertex normal as the direction.
     */
    private static final RenderType THICK_NO_DEPTH_LINES = create("es_thick_lines",
            DefaultVertexFormat.POSITION_COLOR_NORMAL, VertexFormat.Mode.LINES, 256, false, false,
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

    private ESRenderTypes(String name, VertexFormat format, VertexFormat.Mode mode, int bufferSize,
                          boolean affectsCrumbling, boolean sortOnUpload, Runnable setupState, Runnable clearState) {
        super(name, format, mode, bufferSize, affectsCrumbling, sortOnUpload, setupState, clearState);
    }

    public static RenderType thickNoDepthLines() {
        return THICK_NO_DEPTH_LINES;
    }

    /**
     * What the viewport's gizmos are drawn with: x-ray lines, heavier than a hairline.
     *
     * <p>⚠️ A third width rather than reusing either of the others. LDLib2's {@code noDepthLines} is
     * a one-pixel hairline meant for a rig's bones, where a hundred of them at any more would be a
     * solid mass; a collider outline is two or three circles and has to be legible against a
     * textured model at a distance. The selected bone's 6 is too heavy for a shape made of arcs.
     */
    private static final RenderType GIZMO_LINES = create("es_gizmo_lines",
            DefaultVertexFormat.POSITION_COLOR_NORMAL, VertexFormat.Mode.LINES, 256, false, false,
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
}
