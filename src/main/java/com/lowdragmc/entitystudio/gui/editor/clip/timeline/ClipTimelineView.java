package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipEditorState;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipEditorView;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The clip editor's timeline: {@link TimelineView} with the clip's rows — Notifies, Curves,
 * Additive Layer Tracks and Sync Markers — and its keyframes among the snap candidates.
 */
public class ClipTimelineView extends TimelineView {

    private final ClipEditorState clipState;

    public ClipTimelineView(ClipEditorState state, ClipEditorView view) {
        super(state, view, "es_clip");
        this.clipState = state;
    }

    /**
     * The row tree: Unreal's roots, in Unreal's order.
     *
     * <p>Notifies / Curves / Additive Layer Tracks, and <b>no row for the animation's own bone
     * curves</b> — {@code AnimModel_AnimSequenceBase.cpp:165-188} creates no root for them either.
     * The fourth root Unreal has, Attributes, is not here: a bone-scoped value of an arbitrary type
     * has no consumer in this project yet, and a row that can be filled in but never read is worse
     * than no row.
     *
     * <p>Derived from the document on every rebuild, never stored: a track is a cheap value object
     * and the mutable per-row state is keyed by {@link ClipTrack#key()}, so a rebuild costs the
     * rows nothing they cannot get back.
     */
    @Override
    protected List<ClipTrack> buildRoots() {
        List<ClipTrack> roots = new ArrayList<>();
        var document = clipState.document;

        List<ClipTrack> notifyLanes = new ArrayList<>();
        List<String> trackNames = document.notifyTrackNames();
        for (int lane = 0; lane < trackNames.size(); lane++) {
            // an FX notify's property animations hang under the track its notify is on — doc 27 §10
            notifyLanes.add(new NotifyLane(lane, trackNames.get(lane), FxDriveTrack.rowsOf(document, lane)));
        }
        // the group's + adds a TRACK — Persona's "Add Notify Track"; a notify is added on a track
        roots.add(new ClipTrack.Group(
                "notifies",
                Component.translatable("es.clip.timeline.notifies"),
                "es.clip.timeline.add_notify_track",
                0,
                notifyLanes,
                writable() ? () -> NotifyTrackEditor.INSTANCE.addTrack(this) : null));

        List<ClipTrack> curveRows = new ArrayList<>();
        for (var curve : document.curves()) {
            curveRows.add(new CurveTrack(curve));
        }
        roots.add(new ClipTrack.Group(
                "curves",
                Component.translatable("es.clip.timeline.curves"),
                "es.clip.timeline.add_curve",
                0,
                curveRows,
                writable() ? () -> CurveTrackEditor.INSTANCE.addCurve(this) : null));

        List<ClipTrack> additiveRows = new ArrayList<>();
        for (String joint : document.additiveJoints()) {
            additiveRows.add(AdditiveTrack.Joint.of(document, joint));
        }
        roots.add(new ClipTrack.Group(
                "additive",
                Component.translatable("es.clip.timeline.additive"),
                "es.clip.timeline.add_additive",
                0,
                additiveRows,
                // A joint has to be picked first — from the Skeleton Tree, or by clicking a bone.
                // There is no sensible default: "which bone" is the entire content of the request,
                // and a picker listing sixty-five joints is a worse way to answer it than the tree
                // already open beside this. Nothing happens when nothing is focused, which is what
                // the button's tooltip says.
                writable() ? () -> AdditiveTrackEditor.addJoint(this, clipState.focusedJoint()) : null));
        // ⚠️ LAST, and its own root rather than a second lane under "Notifies".
        //
        // Its own root because putting a thing that never fires under a heading that means "these
        // fire" is how an author comes to believe a marker does something — Unreal draws markers in
        // its notify panel, but its notify root is not a group with an add-button labelled Notify;
        // ours is.
        //
        // Last because Notifies / Curves / Additive Layer Tracks is Unreal's set in Unreal's order,
        // and a clip using no sync markers should not have the three rows it does use pushed down by
        // two it does not. That is not hypothetical: inserted second, this pushed the correction row
        // past the bottom of the viewport and the authoring scenario stopped being able to click it.
        roots.add(new ClipTrack.Group(
                "sync_markers",
                Component.translatable("es.clip.timeline.sync_markers"),
                "es.clip.timeline.add_marker",
                0,
                List.of(new MarkerTrack()),
                writable()
                        ? () -> {
                            ClipTrack lane = new MarkerTrack();
                            MarkerTrackEditor.INSTANCE.addAt(
                                    this, lane, stateFor(lane), snapKeyTime(playhead(), false));
                        }
                        : null));
        return roots;
    }

    /** The clip's keyframes: every named curve's and every correction's. */
    @Override
    protected void considerMoreSnaps(float[] best, float raw, float tolerance, @Nullable Set<?> exclude) {
        for (ClipDocument.Curve curve : clipState.document.curves()) {
            considerKeys(best, raw, tolerance, curve, exclude);
        }
        for (ClipDocument.AdditiveChannel channel : clipState.document.additiveChannels()) {
            considerKeys(best, raw, tolerance, channel, exclude);
        }
    }

    @Override
    public boolean hasPosedBones() {
        return clipState.document.hasPosedBones();
    }
}
