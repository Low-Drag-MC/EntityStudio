package com.lowdragmc.entitystudio.core.notify;

/**
 * A notify the playhead crossed this update, with what was true of the animation when it did —
 * Unreal's {@code FAnimNotifyEventReference} ({@code AnimNotifyQueue.h:20-145}).
 *
 * <p>The event alone is not enough to fire on. A notify wants to know which clip it came from,
 * how much of the pose that clip had, and where its playhead was ({@code CurrentAnimTime}); the
 * dispatcher wants to know whether a state's window was passed in full or the animation stopped
 * inside it ({@code FAnimNotifyEndDataContext}). All of that is known at the moment of crossing
 * and gone by the time of firing, so it travels with the reference.
 *
 * @param event             what crossed
 * @param source            the clip or montage it belongs to
 * @param sourceName        that asset's name — the half of a window's identity that survives the
 *                          editor rebuilding the asset object under a running preview
 * @param weight            the source's share of the final pose this update
 * @param atTime            the source's own playhead, in its own seconds, after this update
 * @param reachedEnd        for a state: whether the playhead reached the window's end this update.
 *                          What {@link NotifyPhase#END} reports once the state goes inactive
 * @param montageInstanceId which montage play produced it, or {@code 0} from a clip player —
 *                          Unreal's {@code FAnimNotifyMontageInstanceContext}
 */
public record NotifyRef(
        NotifyEvent event,
        Object source,
        String sourceName,
        float weight,
        float atTime,
        boolean reachedEnd,
        int montageInstanceId) {

    /**
     * Whether two refs name one state window: the same event ({@link NotifyEvent#id()}) of the
     * same asset <b>from the same montage play</b>. Two plays of one montage (two slots, or a
     * group that does not stop its previous) each open their own window — that is what the
     * instance id is carried for — and two clip players on one clip (id 0 both) share one, as
     * {@code AddUnique} has it.
     */
    public boolean sameWindow(NotifyRef other) {
        return sameWindow(other.montageInstanceId, other.sourceName, other.event);
    }

    public boolean sameWindow(int montageInstanceId, String sourceName, NotifyEvent event) {
        return this.montageInstanceId == montageInstanceId
                && this.event.id() == event.id()
                && this.sourceName.equals(sourceName);
    }
}
