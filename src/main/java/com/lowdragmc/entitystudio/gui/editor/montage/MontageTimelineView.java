package com.lowdragmc.entitystudio.gui.editor.montage;

import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrack;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.NotifyLane;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.NotifyTrackEditor;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.TimelineView;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The montage editor's timeline: {@link TimelineView} with the montage's rows, in Persona's order
 * ({@code FAnimModel_AnimMontage::RefreshTracks}) — the <b>Montage</b> root holding the section row
 * and one row per slot, then <b>Notifies</b>. Persona's third root, Curves, has nothing to show
 * here yet (montage-level curves are not done, doc 24 §9-10) and is left out rather than shown empty.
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
        roots.add(new ClipTrack.Group("montage",
                Component.translatable("es.montage.timeline.montage"),
                "es.montage.timeline.add_slot", 0, montageRows,
                writable() ? () -> SlotTrackEditor.INSTANCE.addSlot(this) : null));

        List<ClipTrack> notifyLanes = new ArrayList<>();
        List<String> trackNames = document.notifyTrackNames();
        for (int lane = 0; lane < trackNames.size(); lane++) {
            notifyLanes.add(new NotifyLane(lane, trackNames.get(lane)));
        }
        // the group's + adds a TRACK — Persona's "Add Notify Track"; a notify is added on a track
        roots.add(new ClipTrack.Group("notifies",
                Component.translatable("es.clip.timeline.notifies"),
                "es.clip.timeline.add_notify_track", 0, notifyLanes,
                writable() ? () -> NotifyTrackEditor.INSTANCE.addTrack(this) : null));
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
    }
}
