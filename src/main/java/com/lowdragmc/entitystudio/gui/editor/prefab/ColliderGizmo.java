package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.collision.ShapeOutline;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.client.utils.RenderBufferUtils;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Matrix4f;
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

    @Override
    public void draw(ColliderComponent collider, ESObject owner, GizmoContext context) {
        var buffer = context.lines();
        RenderBufferUtils.drawEdges(context.poseStack(), buffer, edges(collider, owner),
                context.selected() ? SELECTED : IDLE);
    }

    /**
     * A box that contains the whole volume, so a click on it selects the object.
     *
     * <p>The bounding box rather than the outline: a wireframe is a few thin lines and would be
     * unclickable, and what an author aims at is the volume it encloses. ({@link CameraGizmo} picks
     * the other way about its frustum: that volume is not the camera, and is metres across.)
     */
    @Override
    public VoxelShape pickShape(ColliderComponent collider) {
        float r = collider.shape().boundingRadius();
        Vector3f at = collider.offset();
        return Shapes.box(at.x - r, at.y - r, at.z - r, at.x + r, at.y + r, at.z + r);
    }

    // ---- the outlines ----

    /**
     * The collider's outline, turned and offset as the runtime composes it.
     *
     * <p>The geometry itself is {@link ShapeOutline}'s — one builder for the four places that draw a
     * volume, because the pictures have to be the same picture. This is the part that is the
     * <b>collider's</b>: its own rotation, its own offset, and the pair type this buffer wants.
     */
    static List<Pair<Vector3f, Vector3f>> edges(ColliderComponent collider, ESObject owner) {
        Quaternionf turn = turnOf(collider);
        // ⚠️ The shape the volume is BUILT as, not the authored one pushed through the object's scale.
        // The drawing is in the object's space and so goes through its scale; a box stretched that way
        // is the box the runtime builds, but a sphere became an ellipsoid and a capsule a flattened
        // one, which no volume is (EsShape.scaled(Vector3fc, …)). So: the built shape, with the
        // object's per-axis scale divided back out for the matrix to put in again.
        Vector3f scale = ColliderComponent.axisScales(
                new Matrix4f(owner.transform().localToWorld()).rotate(turn), new Vector3f());
        EsShape built = collider.shape().scaled(scale, new EsShape());
        List<float[]> rows = ShapeOutline.edges(built);
        Vector3f at = collider.offset();
        List<Pair<Vector3f, Vector3f>> lines = new ArrayList<>(rows.size());
        for (float[] row : rows) {
            lines.add(new Pair<>(place(row[0] / scale.x, row[1] / scale.y, row[2] / scale.z, turn, at),
                    place(row[3] / scale.x, row[4] / scale.y, row[5] / scale.z, turn, at)));
        }
        return lines;
    }

    /** Any shape, turned and placed — also what the attack-volume drawings in the editor use. */
    public static List<Pair<Vector3f, Vector3f>> edges(EsShape shape, Quaternionf turn, Vector3f at) {
        List<float[]> rows = ShapeOutline.edges(shape);
        List<Pair<Vector3f, Vector3f>> lines = new ArrayList<>(rows.size());
        for (float[] row : rows) {
            lines.add(new Pair<>(place(row[0], row[1], row[2], turn, at),
                    place(row[3], row[4], row[5], turn, at)));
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

}
