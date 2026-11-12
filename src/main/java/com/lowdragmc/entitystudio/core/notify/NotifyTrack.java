package com.lowdragmc.entitystudio.core.notify;

import java.util.function.IntFunction;

/**
 * One notify track of an asset — Unreal's {@code FAnimNotifyTrack} ({@code AnimTypes.h:541}),
 * minus the colour nobody sets.
 *
 * <p>A {@link NotifyEvent#track()} is an index into the asset's array of these; the index is also
 * the order two notifies at one instant fire in. The name is the author's — Persona starts them
 * off as {@code "1"}, {@code "2"}, … ({@code AnimTimelineTrack_Notifies.cpp:104}) and lets the
 * header be double-clicked into a text box; so do we.
 *
 * @param name what the header shows; never null, may be anything
 */
public record NotifyTrack(String name) {

    public NotifyTrack {
        name = name == null ? "" : name;
    }

    /** Persona's default: the one-based index. */
    public static String defaultName(int index) {
        return Integer.toString(index + 1);
    }

    /**
     * {@code tracks} grown to cover every track index the events use, at least one, missing
     * entries at their default names — what an asset gets when it names fewer tracks than its
     * notifies stand on.
     */
    public static NotifyTrack[] covering(NotifyTrack[] tracks, NotifyEvent[] events) {
        int needed = tracksInUse(events);
        if (tracks.length >= needed) {
            return tracks;
        }
        NotifyTrack[] grown = new NotifyTrack[needed];
        System.arraycopy(tracks, 0, grown, 0, tracks.length);
        for (int i = tracks.length; i < needed; i++) {
            grown[i] = new NotifyTrack(defaultName(i));
        }
        return grown;
    }

    /** How many tracks the events stand on: one past the highest index used, and at least one. */
    public static int tracksInUse(NotifyEvent[] events) {
        return tracksInUse(events.length, i -> events[i]);
    }

    /**
     * The same, for an asset that hands its events out one at a time rather than as an array —
     * {@code Clip} and {@code Montage} both do, and the codecs were each counting this by hand.
     */
    public static int tracksInUse(int count, IntFunction<NotifyEvent> events) {
        int needed = 1;
        for (int i = 0; i < count; i++) {
            needed = Math.max(needed, events.apply(i).track() + 1);
        }
        return needed;
    }

    /**
     * Whether {@code tracks} says nothing the notifies do not: no row past the {@code tracksInUse}
     * they stand on, and every name the default — exactly what {@link #covering} rebuilds from an
     * empty list. A file leaves such a list out, so a clip nobody added a track to is written as it
     * always was.
     */
    public static boolean isImplied(NotifyTrack[] tracks, int tracksInUse) {
        if (tracks.length > Math.max(1, tracksInUse)) {
            return false;
        }
        for (int i = 0; i < tracks.length; i++) {
            if (!tracks[i].name().equals(defaultName(i))) {
                return false;
            }
        }
        return true;
    }
}
