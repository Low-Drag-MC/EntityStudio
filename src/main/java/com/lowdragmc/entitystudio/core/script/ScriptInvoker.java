package com.lowdragmc.entitystudio.core.script;

import org.jetbrains.annotations.Nullable;

/**
 * How a generated table calls one method: a direct call, reading its arguments from the {@link ScriptCall} and
 * handing it the result — the way Unreal's UHT thunk is one ({@code DEFINE_FUNCTION}). {@code self} is null for a
 * static method.
 */
@FunctionalInterface
public interface ScriptInvoker {

    void invoke(@Nullable Object self, ScriptCall call);
}
