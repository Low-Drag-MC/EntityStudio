package com.lowdragmc.entitystudio.core.clip;

/**
 * A named point in a clip that other clips can be lined up against — Unreal's {@code FAnimSyncMarker},
 * which is exactly {@code { FName MarkerName; float Time; }}.
 *
 * <p>Why phase sync is not enough: a sync group keeps a walk and a run at the same fraction of their
 * own loops, which is only as good as its assumption that the two cycles have the same internal
 * shape. A walk whose left foot lands at 8% and a run whose left foot lands at 15% are both "18%
 * through"; their feet are not in the same place, and blending them slides.
 *
 * <p>Markers say where the interesting instants actually are. The leader reports "I am 40% of the
 * way from {@code LeftFoot} to {@code RightFoot}", and every follower finds its own {@code LeftFoot}
 * and {@code RightFoot} and sits 40% between those. Cycles of different lengths, with steps at
 * different fractions, then agree at the moments that matter.
 *
 * <p>Not a notify. A {@link com.lowdragmc.entitystudio.core.notify.NotifyEvent} fires — something
 * happens when the playhead crosses it. A marker is passive, only a landmark for other clips to
 * navigate by. Unreal keeps them as separate arrays on the sequence for the same reason, and an
 * author who wants both places both.
 *
 * @param time seconds from the start of the clip
 * @param name the landmark's name; matching is exact, and it is what ties clips together
 */
public record SyncMarker(float time, String name) implements Comparable<SyncMarker> {

    public SyncMarker {
        if (name == null || name.isEmpty()) {
            throw new IllegalArgumentException("a sync marker must be named — an unnamed one cannot "
                    + "be matched against anything, which is the only thing markers are for");
        }
    }

    /** Sorted by time, earliest first — Unreal's {@code operator<}, and what every lookup assumes. */
    @Override
    public int compareTo(SyncMarker other) {
        return Float.compare(time, other.time);
    }
}
