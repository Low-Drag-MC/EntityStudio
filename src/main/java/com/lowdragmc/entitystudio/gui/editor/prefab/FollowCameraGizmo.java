package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.runtime.camera.FollowCameraComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.lowdraglib2.client.utils.RenderBufferUtils;
import com.mojang.blaze3d.vertex.PoseStack;
import oshi.util.tuples.Pair;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>What a follow camera looks like in the viewport</b>: a frustum, drawn from the object it hangs
 * on, pointing the way the camera would.
 *
 * <p>The point is that {@link FollowCameraComponent} is otherwise <i>invisible</i> — an author adds
 * one, drags the object, and has nothing to look at until they leave the editor and press F5. A
 * frustum makes the arm's anchor a thing on screen, which is what makes dragging it mean something.
 *
 * <h2>What it draws, and what each part is</h2>
 *
 * <ul>
 *   <li><b>The pyramid</b> is the field of view — {@link FollowCameraComponent#fov} when the author
 *       set one, and Minecraft's default otherwise, so an unconfigured camera still looks like a
 *       camera rather than like nothing.</li>
 *   <li><b>The stalk behind it</b> is {@link FollowCameraComponent#distance}, the arm this camera
 *       sits at the end of in third person. It runs backwards from the apex because that is where
 *       the arm goes: the pivot is the object, the camera is behind it.</li>
 * </ul>
 *
 * <p>⚠️ <b>Pointing along −Z, unrotated.</b> The gizmo is drawn in the object's own space, and the
 * real camera's direction comes from the view rather than from this object
 * ({@code FollowCameraComponent.pivotOffset}: translation only). So this shows <i>where</i> the
 * camera is anchored and <i>how wide</i> it sees, and deliberately does not promise a heading it
 * does not control. A frustum that swung with the object's rotation would be claiming otherwise.
 */
public class FollowCameraGizmo implements IComponentGizmo<FollowCameraComponent> {

    /** The kind's name in the viewport's gizmo menu. */
    public static final String KIND = "es.gizmo.cameras";

    /** Vanilla's own default, for a camera whose author has expressed no opinion about FOV. */
    private static final float ASSUMED_FOV = 70f;
    /** How far in front of the pivot the near rectangle is drawn, in blocks. */
    private static final float DEPTH = 0.75f;
    /** Half the always-drawn marker, and half the pick box — see {@link #marker}. */
    static final float MARKER = 0.15f;

    private static final int SELECTED = 0xFFFFC83C;
    private static final int IDLE = 0xFF6E9BD6;

    @Override
    public void draw(FollowCameraComponent camera, ESObject owner, GizmoContext context) {
        var buffer = context.bufferSource().getBuffer(RenderType.lines());
        int colour = context.selected() ? SELECTED : IDLE;
        // ⚠️ The marker is always drawn and the frustum only when selected — the split Unreal makes
        // too, with a camera mesh that is always there and a frustum behind a flag
        // ({@code CameraComponent.cpp:166-186}). A viewport with four cameras in it would otherwise
        // be four overlapping cones, and the marker is also what a click has to find.
        RenderBufferUtils.drawEdges(context.poseStack(), buffer, marker(), colour);
        if (context.selected()) {
            RenderBufferUtils.drawEdges(context.poseStack(), buffer, frustum(camera), colour);
        }
    }

    /**
     * The always-drawn symbol: a small box with a nose, so which way it faces is legible at a glance.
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
     * The cone and the arm, drawn only while the object is selected.
     *
     * <p>⚠️ Separated from the drawing so it can be checked without a window — the numbers are the
     * part that can be wrong on its own, and "it drew something" is not an assertion about whether
     * the shape says what the component says.
     */
    static List<Pair<Vector3f, Vector3f>> frustum(FollowCameraComponent camera) {
        float fov = camera.fov > 0f ? camera.fov : ASSUMED_FOV;
        // half the near rectangle, from the vertical angle; 16:9 across, which is what a screen is
        float halfHeight = (float) (DEPTH * Math.tan(Math.toRadians(fov) / 2));
        float halfWidth = halfHeight * 16f / 9f;

        Vector3f apex = new Vector3f(0f, 0f, 0f);
        Vector3f topLeft = new Vector3f(-halfWidth, halfHeight, -DEPTH);
        Vector3f topRight = new Vector3f(halfWidth, halfHeight, -DEPTH);
        Vector3f bottomLeft = new Vector3f(-halfWidth, -halfHeight, -DEPTH);
        Vector3f bottomRight = new Vector3f(halfWidth, -halfHeight, -DEPTH);

        List<Pair<Vector3f, Vector3f>> edges = new ArrayList<>(9);
        edges.add(new Pair<>(apex, topLeft));
        edges.add(new Pair<>(apex, topRight));
        edges.add(new Pair<>(apex, bottomLeft));
        edges.add(new Pair<>(apex, bottomRight));
        edges.add(new Pair<>(topLeft, topRight));
        edges.add(new Pair<>(topRight, bottomRight));
        edges.add(new Pair<>(bottomRight, bottomLeft));
        edges.add(new Pair<>(bottomLeft, topLeft));
        // ⚠️ Backwards, along +Z. The arm runs from the pivot AWAY from where the camera looks, so
        // drawing it forwards would put the stalk inside the frustum and read as a lens.
        if (camera.distance > 0f) {
            edges.add(new Pair<>(apex, new Vector3f(0f, 0f, camera.distance)));
        }
        return edges;
    }

    /**
     * A small box at the pivot rather than the frustum's own volume.
     *
     * <p>⚠️ The frustum is metres across at a wide FOV and would swallow every click near the
     * character — including on the character. What an author is aiming at when they click a camera
     * gizmo is the camera, which is at the apex.
     */
    @Override
    public VoxelShape pickShape(FollowCameraComponent camera) {
        return Shapes.box(-MARKER, -MARKER, -MARKER, MARKER, MARKER, MARKER);
    }
}
