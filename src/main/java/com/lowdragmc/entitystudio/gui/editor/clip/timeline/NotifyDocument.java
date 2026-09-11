package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import com.lowdragmc.entitystudio.core.notify.Notify;
import com.lowdragmc.entitystudio.core.notify.NotifySource;
import com.lowdragmc.entitystudio.core.notify.NotifyTickType;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument.NotifyItem;
import com.lowdragmc.entitystudio.gui.editor.clip.NotifyList;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Set;

/**
 * A document that carries notify tracks — what {@link NotifyTrackEditor} edits. A clip has one
 * set (its own notifies) and a montage has one (its own track, over the segments' clips), and the
 * lanes, the Details rows, the flashing and the undo shape are the same for both, so they are
 * written once against this.
 *
 * <p><b>A mixin, not a contract.</b> Both documents hold a {@link NotifyList} and every edit below
 * is that list's, so the one thing a document has to say is {@link #notifyLanes()} and the rest are
 * {@code default}s. They used to be twenty-five one-line delegates written out twice — once in
 * {@code ClipDocument} and once in {@code MontageDocument} — which is twenty-five chances for the
 * two to drift, and no compiler check that they had not.
 */
public interface NotifyDocument extends TimelineDocument {

    /** The open document as notify tracks — either timeline's; see {@link ClipTimelineContext#state}. */
    static NotifyDocument of(ClipTimelineContext ctx) {
        return (NotifyDocument) ctx.state().timelineDocument();
    }

    /** This document's notifies and tracks. The only thing an implementation supplies. */
    NotifyList notifyLanes();

    /** What this document is, for {@code NotifyType.canBePlaced}: the menus list only what fits. */
    NotifySource notifySource();

    /** Live view, ordered by time then track. */
    default List<NotifyItem> notifies() {
        return notifyLanes().notifies();
    }

    /** Live view of the track names; the index is the track. Never empty. */
    default List<String> notifyTrackNames() {
        return notifyLanes().trackNames();
    }

    default int notifyTrackCount() {
        return notifyLanes().trackCount();
    }

    default NotifyItem addNotify(float time, int track, Notify notify) {
        return notifyLanes().add(time, track, notify);
    }

    default boolean removeNotify(NotifyItem notify) {
        return notifyLanes().remove(notify);
    }

    default void moveNotify(NotifyItem notify, float time) {
        notifyLanes().move(notify, time);
    }

    default void setNotifyDuration(NotifyItem notify, float duration) {
        notifyLanes().setDuration(notify, duration);
    }

    default void setNotifyTrack(NotifyItem notify, int track) {
        notifyLanes().setTrack(notify, track);
    }

    /** "Replace with Notify...": another notify in the same place. */
    default void replaceNotify(NotifyItem notify, Notify replacement) {
        notifyLanes().replaceNotify(notify, replacement);
    }

    /** The notify's own rows edited it in place; the document only learns that something changed. */
    default void notifyEdited() {
        notifyLanes().notifyEdited();
    }

    /** Retypes a relabelable notify's name; false when it has none. */
    default boolean relabelNotify(NotifyItem notify, String label) {
        return notifyLanes().relabel(notify, label);
    }

    default void setNotifyWeightThreshold(NotifyItem notify, float threshold) {
        notifyLanes().setWeightThreshold(notify, threshold);
    }

    default void setNotifyChance(NotifyItem notify, float chance) {
        notifyLanes().setChance(notify, chance);
    }

    default void setNotifyDedicatedServer(NotifyItem notify, boolean on) {
        notifyLanes().setDedicatedServer(notify, on);
    }

    default void setNotifyFollower(NotifyItem notify, boolean on) {
        notifyLanes().setFollower(notify, on);
    }

    default void setNotifyTickType(NotifyItem notify, NotifyTickType tickType) {
        notifyLanes().setTickType(notify, tickType);
    }

    default void setNotifyFireInEditor(NotifyItem notify, boolean on) {
        notifyLanes().setFireInEditor(notify, on);
    }

    /** The bar's colour, ARGB; {@code 0} is the type's own — {@code FAnimNotifyEvent::NotifyColor}. */
    default void setNotifyColor(NotifyItem notify, int argb) {
        notifyLanes().setColor(notify, argb);
    }

    /** One more track, below the last. @return its index */
    default int addNotifyTrack() {
        return notifyLanes().addTrack();
    }

    /** A new track at {@code at}, the rest moved down. @return its index */
    default int insertNotifyTrack(int at) {
        return notifyLanes().insertTrack(at);
    }

    /**
     * Removes a track <b>and the notifies standing on it</b> — Persona's "Remove Notify Track",
     * which the lane's menu offers with the count in its label so the author knows what goes with
     * it. Refused for the last track standing.
     *
     * @return whether it was removed
     */
    default boolean removeNotifyTrack(int index) {
        return notifyLanes().removeTrack(index, true);
    }

    default void renameNotifyTrack(int index, String name) {
        notifyLanes().renameTrack(index, name);
    }

    /** Replaces the whole list and the tracks from an undo snapshot. */
    default void replaceNotifies(List<NotifyItem> snapshot, List<String> trackNames) {
        notifyLanes().replace(snapshot, trackNames);
    }

    /** The item with this event id, or null — how a preview's delivery finds its bar. */
    @Nullable
    default NotifyItem notifyById(int id) {
        return notifyLanes().byId(id);
    }

    /** Every distinct name a relabelable notify carries — offered again under "Add Notify...". */
    default Set<String> usedNotifyNames() {
        return notifyLanes().usedNames();
    }
}
