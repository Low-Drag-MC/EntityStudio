package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.core.physics.PhysicsAssetEdits;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Handles on the selected shape's sides (doc 56 §17.6, beyond UE — Unity's collider handles, Ragdoll Dynamics'):
 * drag a capsule's end for its length, its side for its radius, a box's face for that half extent, a sphere's surface for
 * its radius. Both sides move apart together; with Alt only the side dragged moves and the opposite one stays where it is,
 * the middle following. Worked out in the shape's own frame, from where the drag began.
 */
public final class SizeHandles {

    public enum Measure {
        RADIUS,
        /** A capsule's length */
        LENGTH,
        EXTENT,
        /** A tapered capsule's +Y end's radius, its handles on that end */
        TOP_RADIUS,
        /** Its -Y end's */
        BOTTOM_RADIUS,
        /** How far it is stretched along X */
        WIDTH
    }

    /** One handle: on which shape, along which of its axes ({@code 0..2}) and which way, and what it changes */
    public record Handle(PhysicsSelection.Shape shape, int axis, int sign, Measure measure) {

        Vector3f direction() {
            Vector3f d = new Vector3f();
            d.setComponent(axis, sign);
            return d;
        }
    }

    /** A handle's size on screen, as a share of the view's half height where it is */
    static final float SIZE = 0.024f;

    private final PhysicsAssetEditorState state;
    private final Function<String, Matrix4f> boneWorld;
    /**
     * The view's half height, in blocks, at a point — LDLib2's {@code getViewHalfHeight}, which is right in both projections.
     * Not the distance from the ray's start: in an orthographic view that is hundreds of blocks back, and a handle sized
     * by it caught every click in the viewport.
     */
    private Function<Vector3f, Float> viewHalfHeight = point -> 1f;

    @Nullable
    private Handle dragging;

    @Nullable
    private PhysicsShape before;

    private float startAlong;

    SizeHandles(PhysicsAssetEditorState state, Function<String, Matrix4f> boneWorld) {
        this.state = state;
        this.boneWorld = boneWorld;
    }

    void setViewHalfHeight(Function<Vector3f, Float> viewHalfHeight) {
        this.viewHalfHeight = viewHalfHeight;
    }

    /** A handle's drawn size at a point, in blocks. */
    float size(Vector3f at) {
        return SIZE * viewHalfHeight.apply(at);
    }

    /** The handles of the one shape selected; none for several (the gizmo resizes those together) or for a hull. */
    public List<Handle> handles() {
        var shapes = state.selectedShapes();
        if (shapes.size() != 1 || !state.writable) {
            return List.of();
        }
        PhysicsSelection.Shape key = shapes.getFirst();
        PhysicsShape shape = shape(key);
        if (shape == null || boneWorld.apply(key.bone()) == null) {
            return List.of();
        }
        List<Handle> out = new ArrayList<>();
        for (int axis = 0; axis < 3; axis++) {
            for (int sign = -1; sign <= 1; sign += 2) {
                if (shape.kind == PhysicsShape.Kind.TAPERED_CAPSULE) {
                    // each end's radius on its own end, across Z; the length at the two tips; the width across X
                    if (axis == 2) {
                        out.add(new Handle(key, axis, sign, Measure.TOP_RADIUS));
                        out.add(new Handle(key, axis, sign, Measure.BOTTOM_RADIUS));
                    } else {
                        out.add(new Handle(key, axis, sign, axis == 1 ? Measure.LENGTH : Measure.WIDTH));
                    }
                    continue;
                }
                Measure measure =
                        switch (shape.kind) {
                            case SPHERE -> Measure.RADIUS;
                            case CAPSULE -> axis == 1 ? Measure.LENGTH : Measure.RADIUS;
                            case BOX -> Measure.EXTENT;
                            case CONVEX, TAPERED_CAPSULE -> null;
                        };
                if (measure != null) {
                    out.add(new Handle(key, axis, sign, measure));
                }
            }
        }
        return out;
    }

    @Nullable
    private PhysicsShape shape(PhysicsSelection.Shape key) {
        PhysicsBody body = state.asset().body(key.bone());
        return body == null || key.index() >= body.shapes.size() ? null : body.shapes.get(key.index());
    }

    /** Where a handle is in its shape's frame: on the surface, along its axis. */
    static Vector3f localPoint(Handle handle, PhysicsShape shape) {
        boolean tapered = shape.kind == PhysicsShape.Kind.TAPERED_CAPSULE;
        float reach =
                switch (handle.measure) {
                    case RADIUS -> shape.radius;
                    case LENGTH -> shape.halfHeight + (tapered && handle.sign < 0 ? shape.bottomRadius : shape.radius);
                    case EXTENT -> shape.halfExtents.get(handle.axis);
                    case TOP_RADIUS -> shape.radius;
                    case BOTTOM_RADIUS -> shape.bottomRadius;
                    case WIDTH -> shape.halfWidth + (shape.radius + shape.bottomRadius) / 2;
                };
        Vector3f point = handle.direction().mul(reach);
        if (handle.measure == Measure.TOP_RADIUS) {
            point.y += shape.halfHeight;
        } else if (handle.measure == Measure.BOTTOM_RADIUS) {
            point.y -= shape.halfHeight;
        }
        return point;
    }

    /** The shape's frame in the scene: its bone's matrix, then its own place and turn. */
    @Nullable
    Matrix4f frame(PhysicsSelection.Shape key) {
        PhysicsShape shape = shape(key);
        Matrix4f bone = boneWorld.apply(key.bone());
        return shape == null || bone == null
                ? null
                : new Matrix4f(bone).translate(shape.center).rotate(shape.rotation);
    }

    @Nullable
    public Vector3f worldPoint(Handle handle) {
        PhysicsShape shape = shape(handle.shape);
        Matrix4f frame = frame(handle.shape);
        return shape == null || frame == null ? null : frame.transformPosition(localPoint(handle, shape));
    }

    /** The handle the ray passes closest to, within its drawn size, nearest the eye first; null for none. */
    @Nullable
    Handle hit(Vector3f origin, Vector3f direction) {
        Handle best = null;
        float nearest = Float.POSITIVE_INFINITY;
        Vector3f dir = new Vector3f(direction).normalize();
        for (Handle handle : handles()) {
            Vector3f at = worldPoint(handle);
            if (at == null) {
                continue;
            }
            Vector3f toward = new Vector3f(at).sub(origin);
            float along = toward.dot(dir);
            if (along <= 0) {
                continue;
            }
            float off = toward.sub(new Vector3f(dir).mul(along)).length();
            if (off < 1.6f * size(at) && along < nearest) {
                nearest = along;
                best = handle;
            }
        }
        return best;
    }

    boolean isDragging() {
        return dragging != null;
    }

    @Nullable
    Handle dragging() {
        return dragging;
    }

    void begin(Handle handle, Vector3f origin, Vector3f direction) {
        PhysicsShape shape = shape(handle.shape);
        if (shape == null) {
            return;
        }
        dragging = handle;
        before = shape.copy();
        float at = along(origin, direction);
        startAlong = Float.isNaN(at) ? 0 : at;
    }

    /** The drag moved: the measure follows the cursor along the handle's axis; {@code oneSide} keeps the far side still. */
    void drag(Vector3f origin, Vector3f direction, boolean oneSide) {
        if (dragging == null || before == null) {
            return;
        }
        PhysicsShape shape = shape(dragging.shape);
        float at = along(origin, direction);
        if (shape == null || Float.isNaN(at)) {
            return;
        }
        resize(shape, before, dragging, at - startAlong, oneSide);
        PhysicsBody body = state.asset().body(dragging.shape.bone());
        if (body != null) {
            PhysicsAssetEdits.shapesEdited(body);
        }
    }

    void end() {
        dragging = null;
        before = null;
    }

    /**
     * How far along the dragged handle's axis, in the shape's frame as it was when the drag began, the cursor's ray passes
     * nearest — the two lines' closest points. NaN when the ray runs along the axis and says nothing about it.
     */
    private float along(Vector3f origin, Vector3f direction) {
        if (dragging == null || before == null) {
            return Float.NaN;
        }
        Matrix4f bone = boneWorld.apply(dragging.shape.bone());
        if (bone == null) {
            return Float.NaN;
        }
        Matrix4f toShape = new Matrix4f(bone)
                .translate(before.center)
                .rotate(before.rotation)
                .invert();
        Vector3f o = toShape.transformPosition(new Vector3f(origin));
        Vector3f d = toShape.transformDirection(new Vector3f(direction));
        Vector3f a = dragging.direction();
        Vector3f w = new Vector3f(localPoint(dragging, before)).sub(o);
        float b = a.dot(d), c = d.dot(d), e = a.dot(w), f = d.dot(w);
        float denominator = c - b * b;
        if (Math.abs(denominator) < 1e-9f * Math.max(1, c)) {
            return Float.NaN;
        }
        return (b * f - c * e) / denominator;
    }

    /**
     * The shape grown by {@code change} along a handle's outward axis: both sides by default; with {@code oneSide}, the size
     * by half as much and the middle moved by the other half, so the opposite side stays put.
     */
    static void resize(PhysicsShape shape, PhysicsShape before, Handle handle, float change, boolean oneSide) {
        float min = (float) PhysicsShape.MIN_SIZE;
        float grow = oneSide ? change / 2 : change;
        float grown;
        switch (handle.measure) {
            case RADIUS -> {
                shape.radius = Math.max(min, before.radius + grow);
                grown = shape.radius - before.radius;
            }
            case LENGTH -> {
                float halfLength = Math.max(before.radius, before.halfHeight + before.radius + grow);
                shape.halfHeight = halfLength - before.radius;
                grown = shape.halfHeight - before.halfHeight;
            }
            case EXTENT -> {
                float extent = Math.max(min, before.halfExtents.get(handle.axis) + grow);
                shape.halfExtents.set(before.halfExtents).setComponent(handle.axis, extent);
                grown = extent - before.halfExtents.get(handle.axis);
            }
            case TOP_RADIUS -> {
                shape.radius = Math.max(min, before.radius + grow);
                grown = shape.radius - before.radius;
            }
            case BOTTOM_RADIUS -> {
                shape.bottomRadius = Math.max(min, before.bottomRadius + grow);
                grown = shape.bottomRadius - before.bottomRadius;
            }
            case WIDTH -> {
                shape.halfWidth = Math.max(0, before.halfWidth + grow);
                grown = shape.halfWidth - before.halfWidth;
            }
            default -> grown = 0;
        }
        shape.center.set(before.center);
        if (oneSide) {
            // the side dragged moves by twice what the size grew, the middle by what it grew: the far side stays
            shape.center.add(before.rotation.transform(handle.direction().mul(grown)));
        }
    }
}
