package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.collision.ShapeOutline;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.client.utils.RenderBufferUtils;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import oshi.util.tuples.Pair;

/**
 * What a collider looks like in the viewport: the outline of the volume, where it actually is, in the shape it
 * actually is. A collider's whole content is a shape and it draws nothing by itself; without this an author finds out
 * whether a radius was right by leaving the editor and swinging a sword. Unity and Unreal both draw collision
 * primitives as wireframes for this reason.
 *
 * <p>Selection puts a volume on screen, and the Gizmos menu's Show All asks for the rest ({@link ComponentGizmos}
 * owns both switches). This used to draw every volume always, since placing a head, a torso and a tail against each
 * other needs them all at once; the rest of the time a rig with a volume per bone was a ball of lines. Both are a
 * switch now, and the rest-of-the-time one is the default. The colour says which one is selected.
 *
 * <p>Drawn in the owner object's space with the collider's own offset and rotation composed in, the two fields the
 * runtime composes, so what is drawn is what is queried rather than an approximation. It is drawn through the model,
 * in the depth-test-free pass {@code PrefabSceneAdapter.drawGizmos} exists for: a volume is inside a body by
 * definition, so an outline that lost to the mesh's depth buffer was invisible exactly when it mattered.
 */
public class ColliderGizmo implements IComponentGizmo<ColliderComponent> {

    /** The kind's name in the viewport's gizmo menu. */
    public static final String KIND = "es.gizmo.colliders";

    private static final int SELECTED = 0xFFFFC83C;
    private static final int IDLE = 0xFF56C271;

    @Override
    public void draw(ColliderComponent collider, ESObject owner, GizmoContext context) {
        var buffer = context.lines();
        RenderBufferUtils.drawEdges(
                context.poseStack(), buffer, edges(collider, owner), context.selected() ? SELECTED : IDLE);
    }

    /**
     * A box that contains the whole volume, so a click on it selects the object. The bounding box rather than the
     * outline: a wireframe is a few thin lines, and what an author aims at is the volume it encloses.
     * ({@link CameraGizmo} picks the other way about its frustum: that volume is not the camera, and is metres
     * across.)
     */
    @Override
    public VoxelShape pickShape(ColliderComponent collider) {
        float r = collider.shape().boundingRadius();
        Vector3f at = collider.offset();
        return Shapes.box(at.x - r, at.y - r, at.z - r, at.x + r, at.y + r, at.z + r);
    }

    // ---- the outlines ----

    /**
     * The collider's outline, turned and offset as the runtime composes it. The geometry is {@link ShapeOutline}'s,
     * one builder for the four places that draw a volume, because the pictures have to be the same picture; this
     * adds the collider's own rotation and offset, and the pair type this buffer wants.
     */
    static List<Pair<Vector3f, Vector3f>> edges(ColliderComponent collider, ESObject owner) {
        // a mesh's triangles, and the hull of the mesh a convex one wraps, are looked up when its volume is placed,
        // which an object being edited may not have been
        collider.meshTriangles();
        return edges(collider.shape(), collider.offset(), collider.rotationDegrees(), owner);
    }

    /**
     * The outline of a collider of this shape, offset and turn on {@code owner}, in the owner's space — also what a
     * collider not made yet (the collider generator's preview) is drawn with, so the preview is the outline the
     * collider will have.
     */
    public static List<Pair<Vector3f, Vector3f>> edges(
            EsShape shape, Vector3f at, Vector3f rotationDegrees, ESObject owner) {
        Quaternionf turn = turnOf(rotationDegrees);
        // The shape the volume is built as, not the authored one pushed through the object's scale. The drawing is
        // in the object's space and so goes through its scale: a box stretched that way is the box the runtime
        // builds, but a sphere became an ellipsoid and a capsule a flattened one, which no volume is
        // (EsShape.scaled(Vector3fc, …)). So: the built shape, with the object's per-axis scale divided back out for
        // the matrix to put in again.
        Vector3f scale = ColliderComponent.axisScales(
                new Matrix4f(owner.transform().localToWorld()).rotate(turn), new Vector3f());
        EsShape built = shape.scaled(scale, new EsShape());
        List<float[]> rows = ShapeOutline.edges(built);
        List<Pair<Vector3f, Vector3f>> lines = new ArrayList<>(rows.size());
        for (float[] row : rows) {
            lines.add(new Pair<>(
                    place(row[0] / scale.x, row[1] / scale.y, row[2] / scale.z, turn, at),
                    place(row[3] / scale.x, row[4] / scale.y, row[5] / scale.z, turn, at)));
        }
        return lines;
    }

    /** Any shape, turned and placed — also what the attack-volume drawings in the editor use. */
    public static List<Pair<Vector3f, Vector3f>> edges(EsShape shape, Quaternionf turn, Vector3f at) {
        List<float[]> rows = ShapeOutline.edges(shape);
        List<Pair<Vector3f, Vector3f>> lines = new ArrayList<>(rows.size());
        for (float[] row : rows) {
            lines.add(new Pair<>(place(row[0], row[1], row[2], turn, at), place(row[3], row[4], row[5], turn, at)));
        }
        return lines;
    }

    /** A collider's own rotation, in the order the runtime composes it — YXZ. */
    private static Quaternionf turnOf(Vector3f euler) {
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
}
