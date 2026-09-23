package com.lowdragmc.entitystudio.gui.editor.prefab;

import com.lowdragmc.entitystudio.gui.editor.ESEditor;
import com.lowdragmc.entitystudio.gui.editor.ESPrefabProject;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorRefresh;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.ConversionResult;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.ConvertToPrefabInstanceSettings;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabInstanceHandle;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabLink;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabOverrides;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabOverridesOption;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabReplacingSettings;
import com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabUtility;
import com.lowdragmc.lowdraglib2.configurator.EditAction;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * <b>The editor's side of nested prefabs</b> — every operation {@link PrefabUtility} offers, on the
 * History stack, with the selection and the session's view state carried across (doc 42 §6).
 *
 * <p>Undo keeps the objects. An operation that places an occurrence again — Revert All, an Apply, a
 * source that changed — swaps whole subtrees, and undoing it swaps the old ones back: the same
 * instances, so every History entry below it that names one of them still finds it. An Apply also
 * writes a prefab, and undoing it writes back what the file said before.
 *
 * <p>The operations themselves are {@link PrefabUtility}'s; nothing here decides what reverting or
 * applying means. This is the part a Java caller does not need: undo, selection, and telling the
 * author why something was refused.
 */
public final class NestedPrefabEditing {

    private final ESEditor editor;

    public NestedPrefabEditing(ESEditor editor) {
        this.editor = editor;
    }

    /** The prefabs as files — null outside a client with the editor's library installed. */
    @Nullable
    public static PrefabUtility.Library library() {
        return PrefabAssets.client().prefabLibrary();
    }

    /** The id of the prefab being edited, or null for a document not saved yet. */
    @Nullable
    private ResourceLocation documentId() {
        return ESPrefabProject.idOf(editor.getCurrentProjectFile());
    }

    // ---- what is overridden, for the panels ----

    /** How long an answer is kept: rows ask every frame, and working one out compares a whole occurrence. */
    private static final long OVERRIDES_KEPT_MS = 250;
    private final Map<PrefabInstanceHandle, PrefabOverrides> overrides = new IdentityHashMap<>();
    private long overridesAt;

    /**
     * What the occurrence {@code object} is part of — or, for an object it added, hangs in —
     * overrides; null for an object of the document's own, and for a stand-in. Worked out at most a
     * few times a second, and at once after anything done here.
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

    /** Forgets every answer — after an edit that may have changed one. */
    public void overridesChanged() {
        overrides.clear();
    }

    // ---- placing ----

    /**
     * Places {@code prefab} under {@code parent} — the drop of a prefab onto the Hierarchy. Refused,
     * with Unity's reason, when it would make the document contain itself.
     */
    @Nullable
    public ESObject instantiate(ESObject parent, ResourceLocation prefab) {
        PrefabUtility.Library library = library();
        if (library == null || refusedAsCycle(prefab, library)) {
            return null;
        }
        ESObject placed = PrefabUtility.instantiatePrefab(parent, prefab, library);
        if (placed == null) {
            tell("entitystudio.prefab.nesting", Component.translatable("entitystudio.prefab.nesting.unreadable",
                    prefab.toString()));
            return null;
        }
        int index = placed.siblingIndex();
        push("entitystudio.prefab.history.instantiate", EditAction.of(
                () -> attach(placed, parent, index),
                () -> detach(placed)));
        select(placed);
        return placed;
    }

    // ---- duplicating, copying, pasting (Unity's, with nested prefabs kept as nested prefabs) ----

    /**
     * What Copy took: the object as saved, with the nested prefabs inside it as records. Process-wide,
     * as Unity's clipboard is — a copy from one document pastes into another.
     */
    @Nullable
    private static CompoundTag clipboard;

    public static boolean hasCopied() {
        return clipboard != null;
    }

    /** Duplicate: a copy of {@code object} beside it, every nested prefab in it a new occurrence. */
    @Nullable
    public ESObject duplicate(ESObject object) {
        PrefabUtility.Library library = library();
        ESObject parent = object.parent();
        if (library == null || parent == null) {
            return null;
        }
        ESObject copy = PrefabUtility.duplicate(object, library);
        int index = object.siblingIndex() + 1;
        push("entitystudio.hierarchy.history.duplicate", EditAction.of(
                () -> attach(copy, parent, index),
                () -> detach(copy)));
        select(copy);
        return copy;
    }

    /** Copy: remembers {@code object} to paste later, here or in another document. */
    public void copy(ESObject object) {
        clipboard = new com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabWriter().writeDetached(object);
    }

    /**
     * Paste as Child: what Copy took, under {@code parent} — re-identified as a duplicate is, so
     * pasting twice is two sets of objects. Refused, as a drop is, when a nested prefab in it holds
     * the document.
     */
    @Nullable
    public ESObject pasteInto(ESObject parent) {
        PrefabUtility.Library library = library();
        if (library == null || clipboard == null) {
            return null;
        }
        // read back as it was copied, then duplicated: that is what gives it ids of its own
        ESObject copied = new com.lowdragmc.entitystudio.runtime.prefab.nesting.PrefabBaker(library).read(clipboard.copy());
        ResourceLocation document = documentId();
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
                    tell("entitystudio.prefab.nesting", Component.translatable("entitystudio.prefab.nesting.cyclic",
                            prefab.toString(), document.toString()));
                    return null;
                }
            }
        }
        ESObject pasted = PrefabUtility.duplicate(copied, library);
        int index = parent.childObjects().size();
        push("entitystudio.hierarchy.history.paste", EditAction.of(
                () -> attach(pasted, parent, index),
                () -> detach(pasted)));
        select(pasted);
        return pasted;
    }

    // ---- structure, for any object ----

    /** Takes {@code object} out — for one of a nested prefab's own objects, that is leaving it out. */
    public void remove(ESObject object) {
        ESObject parent = object.parent();
        if (parent == null) {
            return;
        }
        int index = object.siblingIndex();
        push("entitystudio.hierarchy.history.remove", EditAction.of(
                () -> detach(object),
                () -> attach(object, parent, index)));
    }

    /** Adds an empty child — under one of a nested prefab's objects, that is an added object. */
    public ESObject addChild(ESObject parent) {
        ESObject child = new ESObject("Object");
        int index = parent.childObjects().size();
        push("entitystudio.hierarchy.history.add_child", EditAction.of(
                () -> attach(child, parent, index),
                () -> detach(child)));
        return child;
    }

    // ---- revert ----

    public void revertProperty(ESObject object, @Nullable ESComponent component, List<String> path) {
        recordObject(object, "entitystudio.prefab.history.revert",
                () -> PrefabUtility.revertPropertyOverride(object, component, path));
    }

    public void revertObject(ESObject object) {
        recordObject(object, "entitystudio.prefab.history.revert",
                () -> PrefabUtility.revertObjectOverride(object));
    }

    public void revertAddedComponent(ESComponent component) {
        ESObject owner = component.owner();
        if (owner == null) {
            return;
        }
        int index = owner.components().indexOf(component);
        CompoundTag envelope = ESObject.writeComponent(component);
        UUID id = component.id();
        if (!PrefabUtility.revertAddedComponent(component)) {
            return;
        }
        push("entitystudio.prefab.history.revert", EditAction.of(
                () -> {
                    ESComponent live = componentWithId(owner, id);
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
                }), false);
        InspectorRefresh.request();
    }

    public void revertRemovedComponent(ESObject object, UUID componentId) {
        if (PrefabUtility.revertRemovedComponent(object, componentId) == null) {
            return;
        }
        push("entitystudio.prefab.history.revert", EditAction.of(
                () -> {
                    if (componentWithId(object, componentId) == null) {
                        PrefabUtility.revertRemovedComponent(object, componentId);
                    }
                    InspectorRefresh.request();
                },
                () -> {
                    ESComponent live = componentWithId(object, componentId);
                    if (live != null) {
                        object.removeComponent(live);
                    }
                    InspectorRefresh.request();
                }), false);
        InspectorRefresh.request();
    }

    public void revertAddedObject(ESObject object) {
        ESObject parent = object.parent();
        int index = object.siblingIndex();
        if (parent == null || !PrefabUtility.revertAddedGameObject(object)) {
            return;
        }
        push("entitystudio.prefab.history.revert", EditAction.of(
                () -> detach(object),
                () -> attach(object, parent, index)), false);
    }

    public void revertRemovedObject(ESObject anyObject, UUID source) {
        ESObject restored = PrefabUtility.revertRemovedGameObject(anyObject, source);
        if (restored == null) {
            return;
        }
        ESObject parent = restored.parent();
        int index = restored.siblingIndex();
        push("entitystudio.prefab.history.revert", EditAction.of(
                () -> attach(restored, parent, index),
                () -> detach(restored)), false);
        select(restored);
    }

    /** Revert All: everything back but where the occurrence is — for a variant's root, the document's root placed again. */
    public void revertAll(ESObject instanceRoot) {
        boolean documentRoot = instanceRoot == editor.prefabRoot();
        java.util.Set<UUID> unfolded = editor.hierarchyView.unfoldedIds();
        ESObject placed = PrefabUtility.revertPrefabInstance(instanceRoot);
        if (placed == null) {
            return;
        }
        if (documentRoot) {
            editor.swapDocumentRoot(placed);
        } else if (placed.parent() == null) {
            return;
        }
        Map<ESObject, ESObject> replaced = Map.of(instanceRoot, placed);
        push("entitystudio.prefab.history.revert_all", swaps(replaced), false);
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
        apply(anyObject, level, library -> PrefabUtility.applyRemovedGameObject(anyObject, source, level, library));
    }

    /** Apply All, to the prefab the occurrence is of. */
    public void applyAll(ESObject instanceRoot) {
        apply(instanceRoot, 0, library -> PrefabUtility.applyPrefabInstance(instanceRoot, library));
    }

    private void apply(ESObject object, int level, java.util.function.Function<PrefabUtility.Library, PrefabUtility.ApplyResult> operation) {
        PrefabUtility.Library library = library();
        List<ResourceLocation> targets = PrefabUtility.applyTargets(object);
        if (library == null || level < 0 || level >= targets.size()) {
            return;
        }
        ResourceLocation target = targets.get(level);
        CompoundTag before = library.read(target);
        java.util.Set<UUID> unfolded = editor.hierarchyView.unfoldedIds();
        PrefabUtility.ApplyResult result = operation.apply(library);
        if (!result.applied()) {
            tell("entitystudio.prefab.apply.title", Component.translatable("entitystudio.prefab.apply.refused",
                    target.toString(), result.refused()));
            return;
        }
        CompoundTag after = library.read(target);
        Map<ESObject, ESObject> replaced = result.replaced();
        ESObject newRoot = replaced.get(editor.prefabRoot());
        if (newRoot != null) {
            editor.swapDocumentRoot(newRoot);   // a variant's root, placed again on what it applied to
        }
        EditAction swaps = swaps(replaced);
        push("entitystudio.prefab.history.apply", EditAction.of(
                () -> {
                    if (after != null) {
                        library.write(target, after);
                    }
                    swaps.execute();
                },
                () -> {
                    if (before != null) {
                        library.write(target, before);
                    }
                    swaps.undo();
                }), false);
        afterSwap(replaced, unfolded);
        InspectorRefresh.request();
    }

    // ---- replacing, reconnecting (Unity's Replace…, Replace and Keep Overrides…, Reconnect Prefab…) ----

    /**
     * Replace… / Replace and Keep Overrides… on the top of an occurrence: an occurrence of
     * {@code prefab} in its place, leaving behind what {@code options} clears of what it overrides.
     * The menus' settings, which are Unity's: by hierarchy.
     */
    public void replace(ESObject instanceRoot, ResourceLocation prefab, java.util.Set<PrefabOverridesOption> options) {
        replace(instanceRoot, prefab, PrefabReplacingSettings.forMenu(options));
    }

    /** The same with any settings — the Inspector's prefab field uses Unity's defaults, matching by name. */
    public void replace(ESObject instanceRoot, ResourceLocation prefab, PrefabReplacingSettings settings) {
        PrefabUtility.Library library = library();
        if (library == null || refusedAsCycle(prefab, library)) {
            return;
        }
        java.util.Set<UUID> unfolded = editor.hierarchyView.unfoldedIds();
        conversion(instanceRoot, PrefabUtility.replacePrefabAssetOfPrefabInstance(instanceRoot, prefab, settings, library),
                "entitystudio.prefab.history.replace", unfolded);
    }

    /**
     * Replace… (Unity's defaults) or Reconnect Prefab… on an object of the document's own: it, as an
     * occurrence of {@code prefab} — the prefab's values and nothing it lacks, or everything the object
     * says kept as overrides. Refused on the document's root, as Unity refuses it in Prefab Mode: the
     * prefab would become a variant whose every object answers to a new id, and each occurrence of it
     * elsewhere would lose what it overrides — where it stands first of all.
     */
    public void convert(ESObject plain, ResourceLocation prefab, ConvertToPrefabInstanceSettings settings) {
        PrefabUtility.Library library = library();
        if (library == null || refusedAsCycle(prefab, library)) {
            return;
        }
        if (plain == editor.prefabRoot()) {
            tell("entitystudio.prefab.nesting", Component.translatable("entitystudio.prefab.convert.root_refused"));
            return;
        }
        java.util.Set<UUID> unfolded = editor.hierarchyView.unfoldedIds();
        conversion(plain, PrefabUtility.convertToPrefabInstance(plain, prefab, settings, library),
                "entitystudio.prefab.history.convert", unfolded);
    }

    /** One History entry for a conversion: the subtree swapped, and every reference around it that was re-pointed. */
    private void conversion(ESObject original, ConversionResult result, String nameKey, java.util.Set<UUID> unfolded) {
        if (!result.converted()) {
            tell("entitystudio.prefab.nesting", Component.translatable("entitystudio.prefab.replace.refused",
                    original.name(), result.refused()));
            return;
        }
        ESObject placed = result.root();
        if (placed == null || placed == original) {
            return;   // the same prefab: nothing changed
        }
        // never the document's root: converting it is refused here, and replacing it is refused by the
        // replacement itself (a variant's base is not replaced from inside it)
        List<ConversionResult.Repointed> repointed = result.repointed();
        Map<ESObject, ESObject> replaced = Map.of(original, placed);
        EditAction swaps = swaps(replaced);
        push(nameKey, EditAction.of(
                () -> {
                    swaps.execute();
                    repointed.forEach(one -> restore(one, one.after()));
                },
                () -> {
                    swaps.undo();
                    repointed.forEach(one -> restore(one, one.before()));
                }), false);
        afterSwap(replaced, unfolded);
        InspectorRefresh.request();
    }

    /**
     * A re-pointed component's data put back — into whichever component answers to its id on its object
     * now: undoing an edit in between (a removed component brought back) may have put another instance
     * in its place.
     */
    private static void restore(ConversionResult.Repointed repointed, CompoundTag data) {
        ESComponent live = componentWithId(repointed.owner(), repointed.component());
        if (live != null) {
            live.deserialize(data.copy());
        }
    }

    /** Refused, with Unity's reason, when {@code prefab} would make the document contain itself. */
    private boolean refusedAsCycle(ResourceLocation prefab, PrefabUtility.Library library) {
        ResourceLocation document = documentId();
        if (document != null && PrefabUtility.wouldNest(document, prefab, library)) {
            tell("entitystudio.prefab.nesting", Component.translatable("entitystudio.prefab.nesting.cyclic",
                    prefab.toString(), document.toString()));
            return true;
        }
        return false;
    }

    // ---- model prefabs and variants (doc 42 §8) ----

    /** Whether {@code prefab} is a model prefab — which nothing is applied to (Unity: "Applying to a Model Prefab is not possible."). */
    public static boolean isModel(ResourceLocation prefab) {
        PrefabUtility.Library library = library();
        return library != null && PrefabUtility.isModelPrefab(prefab, library);
    }

    /**
     * Unity's Open Model: the model a model prefab was imported from, handed to whatever the system
     * opens that kind of file with. A model prefab is not opened as a document — it is written again at
     * every import, so what an author did to it would be lost; a variant of it is what an author edits.
     *
     * @return whether there was a model file to open
     */
    public static boolean openModel(ResourceLocation modelPrefab) {
        PrefabUtility.Library library = library();
        String source = library == null ? null : com.lowdragmc.entitystudio.runtime.prefab.PrefabFile.modelSource(library.read(modelPrefab));
        java.io.File file = source == null ? null
                : new java.io.File(com.lowdragmc.entitystudio.gui.editor.importer.SourceCache.sourcesDir(), source);
        if (file == null || !file.isFile()) {
            return false;
        }
        modelOpener.accept(file);
        return true;
    }

    /** Open Model, and the author told when there is no model file to open. */
    public void openModelOf(ResourceLocation modelPrefab) {
        if (!openModel(modelPrefab)) {
            tell("entitystudio.prefab.open_model", Component.translatable("entitystudio.prefab.open_model.missing",
                    modelPrefab.toString()));
        }
    }

    private static final java.util.function.Consumer<java.io.File> SYSTEM_OPENER =
            file -> net.minecraft.Util.getPlatform().openFile(file);
    private static java.util.function.Consumer<java.io.File> modelOpener = SYSTEM_OPENER;

    /**
     * Where Open Model sends the model file instead of the system — for a UI test, which must not
     * launch a program on the machine it runs on. Null puts the system back.
     */
    public static void setModelOpener(@Nullable java.util.function.Consumer<java.io.File> opener) {
        modelOpener = opener == null ? SYSTEM_OPENER : opener;
    }

    /**
     * Create &gt; Prefab Variant: a new prefab that is an occurrence of {@code base} changing nothing. It is
     * named after the base with {@code _variant} (Unity: "&lt;Name&gt; Variant"), beside it — or, for a model
     * prefab, after the model alone (Unity: "&lt;Name&gt;") in the prefabs folder rather than among the
     * import's output; numbered when the name is taken.
     *
     * @return the new prefab's id, or null when nothing could be written
     */
    @Nullable
    public static ResourceLocation createVariant(ResourceLocation base) {
        PrefabUtility.Library library = library();
        if (library == null) {
            return null;
        }
        String path = base.getPath();
        String name = path.substring(path.lastIndexOf('/') + 1);
        String folder = path.contains("/") ? path.substring(0, path.lastIndexOf('/') + 1) : "";
        String stem = PrefabUtility.isModelPrefab(base, library) ? name : folder + name + "_variant";
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(base.getNamespace(), stem);
        // a file that is there but cannot be read takes its name as surely as one that can
        for (int n = 1; library.exists(id); n++) {
            id = ResourceLocation.fromNamespaceAndPath(base.getNamespace(), stem + "_" + n);
        }
        return PrefabUtility.createVariant(base, id, library) ? id : null;
    }

    // ---- unpack, unused, following the source ----

    public void unpack(ESObject instanceRoot, boolean completely) {
        PrefabUtility.Library library = library();
        if (library == null || !PrefabUtility.isOutermostInstanceRoot(instanceRoot)) {
            return;
        }
        Map<ESObject, PrefabLink> before = links(instanceRoot);
        PrefabUtility.unpackPrefabInstance(instanceRoot, completely, library);
        Map<ESObject, PrefabLink> after = links(instanceRoot);
        push(completely ? "entitystudio.prefab.history.unpack_completely" : "entitystudio.prefab.history.unpack",
                EditAction.of(() -> relink(after), () -> relink(before)), false);
        InspectorRefresh.request();
    }

    public void removeUnused(ESObject instanceRoot) {
        PrefabInstanceHandle handle = PrefabUtility.instanceOf(instanceRoot);
        if (handle == null || !handle.hasUnused()) {
            return;
        }
        PrefabInstanceHandle.Unused kept = handle.unused();
        push("entitystudio.prefab.history.remove_unused", EditAction.of(
                handle::clearUnused,
                () -> handle.restoreUnused(kept)));
    }

    /**
     * Places again every occurrence in the document whose prefab has been saved since it was placed
     * — the way an edit to a nested prefab reaches a document that is open (doc 42 §6.5). One
     * History entry, so undoing it goes back to what was on screen — and stays there while it can be
     * redone ({@link #declined}).
     *
     * @return whether anything was stale
     */
    public boolean refreshFromSources() {
        PrefabUtility.Library library = library();
        ESObject root = editor.prefabRoot();
        if (library == null || root == null) {
            return false;
        }
        forgetDeclined();
        java.util.Set<UUID> unfolded = editor.hierarchyView.unfoldedIds();
        Map<ESObject, ESObject> replaced = PrefabUtility.refreshInstances(root, library, handle -> {
            Declined was = declined.get(handle);
            return was != null && was.template() == library.template(handle.prefab());
        });
        if (replaced.isEmpty()) {
            return false;
        }
        ESObject newRoot = replaced.get(root);
        if (newRoot != null) {
            editor.swapDocumentRoot(newRoot);   // a variant whose source changed: its root, placed again
        }
        EditAction swaps = swaps(replaced);
        Object[] entry = {null};
        push("entitystudio.prefab.history.refresh", EditAction.of(swaps::execute, () -> {
            swaps.undo();
            for (ESObject old : replaced.keySet()) {
                old.forEachInSubtree(object -> {
                    PrefabLink link = object.prefabLink();
                    if (link != null && link.isRootOf(object)) {
                        declined.put(link.instance(), new Declined(library.template(link.instance().prefab()), entry[0]));
                    }
                });
            }
        }), false);
        entry[0] = editor.historyView.getCurrentHistory();
        afterSwap(replaced, unfolded);
        InspectorRefresh.request();
        return true;
    }

    /**
     * The occurrences an author put back as they were placed by undoing their placing again, each with
     * the template it was placed again from and the History entry that did it. Left as they are while
     * that entry can be redone and their source is still that template: placing them again at once would
     * undo the undo, and the entry it made would take everything off the redo stack.
     */
    private final Map<PrefabInstanceHandle, Declined> declined = new IdentityHashMap<>();

    private record Declined(@Nullable ESObject template, @Nullable Object entry) {
    }

    /** What can no longer be redone follows its source again: a new edit took the entry off the redo stack. */
    private void forgetDeclined() {
        if (declined.isEmpty()) {
            return;
        }
        java.util.Set<Object> redoable = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        redoable.addAll(editor.historyView.getRedoStack());
        declined.values().removeIf(was -> !redoable.contains(was.entry()));
    }

    // ---- the pieces ----

    /** Whether anything changed, and the History entry that puts {@code object} back to how it was — own properties and components' data. */
    private void recordObject(ESObject object, String nameKey, java.util.function.BooleanSupplier operation) {
        ObjectState before = ObjectState.of(object);
        if (!operation.getAsBoolean()) {
            return;
        }
        ObjectState after = ObjectState.of(object);
        push(nameKey, EditAction.of(() -> after.restore(object), () -> before.restore(object)), false);
        InspectorRefresh.request();
    }

    /** An object's own properties and each component's data, by component id. */
    private record ObjectState(CompoundTag own, Map<UUID, CompoundTag> components) {

        static ObjectState of(ESObject object) {
            Map<UUID, CompoundTag> components = new HashMap<>();
            for (ESComponent component : object.components()) {
                components.put(component.id(), component.serialize());
            }
            return new ObjectState(object.ownProperties(), components);
        }

        void restore(ESObject object) {
            object.applyOwnProperties(own);
            for (ESComponent component : object.components()) {
                CompoundTag data = components.get(component.id());
                if (data != null) {
                    component.deserialize(data);
                }
            }
            InspectorRefresh.request();
        }
    }

    /** Swaps each old subtree for its new one, and back — the same instances each way. */
    private EditAction swaps(Map<ESObject, ESObject> replaced) {
        Map<ESObject, ESObject> forward = new LinkedHashMap<>(replaced);
        Map<ESObject, ESObject> back = new LinkedHashMap<>();
        List<Map.Entry<ESObject, ESObject>> entries = new ArrayList<>(replaced.entrySet());
        java.util.Collections.reverse(entries);
        for (Map.Entry<ESObject, ESObject> entry : entries) {
            back.put(entry.getValue(), entry.getKey());
        }
        return EditAction.of(() -> swap(forward), () -> swap(back));
    }

    private void swap(Map<ESObject, ESObject> outToIn) {
        java.util.Set<UUID> unfolded = editor.hierarchyView.unfoldedIds();
        for (Map.Entry<ESObject, ESObject> entry : outToIn.entrySet()) {
            ESObject out = entry.getKey();
            ESObject in = entry.getValue();
            if (out == editor.prefabRoot()) {
                editor.swapDocumentRoot(in);   // a variant's root: the document's, not a child's
                continue;
            }
            ESObject parent = out.parent();
            if (parent == null) {
                continue;   // not in the document any more — its own swap brought it
            }
            int index = out.siblingIndex();
            detach(out);
            attach(in, parent, index);
        }
        afterSwap(outToIn, unfolded);
        InspectorRefresh.request();
    }

    /**
     * What was on show about a swapped-out subtree is found again in the one swapped in, by id: the
     * Hierarchy's folds ({@code unfolded}, taken before the swap), the selection, and the session's eye
     * toggles (which are kept by object, not by id) — moved, not copied, so the subtree kept for an
     * undo neither holds on to them nor brings back stale ones.
     */
    private void afterSwap(Map<ESObject, ESObject> outToIn, java.util.Set<UUID> unfolded) {
        ESObject selected = editor.selectedObject();
        editor.hierarchyView.unfold(unfolded);
        for (Map.Entry<ESObject, ESObject> entry : outToIn.entrySet()) {
            ESObject out = entry.getKey();
            ESObject in = entry.getValue();
            out.forEachInSubtree(old -> {
                if (EditorVisibility.isHidden(old)) {
                    ESObject now = in.findByUuid(old.uuid());
                    if (now != null) {
                        EditorVisibility.setHidden(now, true);
                    }
                }
            });
            EditorVisibility.forget(out);
            if (selected != null && (selected == out || selected.isDescendantOf(out))) {
                ESObject now = in.findByUuid(selected.uuid());
                select(now != null ? now : in);
            }
        }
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

    @Nullable
    private static ESComponent componentWithId(ESObject object, UUID id) {
        for (ESComponent component : object.components()) {
            if (component.id().equals(id)) {
                return component;
            }
        }
        return null;
    }

    private void select(ESObject object) {
        editor.hierarchyView.select(object);
    }

    private void push(String nameKey, EditAction action) {
        push(nameKey, action, true);
    }

    private void push(String nameKey, EditAction action, boolean execute) {
        // an undo or a redo changes what is overridden as surely as the edit did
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

    /** A notification with a message built from arguments — LDLib2's own takes a key alone. */
    private void tell(String titleKey, Component message) {
        var mui = editor.getModularUI();
        if (mui == null) {
            return;
        }
        var dialog = new Dialog();
        dialog.setTitle(titleKey);
        dialog.addContent(new Label().textStyle(style -> style.textWrap(TextWrap.WRAP).adaptiveHeight(true))
                .setText(message).layout(layout -> layout.widthPercent(100)));
        dialog.addButton(new Button().setOnClick(e -> dialog.close())
                .setText("ldlib.gui.tips.confirm").addClass("__confirm-button__"));
        dialog.show(mui);
    }
}
