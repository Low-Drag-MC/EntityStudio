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
     * <p>Notifies / Curves / Additive Layer Tracks, and no row for the animation's own bone curves
     * ({@link ClipTrack} says why). Unreal's fourth root, Attributes, is not here: a bone-scoped value
     * of an arbitrary type has no consumer in this project yet, and a row that can be filled in but
     * never read is worse than no row. Sync Markers is ours, last (see below).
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
                // the joint is picked first, in the Skeleton Tree or by clicking a bone. No default:
                // the bone is the whole request, and a picker of sixty-five joints is a worse answer
                // than the tree beside this. Nothing happens when nothing is focused, as the button's
                // tooltip says
                writable() ? () -> AdditiveTrackEditor.addJoint(this, clipState.focusedJoint()) : null));
        // last, and its own root rather than a lane under "Notifies" (MarkerTrack says why). Last
        // because Notifies / Curves / Additive Layer Tracks is Unreal's set in Unreal's order, and a
        // clip using no sync markers should not have the rows it does use pushed down (inserted
        // second, it pushed the correction row off-screen)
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
