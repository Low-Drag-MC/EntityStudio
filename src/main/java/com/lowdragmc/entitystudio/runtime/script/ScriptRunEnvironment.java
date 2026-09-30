package com.lowdragmc.entitystudio.runtime.script;

import org.jetbrains.annotations.Nullable;

/**
 * <b>An executor's environment that is a run a script member can be called from</b> — a script's
 * ({@link EsScriptEnv}), and an Animation Blueprint's Event Graph's, which hands its members a context whose object
 * is the blueprint's and whose extra is the animation instance it drives. What {@link EsScriptEnv#contextOf} asks, so
 * a member node aims and gates the same way in either.
 */
public interface ScriptRunEnvironment {

    /** The run's context, or null between runs — which is when an editor draws pins. */
    @Nullable
    ScriptContext scriptContext();
}
