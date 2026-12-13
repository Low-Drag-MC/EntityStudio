package com.lowdragmc.entitystudio.gui.editor.tool.collider;

import com.lowdragmc.entitystudio.core.collision.CollisionProfiles;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorRefresh;
import com.lowdragmc.lowdraglib2.configurator.EditAction;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.CompoundTag;

/**
 * Writing what the collider generator made, as one step of the editor's history: on each object, its Solid colliders
 * taken off (when asked) and the new ones put on; and a rigid body on each target, when one was asked for and it has
 * none.
 *
 * <p>Undo and redo go by each component's saved envelope, id and all, as the Inspector's Add and Remove do: a removed
 * component has been ended for good, so the one put back is made again from what it was.
 */
final class GeneratedColliders {

    record ObjectColliders(ESObject object, List<ColliderGeneratorView.Placed> colliders) {}

    private record Taken(ESObject object, CompoundTag envelope, int index) {}

    private record Put(ESObject object, ESComponent component) {}

    private final List<ObjectColliders> objects;
    private final boolean replace;
    /** The new colliders are Buildable (doc 83). */
    private final boolean buildable;

    private final List<ESObject> bodiesOn;
    private final Runnable changed;

    /** Put on by the last execute, to take off on undo. */
    private final List<Put> put = new ArrayList<>();
    /** What they were as they were taken off by the last undo, to put on again by a redo. */
    private final List<Put> putBefore = new ArrayList<>();

    private final List<CompoundTag> putEnvelopes = new ArrayList<>();
    /** Taken off by the last execute, to put back on undo. */
    private final List<Taken> taken = new ArrayList<>();

    GeneratedColliders(
            List<ObjectColliders> objects,
            boolean replace,
            boolean buildable,
            List<ESObject> bodiesOn,
            Runnable changed) {
        this.objects = objects;
        this.replace = replace;
        this.buildable = buildable;
        this.bodiesOn = bodiesOn;
        this.changed = changed;
    }

    EditAction action() {
        return EditAction.of(this::execute, this::undo);
    }

    /** How many colliders it puts on. */
    int count() {
        int count = 0;
        for (ObjectColliders each : objects) {
            count += each.colliders().size();
        }
        return count;
    }

    private void execute() {
        taken.clear();
        if (replace) {
            for (ObjectColliders each : objects) {
                ESObject object = each.object();
                for (ESComponent component : List.copyOf(object.components())) {
                    if (component instanceof ColliderComponent collider
                            && CollisionProfiles.BLOCK_ALL.equals(collider.profile())) {
                        taken.add(new Taken(
                                object,
                                ESObject.writeComponent(component),
                                object.components().indexOf(component)));
                        object.removeComponent(component);
                    }
                }
            }
        }
        boolean again = !putEnvelopes.isEmpty();
        put.clear();
        if (again) {
            for (int i = 0; i < putEnvelopes.size(); i++) {
                ESObject object = putBefore.get(i).object();
                ESComponent made = ESObject.readComponent(putEnvelopes.get(i), object.uuid(), 0);
                object.addComponent(made);
                if (made.owner() == object) {
                    put.add(new Put(object, made));
                }
            }
        } else {
            for (ObjectColliders each : objects) {
                for (ColliderGeneratorView.Placed placed : each.colliders()) {
                    ColliderComponent collider = ColliderComponent.solid(placed.shape());
                    collider.offset().set(placed.offset());
                    collider.rotationDegrees().set(placed.rotation());
                    collider.setBuildable(buildable);
                    each.object().addComponent(collider);
                    if (collider.owner() == each.object()) {
                        put.add(new Put(each.object(), collider));
                    }
                }
            }
            for (ESObject bodyOn : bodiesOn) {
                if (bodyOn.getComponent(RigidBodyComponent.class) == null) {
                    RigidBodyComponent body = new RigidBodyComponent();
                    bodyOn.addComponent(body);
                    if (body.owner() == bodyOn) {
                        put.add(new Put(bodyOn, body));
                    }
                }
            }
        }
        refresh();
    }

    private void undo() {
        putEnvelopes.clear();
        putBefore.clear();
        for (Put each : put) {
            putEnvelopes.add(ESObject.writeComponent(each.component()));
            putBefore.add(each);
        }
        for (int i = put.size() - 1; i >= 0; i--) {
            put.get(i).object().removeComponent(put.get(i).component());
        }
        put.clear();
        for (int i = taken.size() - 1; i >= 0; i--) {
            Taken each = taken.get(i);
            ESComponent restored =
                    ESObject.readComponent(each.envelope(), each.object().uuid(), 0);
            each.object().addComponent(restored);
            each.object().setComponentIndex(restored, each.index());
        }
        taken.clear();
        refresh();
    }

    private void refresh() {
        changed.run();
        InspectorRefresh.request();
    }
}
