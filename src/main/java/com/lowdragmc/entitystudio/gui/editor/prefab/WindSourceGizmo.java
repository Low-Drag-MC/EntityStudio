package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.wind.WindSourceComponent;
import com.lowdragmc.entitystudio.runtime.wind.WindSourceType;
import com.lowdragmc.lowdraglib2.client.utils.RenderBufferUtils;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * What a wind source looks like in the viewport: a small mark where it is, and the way it blows — a directional wind's
 * arrow down its object's front (−Z); a point wind's reach, the sphere of its radius, while it is selected.
 *
 * <p>Drawn line by line straight into the buffer: no list of edges made each frame.
 *
 * @implNote Unreal's {@code AWindDirectionalSource} carries an arrow along its forward in the arrow colour it gives it
 *     ({@code WindDirectionalSource.cpp:23-45}), for a point wind too. A point wind blows out every way rather than
 *     along that arrow, so here it has its radius instead, as {@link LightGizmo} draws a point light's range.
 */
public class WindSourceGizmo implements IComponentGizmo<WindSourceComponent> {

    /** The kind's name in the viewport's gizmo menu. */
    public static final String KIND = "es.gizmo.wind_sources";

    /** Half the mark, and half the pick box. */
    static final float MARKER = 0.12f;

    /**
     * How long a directional wind's arrow is, blocks, and how far its head reaches back: longer than the move gizmo's
     * axis at the viewport's usual distance, so the selected one's arrow still shows past it.
     */
    static final float ARROW = 1.5f;

    static final float HEAD = 0.3f;

    /** Unreal's arrow colour for a wind source, and a dimmer one for a wind source not selected. */
    static final int SELECTED = 0xFF96C8FF;

    static final int IDLE = 0xFF5A7896;

    private static final int SEGMENTS = 32;

    @Override
    public void draw(WindSourceComponent wind, ESObject owner, GizmoContext context) {
        float scale = ColliderComponent.uniformScale(owner.transform().localToWorld());
        if (!(scale > 0f) || !Float.isFinite(scale)) {
            return;
        }
        Matrix4f at = context.poseStack().last().pose();
        VertexConsumer buffer = context.lines();
        int colour = context.selected() ? SELECTED : IDLE;
        float r = ((colour >> 16) & 0xFF) / 255f, g = ((colour >> 8) & 0xFF) / 255f, b = (colour & 0xFF) / 255f;
        // a wind blows so many blocks out whatever its object is scaled by; divided here rather than pushed onto the
        // pose stack, which would copy its matrices
        float unit = 1f / scale;
        float m = MARKER * unit, arrow = ARROW * unit, head = HEAD * unit;
        line(at, buffer, -m, 0, 0, m, 0, 0, r, g, b);
        line(at, buffer, 0, -m, 0, 0, m, 0, r, g, b);
        line(at, buffer, 0, 0, -m, 0, 0, m, r, g, b);
        if (wind.windType() == WindSourceType.DIRECTIONAL) {
            // down its front, −z
            line(at, buffer, 0, 0, 0, 0, 0, -arrow, r, g, b);
            line(at, buffer, 0, 0, -arrow, head * 0.5f, 0, head - arrow, r, g, b);
            line(at, buffer, 0, 0, -arrow, -head * 0.5f, 0, head - arrow, r, g, b);
            line(at, buffer, 0, 0, -arrow, 0, head * 0.5f, head - arrow, r, g, b);
            line(at, buffer, 0, 0, -arrow, 0, -head * 0.5f, head - arrow, r, g, b);
        } else if (context.selected()) {
            float radius = wind.radius() * unit;
            for (int i = 0; i < SEGMENTS; i++) {
                float a0 = i * Mth.TWO_PI / SEGMENTS, a1 = (i + 1) * Mth.TWO_PI / SEGMENTS;
                float u0 = Mth.cos(a0) * radius, v0 = Mth.sin(a0) * radius;
                float u1 = Mth.cos(a1) * radius, v1 = Mth.sin(a1) * radius;
                line(at, buffer, 0, u0, v0, 0, u1, v1, r, g, b);
                line(at, buffer, u0, 0, v0, u1, 0, v1, r, g, b);
                line(at, buffer, u0, v0, 0, u1, v1, 0, r, g, b);
            }
        }
    }

    private static void line(
            Matrix4f at,
            VertexConsumer buffer,
            float x0,
            float y0,
            float z0,
            float x1,
            float y1,
            float z1,
            float r,
            float g,
            float b) {
        RenderBufferUtils.drawLine(at, buffer, x0, y0, z0, x1, y1, z1, r, g, b, 1f, r, g, b, 1f);
    }

    /** A small box on the mark, not the sphere of its reach: that would take every click near it. */
    @Override
    public VoxelShape pickShape(WindSourceComponent wind) {
        ESObject owner = wind.owner();
        if (owner == null) {
            return Shapes.empty();
        }
        Vector3f at = owner.transform().localToWorld().getTranslation(new Vector3f());
        return SpringArmGizmo.pickBox(owner, new Vector3d(at), MARKER);
    }
}
