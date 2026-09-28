package com.lowdragmc.entitystudio.core.script;

/** How a generated table writes one property — its setter, or the field — with argument 0 of {@code in}. */
@FunctionalInterface
public interface ScriptSetter {

    void set(Object self, ScriptCall in);
}
