package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.core.physics.ConstraintEdits;
import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.JointMotion;
import com.lowdragmc.entitystudio.core.physics.PhysicsConstraint;
import com.lowdragmc.entitystudio.core.util.AffineInverse;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Handles on a joint's limits (doc 56 §17.6 first item, beyond UE — Unity's joint handles, Ragdoll Dynamics'): on the one
 * selected joint, a dot at each end of each limited swing on the cone's rim and at each end of the twist's fan. Dragging
 * one sets that limit to where the cursor is about the joint — a swing's limit is both ways at once; a twist end moves the
 * other end with it, the middle staying, and with Alt only the end dragged moves (as the size handles). Worked out on the
 * plane the limit turns in, in the joint's parent frame as it stood when the drag began.
 */
public final class LimitHandles {

    public enum Kind {
        SWING1,
        SWING2,
        TWIST_LOWER,
        TWIST_UPPER
    }

    /** One handle: which joint, which limit, which way round ({@code ±1}, for a swing's two dots) */
    public record Handle(String constraint, Kind kind, int sign) {}

    private final PhysicsAssetEditorState state;
    private final Function<String, Matrix4f> boneWorld;
    private Function<Vector3f, Float> viewHalfHeight = point -> 1f;

    @Nullable
    private Handle dragging;

    @Nullable
    private ConstraintProfile before;

    @Nullable
    private Matrix4f frame;

    LimitHandles(PhysicsAssetEditorState state, Function<String, Matrix4f> boneWorld) {
        this.state = state;
        this.boneWorld = boneWorld;
    }

    void setViewHalfHeight(Function<Vector3f, Float> viewHalfHeight) {
        this.viewHalfHeight = viewHalfHeight;
    }

    /** A handle's drawn size at a point, in blocks — as the size handles. */
    float size(Vector3f at) {
        return SizeHandles.SIZE * viewHalfHeight.apply(at);
    }

    /** The handles of the one selected joint; none for several or a read-only asset. */
    public List<Handle> handles() {
        List<String> names = state.selectedConstraints();
        if (names.size() != 1 || !state.writable || !state.selectedShapes().isEmpty()) {
            return List.of();
        }
        PhysicsConstraint constraint = state.asset().constraint(names.getFirst());
        if (constraint == null || PhysicsConstraintDrawer.frames(constraint, boneWorld) == null) {
            return List.of();
        }
        // none while a profile this joint is not in is being edited: its limits are not the editor's to change then
        ConstraintProfile p = state.editableProfile(constraint);
        if (p == null) {
            return List.of();
        }
        List<Handle> out = new ArrayList<>();
        if (p.swing1Motion == JointMotion.LIMITED) {
            out.add(new Handle(constraint.name, Kind.SWING1, 1));
            out.add(new Handle(constraint.name, Kind.SWING1, -1));
        }
        if (p.swing2Motion == JointMotion.LIMITED) {
            out.add(new Handle(constraint.name, Kind.SWING2, 1));
            out.add(new Handle(constraint.name, Kind.SWING2, -1));
        }
        if (p.twistMotion == JointMotion.LIMITED) {
            out.add(new Handle(constraint.name, Kind.TWIST_LOWER, 1));
            out.add(new Handle(constraint.name, Kind.TWIST_UPPER, 1));
        }
        return out;
    }

    /** Where a handle points from the joint, in the parent frame: on the rim of the cone or the fan. */
    static Vector3f direction(Handle handle, ConstraintProfile p) {
        return switch (handle.kind) {
            case SWING1 -> ConstraintShapes.direction(handle.sign * (float) Math.toRadians(p.swing1Limit), 0);
            case SWING2 -> ConstraintShapes.direction(0, handle.sign * (float) Math.toRadians(p.swing2Limit));
            case TWIST_LOWER -> twist(Math.min(p.lowerTwistLimit, p.upperTwistLimit));
            case TWIST_UPPER -> twist(Math.max(p.lowerTwistLimit, p.upperTwistLimit));
        };
    }

    private static Vector3f twist(float degrees) {
        double angle = Math.toRadians(degrees);
        return new Vector3f(0, (float) Math.cos(angle), (float) Math.sin(angle));
    }

    @Nullable
    public Vector3f worldPoint(Handle handle) {
        PhysicsConstraint constraint = state.asset().constraint(handle.constraint);
        PhysicsConstraintDrawer.Frames frames =
                constraint == null ? null : PhysicsConstraintDrawer.frames(constraint, boneWorld);
        if (frames == null) {
            return null;
        }
        float radius = PhysicsConstraintDrawer.size(true) * 0.9f;
        return frames.parent()
                .transformDirection(direction(handle, state.shownProfile(constraint)))
                .normalize()
                .mul(radius)
                .add(frames.joint());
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

    void begin(Handle handle) {
        PhysicsConstraint constraint = state.asset().constraint(handle.constraint);
        PhysicsConstraintDrawer.Frames frames =
                constraint == null ? null : PhysicsConstraintDrawer.frames(constraint, boneWorld);
        ConstraintProfile editable = constraint == null ? null : state.editableProfile(constraint);
        if (frames == null || editable == null) {
            return;
        }
        dragging = handle;
        before = editable.copy();
        frame = frames.parent();
    }

    /** The cursor moved: the limit follows it about the joint; {@code oneSide} keeps a twist's other end still. */
    void drag(Vector3f origin, Vector3f direction, boolean oneSide) {
        if (dragging == null || before == null || frame == null) {
            return;
        }
        PhysicsConstraint constraint = state.asset().constraint(dragging.constraint);
        ConstraintProfile editable = constraint == null ? null : state.editableProfile(constraint);
        Vector3f p = onPlane(origin, direction);
        if (editable == null || p == null) {
            return;
        }
        set(editable, before, dragging, p, oneSide);
        if (editable == constraint.profile) {
            ConstraintEdits.anglesEdited(constraint, before);
        }
    }

    void end() {
        dragging = null;
        before = null;
        frame = null;
    }

    /**
     * Where the ray meets the plane the dragged limit turns in, in the parent frame; null when the ray runs along the plane
     * and says nothing about the angle in it.
     */
    @Nullable
    private Vector3f onPlane(Vector3f origin, Vector3f direction) {
        Matrix4f toFrame = AffineInverse.of(frame, new Matrix4f());
        Vector3f o = toFrame.transformPosition(new Vector3f(origin));
        Vector3f d = toFrame.transformDirection(new Vector3f(direction));
        Vector3f normal =
                switch (dragging.kind) {
                    case SWING1 -> new Vector3f(0, 0, 1);
                    case SWING2 -> new Vector3f(0, 1, 0);
                    case TWIST_LOWER, TWIST_UPPER -> new Vector3f(1, 0, 0);
                };
        float facing = d.dot(normal);
        if (Math.abs(facing) < 1e-4f * d.length()) {
            return null;
        }
        float t = -o.dot(normal) / facing;
        return t <= 0 ? null : o.add(d.mul(t));
    }

    /**
     * The limit a handle sets for a point on its plane — {@link ConstraintShapes#direction}'s angles read back: swing 1 turns
     * x toward y, swing 2 toward −z, the twist y toward z.
     */
    static void set(ConstraintProfile profile, ConstraintProfile before, Handle handle, Vector3f p, boolean oneSide) {
        switch (handle.kind) {
            case SWING1 -> profile.swing1Limit = clampSwing((float) Math.toDegrees(Math.atan2(p.y, p.x)));
            case SWING2 -> profile.swing2Limit = clampSwing((float) Math.toDegrees(Math.atan2(-p.z, p.x)));
            case TWIST_LOWER, TWIST_UPPER -> {
                float lower = Math.min(before.lowerTwistLimit, before.upperTwistLimit);
                float upper = Math.max(before.lowerTwistLimit, before.upperTwistLimit);
                boolean upperEnd = handle.kind == Kind.TWIST_UPPER;
                float was = upperEnd ? upper : lower;
                // the turn nearest the end's old place, so dragging past ±180 does not jump a whole way round
                float angle = (float) Math.toDegrees(Math.atan2(p.z, p.y));
                angle += 360 * Math.round((was - angle) / 360);
                float moved = angle - was;
                if (upperEnd) {
                    upper = Math.max(lower, Math.min(180, angle));
                    if (!oneSide) {
                        lower = Math.max(-180, Math.min(upper, lower - moved));
                    }
                } else {
                    lower = Math.min(upper, Math.max(-180, angle));
                    if (!oneSide) {
                        upper = Math.min(180, Math.max(lower, upper - moved));
                    }
                }
                profile.lowerTwistLimit = lower;
                profile.upperTwistLimit = upper;
            }
        }
    }

    /** Either way the same: a swing's limit is how far from the middle, whichever dot was pulled. */
    private static float clampSwing(float degrees) {
        return Math.min(180, Math.abs(degrees));
    }
}
