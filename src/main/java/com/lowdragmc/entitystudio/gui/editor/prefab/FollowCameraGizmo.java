package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.gui.editor.view.ScenePreview;
import com.lowdragmc.entitystudio.runtime.camera.CameraView;
import com.lowdragmc.entitystudio.runtime.camera.FollowCameraComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.client.utils.RenderBufferUtils;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import oshi.util.tuples.Pair;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>What a follow camera looks like in the viewport</b>: the camera, <b>where the game puts it</b>,
 * and the arm it hangs from.
 *
 * <p>Drawn from {@link FollowCameraComponent#restingView}, the same composition the game makes of the
 * component — for a body standing still at the prefab's origin, facing the way the rig faces, which
 * is what Unreal's editor assumes of a pawn with no controller. So the picture is where the camera
 * is: the eyes, the object's offset from them, the arm behind, the shoulder offsets across, the
 * object's own rotation where it owns an axis. The camera preview looks through the same view.
 *
 * <p>⚠️ It used to be drawn at its object, pointing away from a stalk the arm's length long: the
 * lens at the pivot rather than at the end of the arm, a block and a half below the eyes the pivot
 * actually starts from, with no shoulder offset and no roll. It agreed with the game about nothing
 * but the field of view.
 *
 * <h2>What it draws</h2>
 *
 * <ul>
 *   <li><b>The arm</b>: from the object up to the eyes it offsets, then back to the lens — Unreal's
 *       spring arm visualizer draws the same line, component to socket
 *       ({@code SpringArmComponentVisualizer.cpp:21}). A cross marks the pivot, which is also where
 *       the first-person camera is.</li>
 *   <li><b>The lens</b>: a small box with a nose, always; the frustum at the game's field of view
 *       and the game window's shape, while selected — Unreal's camera mesh and its frustum behind a
 *       flag ({@code CameraComponent.cpp:166-186}).</li>
 * </ul>
 */
public class FollowCameraGizmo implements IComponentGizmo<FollowCameraComponent> {

    /** The kind's name in the viewport's gizmo menu. */
    public static final String KIND = "es.gizmo.cameras";

    /** How far in front of the lens the frustum's near rectangle is drawn, in blocks. */
    private static final float DEPTH = 0.75f;
    /** Half the lens marker, and half the pick box — see {@link #marker}. */
    static final float MARKER = 0.15f;
    /** Half the cross at the pivot. */
    private static final float PIVOT_CROSS = 0.08f;

    private static final int SELECTED = 0xFFFFC83C;
    private static final int IDLE = 0xFF6E9BD6;

    @Override
    public void draw(FollowCameraComponent camera, ESObject owner, GizmoContext context) {
        // ⚠️ Back to the prefab's space: the pose stack arrives at the object, and the camera is not
        // at its object — it is at the eyes the object offsets, and then an arm's length behind them
        Matrix4f toObject = new Matrix4f(owner.transform().localToWorld()).invert();
        if (!toObject.isFinite()) {
            return;   // a zero scale has no space to draw in
        }
        CameraView view = camera.restingView(true, new CameraView());
        PoseStack pose = context.poseStack();
        var buffer = context.lines();
        int colour = context.selected() ? SELECTED : IDLE;
        pose.pushPose();
        pose.mulPose(toObject);
        Matrix4f object = owner.transform().localToWorld();
        RenderBufferUtils.drawEdges(pose, buffer,
                arm(new Vector3f(object.m30(), object.m31(), object.m32()), view), colour);

        pose.pushPose();
        pose.translate(view.position.x, view.position.y, view.position.z);
        pose.mulPose(view.rotation);
        // ⚠️ The marker is drawn whenever this is drawn at all and the frustum only when selected —
        // under Show All a viewport with four cameras in it would otherwise be four overlapping
        // cones, and the marker is what a click has to find.
        RenderBufferUtils.drawEdges(pose, buffer, marker(), colour);
        if (context.selected()) {
            RenderBufferUtils.drawEdges(pose, buffer,
                    frustum(ScenePreview.lensFov(view), ScenePreview.gameAspect()), colour);
        }
        pose.popPose();
        pose.popPose();
    }

    /**
     * The arm, in the prefab's space: up from the object to the pivot, back from the pivot to the
     * lens, and a cross on the pivot.
     *
     * <p>⚠️ The first leg is not part of the arm in Unreal, whose boom starts where the component is.
     * Ours starts at the eyes and the object only offsets it ({@code FollowCameraComponent.pivotOffset}),
     * and without the leg nothing on screen says so: the arm would float above the object dragging it.
     */
    static List<Pair<Vector3f, Vector3f>> arm(Vector3f objectOrigin, CameraView view) {
        List<Pair<Vector3f, Vector3f>> edges = new ArrayList<>(5);
        if (objectOrigin.distanceSquared(view.pivot) > 1e-6f) {
            edges.add(new Pair<>(new Vector3f(objectOrigin), new Vector3f(view.pivot)));
        }
        if (view.pivot.distanceSquared(view.position) > 1e-6f) {
            edges.add(new Pair<>(new Vector3f(view.pivot), new Vector3f(view.position)));
        }
        Vector3f p = view.pivot;
        float r = PIVOT_CROSS;
        edges.add(new Pair<>(new Vector3f(p.x - r, p.y, p.z), new Vector3f(p.x + r, p.y, p.z)));
        edges.add(new Pair<>(new Vector3f(p.x, p.y - r, p.z), new Vector3f(p.x, p.y + r, p.z)));
        edges.add(new Pair<>(new Vector3f(p.x, p.y, p.z - r), new Vector3f(p.x, p.y, p.z + r)));
        return edges;
    }

    /**
     * The always-drawn symbol, in the lens's own space: a small box with a nose down −Z, so which
     * way it faces is legible at a glance.
     *
     * <p>⚠️ Sized to match {@link #pickShape}, because it <b>is</b> the thing being clicked. A marker
     * drawn smaller than what it picks would take clicks off empty space; larger, and it would look
     * clickable where it is not.
     */
    static List<Pair<Vector3f, Vector3f>> marker() {
        float r = MARKER;
        Vector3f[] near = {
                new Vector3f(-r, -r, -r), new Vector3f(r, -r, -r),
                new Vector3f(r, r, -r), new Vector3f(-r, r, -r)};
        Vector3f[] far = {
                new Vector3f(-r, -r, r), new Vector3f(r, -r, r),
                new Vector3f(r, r, r), new Vector3f(-r, r, r)};
        List<Pair<Vector3f, Vector3f>> edges = new ArrayList<>(13);
        for (int i = 0; i < 4; i++) {
            edges.add(new Pair<>(near[i], near[(i + 1) % 4]));
            edges.add(new Pair<>(far[i], far[(i + 1) % 4]));
            edges.add(new Pair<>(near[i], far[i]));
        }
        // the nose, along −Z: which end is the front, without having to select it
        edges.add(new Pair<>(new Vector3f(0f, 0f, -r), new Vector3f(0f, 0f, -r * 2.2f)));
        return edges;
    }

    /**
     * The cone, in the lens's own space, drawn only while the object is selected.
     *
     * @param fov    vertical, in degrees — the field of view the game renders this camera at
     * @param aspect width over height — the game window's, which is the picture the camera fills
     */
    static List<Pair<Vector3f, Vector3f>> frustum(float fov, float aspect) {
        float halfHeight = (float) (DEPTH * Math.tan(Math.toRadians(fov) / 2));
        float halfWidth = halfHeight * aspect;

        Vector3f apex = new Vector3f(0f, 0f, 0f);
        Vector3f topLeft = new Vector3f(-halfWidth, halfHeight, -DEPTH);
        Vector3f topRight = new Vector3f(halfWidth, halfHeight, -DEPTH);
        Vector3f bottomLeft = new Vector3f(-halfWidth, -halfHeight, -DEPTH);
        Vector3f bottomRight = new Vector3f(halfWidth, -halfHeight, -DEPTH);

        List<Pair<Vector3f, Vector3f>> edges = new ArrayList<>(8);
        edges.add(new Pair<>(apex, topLeft));
        edges.add(new Pair<>(apex, topRight));
        edges.add(new Pair<>(apex, bottomLeft));
        edges.add(new Pair<>(apex, bottomRight));
        edges.add(new Pair<>(topLeft, topRight));
        edges.add(new Pair<>(topRight, bottomRight));
        edges.add(new Pair<>(bottomRight, bottomLeft));
        edges.add(new Pair<>(bottomLeft, topLeft));
        return edges;
    }

    /**
     * A small box <b>on the lens</b> rather than the frustum's own volume, where the lens is drawn.
     *
     * <p>⚠️ In the terms {@code ESObjectProxy} reads a pick shape in — relative to the object's
     * origin and at its scale, which it puts back — so it is worked out from the lens's place in the
     * prefab rather than from the object's axes.
     *
     * <p>⚠️ The frustum is metres across at a wide FOV and would swallow every click near the
     * character — including on the character. What an author is aiming at is the camera.
     */
    @Override
    public VoxelShape pickShape(FollowCameraComponent camera) {
        Vector3f at = camera.restingView(true, new CameraView()).position;
        float scale = 1f;
        ESObject owner = camera.owner();
        if (owner != null) {
            Matrix4f object = owner.transform().localToWorld();
            at.sub(object.m30(), object.m31(), object.m32());
            scale = ESObjectProxy.uniformScale(object);
        }
        float r = MARKER / scale;
        at.div(scale);
        return Shapes.box(at.x - r, at.y - r, at.z - r, at.x + r, at.y + r, at.z + r);
    }
}
