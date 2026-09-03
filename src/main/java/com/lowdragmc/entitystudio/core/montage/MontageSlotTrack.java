package com.lowdragmc.entitystudio.core.montage;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * One slot's row of segments — Unreal's {@code FSlotAnimationTrack} wrapping an {@code FAnimTrack}
 * ({@code AnimMontage.h:83-94}, {@code AnimCompositeBase.h:229}).
 *
 * <p>The editor keeps segments packed end to end from 0 ({@link #collapse}, Unreal's
 * {@code CollapseAnimSegments}); the runtime does not assume it — a gap simply plays the bind pose.
 *
 * @param slot     the slot name a pose graph's Slot node listens on
 * @param segments in track order once collapsed; any order is accepted
 */
public record MontageSlotTrack(String slot, List<MontageSegment> segments) {

    /** Unreal's {@code FAnimSlotGroup::DefaultSlotName}. */
    public static final String DEFAULT_SLOT = "DefaultSlot";

    public MontageSlotTrack {
        if (slot == null || slot.isEmpty()) {
            throw new IllegalArgumentException("a slot track needs a slot name");
        }
        segments = List.copyOf(segments);
    }

    public MontageSlotTrack(String slot) {
        this(slot, List.of());
    }

    public boolean isEmpty() {
        return segments.isEmpty();
    }

    /** {@code FAnimTrack::GetLength}: the furthest segment end. 0 for an empty track. */
    public float length() {
        float max = 0f;
        for (MontageSegment segment : segments) {
            max = Math.max(max, segment.endPos());
        }
        return max;
    }

    /**
     * {@code GetSegmentIndexAtTime}: scanned <b>backwards</b>, so on the shared instant where one
     * segment ends and the next begins the later one wins — the one the playhead is entering.
     */
    public int segmentIndexAt(float trackPos) {
        for (int i = segments.size() - 1; i >= 0; i--) {
            if (segments.get(i).isInRange(trackPos)) {
                return i;
            }
        }
        return -1;
    }

    @Nullable
    public MontageSegment segmentAt(float trackPos) {
        int index = segmentIndexAt(trackPos);
        return index < 0 ? null : segments.get(index);
    }

    /**
     * {@code FAnimTrack::CollapseAnimSegments}: sorted by start, the first pinned to 0 and every
     * later one butted against the end of the one before it. Dragging a segment past its neighbour
     * therefore reorders them; there is no such thing as a gap.
     */
    public static List<MontageSegment> collapse(List<MontageSegment> in) {
        List<MontageSegment> sorted = new ArrayList<>(in);
        sorted.sort(Comparator.comparingDouble(MontageSegment::startPos));
        float cursor = 0f;
        for (int i = 0; i < sorted.size(); i++) {
            MontageSegment segment = sorted.get(i).withStartPos(cursor);
            sorted.set(i, segment);
            cursor = segment.endPos();
        }
        return sorted;
    }

    public MontageSlotTrack collapsed() {
        return new MontageSlotTrack(slot, collapse(segments));
    }

    public MontageSlotTrack withSlot(String slot) {
        return new MontageSlotTrack(slot, segments);
    }

    public MontageSlotTrack withSegments(List<MontageSegment> segments) {
        return new MontageSlotTrack(slot, segments);
    }
}
