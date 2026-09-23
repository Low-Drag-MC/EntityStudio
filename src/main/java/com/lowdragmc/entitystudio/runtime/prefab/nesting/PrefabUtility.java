package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESReferences;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * <b>Nested prefabs, from Java</b> — the first way in, which the editor is a caller of (doc 42 §9).
 * Named and shaped after Unity's {@code PrefabUtility}, so that what an author already knows from
 * there reads the same here.
 *
 * <p>All of this is about <b>authoring</b> trees — a prefab being built or edited. An entity's tree
 * in the world is a copy and knows nothing of where its objects came from.
 */
public final class PrefabUtility {

    /** An occurrence top's name, position and rotation: Unity's default overrides — see {@link PrefabOverrides#isDefaultOverride}. */
    static final java.util.Set<String> DEFAULT_OVERRIDE_KEYS = java.util.Set.of("name", "t", "r");

    private PrefabUtility() {
    }

    /**
     * Places a new occurrence of {@code prefab} under {@code parent} — Unity's
     * {@code PrefabUtility.InstantiatePrefab}. The occurrence gets an identity of its own, so the same
     * prefab placed twice is two sets of objects (doc 42 §2.3).
     *
     * @param templates where {@code prefab}'s baked template comes from — a side's library
     * @return the occurrence's top object, now {@code parent}'s last child; null when {@code prefab}
     *         cannot be read, in which case nothing was added
     */
    @Nullable
    public static ESObject instantiatePrefab(ESObject parent, ResourceLocation prefab, PrefabBaker.Templates templates) {
        ESObject root = new PrefabBaker(templates).place(PrefabInstanceRecord.of(prefab, UUID.randomUUID()));
        if (root != null) {
            parent.addChild(root);
        }
        return root;
    }

    /**
     * Writes a new prefab at {@code id} whose root is an occurrence of {@code base} that changes
     * nothing — Unity's Create &gt; Prefab Variant (doc 42 §8). What the variant goes on to change is
     * its own; everything else follows {@code base}.
     *
     * @return false, having written nothing, when there is a prefab at {@code id} already — even one
     *         that cannot be read — or {@code base} cannot be read
     */
    public static boolean createVariant(ResourceLocation base, ResourceLocation id, Library library) {
        if (library.exists(id)) {
            return false;
        }
        ESObject root = new PrefabBaker(library).place(PrefabInstanceRecord.of(base, UUID.randomUUID()));
        return root != null && library.write(id, PrefabFile.toTag(root));
    }

    /**
     * Makes {@code plain} — objects of a tree's own, with what is under them — an occurrence of
     * {@code prefab}: Unity's {@code ConvertToPrefabInstance} (doc 42 §8). With
     * {@link ConvertToPrefabInstanceSettings#RECONNECT} and what the tree lacks left out, how a prefab
     * that was once a copy of a model becomes a variant of it without changing.
     *
     * <p>{@code plain}'s top is the prefab's root, and its objects are found in the prefab as
     * {@code settings} says ({@link ObjectMatchMode}); components pair by kind and place among their
     * kind. What becomes of values that differ, and of what either side has that the other does not,
     * is the settings' to say. Every reference to one of {@code plain}'s objects — inside it or anywhere
     * else in the document — is re-pointed at its pair. The occurrence is put where {@code plain} was,
     * which is left whole, out of the tree.
     *
     * <p>A prefab's root converted and saved is that prefab made a variant, and every one of its
     * objects answers to a new id: what other prefabs say about them — where an occurrence of it
     * stands, first of all — no longer finds them. Unity refuses it in Prefab Mode for that reason, and
     * so does the editor; {@link #dependentsNaming} says which prefabs it would break.
     *
     * @param templates where {@code prefab} and every prefab nested in {@code plain} are read from
     */
    public static ConversionResult convertToPrefabInstance(ESObject plain, ResourceLocation prefab,
                                                           ConvertToPrefabInstanceSettings settings,
                                                           PrefabBaker.Templates templates) {
        return PrefabConversion.convert(plain, prefab, settings, templates);
    }

    /** As {@link #convertToPrefabInstance(ESObject, ResourceLocation, ConvertToPrefabInstanceSettings, PrefabBaker.Templates)}, with Unity's default settings. */
    public static ConversionResult convertToPrefabInstance(ESObject plain, ResourceLocation prefab, PrefabBaker.Templates templates) {
        return convertToPrefabInstance(plain, prefab, ConvertToPrefabInstanceSettings.DEFAULT, templates);
    }

    /**
     * Makes the occurrence {@code instanceRoot} is the top of an occurrence of {@code prefab} instead:
     * Unity's {@code ReplacePrefabAssetOfPrefabInstance} (doc 42 §8). The two prefabs' objects are
     * found in each other as {@code settings} says, and what the occurrence overrides is carried to the
     * same things in the new prefab — less what the settings clear. An override of something the new
     * prefab has nothing for stays, unused; what was added under it goes under the top. The occurrence
     * keeps its identity; references to its objects, from anywhere, follow them.
     *
     * <p>Refused for a tree's root — the prefab being edited is a variant, and what it is a variant of
     * is not replaced from inside it (Unity refuses the same). The same prefab changes nothing.
     */
    public static ConversionResult replacePrefabAssetOfPrefabInstance(ESObject instanceRoot, ResourceLocation prefab,
                                                                      PrefabReplacingSettings settings,
                                                                      PrefabBaker.Templates templates) {
        return PrefabConversion.replace(instanceRoot, prefab, settings, templates);
    }

    /** As {@link #replacePrefabAssetOfPrefabInstance(ESObject, ResourceLocation, PrefabReplacingSettings, PrefabBaker.Templates)}, with Unity's default settings. */
    public static ConversionResult replacePrefabAssetOfPrefabInstance(ESObject instanceRoot, ResourceLocation prefab,
                                                                      PrefabBaker.Templates templates) {
        return replacePrefabAssetOfPrefabInstance(instanceRoot, prefab, PrefabReplacingSettings.DEFAULT, templates);
    }

    /**
     * Whether {@code id} is a <b>model prefab</b> — what an import makes of a model, made again every
     * time the model is imported (doc 42 §8). Nothing is applied to one, since the next import would
     * take it back; a variant of it is where changes go. Unity's {@code PrefabAssetType.Model}.
     */
    public static boolean isModelPrefab(ResourceLocation id, Library library) {
        return PrefabFile.isModel(library.read(id));
    }

    /**
     * <b>The prefabs that would lose what they say about {@code prefab}'s objects</b> once the ids in
     * {@code gone} are not theirs any more — {@code prefab}'s root converted and saved (see
     * {@link #convertToPrefabInstance}), or an import writing it again with other ids. Every prefab
     * whose overrides of an occurrence of {@code prefab}, or of a prefab holding one at any depth, name
     * one of those objects — which is almost any occurrence, since where it stands is an override of
     * the root — or whose references point at one. Those overrides would wait unused, and those
     * references would point at nothing. An occurrence that changes nothing names nothing.
     *
     * @param gone the ids {@code prefab}'s objects answer to now and would not any more
     */
    public static List<ResourceLocation> dependentsNaming(ResourceLocation prefab, java.util.Set<UUID> gone, Library library) {
        Map<ResourceLocation, CompoundTag> files = new java.util.LinkedHashMap<>();
        Map<ResourceLocation, List<PrefabInstanceRecord>> records = new java.util.HashMap<>();
        for (ResourceLocation id : library.list()) {
            CompoundTag file = id.equals(prefab) ? null : library.read(id);
            if (file != null) {
                files.put(id, file);
                List<PrefabInstanceRecord> found = new ArrayList<>();
                recordsIn(file.getCompound("root"), found);
                records.put(id, found);
            }
        }
        Map<ResourceLocation, java.util.Set<UUID>> lost = new java.util.HashMap<>();
        lost.put(prefab, java.util.Set.copyOf(gone));
        List<ResourceLocation> naming = new ArrayList<>();
        files.forEach((id, file) -> {
            // what the file names: its own objects that came from one of those, and, in the records it
            // holds, the objects of the prefab each is an occurrence of
            java.util.Set<UUID> named = new java.util.HashSet<>(lost(id, records, lost, new java.util.HashSet<>()));
            for (PrefabInstanceRecord record : records.get(id)) {
                named.addAll(lost(record.prefab(), records, lost, new java.util.HashSet<>()));
            }
            if (!named.isEmpty() && !ESReferences.mentions(file, named).isEmpty()) {
                naming.add(id);
            }
        });
        return naming;
    }

    /**
     * The ids of {@code id}'s template that would go: each occurrence it holds places the objects of
     * its prefab as its instance XOR theirs, so what that prefab loses, it loses as that.
     */
    private static java.util.Set<UUID> lost(ResourceLocation id, Map<ResourceLocation, List<PrefabInstanceRecord>> records,
                                            Map<ResourceLocation, java.util.Set<UUID>> lost, java.util.Set<ResourceLocation> visiting) {
        java.util.Set<UUID> known = lost.get(id);
        if (known != null) {
            return known;
        }
        if (!visiting.add(id)) {
            return java.util.Set.of();   // contains itself: it is never placed, so nothing of it is named
        }
        java.util.Set<UUID> out = new java.util.HashSet<>();
        for (PrefabInstanceRecord record : records.getOrDefault(id, List.of())) {
            for (UUID inner : lost(record.prefab(), records, lost, visiting)) {
                out.add(PrefabBaker.xor(record.instance(), inner));
            }
        }
        visiting.remove(id);
        lost.put(id, out);
        return out;
    }

    /** Every record a saved entry holds: itself, the children of an object, and what a record adds, at any depth. */
    private static void recordsIn(CompoundTag entry, List<PrefabInstanceRecord> into) {
        if (PrefabInstanceRecord.isRecord(entry)) {
            PrefabInstanceRecord record = PrefabInstanceRecord.read(entry);
            if (record != null) {
                into.add(record);
                for (PrefabInstanceRecord.AddedObject added : record.addedObjects()) {
                    recordsIn(added.object(), into);
                }
            }
            return;
        }
        for (CompoundTag child : ESObject.childEntries(entry)) {
            recordsIn(child, into);
        }
    }

    /** Whether a nested prefab placed {@code object} — Unity's {@code IsPartOfPrefabInstance}. */
    public static boolean isPartOfPrefabInstance(ESObject object) {
        return object.prefabLink() != null;
    }

    /**
     * The top object of the outermost occurrence {@code object} belongs to, or null when it belongs
     * to none — Unity's {@code GetOutermostPrefabInstanceRoot}.
     */
    @Nullable
    public static ESObject outermostInstanceRoot(ESObject object) {
        PrefabLink link = object.prefabLink();
        return link == null ? null : link.instance().root();
    }

    /** The occurrence {@code object} belongs to, or null when it belongs to none. */
    @Nullable
    public static PrefabInstanceHandle instanceOf(ESObject object) {
        PrefabLink link = object.prefabLink();
        return link == null ? null : link.instance();
    }

    /**
     * {@code object}'s id inside the prefab it came from, or null when it came from none — Unity's
     * {@code GetCorrespondingObjectFromSource}, as an id rather than an object: the source is a
     * template, and a template is not something to hand out.
     */
    @Nullable
    public static UUID correspondingSource(ESObject object) {
        PrefabLink link = object.prefabLink();
        return link == null ? null : link.source();
    }

    /** The occurrence's top object, when {@code object} is one — the row a Hierarchy draws with a prefab icon. */
    public static boolean isOutermostInstanceRoot(ESObject object) {
        PrefabLink link = object.prefabLink();
        return link != null && link.isRootOf(object);
    }

    /**
     * The prefabs an override of {@code object} can be applied to, outermost first — what "Apply to
     * Prefab 'X'" and "Apply as Override in Prefab 'Y'" list, one entry per level (doc 42 §6.4). An
     * object the occurrence added is applied where it hangs, so it lists its parent's.
     */
    public static List<ResourceLocation> applyTargets(ESObject object) {
        ESObject at = object;
        while (at != null && at.prefabLink() == null) {
            at = at.parent();
        }
        PrefabLink link = at == null ? null : at.prefabLink();
        if (link == null || !link.instance().isPlaced()) {
            return List.of();
        }
        List<ResourceLocation> out = new ArrayList<>(link.inner().size() + 1);
        out.add(link.instance().prefab());
        for (PrefabLink.Step step : link.inner()) {
            out.add(step.prefab());
        }
        return out;
    }

    // ---- revert: back to what the source says (doc 42 §6.4) ----

    /**
     * Puts everything under {@code path} of {@code component}'s data — or, for null, of
     * {@code object}'s own properties — back the way the source has it. Unity's
     * {@code RevertPropertyOverride}. An empty path is the whole component.
     *
     * @return whether anything there differed
     */
    public static boolean revertPropertyOverride(ESObject object, @Nullable ESComponent component, List<String> path) {
        Occurrence occurrence = Occurrence.of(object);
        ESObject source = occurrence == null ? null : occurrence.sourceOf(object);
        if (source == null) {
            return false;
        }
        if (component == null) {
            CompoundTag live = object.ownProperties();
            CompoundTag reverted = revertUnder(live, source.ownProperties(), List.of(path));
            if (reverted == null) {
                return false;
            }
            object.applyOwnProperties(reverted);
            return true;
        }
        ESComponent sourceComponent = Occurrence.component(source, component.id());
        if (sourceComponent == null || component.owner() != object) {
            return false;   // one the occurrence added: there is nothing to go back to
        }
        CompoundTag reverted = revertUnder(component.serialize(), occurrence.pristine(sourceComponent), List.of(path));
        if (reverted == null) {
            return false;
        }
        component.deserialize(reverted);
        return true;
    }

    /**
     * Puts {@code object}'s own properties and its source components' data back the way the source
     * has them — Unity's {@code RevertObjectOverride}. Components added or taken off are left as they
     * are, and so, on the occurrence's top, are its name, position and rotation (default overrides).
     *
     * @return whether anything differed
     */
    public static boolean revertObjectOverride(ESObject object) {
        Occurrence occurrence = Occurrence.of(object);
        ESObject source = occurrence == null ? null : occurrence.sourceOf(object);
        if (source == null) {
            return false;
        }
        boolean changed = false;
        CompoundTag pristine = source.ownProperties();
        if (occurrence.root == object) {
            CompoundTag live = object.ownProperties();
            for (String key : DEFAULT_OVERRIDE_KEYS) {
                Tag kept = live.get(key);
                if (kept != null) {
                    pristine.put(key, kept.copy());
                }
            }
        }
        CompoundTag own = revertUnder(object.ownProperties(), pristine, List.of(List.of()));
        if (own != null) {
            object.applyOwnProperties(own);
            changed = true;
        }
        for (ESComponent component : object.components()) {
            ESComponent sourceComponent = Occurrence.component(source, component.id());
            if (sourceComponent == null) {
                continue;
            }
            CompoundTag data = revertUnder(component.serialize(), occurrence.pristine(sourceComponent), List.of(List.of()));
            if (data != null) {
                component.deserialize(data);
                changed = true;
            }
        }
        return changed;
    }

    /** Takes off a component the occurrence added — Unity's {@code RevertAddedComponent}. */
    public static boolean revertAddedComponent(ESComponent component) {
        ESObject owner = component.owner();
        Occurrence occurrence = owner == null ? null : Occurrence.of(owner);
        ESObject source = occurrence == null ? null : occurrence.sourceOf(owner);
        if (source == null || Occurrence.component(source, component.id()) != null) {
            return false;
        }
        owner.removeComponent(component);
        return true;
    }

    /**
     * Puts back a component the occurrence took off {@code object}'s source, where the source has it
     * among the others — Unity's {@code RevertRemovedComponent}.
     *
     * @return the component put back, or null when the source has no such component or it is there already
     */
    @Nullable
    public static ESComponent revertRemovedComponent(ESObject object, UUID componentId) {
        Occurrence occurrence = Occurrence.of(object);
        ESObject source = occurrence == null ? null : occurrence.sourceOf(object);
        ESComponent sourceComponent = source == null ? null : Occurrence.component(source, componentId);
        if (sourceComponent == null || Occurrence.component(object, componentId) != null) {
            return null;
        }
        CompoundTag envelope = ESObject.writeComponent(sourceComponent);
        envelope.put("data", occurrence.pristine(sourceComponent));
        ESComponent restored = ESObject.readComponent(envelope, object.uuid(), 0);
        object.addComponent(restored);
        if (restored.owner() != object) {
            return null;   // the object has one of that kind by now
        }
        List<ESComponent> sourceComponents = source.components();
        int index = 0;
        for (int i = sourceComponents.indexOf(sourceComponent) - 1; i >= 0; i--) {
            ESComponent before = Occurrence.component(object, sourceComponents.get(i).id());
            if (before != null) {
                index = object.components().indexOf(before) + 1;
                break;
            }
        }
        object.setComponentIndex(restored, index);
        return restored;
    }

    /** Takes out an object the occurrence added, with everything under it — Unity's {@code RevertAddedGameObject}. */
    public static boolean revertAddedGameObject(ESObject object) {
        ESObject parent = object.parent();
        Occurrence occurrence = parent == null ? null : Occurrence.of(parent);
        if (occurrence == null || !occurrence.isAddedTop(object)) {
            return false;
        }
        object.setParent(null, false);
        return true;
    }

    /**
     * Puts back an object the occurrence left out — {@code source} is its id in the source — where
     * the source has it — Unity's {@code RevertRemovedGameObject}. Its parent has to be there: an
     * object left out with its parent comes back with its parent.
     *
     * @param anyObject any object of the occurrence
     * @return the object put back, or null when there is nothing to put back or nowhere to put it
     */
    @Nullable
    public static ESObject revertRemovedGameObject(ESObject anyObject, UUID source) {
        Occurrence occurrence = Occurrence.of(anyObject);
        ESObject removed = occurrence == null ? null : occurrence.template.findByUuid(source);
        if (removed == null || removed.parent() == null || occurrence.liveOf(source) != null) {
            return null;
        }
        ESObject parent = occurrence.liveOf(removed.parent().uuid());
        if (parent == null) {
            return null;
        }
        PrefabInstanceHandle handle = occurrence.handle;
        ESObject restored = removed.copy(new ESObject.CopyPlan() {
            @Override
            public UUID idOf(ESObject original) {
                return occurrence.ids.get(original.uuid());
            }

            @Override
            public CompoundTag componentData(ESObject original, ESComponent component, CompoundTag data) {
                return ESReferences.remap(data, occurrence.ids);
            }

            @Override
            public void copied(ESObject original, ESObject copy) {
                copy.setPrefabLink(new PrefabLink(handle, original.uuid(), PrefabLink.deeper(original)));
            }
        });
        if (restored == null) {
            return null;
        }
        parent.addChild(restored);
        List<ESObject> siblings = removed.parent().childObjects();
        int index = 0;
        for (int i = siblings.indexOf(removed) - 1; i >= 0; i--) {
            ESObject before = occurrence.liveOf(siblings.get(i).uuid());
            if (before != null && before.parent() == parent) {
                index = before.siblingIndex() + 1;
                break;
            }
        }
        restored.setSiblingIndex(index);
        return restored;
    }

    /**
     * Puts the whole occurrence back the way its source has it — everything but its top's name,
     * position and rotation — Unity's {@code RevertPrefabInstance}. The occurrence is placed again,
     * answering to the same ids; what it could not apply is dropped with it.
     *
     * @return the occurrence's new top, in the old one's place — or, for a tree's root (a variant),
     *         out of any tree, for the caller to put where the root was; null for no occurrence
     */
    @Nullable
    public static ESObject revertPrefabInstance(ESObject instanceRoot) {
        Occurrence occurrence = Occurrence.of(instanceRoot);
        if (occurrence == null || occurrence.root != instanceRoot) {
            return null;
        }
        PrefabOverrides overrides = PrefabOverrides.of(occurrence.handle);
        List<PrefabInstanceRecord.Modification> defaults = new ArrayList<>();
        for (PrefabInstanceRecord.Modification modification : overrides.record().modified()) {
            if (overrides.isDefaultOverride(modification) && !overrides.isUnused(modification)) {
                defaults.add(modification);
            }
        }
        PrefabInstanceRecord reverted = new PrefabInstanceRecord(occurrence.handle.prefab(),
                occurrence.handle.instance(), defaults, List.of(), List.of(), List.of(), List.of());
        ResourceLocation prefab = occurrence.handle.prefab();
        return replace(occurrence.handle, reverted, id -> id.equals(prefab) ? occurrence.template : null);
    }

    /** Forgets what the occurrence could not apply — Unity's {@code RemoveUnusedOverrides}. */
    public static boolean removeUnusedOverrides(ESObject instanceRoot) {
        PrefabLink link = instanceRoot.prefabLink();
        if (link == null || !link.instance().hasUnused()) {
            return false;
        }
        link.instance().clearUnused();
        return true;
    }

    // ---- apply: into the prefab it came from (doc 42 §6.4) ----

    /** Where prefabs are read from and, for an Apply, written back to — a side's library. */
    public interface Library extends PrefabBaker.Templates {

        /** The prefab as it is saved, or null when there is none — or it cannot be read. */
        @Nullable
        CompoundTag read(ResourceLocation id);

        /** Every prefab there is — for what has to find the prefabs that hold another ({@link #dependentsNaming}). */
        java.util.Collection<ResourceLocation> list();

        /** Whether there is a prefab at {@code id}, readable or not — what must not be written over. */
        default boolean exists(ResourceLocation id) {
            return list().contains(id);
        }

        /**
         * Saves a prefab. From then on {@link #template} answers the new one — for it and for every
         * prefab that holds it — rather than once the file's time has moved, which may be a second later.
         */
        boolean write(ResourceLocation id, CompoundTag file);
    }

    /**
     * What an Apply did: the occurrence's top once it was placed again from what it was applied to,
     * or why nothing was written. Refused means refused whole — no prefab was saved.
     */
    public record ApplyResult(@Nullable ESObject root, @Nullable String refused, Map<ESObject, ESObject> replaced) {

        public boolean applied() {
            return refused == null;
        }

        static ApplyResult refusal(String why) {
            return new ApplyResult(null, why, Map.of());
        }
    }

    /**
     * Writes what is under {@code path} of {@code component}'s data — or, for null, of
     * {@code object}'s own properties — into the prefab at {@code level} ({@link #applyTargets}):
     * Unity's {@code ApplyPropertyOverride}. An empty path is the whole component.
     */
    public static ApplyResult applyPropertyOverride(ESObject object, @Nullable ESComponent component, List<String> path,
                                                    int level, Library library) {
        return apply(object, level, library, target -> target.setProperties(object, component, List.of(path)));
    }

    /**
     * Writes {@code object}'s own properties and its source components' data into the prefab at
     * {@code level} — Unity's {@code ApplyObjectOverride}. On the occurrence's top, its name, position
     * and rotation stay behind.
     */
    public static ApplyResult applyObjectOverride(ESObject object, int level, Library library) {
        return apply(object, level, library, target -> applyObject(target, object));
    }

    /** Adds a component the occurrence added to the prefab at {@code level} — Unity's {@code ApplyAddedComponent}. */
    public static ApplyResult applyAddedComponent(ESComponent component, int level, Library library) {
        ESObject owner = component.owner();
        if (owner == null) {
            return ApplyResult.refusal("the component is on nothing");
        }
        return apply(owner, level, library, target -> target.addComponent(component));
    }

    /** Takes a component the occurrence took off out of the prefab at {@code level} — Unity's {@code ApplyRemovedComponent}. */
    public static ApplyResult applyRemovedComponent(ESObject object, UUID componentId, int level, Library library) {
        return apply(object, level, library, target -> target.removeComponent(object, componentId));
    }

    /** Adds an object the occurrence added, with what is under it, to the prefab at {@code level} — Unity's {@code ApplyAddedGameObject}. */
    public static ApplyResult applyAddedGameObject(ESObject object, int level, Library library) {
        ESObject parent = object.parent();
        if (parent == null) {
            return ApplyResult.refusal("'" + object.name() + "' hangs off nothing");
        }
        return apply(parent, level, library, target -> target.addObject(object));
    }

    /** Takes an object the occurrence left out — {@code source} is its source id — out of the prefab at {@code level}. */
    public static ApplyResult applyRemovedGameObject(ESObject anyObject, UUID source, int level, Library library) {
        Occurrence occurrence = Occurrence.of(anyObject);
        ESObject removed = occurrence == null ? null : occurrence.template.findByUuid(source);
        if (removed == null) {
            return ApplyResult.refusal("the occurrence's source has no such object");
        }
        // the levels an object left out has are its template object's: what it was part of in there
        PrefabLink templateLink = removed.prefabLink();
        List<PrefabLink.Step> steps = templateLink == null ? List.of() : stepsOfTemplate(templateLink);
        return apply(occurrence, steps, level, library, target -> target.removeObject(source));
    }

    /**
     * Writes everything the occurrence changes into the prefab it is an occurrence of — Unity's
     * {@code ApplyPrefabInstance}, "Apply All". Its top's name, position and rotation stay behind,
     * and so does whatever it could not apply.
     */
    public static ApplyResult applyPrefabInstance(ESObject instanceRoot, Library library) {
        Occurrence occurrence = Occurrence.of(instanceRoot);
        if (occurrence == null || occurrence.root != instanceRoot) {
            return ApplyResult.refusal("'" + instanceRoot.name() + "' is not the top of a nested prefab");
        }
        PrefabOverrides overrides = PrefabOverrides.of(occurrence.handle);
        return apply(occurrence, List.of(), 0, library, target -> {
            boolean ok = true;
            List<ESObject> changed = new ArrayList<>();
            occurrence.root.forEachInSubtree(object -> {
                if (occurrence.sourceOf(object) != null) {
                    changed.add(object);
                }
            });
            for (ESObject object : changed) {
                ok &= applyObject(target, object);
            }
            // what was taken away goes first: a component added in place of one taken off — a blueprint
            // where the import put an animation component — is refused while the other is still there
            for (ESObject object : changed) {
                for (UUID removed : overrides.removedComponents(object)) {
                    ok &= target.removeComponent(object, removed);
                }
                for (ESComponent component : object.components()) {
                    if (overrides.isAdded(component)) {
                        ok &= target.addComponent(component);
                    }
                }
            }
            for (UUID removed : overrides.removedObjects()) {
                ok &= target.removeObject(removed);
            }
            for (ESObject added : overrides.addedObjects()) {
                ok &= target.addObject(added);
            }
            return ok;
        });
    }

    /**
     * Own properties and every source component's data of one object. On the top of the occurrence
     * the target is a prefab of — its root there — the name, position and rotation stay behind:
     * where an occurrence is put is its own business, not its prefab's.
     */
    private static boolean applyObject(ApplyTarget target, ESObject object) {
        ESObject source = target.occurrence.sourceOf(object);
        List<List<String>> own = new ArrayList<>();
        if (target.counterpart(object) == target.root && source != null) {
            // keys of either side: a key the live object dropped is a change too
            java.util.Set<String> keys = new java.util.TreeSet<>(object.ownProperties().getAllKeys());
            keys.addAll(source.ownProperties().getAllKeys());
            for (String key : keys) {
                if (!DEFAULT_OVERRIDE_KEYS.contains(key)) {
                    own.add(List.of(key));
                }
            }
        } else {
            own.add(List.of());
        }
        boolean ok = own.isEmpty() || target.setProperties(object, null, own);
        for (ESComponent component : object.components()) {
            if (source != null && Occurrence.component(source, component.id()) != null) {
                ok &= target.setProperties(object, component, List.of(List.of()));
            }
        }
        return ok;
    }

    private static ApplyResult apply(ESObject object, int level, Library library,
                                     java.util.function.Predicate<ApplyTarget> change) {
        ESObject at = object;
        while (at != null && at.prefabLink() == null) {
            at = at.parent();
        }
        PrefabLink link = at == null ? null : at.prefabLink();
        Occurrence occurrence = at == null ? null : Occurrence.of(at);
        if (link == null || occurrence == null) {
            return ApplyResult.refusal("'" + object.name() + "' is not part of a nested prefab");
        }
        return apply(occurrence, link.inner(), level, library, change);
    }

    private static ApplyResult apply(Occurrence occurrence, List<PrefabLink.Step> steps, int level, Library library,
                                     java.util.function.Predicate<ApplyTarget> change) {
        ResourceLocation targetId = level == 0 ? occurrence.handle.prefab()
                : level > 0 && level <= steps.size() ? steps.get(level - 1).prefab() : null;
        if (targetId != null && isModelPrefab(targetId, library)) {
            return ApplyResult.refusal("'" + targetId + "' is a model prefab — what an import makes of a model, "
                    + "made again every time it is imported — so nothing is applied to it; a variant of it takes changes");
        }
        ApplyTarget target = ApplyTarget.open(occurrence, steps, level, library);
        if (target == null) {
            return ApplyResult.refusal("there is no prefab at that level, or it could not be read");
        }
        // what the occurrence changes, against what it was placed from — taken before anything is
        // written, since the comparison is with the template the occurrence holds
        PrefabInstanceRecord changes = PrefabWriter.recordOf(occurrence.handle);
        if (!change.test(target) || !target.save()) {
            String why = target.refused();
            return ApplyResult.refusal(why != null ? why : "nothing could be applied");
        }
        ESObject document = occurrence.root;
        while (document.parent() != null) {
            document = document.parent();
        }
        // this occurrence placed again on its source as it is now, with what is still its own
        ResourceLocation prefab = occurrence.handle.prefab();
        ESObject now = library.template(prefab);
        ESObject placed = now == null ? null
                : replace(occurrence.handle, target.withoutApplied(changes), id -> id.equals(prefab) ? now : library.template(id));
        Map<ESObject, ESObject> replaced = new java.util.LinkedHashMap<>();
        if (placed != null) {
            replaced.put(occurrence.root, placed);
        }
        // and every other occurrence whose source that changed, as any edit to a source reaches them
        // — in the tree the document is now, which for a variant's root is the one just placed
        replaced.putAll(refreshInstances(document == occurrence.root && placed != null ? placed : document, library));
        return new ApplyResult(placed != null ? placed : occurrence.root, null, java.util.Collections.unmodifiableMap(replaced));
    }

    /** A template object's steps seen from the occurrence placing its template: its own occurrence first. */
    private static List<PrefabLink.Step> stepsOfTemplate(PrefabLink templateLink) {
        List<PrefabLink.Step> steps = new ArrayList<>(templateLink.inner().size() + 1);
        steps.add(new PrefabLink.Step(templateLink.instance().prefab(), templateLink.instance().instance(),
                templateLink.source()));
        steps.addAll(templateLink.inner());
        return steps;
    }

    // ---- duplicating ----

    /**
     * A copy of {@code object} and everything under it, attached to nothing — Unity's Duplicate, for
     * a tree with nested prefabs in it (doc 42 §6.1, §2.5). The tree's own objects get new ids; every
     * occurrence inside it becomes a new occurrence of the same prefab, answering to a new set of ids
     * and keeping everything it overrides; every reference inside the copy is re-pointed at the
     * copy's own objects, and one to anything outside it is left alone.
     *
     * <p>One of a nested prefab's own objects — not the top of its occurrence — copies as objects of
     * the tree's own: the copy is not part of that occurrence, any more than a Unity duplicate of a
     * prefab instance's child is.
     *
     * @param templates where the nested prefabs' templates come from, to place the copies from
     */
    public static ESObject duplicate(ESObject object, PrefabBaker.Templates templates) {
        // occurrences wholly inside the copy each get a new identity; everything else a new id
        Map<PrefabInstanceHandle, UUID> instances = new java.util.IdentityHashMap<>();
        object.forEachInSubtree(member -> {
            PrefabLink link = member.prefabLink();
            if (link != null && link.isRootOf(member)) {
                instances.put(link.instance(), UUID.randomUUID());
            }
        });
        Map<UUID, UUID> ids = new java.util.HashMap<>();
        instances.forEach((handle, instance) -> ids.put(handle.instance(), instance));
        object.forEachInSubtree(member -> {
            PrefabLink link = member.prefabLink();
            UUID instance = link == null ? null : instances.get(link.instance());
            ids.put(member.uuid(), instance != null ? PrefabBaker.xor(instance, link.source()) : UUID.randomUUID());
        });
        CompoundTag saved = new PrefabWriter().writeDetached(object);
        return new PrefabBaker(templates).read(ESReferences.remap(saved, ids));
    }

    // ---- unpack, refresh ----

    /**
     * Turns an occurrence into objects of the tree it is in — Unity's {@code UnpackPrefabInstance}.
     * Ids are kept. The prefabs nested inside it become occurrences of this tree's own, answering to
     * the same ids (XOR composes, doc 42 §2.3) and keeping what the unpacked one changed about them,
     * unless {@code completely}, which unpacks them too.
     *
     * @param templates where the inner prefabs' templates come from
     * @return whether {@code instanceRoot} was the top of an occurrence
     */
    public static boolean unpackPrefabInstance(ESObject instanceRoot, boolean completely, PrefabBaker.Templates templates) {
        PrefabLink rootLink = instanceRoot.prefabLink();
        if (rootLink == null || !rootLink.isRootOf(instanceRoot)) {
            return false;
        }
        PrefabInstanceHandle outer = rootLink.instance();
        Map<List<Object>, PrefabInstanceHandle> inner = new java.util.LinkedHashMap<>();
        List<ESObject> members = new ArrayList<>();
        instanceRoot.forEachInSubtree(object -> {
            PrefabLink link = object.prefabLink();
            if (link != null && link.instance() == outer) {
                members.add(object);
            }
        });
        for (ESObject object : members) {
            PrefabLink link = object.prefabLink();
            if (completely || link.inner().isEmpty()) {
                object.setPrefabLink(null);
                continue;
            }
            PrefabLink.Step step = link.inner().getFirst();
            PrefabInstanceHandle handle = inner.computeIfAbsent(List.of(step.prefab(), step.instance()), key -> {
                PrefabInstanceHandle made = new PrefabInstanceHandle(step.prefab(),
                        PrefabBaker.xor(outer.instance(), step.instance()), null, null);
                ESObject template = templates.template(step.prefab());
                if (template != null) {
                    made.setTemplate(template);
                }
                return made;
            });
            object.setPrefabLink(new PrefabLink(handle, step.source(), link.inner().subList(1, link.inner().size())));
        }
        for (PrefabInstanceHandle handle : inner.values()) {
            for (ESObject object : members) {
                PrefabLink link = object.prefabLink();
                if (link != null && link.instance() == handle
                        && (object.parent() == null || object.parent().prefabLink() == null
                        || object.parent().prefabLink().instance() != handle)) {
                    handle.setRoot(object);
                    break;
                }
            }
            if (handle.template() == null) {
                // the inner prefab is not there any more: what it placed stays, as this tree's own
                EntityStudio.LOGGER.warn("[es] {} could not be read while unpacking; its objects become plain ones",
                        handle.prefab());
                for (ESObject object : members) {
                    PrefabLink link = object.prefabLink();
                    if (link != null && link.instance() == handle) {
                        object.setPrefabLink(null);
                    }
                }
            }
        }
        return true;
    }

    /**
     * Places again every occurrence in {@code root}'s tree whose source has changed since it was
     * placed, keeping everything it changes — how an edit to a nested prefab reaches a document that
     * holds it (doc 42 §6.5). An occurrence inside one that is placed again comes along with it.
     *
     * @return each replaced occurrence's old top → its new one, for a caller holding on to objects
     */
    public static Map<ESObject, ESObject> refreshInstances(ESObject root, PrefabBaker.Templates templates) {
        return refreshInstances(root, templates, handle -> false);
    }

    /**
     * As {@link #refreshInstances(ESObject, PrefabBaker.Templates)}, leaving as it is every occurrence
     * {@code leave} names — one an author put back as it was, by undoing its being placed again.
     */
    public static Map<ESObject, ESObject> refreshInstances(ESObject root, PrefabBaker.Templates templates,
                                                           java.util.function.Predicate<PrefabInstanceHandle> leave) {
        List<PrefabInstanceHandle> handles = new ArrayList<>();
        root.forEachInSubtree(object -> {
            PrefabLink link = object.prefabLink();
            if (link != null && link.isRootOf(object)) {
                handles.add(link.instance());
            }
        });
        Map<ESObject, ESObject> replaced = new java.util.LinkedHashMap<>();
        for (PrefabInstanceHandle handle : handles) {
            ESObject top = handle.root();
            if (top == null || !handle.isPlaced() || (top != root && !top.isDescendantOf(root))) {
                continue;   // gone with an occurrence around it that was placed again
            }
            if (leave.test(handle)) {
                continue;
            }
            ESObject now = templates.template(handle.prefab());
            if (now == null || now == handle.template()) {
                continue;
            }
            ESObject placedFrom = handle.template();
            if (placedFrom != null && now.serialize().equals(placedFrom.serialize())) {
                // built again, but to the same thing — a file written back as it was (an undone
                // Apply), or saved with nothing changed. Placing again would swap every object for an
                // identical one, and whatever held the old ones would be left holding nothing
                handle.setTemplate(now);
                continue;
            }
            ESObject placed = replace(handle, PrefabWriter.recordOf(handle), id -> id.equals(handle.prefab()) ? now : templates.template(id));
            if (placed != null) {
                replaced.put(top, placed);
                if (top == root) {
                    // a variant's root, placed again: every occurrence under it came with it, from
                    // the sources as they are now — the ones left are in the tree it replaced
                    break;
                }
            }
        }
        return replaced;
    }

    /** Places {@code record} again from {@code templates} and puts it where {@code handle}'s occurrence is. */
    @Nullable
    private static ESObject replace(PrefabInstanceHandle handle, PrefabInstanceRecord record, PrefabBaker.Templates templates) {
        ESObject old = handle.root();
        ESObject placed = new PrefabBaker(templates).place(record);
        if (old == null || placed == null) {
            return placed;
        }
        ESObject parent = old.parent();
        if (parent != null) {
            int index = old.siblingIndex();
            old.setParent(null, false);
            parent.addChild(placed);
            placed.setSiblingIndex(index);
        }
        return placed;
    }

    // ---- the one comparison both directions use ----

    /** The changes turning {@code from} into {@code to} under any of {@code prefixes}; an empty prefix is everything. */
    static List<NbtPatch.Change> changesUnder(CompoundTag from, CompoundTag to, List<List<String>> prefixes) {
        List<NbtPatch.Change> out = new ArrayList<>();
        for (NbtPatch.Change change : NbtPatch.diff(from, to)) {
            for (List<String> prefix : prefixes) {
                // a list's size is its own path segment, and what it is the size of is the list
                List<String> under = !prefix.isEmpty() && NbtPatch.SIZE.equals(prefix.getLast())
                        ? prefix.subList(0, prefix.size() - 1) : prefix;
                if (startsWith(change.path(), under)) {
                    out.add(change);
                    break;
                }
            }
        }
        return out;
    }

    /** {@code live} with what is under {@code prefixes} as {@code pristine} has it; null when nothing there differs. */
    @Nullable
    private static CompoundTag revertUnder(CompoundTag live, CompoundTag pristine, List<List<String>> prefixes) {
        List<NbtPatch.Change> changes = changesUnder(live, pristine, prefixes);
        return changes.isEmpty() ? null : NbtPatch.apply(live, changes).tag();
    }

    private static boolean startsWith(List<String> path, List<String> prefix) {
        return path.size() >= prefix.size() && path.subList(0, prefix.size()).equals(prefix);
    }

    /**
     * Whether placing {@code prefab} inside {@code document} would make {@code document} contain
     * itself — directly, or somewhere down {@code prefab}'s own nesting. Unity refuses such a drop
     * with "Cyclic Prefab nesting not supported"; the editor asks this before it places anything.
     *
     * <p>A prefab that cannot be read is not a cycle; it is simply not there.
     */
    public static boolean wouldNest(ResourceLocation document, ResourceLocation prefab, PrefabBaker.Templates templates) {
        if (document.equals(prefab)) {
            return true;
        }
        ESObject template = templates.template(prefab);
        if (template == null) {
            return false;
        }
        boolean[] found = {false};
        template.forEachInSubtree(object -> {
            PrefabLink link = object.prefabLink();
            if (link == null || found[0]) {
                return;
            }
            if (link.instance().prefab().equals(document)) {
                found[0] = true;
                return;
            }
            for (PrefabLink.Step step : link.inner()) {
                if (step.prefab().equals(document)) {
                    found[0] = true;
                    return;
                }
            }
        });
        return found[0];
    }
}
