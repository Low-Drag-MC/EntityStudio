package com.lowdragmc.entitystudio.gui.editor.skeleton;

import com.lowdragmc.entitystudio.core.skeleton.BlendProfile;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.Nullable;

/**
 * Everything the skeleton editor's three panes have to agree on that is not part of the asset: which table is being
 * edited, which bone is focused, and whether the document may be written at all. As with {@code ClipEditorState},
 * panes talk through this rather than to each other, so each can be replaced without rewiring the other two.
 */
public final class SkeletonEditorState {

    public final SkeletonDocument document;
    /**
     * False for a rig that lives where nothing can write it: the whole {@code cache/} tier, which is most skeletons (a
     * rig arrives by import and the importer owns that folder). As in the clip editor, the answer is opening it
     * read-only and copying it out with LDLib2's own Copy menu entry.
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
     * The document's contents were replaced wholesale: an undo, a redo, a reload. Separate from {@link #notifyChanged}
     * because a pane of LDLib2 configurators has to be rebuilt to show values that moved behind its back, and
     * rebuilding on every ordinary edit tears down the text field being typed into.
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
     * The table being edited, or null when the rig has none yet. Re-checked against the document: an undo can remove
     * the table, and a stale name would colour every bone by a table that no longer exists ("my mask emptied itself").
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

    // ------------------------------------------------------------------ the expanded table

    /**
     * The rig being edited: the document's own joints, the one answer to "what bones are there" in this editor. Not the
     * previewed model's rig (see {@link BoneWeightTreePanel}).
     */
    public Skeleton skeleton() {
        return document.skeleton();
    }

    /** Cached expansion, keyed by document version and selected table; see {@link #weights()}. */
    private float[] weights = new float[0];

    private int weightsVersion = -1;
    /**
     * Written as an escape, not the character: a raw NUL compiles and runs fine and makes the source file binary to
     * git, grep and diff viewers. Not {@code ""}, which is how "no table is selected" is spelled.
     */
    private String weightsProfile = "\u0000";

    /**
     * The selected table expanded against the edited rig, one entry per joint in joint order, through the same
     * {@link BlendProfile#expand} the runtime binds with so the tree, the viewport and the graph cannot disagree.
     * Cached on (version, table): expanding walks the skeleton once per entry, which adds up every viewport frame.
     */
    public float[] weights() {
        String selected = selectedProfile();
        String key = selected == null ? "" : selected;
        if (weightsVersion == document.version() && key.equals(weightsProfile)) {
            return weights;
        }
        weightsVersion = document.version();
        weightsProfile = key;
        Skeleton rig = skeleton();
        // one table, not document.toAsset(), which rebuilds the whole rig; this runs on every keystroke
        BlendProfile profile = document.profileAsset(selected);
        // no table selected: every bone reads 0 rather than the mode's default, because "nothing is selected" is not
        // "this mask excludes everything"
        weights = profile == null
                ? new float[rig.jointCount()]
                // diagnostics discarded: this runs often, and the details pane lists bones the rig does not have,
                // where they can be acted on
                : profile.expand(rig, null);
        return weights;
    }

    /** What this bone ends up worth in the selected table. {@code 0} for a bone off this rig. */
    public float weightOf(@Nullable String bone) {
        int joint = bone == null ? -1 : skeleton().indexOf(bone);
        float[] table = weights();
        return joint >= 0 && joint < table.length ? table[joint] : 0f;
    }
}
