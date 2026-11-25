package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.core.physics.PhysicsAssetEdits;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import com.lowdragmc.entitystudio.core.util.AffineInverse;
import com.lowdragmc.entitystudio.core.util.Rotations;
import com.lowdragmc.lowdraglib2.math.ITransform;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * What the transform gizmo drags in the physics asset editor: the selected shapes. It sits on the last one selected,
 * and a drag moves, turns or resizes every selected shape by what it moved that one by — UE moves its selected primitives
 * together — each worked out from where it stood when the drag began, so nothing creeps over a long drag.
 *
 * <p>Resizing is UE's {@code ScaleElem}: the gizmo's scale is the shape's size — a box's half extents, a sphere's radius,
 * a capsule's radius across and its half length along — and a hull's corners are scaled about its middle.
 */
final class ShapeHandle implements ITransform {

    private final PhysicsAssetEditorState state;
    private final Function<String, Matrix4f> boneWorld;
    /** The selected shapes as they were when the drag began; null between drags */
    @Nullable
    private Map<PhysicsSelection.Shape, PhysicsShape> start;

    ShapeHandle(PhysicsAssetEditorState state, Function<String, Matrix4f> boneWorld) {
        this.state = state;
        this.boneWorld = boneWorld;
    }

    /** A drag began: what every selected shape is now is what the drag is measured from. */
    void begin() {
        start = new LinkedHashMap<>();
        for (PhysicsSelection.Shape key : state.selectedShapes()) {
            PhysicsShape shape = shape(key);
            if (shape != null) {
                start.put(key, shape.copy());
            }
        }
    }

    void end() {
        start = null;
    }

    boolean hasTarget() {
        return primary() != null;
    }

    @Nullable
    private PhysicsSelection.Shape primary() {
        var shapes = state.selectedShapes();
        for (int i = shapes.size() - 1; i >= 0; i--) {
            if (shape(shapes.get(i)) != null && boneWorld.apply(shapes.get(i).bone()) != null) {
                return shapes.get(i);
            }
        }
        return null;
    }

    @Nullable
    private PhysicsShape shape(PhysicsSelection.Shape key) {
        PhysicsBody body = state.asset().body(key.bone());
        return body == null || key.index() >= body.shapes.size() ? null : body.shapes.get(key.index());
    }

    private Map<PhysicsSelection.Shape, PhysicsShape> started() {
        if (start == null) {
            begin();
        }
        return start;
    }

    // ------------------------------------------------------------------ reading: the last selected shape

    @Override
    public Vector3f position() {
        PhysicsSelection.Shape key = primary();
        if (key == null) {
            return new Vector3f();
        }
        return boneWorld.apply(key.bone()).transformPosition(new Vector3f(shape(key).center));
    }

    @Override
    public Quaternionf rotation() {
        PhysicsSelection.Shape key = primary();
        if (key == null) {
            return new Quaternionf();
        }
        return boneRotation(key.bone()).mul(shape(key).rotation);
    }

    @Override
    public Vector3f localPosition() {
        PhysicsSelection.Shape key = primary();
        return key == null ? new Vector3f() : new Vector3f(shape(key).center);
    }

    @Override
    public Quaternionf localRotation() {
        PhysicsSelection.Shape key = primary();
        return key == null ? new Quaternionf() : new Quaternionf(shape(key).rotation);
    }

    /** The size the gizmo scales — see the class comment. */
    @Override
    public Vector3f localScale() {
        PhysicsSelection.Shape key = primary();
        return key == null ? new Vector3f(1) : size(shape(key));
    }

    private static Vector3f size(PhysicsShape shape) {
        return switch (shape.kind) {
            case BOX -> new Vector3f(shape.halfExtents);
            case SPHERE -> new Vector3f(shape.radius);
            case CAPSULE -> new Vector3f(shape.radius, shape.halfHeight + shape.radius, shape.radius);
            case CONVEX -> new Vector3f(1);
            // UE's ScaleElem: one radius on each axis across it, the length along it
            case TAPERED_CAPSULE ->
                new Vector3f(
                        shape.radius, shape.halfHeight + (shape.radius + shape.bottomRadius) / 2, shape.bottomRadius);
        };
    }

    private Quaternionf boneRotation(String bone) {
        return Rotations.of(boneWorld.apply(bone), new Quaternionf()).normalize();
    }

    // ------------------------------------------------------------------ writing: every selected shape

    @Override
    public void position(Vector3f world) {
        Map<PhysicsSelection.Shape, PhysicsShape> from = started();
        PhysicsSelection.Shape key = primary();
        PhysicsShape primaryStart = key == null ? null : from.get(key);
        if (primaryStart == null) {
            return;
        }
        Vector3f delta = new Vector3f(world)
                .sub(boneWorld.apply(key.bone()).transformPosition(new Vector3f(primaryStart.center)));
        from.forEach((each, was) -> {
            PhysicsShape shape = shape(each);
            Matrix4f bone = boneWorld.apply(each.bone());
            if (shape == null || bone == null) {
                return;
            }
            Vector3f moved = bone.transformPosition(new Vector3f(was.center)).add(delta);
            AffineInverse.of(bone, new Matrix4f()).transformPosition(moved, shape.center);
            edited(each);
        });
    }

    /** Each shape turns about its own middle by what the last selected turned by. */
    @Override
    public void rotation(Quaternionf world) {
        Map<PhysicsSelection.Shape, PhysicsShape> from = started();
        PhysicsSelection.Shape key = primary();
        PhysicsShape primaryStart = key == null ? null : from.get(key);
        if (primaryStart == null) {
            return;
        }
        Quaternionf wasWorld = boneRotation(key.bone()).mul(primaryStart.rotation);
        Quaternionf delta = new Quaternionf(world).mul(wasWorld.invert());
        from.forEach((each, was) -> {
            PhysicsShape shape = shape(each);
            if (shape == null || boneWorld.apply(each.bone()) == null) {
                return;
            }
            Quaternionf bone = boneRotation(each.bone());
            Quaternionf turned = new Quaternionf(delta).mul(new Quaternionf(bone).mul(was.rotation));
            shape.rotation.set(bone.invert().mul(turned).normalize());
            edited(each);
        });
    }

    /** By how much the last selected's size changed, each axis: every selected shape takes the same factors. */
    @Override
    public void localScale(Vector3f size) {
        Map<PhysicsSelection.Shape, PhysicsShape> from = started();
        PhysicsSelection.Shape key = primary();
        PhysicsShape primaryStart = key == null ? null : from.get(key);
        if (primaryStart == null) {
            return;
        }
        Vector3f was = size(primaryStart);
        Vector3f factor = new Vector3f(ratio(size.x, was.x), ratio(size.y, was.y), ratio(size.z, was.z));
        from.forEach((each, before) -> {
            PhysicsShape shape = shape(each);
            if (shape != null) {
                scale(shape, before, factor);
                edited(each);
            }
        });
    }

    private static float ratio(float now, float was) {
        return Math.abs(was) < 1e-6f ? 1 : now / was;
    }

    /** UE's {@code ScaleElem} on our shapes — never below its smallest size (UE's MinPrimSize). */
    static void scale(PhysicsShape shape, PhysicsShape before, Vector3f factor) {
        float min = (float) PhysicsShape.MIN_SIZE;
        switch (shape.kind) {
            case BOX ->
                shape.halfExtents.set(
                        Math.max(min, before.halfExtents.x * factor.x),
                        Math.max(min, before.halfExtents.y * factor.y),
                        Math.max(min, before.halfExtents.z * factor.z));
            // a sphere has one size: the axis pulled furthest decides it
            case SPHERE -> shape.radius = Math.max(min, before.radius * farthestFromOne(factor.x, factor.y, factor.z));
            case CAPSULE -> {
                shape.radius = Math.max(min, before.radius * farthestFromOne(factor.x, factor.z, factor.x));
                float halfLength = (before.halfHeight + before.radius) * factor.y;
                shape.halfHeight = Math.max(0, halfLength - shape.radius);
            }
            case CONVEX -> {
                // never through zero: a hull scaled by a negative factor is turned inside out
                float fx = Math.max(0.01f, factor.x), fy = Math.max(0.01f, factor.y), fz = Math.max(0.01f, factor.z);
                float[] points = before.convexPoints.clone();
                for (int i = 0; i < points.length; i += 3) {
                    points[i] *= fx;
                    points[i + 1] *= fy;
                    points[i + 2] *= fz;
                }
                shape.convexPoints = points;
            }
            // UE's FKTaperedCapsuleElem::ScaleElem: X its first radius, its other axis across the second, the length
            // along it keeping its ends where the radii change
            case TAPERED_CAPSULE -> {
                shape.radius = Math.max(min, before.radius * factor.x);
                shape.bottomRadius = Math.max(min, before.bottomRadius * factor.z);
                float halfLength = (before.halfHeight + (before.radius + before.bottomRadius) / 2) * factor.y;
                shape.halfHeight = Math.max(0, halfLength - (shape.radius + shape.bottomRadius) / 2);
            }
        }
    }

    private static float farthestFromOne(float a, float b, float c) {
        float best = a;
        for (float f : new float[] {b, c}) {
            if (Math.abs(f - 1) > Math.abs(best - 1)) {
                best = f;
            }
        }
        return best;
    }

    private void edited(PhysicsSelection.Shape key) {
        PhysicsBody body = state.asset().body(key.bone());
        if (body != null) {
            PhysicsAssetEdits.shapesEdited(body);
        }
    }

    @Override
    public void localPosition(Vector3f local) {
        PhysicsSelection.Shape key = primary();
        if (key != null) {
            position(boneWorld.apply(key.bone()).transformPosition(new Vector3f(local)));
        }
    }

    @Override
    public void localRotation(Quaternionf local) {
        PhysicsSelection.Shape key = primary();
        if (key != null) {
            rotation(boneRotation(key.bone()).mul(local));
        }
    }
}
