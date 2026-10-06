package com.lowdragmc.entitystudio.core.util;

/**
 * <b>Something destroyed while others may still hold it</b> — what Unreal's garbage flag says of an actor or a component
 * ({@code MarkAsGarbage}): still in memory, but every weak pointer to it reads null from then on
 * ({@code FWeakObjectPtr::Get}, {@code WeakObjectPtr.h:215-218}). What holds one weakly asks — a source object does
 * ({@code EffectContext.liveSource}) — and a mod's own objects implement it to take part.
 */
public interface Destroyable {

    /** Whether it has been destroyed: as good as gone from then on. */
    boolean isDestroyed();
}
