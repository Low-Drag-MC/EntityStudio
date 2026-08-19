package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One live instance of a prefab — what an entity <b>is</b> (design doc 17 §2, D1).
 *
 * <p>Instantiating is a deep copy: the tree carries per-instance mutable state (playheads, resolved
 * bindings, poses), while everything it references — meshes, materials, skeletons, blueprints — is
 * shared (doc 17 §6).
 *
 * <p>On top of the copied baseline it reconciles the two replicated tiers of doc 17 §3'.3:
 * {@linkplain PrefabAttachment structural attachments} and opt-in component state. Reconciliation
 * is idempotent and driven by the whole desired set, not by a stream of edits, so a client that
 * joined late or missed a packet converges on the same tree as everyone else.
 */
public final class PrefabInstance {

    private final String prefabRef;
    private final ESObject root;
    /** Attachment id -> the object this instance created for it. */
    private final Map<String, ESObject> attachments = new LinkedHashMap<>();
    private CompoundTag appliedStructure = new CompoundTag();
    private CompoundTag appliedState = new CompoundTag();

    private PrefabInstance(String prefabRef, ESObject root) {
        this.prefabRef = prefabRef;
        this.root = root;
    }

    /**
     * Instantiates the named prefab, or returns null when it does not resolve.
     *
     * @param context the host this instance runs in — {@link PrefabContext#forEntity} for an
     *                entity. It also decides which library the template is read from, which is why
     *                it is required rather than settable afterwards: a server instance and a client
     *                instance of the same prefab are not read from the same place.
     */
    @Nullable
    public static PrefabInstance create(String prefabRef, PrefabContext context) {
        ESObject root = context.assets().instantiate(prefabRef);
        if (root == null) {
            return null;
        }
        root.setContext(context);
        return new PrefabInstance(prefabRef, root);
    }

    public String prefabRef() {
        return prefabRef;
    }

    public ESObject root() {
        return root;
    }

    /** The model-space height the prefab was authored at, or 0 when the asset did not record one. */
    public float unitHeight() {
        return root.unitHeight();
    }

    /**
     * Advances every component by one tick. <b>Both sides run this.</b>
     *
     * <p>There is no frame counterpart: per-frame work belongs to the side that has frames, and its
     * walk lives there ({@code client/prefab/PrefabAnimators}).
     */
    public void updateTick() {
        root.tickSubtree();
    }

    // ---- tier 2: structural attachments ----

    /**
     * Makes the tree match {@code structure} exactly: instantiates attachments that appeared,
     * removes the ones that are gone, and leaves untouched ones alone (so equipping a second item
     * does not restart the first one's animation).
     */
    public boolean applyStructure(CompoundTag structure) {
        if (structure.equals(appliedStructure)) {
            return false;
        }
        appliedStructure = structure.copy();
        // objects appear and disappear here, and replicated state addresses objects by name — so
        // whatever was applied before has to be applied again to whatever is there now
        appliedState = new CompoundTag();
        // gone
        for (var iterator = attachments.entrySet().iterator(); iterator.hasNext(); ) {
            var entry = iterator.next();
            if (!structure.contains(entry.getKey(), Tag.TAG_COMPOUND)) {
                entry.getValue().setParent(null, false);
                iterator.remove();
            }
        }
        // appeared or changed
        for (String id : structure.getAllKeys()) {
            PrefabAttachment attachment = PrefabAttachment.deserialize(id, structure.getCompound(id));
            ESObject existing = attachments.get(id);
            if (existing != null) {
                if (matches(existing, attachment)) {
                    continue;
                }
                existing.setParent(null, false);
                attachments.remove(id);
            }
            ESObject created = instantiateAttachment(attachment);
            if (created != null) {
                attachments.put(id, created);
            }
        }
        return true;
    }

    /**
     * Whether an already-instantiated attachment still describes the desired one.
     *
     * <p>Every field {@link #instantiateAttachment} consumes has to be compared here. Comparing a
     * subset is worse than comparing nothing: the changed attachment is silently judged current, so
     * a client that watched the change keeps the old transform forever while one that joins later
     * builds the new one — the two diverge permanently, which is exactly what re-sending the whole
     * set is supposed to make impossible.
     */
    private boolean matches(ESObject object, PrefabAttachment attachment) {
        PrefabInstanceComponent component = object.getComponent(PrefabInstanceComponent.class);
        ESObject wantedParent = attachment.parent().isEmpty() ? root : root.findByName(attachment.parent());
        return component != null && component.prefabRef().equals(attachment.prefab())
                && object.parent() == wantedParent
                && object.localPosition().equals(attachment.position(), 1e-5f)
                && object.localRotation().equals(attachment.rotation(), 1e-5f)
                && object.localScale().equals(attachment.scale(), 1e-5f);
    }

    @Nullable
    private ESObject instantiateAttachment(PrefabAttachment attachment) {
        ESObject parent = attachment.parent().isEmpty() ? root : root.findByName(attachment.parent());
        if (parent == null) {
            EntityStudio.LOGGER.warn("[prefab] attachment '{}' wants to hang under '{}', which {} "
                    + "has no object called", attachment.id(), attachment.parent(), prefabRef);
            return null;
        }
        ESObject mount = new ESObject(attachment.id());
        // instance state, not asset content: the sword belongs to this entity right now, and
        // "save the prefab" must never bake one entity's equipment into everyone's
        mount.setDerived(true);
        mount.setLocalPosition(attachment.position());
        mount.setLocalRotation(attachment.rotation());
        mount.setLocalScale(attachment.scale());
        mount.addComponent(new PrefabInstanceComponent()).setPrefabRef(attachment.prefab());
        parent.addChild(mount);
        return mount;
    }

    /** The objects this instance created for replicated attachments, in insertion order. */
    public List<ESObject> attachments() {
        return new ArrayList<>(attachments.values());
    }

    // ---- tier 3: opt-in component state ----

    /**
     * Applies replicated component state: {@code objectName -> componentType -> tag}, where an
     * empty object name means the root.
     *
     * <p>Addressed by name rather than by index or uuid because those are the two things that do
     * <b>not</b> survive a prefab being re-authored, and this data outlives any one version of the
     * asset it is written against.
     */
    public void applyComponentState(CompoundTag state) {
        if (state.isEmpty() || state.equals(appliedState)) {
            return;
        }
        appliedState = state.copy();
        Map<String, ESObject> byName = new HashMap<>();
        ESObject.collectByName(root, byName);
        for (String objectName : state.getAllKeys()) {
            ESObject target = objectName.isEmpty() ? root : byName.get(objectName);
            if (target == null) {
                continue;
            }
            CompoundTag perComponent = state.getCompound(objectName);
            for (ESComponent component : target.components()) {
                if (perComponent.contains(component.type(), Tag.TAG_COMPOUND)) {
                    component.deserializeState(perComponent.getCompound(component.type()));
                }
            }
        }
    }

    /** Collects the state every opt-in component wants replicated, in the shape above. */
    public CompoundTag collectComponentState() {
        CompoundTag state = new CompoundTag();
        root.forEachInSubtree(object -> {
            CompoundTag perComponent = new CompoundTag();
            for (ESComponent component : object.components()) {
                if (!component.replicatesState()) {
                    continue;
                }
                CompoundTag tag = component.serializeState();
                if (tag != null) {
                    perComponent.put(component.type(), tag);
                }
            }
            if (!perComponent.isEmpty()) {
                state.put(object == root ? "" : object.name(), perComponent);
            }
        });
        return state;
    }
}
