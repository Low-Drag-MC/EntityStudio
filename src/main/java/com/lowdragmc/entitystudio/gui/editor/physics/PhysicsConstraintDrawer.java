package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.client.render.ESRenderTypes;
import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.JointAngles;
import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.entitystudio.core.physics.PhysicsConstraint;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * <b>A physics asset's constraints in the editor viewport</b> — UE's {@code FConstraintInstance::DrawConstraintImp}
 * ({@code PhysDrawing.cpp:1721-1860}): at the parent frame the swing limit's cone (a sphere when both swings are free), the
 * twist's fan about its x axis, the child's x as the swing it has and its y laid on the fan as the twist it has, a mark where
 * one is past its limit, and both frames' axes. Over everything, as the bodies' outlines are: a joint sits inside the mesh.
 *
 * <p>Ours over UE's: the cone is the limit the joint holds ({@link ConstraintShapes}) — an ellipse or a rectangle on the
 * swing's rotation vector — and the fan runs from the lower twist limit to the upper, which need not be even.
 */
final class PhysicsConstraintDrawer {

    /** UE's {@code UnselectedJointRenderSize} and {@code SelectedJointRenderSize}, 4 cm and 10 cm, in blocks */
    static final float UNSELECTED_SIZE = 0.04f;
    static final float SELECTED_SIZE = 0.10f;

    /** UE's swing limit material is red and its twist one green */
    static final int SWING = 0xFF6A3D;
    static final int TWIST = 0x52D273;
    static final int VIOLATED = 0xFF2B2B;
    private static final int POINT = 0xDADADA;
    private static final int SEGMENTS = 40;

    private final PhysicsAssetEditorState state;
    private final JointAngles angles = new JointAngles();

    PhysicsConstraintDrawer(PhysicsAssetEditorState state) {
        this.state = state;
    }

    /** A joint's two frames in the scene; null when either bone is missing from the previewed model. */
    record Frames(Matrix4f parent, Matrix4f child) {

        Vector3f joint() {
            return parent.getTranslation(new Vector3f());
        }
    }

    @Nullable
    static Frames frames(PhysicsConstraint constraint, Function<String, Matrix4f> boneWorld) {
        Matrix4f parentBone = boneWorld.apply(constraint.parentBone), childBone = boneWorld.apply(constraint.childBone);
        if (parentBone == null || childBone == null) {
            return null;
        }
        return new Frames(new Matrix4f(parentBone).translate(constraint.parentPosition).rotate(constraint.parentRotation),
                new Matrix4f(childBone).translate(constraint.childPosition).rotate(constraint.childRotation));
    }

    /** How big a joint is drawn, in blocks. */
    static float size(boolean selected) {
        return (selected ? SELECTED_SIZE : UNSELECTED_SIZE) * PhysicsViewOptions.constraintScale();
    }

    /** Whether a joint is drawn at all under the view options — the simulation's while simulating (UE's). */
    static boolean shown(boolean selected, boolean simulating) {
        if (selected) {
            return true;
        }
        return PhysicsViewOptions.constraints(simulating) != PhysicsViewOptions.Constraints.HIDDEN
                && !PhysicsViewOptions.constraintsSelectedOnly();
    }

    /**
     * Whether a joint is drawn and taken by a click: as the view options say (a selected one always), not when both its bodies
     * are hidden, and with both on the selection's {@code path} while the viewport shows only that.
     */
    private boolean drawn(PhysicsConstraint constraint, boolean selected, Set<String> hidden, @Nullable Set<String> path) {
        return shown(selected, state.isSimulating())
                && !(hidden.contains(constraint.childBone) && hidden.contains(constraint.parentBone))
                && (selected || path == null || path.contains(constraint.childBone) && path.contains(constraint.parentBone));
    }

    void draw(MultiBufferSource buffers, Function<String, Matrix4f> boneWorld, Set<String> hidden, @Nullable Set<String> path) {
        List<String> selectedNames = state.selectedConstraints();
        String hovered = state.hoveredConstraint();
        Pen pen = new Pen();
        for (PhysicsConstraint constraint : state.asset().constraints) {
            boolean selected = selectedNames.contains(constraint.name);
            if (!drawn(constraint, selected, hidden, path)) {
                continue;
            }
            Frames frames = frames(constraint, boneWorld);
            if (frames == null) {
                continue;
            }
            pen.hot = selected || constraint.name.equals(hovered);
            float length = size(selected);
            if (!selected && PhysicsViewOptions.constraintsAsPoints()) {
                pen.point(frames.joint(), length * 0.25f, POINT);
                pen.point(frames.child.getTranslation(new Vector3f()), length * 0.25f, POINT);
                continue;
            }
            if (selected || PhysicsViewOptions.constraints(state.isSimulating()) == PhysicsViewOptions.Constraints.LIMITS) {
                limits(pen, state.shownProfile(constraint), frames, length, selected);
            }
            axes(pen, frames.parent, length * 0.25f);
            axes(pen, frames.child, length * 0.25f);
            pen.point(frames.joint(), length * (pen.hot ? 0.18f : 0.12f), pen.hot ? 0xFFFFFF : POINT);
        }
        pen.flush(buffers);
    }

    private void limits(Pen pen, ConstraintProfile profile, Frames frames, float length, boolean selected) {
        Quaternionf parentTurn = frames.parent.getNormalizedRotation(new Quaternionf());
        Quaternionf childTurn = frames.child.getNormalizedRotation(new Quaternionf());
        angles.set(parentTurn, childTurn);
        boolean marks = PhysicsViewOptions.violatedLimits();
        Vector3f joint = frames.joint();
        float radius = length * 0.9f;
        float fillAlpha = selected ? 0.3f : pen.hot ? 0.26f : 0.18f;

        if (!ConstraintShapes.swingLocked(profile)) {
            if (ConstraintShapes.swingFree(profile)) {
                sphere(pen, joint, radius, SWING, 0.7f);
            } else {
                // one cone, or a band's two edges
                for (List<Vector3f> rim : ConstraintShapes.swingRims(profile, SEGMENTS)) {
                    cone(pen, frames.parent, joint, rim, radius, SWING, fillAlpha);
                }
            }
            // UE's swing dial: the child's x, from the joint
            Vector3f along = frames.child.transformDirection(new Vector3f(1, 0, 0)).normalize();
            boolean past = marks && ConstraintShapes.swingPast(profile, angles);
            arrow(pen, joint, along, length, past ? VIOLATED : SWING);
            if (past) {
                pen.point(new Vector3f(along).mul(length).add(joint), length * 0.15f, VIOLATED);
            }
        }
        if (profile.twistMotion != JointMotion.LOCKED) {
            List<Vector3f> arc = ConstraintShapes.twistArc(profile, SEGMENTS);
            fan(pen, frames.parent, joint, arc, radius, TWIST, fillAlpha);
            // UE's twist dial: the child's y laid on the parent's yz plane
            Vector3f axis = frames.parent.transformDirection(new Vector3f(1, 0, 0)).normalize();
            Vector3f y = frames.child.transformDirection(new Vector3f(0, 1, 0));
            y.sub(new Vector3f(axis).mul(y.dot(axis)));
            if (y.lengthSquared() > 1e-10f) {
                y.normalize();
                boolean past = marks && ConstraintShapes.twistPast(profile, angles);
                arrow(pen, joint, y, length, past ? VIOLATED : TWIST);
                if (past) {
                    pen.point(new Vector3f(y).mul(length).add(joint), length * 0.15f, VIOLATED);
                }
            }
        }
        linear(pen, profile, frames.parent, joint, length);
    }

    /** The swing cone: a see-through surface from the joint to the rim, the rim, and four of its spokes. */
    private static void cone(Pen pen, Matrix4f frame, Vector3f apex, List<Vector3f> rim, float radius, int rgb, float alpha) {
        for (int i = 0; i + 1 < rim.size(); i++) {
            pen.triangle(apex, onFrame(frame, apex, rim.get(i), radius), onFrame(frame, apex, rim.get(i + 1), radius), rgb, alpha);
        }
        polyline(pen, frame, apex, rim, radius, rgb, 0.85f);
        for (int i = 0; i < 4 && rim.size() > 4; i++) {
            pen.line(apex, onFrame(frame, apex, rim.get(i * (rim.size() - 1) / 4), radius), rgb, 0.5f);
        }
    }

    /** The twist fan in the parent frame's yz plane, and its two edges. */
    private static void fan(Pen pen, Matrix4f frame, Vector3f apex, List<Vector3f> arc, float radius, int rgb, float alpha) {
        for (int i = 0; i + 1 < arc.size(); i++) {
            pen.triangle(apex, onFrame(frame, apex, arc.get(i), radius), onFrame(frame, apex, arc.get(i + 1), radius), rgb, alpha);
        }
        polyline(pen, frame, apex, arc, radius, rgb, 0.85f);
        if (!arc.isEmpty()) {
            pen.line(apex, onFrame(frame, apex, arc.getFirst(), radius), rgb, 0.85f);
            pen.line(apex, onFrame(frame, apex, arc.getLast(), radius), rgb, 0.85f);
        }
    }

    /** UE's linear limit drawing: along each axis that is not locked, the band it may move in (a long line when free). */
    private static void linear(Pen pen, ConstraintProfile profile, Matrix4f frame, Vector3f joint, float length) {
        JointMotion[] motions = {profile.linearXMotion, profile.linearYMotion, profile.linearZMotion};
        int[] colors = {0xFF5050, 0x50FF50, 0x5080FF};
        for (int axis = 0; axis < 3; axis++) {
            if (motions[axis] == JointMotion.LOCKED) {
                continue;
            }
            Vector3f d = new Vector3f();
            d.setComponent(axis, 1);
            frame.transformDirection(d).normalize();
            float reach = motions[axis] == JointMotion.LIMITED ? profile.linearLimit : length * 3;
            Vector3f a = new Vector3f(d).mul(-reach).add(joint), b = new Vector3f(d).mul(reach).add(joint);
            pen.line(a, b, colors[axis], 0.9f);
            if (motions[axis] == JointMotion.LIMITED) {
                pen.point(a, length * 0.1f, colors[axis]);
                pen.point(b, length * 0.1f, colors[axis]);
            }
        }
    }

    // ------------------------------------------------------------------ primitives

    private static Vector3f onFrame(Matrix4f frame, Vector3f apex, Vector3f direction, float radius) {
        return frame.transformDirection(direction, new Vector3f()).normalize().mul(radius).add(apex);
    }

    private static void polyline(Pen pen, Matrix4f frame, Vector3f apex, List<Vector3f> points, float radius, int rgb,
                                 float alpha) {
        for (int i = 0; i + 1 < points.size(); i++) {
            pen.line(onFrame(frame, apex, points.get(i), radius), onFrame(frame, apex, points.get(i + 1), radius), rgb, alpha);
        }
    }

    private static void sphere(Pen pen, Vector3f c, float r, int rgb, float alpha) {
        for (int plane = 0; plane < 3; plane++) {
            for (int i = 0; i < SEGMENTS; i++) {
                pen.line(circle(c, r, plane, 2 * Math.PI * i / SEGMENTS), circle(c, r, plane, 2 * Math.PI * (i + 1) / SEGMENTS),
                        rgb, alpha);
            }
        }
    }

    private static Vector3f circle(Vector3f c, float r, int plane, double t) {
        float u = (float) (r * Math.cos(t)), v = (float) (r * Math.sin(t));
        return switch (plane) {
            case 0 -> new Vector3f(c.x, c.y + u, c.z + v);
            case 1 -> new Vector3f(c.x + u, c.y, c.z + v);
            default -> new Vector3f(c.x + u, c.y + v, c.z);
        };
    }

    private static void arrow(Pen pen, Vector3f from, Vector3f direction, float length, int rgb) {
        Vector3f tip = new Vector3f(direction).mul(length).add(from);
        pen.line(from, tip, rgb, 1);
        boolean upright = Math.abs(direction.y) >= 0.9f;
        Vector3f side = new Vector3f(direction).cross(upright ? 1 : 0, upright ? 0 : 1, 0).normalize().mul(length * 0.12f);
        Vector3f back = new Vector3f(direction).mul(-length * 0.2f).add(tip);
        pen.line(tip, new Vector3f(back).add(side), rgb, 1);
        pen.line(tip, new Vector3f(back).sub(side), rgb, 1);
    }

    private static void axes(Pen pen, Matrix4f frame, float length) {
        Vector3f origin = frame.getTranslation(new Vector3f());
        int[] colors = {0xFF4040, 0x40FF40, 0x4070FF};
        for (int axis = 0; axis < 3; axis++) {
            Vector3f d = new Vector3f();
            d.setComponent(axis, 1);
            frame.transformDirection(d).normalize().mul(length).add(origin);
            pen.line(origin, d, colors[axis], 1);
        }
    }

    /**
     * One frame's joints, gathered and written a buffer at a time. ⚠️ A buffer source hands out one buffer at once: asking it
     * for another type ends the one before, so a joint's fill and lines written in turn crashed the frame ("Not building").
     */
    private static final class Pen {

        private record Line(Vector3f a, Vector3f b, int argb) {
        }

        private record Triangle(Vector3f a, Vector3f b, Vector3f c, int argb) {
        }

        private final List<Triangle> fill = new ArrayList<>();
        private final List<Line> thin = new ArrayList<>();
        private final List<Line> thick = new ArrayList<>();
        /** The joint being drawn is selected or under the cursor: its lines go heavier */
        boolean hot;

        void line(Vector3f a, Vector3f b, int rgb, float alpha) {
            if (a.distanceSquared(b) > 1e-14f) {
                (hot ? thick : thin).add(new Line(new Vector3f(a), new Vector3f(b), argb(rgb, alpha)));
            }
        }

        void triangle(Vector3f a, Vector3f b, Vector3f c, int rgb, float alpha) {
            fill.add(new Triangle(new Vector3f(a), new Vector3f(b), new Vector3f(c), argb(rgb, alpha)));
        }

        /** A small diamond — a joint's marker, the click target; a mark where a limit is passed. */
        void point(Vector3f c, float r, int rgb) {
            Vector3f[] tips = {new Vector3f(r, 0, 0), new Vector3f(-r, 0, 0), new Vector3f(0, r, 0), new Vector3f(0, -r, 0),
                    new Vector3f(0, 0, r), new Vector3f(0, 0, -r)};
            int[][] edges = {{0, 2}, {0, 3}, {0, 4}, {0, 5}, {1, 2}, {1, 3}, {1, 4}, {1, 5}, {2, 4}, {4, 3}, {3, 5}, {5, 2}};
            for (int[] edge : edges) {
                line(new Vector3f(c).add(tips[edge[0]]), new Vector3f(c).add(tips[edge[1]]), rgb, 1);
            }
        }

        void flush(MultiBufferSource buffers) {
            if (!fill.isEmpty()) {
                VertexConsumer out = buffers.getBuffer(ESRenderTypes.overlayFill());
                for (Triangle t : fill) {
                    vertex(out, t.a, t.argb);
                    vertex(out, t.b, t.argb);
                    vertex(out, t.c, t.argb);
                }
            }
            lines(buffers, ESRenderTypes.thinLines(false), thin);
            lines(buffers, ESRenderTypes.gizmoLines(), thick);
        }

        private static void lines(MultiBufferSource buffers, net.minecraft.client.renderer.RenderType type, List<Line> lines) {
            if (lines.isEmpty()) {
                return;
            }
            VertexConsumer out = buffers.getBuffer(type);
            Vector3f n = new Vector3f();
            for (Line line : lines) {
                line.b.sub(line.a, n).normalize();
                out.addVertex(line.a.x, line.a.y, line.a.z).setColor(line.argb).setNormal(n.x, n.y, n.z);
                out.addVertex(line.b.x, line.b.y, line.b.z).setColor(line.argb).setNormal(n.x, n.y, n.z);
            }
        }

        private static void vertex(VertexConsumer out, Vector3f p, int argb) {
            out.addVertex(p.x, p.y, p.z).setColor(argb);
        }

        private static int argb(int rgb, float alpha) {
            return Math.round(Math.max(0, Math.min(1, alpha)) * 255) << 24 | rgb & 0xFFFFFF;
        }
    }

    // ------------------------------------------------------------------ picking

    /**
     * The constraint whose joint marker a ray passes within reach of, nearest the eye first, or null — the marker is drawn
     * over the bodies, so it is offered a click before them.
     *
     * @param reach how near counts, in blocks, at a point: the marker's size on screen
     */
    @Nullable
    String pick(Function<String, Matrix4f> boneWorld, Vector3f origin, Vector3f direction, Set<String> hidden,
                @Nullable Set<String> path, Function<Vector3f, Float> reach) {
        List<String> selectedNames = state.selectedConstraints();
        Vector3f dir = new Vector3f(direction).normalize();
        String best = null;
        float nearest = Float.POSITIVE_INFINITY;
        for (PhysicsConstraint constraint : state.asset().constraints) {
            boolean selected = selectedNames.contains(constraint.name);
            if (!drawn(constraint, selected, hidden, path)) {
                continue;
            }
            Frames frames = frames(constraint, boneWorld);
            if (frames == null) {
                continue;
            }
            Vector3f joint = frames.joint();
            Vector3f toward = new Vector3f(joint).sub(origin);
            float along = toward.dot(dir);
            if (along <= 0) {
                continue;
            }
            float off = toward.sub(new Vector3f(dir).mul(along)).length();
            if (off < Math.max(size(selected) * 0.3f, reach.apply(joint)) && along < nearest) {
                nearest = along;
                best = constraint.name;
            }
        }
        return best;
    }
}
