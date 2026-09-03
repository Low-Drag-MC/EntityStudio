package com.lowdragmc.entitystudio.gui.editor.clip;

import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyHandler;
import com.lowdragmc.entitystudio.core.notify.NotifyTickType;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * A document's notify lanes: the list of {@link ClipDocument.Notify}, the lane count, and every
 * edit the timeline makes to them — Unreal's {@code Notifies} + {@code AnimNotifyTracks} pair.
 * {@link ClipDocument} owns one for the clip's notifies and the montage document owns one for the
 * montage's own track; the mutators are written once here so the two cannot drift apart.
 *
 * <p>Every mutation calls {@code touched} — the owning document's version bump — exactly when
 * something changed and not otherwise, which is what keeps a no-op edit out of the undo history.
 */
public final class NotifyLaneList {

    private final List<ClipDocument.Notify> notifies = new ArrayList<>();
    /**
     * How many lanes the timeline shows — editor data ({@code AnimSequenceBase.h}:
     * {@code WITH_EDITORONLY_DATA}). Never below one, and never below the highest lane a notify
     * sits on; an empty lane an author added survives a save because it is written to the
     * editor-only segment.
     */
    private int laneCount = 1;
    private final Runnable touched;

    public NotifyLaneList(Runnable touched) {
        this.touched = touched;
    }

    /** Live view, ordered by time then lane. */
    public List<ClipDocument.Notify> notifies() {
        return notifies;
    }

    // ---- filling ----

    /** From an asset — the same instance is kept, so a document built from a clip holds its copies. */
    public void addFromEvent(NotifyEvent event) {
        notifies.add(new ClipDocument.Notify(event));
        sort();
    }

    /** Sets the lane count to what the notifies need — after filling from an asset. */
    public void fitLanes() {
        laneCount = lanesInUse();
    }

    /** Takes another list's contents — what a document's undo restore does. */
    public void copyFrom(NotifyLaneList other) {
        notifies.clear();
        notifies.addAll(other.notifies);
        laneCount = other.laneCount;
    }

    // ---- the edits ----

    public ClipDocument.Notify add(float time, String name, @Nullable CompoundTag args, int track) {
        ClipDocument.Notify notify = new ClipDocument.Notify(Math.max(0f, time), name == null ? "" : name,
                args == null ? new CompoundTag() : args.copy(), Math.max(0, track));
        notifies.add(notify);
        laneCount = Math.max(laneCount, notify.track + 1);
        sort();
        touched.run();
        return notify;
    }

    /**
     * Puts an existing notify back — what an undo does.
     *
     * <p><b>The same instance, not an equal one.</b> Other history entries hold references to it:
     * a "move this notify" entry captured the object, and if undoing the *add* and redoing it
     * produced a fresh instance, that move would afterwards be mutating something the document no
     * longer contains. It would not throw; the notify would simply stop responding to its own undo
     * history, which is exactly how an undo stack comes to disagree with the document.
     */
    public void insert(ClipDocument.Notify notify) {
        if (notifies.contains(notify)) {
            return;
        }
        notifies.add(notify);
        laneCount = Math.max(laneCount, notify.track + 1);
        sort();
        touched.run();
    }

    public boolean remove(ClipDocument.Notify notify) {
        if (!notifies.remove(notify)) {
            return false;
        }
        touched.run();
        return true;
    }

    public void move(ClipDocument.Notify notify, float time) {
        float at = Math.max(0f, time);
        if (at == notify.time) {
            return;
        }
        notify.time = at;
        sort();
        touched.run();
    }

    /** Zero makes it a point again; the window is clamped into the asset only on the way out. */
    public void setDuration(ClipDocument.Notify notify, float duration) {
        float length = Math.max(0f, duration);
        if (length == notify.duration) {
            return;
        }
        notify.duration = length;
        touched.run();
    }

    public void setTrack(ClipDocument.Notify notify, int track) {
        int lane = Math.max(0, track);
        if (lane == notify.track) {
            return;
        }
        notify.track = lane;
        laneCount = Math.max(laneCount, lane + 1);
        sort();
        touched.run();
    }

    public void setName(ClipDocument.Notify notify, String name) {
        String next = name == null ? "" : name;
        if (next.equals(notify.name)) {
            return;
        }
        notify.name = next;
        touched.run();
    }

    public void setArgs(ClipDocument.Notify notify, @Nullable CompoundTag args) {
        CompoundTag next = args == null ? new CompoundTag() : args.copy();
        if (next.equals(notify.args)) {
            return;
        }
        notify.args = next;
        touched.run();
    }

    /** A different kind is a different object; null makes the notify a named one. */
    public void setHandler(ClipDocument.Notify notify, @Nullable NotifyHandler handler) {
        if (handler == notify.handler) {
            return;
        }
        notify.handler = handler;
        touched.run();
    }

    /** A handler's own rows edited it in place; the document only learns that something changed. */
    public void handlerEdited(ClipDocument.Notify notify) {
        if (notify.handler != null) {
            touched.run();
        }
    }

    public void setWeightThreshold(ClipDocument.Notify notify, float threshold) {
        float next = Math.max(0f, threshold);
        if (next == notify.triggerWeightThreshold) {
            return;
        }
        notify.triggerWeightThreshold = next;
        touched.run();
    }

    public void setChance(ClipDocument.Notify notify, float chance) {
        float next = Math.max(0f, Math.min(1f, chance));
        if (next == notify.triggerChance) {
            return;
        }
        notify.triggerChance = next;
        touched.run();
    }

    public void setDedicatedServer(ClipDocument.Notify notify, boolean on) {
        if (on == notify.triggerOnDedicatedServer) {
            return;
        }
        notify.triggerOnDedicatedServer = on;
        touched.run();
    }

    public void setFollower(ClipDocument.Notify notify, boolean on) {
        if (on == notify.triggerOnFollower) {
            return;
        }
        notify.triggerOnFollower = on;
        touched.run();
    }

    public void setTickType(ClipDocument.Notify notify, NotifyTickType tickType) {
        NotifyTickType next = tickType == null ? NotifyTickType.QUEUED : tickType;
        if (next == notify.tickType) {
            return;
        }
        notify.tickType = next;
        touched.run();
    }

    // ---- lanes ----

    /** Lowest lane count that shows every notify: one more than the highest lane in use, at least one. */
    private int lanesInUse() {
        int lanes = 1;
        for (ClipDocument.Notify notify : notifies) {
            lanes = Math.max(lanes, notify.track + 1);
        }
        return lanes;
    }

    /** How many notify lanes the timeline shows. */
    public int laneCount() {
        return Math.max(laneCount, lanesInUse());
    }

    /** One more lane, below the last. Unreal's "Add Notify Track". */
    public int addLane() {
        laneCount = laneCount() + 1;
        touched.run();
        return laneCount - 1;
    }

    /**
     * Removes a lane and closes the gap — every notify on a later lane moves up one. Refused for
     * a lane that still carries a notify (Unreal asks first; we simply do not offer it), and for
     * the last lane standing.
     */
    public boolean removeLane(int lane) {
        if (lane < 0 || laneCount() <= 1 || lane >= laneCount()) {
            return false;
        }
        for (ClipDocument.Notify notify : notifies) {
            if (notify.track == lane) {
                return false;
            }
        }
        for (ClipDocument.Notify notify : notifies) {
            if (notify.track > lane) {
                notify.track--;
            }
        }
        laneCount = laneCount() - 1;
        sort();
        touched.run();
        return true;
    }

    /**
     * Replaces the whole list from a snapshot.
     *
     * <p><b>Snapshot/restore rather than inverse operations.</b> The timeline's undo for notifies is
     * "here is what the list looked like", which is Photon's shape — and it sidesteps the trap the
     * previous version fell into: an undo that re-created a notify left every other history entry
     * holding an object the document no longer contained, silently.
     *
     * <p>New {@link ClipDocument.Notify} instances every time, deliberately. Nothing outside a
     * single interaction may hold one across an undo, and that is easier to guarantee than to
     * remember.
     */
    public void replace(List<ClipDocument.Notify> snapshot, int lanes) {
        notifies.clear();
        for (ClipDocument.Notify notify : snapshot) {
            notifies.add(notify.copy());
        }
        laneCount = Math.max(1, lanes);
        sort();
        touched.run();
    }

    // ---- the editor-only segment ----

    /** Writes the lane count only when the author added an empty lane: the rest is implied by the notifies. */
    public void writeExtraLanes(CompoundTag editorTag, String key) {
        if (laneCount > lanesInUse()) {
            editorTag.putInt(key, laneCount);
        }
    }

    /** The inverse: a missing key means "as many as the notifies need". */
    public void readExtraLanes(@Nullable CompoundTag editorTag, String key) {
        laneCount = Math.max(lanesInUse(), editorTag == null ? 1 : editorTag.getInt(key));
    }

    private void sort() {
        notifies.sort(Comparator.comparingDouble(ClipDocument.Notify::time)
                .thenComparingInt(ClipDocument.Notify::track));
    }
}
