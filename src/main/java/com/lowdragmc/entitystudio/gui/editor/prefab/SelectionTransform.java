package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTransform;
import com.lowdragmc.lowdraglib2.math.ITransform;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * What the transform gizmo holds while several objects are selected, as Unreal's does: it stands where the active
 * object (the last selected) stands, and what the gizmo does to it is done to every selected object, rotations and
 * scales about the active object's pivot. An object under another selected one is left to its parent, or it would move
 * twice.
 *
 * <p>Every drag is worked out from where the objects were when it began ({@link #begin}), as the gizmo works out its
 * own from where it grabbed, so a long drag does not gather rounding from frame to frame.
 */
public final class SelectionTransform implements ITransform {

    private final ESObject active;
    /**
     * The selected objects with no selected ancestor: the ones a drag moves. Asked again at each drag, since a move in
     * the Hierarchy can put one selected object under another while the selection stays as it was, and one moved both
     * by itself and by its parent would move twice.
     */
    private final Supplier<List<ESObject>> moving;

    /** Where everything was when the drag began; null between drags. */
    @Nullable
    private Start start;

    private record Start(Vector3f pivot, Quaternionf rotation, Vector3f scale, List<Placed> placed) {}

    private record Placed(ESTransform transform, Vector3f position, Quaternionf rotation, Vector3f scale) {}

    /**
     * @param active  the last selected, which the gizmo stands on
     * @param moving  the selected objects with no selected ancestor, as they are when asked
     */
    public SelectionTransform(ESObject active, Supplier<List<ESObject>> moving) {
        this.active = active;
        this.moving = moving;
    }

    public ESObject active() {
        return active;
    }

    /** The objects a drag begun now would move. */
    public List<ESObject> moving() {
        return List.copyOf(moving.get());
    }

    /**
     * A drag begins: everything it does is measured from here.
     *
     * @return the objects it moves
     */
    public List<ESObject> begin() {
        List<ESObject> objects = moving();
        ESTransform pivot = active.transform();
        List<Placed> placed = new ArrayList<>(objects.size());
        for (ESObject object : objects) {
            ESTransform transform = object.transform();
            placed.add(new Placed(
                    transform, transform.position(), transform.rotation(), new Vector3f(transform.localScale())));
        }
        start = new Start(pivot.position(), pivot.rotation(), new Vector3f(pivot.localScale()), placed);
        return objects;
    }

    /** The drag is over; the next one measures from wherever things are then. */
    public void end() {
        start = null;
    }

    private Start start() {
        if (start == null) {
            begin();
        }
        return start;
    }

    // ---- local: the active object's ----

    @Override
    public Vector3f localPosition() {
        return active.transform().localPosition();
    }

    @Override
    public Quaternionf localRotation() {
        return active.transform().localRotation();
    }

    @Override
    public Vector3f localScale() {
        return active.transform().localScale();
    }

    /** Moves everything by what setting the active object's own position to this would move it by. */
    @Override
    public void localPosition(Vector3f localPosition) {
        ESTransform pivot = active.transform();
        Vector3f was = new Vector3f(pivot.localPosition());
        pivot.localPosition(localPosition);
        Vector3f world = pivot.position();
        pivot.localPosition(was);
        position(world);
    }

    /** Turns everything by what setting the active object's own rotation to this would turn it by. */
    @Override
    public void localRotation(Quaternionf localRotation) {
        ESTransform pivot = active.transform();
        Quaternionf was = new Quaternionf(pivot.localRotation());
        pivot.localRotation(localRotation);
        Quaternionf world = pivot.rotation();
        pivot.localRotation(was);
        rotation(world);
    }

    /**
     * Scales every object by the factor this is of the active object's scale, each along its own axes, and spreads
     * their positions out from the pivot by the same factor along the active object's axes. An axis the active object
     * had at zero gives no factor and is left alone.
     */
    @Override
    public void localScale(Vector3f localScale) {
        Start from = start();
        Vector3f factor = new Vector3f(1f);
        for (int i = 0; i < 3; i++) {
            float was = from.scale().get(i);
            if (Math.abs(was) > 1.0e-6f) {
                factor.setComponent(i, localScale.get(i) / was);
            }
        }
        Quaternionf toPivot = new Quaternionf(from.rotation()).invert();
        for (Placed placed : from.placed()) {
            if (placed.transform() == active.transform()) {
                placed.transform().localScale(new Vector3f(localScale));
                continue;
            }
            placed.transform().localScale(new Vector3f(placed.scale()).mul(factor));
            Vector3f offset = new Vector3f(placed.position()).sub(from.pivot());
            toPivot.transform(offset).mul(factor);
            from.rotation().transform(offset);
            placed.transform().position(offset.add(from.pivot()));
        }
    }

    // ---- world: where the active object stands ----

    @Override
    public Vector3f position() {
        return active.transform().position();
    }

    @Override
    public Quaternionf rotation() {
        return active.transform().rotation();
    }

    @Override
    public void position(Vector3f position) {
        Start from = start();
        Vector3f delta = new Vector3f(position).sub(from.pivot());
        for (Placed placed : from.placed()) {
            placed.transform().position(new Vector3f(placed.position()).add(delta));
        }
    }

    @Override
    public void rotation(Quaternionf rotation) {
        Start from = start();
        Quaternionf delta = new Quaternionf(rotation).mul(new Quaternionf(from.rotation()).invert());
        for (Placed placed : from.placed()) {
            Vector3f offset = new Vector3f(placed.position()).sub(from.pivot());
            placed.transform().position(delta.transform(offset).add(from.pivot()));
            placed.transform().rotation(new Quaternionf(delta).mul(placed.rotation()));
        }
    }
}
