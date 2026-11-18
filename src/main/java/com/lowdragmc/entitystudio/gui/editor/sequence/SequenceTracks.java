package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrack;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrackEditor;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Row;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Slot;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * The timeline's rows for a sequence, derived from its document on every rebuild: a header for the sequence's own
 * tracks and one for each slot, each track under its header, each channel under its track.
 *
 * <p>A row is keyed by where it is — its header, then its place among its siblings — and not by the object it shows:
 * an undo makes every row of the document again, and a row that is still the third under the same slot is still that
 * row to whoever had it open.
 */
public final class SequenceTracks {

    private SequenceTracks() {}

    /** The header of the sequence's own tracks ({@code slot} null) or of one slot's. */
    public record Header(@Nullable Slot slot, List<ClipTrack> children) implements ClipTrack {

        @Override
        public String key() {
            return slot == null ? "sequence" : "slot:" + slot.id;
        }

        @Override
        public Component displayName() {
            return slot == null
                    ? Component.translatable("es.sequence.timeline.sequence")
                    : Component.literal(slot.name);
        }

        @Override
        public ClipTrackEditor editor() {
            return SequenceHeaderEditor.INSTANCE;
        }
    }

    /** A track, or a channel of one. */
    public record TrackRow(String key, Row row, @Nullable Slot slot, int depth, List<ClipTrack> children)
            implements ClipTrack {

        @Override
        public Component displayName() {
            if (!row.label.isEmpty()) {
                return Component.literal(row.label);
            }
            Component name = Component.translatable(row.type.nameKey());
            // a property is known by what it keys, which the row's own name does not say
            if (row.type == SequenceRowTypes.PROPERTY || row.type == SequenceRowTypes.COLOR) {
                return Component.literal(row.text("component") + "." + row.text("property"));
            }
            if (row.type == SequenceRowTypes.POST_EFFECT) {
                return Component.literal(name.getString() + ": " + row.text("effect"));
            }
            return name;
        }

        @Override
        public ClipTrackEditor editor() {
            return row.type.hasPoints() ? SequenceRowEditor.INSTANCE : SequenceSettingsRowEditor.INSTANCE;
        }
    }

    /** Every row of {@code document}, as the timeline lists them. */
    public static List<ClipTrack> of(SequenceDocument document) {
        List<ClipTrack> roots = new ArrayList<>();
        roots.add(new Header(null, rows("sequence", null, document.rows(), 1)));
        for (Slot slot : document.slots()) {
            roots.add(new Header(slot, rows("slot:" + slot.id, slot, slot.rows, 1)));
        }
        return roots;
    }

    private static List<ClipTrack> rows(String parent, @Nullable Slot slot, List<Row> rows, int depth) {
        List<ClipTrack> tracks = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            // its kind too: the timeline keeps what it knows of a row (its selection, whether it is open) by this key,
            // and a row that moves up into the place of one of another kind must not be handed that one's
            String key = parent + "_" + i + "_" + row.type.id();
            tracks.add(new TrackRow(key, row, slot, depth, rows(key, slot, row.children, depth + 1)));
        }
        return tracks;
    }
}
