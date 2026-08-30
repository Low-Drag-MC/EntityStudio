package com.lowdragmc.entitystudio.gui.editor.skeleton;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Everything the skeleton editor's three panes have to agree on that is <b>not</b> part of the
 * asset: which table is being edited, which bone is focused, and whether this document may be
 * written at all.
 *
 * <p>Same split, and the same reason, as {@code ClipEditorState}: panes talk through this rather
 * than to each other, so the tree, the viewport and the details pane can each be replaced without
 * rewiring the other two.
 */
public final class SkeletonEditorState {

    public final SkeletonDocument document;
    /**
     * False for a rig that lives where nothing can write it — the whole {@code cache/} tier.
     *
     * <p>⚠️ Which is <b>most</b> skeletons: a rig arrives by import and the importer owns that
     * folder. Opening one read-only and copying it out is the clip editor's answer to exactly this,
     * and LDLib2's own Copy menu entry is what makes the copy.
     */
    public final boolean writable;

    private final List<Runnable> listeners = new ArrayList<>();
    private final List<Runnable> reloadListeners = new ArrayList<>();

    /** The table the bone tree is colouring and the details pane is editing. */
    @Nullable
    private String selectedProfile;
    @Nullable
    private String focusedBone;

    public SkeletonEditorState(SkeletonDocument document, boolean writable) {
        this.document = document;
        this.writable = writable;
        // open on the first table rather than on nothing: a rig that already has one should show it
        var names = document.profileNames();
        this.selectedProfile = names.isEmpty() ? null : names.getFirst();
    }

    public void addListener(Runnable listener) {
        listeners.add(listener);
    }

    /** Panes redraw from this. Not a document edit and not a dirty-flag event. */
    public void notifyChanged() {
        for (Runnable listener : listeners) {
            listener.run();
        }
    }

    /**
     * The document's contents were replaced wholesale — an undo, a redo, a reload.
     *
     * <p>Separate from {@link #notifyChanged} for the reason the clip editor learned it: a pane
     * built out of LDLib2 configurators has to be <i>rebuilt</i> to show values that moved behind
     * its back, and rebuilding on every ordinary edit tears down the text field being typed into.
     */
    public void addReloadListener(Runnable listener) {
        reloadListeners.add(listener);
    }

    public void notifyReloaded() {
        for (Runnable listener : reloadListeners) {
            listener.run();
        }
        notifyChanged();
    }

    /**
     * The table being edited, or null when the rig has none yet.
     *
     * <p>⚠️ Re-checked against the document rather than trusted: an undo can remove the table this
     * was pointing at, and a stale name would make the bone tree colour every bone by a table that
     * no longer exists — which reads as "my mask emptied itself".
     */
    @Nullable
    public String selectedProfile() {
        if (selectedProfile != null && !document.hasProfile(selectedProfile)) {
            var names = document.profileNames();
            selectedProfile = names.isEmpty() ? null : names.getFirst();
        }
        return selectedProfile;
    }

    public void setSelectedProfile(@Nullable String name) {
        if (Objects.equals(name, selectedProfile)) {
            return;
        }
        selectedProfile = name;
        notifyChanged();
    }

    /** The bone the tree, the viewport highlight and the details pane all agree is selected. */
    @Nullable
    public String focusedBone() {
        return focusedBone;
    }

    public void setFocusedBone(@Nullable String bone) {
        if (Objects.equals(bone, focusedBone)) {
            return;
        }
        focusedBone = bone;
        notifyChanged();
    }
}
