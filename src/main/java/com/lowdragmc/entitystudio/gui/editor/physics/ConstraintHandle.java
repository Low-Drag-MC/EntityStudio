package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.core.physics.ConstraintEdits;
import com.lowdragmc.entitystudio.core.physics.PhysicsConstraint;
import com.lowdragmc.entitystudio.core.util.AffineInverse;
import com.lowdragmc.entitystudio.core.util.Rotations;
import com.lowdragmc.lowdraglib2.gui.ui.utils.KeyState;
import com.lowdragmc.lowdraglib2.math.ITransform;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * What the transform gizmo drags when joints are selected: their frames — UE's constraint widget (its edit mode's
 * {@code InputDelta} and {@code GetConstraintFrameForWidget}). With no key held the whole joint moves — the parent frame,
 * and the child keeping where it was against it; with Alt only the parent frame; with Shift+Alt only the child's, and the
 * gizmo sits on the child frame then. Moved and turned, never scaled (UE). Every selected joint moves by what the last one
 * did, each from where it stood when the drag began.
 */
final class ConstraintHandle implements ITransform {

    /** Which of a joint's frames a drag moves — UE's {@code ConstraintViewportManipulationFlags} */
    enum Moves {
        BOTH,
        PARENT,
        CHILD;

        /** Read off the keys held, as UE does every frame. */
        static Moves held() {
            if (KeyState.isAltDown()) {
                return KeyState.isShiftDown() ? CHILD : PARENT;
            }
            return BOTH;
        }
    }

    private final PhysicsAssetEditorState state;
    private final Function<String, Matrix4f> boneWorld;
    /** The selected joints as they were when the drag began, and what the drag moves; null between drags */
    @Nullable
    private Map<String, PhysicsConstraint> start;

    private Moves moves = Moves.BOTH;

    ConstraintHandle(PhysicsAssetEditorState state, Function<String, Matrix4f> boneWorld) {
        this.state = state;
        this.boneWorld = boneWorld;
    }

    void begin() {
        moves = Moves.held();
        start = new LinkedHashMap<>();
        for (String name : state.selectedConstraints()) {
            PhysicsConstraint constraint = state.asset().constraint(name);
            if (constraint != null) {
                start.put(name, constraint.copy());
            }
        }
    }

    void end() {
        start = null;
    }

    boolean hasTarget() {
        return primary() != null;
    }

    /** What a drag would move now: fixed while one is going, the keys held otherwise. */
    Moves moves() {
        return start != null ? moves : Moves.held();
    }

    @Nullable
    private PhysicsConstraint primary() {
        var names = state.selectedConstraints();
        for (int i = names.size() - 1; i >= 0; i--) {
            PhysicsConstraint constraint = state.asset().constraint(names.get(i));
            if (constraint != null && PhysicsConstraintDrawer.frames(constraint, boneWorld) != null) {
                return constraint;
            }
        }
        return null;
    }

    private Map<String, PhysicsConstraint> started() {
        if (start == null) {
            begin();
        }
        return start;
    }

    /** The frame the gizmo stands on: the child's when only it moves, the parent's otherwise. */
    @Nullable
    private Matrix4f shown(PhysicsConstraint constraint) {
        PhysicsConstraintDrawer.Frames frames = PhysicsConstraintDrawer.frames(constraint, boneWorld);
        return frames == null ? null : moves() == Moves.CHILD ? frames.child() : frames.parent();
    }

    // ------------------------------------------------------------------ reading: the last selected joint

    @Override
    public Vector3f position() {
        PhysicsConstraint constraint = primary();
        Matrix4f frame = constraint == null ? null : shown(constraint);
        return frame == null ? new Vector3f() : frame.getTranslation(new Vector3f());
    }

    @Override
    public Quaternionf rotation() {
        PhysicsConstraint constraint = primary();
        Matrix4f frame = constraint == null ? null : shown(constraint);
        return frame == null ? new Quaternionf() : Rotations.of(frame, new Quaternionf());
    }

    @Override
    public Vector3f localPosition() {
        PhysicsConstraint constraint = primary();
        return constraint == null
                ? new Vector3f()
                : new Vector3f(moves() == Moves.CHILD ? constraint.childPosition : constraint.parentPosition);
    }

    @Override
    public Quaternionf localRotation() {
        PhysicsConstraint constraint = primary();
        return constraint == null
                ? new Quaternionf()
                : new Quaternionf(moves() == Moves.CHILD ? constraint.childRotation : constraint.parentRotation);
    }

    /** A joint has no size: the gizmo's scale does nothing to it (UE). */
    @Override
    public Vector3f localScale() {
        return new Vector3f(1);
    }

    @Override
    public void localScale(Vector3f localScale) {}

    // ------------------------------------------------------------------ writing: every selected joint

    @Override
    public void position(Vector3f world) {
        Map<String, PhysicsConstraint> from = started();
        PhysicsConstraint primary = primary();
        PhysicsConstraint was = primary == null ? null : from.get(primary.name);
        Matrix4f frame = was == null ? null : frameOf(was, moves == Moves.CHILD);
        if (frame == null) {
            return;
        }
        Vector3f delta = new Vector3f(world).sub(frame.getTranslation(new Vector3f()));
        from.forEach((name, before) -> {
            PhysicsConstraint constraint = state.asset().constraint(name);
            if (constraint == null) {
                return;
            }
            if (moves != Moves.CHILD) {
                moveEnd(before, constraint, false, delta);
            }
            if (moves != Moves.PARENT) {
                moveEnd(before, constraint, true, delta);
            }
            ConstraintEdits.edited(constraint, before);
        });
    }

    /** Each joint turns about where the gizmo stands on it by what the last selected turned by. */
    @Override
    public void rotation(Quaternionf world) {
        Map<String, PhysicsConstraint> from = started();
        PhysicsConstraint primary = primary();
        PhysicsConstraint was = primary == null ? null : from.get(primary.name);
        Matrix4f frame = was == null ? null : frameOf(was, moves == Moves.CHILD);
        if (frame == null) {
            return;
        }
        Quaternionf delta = new Quaternionf(world)
                .mul(Rotations.of(frame, new Quaternionf()).invert())
                .normalize();
        from.forEach((name, before) -> {
            PhysicsConstraint constraint = state.asset().constraint(name);
            Matrix4f pivotFrame = frameOf(before, moves == Moves.CHILD);
            if (constraint == null || pivotFrame == null) {
                return;
            }
            Vector3f pivot = pivotFrame.getTranslation(new Vector3f());
            if (moves != Moves.CHILD) {
                turnEnd(before, constraint, false, delta, pivot);
            }
            if (moves != Moves.PARENT) {
                turnEnd(before, constraint, true, delta, pivot);
            }
            ConstraintEdits.edited(constraint, before);
        });
    }

    @Override
    public void localPosition(Vector3f local) {
        PhysicsConstraint constraint = primary();
        Matrix4f bone = constraint == null
                ? null
                : boneWorld.apply(moves() == Moves.CHILD ? constraint.childBone : constraint.parentBone);
        if (bone != null) {
            position(bone.transformPosition(new Vector3f(local)));
        }
    }

    @Override
    public void localRotation(Quaternionf local) {
        PhysicsConstraint constraint = primary();
        Matrix4f bone = constraint == null
                ? null
                : boneWorld.apply(moves() == Moves.CHILD ? constraint.childBone : constraint.parentBone);
        if (bone != null) {
            rotation(Rotations.of(bone, new Quaternionf()).mul(local));
        }
    }

    // ------------------------------------------------------------------ one end of one joint

    @Nullable
    private Matrix4f frameOf(PhysicsConstraint constraint, boolean child) {
        Matrix4f bone = boneWorld.apply(child ? constraint.childBone : constraint.parentBone);
        if (bone == null) {
            return null;
        }
        return child
                ? new Matrix4f(bone).translate(constraint.childPosition).rotate(constraint.childRotation)
                : new Matrix4f(bone).translate(constraint.parentPosition).rotate(constraint.parentRotation);
    }

    /** One end moved by {@code delta} in the scene from where it was, written back in its bone's space. */
    private void moveEnd(PhysicsConstraint before, PhysicsConstraint constraint, boolean child, Vector3f delta) {
        Matrix4f bone = boneWorld.apply(child ? constraint.childBone : constraint.parentBone);
        if (bone == null) {
            return;
        }
        Vector3f was = bone.transformPosition(new Vector3f(child ? before.childPosition : before.parentPosition));
        AffineInverse.of(bone, new Matrix4f())
                .transformPosition(was.add(delta), child ? constraint.childPosition : constraint.parentPosition);
    }

    /** One end turned by {@code delta} about {@code pivot} in the scene: its place swung round, its frame turned. */
    private void turnEnd(
            PhysicsConstraint before, PhysicsConstraint constraint, boolean child, Quaternionf delta, Vector3f pivot) {
        Matrix4f bone = boneWorld.apply(child ? constraint.childBone : constraint.parentBone);
        if (bone == null) {
            return;
        }
        Vector3f wasAt = bone.transformPosition(new Vector3f(child ? before.childPosition : before.parentPosition));
        Vector3f nowAt = delta.transform(wasAt.sub(pivot)).add(pivot);
        AffineInverse.of(bone, new Matrix4f())
                .transformPosition(nowAt, child ? constraint.childPosition : constraint.parentPosition);
        Quaternionf boneTurn = Rotations.of(bone, new Quaternionf());
        Quaternionf wasTurn = new Quaternionf(boneTurn).mul(child ? before.childRotation : before.parentRotation);
        Quaternionf nowTurn = new Quaternionf(delta).mul(wasTurn);
        (child ? constraint.childRotation : constraint.parentRotation)
                .set(boneTurn.invert().mul(nowTurn).normalize());
    }
}
