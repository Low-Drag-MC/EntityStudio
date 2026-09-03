package com.lowdragmc.entitystudio.gui.editor.clip.timeline;

import com.lowdragmc.entitystudio.core.notify.NotifyHandler;
import com.lowdragmc.entitystudio.core.notify.NotifyTickType;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * A document that carries notify lanes — what {@link NotifyTrackEditor} edits. A clip has one set
 * (its own notifies) and a montage has one (its own track, over the segments' clips), and the
 * lanes, the Details rows, the flashing and the undo shape are the same for both, so they are
 * written once against this.
 *
 * <p>The notify itself stays {@link ClipDocument.Notify}: it is the edit-time form of a
 * {@code NotifyEvent}, and a montage's is exactly a clip's.
 */
public interface NotifyLanes extends TimelineDocument {

    /** Live view, ordered by time then lane. */
    List<ClipDocument.Notify> notifies();

    /** How many lanes the timeline shows — at least one more than the highest lane in use. */
    int notifyLaneCount();

    ClipDocument.Notify addNotify(float time, String name, @Nullable CompoundTag args, int track);

    boolean removeNotify(ClipDocument.Notify notify);

    void moveNotify(ClipDocument.Notify notify, float time);

    void setNotifyDuration(ClipDocument.Notify notify, float duration);

    void setNotifyTrack(ClipDocument.Notify notify, int track);

    void setNotifyName(ClipDocument.Notify notify, String name);

    void setNotifyArgs(ClipDocument.Notify notify, @Nullable CompoundTag args);

    void setNotifyHandler(ClipDocument.Notify notify, @Nullable NotifyHandler handler);

    /** A handler's own rows edited it in place; the document only learns that something changed. */
    void notifyHandlerEdited(ClipDocument.Notify notify);

    void setNotifyWeightThreshold(ClipDocument.Notify notify, float threshold);

    void setNotifyChance(ClipDocument.Notify notify, float chance);

    void setNotifyDedicatedServer(ClipDocument.Notify notify, boolean on);

    void setNotifyFollower(ClipDocument.Notify notify, boolean on);

    void setNotifyTickType(ClipDocument.Notify notify, NotifyTickType tickType);

    /** One more lane, below the last. */
    int addNotifyLane();

    /** Removes an empty lane and closes the gap; refused for one in use or the last standing. */
    boolean removeNotifyLane(int lane);

    /** Replaces the whole list and the lane count from an undo snapshot. */
    void replaceNotifies(List<ClipDocument.Notify> snapshot, int laneCount);
}
