package com.lowdragmc.entitystudio.core.script;

import org.jetbrains.annotations.Nullable;

/** How a generated table writes one property: its setter, or the field. */
@FunctionalInterface
public interface ScriptSetter {

    void set(Object self, @Nullable Object value);
}
