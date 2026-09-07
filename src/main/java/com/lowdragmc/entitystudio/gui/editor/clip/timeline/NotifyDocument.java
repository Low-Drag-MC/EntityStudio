package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import com.lowdragmc.entitystudio.core.notify.Notify;
import com.lowdragmc.entitystudio.core.notify.NotifySource;
import com.lowdragmc.entitystudio.core.notify.NotifyTickType;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument.NotifyItem;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Set;

/**
 * A document that carries notify tracks — what {@link NotifyTrackEditor} edits. A clip has one
 * set (its own notifies) and a montage has one (its own track, over the segments' clips), and the
 * lanes, the Details rows, the flashing and the undo shape are the same for both, so they are
 * written once against this. Both delegate to a {@code NotifyList}.
 */
public interface NotifyDocument extends TimelineDocument {

    /** What this document is, for {@code NotifyType.canBePlaced}: the menus list only what fits. */
    NotifySource notifySource();

    /** Live view, ordered by time then track. */
    List<NotifyItem> notifies();

    /** Live view of the track names; the index is the track. Never empty. */
    List<String> notifyTrackNames();

    int notifyTrackCount();

    NotifyItem addNotify(float time, int track, Notify notify);

    boolean removeNotify(NotifyItem notify);

    void moveNotify(NotifyItem notify, float time);

    void setNotifyDuration(NotifyItem notify, float duration);

    void setNotifyTrack(NotifyItem notify, int track);

    /** "Replace with Notify...": another notify in the same place. */
    void replaceNotify(NotifyItem notify, Notify replacement);

    /** The notify's own rows edited it in place; the document only learns that something changed. */
    void notifyEdited(NotifyItem notify);

    /** Retypes a relabelable notify's name; false when it has none. */
    boolean relabelNotify(NotifyItem notify, String label);

    void setNotifyWeightThreshold(NotifyItem notify, float threshold);

    void setNotifyChance(NotifyItem notify, float chance);

    void setNotifyDedicatedServer(NotifyItem notify, boolean on);

    void setNotifyFollower(NotifyItem notify, boolean on);

    void setNotifyTickType(NotifyItem notify, NotifyTickType tickType);

    void setNotifyFireInEditor(NotifyItem notify, boolean on);

    /** The bar's colour, ARGB; {@code 0} is the type's own — {@code FAnimNotifyEvent::NotifyColor}. */
    void setNotifyColor(NotifyItem notify, int argb);

    /** One more track, below the last. @return its index */
    int addNotifyTrack();

    /** A new track at {@code at}, the rest moved down. @return its index */
    int insertNotifyTrack(int at);

    /** Removes a track; refused for the last one, and for an occupied one unless {@code withNotifies}. */
    boolean removeNotifyTrack(int index, boolean withNotifies);

    boolean isNotifyTrackOccupied(int index);

    void renameNotifyTrack(int index, String name);

    /** Replaces the whole list and the tracks from an undo snapshot. */
    void replaceNotifies(List<NotifyItem> snapshot, List<String> trackNames);

    /** The item with this event id, or null — how a preview's delivery finds its bar. */
    @Nullable
    NotifyItem notifyById(int id);

    /** Every distinct name a relabelable notify carries — offered again under "Add Notify...". */
    Set<String> usedNotifyNames();
}
