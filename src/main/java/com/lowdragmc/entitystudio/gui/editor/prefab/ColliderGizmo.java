package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.client.utils.RenderBufferUtils;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import oshi.util.tuples.Pair;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>What a collider looks like in the viewport</b> — the outline of the volume, where it actually
 * is, in the shape it actually is.
 *
 * <p>The one component whose whole content is a shape and which draws nothing by itself. Without
 * this an author types numbers into a radius field and finds out whether they were right by leaving
 * the editor and swinging a sword. Unity and Unreal both draw collision primitives as wireframes in
 * the viewport for exactly this reason.
 *
 * <h2>The selected one, or all of them on request</h2>
 *
 * <p>Selection is what puts a volume on screen, and the Gizmos menu's <i>Show All</i> is how an
 * author asks for the rest — see {@link ComponentGizmos}, which owns both switches. ⚠️ This used to
 * draw every volume unconditionally, on the reasoning that placing a head, a torso and a tail
 * relative to each other needs them all at once. That is true while you are doing it and wrong the
 * rest of the time: a rig with a volume per bone became a ball of lines with the model somewhere
 * inside it. Both readings are now a switch, and the one that is true "the rest of the time" is the
 * default. The colour still says which one is selected.
 *
 * <p>Drawn in the owner object's space, with the collider's own offset and rotation composed in —
 * the same two fields the runtime composes, so what is drawn is what is queried rather than an
 * approximation of it. It is drawn <b>through</b> the model rather than behind it, which is the
 * depth-test-free pass {@code PrefabSceneAdapter.drawGizmos} exists for: a volume is inside a body
 * by definition, so an outline that lost to the mesh's depth buffer was invisible exactly when it
 * mattered.
 */
public class ColliderGizmo implements IComponentGizmo<ColliderComponent> {

    /** The kind's name in the viewport's gizmo menu. */
    public static final String KIND = "es.gizmo.colliders";

    private static final int SELECTED = 0xFFFFC83C;
    private static final int IDLE = 0xFF56C271;
    /**
     * How many segments a drawn circle has.
     *
     * <p>⚠️ Twenty-four rather than the twelve this started at: a twelve-sided ring reads as a
     * polygon against a smooth model, and an author placing a sphere is judging where its <i>edge</i>
     * is. The cost is lines, and a viewport draws a handful of volumes rather than a thousand.
     */
    private static final int SEGMENTS = 24;

    @Override
    public void draw(ColliderComponent collider, ESObject owner, GizmoContext context) {
        var buffer = context.lines();
        RenderBufferUtils.drawEdges(context.poseStack(), buffer, edges(collider),
                context.selected() ? SELECTED : IDLE);
    }

    /**
     * A box that contains the whole volume, so a click on it selects the object.
     *
     * <p>The bounding box rather than the outline: a wireframe is a few thin lines and would be
     * unclickable, and what an author aims at is the volume it encloses — the same choice
     * {@link FollowCameraGizmo} makes about a frustum.
     */
    /**
     * ⚠️ Yes — a collider's numbers are in blocks and its runtime ignores the object's scale, so the
     * outline has to as well or the picture is of a volume nothing queries. See the interface.
     */
    @Override
    public boolean drawsUnscaled() {
        return true;
    }

    @Override
    public VoxelShape pickShape(ColliderComponent collider) {
        float r = collider.shape().boundingRadius();
        Vector3f at = collider.offset();
        return Shapes.box(at.x - r, at.y - r, at.z - r, at.x + r, at.y + r, at.z + r);
    }

    // ---- the outlines ----

    private static List<Pair<Vector3f, Vector3f>> edges(ColliderComponent collider) {
        EsShape shape = collider.shape();
        Quaternionf turn = turnOf(collider);
        Vector3f at = collider.offset();
        List<Pair<Vector3f, Vector3f>> lines = new ArrayList<>();
        switch (shape.kind) {
            case BOX -> box(lines, shape.halfExtents, turn, at);
            case SPHERE -> {
                // three great circles: the shape has no orientation, but the object it hangs on does
                circle(lines, shape.radius, 0f, 0, 2, turn, at);
                circle(lines, shape.radius, 0f, 0, 1, turn, at);
                circle(lines, shape.radius, 0f, 2, 1, turn, at);
            }
            case CAPSULE -> capsule(lines, shape.radius, shape.halfHeight, turn, at);
        }
        return lines;
    }

    /** The collider's own rotation, in the order the runtime composes it — YXZ. */
    private static Quaternionf turnOf(ColliderComponent collider) {
        Vector3f euler = collider.rotationDegrees();
        return new Quaternionf()
                .rotateY((float) Math.toRadians(euler.y))
                .rotateX((float) Math.toRadians(euler.x))
                .rotateZ((float) Math.toRadians(euler.z));
    }

    private static Vector3f place(float x, float y, float z, Quaternionf turn, Vector3f at) {
        Vector3f point = new Vector3f(x, y, z);
        turn.transform(point);
        return point.add(at);
    }

    private static void box(List<Pair<Vector3f, Vector3f>> lines, Vector3f half,
                            Quaternionf turn, Vector3f at) {
        Vector3f[] corners = new Vector3f[8];
        int i = 0;
        for (int sx = -1; sx <= 1; sx += 2) {
            for (int sy = -1; sy <= 1; sy += 2) {
                for (int sz = -1; sz <= 1; sz += 2) {
                    corners[i++] = place(sx * half.x, sy * half.y, sz * half.z, turn, at);
                }
            }
        }
        // the index pairs of a cube whose corners were generated in (x, y, z) sign order
        int[][] pairs = {
                {0, 1}, {2, 3}, {4, 5}, {6, 7},
                {0, 2}, {1, 3}, {4, 6}, {5, 7},
                {0, 4}, {1, 5}, {2, 6}, {3, 7}};
        for (int[] pair : pairs) {
            lines.add(new Pair<>(corners[pair[0]], corners[pair[1]]));
        }
    }

    /**
     * One circle of {@code radius} in the plane of two axes, offset along the third.
     *
     * @param axisA the axis the cosine goes on, {@code 0..2}
     * @param axisB the axis the sine goes on
     * @param along how far along the remaining axis the circle sits
     */
    private static void circle(List<Pair<Vector3f, Vector3f>> lines, float radius, float along,
                               int axisA, int axisB, Quaternionf turn, Vector3f at) {
        Vector3f previous = null;
        Vector3f first = null;
        for (int i = 0; i < SEGMENTS; i++) {
            double angle = i * 2 * Math.PI / SEGMENTS;
            float[] xyz = new float[3];
            xyz[axisA] = (float) (Math.cos(angle) * radius);
            xyz[axisB] = (float) (Math.sin(angle) * radius);
            xyz[3 - axisA - axisB] = along;
            Vector3f point = place(xyz[0], xyz[1], xyz[2], turn, at);
            if (previous != null) {
                lines.add(new Pair<>(previous, point));
            } else {
                first = point;
            }
            previous = point;
        }
        lines.add(new Pair<>(previous, first));
    }

    /**
     * A capsule: a ring at each end of the straight section, four lines down its sides, and an arc
     * over each cap.
     *
     * <p>⚠️ The rings are at {@code ±halfHeight} and the caps are <b>on top of them</b> — which is
     * what the runtime means by the field, and is the thing an author gets wrong. Drawing the rings
     * at {@code ±(halfHeight + radius)} would show a shorter capsule than the one being queried.
     */
    private static void capsule(List<Pair<Vector3f, Vector3f>> lines, float radius, float halfHeight,
                                Quaternionf turn, Vector3f at) {
        circle(lines, radius, halfHeight, 0, 2, turn, at);
        circle(lines, radius, -halfHeight, 0, 2, turn, at);
        float[][] sides = {{radius, 0f}, {-radius, 0f}, {0f, radius}, {0f, -radius}};
        for (float[] side : sides) {
            lines.add(new Pair<>(
                    place(side[0], -halfHeight, side[1], turn, at),
                    place(side[0], halfHeight, side[1], turn, at)));
        }
        cap(lines, radius, halfHeight, 1f, turn, at);
        cap(lines, radius, halfHeight, -1f, turn, at);
    }

    /** The two arcs of one rounded end, in the XY and ZY planes. */
    private static void cap(List<Pair<Vector3f, Vector3f>> lines, float radius, float halfHeight,
                            float direction, Quaternionf turn, Vector3f at) {
        int steps = SEGMENTS / 2;
        for (int plane = 0; plane < 2; plane++) {
            Vector3f previous = null;
            for (int i = 0; i <= steps; i++) {
                double angle = i * Math.PI / steps;
                float flat = (float) (Math.cos(angle) * radius);
                float up = (float) (Math.sin(angle) * radius) * direction;
                Vector3f point = plane == 0
                        ? place(flat, halfHeight * direction + up, 0f, turn, at)
                        : place(0f, halfHeight * direction + up, flat, turn, at);
                if (previous != null) {
                    lines.add(new Pair<>(previous, point));
                }
                previous = point;
            }
        }
    }
}
