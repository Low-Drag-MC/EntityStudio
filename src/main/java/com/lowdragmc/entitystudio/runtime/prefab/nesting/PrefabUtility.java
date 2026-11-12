package com.lowdragmc.entitystudio.runtime.prefab.nesting;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESReferences;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Nested prefab operations on authoring trees, named after Unity's {@code PrefabUtility} (doc 42 §9).
 * Runtime trees are plain copies and carry no prefab links.
 */
public final class PrefabUtility {

    /** Unity's default overrides: an occurrence top's name, position and rotation. */
    static final Set<String> DEFAULT_OVERRIDE_KEYS = Set.of("name", "t", "r");

    private PrefabUtility() {}

    /**
     * {@code InstantiatePrefab}: a new occurrence of {@code prefab} as {@code parent}'s last child.
     *
     * @return its top, or null (nothing added) when {@code prefab} cannot be read
     */
    @Nullable
    public static ESObject instantiatePrefab(
            ESObject parent, ResourceLocation prefab, PrefabBaker.Templates templates) {
        ESObject root = new PrefabBaker(templates).place(PrefabInstanceRecord.of(prefab, UUID.randomUUID()));
        if (root != null) {
            parent.addChild(root);
        }
        return root;
    }

    /**
     * Create &gt; Prefab Variant: writes a prefab at {@code id} whose root is an unchanged occurrence of {@code base}.
     *
     * @return false, writing nothing, when {@code id} exists (even unreadable) or {@code base} cannot be read
     */
    public static boolean createVariant(ResourceLocation base, ResourceLocation id, Library library) {
        if (library.exists(id)) {
            return false;
        }
        ESObject root = new PrefabBaker(library).place(PrefabInstanceRecord.of(base, UUID.randomUUID()));
        return root != null && library.write(id, PrefabFile.toTag(root));
    }

    /**
     * {@code ConvertToPrefabInstance}: makes the plain subtree {@code plain} an occurrence of {@code prefab},
     * re-pointing every reference to its objects. {@code plain} is left detached.
     * Converting a document root breaks what other prefabs say about its objects; see {@link #dependentsNaming}.
     */
    public static ConversionResult convertToPrefabInstance(
            ESObject plain,
            ResourceLocation prefab,
            ConvertToPrefabInstanceSettings settings,
            PrefabBaker.Templates templates) {
        return PrefabConversion.convert(plain, prefab, settings, templates);
    }

    public static ConversionResult convertToPrefabInstance(
            ESObject plain, ResourceLocation prefab, PrefabBaker.Templates templates) {
        return convertToPrefabInstance(plain, prefab, ConvertToPrefabInstanceSettings.DEFAULT, templates);
    }

    /**
     * {@code ReplacePrefabAssetOfPrefabInstance}: the occurrence keeps its identity and carries its overrides
     * over as {@code settings} say; overrides with no counterpart stay unused. Refused for a tree's root.
     */
    public static ConversionResult replacePrefabAssetOfPrefabInstance(
            ESObject instanceRoot,
            ResourceLocation prefab,
            PrefabReplacingSettings settings,
            PrefabBaker.Templates templates) {
        return PrefabConversion.replace(instanceRoot, prefab, settings, templates);
    }

    public static ConversionResult replacePrefabAssetOfPrefabInstance(
            ESObject instanceRoot, ResourceLocation prefab, PrefabBaker.Templates templates) {
        return replacePrefabAssetOfPrefabInstance(instanceRoot, prefab, PrefabReplacingSettings.DEFAULT, templates);
    }

    /**
     * Unity's {@code SaveAsPrefabAssetAndConnect}: writes {@code object}'s subtree as the new prefab {@code id}
     * and makes {@code object} an occurrence of it, re-pointing every reference to its objects. The top of an
     * occurrence is saved as a variant of its prefab carrying its overrides, or with {@code original} as a
     * prefab of its own content (Unity's "Create Prefab or Variant?"); either way it is unpacked one level and
     * reconnected to the new prefab, which it matches exactly. Refused for part of an occurrence, for a tree's
     * root, and for an id already taken.
     */
    public static ConversionResult saveAsPrefabAssetAndConnect(
            ESObject object, ResourceLocation id, boolean original, Library library) {
        if (object.parent() == null) {
            return ConversionResult.refusal(
                    "'" + object.name() + "' is the root of its tree, which is a prefab already");
        }
        if (library.exists(id)) {
            return ConversionResult.refusal(id + " is taken");
        }
        PrefabLink link = object.prefabLink();
        if (link != null && !link.isRootOf(object)) {
            return ConversionResult.refusal("'" + object.name() + "' is part of a nested prefab; save its top instead");
        }
        if (link != null && !link.instance().isPlaced()) {
            return ConversionResult.refusal("'" + object.name() + "' is a nested prefab that could not be read");
        }
        Map<ESObject, PrefabLink> links = new IdentityHashMap<>();
        object.forEachInSubtree(member -> links.put(member, member.prefabLink()));
        CompoundTag file = null;
        if (link != null) {
            if (!original) {
                file = PrefabFile.toTag(object); // the occurrence as a record: a variant carrying its overrides
            }
            unpackPrefabInstance(object, false, library);
        }
        if (file == null) {
            file = PrefabFile.wrap(new PrefabWriter().writeDetached(object));
        }
        ConversionResult result = library.write(id, file)
                ? convertToPrefabInstance(
                        object,
                        id,
                        ConvertToPrefabInstanceSettings.RECONNECT.withChangeRootNameToAssetName(false),
                        library)
                : ConversionResult.refusal("could not write " + id);
        if (!result.converted()) {
            links.forEach(ESObject::setPrefabLink);
        }
        return result;
    }

    /**
     * The prefabs whose overrides or references name one of {@code prefab}'s objects in {@code gone},
     * directly or through nested occurrences — what would break if those ids changed.
     */
    public static List<ResourceLocation> dependentsNaming(ResourceLocation prefab, Set<UUID> gone, Library library) {
        Map<ResourceLocation, CompoundTag> files = new LinkedHashMap<>();
        Map<ResourceLocation, List<PrefabInstanceRecord>> records = new HashMap<>();
        for (ResourceLocation id : library.list()) {
            CompoundTag file = id.equals(prefab) ? null : library.read(id);
            if (file != null) {
                files.put(id, file);
                List<PrefabInstanceRecord> found = new ArrayList<>();
                recordsIn(file.getCompound("root"), found);
                records.put(id, found);
            }
        }
        Map<ResourceLocation, Set<UUID>> lost = new HashMap<>();
        lost.put(prefab, Set.copyOf(gone));
        List<ResourceLocation> naming = new ArrayList<>();
        files.forEach((id, file) -> {
            Set<UUID> named = new HashSet<>(lost(id, records, lost, new HashSet<>()));
            for (PrefabInstanceRecord record : records.get(id)) {
                named.addAll(lost(record.prefab(), records, lost, new HashSet<>()));
            }
            if (!named.isEmpty() && !ESReferences.mentions(file, named).isEmpty()) {
                naming.add(id);
            }
        });
        return naming;
    }

    /** The ids of {@code id}'s template that would go, each nested occurrence XOR-ing its instance in. */
    private static Set<UUID> lost(
            ResourceLocation id,
            Map<ResourceLocation, List<PrefabInstanceRecord>> records,
            Map<ResourceLocation, Set<UUID>> lost,
            Set<ResourceLocation> visiting) {
        Set<UUID> known = lost.get(id);
        if (known != null) {
            return known;
        }
        if (!visiting.add(id)) {
            return Set.of(); // cyclic: never placed
        }
        Set<UUID> out = new HashSet<>();
        for (PrefabInstanceRecord record : records.getOrDefault(id, List.of())) {
            for (UUID inner : lost(record.prefab(), records, lost, visiting)) {
                out.add(PrefabBaker.xor(record.instance(), inner));
            }
        }
        visiting.remove(id);
        lost.put(id, out);
        return out;
    }

    /** Every record under a saved entry, including those inside records' added objects. */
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

    public static boolean isPartOfPrefabInstance(ESObject object) {
        return object.prefabLink() != null;
    }

    /** {@code GetOutermostPrefabInstanceRoot}. */
    @Nullable
    public static ESObject outermostInstanceRoot(ESObject object) {
        PrefabLink link = object.prefabLink();
        return link == null ? null : link.instance().root();
    }

    @Nullable
    public static PrefabInstanceHandle instanceOf(ESObject object) {
        PrefabLink link = object.prefabLink();
        return link == null ? null : link.instance();
    }

    /** {@code GetCorrespondingObjectFromSource}, as the source id: templates are not handed out. */
    @Nullable
    public static UUID correspondingSource(ESObject object) {
        PrefabLink link = object.prefabLink();
        return link == null ? null : link.source();
    }

    public static boolean isOutermostInstanceRoot(ESObject object) {
        PrefabLink link = object.prefabLink();
        return link != null && link.isRootOf(object);
    }

    /**
     * <b>The prefab a live object is the root of a nested copy of</b> — what {@link #isOutermostInstanceRoot}
     * answers in the editor, for a tree in the world.
     *
     * <p>⚠️ A runtime tree cannot answer it itself: instantiating copies the tree and drops the links
     * ({@link PrefabLink}). Its template still has them — baked with links, and instantiated with the
     * same ids — so the object is looked up there, by uuid.
     *
     * @return the nested prefab, or null when the object roots none, or its tree has no template
     */
    @Nullable
    public static ResourceLocation nestedPrefabOf(ESObject object) {
        var tree = object.tree();
        if (tree == null || tree.prefabRef() == null || object.parent() == null) {
            return null;
        }
        ESObject template = tree.assets()
                .get(
                        com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds.PREFAB,
                        tree.prefabRef().toString());
        ESObject inTemplate = template == null ? null : template.findByUuid(object.uuid());
        PrefabLink link = inTemplate == null ? null : inTemplate.prefabLink();
        return link != null && link.isRootOf(inTemplate) ? link.instance().prefab() : null;
    }

    /**
     * The prefabs an override of {@code object} can be applied to, outermost first. An added object
     * applies where it hangs, so it gets its parent's.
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

    /**
     * The prefabs the removal of source object {@code source} can be applied to, outermost first —
     * its levels are those of the template object, not of whatever object is at hand.
     */
    public static List<ResourceLocation> applyTargetsOfRemoved(ESObject anyObject, UUID source) {
        Occurrence occurrence = Occurrence.of(anyObject);
        ESObject removed = occurrence == null ? null : occurrence.template.findByUuid(source);
        if (removed == null) {
            return List.of();
        }
        List<ResourceLocation> out = new ArrayList<>();
        out.add(occurrence.handle.prefab());
        PrefabLink templateLink = removed.prefabLink();
        if (templateLink != null) {
            for (PrefabLink.Step step : stepsOfTemplate(templateLink)) {
                out.add(step.prefab());
            }
        }
        return out;
    }

    // ---- revert ----

    /**
     * {@code RevertPropertyOverride} under {@code path} of {@code component}, or of the object's own
     * properties when null. An empty path is everything.
     *
     * @return whether anything differed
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
        ESComponent sourceComponent = source.componentById(component.id());
        if (sourceComponent == null || component.owner() != object) {
            return false; // added by the occurrence: nothing to go back to
        }
        CompoundTag reverted = revertUnder(component.serialize(), occurrence.pristine(sourceComponent), List.of(path));
        if (reverted == null) {
            return false;
        }
        component.deserialize(reverted);
        return true;
    }

    /**
     * {@code RevertObjectOverride}: own properties and source components' data. Added/removed components
     * and the top's default overrides are left alone.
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
            ESComponent sourceComponent = source.componentById(component.id());
            if (sourceComponent == null) {
                continue;
            }
            CompoundTag data =
                    revertUnder(component.serialize(), occurrence.pristine(sourceComponent), List.of(List.of()));
            if (data != null) {
                component.deserialize(data);
                changed = true;
            }
        }
        return changed;
    }

    /** {@code RevertAddedComponent}. */
    public static boolean revertAddedComponent(ESComponent component) {
        ESObject owner = component.owner();
        Occurrence occurrence = owner == null ? null : Occurrence.of(owner);
        ESObject source = occurrence == null ? null : occurrence.sourceOf(owner);
        if (source == null || source.componentById(component.id()) != null) {
            return false;
        }
        owner.removeComponent(component);
        return true;
    }

    /**
     * {@code RevertRemovedComponent}, at the source's position among the others.
     *
     * @return the restored component, or null when the source has none or it is already there
     */
    @Nullable
    public static ESComponent revertRemovedComponent(ESObject object, UUID componentId) {
        Occurrence occurrence = Occurrence.of(object);
        ESObject source = occurrence == null ? null : occurrence.sourceOf(object);
        ESComponent sourceComponent = source == null ? null : source.componentById(componentId);
        if (sourceComponent == null || object.componentById(componentId) != null) {
            return null;
        }
        CompoundTag envelope = ESObject.writeComponent(sourceComponent);
        envelope.put("data", occurrence.pristine(sourceComponent));
        ESComponent restored = ESObject.readComponent(envelope, object.uuid(), 0);
        object.addComponent(restored);
        if (restored.owner() != object) {
            return null; // refused: the object has one of that kind by now
        }
        List<ESComponent> sourceComponents = source.components();
        int index = 0;
        for (int i = sourceComponents.indexOf(sourceComponent) - 1; i >= 0; i--) {
            ESComponent before = object.componentById(sourceComponents.get(i).id());
            if (before != null) {
                index = object.components().indexOf(before) + 1;
                break;
            }
        }
        object.setComponentIndex(restored, index);
        return restored;
    }

    /** {@code RevertAddedGameObject}. */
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
     * {@code RevertRemovedGameObject}: puts back the object whose source id is {@code source}, at its
     * source position. Its parent must be present.
     *
     * @param anyObject any object of the occurrence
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
     * {@code RevertPrefabInstance}: places the occurrence again with the same ids, keeping only the
     * default overrides.
     *
     * @return the new top in the old one's place; for a tree's root, detached for the caller to swap in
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
        PrefabInstanceRecord reverted = new PrefabInstanceRecord(
                occurrence.handle.prefab(),
                occurrence.handle.instance(),
                defaults,
                List.of(),
                List.of(),
                List.of(),
                List.of());
        ResourceLocation prefab = occurrence.handle.prefab();
        return replace(occurrence.handle, reverted, id -> id.equals(prefab) ? occurrence.template : null);
    }

    /** {@code RemoveUnusedOverrides}, logging what it forgets as Unity does. */
    public static boolean removeUnusedOverrides(ESObject instanceRoot) {
        PrefabLink link = instanceRoot.prefabLink();
        if (link == null || !link.isRootOf(instanceRoot) || !link.instance().hasUnused()) {
            return false;
        }
        PrefabInstanceHandle handle = link.instance();
        PrefabInstanceHandle.Unused unused = handle.unused();
        EntityStudio.LOGGER.info(
                "[es] removed unused overrides of '{}' ({}): {} value(s), {} removed object(s), "
                        + "{} removed component(s), {} added component(s), {} added object(s)",
                instanceRoot.name(),
                handle.prefab(),
                unused.modified().size(),
                unused.removedObjects().size(),
                unused.removedComponents().size(),
                unused.addedComponents().size(),
                unused.addedObjects().size());
        handle.clearUnused();
        return true;
    }

    // ---- apply ----

    /** Where prefabs are read from and, for an Apply, written back to. */
    public interface Library extends PrefabBaker.Templates {

        /** The saved prefab, or null when missing or unreadable. */
        @Nullable
        CompoundTag read(ResourceLocation id);

        Collection<ResourceLocation> list();

        /** Whether a file exists at {@code id}, readable or not. */
        default boolean exists(ResourceLocation id) {
            return list().contains(id);
        }

        /** Saves a prefab; {@link #template} answers the new one immediately, for it and its dependents. */
        boolean write(ResourceLocation id, CompoundTag file);
    }

    /**
     * The occurrence's new top after an Apply, or why nothing was written (a refusal writes nothing).
     * {@code replaced} maps every occurrence top placed again to its replacement.
     */
    public record ApplyResult(@Nullable ESObject root, @Nullable String refused, Map<ESObject, ESObject> replaced) {

        public boolean applied() {
            return refused == null;
        }

        static ApplyResult refusal(String why) {
            return new ApplyResult(null, why, Map.of());
        }
    }

    /** {@code ApplyPropertyOverride} into the prefab at {@code level} of {@link #applyTargets}. */
    public static ApplyResult applyPropertyOverride(
            ESObject object, @Nullable ESComponent component, List<String> path, int level, Library library) {
        return apply(object, level, library, target -> target.setProperties(object, component, List.of(path)));
    }

    /** {@code ApplyObjectOverride}; the top's default overrides stay behind. */
    public static ApplyResult applyObjectOverride(ESObject object, int level, Library library) {
        return apply(object, level, library, target -> applyObject(target, object));
    }

    /** {@code ApplyAddedComponent}. */
    public static ApplyResult applyAddedComponent(ESComponent component, int level, Library library) {
        ESObject owner = component.owner();
        if (owner == null) {
            return ApplyResult.refusal("the component is on nothing");
        }
        return apply(owner, level, library, target -> target.addComponent(component));
    }

    /** {@code ApplyRemovedComponent}. */
    public static ApplyResult applyRemovedComponent(ESObject object, UUID componentId, int level, Library library) {
        return apply(object, level, library, target -> target.removeComponent(object, componentId));
    }

    /** {@code ApplyAddedGameObject}, with its subtree. */
    public static ApplyResult applyAddedGameObject(ESObject object, int level, Library library) {
        ESObject parent = object.parent();
        if (parent == null) {
            return ApplyResult.refusal("'" + object.name() + "' hangs off nothing");
        }
        return apply(parent, level, library, target -> target.addObject(object));
    }

    /** {@code ApplyRemovedGameObject} for the object whose source id is {@code source}. */
    public static ApplyResult applyRemovedGameObject(ESObject anyObject, UUID source, int level, Library library) {
        Occurrence occurrence = Occurrence.of(anyObject);
        ESObject removed = occurrence == null ? null : occurrence.template.findByUuid(source);
        if (removed == null) {
            return ApplyResult.refusal("the occurrence's source has no such object");
        }
        // a removed object's levels are those of its template object
        PrefabLink templateLink = removed.prefabLink();
        List<PrefabLink.Step> steps = templateLink == null ? List.of() : stepsOfTemplate(templateLink);
        return apply(occurrence, steps, level, library, target -> target.removeObject(source));
    }

    /** {@code ApplyPrefabInstance} (Apply All); default and unused overrides stay behind. */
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
            // removals first: an added component replacing a removed one of the same kind is refused otherwise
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

    /** Own properties and source components' data of one object, minus the target root's default overrides. */
    private static boolean applyObject(ApplyTarget target, ESObject object) {
        ESObject source = target.occurrence.sourceOf(object);
        List<List<String>> own = new ArrayList<>();
        if (target.counterpart(object) == target.root && source != null) {
            // keys of either side: a dropped key is a change too
            Set<String> keys = new TreeSet<>(object.ownProperties().getAllKeys());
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
            if (source != null && source.componentById(component.id()) != null) {
                ok &= target.setProperties(object, component, List.of(List.of()));
            }
        }
        return ok;
    }

    private static ApplyResult apply(ESObject object, int level, Library library, Predicate<ApplyTarget> change) {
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

    private static ApplyResult apply(
            Occurrence occurrence,
            List<PrefabLink.Step> steps,
            int level,
            Library library,
            Predicate<ApplyTarget> change) {
        ApplyTarget target = ApplyTarget.open(occurrence, steps, level, library);
        if (target == null) {
            return ApplyResult.refusal("there is no prefab at that level, or it could not be read");
        }
        // taken before writing: it compares against the template the occurrence still holds
        PrefabInstanceRecord changes = PrefabWriter.recordOf(occurrence.handle);
        if (!change.test(target) || !target.save()) {
            String why = target.refused();
            return ApplyResult.refusal(why != null ? why : "nothing could be applied");
        }
        ESObject document = occurrence.root;
        while (document.parent() != null) {
            document = document.parent();
        }
        ResourceLocation prefab = occurrence.handle.prefab();
        ESObject now = library.template(prefab);
        ESObject placed = now == null
                ? null
                : replace(
                        occurrence.handle,
                        target.withoutApplied(changes),
                        id -> id.equals(prefab) ? now : library.template(id));
        Map<ESObject, ESObject> replaced = new LinkedHashMap<>();
        if (placed != null) {
            replaced.put(occurrence.root, placed);
        }
        // every other occurrence of what changed; for a variant's root the document is the one just placed
        replaced.putAll(refreshInstances(document == occurrence.root && placed != null ? placed : document, library));
        return new ApplyResult(placed != null ? placed : occurrence.root, null, Collections.unmodifiableMap(replaced));
    }

    /** A template object's steps as seen from the occurrence placing that template. */
    private static List<PrefabLink.Step> stepsOfTemplate(PrefabLink templateLink) {
        List<PrefabLink.Step> steps = new ArrayList<>(templateLink.inner().size() + 1);
        steps.add(new PrefabLink.Step(
                templateLink.instance().prefab(), templateLink.instance().instance(), templateLink.source()));
        steps.addAll(templateLink.inner());
        return steps;
    }

    // ---- duplicating ----

    /**
     * Unity's Duplicate, detached: own objects get new ids, occurrences wholly inside become new
     * occurrences keeping their overrides, and inner references follow the copy. A nested prefab's
     * non-top object copies as a plain object.
     */
    public static ESObject duplicate(ESObject object, PrefabBaker.Templates templates) {
        Map<PrefabInstanceHandle, UUID> instances = new IdentityHashMap<>();
        object.forEachInSubtree(member -> {
            PrefabLink link = member.prefabLink();
            if (link != null && link.isRootOf(member)) {
                instances.put(link.instance(), UUID.randomUUID());
            }
        });
        Map<UUID, UUID> ids = new HashMap<>();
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
     * {@code UnpackPrefabInstance}, keeping ids. Inner prefabs become occurrences of this tree (keeping
     * their overrides) unless {@code completely}.
     *
     * @return whether {@code instanceRoot} was an occurrence's top
     */
    public static boolean unpackPrefabInstance(
            ESObject instanceRoot, boolean completely, PrefabBaker.Templates templates) {
        PrefabLink rootLink = instanceRoot.prefabLink();
        if (rootLink == null || !rootLink.isRootOf(instanceRoot)) {
            return false;
        }
        PrefabInstanceHandle outer = rootLink.instance();
        Map<List<Object>, PrefabInstanceHandle> inner = new LinkedHashMap<>();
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
                PrefabInstanceHandle made = new PrefabInstanceHandle(
                        step.prefab(), PrefabBaker.xor(outer.instance(), step.instance()), null, null);
                // compared against what it was placed from, as any occurrence is, keeping what it could not apply
                PrefabInstanceHandle placedFrom = innerHandle(outer, step);
                ESObject template = placedFrom != null && placedFrom.template() != null
                        ? placedFrom.template()
                        : templates.template(step.prefab());
                if (template != null) {
                    made.setTemplate(template);
                }
                if (placedFrom != null) {
                    made.restoreUnused(placedFrom.unused());
                }
                return made;
            });
            object.setPrefabLink(new PrefabLink(
                    handle, step.source(), link.inner().subList(1, link.inner().size())));
        }
        for (PrefabInstanceHandle handle : inner.values()) {
            for (ESObject object : members) {
                PrefabLink link = object.prefabLink();
                if (link != null
                        && link.instance() == handle
                        && (object.parent() == null
                                || object.parent().prefabLink() == null
                                || object.parent().prefabLink().instance() != handle)) {
                    handle.setRoot(object);
                    break;
                }
            }
            if (handle.template() == null) {
                EntityStudio.LOGGER.warn(
                        "[es] {} could not be read while unpacking; its objects become plain ones", handle.prefab());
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

    /** The occurrence {@code step} names inside {@code outer}'s template, or null. */
    @Nullable
    private static PrefabInstanceHandle innerHandle(PrefabInstanceHandle outer, PrefabLink.Step step) {
        ESObject template = outer.template();
        if (template == null) {
            return null;
        }
        PrefabInstanceHandle[] found = {null};
        template.forEachInSubtree(object -> {
            PrefabLink link = object.prefabLink();
            if (found[0] == null
                    && link != null
                    && link.isRootOf(object)
                    && link.instance().instance().equals(step.instance())
                    && link.instance().prefab().equals(step.prefab())) {
                found[0] = link.instance();
            }
        });
        return found[0];
    }

    /**
     * Places again every occurrence under {@code root} whose source changed, keeping its overrides (doc 42 §6.5).
     *
     * @return old top → new top for each occurrence placed again
     */
    public static Map<ESObject, ESObject> refreshInstances(ESObject root, PrefabBaker.Templates templates) {
        return refreshInstances(root, templates, handle -> false);
    }

    /** As above, skipping the occurrences {@code leave} names. */
    public static Map<ESObject, ESObject> refreshInstances(
            ESObject root, PrefabBaker.Templates templates, Predicate<PrefabInstanceHandle> leave) {
        List<PrefabInstanceHandle> handles = new ArrayList<>();
        root.forEachInSubtree(object -> {
            PrefabLink link = object.prefabLink();
            if (link != null && link.isRootOf(object)) {
                handles.add(link.instance());
            }
        });
        Map<ESObject, ESObject> replaced = new LinkedHashMap<>();
        for (PrefabInstanceHandle handle : handles) {
            ESObject top = handle.root();
            if (top == null || (top != root && !top.isDescendantOf(root))) {
                continue; // replaced along with an enclosing occurrence
            }
            if (leave.test(handle)) {
                continue;
            }
            // a stand-in is placed from its record as soon as its prefab can be read
            ESObject now = templates.template(handle.prefab());
            if (now == null || now == handle.template()) {
                continue;
            }
            ESObject placedFrom = handle.template();
            if (placedFrom != null && now.serialize().equals(placedFrom.serialize())) {
                // rebuilt to the same content: keep the live objects so nothing holding them goes stale
                handle.setTemplate(now);
                continue;
            }
            ESObject placed = replace(
                    handle,
                    PrefabWriter.recordOf(handle),
                    id -> id.equals(handle.prefab()) ? now : templates.template(id));
            if (placed != null) {
                replaced.put(top, placed);
                if (top == root) {
                    break; // a variant's root: everything under it came along
                }
            }
        }
        return replaced;
    }

    /** Places {@code record} again and puts it where {@code handle}'s occurrence is. */
    @Nullable
    private static ESObject replace(
            PrefabInstanceHandle handle, PrefabInstanceRecord record, PrefabBaker.Templates templates) {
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

    // ---- comparison ----

    /** The changes turning {@code from} into {@code to} under any of {@code prefixes}; an empty prefix is everything. */
    static List<NbtPatch.Change> changesUnder(CompoundTag from, CompoundTag to, List<List<String>> prefixes) {
        List<List<String>> unders = new ArrayList<>(prefixes.size());
        for (List<String> prefix : prefixes) {
            // a list's size is under the list itself
            unders.add(
                    NbtPatch.isListSize(from, prefix) || NbtPatch.isListSize(to, prefix)
                            ? prefix.subList(0, prefix.size() - 1)
                            : prefix);
        }
        List<NbtPatch.Change> out = new ArrayList<>();
        for (NbtPatch.Change change : NbtPatch.diff(from, to)) {
            for (List<String> under : unders) {
                if (startsWith(change.path(), under)) {
                    out.add(change);
                    break;
                }
            }
        }
        return out;
    }

    /** {@code live} with {@code prefixes} as {@code pristine} has them; null when nothing differs. */
    @Nullable
    private static CompoundTag revertUnder(CompoundTag live, CompoundTag pristine, List<List<String>> prefixes) {
        List<NbtPatch.Change> changes = changesUnder(live, pristine, prefixes);
        return changes.isEmpty() ? null : NbtPatch.apply(live, changes).tag();
    }

    private static boolean startsWith(List<String> path, List<String> prefix) {
        return path.size() >= prefix.size() && path.subList(0, prefix.size()).equals(prefix);
    }

    /**
     * Whether placing {@code prefab} in {@code document} would nest {@code document} in itself
     * ("Cyclic Prefab nesting not supported"). An unreadable prefab is not a cycle.
     */
    public static boolean wouldNest(
            ResourceLocation document, ResourceLocation prefab, PrefabBaker.Templates templates) {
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
