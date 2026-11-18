package com.lowdragmc.entitystudio.runtime.sequence;

import java.util.function.Function;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * A kind of {@link SequenceTrack}: how it is saved, and what plays it. Registered in {@link SequenceTrackTypes}, by us
 * and by any add-on, so a track nobody here wrote is saved and played the same way as ours.
 *
 * <p>What plays it is made per side. Most tracks act where their target is the authority (a server for an entity, the
 * client for a prefab only it has), and say so themselves by returning null from the factory elsewhere; a track that
 * only a client can play (a camera cut) has its factory set by the client's setup, and a server never loads the class.
 */
public final class SequenceTrackType<T extends SequenceTrack> {

    /** Makes what plays {@code track} for one playback, or null when this side has nothing to do for it. */
    @FunctionalInterface
    public interface Factory<T extends SequenceTrack> {
        @Nullable
        TrackRuntime start(T track, TrackContext context);
    }

    private final String id;
    private final Class<T> trackClass;
    private final Function<T, CompoundTag> writer;
    private final Function<CompoundTag, T> reader;

    @Nullable
    private volatile Factory<T> common;

    @Nullable
    private volatile Factory<T> client;

    private volatile boolean late;

    public SequenceTrackType(
            String id, Class<T> trackClass, Function<T, CompoundTag> writer, Function<CompoundTag, T> reader) {
        this.id = id;
        this.trackClass = trackClass;
        this.writer = writer;
        this.reader = reader;
    }

    /** As it is written in a file: {@code namespace:path}. */
    public String id() {
        return id;
    }

    /** What plays it on either side. */
    public SequenceTrackType<T> playedBy(Factory<T> factory) {
        this.common = factory;
        return this;
    }

    /** What plays it on a client, instead of {@link #playedBy}: set from the client's setup. */
    public SequenceTrackType<T> playedOnClientBy(Factory<T> factory) {
        this.client = factory;
        return this;
    }

    /**
     * Played after every binding's tracks that are not: for one that reads what the others have just written (a
     * look-at turns its target from where the transform track put it, towards where another binding's put that one).
     */
    public SequenceTrackType<T> playedLate() {
        this.late = true;
        return this;
    }

    public boolean isLate() {
        return late;
    }

    public CompoundTag write(SequenceTrack track) {
        return writer.apply(trackClass.cast(track));
    }

    public T read(CompoundTag tag) {
        return reader.apply(tag);
    }

    @Nullable
    TrackRuntime start(SequenceTrack track, TrackContext context) {
        Factory<T> factory = context.isClient() && client != null ? client : common;
        return factory == null ? null : factory.start(trackClass.cast(track), context);
    }
}
