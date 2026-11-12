package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * One occurrence of a nested prefab, shared by every object it placed — Unity's {@code PrefabInstance}.
 * Keeps overrides that could not be applied (doc 42 §5.4), and for an unreadable source the whole record,
 * so saving writes them back unchanged.
 */
public final class PrefabInstanceHandle {

    private final ResourceLocation prefab;
    private final UUID instance;

    @Nullable
    private ESObject root;
    /** The template it was placed from; saving compares against this, not the library's current one. */
    @Nullable
    private ESObject template;

    @Nullable
    private final PrefabInstanceRecord loaded;
    /** The saved record of a stand-in (source unreadable); null for an occurrence that placed. */
    @Nullable
    private final CompoundTag unreadable;

    private final List<PrefabInstanceRecord.Modification> unusedModified = new ArrayList<>();
    private final List<UUID> unusedRemovedObjects = new ArrayList<>();
    private final List<PrefabInstanceRecord.ComponentKey> unusedRemovedComponents = new ArrayList<>();
    private final List<PrefabInstanceRecord.AddedComponent> unusedAddedComponents = new ArrayList<>();
    private final List<PrefabInstanceRecord.AddedObject> unusedAddedObjects = new ArrayList<>();

    PrefabInstanceHandle(
            ResourceLocation prefab,
            UUID instance,
            @Nullable PrefabInstanceRecord loaded,
            @Nullable CompoundTag unreadable) {
        this.prefab = prefab;
        this.instance = instance;
        this.loaded = loaded;
        this.unreadable = unreadable;
    }

    public ResourceLocation prefab() {
        return prefab;
    }

    /** Each placed object's id is {@code instance ^ its source id}. */
    public UUID instance() {
        return instance;
    }

    @Nullable
    public ESObject root() {
        return root;
    }

    void setRoot(ESObject root) {
        this.root = root;
    }

    /** Null for a stand-in. */
    @Nullable
    public ESObject template() {
        return template;
    }

    void setTemplate(ESObject template) {
        this.template = template;
    }

    @Nullable
    PrefabInstanceRecord loaded() {
        return loaded;
    }

    /** A stand-in's saved record, written back untouched. */
    @Nullable
    public CompoundTag unreadable() {
        return unreadable == null ? null : unreadable.copy();
    }

    public boolean isPlaced() {
        return unreadable == null;
    }

    // ---- what did not apply ----

    public List<PrefabInstanceRecord.Modification> unusedModified() {
        return List.copyOf(unusedModified);
    }

    public List<UUID> unusedRemovedObjects() {
        return List.copyOf(unusedRemovedObjects);
    }

    public List<PrefabInstanceRecord.ComponentKey> unusedRemovedComponents() {
        return List.copyOf(unusedRemovedComponents);
    }

    public List<PrefabInstanceRecord.AddedComponent> unusedAddedComponents() {
        return List.copyOf(unusedAddedComponents);
    }

    public List<PrefabInstanceRecord.AddedObject> unusedAddedObjects() {
        return List.copyOf(unusedAddedObjects);
    }

    boolean isUnused(PrefabInstanceRecord.Modification modification) {
        return unusedModified.contains(modification);
    }

    boolean isUnusedRemovedObject(UUID id) {
        return unusedRemovedObjects.contains(id);
    }

    boolean isUnused(PrefabInstanceRecord.ComponentKey removed) {
        return unusedRemovedComponents.contains(removed);
    }

    boolean isUnused(PrefabInstanceRecord.AddedComponent added) {
        return unusedAddedComponents.contains(added);
    }

    boolean isUnused(PrefabInstanceRecord.AddedObject added) {
        return unusedAddedObjects.contains(added);
    }

    public boolean hasUnused() {
        return !unusedModified.isEmpty()
                || !unusedRemovedObjects.isEmpty()
                || !unusedRemovedComponents.isEmpty()
                || !unusedAddedComponents.isEmpty()
                || !unusedAddedObjects.isEmpty();
    }

    public void clearUnused() {
        unusedModified.clear();
        unusedRemovedObjects.clear();
        unusedRemovedComponents.clear();
        unusedAddedComponents.clear();
        unusedAddedObjects.clear();
    }

    /** A snapshot of the unused overrides, for undoing {@link #clearUnused}. */
    public record Unused(
            List<PrefabInstanceRecord.Modification> modified,
            List<UUID> removedObjects,
            List<PrefabInstanceRecord.ComponentKey> removedComponents,
            List<PrefabInstanceRecord.AddedComponent> addedComponents,
            List<PrefabInstanceRecord.AddedObject> addedObjects) {}

    public Unused unused() {
        return new Unused(
                unusedModified(),
                unusedRemovedObjects(),
                unusedRemovedComponents(),
                unusedAddedComponents(),
                unusedAddedObjects());
    }

    /** Replaces the unused overrides with {@code unused}. */
    public void restoreUnused(Unused unused) {
        clearUnused();
        unusedModified.addAll(unused.modified());
        unusedRemovedObjects.addAll(unused.removedObjects());
        unusedRemovedComponents.addAll(unused.removedComponents());
        unusedAddedComponents.addAll(unused.addedComponents());
        unusedAddedObjects.addAll(unused.addedObjects());
    }

    void addUnused(PrefabInstanceRecord.Modification modification) {
        unusedModified.add(modification);
    }

    void addUnusedRemovedObject(UUID id) {
        unusedRemovedObjects.add(id);
    }

    void addUnusedRemovedComponent(PrefabInstanceRecord.ComponentKey key) {
        unusedRemovedComponents.add(key);
    }

    void addUnused(PrefabInstanceRecord.AddedComponent added) {
        unusedAddedComponents.add(added);
    }

    void addUnused(PrefabInstanceRecord.AddedObject added) {
        unusedAddedObjects.add(added);
    }

    @Override
    public String toString() {
        return "PrefabInstanceHandle(" + prefab + ", " + instance + ")";
    }
}
