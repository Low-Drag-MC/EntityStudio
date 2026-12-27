package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.client.fx.PhotonFxPlayerComponent;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.PrefabSession;
import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.importer.SourceModel;
import com.lowdragmc.entitystudio.gui.editor.resource.EditorAssetBridge;
import com.lowdragmc.entitystudio.runtime.asset.AssetFolders;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorRefresh;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabFile;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.ConversionResult;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.ConvertToPrefabInstanceSettings;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabBaker;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabInstanceHandle;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabLink;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabOverrides;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabOverridesOption;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabReplacingSettings;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabUtility;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabWriter;
import com.lowdragmc.lowdraglib2.configurator.EditAction;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.photon.gui.editor.FXInstanceEditing;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * The editor side of {@link PrefabUtility} (doc 42 §6): each operation on the History stack, with
 * selection, folds and eye toggles carried across. Re-placing swaps whole subtrees and undo swaps the
 * same instances back, so older History entries keep finding their objects; undoing an Apply writes
 * the file back.
 */
public final class NestedPrefabEditing {

    /** The document this edits, open in {@link #editor}. */
    private final PrefabSession session;

    private final ESEditor editor;

    public NestedPrefabEditing(PrefabSession session) {
        this.session = session;
        this.editor = session.editor;
    }

    public static PrefabUtility.Library library() {
        return EditorAssetBridge.prefabs();
    }

    // ---- overrides, for the panels ----

    /** Rows ask every frame and computing one diffs a whole occurrence, so answers are cached briefly. */
    private static final long OVERRIDES_KEPT_MS = 250;

    private final Map<PrefabInstanceHandle, PrefabOverrides> overrides = new IdentityHashMap<>();
    private long overridesAt;

    /**
     * The overrides of the occurrence {@code object} belongs to (or, if added, hangs in); null for the
     * document's own objects and stand-ins.
     */
    @Nullable
    public PrefabOverrides overridesOf(ESObject object) {
        ESObject at = object;
        while (at != null && at.prefabLink() == null) {
            at = at.parent();
        }
        if (at == null || !at.prefabLink().instance().isPlaced()) {
            return null;
        }
        long now = System.currentTimeMillis();
        if (now - overridesAt > OVERRIDES_KEPT_MS) {
            overrides.clear();
            overridesAt = now;
        }
        return overrides.computeIfAbsent(at.prefabLink().instance(), PrefabOverrides::of);
    }

    public void overridesChanged() {
        overrides.clear();
    }

    /** Forgets everything about the document that was open, so its trees are not kept alive. */
    public void reset() {
        overrides.clear();
        declined.clear();
    }

    /** Whether saving the document as {@code id} would make it contain itself. */
    public boolean wouldHoldItselfAs(ResourceLocation id) {
        PrefabUtility.Library library = library();
        ESObject root = session.root();
        if (root == null) {
            return false;
        }
        boolean[] found = {false};
        root.forEachInSubtree(object -> {
            PrefabLink link = object.prefabLink();
            if (!found[0]
                    && link != null
                    && link.isRootOf(object)
                    && PrefabUtility.wouldNest(id, link.instance().prefab(), library)) {
                found[0] = true;
            }
        });
        return found[0];
    }

    // ---- placing ----

    /** A prefab dropped on the Hierarchy; refused when it would nest the document in itself. */
    @Nullable
    public ESObject instantiate(ESObject parent, ResourceLocation prefab) {
        PrefabUtility.Library library = library();
        if (!inDocument(parent) || refusedAsCycle(prefab, library)) {
            return null;
        }
        ESObject placed = PrefabUtility.instantiatePrefab(parent, prefab, library);
        if (placed == null) {
            tell("es.prefab.nesting", Component.translatable("es.prefab.nesting.unreadable", prefab.toString()));
            return null;
        }
        int index = placed.siblingIndex();
        push("es.prefab.history.instantiate", EditAction.of(() -> attach(placed, parent, index), () -> detach(placed)));
        select(placed);
        return placed;
    }

    /** A source model dropped on the Hierarchy: its tree as plain objects, linked to nothing. */
    @Nullable
    public ESObject instantiate(ESObject parent, SourceModel source) {
        if (!inDocument(parent)) {
            return null;
        }
        ESObject built = PrefabBuilder.instantiate(parent, source, true);
        if (built == null) {
            tell("es.prefab.nesting", Component.translatable("es.hierarchy.source_empty", source.fileName()));
            return null;
        }
        // a model's rigid parts stand still within it: the import made every part that moves with a joint skinned
        // (doc 86 §4.1)
        List<MeshRendererComponent> parts = new ArrayList<>();
        plainRenderers(built, parts);
        for (MeshRendererComponent part : parts) {
            part.setStaticBatching(true);
        }
        int index = built.siblingIndex();
        push(
                "es.hierarchy.history.instantiate_source",
                EditAction.of(() -> attach(built, parent, index), () -> detach(built)));
        select(built);
        return built;
    }

    /**
     * The Hierarchy's Static Batching On / Off: every plain mesh renderer on the objects and under them, as one step.
     * Nothing under a nested prefab not placed yet.
     */
    public void setStaticBatching(List<ESObject> objects, boolean on) {
        List<MeshRendererComponent> found = new ArrayList<>();
        for (ESObject object : objects) {
            if (inDocument(object)) {
                plainRenderers(object, found);
            }
        }
        found.removeIf(renderer -> renderer.isStaticBatching() == on);
        if (found.isEmpty()) {
            return;
        }
        push(
                "es.hierarchy.history.static_batching",
                EditAction.of(() -> markStatic(found, on), () -> markStatic(found, !on)));
    }

    /** Whether any of the objects, or anything under them, has a plain mesh renderer marked {@code on}. */
    public static boolean anyStaticBatching(List<ESObject> objects, boolean on) {
        List<MeshRendererComponent> found = new ArrayList<>();
        for (ESObject object : objects) {
            plainRenderers(object, found);
        }
        for (MeshRendererComponent renderer : found) {
            if (renderer.isStaticBatching() == on) {
                return true;
            }
        }
        return false;
    }

    private static void markStatic(List<MeshRendererComponent> renderers, boolean on) {
        for (MeshRendererComponent renderer : renderers) {
            renderer.setStaticBatching(on);
        }
        InspectorRefresh.request();
    }

    /** The plain mesh renderers (not skinned) on {@code object} and under it, stopping at a stand-in. */
    private static void plainRenderers(ESObject object, List<MeshRendererComponent> out) {
        var link = object.prefabLink();
        if (link != null && !link.instance().isPlaced()) {
            return;
        }
        for (ESComponent component : object.components()) {
            if (component.getClass() == MeshRendererComponent.class) {
                out.add((MeshRendererComponent) component);
            }
        }
        for (ESObject child : object.childObjects()) {
            plainRenderers(child, out);
        }
    }

    /** A skeleton dropped on the Hierarchy: its joints as plain objects under a root called {@code name}. */
    @Nullable
    public ESObject instantiate(ESObject parent, Skeleton skeleton, String name) {
        if (!inDocument(parent)) {
            return null;
        }
        ESObject built = PrefabBuilder.instantiate(parent, skeleton, name);
        if (built == null) {
            tell("es.prefab.nesting", Component.translatable("es.hierarchy.skeleton_empty", name));
            return null;
        }
        int index = built.siblingIndex();
        push(
                "es.hierarchy.history.instantiate_skeleton",
                EditAction.of(() -> attach(built, parent, index), () -> detach(built)));
        select(built);
        return built;
    }

    /** A mesh dropped on the Hierarchy: one object holding a renderer of it, with the materials it came with. */
    @Nullable
    public ESObject instantiate(ESObject parent, Mesh mesh, IResourcePath path) {
        if (!inDocument(parent)) {
            return null;
        }
        ESObject built = PrefabBuilder.instantiate(parent, mesh, path);
        int index = built.siblingIndex();
        push(
                "es.hierarchy.history.instantiate_mesh",
                EditAction.of(() -> attach(built, parent, index), () -> detach(built)));
        select(built);
        return built;
    }

    /** An effect dropped on the Hierarchy: one object, named after it, holding an FX Player of it. */
    @Nullable
    public ESObject instantiateFx(ESObject parent, File file) {
        if (!inDocument(parent)) {
            return null;
        }
        ResourceLocation fx = FXInstanceEditing.idOf(file);
        if (fx == null) {
            tell(
                    "es.hierarchy.history.instantiate_fx",
                    Component.translatable("es.hierarchy.fx_no_id", file.getName()));
            return null;
        }
        PhotonFxPlayerComponent player = new PhotonFxPlayerComponent();
        player.setFx(fx.toString());
        ESObject placed = new ESObject(fx.getPath().substring(fx.getPath().lastIndexOf('/') + 1));
        placed.addComponent(player);
        int index = parent.childObjects().size();
        push(
                "es.hierarchy.history.instantiate_fx",
                EditAction.of(() -> attach(placed, parent, index), () -> detach(placed)));
        select(placed);
        return placed;
    }

    // ---- duplicate, copy, paste ----

    /**
     * The copied objects as saved (nested prefabs as records), in the Hierarchy's order; process-wide, so they paste
     * across documents.
     */
    private static List<CompoundTag> clipboard = List.of();

    public static boolean hasCopied() {
        return !clipboard.isEmpty();
    }

    /**
     * Each object duplicated just after itself, as one step; the copies are selected, the last the copy of the last
     * given. Objects under another of them are expected to be left out: they are copied with it.
     */
    public List<ESObject> duplicate(List<ESObject> objects) {
        PrefabUtility.Library library = library();
        List<ESObject> originals = new ArrayList<>(objects.size());
        List<ESObject> parents = new ArrayList<>(objects.size());
        List<ESObject> copies = new ArrayList<>(objects.size());
        for (ESObject object : objects) {
            ESObject parent = object.parent();
            if (parent == null || !inDocument(object)) {
                continue;
            }
            originals.add(object);
            parents.add(parent);
            copies.add(PrefabUtility.duplicate(object, library));
        }
        if (copies.isEmpty()) {
            return List.of();
        }
        push(
                "es.hierarchy.history.duplicate",
                EditAction.of(
                        () -> {
                            // where the original is when the step runs: an earlier copy may have moved it down one
                            for (int i = 0; i < copies.size(); i++) {
                                attach(
                                        copies.get(i),
                                        parents.get(i),
                                        originals.get(i).siblingIndex() + 1);
                            }
                        },
                        () -> {
                            for (int i = copies.size() - 1; i >= 0; i--) {
                                detach(copies.get(i));
                            }
                        }));
        select(copies);
        return copies;
    }

    public void copy(List<ESObject> objects) {
        List<CompoundTag> copied = new ArrayList<>(objects.size());
        for (ESObject object : objects) {
            copied.add(new PrefabWriter().writeDetached(object));
        }
        clipboard = List.copyOf(copied);
    }

    /**
     * Paste as Child: what was copied, last under {@code parent}, with fresh ids each time, as one step; refused when a
     * nested prefab in it holds the document. The pasted objects are selected.
     */
    public List<ESObject> pasteInto(ESObject parent) {
        PrefabUtility.Library library = library();
        if (clipboard.isEmpty() || !inDocument(parent)) {
            return List.of();
        }
        ResourceLocation document = session.id();
        List<ESObject> pasted = new ArrayList<>(clipboard.size());
        for (CompoundTag tag : clipboard) {
            // read back, then duplicated for fresh ids
            ESObject copied = new PrefabBaker(library).read(tag.copy());
            if (document != null) {
                List<ResourceLocation> held = new ArrayList<>();
                copied.forEachInSubtree(object -> {
                    PrefabLink link = object.prefabLink();
                    if (link != null && link.isRootOf(object)) {
                        held.add(link.instance().prefab());
                    }
                });
                for (ResourceLocation prefab : held) {
                    if (PrefabUtility.wouldNest(document, prefab, library)) {
                        tell(
                                "es.prefab.nesting",
                                Component.translatable(
                                        "es.prefab.nesting.cyclic", prefab.toString(), document.toString()));
                        return List.of();
                    }
                }
            }
            pasted.add(PrefabUtility.duplicate(copied, library));
        }
        int index = parent.childObjects().size();
        push(
                "es.hierarchy.history.paste",
                EditAction.of(
                        () -> {
                            for (int i = 0; i < pasted.size(); i++) {
                                attach(pasted.get(i), parent, index + i);
                            }
                        },
                        () -> {
                            for (int i = pasted.size() - 1; i >= 0; i--) {
                                detach(pasted.get(i));
                            }
                        }));
        select(pasted);
        return pasted;
    }

    // ---- structure ----

    /**
     * The objects taken out of the document, as one step; for a nested prefab's object this is a removal override.
     * Objects under another of them are expected to be left out: they go with it.
     */
    public void remove(List<ESObject> objects) {
        List<ESObject> removing = new ArrayList<>(objects.size());
        List<ESObject> parents = new ArrayList<>(objects.size());
        for (ESObject object : objects) {
            if (object.parent() != null && inDocument(object)) {
                removing.add(object);
                parents.add(object.parent());
            }
        }
        if (removing.isEmpty()) {
            return;
        }
        // the active object's place, for what is selected after
        ESObject active = session.selected();
        ESObject after = null;
        for (int i = 0; i < removing.size(); i++) {
            if (active != null && (active == removing.get(i) || active.isDescendantOf(removing.get(i)))) {
                after = parents.get(i);
            }
        }
        // each one's place as the step takes it out, so undo puts them back in reverse at exactly those places
        int[] indices = new int[removing.size()];
        push(
                "es.hierarchy.history.remove",
                EditAction.of(
                        () -> {
                            for (int i = 0; i < removing.size(); i++) {
                                indices[i] = removing.get(i).siblingIndex();
                                detach(removing.get(i));
                            }
                        },
                        () -> {
                            for (int i = removing.size() - 1; i >= 0; i--) {
                                attach(removing.get(i), parents.get(i), indices[i]);
                            }
                        }));
        if (after != null && inDocument(after)) {
            select(after); // nothing may keep editing what is no longer in the document
        }
    }

    /** The Hierarchy's Rename: the Inspector's Name row, as one step of the history. */
    public void rename(ESObject object, String name) {
        String was = object.name();
        if (name.equals(was) || !inDocument(object)) {
            return;
        }
        push("es.hierarchy.history.rename", EditAction.of(() -> named(object, name), () -> named(object, was)));
    }

    private void named(ESObject object, String name) {
        object.setName(name);
        // the Inspector records its own edits against what it last saw, which this one changed behind it
        if (editor.inspectorView.inspector.getInspectedConfigurable() instanceof ESObjectInspector shown
                && shown.object() == object) {
            shown.syncKnownState();
        }
    }

    /** Under a nested prefab's object this is an added object. */
    @Nullable
    public ESObject addChild(ESObject parent) {
        if (!inDocument(parent)) {
            return null;
        }
        ESObject child = new ESObject("Object");
        int index = parent.childObjects().size();
        push("es.hierarchy.history.add_child", EditAction.of(() -> attach(child, parent, index), () -> detach(child)));
        return child;
    }

    // ---- revert ----

    public void revertProperty(ESObject object, @Nullable ESComponent component, List<String> path) {
        recordObject(
                object,
                "es.prefab.history.revert",
                () -> PrefabUtility.revertPropertyOverride(object, component, path));
    }

    public void revertObject(ESObject object) {
        recordObject(object, "es.prefab.history.revert", () -> PrefabUtility.revertObjectOverride(object));
    }

    public void revertAddedComponent(ESComponent component) {
        ESObject owner = component.owner();
        if (owner == null || !inDocument(owner)) {
            return;
        }
        int index = owner.components().indexOf(component);
        CompoundTag envelope = ESObject.writeComponent(component);
        UUID id = component.id();
        if (!PrefabUtility.revertAddedComponent(component)) {
            return;
        }
        push(
                "es.prefab.history.revert",
                EditAction.of(
                        () -> {
                            ESComponent live = owner.componentById(id);
                            if (live != null) {
                                owner.removeComponent(live);
                            }
                            InspectorRefresh.request();
                        },
                        () -> {
                            ESComponent restored = ESObject.readComponent(envelope, owner.uuid(), 0);
                            owner.addComponent(restored);
                            owner.setComponentIndex(restored, index);
                            InspectorRefresh.request();
                        }),
                false);
        InspectorRefresh.request();
    }

    public void revertRemovedComponent(ESObject object, UUID componentId) {
        if (!inDocument(object) || PrefabUtility.revertRemovedComponent(object, componentId) == null) {
            return;
        }
        push(
                "es.prefab.history.revert",
                EditAction.of(
                        () -> {
                            if (object.componentById(componentId) == null) {
                                PrefabUtility.revertRemovedComponent(object, componentId);
                            }
                            InspectorRefresh.request();
                        },
                        () -> {
                            ESComponent live = object.componentById(componentId);
                            if (live != null) {
                                object.removeComponent(live);
                            }
                            InspectorRefresh.request();
                        }),
                false);
        InspectorRefresh.request();
    }

    public void revertAddedObject(ESObject object) {
        ESObject parent = object.parent();
        int index = object.siblingIndex();
        if (parent == null || !inDocument(object) || !PrefabUtility.revertAddedGameObject(object)) {
            return;
        }
        push(
                "es.prefab.history.revert",
                EditAction.of(() -> detach(object), () -> attach(object, parent, index)),
                false);
    }

    public void revertRemovedObject(ESObject anyObject, UUID source) {
        ESObject restored = inDocument(anyObject) ? PrefabUtility.revertRemovedGameObject(anyObject, source) : null;
        if (restored == null) {
            return;
        }
        ESObject parent = restored.parent();
        int index = restored.siblingIndex();
        push(
                "es.prefab.history.revert",
                EditAction.of(() -> attach(restored, parent, index), () -> detach(restored)),
                false);
        select(restored);
    }

    /** Revert All; for a variant's root this swaps the document root. */
    public void revertAll(ESObject instanceRoot) {
        if (!inDocument(instanceRoot)) {
            return;
        }
        boolean documentRoot = instanceRoot == session.root();
        Set<UUID> unfolded = session.hierarchyView.unfoldedIds();
        ESObject placed = PrefabUtility.revertPrefabInstance(instanceRoot);
        if (placed == null) {
            return;
        }
        if (documentRoot) {
            session.swapRoot(placed);
        } else if (placed.parent() == null) {
            return;
        }
        Map<ESObject, ESObject> replaced = Map.of(instanceRoot, placed);
        push("es.prefab.history.revert_all", swaps(replaced), false);
        afterSwap(replaced, unfolded);
    }

    // ---- apply ----

    public void applyProperty(ESObject object, @Nullable ESComponent component, List<String> path, int level) {
        apply(object, level, library -> PrefabUtility.applyPropertyOverride(object, component, path, level, library));
    }

    public void applyObject(ESObject object, int level) {
        apply(object, level, library -> PrefabUtility.applyObjectOverride(object, level, library));
    }

    public void applyAddedComponent(ESComponent component, int level) {
        ESObject owner = component.owner();
        if (owner != null) {
            apply(owner, level, library -> PrefabUtility.applyAddedComponent(component, level, library));
        }
    }

    public void applyRemovedComponent(ESObject object, UUID componentId, int level) {
        apply(object, level, library -> PrefabUtility.applyRemovedComponent(object, componentId, level, library));
    }

    public void applyAddedObject(ESObject object, int level) {
        apply(object, level, library -> PrefabUtility.applyAddedGameObject(object, level, library));
    }

    public void applyRemovedObject(ESObject anyObject, UUID source, int level) {
        if (inDocument(anyObject)) {
            apply(
                    PrefabUtility.applyTargetsOfRemoved(anyObject, source),
                    level,
                    library -> PrefabUtility.applyRemovedGameObject(anyObject, source, level, library));
        }
    }

    public void applyAll(ESObject instanceRoot) {
        apply(instanceRoot, 0, library -> PrefabUtility.applyPrefabInstance(instanceRoot, library));
    }

    private void apply(
            ESObject object, int level, Function<PrefabUtility.Library, PrefabUtility.ApplyResult> operation) {
        if (inDocument(object)) {
            apply(PrefabUtility.applyTargets(object), level, operation);
        }
    }

    /** @param targets the levels as the operation will read them, so the file saved for undo is the one it writes */
    private void apply(
            List<ResourceLocation> targets,
            int level,
            Function<PrefabUtility.Library, PrefabUtility.ApplyResult> operation) {
        PrefabUtility.Library library = library();
        if (level < 0 || level >= targets.size()) {
            return;
        }
        ResourceLocation target = targets.get(level);
        CompoundTag before = library.read(target);
        Set<UUID> unfolded = session.hierarchyView.unfoldedIds();
        PrefabUtility.ApplyResult result = operation.apply(library);
        if (!result.applied()) {
            tell(
                    "es.prefab.apply.title",
                    Component.translatable("es.prefab.apply.refused", target.toString(), result.refused()));
            return;
        }
        CompoundTag after = library.read(target);
        Map<ESObject, ESObject> replaced = result.replaced();
        ESObject newRoot = replaced.get(session.root());
        if (newRoot != null) {
            session.swapRoot(newRoot); // a variant's root, placed again
        }
        EditAction swaps = swaps(replaced);
        push(
                "es.prefab.history.apply",
                EditAction.of(
                        () -> {
                            rewrite(library, target, before, after);
                            swaps.execute();
                        },
                        () -> {
                            rewrite(library, target, after, before);
                            swaps.undo();
                        }),
                false);
        afterSwap(replaced, unfolded);
        InspectorRefresh.request();
    }

    /**
     * Writes {@code to} over {@code target} only while the file still says {@code from}: a save made
     * elsewhere since (another editor, another Apply) is not thrown away by an undo or a redo.
     */
    private void rewrite(
            PrefabUtility.Library library,
            ResourceLocation target,
            @Nullable CompoundTag from,
            @Nullable CompoundTag to) {
        if (to == null) {
            return;
        }
        if (!Objects.equals(library.read(target), from)) {
            tell(
                    "es.prefab.apply.title",
                    Component.translatable("es.prefab.apply.changed_since", PrefabLoader.displayName(target)));
            return;
        }
        library.write(target, to);
    }

    // ---- replace, convert ----

    /** Replace… / Replace and Keep Overrides… with Unity's menu settings. */
    public void replace(ESObject instanceRoot, ResourceLocation prefab, Set<PrefabOverridesOption> options) {
        replace(instanceRoot, prefab, PrefabReplacingSettings.forMenu(options));
    }

    public void replace(ESObject instanceRoot, ResourceLocation prefab, PrefabReplacingSettings settings) {
        PrefabUtility.Library library = library();
        if (!inDocument(instanceRoot) || refusedAsCycle(prefab, library)) {
            return;
        }
        Set<UUID> unfolded = session.hierarchyView.unfoldedIds();
        conversion(
                instanceRoot,
                PrefabUtility.replacePrefabAssetOfPrefabInstance(instanceRoot, prefab, settings, library),
                "es.prefab.history.replace",
                unfolded,
                null);
    }

    /**
     * Replace… or Reconnect Prefab… on a plain object. Refused on the document root, as in Unity's Prefab
     * Mode: new ids would orphan every other prefab's overrides of it.
     */
    public void convert(ESObject plain, ResourceLocation prefab, ConvertToPrefabInstanceSettings settings) {
        PrefabUtility.Library library = library();
        if (!inDocument(plain) || refusedAsCycle(prefab, library)) {
            return;
        }
        if (plain == session.root()) {
            tell("es.prefab.nesting", Component.translatable("es.prefab.convert.root_refused"));
            return;
        }
        Set<UUID> unfolded = session.hierarchyView.unfoldedIds();
        conversion(
                plain,
                PrefabUtility.convertToPrefabInstance(plain, prefab, settings, library),
                "es.prefab.history.convert",
                unfolded,
                null);
    }

    /**
     * Unity's drag of a Hierarchy object into the Project window: a new prefab in {@code directory}, named after
     * the object, which the object becomes an occurrence of. The top of an occurrence asks first, as Unity does,
     * whether the new prefab is an original or a variant.
     */
    public void createPrefab(ESObject object, File directory) {
        PrefabUtility.Library library = library();
        if (!inDocument(object)) {
            return;
        }
        ResourceLocation id = newPrefabId(object.name(), directory, library);
        if (id == null) {
            tell("es.prefab.create.title", Component.translatable("es.prefab.create.outside", directory.getName()));
            return;
        }
        if (PrefabUtility.isOutermostInstanceRoot(object)
                && PrefabUtility.instanceOf(object).isPlaced()) {
            askOriginalOrVariant(original -> createPrefab(object, id, original, library));
        } else {
            createPrefab(object, id, false, library);
        }
    }

    /** Whether {@code object} dragged onto {@code directory} would make a prefab there. */
    public boolean canCreatePrefab(ESObject object, File directory) {
        return inDocument(object)
                && object.parent() != null
                && newPrefabId(object.name(), directory, library()) != null;
    }

    private void createPrefab(ESObject object, ResourceLocation id, boolean original, PrefabUtility.Library library) {
        if (!inDocument(object)) {
            return;
        }
        Set<UUID> unfolded = session.hierarchyView.unfoldedIds();
        Map<ESObject, PrefabLink> links = links(object);
        conversion(
                object,
                PrefabUtility.saveAsPrefabAssetAndConnect(object, id, original, library),
                "es.prefab.history.create",
                unfolded,
                links);
    }

    /**
     * The object's name as a prefab name in {@code directory}, numbered when taken, by a mod's file too; null outside a
     * prefab folder.
     */
    @Nullable
    private static ResourceLocation newPrefabId(String name, File directory, PrefabUtility.Library library) {
        String stem = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_.-]", "_");
        if (!stem.matches(".*[a-z0-9].*")) {
            stem = "prefab";
        }
        for (int n = 0; ; n++) {
            ResourceLocation id =
                    PrefabLoader.idFor(new File(directory, (n == 0 ? stem : stem + "_" + n) + PrefabFile.EXTENSION));
            if (id == null || !library.exists(id)) {
                return id;
            }
        }
    }

    /** Unity's "Create Prefab or Variant?" dialog; {@code chosen} gets whether an original was asked for. */
    private void askOriginalOrVariant(Consumer<Boolean> chosen) {
        var mui = editor.getModularUI();
        if (mui == null) {
            return;
        }
        var dialog = new Dialog();
        dialog.setTitle("es.prefab.create.title");
        dialog.addContent(new Label()
                .textStyle(style -> style.textWrap(TextWrap.WRAP).adaptiveHeight(true))
                .setText("es.prefab.create.ask")
                .layout(layout -> layout.widthPercent(100)));
        var original = new Button().setText("es.prefab.create.original");
        original.setId("es_create_original");
        original.setOnClick(e -> {
            dialog.close();
            chosen.accept(true);
        });
        var variant = new Button().setText("es.prefab.create.variant");
        variant.setId("es_create_variant");
        variant.setOnClick(e -> {
            dialog.close();
            chosen.accept(false);
        });
        dialog.addButton(original);
        dialog.addButton(variant);
        dialog.addButton(new Button()
                .setOnClick(e -> dialog.close())
                .setText("ldlib.gui.tips.cancel")
                .addClass("__reject-button__"));
        dialog.show(mui);
    }

    /**
     * One History entry: the subtree swap plus the re-pointed references around it; {@code linksBefore}, when the
     * operation unpacked the original first, is put back on undo.
     */
    private void conversion(
            ESObject original,
            ConversionResult result,
            String nameKey,
            Set<UUID> unfolded,
            @Nullable Map<ESObject, PrefabLink> linksBefore) {
        if (!result.converted()) {
            String refusal = linksBefore != null ? "es.prefab.create.refused" : "es.prefab.replace.refused";
            tell("es.prefab.nesting", Component.translatable(refusal, original.name(), result.refused()));
            return;
        }
        ESObject placed = result.root();
        if (placed == null || placed == original) {
            return; // the same prefab: nothing changed
        }
        // never the document root: convert, replace and create all refuse it
        List<ConversionResult.Repointed> repointed = result.repointed();
        Map<ESObject, ESObject> replaced = Map.of(original, placed);
        EditAction swaps = swaps(replaced);
        push(
                nameKey,
                EditAction.of(
                        () -> {
                            swaps.execute();
                            repointed.forEach(one -> restore(one, one.after()));
                        },
                        () -> {
                            swaps.undo();
                            repointed.forEach(one -> restore(one, one.before()));
                            if (linksBefore != null) {
                                relink(linksBefore);
                            }
                        }),
                false);
        afterSwap(replaced, unfolded);
        InspectorRefresh.request();
    }

    /** Looked up by id: an undo in between may have put another instance in its place. */
    private static void restore(ConversionResult.Repointed repointed, CompoundTag data) {
        ESComponent live = repointed.owner().componentById(repointed.component());
        if (live != null) {
            live.deserialize(data.copy());
        }
    }

    /** The file dialog Replace… and Reconnect Prefab… pick with, accepting prefabs only. */
    public void pickPrefab(Consumer<ResourceLocation> picked) {
        var mui = editor.getModularUI();
        if (mui == null) {
            return;
        }
        Map<File, String> roots = AssetFolders.pickerRoots();
        Dialog.showFileDialog(
                        "es.prefab.replace.pick",
                        List.copyOf(roots.keySet()),
                        roots::get,
                        true,
                        null,
                        Dialog.suffixFilter(PrefabFile.EXTENSION),
                        Dialog.FileFeature.ALL,
                        file -> {
                            ResourceLocation prefab = file == null ? null : PrefabLoader.idFor(file);
                            if (prefab != null) {
                                picked.accept(prefab);
                            }
                        })
                .show(mui);
    }

    private boolean refusedAsCycle(ResourceLocation prefab, PrefabUtility.Library library) {
        ResourceLocation document = session.id();
        if (document != null && PrefabUtility.wouldNest(document, prefab, library)) {
            tell(
                    "es.prefab.nesting",
                    Component.translatable("es.prefab.nesting.cyclic", prefab.toString(), document.toString()));
            return true;
        }
        return false;
    }

    // ---- variants (doc 42 §8) ----

    /**
     * Create &gt; Prefab Variant, named {@code <base>_variant} beside the base, numbered when taken.
     *
     * @return the new id, or null when nothing was written
     */
    @Nullable
    public static ResourceLocation createVariant(ResourceLocation base) {
        PrefabUtility.Library library = library();
        String stem = base.getPath() + "_variant";
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(base.getNamespace(), stem);
        // an unreadable file still takes its name
        for (int n = 1; library.exists(id); n++) {
            id = ResourceLocation.fromNamespaceAndPath(base.getNamespace(), stem + "_" + n);
        }
        return PrefabUtility.createVariant(base, id, library) ? id : null;
    }

    // ---- unpack, unused, refresh ----

    public void unpack(ESObject instanceRoot, boolean completely) {
        // a stand-in placed nothing: unpacking it would drop the record it keeps
        if (!inDocument(instanceRoot)
                || !PrefabUtility.isOutermostInstanceRoot(instanceRoot)
                || !PrefabUtility.instanceOf(instanceRoot).isPlaced()) {
            return;
        }
        Map<ESObject, PrefabLink> before = links(instanceRoot);
        PrefabUtility.unpackPrefabInstance(instanceRoot, completely, library());
        Map<ESObject, PrefabLink> after = links(instanceRoot);
        push(
                completely ? "es.prefab.history.unpack_completely" : "es.prefab.history.unpack",
                EditAction.of(() -> relink(after), () -> relink(before)),
                false);
        InspectorRefresh.request();
    }

    public void removeUnused(ESObject instanceRoot) {
        PrefabInstanceHandle handle = PrefabUtility.instanceOf(instanceRoot);
        if (handle == null || !handle.hasUnused() || !inDocument(instanceRoot)) {
            return;
        }
        PrefabInstanceHandle.Unused kept = handle.unused();
        push(
                "es.prefab.history.remove_unused",
                EditAction.of(
                        () -> PrefabUtility.removeUnusedOverrides(instanceRoot), () -> handle.restoreUnused(kept)));
    }

    /**
     * Places again every occurrence whose prefab was saved since (doc 42 §6.5), as one History entry.
     * An undone refresh is not redone automatically while it stays on the redo stack ({@link #declined}).
     *
     * @return whether anything was stale
     */
    public boolean refreshFromSources() {
        PrefabUtility.Library library = library();
        ESObject root = session.root();
        if (root == null) {
            return false;
        }
        forgetDeclined();
        Set<UUID> unfolded = session.hierarchyView.unfoldedIds();
        Map<ESObject, ESObject> replaced = PrefabUtility.refreshInstances(root, library, handle -> {
            Declined was = declined.get(handle);
            return was != null && was.template() == library.template(handle.prefab());
        });
        if (replaced.isEmpty()) {
            return false;
        }
        ESObject newRoot = replaced.get(root);
        if (newRoot != null) {
            session.swapRoot(newRoot);
        }
        EditAction swaps = swaps(replaced);
        Object[] entry = {null};
        push(
                "es.prefab.history.refresh",
                EditAction.of(swaps::execute, () -> {
                    swaps.undo();
                    for (ESObject old : replaced.keySet()) {
                        old.forEachInSubtree(object -> {
                            PrefabLink link = object.prefabLink();
                            if (link != null && link.isRootOf(object)) {
                                declined.put(
                                        link.instance(),
                                        new Declined(
                                                library.template(link.instance().prefab()), entry[0]));
                            }
                        });
                    }
                }),
                false);
        entry[0] = editor.historyView.getCurrentHistory();
        afterSwap(replaced, unfolded);
        InspectorRefresh.request();
        return true;
    }

    /**
     * Occurrences whose refresh was undone, with the template and History entry involved. Left alone
     * while that entry is redoable and the source unchanged; refreshing again would clear the redo stack.
     */
    private final Map<PrefabInstanceHandle, Declined> declined = new IdentityHashMap<>();

    private record Declined(@Nullable ESObject template, @Nullable Object entry) {}

    /** Drops entries whose History entry left the redo stack. */
    private void forgetDeclined() {
        if (declined.isEmpty()) {
            return;
        }
        Set<Object> redoable = Collections.newSetFromMap(new IdentityHashMap<>());
        redoable.addAll(editor.historyView.getRedoStack());
        declined.values().removeIf(was -> !redoable.contains(was.entry()));
    }

    // ---- helpers ----

    /** Runs {@code operation} and, if it changed anything, pushes an entry restoring the object's properties and component data. */
    private void recordObject(ESObject object, String nameKey, BooleanSupplier operation) {
        if (!inDocument(object)) {
            return;
        }
        ObjectState before = ObjectState.of(object);
        if (!operation.getAsBoolean()) {
            return;
        }
        ObjectState after = ObjectState.of(object);
        ObjectState undo = before.changedFrom(after);
        ObjectState redo = after.changedFrom(before);
        push(
                nameKey,
                EditAction.of(
                        () -> {
                            redo.restore(object);
                            InspectorRefresh.request();
                        },
                        () -> {
                            undo.restore(object);
                            InspectorRefresh.request();
                        }),
                false);
        InspectorRefresh.request();
    }

    /** Swaps old subtrees for new ones and back, reusing the same instances. */
    private EditAction swaps(Map<ESObject, ESObject> replaced) {
        Map<ESObject, ESObject> forward = new LinkedHashMap<>(replaced);
        Map<ESObject, ESObject> back = new LinkedHashMap<>();
        List<Map.Entry<ESObject, ESObject>> entries = new ArrayList<>(replaced.entrySet());
        Collections.reverse(entries);
        for (Map.Entry<ESObject, ESObject> entry : entries) {
            back.put(entry.getValue(), entry.getKey());
        }
        return EditAction.of(() -> swap(forward), () -> swap(back));
    }

    private void swap(Map<ESObject, ESObject> outToIn) {
        Set<UUID> unfolded = session.hierarchyView.unfoldedIds();
        for (Map.Entry<ESObject, ESObject> entry : outToIn.entrySet()) {
            ESObject out = entry.getKey();
            ESObject in = entry.getValue();
            if (out == session.root()) {
                session.swapRoot(in);
                continue;
            }
            ESObject parent = out.parent();
            if (parent == null) {
                continue; // already swapped out along with an enclosing subtree
            }
            int index = out.siblingIndex();
            detach(out);
            attach(in, parent, index);
        }
        afterSwap(outToIn, unfolded);
        InspectorRefresh.request();
    }

    /**
     * Carries folds ({@code unfolded}, taken before the swap), selection and eye toggles over by id to
     * the document as it is after every swap — a swapped-in subtree may itself have been swapped out
     * by a later entry. Eye toggles are moved, so the kept subtrees do not pin them.
     */
    private void afterSwap(Map<ESObject, ESObject> outToIn, Set<UUID> unfolded) {
        ESObject selected = session.selected();
        List<ESObject> selection = List.copyOf(session.selection());
        ESObject root = session.root();
        session.hierarchyView.unfold(unfolded);
        List<UUID> hidden = new ArrayList<>();
        ESObject fallback = null;
        for (Map.Entry<ESObject, ESObject> entry : outToIn.entrySet()) {
            ESObject out = entry.getKey();
            out.forEachInSubtree(old -> {
                if (EditorVisibility.isHidden(old)) {
                    hidden.add(old.uuid());
                }
            });
            EditorVisibility.forget(out);
            if (selected != null && (selected == out || selected.isDescendantOf(out))) {
                fallback = entry.getValue();
            }
        }
        if (root == null) {
            return;
        }
        for (UUID id : hidden) {
            ESObject now = root.findByUuid(id);
            if (now != null) {
                EditorVisibility.setHidden(now, true);
            }
        }
        if (selection.stream().anyMatch(object -> !inDocument(object))) {
            // each selected object by id in the document as it is now; the active one's subtree, or the root, when the
            // swap took everything selected away
            List<ESObject> carried = new ArrayList<>(selection.size());
            for (ESObject object : selection) {
                ESObject now = inDocument(object) ? object : root.findByUuid(object.uuid());
                if (now != null && !carried.contains(now)) {
                    carried.add(now);
                }
            }
            ESObject active =
                    selected == null ? null : inDocument(selected) ? selected : root.findByUuid(selected.uuid());
            if (active == null) {
                active = fallback != null && inDocument(fallback) ? fallback : root;
            }
            carried.remove(active);
            carried.add(active);
            select(carried);
        }
    }

    /** Whether {@code object} is part of the document on screen (not a subtree kept for undo). */
    private boolean inDocument(ESObject object) {
        ESObject root = session.root();
        return root != null && (object == root || object.isDescendantOf(root));
    }

    private static Map<ESObject, PrefabLink> links(ESObject root) {
        Map<ESObject, PrefabLink> links = new IdentityHashMap<>();
        root.forEachInSubtree(object -> links.put(object, object.prefabLink()));
        return links;
    }

    private static void relink(Map<ESObject, PrefabLink> links) {
        links.forEach(ESObject::setPrefabLink);
        InspectorRefresh.request();
    }

    private static void attach(ESObject object, ESObject parent, int index) {
        if (object.parent() != parent) {
            parent.addChild(object);
        }
        object.setSiblingIndex(index);
    }

    private static void detach(ESObject object) {
        object.setParent(null, false);
    }

    private void select(ESObject object) {
        session.hierarchyView.select(object);
    }

    private void select(List<ESObject> objects) {
        session.hierarchyView.select(objects);
    }

    private void push(String nameKey, EditAction action) {
        push(nameKey, action, true);
    }

    private void push(String nameKey, EditAction action, boolean execute) {
        // undo and redo change the overrides too
        EditAction marking = EditAction.of(
                () -> {
                    action.execute();
                    overridesChanged();
                },
                () -> {
                    action.undo();
                    overridesChanged();
                });
        editor.historyView.pushHistory(Component.translatable(nameKey), marking, execute);
        overridesChanged();
    }

    /** A notification with a formatted message (LDLib2's takes a key only). */
    private void tell(String titleKey, Component message) {
        var mui = editor.getModularUI();
        if (mui == null) {
            return;
        }
        var dialog = new Dialog();
        dialog.setTitle(titleKey);
        dialog.addContent(new Label()
                .textStyle(style -> style.textWrap(TextWrap.WRAP).adaptiveHeight(true))
                .setText(message)
                .layout(layout -> layout.widthPercent(100)));
        dialog.addButton(new Button()
                .setOnClick(e -> dialog.close())
                .setText("ldlib.gui.tips.confirm")
                .addClass("__confirm-button__"));
        dialog.show(mui);
    }
}
