package com.lowdragmc.entitystudio.gui.editor.blendprofile;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Everything the blend profile editor's three panes have to agree on that is <b>not</b> part of the
 * asset: which bone is focused, and whether this document may be written at all.
 *
 * <p>Same split, and the same reason, as {@code ClipEditorState}: panes talk through this rather
 * than to each other, so the tree, the viewport and the details pane can each be replaced without
 * rewiring the other two.
 *
 * <p>⚠️ The preview source is <b>not</b> here — it lives on {@link BlendProfileDocument} because it
 * is saved with the asset. A profile names bones, and "which rig has those bones" is a fact about
 * the profile worth keeping, not a property of the tab that happens to be open. (Unreal reaches the
 * same answer from the other end: its profiles live inside the Skeleton, so the rig is never in
 * question at all.)
 */
public final class BlendProfileEditorState {

    public final BlendProfileDocument document;
    /** False for a profile stored somewhere nothing can write — a pack tier, a built-in. */
    public final boolean writable;

    private final List<Runnable> listeners = new ArrayList<>();
    private final List<Runnable> reloadListeners = new ArrayList<>();

    @Nullable
    private String focusedBone;

    public BlendProfileEditorState(BlendProfileDocument document, boolean writable) {
        this.document = document;
        this.writable = writable;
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
