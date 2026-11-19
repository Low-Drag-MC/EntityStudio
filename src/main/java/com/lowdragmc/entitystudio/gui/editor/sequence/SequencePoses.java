package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Point;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Row;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Slot;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * Where a sequence's slots are over its length, read from the document being edited: what is drawn of them in the
 * level — the path each takes, its keys along it — and what the handle that moves one starts from. In the sequence's
 * own numbers, measured from its origin; whoever draws puts them in the level.
 *
 * <p>Read from the document and not from what is playing: a key dragged is seen where it is dragged to at once, and
 * the playing follows when the sequence is next sent.
 */
final class SequencePoses {

    /**
     * One slot's transform, as the curves it plays.
     *
     * @param keys the moments its position is keyed at
     */
    record Track(
            Slot slot,
            @Nullable RichCurve x,
            @Nullable RichCurve y,
            @Nullable RichCurve z,
            @Nullable RichCurve yaw,
            @Nullable RichCurve pitch,
            @Nullable RichCurve roll,
            List<Float> keys) {

        /** Whether anything says where it stands: one with no position key stands where it is put when played. */
        boolean placed() {
            return x != null && y != null && z != null;
        }

        Vector3f position(float time) {
            return placed() ? new Vector3f(x.eval(time, 0f), y.eval(time, 0f), z.eval(time, 0f)) : new Vector3f();
        }

        float yaw(float time) {
            return yaw == null ? 0f : yaw.eval(time, 0f);
        }

        float pitch(float time) {
            return pitch == null ? 0f : pitch.eval(time, 0f);
        }

        float roll(float time) {
            return roll == null ? 0f : roll.eval(time, 0f);
        }

        /** Whether its roll is keyed at all: one that is not is left out of what a turn of it writes. */
        boolean rolled() {
            return roll != null;
        }

        /** The first and the last moment its position is keyed at: between them it moves, outside them it stands. */
        float firstKey() {
            return keys.isEmpty() ? 0f : keys.get(0);
        }

        float lastKey() {
            return keys.isEmpty() ? 0f : keys.get(keys.size() - 1);
        }
    }

    private final SequenceDocument document;
    private final Map<UUID, Track> tracks = new LinkedHashMap<>();
    private int version = -1;

    SequencePoses(SequenceDocument document) {
        this.document = document;
    }

    /** Every slot with a transform, as the document has them now. */
    List<Track> all() {
        refresh();
        return List.copyOf(tracks.values());
    }

    /** The transform of {@code slot}; null for a slot nothing has placed or turned. */
    @Nullable
    Track of(Slot slot) {
        refresh();
        return tracks.get(slot.id);
    }

    private void refresh() {
        if (version == document.version()) {
            return;
        }
        version = document.version();
        tracks.clear();
        for (Slot slot : document.slots()) {
            Row transform = SequenceDocument.transform(slot);
            if (transform == null) {
                continue;
            }
            Row position = transform.children.get(0);
            Row facing = transform.children.get(1);
            Row roll = transform.children.get(2);
            boolean placed = !position.points.isEmpty();
            boolean turned = !facing.points.isEmpty();
            List<Float> keys = new ArrayList<>();
            for (Point point : position.points) {
                keys.add(point.time);
            }
            tracks.put(
                    slot.id,
                    new Track(
                            slot,
                            placed ? SequenceRowTypes.curve(position, "x") : null,
                            placed ? SequenceRowTypes.curve(position, "y") : null,
                            placed ? SequenceRowTypes.curve(position, "z") : null,
                            turned ? SequenceRowTypes.curve(facing, "yaw") : null,
                            turned ? SequenceRowTypes.curve(facing, "pitch") : null,
                            roll.points.isEmpty() ? null : SequenceRowTypes.curve(roll, "value"),
                            List.copyOf(keys)));
        }
    }

    /**
     * What the number {@code property} of the camera in {@code slot} is keyed at at {@code time} — its field of
     * view, the roll of its lens: its property track's, or {@code otherwise} with none.
     */
    float lens(Slot slot, String property, float time, float otherwise) {
        for (Row row : slot.rows) {
            if (row.type == SequenceRowTypes.PROPERTY
                    && property.equals(row.text(SequenceRowTypes.PROPERTY_NAME))
                    && !row.points.isEmpty()) {
                return SequenceRowTypes.curve(row, "value").eval(time, otherwise);
            }
        }
        return otherwise;
    }
}
