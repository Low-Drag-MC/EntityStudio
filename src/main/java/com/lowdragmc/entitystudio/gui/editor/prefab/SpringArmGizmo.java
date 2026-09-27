package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.CameraView;
import com.lowdragmc.entitystudio.runtime.camera.SpringArmComponent;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.lowdraglib2.client.utils.RenderBufferUtils;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import oshi.util.tuples.Pair;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>What a spring arm looks like in the viewport</b>: the arm, where the game puts it for a body
 * standing still — Unreal's spring arm visualizer, a line from the boom to its socket
 * ({@code SpringArmComponentVisualizer.cpp:21}).
 *
 * <p>From the arm's object up to the eyes it offsets (the pivot, a cross — also where a first-person
 * camera is), then back to the end (a smaller cross — where everything under this object hangs).
 * ⚠️ The first leg is not in Unreal, whose boom starts where the component is; ours starts at the
 * eyes and the object only offsets it, and without the leg the arm would float above the object that
 * drags it.
 */
public class SpringArmGizmo implements IComponentGizmo<SpringArmComponent> {

    /** The kind's name in the viewport's gizmo menu. */
    public static final String KIND = "es.gizmo.spring_arms";

    /** Half the cross at the pivot, and half the pick box there. */
    static final float PIVOT = 0.08f;
    /** Half the cross at the end. */
    private static final float END = 0.05f;

    private static final int SELECTED = 0xFFFFC83C;
    private static final int IDLE = 0xFF6E9BD6;

    @Override
    public void draw(SpringArmComponent arm, ESObject owner, GizmoContext context) {
        Matrix4f toObject = new Matrix4f(owner.transform().localToWorld()).invert();
        if (!toObject.isFinite()) {
            return;   // a zero scale has no space to draw in
        }
        PoseStack pose = context.poseStack();
        pose.pushPose();
        // back to the prefab's space: the arm starts at the eyes and ends an arm's length away
        pose.mulPose(toObject);
        RenderBufferUtils.drawEdges(pose, context.lines(), edges(arm, owner),
                context.selected() ? SELECTED : IDLE);
        pose.popPose();
    }

    /** The arm at rest, in the prefab's space: object to pivot, pivot to end, a cross on each. */
    static List<Pair<Vector3f, Vector3f>> edges(SpringArmComponent arm, ESObject owner) {
        return edges(owner, rest(arm, owner));
    }

    /**
     * An arm as placed, in the prefab's space: from {@code owner}'s origin up to the pivot, back to the
     * end, a cross on each — whichever arm it is: one of ours, or vanilla's that a camera with no arm
     * hangs off in third person.
     */
    static List<Pair<Vector3f, Vector3f>> edges(ESObject owner, CameraView placed) {
        Matrix4f object = owner.transform().localToWorld();
        Vector3f origin = new Vector3f(object.m30(), object.m31(), object.m32());
        Vector3f pivot = new Vector3f((float) placed.pivot.x, (float) placed.pivot.y, (float) placed.pivot.z);
        Vector3f end = new Vector3f((float) placed.position.x, (float) placed.position.y, (float) placed.position.z);
        List<Pair<Vector3f, Vector3f>> edges = new ArrayList<>(8);
        if (origin.distanceSquared(pivot) > 1e-6f) {
            edges.add(new Pair<>(origin, new Vector3f(pivot)));
        }
        if (pivot.distanceSquared(end) > 1e-6f) {
            edges.add(new Pair<>(new Vector3f(pivot), new Vector3f(end)));
        }
        GizmoLines.cross(edges, pivot, PIVOT);
        GizmoLines.cross(edges, end, END);
        return edges;
    }

    /**
     * Where the arm is for a body standing still, in the prefab's space — the same placement the
     * game makes ({@link SpringArmComponent#place}) for the editor's viewer.
     */
    static CameraView rest(SpringArmComponent arm, ESObject owner) {
        PrefabInstance tree = owner.tree();
        CameraView placed = arm.place(CameraComponent.restViewer(tree, true), new CameraView());
        return placed.rotate(new Quaternionf().rotationY(
                (float) Math.toRadians(-PrefabInstance.MODEL_HALF_TURN)));
    }

    /**
     * A small box on the pivot, where the arm starts — in the terms {@code ESObjectProxy} reads a
     * pick shape in: relative to the object's origin, at its scale.
     */
    @Override
    public VoxelShape pickShape(SpringArmComponent arm) {
        ESObject owner = arm.owner();
        if (owner == null) {
            return Shapes.empty();
        }
        CameraView placed = rest(arm, owner);
        Matrix4f object = owner.transform().localToWorld();
        float scale = ColliderComponent.uniformScale(object);
        Vector3f at = new Vector3f((float) placed.pivot.x - object.m30(), (float) placed.pivot.y - object.m31(),
                (float) placed.pivot.z - object.m32()).div(scale);
        float r = PIVOT / scale;
        return Shapes.box(at.x - r, at.y - r, at.z - r, at.x + r, at.y + r, at.z + r);
    }
}
