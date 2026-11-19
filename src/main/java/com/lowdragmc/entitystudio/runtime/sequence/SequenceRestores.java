package com.lowdragmc.entitystudio.runtime.sequence;

import com.google.common.collect.MapMaker;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * What a thing was before any playback changed it, for the tracks that put it back when they finish. Kept from the
 * first playback that changes it until the last one is over: playbacks that overlap on one thing each remembering what
 * they found would have the second remember what the first had just written, and leave that behind for good.
 *
 * <p>Things are told apart by identity, not {@code equals}: an entity equals any other of its network id, which in
 * single player is its own copy on the other side.
 *
 * @implNote Unreal's pre-animated state ({@code FPreAnimatedStateStorage}): captured once, restored when the last
 *     thing animating it lets go.
 */
public final class SequenceRestores {

    private SequenceRestores() {}

    private static final class Entry {
        final Object before;
        int holders;

        Entry(Object before) {
            this.before = before;
        }
    }

    private static final Map<Object, Map<String, Entry>> BEFORE =
            new MapMaker().weakKeys().makeMap();

    /**
     * One more playback is about to change {@code what} of {@code owner}.
     *
     * @param now what it is this moment; asked only of the first to change it
     */
    public static void capture(Object owner, String what, Supplier<?> now) {
        synchronized (BEFORE) {
            Map<String, Entry> of = BEFORE.computeIfAbsent(owner, key -> new HashMap<>());
            Entry entry = of.get(what);
            if (entry == null) {
                entry = new Entry(now.get());
                of.put(what, entry);
            }
            entry.holders++;
        }
    }

    /**
     * A playback that captured {@code what} of {@code owner} is over.
     *
     * @return what it was before any playback changed it, to be put back; null while another still changes it
     */
    @Nullable
    @SuppressWarnings("unchecked")
    public static <T> T release(Object owner, String what) {
        synchronized (BEFORE) {
            Map<String, Entry> of = BEFORE.get(owner);
            Entry entry = of == null ? null : of.get(what);
            if (entry == null || --entry.holders > 0) {
                return null;
            }
            of.remove(what);
            if (of.isEmpty()) {
                BEFORE.remove(owner);
            }
            return (T) entry.before;
        }
    }
}
