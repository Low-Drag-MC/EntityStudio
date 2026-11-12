package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.client.render.ESRenderTypes;
import com.lowdragmc.entitystudio.client.render.ModelPass;
import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.JointAngles;
import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsConstraint;
import com.lowdragmc.entitystudio.core.physics.SwingShape;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import net.minecraft.client.renderer.MultiBufferSource;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>A physics asset's constraints in the editor viewport</b> — UE's {@code FConstraintInstance::DrawConstraintImp}
 * ({@code PhysDrawing.cpp:1721-1860}): at the parent frame the swing limit's cone (a sphere when both swings are free), the
 * twist's fan about its x axis, the child's x as the swing it has and its y laid on the fan as the twist it has, a mark where
 * one is past its limit, and both frames' axes. Over everything, as the bodies' outlines are: a joint sits inside the mesh.
 *
 * <p>Ours over UE's: the cone is the limit the joint holds ({@link ConstraintShapes}) — an ellipse or a rectangle on the
 * swing's rotation vector — and the fan runs from the lower twist limit to the upper, which need not be even.
 *
 * <p>⚠️ Every joint is drawn every frame (hundreds in a big asset). What stands still in a joint's parent frame — its limit
 * shapes, that frame's axes, its marker — is kept on the GPU a set of limits ({@link Shape}) and drawn under one matrix a
 * joint; only what moves with the child, and the joints selected or under the cursor, are written each frame.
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
    /** A joint not selected is a few centimetres across: half the segments look the same there */
    private static final int SMALL_SEGMENTS = SEGMENTS / 2;
    /** A joint's parts as shares of its size */
    private static final float LIMIT_RADIUS = 0.9f, AXIS_LENGTH = 0.25f, MARKER = 0.12f, HOT_MARKER = 0.18f;

    private static final float FILL_ALPHA = 0.18f;
    private static final int[] AXIS_COLORS = {0xFF4040, 0x40FF40, 0x4070FF};
    private static final int[] LINEAR_COLORS = {0xFF5050, 0x50FF50, 0x5080FF};
    /** The free swing's sphere: three great circles in the parent frame, as directions */
    private static final float[][] CIRCLES = circles(SEGMENTS), SMALL_CIRCLES = circles(SMALL_SEGMENTS);

    private final PhysicsAssetEditorState state;
    private final JointAngles angles = new JointAngles();
    private final Pen frame = new Pen(), baking = new Pen();
    /** Where the geometry functions write: this frame's, or a shape being kept on the GPU */
    private Pen pen = frame;

    private final Map<ConstraintProfile, Shape> shapes = new IdentityHashMap<>();

    @Nullable
    private PhysicsAsset shapesOf;
    /** A joint's frame axes and marker without limits, kept on the GPU */
    @Nullable
    private VertexBuffer marker;

    private boolean markerBaked;
    /** This frame's joints drawn from the GPU: each one's matrix, and its limits or null for the marker alone */
    private Matrix4f[] keptAt = new Matrix4f[0];

    private Shape[] keptShapes = new Shape[0];
    private int kept;
    private final Matrix4f parentFrame = new Matrix4f(), childFrame = new Matrix4f();
    private final Quaternionf parentTurn = new Quaternionf(), childTurn = new Quaternionf();
    private final Vector3f joint = new Vector3f(),
            childAt = new Vector3f(),
            along = new Vector3f(),
            side = new Vector3f(),
            tmp = new Vector3f(),
            tmp2 = new Vector3f();
    /** One rim's points in the scene, reused */
    private float[] rimPoints = new float[3 * (SEGMENTS + 1)];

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
        Matrix4f parent = new Matrix4f(), child = new Matrix4f();
        return frames(constraint, boneWorld, parent, child) ? new Frames(parent, child) : null;
    }

    /** {@link #frames} into {@code parent} and {@code child}; false when either bone is missing. */
    static boolean frames(
            PhysicsConstraint constraint, Function<String, Matrix4f> boneWorld, Matrix4f parent, Matrix4f child) {
        Matrix4f parentBone = boneWorld.apply(constraint.parentBone), childBone = boneWorld.apply(constraint.childBone);
        if (parentBone == null || childBone == null) {
            return false;
        }
        parent.set(parentBone).translate(constraint.parentPosition).rotate(constraint.parentRotation);
        child.set(childBone).translate(constraint.childPosition).rotate(constraint.childRotation);
        return true;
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
    private boolean drawn(
            PhysicsConstraint constraint, boolean selected, Set<String> hidden, @Nullable Set<String> path) {
        return shown(selected, state.isSimulating())
                && !(hidden.contains(constraint.childBone) && hidden.contains(constraint.parentBone))
                && (selected
                        || path == null
                        || path.contains(constraint.childBone) && path.contains(constraint.parentBone));
    }

    void draw(
            MultiBufferSource buffers,
            Function<String, Matrix4f> boneWorld,
            Set<String> hidden,
            @Nullable Set<String> path) {
        List<String> selectedNames = state.selectedConstraints();
        String hovered = state.hoveredConstraint();
        boolean asPoints = PhysicsViewOptions.constraintsAsPoints();
        boolean allLimits =
                PhysicsViewOptions.constraints(state.isSimulating()) == PhysicsViewOptions.Constraints.LIMITS;
        // undo puts new profiles in: drop the shapes of ones gone before they pile up
        if (shapesOf != state.asset()
                || shapes.size() > 2 * state.asset().constraints.size() + 16) {
            releaseShapes();
            shapesOf = state.asset();
        }
        // kept meshes are drawn now, so the buffers must be ones that can be drawn around
        MultiBufferSource.BufferSource batched =
                buffers instanceof MultiBufferSource.BufferSource source ? source : null;
        pen = frame;
        pen.reset();
        kept = 0;
        for (PhysicsConstraint constraint : state.asset().constraints) {
            boolean selected = selectedNames.contains(constraint.name);
            if (!drawn(constraint, selected, hidden, path) || !frames(constraint, boneWorld, parentFrame, childFrame)) {
                continue;
            }
            pen.hot = selected || constraint.name.equals(hovered);
            float length = size(selected);
            parentFrame.getTranslation(joint);
            if (!selected && asPoints) {
                pen.point(joint, length * 0.25f, POINT);
                pen.point(childFrame.getTranslation(childAt), length * 0.25f, POINT);
                continue;
            }
            ConstraintProfile profile = selected || allLimits ? state.shownProfile(constraint) : null;
            Shape shape = profile == null ? null : shape(profile);
            if (batched != null && !pen.hot) {
                keep(shape, length);
            } else {
                if (shape != null) {
                    limitShapes(shape, length * LIMIT_RADIUS, selected ? 0.3f : pen.hot ? 0.26f : FILL_ALPHA, selected);
                }
                axes(parentFrame, length * AXIS_LENGTH);
                pen.point(joint, length * (pen.hot ? HOT_MARKER : MARKER), pen.hot ? 0xFFFFFF : POINT);
            }
            if (profile != null) {
                dials(profile, length);
            }
            axes(childFrame, length * AXIS_LENGTH);
        }
        if (batched == null) {
            pen.flush(buffers);
        } else {
            drawKept(batched);
        }
    }

    /** A joint whose standing parts are drawn from the GPU this frame: its parent frame, at its size. */
    private void keep(@Nullable Shape shape, float length) {
        if (kept == keptAt.length) {
            int grown = Math.max(16, kept * 2);
            keptShapes = Arrays.copyOf(keptShapes, grown);
            keptAt = Arrays.copyOf(keptAt, grown);
            for (int i = kept; i < grown; i++) {
                keptAt[i] = new Matrix4f();
            }
        }
        parentFrame.getUnnormalizedRotation(parentTurn);
        keptAt[kept].translation(joint).rotate(parentTurn).scale(length);
        keptShapes[kept++] = shape;
    }

    /** The kept joints, then this frame's own — fills under lines, as one batch of each would be. */
    private void drawKept(MultiBufferSource.BufferSource batched) {
        for (int i = 0; i < kept; i++) {
            if (keptShapes[i] == null) {
                marker();
            } else {
                bake(keptShapes[i]);
            }
        }
        batched.endBatch();
        ModelPass fills = ModelPass.begin(ESRenderTypes.overlayFill());
        if (fills != null) {
            for (int i = 0; i < kept; i++) {
                if (keptShapes[i] != null && keptShapes[i].fill != null) {
                    fills.draw(keptShapes[i].fill, keptAt[i], -1);
                }
            }
            fills.end();
        }
        pen.flushFill(batched);
        batched.endBatch();
        ModelPass lines = ModelPass.begin(ESRenderTypes.thinLines(false));
        if (lines != null) {
            for (int i = 0; i < kept; i++) {
                VertexBuffer mesh = keptShapes[i] == null ? marker : keptShapes[i].lines;
                if (mesh != null) {
                    lines.draw(mesh, keptAt[i], -1);
                }
            }
            lines.end();
        }
        pen.flushLines(batched);
    }

    private void marker() {
        if (!markerBaked) {
            markerBaked = true;
            VertexBuffer[] meshes = bakeMeshes(null);
            marker = meshes[1];
            if (meshes[0] != null) {
                meshes[0].close();
            }
        }
    }

    private void bake(Shape shape) {
        if (!shape.baked) {
            shape.baked = true;
            VertexBuffer[] meshes = bakeMeshes(shape);
            shape.fill = meshes[0];
            shape.lines = meshes[1];
        }
    }

    /**
     * A joint's standing parts at unit size about its parent frame, as a fill mesh and a line mesh (either may be null).
     * ⚠️ Uses {@link #parentFrame} and {@link #joint}: only after the frame's joints are gathered.
     */
    private VertexBuffer[] bakeMeshes(@Nullable Shape shape) {
        pen = baking;
        pen.reset();
        pen.hot = false;
        parentFrame.identity();
        joint.zero();
        if (shape != null) {
            limitShapes(shape, LIMIT_RADIUS, FILL_ALPHA, false);
        }
        axes(parentFrame, AXIS_LENGTH);
        pen.point(joint, MARKER, POINT);
        VertexBuffer fill = ModelPass.upload(ESRenderTypes.overlayFill(), baking::writeFill);
        VertexBuffer lines =
                ModelPass.upload(ESRenderTypes.thinLines(false), out -> baking.writeLines(out, baking.thin));
        pen = frame;
        return new VertexBuffer[] {fill, lines};
    }

    /** The meshes kept on the GPU, given back: the editor is closing. */
    void release() {
        releaseShapes();
        if (marker != null) {
            marker.close();
            marker = null;
        }
        markerBaked = false;
    }

    private void releaseShapes() {
        shapes.values().forEach(Shape::release);
        shapes.clear();
    }

    /** The limits' surfaces and rims, about {@link #joint} in {@link #parentFrame}. */
    private void limitShapes(Shape shape, float radius, float fillAlpha, boolean fine) {
        if (!shape.swingLocked()) {
            if (shape.swingFree()) {
                for (float[] circle : fine ? CIRCLES : SMALL_CIRCLES) {
                    ring(circle, radius, Pen.argb(SWING, 0.7f));
                }
            } else {
                // one cone, or a band's two edges
                for (float[] rim : fine ? shape.rims : shape.smallRims) {
                    cone(rim, radius, SWING, fillAlpha);
                }
            }
        }
        if (shape.twist != JointMotion.LOCKED) {
            fan(fine ? shape.arc : shape.smallArc, radius, TWIST, fillAlpha);
        }
    }

    /** UE's dials — the child's swing and twist against the limits, marked where past — and the linear limits. */
    private void dials(ConstraintProfile profile, float length) {
        parentFrame.getUnnormalizedRotation(parentTurn);
        childFrame.getUnnormalizedRotation(childTurn);
        angles.set(parentTurn, childTurn);
        boolean marks = PhysicsViewOptions.violatedLimits();
        if (!ConstraintShapes.swingLocked(profile)) {
            // UE's swing dial: the child's x, from the joint
            childFrame.transformDirection(along.set(1, 0, 0)).normalize();
            boolean past = marks && ConstraintShapes.swingPast(profile, angles);
            arrow(along, length, past ? VIOLATED : SWING);
            if (past) {
                pen.point(tmp.set(along).mul(length).add(joint), length * 0.15f, VIOLATED);
            }
        }
        if (profile.twistMotion != JointMotion.LOCKED) {
            // UE's twist dial: the child's y laid on the parent's yz plane
            Vector3f axis = parentFrame.transformDirection(tmp2.set(1, 0, 0)).normalize();
            Vector3f y = childFrame.transformDirection(along.set(0, 1, 0));
            y.sub(tmp.set(axis).mul(y.dot(axis)));
            if (y.lengthSquared() > 1e-10f) {
                y.normalize();
                boolean past = marks && ConstraintShapes.twistPast(profile, angles);
                arrow(y, length, past ? VIOLATED : TWIST);
                if (past) {
                    pen.point(tmp.set(y).mul(length).add(joint), length * 0.15f, VIOLATED);
                }
            }
        }
        linear(profile, length);
    }

    /** A profile's limit shape in its parent frame, worked out again only when its limits change. */
    private Shape shape(ConstraintProfile profile) {
        Shape shape = shapes.get(profile);
        if (shape == null || !shape.matches(profile)) {
            if (shape != null) {
                shape.release();
            }
            shape = new Shape(profile);
            shapes.put(profile, shape);
        }
        return shape;
    }

    /** The rim's directions put on the parent frame at {@code radius} from the joint, into {@link #rimPoints}. */
    private int place(float[] directions, float radius) {
        int count = directions.length / 3;
        if (rimPoints.length < count * 3) {
            rimPoints = new float[count * 3];
        }
        for (int i = 0; i < count; i++) {
            parentFrame
                    .transformDirection(tmp.set(directions[i * 3], directions[i * 3 + 1], directions[i * 3 + 2]))
                    .normalize()
                    .mul(radius)
                    .add(joint);
            rimPoints[i * 3] = tmp.x;
            rimPoints[i * 3 + 1] = tmp.y;
            rimPoints[i * 3 + 2] = tmp.z;
        }
        return count;
    }

    /** The swing cone: a see-through surface from the joint to the rim, the rim, and four of its spokes. */
    private void cone(float[] rim, float radius, int rgb, float alpha) {
        int count = place(rim, radius);
        int fill = Pen.argb(rgb, alpha), edge = Pen.argb(rgb, 0.85f), spoke = Pen.argb(rgb, 0.5f);
        for (int i = 0; i + 1 < count; i++) {
            pen.triangle(joint.x, joint.y, joint.z, rimPoints, i, i + 1, fill);
            pen.line(rimPoints, i, i + 1, edge);
        }
        for (int i = 0; i < 4 && count > 4; i++) {
            pen.line(joint.x, joint.y, joint.z, rimPoints, i * (count - 1) / 4, spoke);
        }
    }

    /** The twist fan in the parent frame's yz plane, and its two edges. */
    private void fan(float[] arc, float radius, int rgb, float alpha) {
        int count = place(arc, radius);
        int fill = Pen.argb(rgb, alpha), edge = Pen.argb(rgb, 0.85f);
        for (int i = 0; i + 1 < count; i++) {
            pen.triangle(joint.x, joint.y, joint.z, rimPoints, i, i + 1, fill);
            pen.line(rimPoints, i, i + 1, edge);
        }
        if (count > 0) {
            pen.line(joint.x, joint.y, joint.z, rimPoints, 0, edge);
            pen.line(joint.x, joint.y, joint.z, rimPoints, count - 1, edge);
        }
    }

    private void ring(float[] circle, float radius, int argb) {
        int count = place(circle, radius);
        for (int i = 0; i + 1 < count; i++) {
            pen.line(rimPoints, i, i + 1, argb);
        }
    }

    /** UE's linear limit drawing: along each axis that is not locked, the band it may move in (a long line when free). */
    private void linear(ConstraintProfile profile, float length) {
        JointMotion[] motions = {profile.linearXMotion, profile.linearYMotion, profile.linearZMotion};
        for (int axis = 0; axis < 3; axis++) {
            if (motions[axis] == JointMotion.LOCKED) {
                continue;
            }
            Vector3f d = parentFrame
                    .transformDirection(along.set(axis == 0 ? 1 : 0, axis == 1 ? 1 : 0, axis == 2 ? 1 : 0))
                    .normalize();
            float reach = motions[axis] == JointMotion.LIMITED ? profile.linearLimit : length * 3;
            Vector3f a = tmp.set(d).mul(-reach).add(joint),
                    b = tmp2.set(d).mul(reach).add(joint);
            int color = Pen.argb(LINEAR_COLORS[axis], 0.9f);
            pen.line(a.x, a.y, a.z, b.x, b.y, b.z, color);
            if (motions[axis] == JointMotion.LIMITED) {
                pen.point(a, length * 0.1f, LINEAR_COLORS[axis]);
                pen.point(b, length * 0.1f, LINEAR_COLORS[axis]);
            }
        }
    }

    private void arrow(Vector3f direction, float length, int rgb) {
        int color = Pen.argb(rgb, 1);
        float tx = joint.x + direction.x * length,
                ty = joint.y + direction.y * length,
                tz = joint.z + direction.z * length;
        pen.line(joint.x, joint.y, joint.z, tx, ty, tz, color);
        boolean upright = Math.abs(direction.y) >= 0.9f;
        side.set(direction)
                .cross(upright ? 1 : 0, upright ? 0 : 1, 0)
                .normalize()
                .mul(length * 0.12f);
        float bx = tx - direction.x * length * 0.2f,
                by = ty - direction.y * length * 0.2f,
                bz = tz - direction.z * length * 0.2f;
        pen.line(tx, ty, tz, bx + side.x, by + side.y, bz + side.z, color);
        pen.line(tx, ty, tz, bx - side.x, by - side.y, bz - side.z, color);
    }

    private void axes(Matrix4f frame, float length) {
        frame.getTranslation(childAt);
        for (int axis = 0; axis < 3; axis++) {
            Vector3f d = frame.transformDirection(tmp2.set(axis == 0 ? 1 : 0, axis == 1 ? 1 : 0, axis == 2 ? 1 : 0))
                    .normalize()
                    .mul(length)
                    .add(childAt);
            pen.line(childAt.x, childAt.y, childAt.z, d.x, d.y, d.z, Pen.argb(AXIS_COLORS[axis], 1));
        }
    }

    private static float[][] circles(int segments) {
        float[][] circles = new float[3][3 * (segments + 1)];
        for (int i = 0; i <= segments; i++) {
            float c = (float) Math.cos(2 * Math.PI * i / segments), s = (float) Math.sin(2 * Math.PI * i / segments);
            float[][] points = {{0, c, s}, {c, 0, s}, {c, s, 0}};
            for (int plane = 0; plane < 3; plane++) {
                System.arraycopy(points[plane], 0, circles[plane], i * 3, 3);
            }
        }
        return circles;
    }

    /**
     * A profile's limits as drawn: the swing rims' and twist arc's unit directions in the parent frame, and once a joint not
     * selected has been drawn with them, its standing parts on the GPU.
     */
    private static final class Shape {

        private final JointMotion swing1, swing2, twist;
        private final float swing1Limit, swing2Limit, lowerTwist, upperTwist;
        private final SwingShape swingShape;
        final float[][] rims, smallRims;
        final float[] arc, smallArc;
        boolean baked;
        @Nullable
        VertexBuffer fill, lines;

        Shape(ConstraintProfile p) {
            swing1 = p.swing1Motion;
            swing2 = p.swing2Motion;
            twist = p.twistMotion;
            swing1Limit = p.swing1Limit;
            swing2Limit = p.swing2Limit;
            lowerTwist = p.lowerTwistLimit;
            upperTwist = p.upperTwistLimit;
            swingShape = p.swingShape;
            rims = rims(p, SEGMENTS);
            smallRims = rims(p, SMALL_SEGMENTS);
            arc = flatten(ConstraintShapes.twistArc(p, SEGMENTS));
            smallArc = flatten(ConstraintShapes.twistArc(p, SMALL_SEGMENTS));
        }

        boolean swingLocked() {
            return swing1 == JointMotion.LOCKED && swing2 == JointMotion.LOCKED;
        }

        boolean swingFree() {
            return swing1 == JointMotion.FREE && swing2 == JointMotion.FREE;
        }

        boolean matches(ConstraintProfile p) {
            return swing1 == p.swing1Motion
                    && swing2 == p.swing2Motion
                    && twist == p.twistMotion
                    && swing1Limit == p.swing1Limit
                    && swing2Limit == p.swing2Limit
                    && lowerTwist == p.lowerTwistLimit
                    && upperTwist == p.upperTwistLimit
                    && swingShape == p.swingShape;
        }

        void release() {
            if (fill != null) {
                fill.close();
                fill = null;
            }
            if (lines != null) {
                lines.close();
                lines = null;
            }
            baked = false;
        }

        private static float[][] rims(ConstraintProfile p, int segments) {
            List<List<Vector3f>> found = ConstraintShapes.swingRims(p, segments);
            float[][] rims = new float[found.size()][];
            for (int r = 0; r < rims.length; r++) {
                rims[r] = flatten(found.get(r));
            }
            return rims;
        }

        private static float[] flatten(List<Vector3f> points) {
            float[] out = new float[points.size() * 3];
            for (int i = 0; i < points.size(); i++) {
                out[i * 3] = points.get(i).x;
                out[i * 3 + 1] = points.get(i).y;
                out[i * 3 + 2] = points.get(i).z;
            }
            return out;
        }
    }

    /**
     * Joints' primitives gathered into reused arrays and written a buffer at a time. ⚠️ A buffer source hands out one buffer
     * at once: asking it for another type ends the one before, so a joint's fill and lines written in turn crashed the frame
     * ("Not building").
     */
    private static final class Pen {

        /** The diamond's six tips and twelve edges */
        private static final float[][] TIPS = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

        private static final int[][] EDGES = {
            {0, 2}, {0, 3}, {0, 4}, {0, 5}, {1, 2}, {1, 3}, {1, 4}, {1, 5}, {2, 4}, {4, 3}, {3, 5}, {5, 2}
        };

        private final Batch fill = new Batch(9), thin = new Batch(6), thick = new Batch(6);
        /** The joint being drawn is selected or under the cursor: its lines go heavier */
        boolean hot;

        void reset() {
            fill.count = 0;
            thin.count = 0;
            thick.count = 0;
        }

        void line(float ax, float ay, float az, float bx, float by, float bz, int argb) {
            float dx = bx - ax, dy = by - ay, dz = bz - az;
            if (dx * dx + dy * dy + dz * dz > 1e-14f) {
                (hot ? thick : thin).add(argb, ax, ay, az, bx, by, bz);
            }
        }

        void line(float[] points, int a, int b, int argb) {
            line(
                    points[a * 3],
                    points[a * 3 + 1],
                    points[a * 3 + 2],
                    points[b * 3],
                    points[b * 3 + 1],
                    points[b * 3 + 2],
                    argb);
        }

        void line(float ax, float ay, float az, float[] points, int b, int argb) {
            line(ax, ay, az, points[b * 3], points[b * 3 + 1], points[b * 3 + 2], argb);
        }

        void triangle(float ax, float ay, float az, float[] points, int b, int c, int argb) {
            fill.add(
                    argb,
                    ax,
                    ay,
                    az,
                    points[b * 3],
                    points[b * 3 + 1],
                    points[b * 3 + 2],
                    points[c * 3],
                    points[c * 3 + 1],
                    points[c * 3 + 2]);
        }

        /** A small diamond — a joint's marker, the click target; a mark where a limit is passed. */
        void point(Vector3f c, float r, int rgb) {
            int argb = argb(rgb, 1);
            for (int[] edge : EDGES) {
                float[] a = TIPS[edge[0]], b = TIPS[edge[1]];
                line(
                        c.x + a[0] * r,
                        c.y + a[1] * r,
                        c.z + a[2] * r,
                        c.x + b[0] * r,
                        c.y + b[1] * r,
                        c.z + b[2] * r,
                        argb);
            }
        }

        void flush(MultiBufferSource buffers) {
            flushFill(buffers);
            flushLines(buffers);
        }

        void flushFill(MultiBufferSource buffers) {
            if (fill.count > 0) {
                writeFill(buffers.getBuffer(ESRenderTypes.overlayFill()));
            }
        }

        void flushLines(MultiBufferSource buffers) {
            if (thin.count > 0) {
                writeLines(buffers.getBuffer(ESRenderTypes.thinLines(false)), thin);
            }
            if (thick.count > 0) {
                writeLines(buffers.getBuffer(ESRenderTypes.gizmoLines()), thick);
            }
        }

        void writeFill(VertexConsumer out) {
            for (int i = 0; i < fill.count; i++) {
                int at = i * 9, argb = fill.colors[i];
                for (int v = 0; v < 3; v++) {
                    out.addVertex(fill.data[at + v * 3], fill.data[at + v * 3 + 1], fill.data[at + v * 3 + 2])
                            .setColor(argb);
                }
            }
        }

        void writeLines(VertexConsumer out, Batch lines) {
            float[] d = lines.data;
            for (int i = 0; i < lines.count; i++) {
                int at = i * 6, argb = lines.colors[i];
                float nx = d[at + 3] - d[at], ny = d[at + 4] - d[at + 1], nz = d[at + 5] - d[at + 2];
                float inverse = (float) (1 / Math.sqrt(nx * nx + ny * ny + nz * nz));
                nx *= inverse;
                ny *= inverse;
                nz *= inverse;
                out.addVertex(d[at], d[at + 1], d[at + 2]).setColor(argb).setNormal(nx, ny, nz);
                out.addVertex(d[at + 3], d[at + 4], d[at + 5]).setColor(argb).setNormal(nx, ny, nz);
            }
        }

        static int argb(int rgb, float alpha) {
            return Math.round(Math.max(0, Math.min(1, alpha)) * 255) << 24 | rgb & 0xFFFFFF;
        }

        /** Primitives of {@code stride} floats each and a colour, in arrays kept across frames. */
        private static final class Batch {
            private final int stride;
            float[] data;
            int[] colors = new int[256];
            int count;

            Batch(int stride) {
                this.stride = stride;
                data = new float[256 * stride];
            }

            void add(int argb, float... values) {
                if (count == colors.length) {
                    colors = Arrays.copyOf(colors, count * 2);
                    data = Arrays.copyOf(data, count * 2 * stride);
                }
                System.arraycopy(values, 0, data, count * stride, stride);
                colors[count++] = argb;
            }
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
    String pick(
            Function<String, Matrix4f> boneWorld,
            Vector3f origin,
            Vector3f direction,
            Set<String> hidden,
            @Nullable Set<String> path,
            Function<Vector3f, Float> reach) {
        List<String> selectedNames = state.selectedConstraints();
        Vector3f dir = new Vector3f(direction).normalize();
        Matrix4f parent = new Matrix4f(), child = new Matrix4f();
        Vector3f at = new Vector3f(), toward = new Vector3f(), off = new Vector3f();
        String best = null;
        float nearest = Float.POSITIVE_INFINITY;
        for (PhysicsConstraint constraint : state.asset().constraints) {
            boolean selected = selectedNames.contains(constraint.name);
            if (!drawn(constraint, selected, hidden, path) || !frames(constraint, boneWorld, parent, child)) {
                continue;
            }
            parent.getTranslation(at);
            toward.set(at).sub(origin);
            float along = toward.dot(dir);
            if (along <= 0) {
                continue;
            }
            float distance = toward.sub(off.set(dir).mul(along)).length();
            if (distance < Math.max(size(selected) * 0.3f, reach.apply(at)) && along < nearest) {
                nearest = along;
                best = constraint.name;
            }
        }
        return best;
    }
}
