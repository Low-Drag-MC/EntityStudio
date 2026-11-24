package com.lowdragmc.entitystudio.core.controlrig;

import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigBoneElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformType;
import com.lowdragmc.entitystudio.core.ik.Trs;
import org.joml.Vector3f;

/**
 * A rig as lines, for whoever shows one: what its nodes asked to have drawn ({@link RigDrawInterface}), and its
 * controls' shapes. In the world the rig stands in ({@link RigContext#toWorldTransform}); how the lines get to a
 * screen is the caller's ({@link Sink}), so the editor's viewport and the game draw the same thing from here.
 *
 * <p>For looking at a rig, not for running one: each call makes a few scratch objects.
 */
public final class RigDrawing {

    private RigDrawing() {}

    /** Takes the lines. The vectors handed over are scratch: read there and then, not kept. */
    public interface Sink {

        void segment(Vector3f from, Vector3f to, int argb);

        /** A point, {@code size} pixels across where the screen can say so. */
        void point(Vector3f at, float size, int argb);
    }

    /**
     * What the rig's nodes asked to have drawn on its last evaluation: a foot's marker, a line to where a bone is
     * aimed. Nothing for a rig whose drawing is switched off ({@link RigDrawInterface#setEnabled}).
     */
    public static void drawn(ControlRig rig, Sink sink) {
        drawn(rig.context(), rig.context().draw(), sink);
    }

    /**
     * What was asked of a drawing other than the rig's own, in the world the rig stands in: what a node selected in an
     * editor draws ({@link RigSelectedDrawing}).
     */
    public static void drawn(RigContext context, RigDrawInterface draw, Sink sink) {
        float[] vertices = draw.vertices();
        Vector3f a = new Vector3f();
        Vector3f b = new Vector3f();
        for (int k = 0, n = draw.instructionCount(); k < n; k++) {
            int first = draw.firstVertex(k) * 3;
            int count = draw.vertexCount(k);
            int color = draw.color(k);
            switch (draw.primitive(k)) {
                case POINTS -> {
                    for (int i = 0; i < count; i++) {
                        int at = first + i * 3;
                        context.toWorldPosition(a.set(vertices[at], vertices[at + 1], vertices[at + 2]));
                        sink.point(a, draw.thickness(k), color);
                    }
                }
                case LINES -> {
                    for (int i = 0; i + 1 < count; i += 2) {
                        int at = first + i * 3;
                        context.toWorldPosition(a.set(vertices[at], vertices[at + 1], vertices[at + 2]));
                        context.toWorldPosition(b.set(vertices[at + 3], vertices[at + 4], vertices[at + 5]));
                        sink.segment(a, b, color);
                    }
                }
                case LINE_STRIP -> {
                    for (int i = 0; i + 1 < count; i++) {
                        int at = first + i * 3;
                        context.toWorldPosition(a.set(vertices[at], vertices[at + 1], vertices[at + 2]));
                        context.toWorldPosition(b.set(vertices[at + 3], vertices[at + 4], vertices[at + 5]));
                        sink.segment(a, b, color);
                    }
                }
            }
        }
    }

    /** A bone's line, from its parent's place to its own. */
    public static final int BONE_COLOR = 0xFFC8D2DC;

    /** The rig's bones where they are now: a line from each to its parent, and a point at one with none. */
    public static void bones(ControlRig rig, Sink sink) {
        RigHierarchy hierarchy = rig.hierarchy();
        RigContext context = rig.context();
        Trs scratch = new Trs();
        Vector3f from = new Vector3f();
        Vector3f to = new Vector3f();
        for (int i = 0, n = hierarchy.size(); i < n; i++) {
            if (!(hierarchy.get(i) instanceof RigBoneElement bone)) {
                continue;
            }
            hierarchy.getGlobalTransform(bone, scratch);
            context.toWorldPosition(to.set(scratch.translation));
            RigTransformElement parent = bone.firstParent();
            if (parent == null) {
                sink.point(to, 4f, BONE_COLOR);
                continue;
            }
            hierarchy.getGlobalTransform(parent, scratch);
            context.toWorldPosition(from.set(scratch.translation));
            sink.segment(from, to, BONE_COLOR);
        }
    }

    /** The shapes of the rig's controls that are to be seen, each in its own colour, where the controls are now. */
    public static void controls(ControlRig rig, Sink sink) {
        RigHierarchy hierarchy = rig.hierarchy();
        RigContext context = rig.context();
        Trs scratch = new Trs();
        Trs world = new Trs();
        Vector3f from = new Vector3f();
        Vector3f to = new Vector3f();
        for (int i = 0, n = hierarchy.size(); i < n; i++) {
            RigElement each = hierarchy.get(i);
            if (!(each instanceof RigControlElement control)
                    || control.isAnimationChannel()
                    || !control.settings().isVisible()) {
                continue;
            }
            hierarchy.getControlShapeTransform(control, RigTransformType.CURRENT_GLOBAL, scratch);
            context.toWorld(scratch, world);
            int color = control.settings().shapeColor | 0xFF000000;
            float[] lines = RigShapeLibrary.get(control.settings().shapeName).lines();
            for (int at = 0; at + 5 < lines.length; at += 6) {
                world.transformPosition(from.set(lines[at], lines[at + 1], lines[at + 2]));
                world.transformPosition(to.set(lines[at + 3], lines[at + 4], lines[at + 5]));
                sink.segment(from, to, color);
            }
        }
    }
}
