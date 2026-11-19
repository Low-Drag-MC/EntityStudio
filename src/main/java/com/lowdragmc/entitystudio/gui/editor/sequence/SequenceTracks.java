package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.client.fx.FxProperties;
import com.lowdragmc.entitystudio.client.notify.FxDrive;
import com.lowdragmc.entitystudio.client.notify.FxPropertyDrive;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrack;
import com.lowdragmc.entitystudio.gui.editor.clip.timeline.ClipTrackEditor;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Point;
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
            // a property is known by what it keys, which the row's own name does not say: the property as its
            // component calls it, and before it the component for a body, which has several
            if (row.type == SequenceRowTypes.PROPERTY || row.type == SequenceRowTypes.COLOR) {
                String kind = row.text(SequenceRowTypes.COMPONENT);
                String property = row.text(SequenceRowTypes.PROPERTY_NAME);
                Component keyed = SequenceProperties.find(kind, property)
                        .map(SequenceProperties.Keyable::name)
                        .orElse(Component.literal(property));
                return slot != null && slot.kind.isBuiltIn()
                        ? keyed
                        : Component.empty()
                                .append(SequenceProperties.componentName(kind))
                                .append(": ")
                                .append(keyed);
            }
            if (row.type == SequenceRowTypes.POST_EFFECT) {
                // the effect's own name and nothing of where the library keeps it: there is room for little more
                return Component.literal(name.getString() + ": "
                        + SequenceRowTypes.shortName(AssetLookup.displayName(row.text("effect"))));
            }
            return name;
        }

        @Override
        public ClipTrackEditor editor() {
            if (!row.type.hasPoints()) {
                return SequenceSettingsRowEditor.INSTANCE;
            }
            // a row of keys of numbers has its curves in a row under it, which starts shut
            return SequenceRowTypes.curveFields(row.type).isEmpty()
                    ? SequenceRowEditor.INSTANCE
                    : SequenceRowEditor.KEYED;
        }

        /** The row under this one that has its curves; null for a row that is not keys of numbers. */
        @Nullable
        public CurveRow curves() {
            for (ClipTrack child : children) {
                if (child instanceof CurveRow curves) {
                    return curves;
                }
            }
            return null;
        }
    }

    /**
     * What one effect section does to one property of its effect: the curves, under the effects row the section is on
     * — where a montage's timeline puts a notify's ({@code FxDriveTrack}).
     *
     * <p>Told apart by where it is — which section along the row, which of the section's animations — as its row is,
     * and by what it animates, so that a list changed in Details makes the rows again.
     *
     * @param slot  the slot the effects row is under
     * @param index the effects row's place among the slot's rows
     * @param point the section's place along the row
     * @param drive which of the section's animations
     */
    public record DriveRow(String key, @Nullable Slot slot, int index, int point, int drive, String label, int depth)
            implements ClipTrack {

        @Override
        public Component displayName() {
            // the author's own names for the effect, its object and the property: never a translation key
            return Component.literal(label);
        }

        @Override
        public ClipTrackEditor editor() {
            return SequenceDriveRowEditor.INSTANCE;
        }

        /** Where the row is and nothing of what it animates: the same for an animation aimed somewhere else. */
        public String place() {
            return "drive:" + (slot == null ? "sequence" : slot.id) + ":" + index + ":" + point + ":" + drive;
        }
    }

    /**
     * What the numbers of a keyed row do between its keys: the curves, in a row under the row of keys — a position's
     * three, a facing's two, a property's one — drawn and edited as a clip's and a montage's curves are.
     *
     * <p>Told apart by where the row of keys is, as that row is: under which header, which track of it, and which
     * channel of the track ({@code -1} for a track that is itself the row of keys, as a property's is).
     *
     * @param type the kind of row the keys are on: a row of another kind come into its place is not its row
     */
    public record CurveRow(String key, @Nullable Slot slot, int index, int channel, String type, int depth)
            implements ClipTrack {

        @Override
        public Component displayName() {
            return Component.translatable("es.sequence.row.curve");
        }

        @Override
        public ClipTrackEditor editor() {
            return SequenceCurveRowEditor.INSTANCE;
        }

        /** Where the row of keys is, and what kind it is. */
        public String place() {
            return "curve:" + (slot == null ? "sequence" : slot.id) + ":" + index + ":" + channel + ":" + type;
        }

        /** The row of keys as the document has it now; null when it is gone, or another kind of row is there. */
        @Nullable
        public Row row(SequenceDocument document) {
            // by its id: the slot object too is made again by an undo
            Slot now = slot == null ? null : document.slot(slot.id);
            List<Row> rows = slot == null ? document.rows() : now == null ? List.<Row>of() : now.rows;
            Row found = index < rows.size() ? rows.get(index) : null;
            if (found != null && channel >= 0) {
                found = channel < found.children.size() ? found.children.get(channel) : null;
            }
            return found != null && found.type.id().equals(type) ? found : null;
        }
    }

    /** Every row of {@code document}, as the timeline lists them. */
    public static List<ClipTrack> of(SequenceDocument document) {
        List<ClipTrack> roots = new ArrayList<>();
        roots.add(new Header(null, rows("sequence", null, document.rows(), 1, -1)));
        for (Slot slot : document.slots()) {
            roots.add(new Header(slot, rows("slot:" + slot.id, slot, slot.rows, 1, -1)));
        }
        return roots;
    }

    /**
     * @param track for the channels of a track, the track's place among its header's rows; -1 for the header's own
     */
    private static List<ClipTrack> rows(String parent, @Nullable Slot slot, List<Row> rows, int depth, int track) {
        List<ClipTrack> tracks = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            // its kind too: the timeline keeps what it knows of a row (its selection, whether it is open) by this key,
            // and a row that moves up into the place of one of another kind must not be handed that one's
            String key = parent + "_" + i + "_" + row.type.id();
            List<ClipTrack> under = rows(key, slot, row.children, depth + 1, track < 0 ? i : track);
            if (row.type == SequenceRowTypes.FX) {
                under.addAll(drives(key, slot, i, row, depth + 1));
            }
            if (!SequenceRowTypes.curveFields(row.type).isEmpty()) {
                under.add(new CurveRow(
                        key + "_curve", slot, track < 0 ? i : track, track < 0 ? -1 : i, row.type.id(), depth + 1));
            }
            tracks.add(new TrackRow(key, row, slot, depth, under));
        }
        return tracks;
    }

    /**
     * A row for each keyframed animation of each section of an effects row. A colour has none: it is Photon's own
     * colour or gradient, made in Details. Nor has one that names nothing yet, which has no curves.
     */
    private static List<ClipTrack> drives(String parent, @Nullable Slot slot, int index, Row row, int depth) {
        List<ClipTrack> tracks = new ArrayList<>();
        for (int p = 0; p < row.points.size(); p++) {
            Point point = row.points.get(p);
            List<FxDrive> drives = SequenceRowTypes.drivesOf(point);
            for (int d = 0; d < drives.size(); d++) {
                if (drives.get(d) instanceof FxPropertyDrive curves && curves.channelCount() > 0) {
                    String what = curves.object() + " / " + FxProperties.propertyLabel(curves.property());
                    String key = parent + "_drive_" + p + "_" + d + "_" + Integer.toHexString(what.hashCode());
                    tracks.add(
                            new DriveRow(key, slot, index, p, d, row.type.labelOf(row, point) + " / " + what, depth));
                }
            }
        }
        return tracks;
    }
}
