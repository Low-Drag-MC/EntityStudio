package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * <b>One occurrence of a nested prefab in a tree</b> — shared by every object it placed, and what the
 * containing prefab saves as a {@link PrefabInstanceRecord} (doc 42 §4). Unity's
 * {@code PrefabInstance} object.
 *
 * <p>It also keeps what the record said that could not be applied this time — a modification of an
 * object the source no longer has, a component added to one — so that saving writes it back
 * unchanged rather than losing it (doc 42 §5.4). And when the source itself could not be read (it is
 * missing, or contains itself) it keeps the whole record, written back exactly as it was read.
 */
public final class PrefabInstanceHandle {

    private final ResourceLocation prefab;
    private final UUID instance;
    @Nullable
    private ESObject root;
    /**
     * The source's template this occurrence was placed from — kept, because it is what the
     * occurrence has to be compared against when it is saved. The source may have been saved again
     * since (a template is replaced, never changed), and comparing against the new one would read
     * everything the source has gained as removed here and lose everything it has lost.
     */
    @Nullable
    private ESObject template;

    /** The record as it was read, for the one case where it cannot be written from the tree. */
    @Nullable
    private final PrefabInstanceRecord loaded;
    /** A record whose source could not be read, kept whole; null for an occurrence that placed. */
    @Nullable
    private final CompoundTag unreadable;

    private final List<PrefabInstanceRecord.Modification> unusedModified = new ArrayList<>();
    private final List<UUID> unusedRemovedObjects = new ArrayList<>();
    private final List<PrefabInstanceRecord.ComponentKey> unusedRemovedComponents = new ArrayList<>();
    private final List<PrefabInstanceRecord.AddedComponent> unusedAddedComponents = new ArrayList<>();
    private final List<PrefabInstanceRecord.AddedObject> unusedAddedObjects = new ArrayList<>();

    PrefabInstanceHandle(ResourceLocation prefab, UUID instance, @Nullable PrefabInstanceRecord loaded,
                         @Nullable CompoundTag unreadable) {
        this.prefab = prefab;
        this.instance = instance;
        this.loaded = loaded;
        this.unreadable = unreadable;
    }

    /** The prefab this is an occurrence of. */
    public ResourceLocation prefab() {
        return prefab;
    }

    /** This occurrence's identity: each object it placed answers to {@code instance ^ its source id}. */
    public UUID instance() {
        return instance;
    }

    /** The object the occurrence placed at the top — the one a Hierarchy shows with a prefab icon. */
    @Nullable
    public ESObject root() {
        return root;
    }

    void setRoot(ESObject root) {
        this.root = root;
    }

    /** The template this occurrence was placed from, or null for a stand-in that placed nothing. */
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

    /**
     * The saved record, when the source could not be read and so nothing could be placed from it —
     * the occurrence is a stand-in that writes this back untouched.
     */
    @Nullable
    public CompoundTag unreadable() {
        return unreadable == null ? null : unreadable.copy();
    }

    /** Whether the source prefab was there to place from. */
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

    /** Whether anything the record said could not be applied. */
    public boolean hasUnused() {
        return !unusedModified.isEmpty() || !unusedRemovedObjects.isEmpty() || !unusedRemovedComponents.isEmpty()
                || !unusedAddedComponents.isEmpty() || !unusedAddedObjects.isEmpty();
    }

    /** Forgets everything that did not apply — Unity's Remove Unused Overrides. */
    public void clearUnused() {
        unusedModified.clear();
        unusedRemovedObjects.clear();
        unusedRemovedComponents.clear();
        unusedAddedComponents.clear();
        unusedAddedObjects.clear();
    }

    /** Everything that did not apply, as it stands — what an undo of {@link #clearUnused} puts back. */
    public record Unused(List<PrefabInstanceRecord.Modification> modified, List<UUID> removedObjects,
                         List<PrefabInstanceRecord.ComponentKey> removedComponents,
                         List<PrefabInstanceRecord.AddedComponent> addedComponents,
                         List<PrefabInstanceRecord.AddedObject> addedObjects) {
    }

    public Unused unused() {
        return new Unused(unusedModified(), unusedRemovedObjects(), unusedRemovedComponents(),
                unusedAddedComponents(), unusedAddedObjects());
    }

    /** Puts back what {@link #unused()} said — replacing, not adding to, what is kept now. */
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
