package com.lowdragmc.entitystudio.runtime.entity;

import com.lowdragmc.entitystudio.runtime.prefab.nesting.NbtPatch;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabInstanceRecord;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabInstanceRecord.AddedComponent;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabInstanceRecord.AddedObject;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabInstanceRecord.Changes;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabInstanceRecord.ComponentKey;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabInstanceRecord.Modification;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabUtility;
import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * What one mount changes of its prefab: a prefab put in a scene and given values, components and objects of its own
 * (doc 65 §10.18, §10.19). In the form a nested prefab's changes take ({@link Changes}, doc 42), addressed by the
 * prefab's own ids — a mount's tree keeps them — and its tree is placed from them the way a nested prefab is.
 *
 * <p>A part the scene added is kept whole, as it is: a component in its envelope, an object as saved, with what is on
 * and under it. A value set on one is set there, not told apart from a prefab that has no such part.
 */
public final class MountOverrides {

    public static final MountOverrides NONE = new MountOverrides(Changes.NONE, 0);

    /** What a mount's tree is placed under: nothing, so its objects keep the prefab's ids. */
    private static final UUID SAME_IDS = new UUID(0L, 0L);

    private static final String REVISION_KEY = "revision";

    public static final Codec<MountOverrides> CODEC =
            CompoundTag.CODEC.xmap(MountOverrides::read, MountOverrides::write);

    /** With the {@link #revision()}, which a save has no use for and the wire has. */
    public static final StreamCodec<ByteBuf, MountOverrides> STREAM_CODEC =
            ByteBufCodecs.COMPOUND_TAG.map(MountOverrides::read, overrides -> {
                CompoundTag tag = overrides.write();
                if (overrides.revision != 0) {
                    tag.putInt(REVISION_KEY, overrides.revision);
                }
                return tag;
            });

    private final Changes changes;

    /** See {@link #revision()}. */
    private final int revision;

    private MountOverrides(Changes changes, int revision) {
        this.changes = changes;
        this.revision = revision;
    }

    public static MountOverrides read(CompoundTag tag) {
        Changes changes = Changes.read(tag);
        int revision = tag.getInt(REVISION_KEY);
        return changes.isEmpty() && revision == 0 ? NONE : new MountOverrides(changes, revision);
    }

    public CompoundTag write() {
        CompoundTag tag = new CompoundTag();
        changes.write(tag);
        return tag;
    }

    /**
     * How many times this mount's changes were set from an Inspector since it was loaded — not what they are (not
     * saved, not compared). A client's tree takes a change the moment its Inspector makes it, then the server says each
     * one back, a tick or two behind a drag: one older than the tree's is not a change to build it again for.
     */
    public int revision() {
        return revision;
    }

    /** The same changes, as the one set after {@code previous}. */
    public MountOverrides after(MountOverrides previous) {
        return new MountOverrides(changes, previous.revision + 1);
    }

    public boolean isEmpty() {
        return changes.isEmpty();
    }

    public Changes changes() {
        return changes;
    }

    public List<Modification> modified() {
        return changes.modified();
    }

    public List<UUID> removedObjects() {
        return changes.removedObjects();
    }

    public List<ComponentKey> removedComponents() {
        return changes.removedComponents();
    }

    public List<AddedComponent> addedComponents() {
        return changes.addedComponents();
    }

    public List<AddedObject> addedObjects() {
        return changes.addedObjects();
    }

    /** The record {@code prefab} placed with these is read from, as a nested occurrence is. */
    public PrefabInstanceRecord record(ResourceLocation prefab) {
        return new PrefabInstanceRecord(prefab, SAME_IDS, changes);
    }

    /** None of them, as the one set after these: Revert All. */
    public MountOverrides cleared() {
        return isEmpty() ? this : with(Changes.NONE);
    }

    // ---- values of the prefab's own parts ----

    /**
     * With what {@code touched} covers of a target — that component's data, the object's own properties when
     * {@code component} is null — as {@code live} has it, told apart from {@code source}, its prefab's. What it changed
     * anywhere else is kept as it was, though {@code live} may differ there since: a running tree's own doing, or a
     * change that found nothing to change in this version of the prefab — neither is this mount's to say.
     */
    public MountOverrides taking(
            UUID target, @Nullable UUID component, CompoundTag source, CompoundTag live, List<List<String>> touched) {
        // a list's size is the list's, as changesUnder takes it
        List<List<String>> under = new ArrayList<>(touched.size());
        for (List<String> path : touched) {
            under.add(
                    NbtPatch.isListSize(source, path) || NbtPatch.isListSize(live, path)
                            ? path.subList(0, path.size() - 1)
                            : path);
        }
        List<NbtPatch.Change> taken = PrefabUtility.changesUnder(source, live, under);
        List<Modification> next = new ArrayList<>(modified().size() + taken.size());
        for (Modification modification : modified()) {
            if (!isOf(modification, target, component)
                    || !isUnderAny(modification.change().path(), under)) {
                next.add(modification);
            }
        }
        for (NbtPatch.Change change : taken) {
            next.add(new Modification(target, component, change));
        }
        return withModified(next);
    }

    /** Without what changes {@code path} of that target — at, under or above it, what {@link #isOverridden} finds. */
    public MountOverrides without(UUID target, @Nullable UUID component, List<String> path) {
        List<Modification> next = new ArrayList<>(modified().size());
        for (Modification modification : modified()) {
            if (!isOf(modification, target, component)
                    || !meets(modification.change().path(), path)) {
                next.add(modification);
            }
        }
        return next.size() == modified().size() ? this : withModified(next);
    }

    /** Whether anything at, under or above {@code path} of that target is changed; an empty path matches any. */
    public boolean isOverridden(UUID target, @Nullable UUID component, List<String> path) {
        for (Modification modification : modified()) {
            if (isOf(modification, target, component)
                    && meets(modification.change().path(), path)) {
                return true;
            }
        }
        return false;
    }

    // ---- parts the scene added ----

    /** Whether {@code object} is one the scene added, or under one. */
    public boolean isAddedObject(UUID object) {
        for (AddedObject added : addedObjects()) {
            if (find(added.object(), object) != null) {
                return true;
            }
        }
        return false;
    }

    /** Whether {@code object}'s {@code component} is one the scene added, on its own or with an object it added. */
    public boolean isAddedComponent(UUID object, UUID component) {
        if (addedComponent(object, component) >= 0) {
            return true;
        }
        for (AddedObject added : addedObjects()) {
            CompoundTag entry = find(added.object(), object);
            if (entry != null) {
                return indexOf(entry.getList("components", Tag.TAG_COMPOUND), component) >= 0;
            }
        }
        return false;
    }

    /**
     * With what {@code touched} covers of an added part — that component's data, the object's own properties when
     * {@code component} is null — as {@code live} has it; the rest of it as it was kept. Unchanged when it is no part
     * the scene added.
     */
    public MountOverrides editingAdded(
            UUID object, @Nullable UUID component, CompoundTag live, List<List<String>> touched) {
        if (component != null) {
            int at = addedComponent(object, component);
            if (at >= 0) {
                AddedComponent added = addedComponents().get(at);
                CompoundTag envelope = added.component().copy();
                envelope.put("data", patched(envelope.getCompound("data"), live, touched));
                List<AddedComponent> next = new ArrayList<>(addedComponents());
                next.set(at, new AddedComponent(added.target(), added.after(), envelope));
                return withAddedComponents(next);
            }
        }
        InAdded in = inAdded(object);
        if (in == null) {
            return this;
        }
        if (component == null) {
            replaceContents(in.entry(), patched(in.entry(), live, touched));
        } else {
            ListTag components = in.entry().getList("components", Tag.TAG_COMPOUND);
            int at = indexOf(components, component);
            if (at < 0) {
                return this;
            }
            CompoundTag envelope = components.getCompound(at);
            envelope.put("data", patched(envelope.getCompound("data"), live, touched));
        }
        return withAddedObject(in);
    }

    /**
     * Whether {@code other} adds and takes off the same parts, whatever values either sets: the same components on
     * the same objects, so the same state slots ({@code MountStates}).
     */
    public boolean sameParts(MountOverrides other) {
        if (!removedObjects().equals(other.removedObjects())
                || !removedComponents().equals(other.removedComponents())
                || addedComponents().size() != other.addedComponents().size()
                || addedObjects().size() != other.addedObjects().size()) {
            return false;
        }
        for (int i = 0; i < addedComponents().size(); i++) {
            AddedComponent mine = addedComponents().get(i);
            AddedComponent theirs = other.addedComponents().get(i);
            if (!mine.target().equals(theirs.target())
                    || !Objects.equals(mine.after(), theirs.after())
                    || !partOf(mine.component()).equals(partOf(theirs.component()))) {
                return false;
            }
        }
        for (int i = 0; i < addedObjects().size(); i++) {
            AddedObject mine = addedObjects().get(i);
            AddedObject theirs = other.addedObjects().get(i);
            if (!mine.target().equals(theirs.target())
                    || !Objects.equals(mine.after(), theirs.after())
                    || !shapeOf(mine.object()).equals(shapeOf(theirs.object()))) {
                return false;
            }
        }
        return true;
    }

    /** A component as a part: its id and kind, not its values. */
    private static List<String> partOf(CompoundTag envelope) {
        return List.of(envelope.getString("id"), envelope.getString("type"));
    }

    /** A saved object as parts: its id, its components', its children's, not their values. */
    private static List<Object> shapeOf(CompoundTag object) {
        List<Object> shape = new ArrayList<>();
        shape.add(object.getString("uuid"));
        shape.add(object.getString(PrefabInstanceRecord.PREFAB_KEY));
        ListTag components = object.getList("components", Tag.TAG_COMPOUND);
        for (int i = 0; i < components.size(); i++) {
            shape.add(partOf(components.getCompound(i)));
        }
        ListTag children = object.getList("children", Tag.TAG_COMPOUND);
        for (int i = 0; i < children.size(); i++) {
            shape.add(shapeOf(children.getCompound(i)));
        }
        return shape;
    }

    /**
     * Without the component the scene added to {@code object}, on its own or with an object it added; unchanged when
     * there is no such one — the overrides list's Revert, which takes off nothing of the prefab's.
     */
    public MountOverrides withoutAddedComponent(UUID object, UUID component) {
        return isAddedComponent(object, component) ? removingComponent(object, component) : this;
    }

    /** Without the object the scene added, or one under it; unchanged when there is no such one. */
    public MountOverrides withoutAddedObject(UUID object) {
        return isAddedObject(object) ? removingObject(object, Set.of()) : this;
    }

    /** {@code envelope} put on {@code object}, right after its component {@code after} — first when null. */
    public MountOverrides addingComponent(UUID object, @Nullable UUID after, CompoundTag envelope) {
        InAdded in = inAdded(object);
        if (in != null) {
            ListTag components = in.entry().getList("components", Tag.TAG_COMPOUND);
            components.add(insertionIndex(components, after), envelope.copy());
            in.entry().put("components", components);
            return withAddedObject(in);
        }
        List<AddedComponent> next = new ArrayList<>(addedComponents());
        next.add(new AddedComponent(object, after, envelope.copy()));
        return withAddedComponents(next);
    }

    /**
     * {@code object}'s {@code component} taken off: one the scene added is no longer there to keep; one of the prefab's
     * is kept as removed, and what was changed of it goes with it.
     */
    public MountOverrides removingComponent(UUID object, UUID component) {
        int at = addedComponent(object, component);
        if (at >= 0) {
            List<AddedComponent> next = new ArrayList<>(addedComponents());
            next.remove(at);
            return withAddedComponents(next);
        }
        InAdded in = inAdded(object);
        if (in != null) {
            ListTag components = in.entry().getList("components", Tag.TAG_COMPOUND);
            int index = indexOf(components, component);
            if (index < 0) {
                return this;
            }
            components.remove(index);
            return withAddedObject(in);
        }
        ComponentKey key = new ComponentKey(object, component);
        if (removedComponents().contains(key)) {
            return this;
        }
        List<ComponentKey> removed = new ArrayList<>(removedComponents());
        removed.add(key);
        return with(new Changes(
                dropped(modified(), modification -> isOf(modification, object, component)),
                removedObjects(),
                removed,
                addedComponents(),
                addedObjects()));
    }

    /** The prefab's component {@code component} of {@code object} back, as the prefab has it. */
    public MountOverrides restoringComponent(UUID object, UUID component) {
        ComponentKey key = new ComponentKey(object, component);
        if (!removedComponents().contains(key)) {
            return this;
        }
        List<ComponentKey> removed = new ArrayList<>(removedComponents());
        removed.remove(key);
        return with(new Changes(modified(), removedObjects(), removed, addedComponents(), addedObjects()));
    }

    /** {@code saved} put under {@code parent}, right after its child {@code after} — first when null. */
    public MountOverrides addingObject(UUID parent, @Nullable UUID after, CompoundTag saved) {
        InAdded in = inAdded(parent);
        if (in != null) {
            ListTag children = in.entry().getList("children", Tag.TAG_COMPOUND);
            children.add(insertionIndex(children, after), saved.copy());
            in.entry().put("children", children);
            return withAddedObject(in);
        }
        List<AddedObject> next = new ArrayList<>(addedObjects());
        next.add(new AddedObject(parent, after, saved.copy()));
        return withAddedObjects(next);
    }

    /**
     * {@code object} taken out, with what is under it: one the scene added, or under one, is no longer there to keep;
     * one of the prefab's is kept as removed, and everything changed of it and under it goes with it.
     *
     * @param prefabSubtree {@code object} and the prefab's objects under it, when it is one of the prefab's
     */
    public MountOverrides removingObject(UUID object, Set<UUID> prefabSubtree) {
        for (int i = 0; i < addedObjects().size(); i++) {
            AddedObject added = addedObjects().get(i);
            if (object.equals(uuidOf(added.object()))) {
                List<AddedObject> next = new ArrayList<>(addedObjects());
                next.remove(i);
                return withAddedObjects(next);
            }
            CompoundTag top = added.object().copy();
            if (removeChild(top, object)) {
                List<AddedObject> next = new ArrayList<>(addedObjects());
                next.set(i, new AddedObject(added.target(), added.after(), top));
                return withAddedObjects(next);
            }
        }
        if (removedObjects().contains(object)) {
            return this;
        }
        List<UUID> removed = new ArrayList<>(dropped(removedObjects(), prefabSubtree::contains));
        removed.add(object);
        return with(new Changes(
                dropped(modified(), modification -> prefabSubtree.contains(modification.target())),
                removed,
                dropped(removedComponents(), key -> prefabSubtree.contains(key.target())),
                dropped(addedComponents(), added -> prefabSubtree.contains(added.target())),
                dropped(addedObjects(), added -> prefabSubtree.contains(added.target()))));
    }

    /** The prefab's object {@code object} back, as the prefab has it. */
    public MountOverrides restoringObject(UUID object) {
        if (!removedObjects().contains(object)) {
            return this;
        }
        List<UUID> removed = new ArrayList<>(removedObjects());
        removed.remove(object);
        return with(new Changes(modified(), removed, removedComponents(), addedComponents(), addedObjects()));
    }

    // ---- the parts ----

    /** An added object holding {@code object} at any depth, as a copy to change: which one, its copy, the entry in it. */
    private record InAdded(int index, CompoundTag top, CompoundTag entry) {}

    @Nullable
    private InAdded inAdded(UUID object) {
        for (int i = 0; i < addedObjects().size(); i++) {
            CompoundTag top = addedObjects().get(i).object().copy();
            CompoundTag entry = find(top, object);
            if (entry != null) {
                return new InAdded(i, top, entry);
            }
        }
        return null;
    }

    private MountOverrides withAddedObject(InAdded in) {
        AddedObject was = addedObjects().get(in.index());
        List<AddedObject> next = new ArrayList<>(addedObjects());
        next.set(in.index(), new AddedObject(was.target(), was.after(), in.top()));
        return withAddedObjects(next);
    }

    /** Where the component added to {@code object} on its own is among them; -1 when it is not. */
    private int addedComponent(UUID object, UUID component) {
        for (int i = 0; i < addedComponents().size(); i++) {
            AddedComponent added = addedComponents().get(i);
            if (added.target().equals(object) && component.equals(idOf(added.component()))) {
                return i;
            }
        }
        return -1;
    }

    /** The saved object, or one under it, whose id is {@code id}; nested records are the prefabs' they name. */
    @Nullable
    private static CompoundTag find(CompoundTag object, UUID id) {
        if (id.equals(uuidOf(object))) {
            return object;
        }
        ListTag children = object.getList("children", Tag.TAG_COMPOUND);
        for (int i = 0; i < children.size(); i++) {
            CompoundTag child = children.getCompound(i);
            if (!PrefabInstanceRecord.isRecord(child)) {
                CompoundTag found = find(child, id);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static boolean removeChild(CompoundTag object, UUID id) {
        ListTag children = object.getList("children", Tag.TAG_COMPOUND);
        for (int i = 0; i < children.size(); i++) {
            CompoundTag child = children.getCompound(i);
            if (PrefabInstanceRecord.isRecord(child)) {
                continue;
            }
            if (id.equals(uuidOf(child))) {
                children.remove(i);
                return true;
            }
            if (removeChild(child, id)) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    private static UUID uuidOf(CompoundTag object) {
        return parse(object.getString("uuid"));
    }

    @Nullable
    private static UUID idOf(CompoundTag envelope) {
        return parse(envelope.getString("id"));
    }

    @Nullable
    private static UUID parse(String id) {
        try {
            return id.isEmpty() ? null : UUID.fromString(id);
        } catch (IllegalArgumentException damaged) {
            return null;
        }
    }

    /** Where the entry with that id is in a list of envelopes or saved objects; -1 when it is not. */
    private static int indexOf(ListTag entries, UUID id) {
        for (int i = 0; i < entries.size(); i++) {
            CompoundTag entry = entries.getCompound(i);
            if (id.equals(idOf(entry)) || id.equals(uuidOf(entry))) {
                return i;
            }
        }
        return -1;
    }

    /** Right after {@code after}; first when null, last when it is not there. */
    private static int insertionIndex(ListTag entries, @Nullable UUID after) {
        if (after == null) {
            return 0;
        }
        int at = indexOf(entries, after);
        return at < 0 ? entries.size() : at + 1;
    }

    private static CompoundTag patched(CompoundTag saved, CompoundTag live, List<List<String>> touched) {
        List<NbtPatch.Change> taken = PrefabUtility.changesUnder(saved, live, touched);
        return taken.isEmpty() ? saved : NbtPatch.apply(saved, taken).tag();
    }

    private static void replaceContents(CompoundTag into, CompoundTag from) {
        if (into == from) {
            return;
        }
        for (String key : List.copyOf(into.getAllKeys())) {
            into.remove(key);
        }
        for (String key : from.getAllKeys()) {
            into.put(key, Objects.requireNonNull(from.get(key)));
        }
    }

    private static <T> List<T> dropped(List<T> entries, Predicate<T> drop) {
        List<T> kept = new ArrayList<>(entries.size());
        for (T entry : entries) {
            if (!drop.test(entry)) {
                kept.add(entry);
            }
        }
        return kept;
    }

    private MountOverrides withModified(List<Modification> next) {
        return with(new Changes(next, removedObjects(), removedComponents(), addedComponents(), addedObjects()));
    }

    private MountOverrides withAddedComponents(List<AddedComponent> next) {
        return with(new Changes(modified(), removedObjects(), removedComponents(), next, addedObjects()));
    }

    private MountOverrides withAddedObjects(List<AddedObject> next) {
        return with(new Changes(modified(), removedObjects(), removedComponents(), addedComponents(), next));
    }

    private MountOverrides with(Changes next) {
        return next.isEmpty() && revision == 0 ? NONE : new MountOverrides(next, revision);
    }

    private static boolean isOf(Modification modification, UUID target, @Nullable UUID component) {
        return modification.target().equals(target) && Objects.equals(modification.component(), component);
    }

    /** One path at, under or above the other. */
    private static boolean meets(List<String> at, List<String> path) {
        return at.size() >= path.size()
                ? at.subList(0, path.size()).equals(path)
                : path.subList(0, at.size()).equals(at);
    }

    private static boolean isUnderAny(List<String> path, List<List<String>> prefixes) {
        for (List<String> prefix : prefixes) {
            if (path.size() >= prefix.size() && path.subList(0, prefix.size()).equals(prefix)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof MountOverrides overrides && changes.equals(overrides.changes);
    }

    @Override
    public int hashCode() {
        return changes.hashCode();
    }

    @Override
    public String toString() {
        return "MountOverrides(" + modified().size() + " changed, "
                + removedObjects().size() + " objects and "
                + removedComponents().size() + " components removed, "
                + addedObjects().size() + " objects and "
                + addedComponents().size() + " components added)";
    }
}
