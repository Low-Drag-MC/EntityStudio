package com.lowdragmc.entitystudio.gui.editor.montage;

import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrack;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.FxDriveTrack;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.NotifyLane;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.NotifyTrackEditor;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineView;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The montage editor's timeline: {@link TimelineView} with the montage's rows, in Persona's order
 * ({@code FAnimModel_AnimMontage::RefreshTracks}) — the <b>Montage</b> root holding the section row
 * and one row per slot, then <b>Notifies</b>, then Persona's third root <b>Curves</b> — a montage
 * carries named curves of its own ({@code UAnimSequenceBase::RawCurveData}, doc 24 §4.14), authored
 * against this timeline and edited in the clip editor's own curve box.
 */
public class MontageTimelineView extends TimelineView {

    private final MontageEditorState montageState;

    public MontageTimelineView(MontageEditorState state, MontageEditorView view) {
        super(state, view, "es_montage");
        this.montageState = state;
    }

    @Override
    protected List<ClipTrack> buildRoots() {
        MontageDocument document = montageState.document;
        List<ClipTrack> roots = new ArrayList<>();

        List<ClipTrack> montageRows = new ArrayList<>();
        montageRows.add(new SectionTrack());
        for (MontageDocument.Slot slot : document.slots()) {
            montageRows.add(new SlotTrack(slot.name()));
        }
        roots.add(new ClipTrack.Group(
                "montage",
                Component.translatable("es.montage.timeline.montage"),
                "es.montage.timeline.add_slot",
                0,
                montageRows,
                writable() ? () -> SlotTrackEditor.INSTANCE.addSlot(this) : null));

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

        // ⚠️ A montage has curves of its own — it inherits RawCurveData from UAnimSequenceBase, and
        // Persona shows the same Curves track here as on a sequence. They are not the segments'
        // curves: those belong to the clips and are edited in the clip editor, while these are
        // authored against THIS timeline and win where the names collide (FBlendedCurve::Combine —
        // see SlotNode).
        List<ClipTrack> curveRows = new ArrayList<>();
        for (var curve : document.curves()) {
            curveRows.add(new com.lowdragmc.entitystudio.gui.editor.clip.timeline.CurveTrack(curve));
        }
        roots.add(new ClipTrack.Group(
                "curves",
                Component.translatable("es.clip.timeline.curves"),
                "es.clip.timeline.add_curve",
                0,
                curveRows,
                writable()
                        ? () -> com.lowdragmc.entitystudio.gui.editor.clip.timeline.CurveTrackEditor.INSTANCE.addCurve(
                                this)
                        : null));
        return roots;
    }

    /** Segment edges: where one clip hands over to the next is where a notify wants to sit. */
    @Override
    protected void considerMoreSnaps(float[] best, float raw, float tolerance, @Nullable java.util.Set<?> exclude) {
        for (MontageDocument.Slot slot : montageState.document.slots()) {
            for (MontageDocument.Segment segment : slot.segments()) {
                if (exclude != null && exclude.contains(segment)) {
                    continue;
                }
                consider(best, raw, tolerance, segment.startPos());
                consider(best, raw, tolerance, segment.endPos());
            }
        }
        for (MontageDocument.Section section : montageState.document.sections()) {
            if (exclude == null || !exclude.contains(section)) {
                consider(best, raw, tolerance, section.time());
            }
        }
        // and the montage's own curve keys, the way a clip timeline offers its curves' — a notify
        // an author lines up with a curve key is the whole reason both rows are on one timeline
        for (var curve : montageState.document.curves()) {
            considerKeys(best, raw, tolerance, curve, exclude);
        }
    }
}
