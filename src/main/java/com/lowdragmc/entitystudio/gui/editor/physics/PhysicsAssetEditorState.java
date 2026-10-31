package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * What the physics asset editor's panes agree on that is not the asset: the selection, the shape under the cursor, and
 * whether the asset may be written. Panes talk through this rather than to each other (the skeleton editor's split), so the
 * tree, the viewport and the Details pane each follow one selection — UE's three-way sync.
 */
public final class PhysicsAssetEditorState {

    public final PhysicsAssetDocument document;
    /** False for an asset where nothing may be written — a built-in; it opens to be looked at and copied */
    public final boolean writable;

    /** In the order it was picked: the last is the one a command that needs one acts on (UE's "last selected") */
    private final List<PhysicsSelection> selection = new ArrayList<>();
    /** Bumped when the selection changes, so a pane polling it knows to follow */
    private int selectionVersion;
    @Nullable
    private PhysicsSelection.Shape hovered;

    private final List<Runnable> listeners = new ArrayList<>();
    private final List<Runnable> reloadListeners = new ArrayList<>();

    public PhysicsAssetEditorState(PhysicsAssetDocument document, boolean writable) {
        this.document = document;
        this.writable = writable;
    }

    public PhysicsAsset asset() {
        return document.asset();
    }

    // ------------------------------------------------------------------ listeners

    public void addListener(Runnable listener) {
        listeners.add(listener);
    }

    /** Something to redraw: an edit, a selection. */
    public void notifyChanged() {
        for (Runnable listener : listeners) {
            listener.run();
        }
    }

    /** The asset was replaced wholesale — an undo — so a pane built out of rows has to be built again. */
    public void addReloadListener(Runnable listener) {
        reloadListeners.add(listener);
    }

    public void notifyReloaded() {
        pruneSelection();
        for (Runnable listener : reloadListeners) {
            listener.run();
        }
        notifyChanged();
    }

    // ------------------------------------------------------------------ selection

    public List<PhysicsSelection> selection() {
        return List.copyOf(selection);
    }

    public int selectionVersion() {
        return selectionVersion;
    }

    @Nullable
    public PhysicsSelection primary() {
        return selection.isEmpty() ? null : selection.getLast();
    }

    public boolean isSelected(PhysicsSelection item) {
        return selection.contains(item);
    }

    public void select(Collection<? extends PhysicsSelection> items) {
        List<PhysicsSelection> next = new ArrayList<>(new LinkedHashSet<>(items));
        if (next.equals(selection)) {
            return;
        }
        selection.clear();
        selection.addAll(next);
        selectionChanged();
    }

    public void select(@Nullable PhysicsSelection item) {
        select(item == null ? List.of() : List.of(item));
    }

    /** Ctrl / Shift on a click: in if it was out, out if it was in. */
    public void toggle(PhysicsSelection item) {
        if (!selection.remove(item)) {
            selection.add(item);
        }
        selectionChanged();
    }

    public void clearSelection() {
        select(List.of());
    }

    private void selectionChanged() {
        selectionVersion++;
        notifyChanged();
    }

    /** Bones whose body is selected, itself or through one of its shapes, in selection order. */
    public Set<String> selectedBodies() {
        Set<String> bones = new LinkedHashSet<>();
        for (PhysicsSelection item : selection) {
            if (item instanceof PhysicsSelection.Body body) {
                bones.add(body.bone());
            } else if (item instanceof PhysicsSelection.Shape shape) {
                bones.add(shape.bone());
            }
        }
        return bones;
    }

    public List<PhysicsSelection.Shape> selectedShapes() {
        List<PhysicsSelection.Shape> shapes = new ArrayList<>();
        for (PhysicsSelection item : selection) {
            if (item instanceof PhysicsSelection.Shape shape) {
                shapes.add(shape);
            }
        }
        return shapes;
    }

    /** Selected bones that have no body yet — what Add Bodies works on. */
    public List<String> selectedBonesWithoutBody() {
        List<String> bones = new ArrayList<>();
        for (PhysicsSelection item : selection) {
            if (item instanceof PhysicsSelection.Bone bone && asset().body(bone.bone()) == null) {
                bones.add(bone.bone());
            }
        }
        return bones;
    }

    /** Drops what the asset no longer has — after an undo took a body or a shape away. */
    public void pruneSelection() {
        PhysicsAsset asset = asset();
        boolean removed = selection.removeIf(item -> switch (item) {
            case PhysicsSelection.Bone bone -> false;
            case PhysicsSelection.Body body -> asset.body(body.bone()) == null;
            case PhysicsSelection.Shape shape -> {
                PhysicsBody body = asset.body(shape.bone());
                yield body == null || shape.index() >= body.shapes.size();
            }
        });
        if (hovered != null && !hovered.equals(validShape(hovered))) {
            hovered = null;
        }
        if (removed) {
            selectionVersion++;
        }
    }

    @Nullable
    private PhysicsSelection.Shape validShape(PhysicsSelection.Shape shape) {
        PhysicsBody body = asset().body(shape.bone());
        return body != null && shape.index() < body.shapes.size() ? shape : null;
    }

    // ------------------------------------------------------------------ hover

    @Nullable
    public PhysicsSelection.Shape hovered() {
        return hovered;
    }

    public void setHovered(@Nullable PhysicsSelection.Shape shape) {
        if (!Objects.equals(shape, hovered)) {
            hovered = shape;
        }
    }
}
