package com.lowdragmc.entitystudio.core.script;

import org.jetbrains.annotations.Nullable;

/** How a generated table reads one property: its getter, or the field. */
@FunctionalInterface
public interface ScriptGetter {

    @Nullable
    Object get(Object self);
}
