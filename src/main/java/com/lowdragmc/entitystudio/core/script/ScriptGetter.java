package com.lowdragmc.entitystudio.core.script;

/** How a generated table reads one property — its getter, or the field — handing the value to {@code out}. */
@FunctionalInterface
public interface ScriptGetter {

    void get(Object self, ScriptCall out);
}
