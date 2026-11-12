package com.lowdragmc.entitystudio.gui.editor.skeleton;

import com.lowdragmc.entitystudio.core.skeleton.BlendProfile;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.Nullable;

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

    // ------------------------------------------------------------------ the expanded table

    /**
     * <b>The rig being edited</b> — the document's own joints, and the one answer to "what bones are
     * there" in this editor.
     *
     * <p>⚠️ Not the previewed model's rig, which is what the tree and the weights used to be built
     * from. A skeleton asset <i>is</i> its joint hierarchy; deriving the bone list from the Preview
     * Model made choosing a model appear to edit the rig, and made every weight on screen a claim
     * about a skeleton other than the one being saved. The Preview Model chooses a body to look at
     * the rig on and nothing else.
     */
    public Skeleton skeleton() {
        return document.skeleton();
    }

    /** Cached expansion, keyed by document version and selected table; see {@link #weights()}. */
    private float[] weights = new float[0];

    private int weightsVersion = -1;
    /**
     * ⚠️ Written as an <b>escape</b>, not as the character. A raw NUL compiles and runs and behaves
     * perfectly, and makes the whole source file <b>binary</b> to git, grep and every diff viewer —
     * so a reviewer sees "Binary files differ" instead of the change.
     *
     * <p>{@code AnimPreviewPanel} has documented this trap since before this editor existed, and
     * this field still walked into it twice: once here and once in {@code SkeletonPreviewPanel},
     * where it went unnoticed through a whole feature because nothing about a file that compiles
     * looks wrong. {@code ""} cannot be the sentinel, because that is how "no table is selected"
     * is spelled.
     */
    private String weightsProfile = "\u0000";

    /**
     * The selected table expanded against the edited rig — one entry per joint, in joint order.
     *
     * <p>The same {@link BlendProfile#expand} the runtime binds with, so the tree, the viewport and
     * the graph cannot disagree about what a mask means.
     *
     * <p>Cached on (version, table): expanding walks the whole skeleton once per entry, which is
     * nothing once and not nothing every frame of a viewport.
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
        // ⚠️ One table, not the whole rig. document.toAsset() rebuilds the base Skeleton —
        // every joint re-validated and cloned, a fresh bind pose copied — and this runs on
        // every version bump, which is once per keystroke in the details pane.
        BlendProfile profile = document.profileAsset(selected);
        // no table selected: every bone reads 0 rather than the mode's default, because "nothing is
        // selected" is not the same claim as "this mask excludes everything"
        weights = profile == null
                ? new float[rig.jointCount()]
                // diagnostics discarded on purpose: a bone the rig does not have is reported where
                // it can be acted on (the details pane lists it), and expanding runs per frame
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
