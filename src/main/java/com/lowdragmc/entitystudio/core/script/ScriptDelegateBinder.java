package com.lowdragmc.entitystudio.core.script;

import com.lowdragmc.entitystudio.core.util.Subscription;

import java.util.function.Consumer;

/**
 * How a generated table adds a listener to one {@link ScriptDelegate} of an object — Unreal's
 * {@code AddDynamic} on the proxy's delegate, which the async node's expansion makes for each of them.
 */
@FunctionalInterface
public interface ScriptDelegateBinder {

    /** Adds {@code listener} to {@code self}'s delegate; what it hands back takes it out again. */
    Subscription bind(Object self, Consumer<Object> listener);
}
