package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.gui.editor.view.ScenePreview;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.CameraView;
import com.lowdragmc.entitystudio.runtime.camera.SpringArmComponent;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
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
 * <b>What a camera looks like in the viewport</b>: the lens, <b>where the game puts it</b> —
 * {@link CameraComponent#restView}, the same placement the game makes, for a body standing still at
 * the prefab's origin facing the way the rig faces, as Unreal's editor assumes of a pawn with no
 * controller. The camera preview looks through the same view.
 *
 * <ul>
 *   <li><b>The lens</b>: a small box with a nose, always; the frustum at the game's field of view and
 *       the game window's shape while selected — Unreal's camera mesh and the frustum it hides behind
 *       a flag ({@code CameraComponent.cpp:166-186}).</li>
 *   <li><b>What it hangs from</b>: on an arm, the arm ({@link SpringArmGizmo}'s drawing) — a lens on
 *       its own says nothing about why it is there. With no arm, a stalk from the object up to the
 *       eyes the object offsets.</li>
 * </ul>
 *
 * <p>⚠️ It used to be drawn at its object, pointing away from a stalk the arm's length long: the lens
 * at the pivot rather than at the end of the arm, a block and a half below the eyes, with no shoulder
 * offset and no roll. It agreed with the game about nothing but the field of view.
 */
public class CameraGizmo implements IComponentGizmo<CameraComponent> {

    /** The kind's name in the viewport's gizmo menu. */
    public static final String KIND = "es.gizmo.cameras";

    /** How far in front of the lens the frustum's near rectangle is drawn, in blocks. */
    private static final float DEPTH = 0.75f;
    /** Half the lens marker, and half the pick box — see {@link #marker}. */
    static final float MARKER = 0.15f;

    private static final int SELECTED = 0xFFFFC83C;
    private static final int IDLE = 0xFF6E9BD6;

    @Override
    public void draw(CameraComponent camera, ESObject owner, GizmoContext context) {
        // ⚠️ Back to the prefab's space: the pose stack arrives at the object, and a camera with no arm
        // is not at its object — it is at the eyes the object offsets
        Matrix4f toObject = new Matrix4f(owner.transform().localToWorld()).invert();
        if (!toObject.isFinite()) {
            return;   // a zero scale has no space to draw in
        }
        CameraView view = camera.restView(true, new CameraView());
        PoseStack pose = context.poseStack();
        var buffer = context.lines();
        int colour = context.selected() ? SELECTED : IDLE;
        pose.pushPose();
        pose.mulPose(toObject);
        SpringArmComponent arm = camera.arm();
        ESObject armObject = arm == null ? null : arm.owner();
        List<Pair<Vector3f, Vector3f>> hanging = armObject != null ? SpringArmGizmo.edges(arm, armObject)
                : stalk(owner, view);
        RenderBufferUtils.drawEdges(pose, buffer, hanging, colour);

        pose.pushPose();
        pose.translate((float) view.position.x, (float) view.position.y, (float) view.position.z);
        pose.mulPose(view.rotation);
        // ⚠️ The marker whenever this is drawn at all, the frustum only when selected: under Show All
        // four cameras would otherwise be four overlapping cones, and the marker is what a click finds.
        RenderBufferUtils.drawEdges(pose, buffer, marker(), colour);
        if (context.selected()) {
            RenderBufferUtils.drawEdges(pose, buffer,
                    frustum(ScenePreview.lensFov(view), ScenePreview.gameAspect()), colour);
        }
        pose.popPose();
        pose.popPose();
    }

    /** A camera with no arm: from its object up to the lens the object offsets from the eyes. */
    static List<Pair<Vector3f, Vector3f>> stalk(ESObject owner, CameraView view) {
        Matrix4f object = owner.transform().localToWorld();
        Vector3f origin = new Vector3f(object.m30(), object.m31(), object.m32());
        Vector3f lens = new Vector3f((float) view.position.x, (float) view.position.y, (float) view.position.z);
        List<Pair<Vector3f, Vector3f>> edges = new ArrayList<>(1);
        if (origin.distanceSquared(lens) > 1e-6f) {
            edges.add(new Pair<>(origin, lens));
        }
        return edges;
    }

    /**
     * The always-drawn symbol, in the lens's own space: a small box with a nose down −Z, so which
     * way it faces is legible at a glance.
     *
     * <p>⚠️ Sized to match {@link #pickShape}, because it <b>is</b> the thing being clicked.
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
     * A small box <b>on the lens</b>, in the terms {@code ESObjectProxy} reads a pick shape in —
     * relative to the object's origin and at its scale, which it puts back.
     *
     * <p>⚠️ Not the frustum's volume: metres across at a wide FOV, it would swallow every click near the
     * character. What an author aims at is the camera.
     */
    @Override
    public VoxelShape pickShape(CameraComponent camera) {
        CameraView view = camera.restView(true, new CameraView());
        Vector3f at = new Vector3f((float) view.position.x, (float) view.position.y, (float) view.position.z);
        float scale = 1f;
        ESObject owner = camera.owner();
        if (owner != null) {
            Matrix4f object = owner.transform().localToWorld();
            at.sub(object.m30(), object.m31(), object.m32());
            scale = ColliderComponent.uniformScale(object);
        }
        float r = MARKER / scale;
        at.div(scale);
        return Shapes.box(at.x - r, at.y - r, at.z - r, at.x + r, at.y + r, at.z + r);
    }
}
