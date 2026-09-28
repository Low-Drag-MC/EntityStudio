package com.lowdragmc.entitystudio.core.script;

import org.jetbrains.annotations.Nullable;

/**
 * How a generated table calls one method: a direct call, the way Unreal's UHT thunk is one
 * ({@code DEFINE_FUNCTION}). {@code self} is null for a static method; the result is null for a void one.
 */
@FunctionalInterface
public interface ScriptInvoker {

    @Nullable
    Object invoke(@Nullable Object self, ScriptArgs args);
}
