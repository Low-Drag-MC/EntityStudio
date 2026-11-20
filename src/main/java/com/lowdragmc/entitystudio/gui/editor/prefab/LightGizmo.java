package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.light.LightComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.client.utils.RenderBufferUtils;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Vector3d;
import org.joml.Vector3f;
import oshi.util.tuples.Pair;

/**
 * What a light looks like in the viewport: a small mark where it is, always, and while selected how far it reaches —
 * a point light's sphere, a spot light's cone down its object's −Z, with the inner angle fainter inside the outer.
 *
 * @implNote As Photon's editor draws its own lights ({@code LightObject.drawEditorAfterWorld}): a sphere of the range,
 *     or a cone of the range and the outer angle.
 */
public class LightGizmo implements IComponentGizmo<LightComponent> {

    /** The kind's name in the viewport's gizmo menu. */
    public static final String KIND = "es.gizmo.lights";

    /** Half the mark, and half the pick box. */
    static final float MARKER = 0.12f;

    private static final int SELECTED = 0xFFFFE27A;
    private static final int IDLE = 0xFFB9A45A;
    private static final int INNER = 0x80FFE27A;
    private static final int SEGMENTS = 32;

    @Override
    public void draw(LightComponent light, ESObject owner, GizmoContext context) {
        float scale = ColliderComponent.uniformScale(owner.transform().localToWorld());
        if (!(scale > 0f) || !Float.isFinite(scale)) {
            return;
        }
        PoseStack pose = context.poseStack();
        var buffer = context.lines();
        int colour = context.selected() ? SELECTED : IDLE;
        pose.pushPose();
        // a light reaches so many blocks whatever its object is scaled by
        pose.scale(1f / scale, 1f / scale, 1f / scale);
        RenderBufferUtils.drawEdges(pose, buffer, mark(light.type == LightComponent.Type.SPOT), colour);
        if (context.selected()) {
            RenderBufferUtils.drawEdges(pose, buffer, reach(light.type, light.range, light.outerAngle), colour);
            if (light.type == LightComponent.Type.SPOT && light.innerAngle < light.outerAngle) {
                RenderBufferUtils.drawEdges(pose, buffer, rim(light.range, light.innerAngle), INNER);
            }
        }
        pose.popPose();
    }

    /** Three short crossed strokes; a spot has a nose down −Z as well, which says where it shines unselected. */
    static List<Pair<Vector3f, Vector3f>> mark(boolean spot) {
        float r = MARKER;
        List<Pair<Vector3f, Vector3f>> edges = new ArrayList<>(4);
        edges.add(new Pair<>(new Vector3f(-r, 0f, 0f), new Vector3f(r, 0f, 0f)));
        edges.add(new Pair<>(new Vector3f(0f, -r, 0f), new Vector3f(0f, r, 0f)));
        edges.add(new Pair<>(new Vector3f(0f, 0f, -r), new Vector3f(0f, 0f, r)));
        if (spot) {
            edges.add(new Pair<>(new Vector3f(0f, 0f, -r), new Vector3f(0f, 0f, -r * 3f)));
        }
        return edges;
    }

    /**
     * How far a light reaches, in its own space: a point light's sphere as three circles; a spot's cone, apex at the
     * light and opening down −Z — the rim where the outer angle meets the range, and four lines to it.
     *
     * @param range      blocks
     * @param outerAngle degrees from the cone's middle; a spot's only
     */
    public static List<Pair<Vector3f, Vector3f>> reach(LightComponent.Type type, float range, float outerAngle) {
        List<Pair<Vector3f, Vector3f>> edges = new ArrayList<>();
        if (!(range > 0f)) {
            return edges;
        }
        if (type != LightComponent.Type.SPOT) {
            for (int axis = 0; axis < 3; axis++) {
                for (int i = 0; i < SEGMENTS; i++) {
                    edges.add(new Pair<>(onCircle(axis, range, i), onCircle(axis, range, i + 1)));
                }
            }
            return edges;
        }
        edges.addAll(rim(range, outerAngle));
        for (int i = 0; i < SEGMENTS; i += SEGMENTS / 4) {
            edges.add(new Pair<>(new Vector3f(), onRim(range, outerAngle, i)));
        }
        return edges;
    }

    /** The circle a cone of {@code angle} degrees from its middle draws where it reaches {@code range}. */
    public static List<Pair<Vector3f, Vector3f>> rim(float range, float angle) {
        List<Pair<Vector3f, Vector3f>> edges = new ArrayList<>(SEGMENTS);
        for (int i = 0; i < SEGMENTS; i++) {
            edges.add(new Pair<>(onRim(range, angle, i), onRim(range, angle, i + 1)));
        }
        return edges;
    }

    private static Vector3f onRim(float range, float angle, int step) {
        float cone = (float) Math.toRadians(Mth.clamp(angle, 0.1f, 89f));
        float round = step * Mth.TWO_PI / SEGMENTS;
        float radius = range * Mth.sin(cone);
        return new Vector3f(Mth.cos(round) * radius, Mth.sin(round) * radius, -range * Mth.cos(cone));
    }

    private static Vector3f onCircle(int axis, float radius, int step) {
        float round = step * Mth.TWO_PI / SEGMENTS;
        float a = Mth.cos(round) * radius;
        float b = Mth.sin(round) * radius;
        return axis == 0 ? new Vector3f(0f, a, b) : axis == 1 ? new Vector3f(a, 0f, b) : new Vector3f(a, b, 0f);
    }

    /** A small box on the mark, not the sphere of its reach: that would take every click near it. */
    @Override
    public VoxelShape pickShape(LightComponent light) {
        ESObject owner = light.owner();
        if (owner == null) {
            return Shapes.empty();
        }
        Vector3f at = owner.transform().localToWorld().getTranslation(new Vector3f());
        return SpringArmGizmo.pickBox(owner, new Vector3d(at), MARKER);
    }
}
