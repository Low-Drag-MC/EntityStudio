package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.core.physics.ConstraintProfile;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.physics.PhysicsBody;
import com.lowdragmc.entitystudio.core.physics.PhysicsConstraint;
import com.lowdragmc.entitystudio.core.physics.ProfileEdits;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.Nullable;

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

    @Nullable
    private String hoveredConstraint;
    /** The profiles being edited — UE's {@code CurrentConstraintProfileName} and its physical animation one; null for none */
    @Nullable
    private String constraintProfile;

    @Nullable
    private String animationProfile;
    /** Whether this tab simulates now: the viewport draws with UE's simulation view modes then */
    private boolean simulating;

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

    /** The selected constraints' names, in selection order. */
    public List<String> selectedConstraints() {
        List<String> names = new ArrayList<>();
        for (PhysicsSelection item : selection) {
            if (item instanceof PhysicsSelection.Constraint constraint) {
                names.add(constraint.name());
            }
        }
        return names;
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
            case PhysicsSelection.Constraint constraint -> asset.constraint(constraint.name()) == null;
        });
        if (hovered != null && !hovered.equals(validShape(hovered))) {
            hovered = null;
        }
        if (hoveredConstraint != null && asset.constraint(hoveredConstraint) == null) {
            hoveredConstraint = null;
        }
        if (constraintProfile != null && !asset.constraintProfiles.contains(constraintProfile)) {
            constraintProfile = null;
            removed = true;
        }
        if (animationProfile != null && !asset.physicalAnimationProfiles.contains(animationProfile)) {
            animationProfile = null;
            removed = true;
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

    // ------------------------------------------------------------------ profiles

    @Nullable
    public String constraintProfile() {
        return constraintProfile;
    }

    /** The constraint profile edited from now on; the panes follow, as the selection's version moves. */
    public void setConstraintProfile(@Nullable String name) {
        if (!Objects.equals(name, constraintProfile)) {
            constraintProfile = name;
            selectionChanged();
        }
    }

    @Nullable
    public String animationProfile() {
        return animationProfile;
    }

    public void setAnimationProfile(@Nullable String name) {
        if (!Objects.equals(name, animationProfile)) {
            animationProfile = name;
            selectionChanged();
        }
    }

    /** A joint's settings as the editor shows them now: the current profile's, else its default (UE). */
    public ConstraintProfile shownProfile(PhysicsConstraint constraint) {
        return ProfileEdits.shown(constraint, constraintProfile);
    }

    /** A joint's settings the editor may change now; null while a profile it is not in is being edited (UE greys them). */
    @Nullable
    public ConstraintProfile editableProfile(PhysicsConstraint constraint) {
        return ProfileEdits.editable(constraint, constraintProfile);
    }

    /** The constraint whose joint the cursor is on, by name, or null */
    @Nullable
    public String hoveredConstraint() {
        return hoveredConstraint;
    }

    public void setHoveredConstraint(@Nullable String name) {
        hoveredConstraint = name;
    }

    public boolean isSimulating() {
        return simulating;
    }

    void setSimulating(boolean simulating) {
        this.simulating = simulating;
    }
}
