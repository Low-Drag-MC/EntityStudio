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
import com.lowdragmc.entitystudio.runtime.sequence.track.ComponentPath;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.jetbrains.annotations.Nullable;

/**
 * The timeline's rows for a sequence, derived from its document on every rebuild: a header for the sequence's own
 * tracks and one per slot, tracks under headers, channels under tracks.
 *
 * <p>A row is keyed by position (header, then index among siblings), not by the object it shows: an undo rebuilds
 * every document row, and the third row under the same slot is still that row to whoever had it open.
 */
public final class SequenceTracks {

    private SequenceTracks() {}

    /** {@code slot} null for the sequence's own tracks. */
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

        /** "Control Rig Component", with which and where on the body when it is not the root's first. */
        private static Component componentRig(ComponentPath path) {
            if (path.kind().isEmpty()) {
                return Component.translatable("es.sequence.slot.none");
            }
            Component kind = Component.translatable("es.sequence.choice." + SequenceRowTypes.RIG_COMPONENT);
            if (path.index() == 0 && path.object().isEmpty()) {
                return kind;
            }
            return Component.empty()
                    .append(kind)
                    .append(path.index() > 0 ? " #" + (path.index() + 1) : "")
                    .append(path.object().isEmpty() ? "" : " (" + path.object() + ")");
        }

        @Override
        public Component displayName() {
            if (!row.label.isEmpty()) {
                return Component.literal(row.label);
            }
            Component name = Component.translatable(row.type.nameKey());
            // named by what it keys: the property, prefixed with its component on a body (which has several)
            if (row.type == SequenceRowTypes.PROPERTY || row.type == SequenceRowTypes.COLOR) {
                ComponentPath component = SequenceRowTypes.componentOf(row.settings);
                String property = row.text(SequenceRowTypes.PROPERTY_NAME);
                Component keyed = SequenceProperties.find(component.kind(), property)
                        .map(SequenceProperties.Keyable::name)
                        .orElse(Component.literal(property));
                return slot != null && slot.kind.isBuiltIn()
                        ? keyed
                        : Component.empty()
                                .append(SequenceProperties.nameOf(SequenceProperties.canonical(slot, component)))
                                .append(": ")
                                .append(keyed);
            }
            if (SequenceMaterialRows.isTrack(row)) {
                // named by its renderer, prefixed as a property is, and a material row by its slot
                MutableComponent named = Component.empty()
                        .append(SequenceProperties.nameOf(
                                SequenceProperties.canonical(slot, SequenceRowTypes.componentOf(row.settings))))
                        .append(": ")
                        .append(name);
                if (row.type == SequenceRowTypes.MATERIAL_PARAMETERS) {
                    int at = SequenceRowTypes.materialSlotOf(row);
                    named.append(" (")
                            .append(SequenceMaterialRows.slotName(null, at))
                            .append(")");
                }
                return named;
            }
            if (row.type == SequenceRowTypes.CONTROL_RIG) {
                // which rig: made from the skeleton, the asset's name, or the component it is on
                String source = row.text(SequenceRowTypes.RIG_SOURCE);
                Component rig = SequenceRowTypes.RIG_ASSET.equals(source)
                        ? Component.literal(
                                SequenceRowTypes.shortName(AssetLookup.displayName(row.text(SequenceRowTypes.RIG))))
                        : SequenceRowTypes.RIG_COMPONENT.equals(source)
                                ? componentRig(SequenceRowTypes.componentOf(row.settings))
                                : Component.translatable("es.sequence.choice." + SequenceRowTypes.RIG_FK);
                return Component.empty().append(name).append(": ").append(rig);
            }
            if (row.type == SequenceRowTypes.POST_EFFECT) {
                // just the effect's name, without its library path: there is little room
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
            return SequenceRowTypes.curveFields(row.type).isEmpty()
                    ? SequenceRowEditor.INSTANCE
                    : SequenceRowEditor.KEYED;
        }

        /** The child row with this row's curves; null for a row that is not numeric keys. */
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
     * The curves of one effect section driving one property of its effect, under the effects row (where a montage
     * timeline puts a notify's, {@code FxDriveTrack}).
     *
     * <p>Keyed by position (section along the row, drive within the section) and by what it animates, so a list
     * changed in Details rebuilds the rows.
     *
     * @param index the effects row's place among the slot's rows
     * @param point the section's place along the row
     * @param drive the drive's place within the section
     */
    public record DriveRow(String key, @Nullable Slot slot, int index, int point, int drive, String label, int depth)
            implements ClipTrack {

        @Override
        public Component displayName() {
            // author-given names of the effect, its object and the property: never a translation key
            return Component.literal(label);
        }

        @Override
        public ClipTrackEditor editor() {
            return SequenceDriveRowEditor.INSTANCE;
        }

        /** Position only, without what it animates: the same after the drive is re-aimed. */
        public String place() {
            return "drive:" + (slot == null ? "sequence" : slot.id) + ":" + index + ":" + point + ":" + drive;
        }
    }

    /**
     * The curves of a keyed row, in a row under it, drawn and edited as clip and montage curves are.
     *
     * <p>Keyed by the position of the keyed row: header, track, and channel of the track ({@code -1} when the track
     * itself holds the keys, as a property's does).
     *
     * @param type the keyed row's kind: a row of another kind that moved into its place is not its row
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

        public String place() {
            return "curve:" + (slot == null ? "sequence" : slot.id) + ":" + index + ":" + channel + ":" + type;
        }

        /** The keyed row as the document has it now; null when gone or a row of another kind is there. */
        @Nullable
        public Row row(SequenceDocument document) {
            // by id: an undo rebuilds the slot object too
            Slot now = slot == null ? null : document.slot(slot.id);
            List<Row> rows = slot == null ? document.rows() : now == null ? List.<Row>of() : now.rows;
            Row found = index < rows.size() ? rows.get(index) : null;
            if (found != null && channel >= 0) {
                found = channel < found.children.size() ? found.children.get(channel) : null;
            }
            return found != null && found.type.id().equals(type) ? found : null;
        }
    }

    public static List<ClipTrack> of(SequenceDocument document) {
        List<ClipTrack> roots = new ArrayList<>();
        roots.add(new Header(null, rows(parentKey(null), null, document.rows(), 1, -1)));
        for (Slot slot : document.slots()) {
            roots.add(new Header(slot, rows(parentKey(slot), slot, slot.rows, 1, -1)));
        }
        return roots;
    }

    /** What the keys of the tracks under {@code slot}'s header (the sequence's own, for null) start with. */
    static String parentKey(@Nullable Slot slot) {
        return slot == null ? "sequence" : "slot:" + slot.id;
    }

    /**
     * The key of {@code row} at {@code index} under {@code parent}, which its channels' and curves' keys start with.
     * The kind is in it too: the timeline keeps selection and expansion by key, and a row moving into the place of one
     * of another kind must not inherit its state.
     */
    static String rowKey(String parent, int index, Row row) {
        return parent + "_" + index + "_" + row.type.id();
    }

    /** @param track for a track's channels, the track's index under its header; -1 for the header's own rows */
    private static List<ClipTrack> rows(String parent, @Nullable Slot slot, List<Row> rows, int depth, int track) {
        List<ClipTrack> tracks = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            String key = rowKey(parent, i, row);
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
     * A row per keyframed drive of each effects-row section. Not for a colour (Photon's own colour or gradient, edited
     * in Details), nor for a drive that names no property yet (no curves).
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
