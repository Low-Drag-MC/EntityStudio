package com.lowdragmc.entitystudio.gui.editor.clip;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Everything the clip editor's five panels have to agree on that is <b>not</b> part of the clip:
 * the playhead, which model is being previewed, how the timeline snaps, which bone is focused.
 *
 * <p>Kept apart from {@link ClipDocument} because none of it belongs in the asset. A preview model
 * is not a property of a clip (see {@link ClipPreviewSource}); neither is a playhead. Panels talk
 * through this rather than to each other, so adding a sixth one does not mean wiring it to five.
 *
 * <h2>⚠️ What is deliberately NOT here: the timeline's selection</h2>
 *
 * <p>An earlier version of this class held the selected keys and the selected notifies, so that the
 * Details pane could read them. That is the wrong shape and it cost real features: one selection
 * model shared by three kinds of row means none of them can have its own marquee, its own
 * multi-select or its own idea of what "selected" means, and every new row kind has to negotiate
 * with the other two.
 *
 * <p>Photon's answer, which this now follows: <b>selection lives in the row's own UI state, and
 * whoever selects something pushes what to show</b> via
 * {@code ClipTimelineContext.inspectProperty}. The Details pane displays what it was handed and
 * knows about none of them.
 *
 * <p>{@link #focusedJoint} stays, and it is not an exception: a focused bone is shared by the
 * skeleton tree, the viewport gizmo and the "+" on Additive Layer Tracks, none of which is a
 * timeline row. It is the one selection that genuinely has three owners.
 */
public final class ClipEditorState {

    public final ClipDocument document;
    /** False for a clip that lives somewhere nothing can write — the whole cache tier. */
    public final boolean writable;

    private final List<Runnable> listeners = new ArrayList<>();
    private final List<Runnable> reloadListeners = new ArrayList<>();

    private float playhead;
    private boolean playing;
    /** Timeline snapping, and the denominator of the frame numbers on the ruler. */
    private int frameRate = 30;
    private boolean snapToFrames = true;
    /**
     * What the viewport draws and what it poses — <b>two</b> settings, not one imported file.
     *
     * <p>Unreal's Persona has one ({@code SetPreviewMesh(USkeletalMesh*)}) and gets away with it
     * because a {@code USkeletalMesh} carries its own {@code USkeleton}. Ours are separate assets in
     * separate providers, so a mesh with no rig and a rig with no mesh are both ordinary things to
     * have imported, and pairing them is the author's to state.
     *
     * <p>⚠️ Nothing checks that they belong together, and nothing can: a mesh's skin table is
     * resolved against the skeleton by joint <b>name</b>, so a mismatched pair is a character with
     * some of its vertices collapsed onto the origin rather than an error. See
     * {@code PrefabBuilder.instantiate(parent, meshRef, skeletonRef)}.
     */
    private String previewMeshRef = "";
    private String previewSkeletonRef = "";

    @Nullable
    private String focusedJoint;

    public ClipEditorState(ClipDocument document, boolean writable) {
        this.document = document;
        this.writable = writable;
    }

    // ------------------------------------------------------------------ change notification

    public void addListener(Runnable listener) {
        listeners.add(listener);
    }

    /** Panels redraw from this; it is not a document edit and does not touch the dirty flag. */
    public void notifyChanged() {
        for (Runnable listener : listeners) {
            listener.run();
        }
    }

    /**
     * The document's contents were replaced wholesale — undo, redo, a reload.
     *
     * <p>Separate from {@link #notifyChanged} because a panel built out of LDLib2 configurators has
     * to be <i>rebuilt</i> to show values that changed behind its back, and rebuilding one on every
     * ordinary edit would tear down the very text field the user is typing into. So an edit says
     * "redraw" and only this says "your rows are stale".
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

    // ------------------------------------------------------------------ transport

    public float playhead() {
        return playhead;
    }

    public void setPlayhead(float time) {
        float clamped = Math.max(0f, Math.min(time, document.duration()));
        if (clamped == playhead) {
            return;
        }
        playhead = clamped;
        notifyChanged();
    }

    public boolean isPlaying() {
        return playing;
    }

    public void setPlaying(boolean value) {
        if (value == playing) {
            return;
        }
        playing = value;
        notifyChanged();
    }

    public int frameRate() {
        return frameRate;
    }

    public void setFrameRate(int value) {
        int clamped = Math.max(1, Math.min(value, 240));
        if (clamped == frameRate) {
            return;
        }
        frameRate = clamped;
        notifyChanged();
    }

    public boolean snapToFrames() {
        return snapToFrames;
    }

    public void setSnapToFrames(boolean value) {
        snapToFrames = value;
        notifyChanged();
    }

    /** The time a drag should land on: the nearest frame boundary, or the raw time when free. */
    public float snap(float time) {
        if (!snapToFrames) {
            return Math.max(0f, time);
        }
        return Math.max(0f, Math.round(time * frameRate) / (float) frameRate);
    }

    public int frameOf(float time) {
        return Math.round(time * frameRate);
    }

    // ------------------------------------------------------------------ preview subject
    //
    // There is deliberately no "in place" toggle here, unlike the blueprint preview's. A single
    // clip is played by AnimationComponent, which samples tracks and never consumes a
    // RootMotionTrack — and the importer originalizes the root track when it extracts one. So a
    // clip with root motion is already in place, and a clip without it has its travel authored
    // into the pose, where it belongs. A switch that did nothing for either would be the third
    // field in this project sampled for months with no reader.

    public String previewMeshRef() {
        return previewMeshRef;
    }

    public void setPreviewMeshRef(@Nullable String ref) {
        String next = ref == null ? "" : ref;
        if (next.equals(previewMeshRef)) {
            return;
        }
        previewMeshRef = next;
        notifyChanged();
    }

    public String previewSkeletonRef() {
        return previewSkeletonRef;
    }

    public void setPreviewSkeletonRef(@Nullable String ref) {
        String next = ref == null ? "" : ref;
        if (next.equals(previewSkeletonRef)) {
            return;
        }
        previewSkeletonRef = next;
        notifyChanged();
    }

    /** Both at once — what inference produces; see {@link ClipPreviewSource#infer}. */
    public void setPreviewRig(ClipPreviewSource.Rig rig) {
        setPreviewMeshRef(rig.meshRef());
        setPreviewSkeletonRef(rig.skeletonRef());
    }

    // ------------------------------------------------------------------ notifies firing in preview

    /** How many UI ticks a notify stays lit after it fires. Long enough to see, short enough to end. */
    public static final int FLASH_TICKS = 6;

    /**
     * Notifies the preview has just fired, and the ticks of highlight each has left.
     *
     * <p><b>The point of the whole notify lane.</b> A marker sitting at 0.42s tells an author where
     * they put it; it does not tell them whether the character's foot is down at 0.42s. Lighting the
     * marker at the moment the clip actually emits the event is the only thing that answers that,
     * and it is what Persona's preview does. The event comes from
     * {@code AnimationComponent.setEventListener}, which routes it through {@code Clip.collectEvents}
     * — the same rule the graph obeys in the world, rather than a second guess made in the UI.
     */
    private final java.util.Map<ClipDocument.Notify, Integer> firing = new java.util.IdentityHashMap<>();

    /** Lights a notify. Called from the preview's event listener; not a document edit. */
    public void notifyFired(ClipDocument.Notify notify) {
        firing.put(notify, FLASH_TICKS);
    }

    public boolean isNotifyFiring(ClipDocument.Notify notify) {
        return firing.containsKey(notify);
    }

    /**
     * Counts every lit notify down by one tick. Driven by the preview panel, which is also what
     * feeds them — so a paused editor lights nothing and decays nothing.
     */
    public void decayFiredNotifies() {
        if (firing.isEmpty()) {
            return;
        }
        firing.replaceAll((notify, left) -> left - 1);
        firing.values().removeIf(left -> left <= 0);
    }

    // ------------------------------------------------------------------ focused joint

    /** The joint the skeleton tree, the viewport gizmo and the Details pane all agree is selected. */
    @Nullable
    public String focusedJoint() {
        return focusedJoint;
    }

    public void setFocusedJoint(@Nullable String joint) {
        if (java.util.Objects.equals(joint, focusedJoint)) {
            return;
        }
        focusedJoint = joint;
        notifyChanged();
    }
}
