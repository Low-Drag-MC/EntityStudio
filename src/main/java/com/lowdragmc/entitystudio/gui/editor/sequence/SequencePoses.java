package com.lowdragmc.entitystudio.gui.editor.sequence;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Point;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Row;
import com.lowdragmc.entitystudio.gui.editor.sequence.SequenceDocument.Slot;
import com.lowdragmc.entitystudio.runtime.sequence.SequenceOrigin;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Where a sequence's slots are over its length: what draws their paths and keys in the level, and what the handle that
 * moves one starts from. In the sequence's own numbers, measured from its origin; whoever draws puts them in the level.
 *
 * <p>Read from the document, not from what is playing, so a dragged key is seen where it is at once; the playing
 * follows when the sequence is next sent.
 */
final class SequencePoses {

    /** Degrees; below this, a roll on an unkeyed roll channel is treated as none and not written. */
    static final float NO_ROLL = 0.05f;

    /**
     * The level rotation of what is keyed {@code yaw, pitch, roll} from {@code frame}, as it is played: a body's, +Z
     * its front. Composed whole, not by adding the yaws: what a slot follows may be tipped or rolled (a head, a hand,
     * a camera looking down).
     */
    static Quaternionf turned(SequenceOrigin frame, float yaw, float pitch, float roll) {
        return frame.toLevel(Orientation.toQuaternion(yaw, pitch, roll, new Quaternionf()), new Quaternionf());
    }

    /**
     * One slot's transform, as the curves it plays.
     *
     * @param keys the times its position is keyed at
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

        /** False with no position key: the slot then stands wherever it is put when played. */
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

        /** An unkeyed roll is left out of what turning the slot writes. */
        boolean rolled() {
            return roll != null;
        }

        /** The first and last position keys: it moves between them and stands still outside them. */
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

    /** Every slot with a transform track. */
    List<Track> all() {
        refresh();
        return List.copyOf(tracks.values());
    }

    /** Null for a slot with no transform track. */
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
     * A camera's keyed lens number at {@code time} (field of view, lens roll), or {@code otherwise} with no property
     * track keying it.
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
