package com.lowdragmc.entitystudio.gui.editor.clip;

import com.lowdragmc.entitystudio.core.notify.Notify;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifyTickType;
import com.lowdragmc.entitystudio.core.notify.NotifyTrack;
import com.lowdragmc.entitystudio.gui.editor.clip.ClipDocument.NotifyItem;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * A document's notifies and their tracks: the list of {@link NotifyItem}, the named tracks, and
 * every edit the timeline makes to them — Unreal's {@code Notifies} + {@code AnimNotifyTracks}
 * pair ({@code AnimSequenceBase.h:43, 72}). {@link ClipDocument} owns one for the clip's notifies
 * and the montage document owns one for the montage's own track; the mutators are written once
 * here so the two cannot drift apart.
 *
 * <p>Every mutation calls {@code touched} — the owning document's version bump — exactly when
 * something changed and not otherwise, which is what keeps a no-op edit out of the undo history.
 *
 * <p><b>Ids are handed out here</b>, one counter per document, never reused within a session: an
 * undo that brings a notify back brings its id back, and the preview that had that window open
 * finds it again.
 */
public final class NotifyList {

    private final List<NotifyItem> notifies = new ArrayList<>();
    /** Track names, index = {@link NotifyItem#track()}. Never empty. */
    private final List<String> tracks = new ArrayList<>();
    private final Runnable touched;
    private int nextId = 1;

    public NotifyList(Runnable touched) {
        this.touched = touched;
        tracks.add(NotifyTrack.defaultName(0));
    }

    /** Live view, ordered by time then track. */
    public List<NotifyItem> notifies() {
        return notifies;
    }

    /** Live view of the track names; index is the track. */
    public List<String> trackNames() {
        return tracks;
    }

    public int trackCount() {
        return tracks.size();
    }

    public String trackName(int index) {
        return index >= 0 && index < tracks.size() ? tracks.get(index) : NotifyTrack.defaultName(index);
    }

    // ---- filling ----

    /** From an asset — the notify is copied, so a document built from a clip holds its own. */
    public void addFromEvent(NotifyEvent event) {
        notifies.add(new NotifyItem(event));
        nextId = Math.max(nextId, event.id() + 1);
        sort();
    }

    /** From an asset: its track names, then grown to cover every notify — after the notifies are in. */
    public void setTracks(NotifyTrack[] from) {
        tracks.clear();
        for (NotifyTrack track : from) {
            tracks.add(track.name());
        }
        fitTracks();
    }

    /** Grows the track list to the highest track in use, and to at least one. */
    public void fitTracks() {
        int needed = 1;
        for (NotifyItem notify : notifies) {
            needed = Math.max(needed, notify.track + 1);
        }
        while (tracks.size() < needed) {
            tracks.add(NotifyTrack.defaultName(tracks.size()));
        }
    }

    /** Takes another list's contents — what a document's undo restore does. */
    public void copyFrom(NotifyList other) {
        notifies.clear();
        notifies.addAll(other.notifies);
        tracks.clear();
        tracks.addAll(other.tracks);
        nextId = Math.max(nextId, other.nextId);
    }

    // ---- the edits ----

    /**
     * Places a notify. A state gets Persona's default width ({@link NotifyEvent#MIN_STATE_DURATION})
     * and is dragged wider from there; a track beyond the last is created up to it.
     */
    public NotifyItem add(float time, int track, Notify notify) {
        int lane = Math.max(0, track);
        float duration = notify.kind() == NotifyKind.STATE ? NotifyEvent.MIN_STATE_DURATION : 0f;
        NotifyItem item = new NotifyItem(nextId++, Math.max(0f, time), duration, lane, notify);
        notifies.add(item);
        while (tracks.size() <= lane) {
            tracks.add(NotifyTrack.defaultName(tracks.size()));
        }
        sort();
        touched.run();
        return item;
    }

    public boolean remove(NotifyItem notify) {
        if (!notifies.remove(notify)) {
            return false;
        }
        touched.run();
        return true;
    }

    public void move(NotifyItem notify, float time) {
        float at = Math.max(0f, time);
        if (at == notify.time) {
            return;
        }
        notify.time = at;
        sort();
        touched.run();
    }

    /** A state keeps at least Persona's minimum; an instant ignores this altogether. */
    public void setDuration(NotifyItem notify, float duration) {
        if (!notify.isState()) {
            return;
        }
        float length = Math.max(NotifyEvent.MIN_STATE_DURATION, duration);
        if (length == notify.duration) {
            return;
        }
        notify.duration = length;
        touched.run();
    }

    public void setTrack(NotifyItem notify, int track) {
        int lane = Math.max(0, Math.min(track, tracks.size() - 1));
        if (lane == notify.track) {
            return;
        }
        notify.track = lane;
        sort();
        touched.run();
    }

    /**
     * Swaps the notify for another — "Replace with Notify...". The kind may change; the duration
     * follows it (a state gets the minimum width if it had none, an instant drops its width).
     */
    public void replaceNotify(NotifyItem notify, Notify replacement) {
        if (replacement == null || replacement == notify.notify) {
            return;
        }
        notify.notify = replacement;
        if (replacement.kind() == NotifyKind.STATE) {
            notify.duration = Math.max(notify.duration, NotifyEvent.MIN_STATE_DURATION);
        } else {
            notify.duration = 0f;
        }
        touched.run();
    }

    /** The notify's own rows edited it in place; the document only learns that something changed. */
    public void notifyEdited(NotifyItem notify) {
        touched.run();
    }

    /** Retypes the name of a relabelable notify; false when this notify has no name to retype. */
    public boolean relabel(NotifyItem notify, String label) {
        if (!notify.notify.canRelabel()) {
            return false;
        }
        if (notify.notify.relabel(label == null ? "" : label)) {
            touched.run();
        }
        return true;
    }

    public void setWeightThreshold(NotifyItem notify, float threshold) {
        float next = Math.max(0f, threshold);
        if (next == notify.triggerWeightThreshold) {
            return;
        }
        notify.triggerWeightThreshold = next;
        touched.run();
    }

    public void setChance(NotifyItem notify, float chance) {
        float next = Math.max(0f, Math.min(1f, chance));
        if (next == notify.triggerChance) {
            return;
        }
        notify.triggerChance = next;
        touched.run();
    }

    public void setDedicatedServer(NotifyItem notify, boolean on) {
        if (on == notify.triggerOnDedicatedServer) {
            return;
        }
        notify.triggerOnDedicatedServer = on;
        touched.run();
    }

    public void setFollower(NotifyItem notify, boolean on) {
        if (on == notify.triggerOnFollower) {
            return;
        }
        notify.triggerOnFollower = on;
        touched.run();
    }

    public void setTickType(NotifyItem notify, NotifyTickType tickType) {
        NotifyTickType next = tickType == null ? NotifyTickType.QUEUED : tickType;
        if (next == notify.tickType) {
            return;
        }
        notify.tickType = next;
        touched.run();
    }

    public void setFireInEditor(NotifyItem notify, boolean on) {
        if (on == notify.fireInEditor) {
            return;
        }
        notify.fireInEditor = on;
        touched.run();
    }

    /** The bar's colour; {@code 0} hands it back to the type. */
    public void setColor(NotifyItem notify, int argb) {
        if (argb == notify.color) {
            return;
        }
        notify.color = argb;
        touched.run();
    }

    // ---- tracks ----

    /** One more track, below the last — Persona's "Add Notify Track". */
    public int addTrack() {
        tracks.add(NotifyTrack.defaultName(tracks.size()));
        touched.run();
        return tracks.size() - 1;
    }

    /**
     * A new track at {@code at}, everything from there down moved one further — Persona's
     * "Insert Notify Track" ({@code AnimTimelineTrack_NotifiesPanel.cpp:166-197}).
     */
    public int insertTrack(int at) {
        int index = Math.max(0, Math.min(at, tracks.size()));
        for (NotifyItem notify : notifies) {
            if (notify.track >= index) {
                notify.track++;
            }
        }
        tracks.add(index, NotifyTrack.defaultName(index));
        sort();
        touched.run();
        return index;
    }

    /**
     * Removes a track and closes the gap. Refused for the last track standing, and — unless
     * {@code withNotifies} — for one that still carries a notify.
     *
     * @return whether it was removed
     */
    public boolean removeTrack(int index, boolean withNotifies) {
        if (index < 0 || index >= tracks.size() || tracks.size() <= 1) {
            return false;
        }
        boolean occupied = false;
        for (NotifyItem notify : notifies) {
            if (notify.track == index) {
                occupied = true;
                break;
            }
        }
        if (occupied && !withNotifies) {
            return false;
        }
        notifies.removeIf(notify -> notify.track == index);
        for (NotifyItem notify : notifies) {
            if (notify.track > index) {
                notify.track--;
            }
        }
        tracks.remove(index);
        sort();
        touched.run();
        return true;
    }

    /** Whether a track carries any notify — what decides whether removing it needs a confirmation. */
    public boolean isTrackOccupied(int index) {
        for (NotifyItem notify : notifies) {
            if (notify.track == index) {
                return true;
            }
        }
        return false;
    }

    public void renameTrack(int index, String name) {
        if (index < 0 || index >= tracks.size()) {
            return;
        }
        String next = name == null ? "" : name.trim();
        if (next.equals(tracks.get(index))) {
            return;
        }
        tracks.set(index, next);
        touched.run();
    }

    // ---- snapshots and lookups ----

    /**
     * Replaces the whole list from a snapshot.
     *
     * <p><b>Snapshot/restore rather than inverse operations.</b> The timeline's undo for notifies is
     * "here is what the list looked like", which is Photon's shape — and it sidesteps the trap the
     * previous version fell into: an undo that re-created a notify left every other history entry
     * holding an object the document no longer contained, silently.
     *
     * <p>New {@link NotifyItem} instances every time, deliberately. Nothing outside a single
     * interaction may hold one across an undo, and that is easier to guarantee than to remember.
     */
    public void replace(List<NotifyItem> snapshot, List<String> trackNames) {
        notifies.clear();
        for (NotifyItem notify : snapshot) {
            notifies.add(notify.copy());
            nextId = Math.max(nextId, notify.id + 1);
        }
        tracks.clear();
        tracks.addAll(trackNames);
        if (tracks.isEmpty()) {
            tracks.add(NotifyTrack.defaultName(0));
        }
        fitTracks();
        sort();
        touched.run();
    }

    /** The item with this {@link NotifyEvent#id()}, or null — how a preview's delivery finds its bar. */
    @Nullable
    public NotifyItem byId(int id) {
        for (NotifyItem notify : notifies) {
            if (notify.id == id) {
                return notify;
            }
        }
        return null;
    }

    /** Every distinct name a relabelable notify in this document carries — Persona's list of existing skeleton notifies. */
    public Set<String> usedNames() {
        Set<String> names = new LinkedHashSet<>();
        for (NotifyItem notify : notifies) {
            if (notify.notify.canRelabel() && !notify.label().isEmpty()) {
                names.add(notify.label());
            }
        }
        return names;
    }

    // ---- out to the asset ----

    /** The events, clamped into {@code length}. */
    public NotifyEvent[] toEvents(float length) {
        NotifyEvent[] events = new NotifyEvent[notifies.size()];
        for (int i = 0; i < events.length; i++) {
            events[i] = notifies.get(i).toEvent(length);
        }
        return events;
    }

    public NotifyTrack[] toTracks() {
        NotifyTrack[] out = new NotifyTrack[tracks.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = new NotifyTrack(tracks.get(i));
        }
        return out;
    }

    private void sort() {
        notifies.sort(Comparator.comparingDouble(NotifyItem::time).thenComparingInt(NotifyItem::track));
    }
}
