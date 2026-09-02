package com.lowdragmc.entitystudio.core.notify;

import java.util.function.Supplier;

/**
 * The identity of a kind of {@link NotifyHandler} — what a clip file names, and what an editor's
 * kind menu lists.
 *
 * <p>The sibling of {@code LayeredMoveType}, minus the wire index: a notify never travels between
 * two machines, so its handler is saved by <b>id</b> and never by position. What the two share is
 * the reason for existing at all — a handler is data an author placed on a clip, and data has to say
 * what it is before anything can read it back.
 *
 * <p>Unreal's equivalent is the {@code UAnimNotify} subclass: {@code FAnimNotifyEvent::Notify} is an
 * <i>instanced</i> object of some class, and the class is what gets serialised beside the instance's
 * properties ({@code AnimTypes.h:302-306}). Without reflection over subclasses this is the same
 * pairing spelled out — a factory for the class, a registry for the name.
 */
public final class NotifyHandlerType<T extends NotifyHandler> {

    private final String id;
    private final Supplier<T> factory;

    NotifyHandlerType(String id, Supplier<T> factory) {
        this.id = id;
        this.factory = factory;
    }

    /** Namespaced and stable — {@code "es:script"}. What a clip file stores. */
    public String id() {
        return id;
    }

    /** A fresh instance at its declared defaults, for the editor's "add" and the codec's "read". */
    public T create() {
        return factory.get();
    }

    @Override
    public String toString() {
        return id;
    }
}
