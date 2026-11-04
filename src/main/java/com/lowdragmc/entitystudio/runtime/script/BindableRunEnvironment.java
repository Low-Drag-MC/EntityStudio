package com.lowdragmc.entitystudio.runtime.script;

import org.jetbrains.annotations.Nullable;

/**
 * A run environment an {@link EsScriptRunner} binds each run's context into — a script's ({@link EsScriptEnv}), an
 * Animation Blueprint's Event Graph's, whose environment also carries the animation instance it writes.
 */
public interface BindableRunEnvironment extends ScriptRunEnvironment {

    /** Binds the context of the run about to start; null as it ends. */
    void bind(@Nullable ScriptContext context);

    /** The context bound now, or null between runs. */
    @Nullable
    ScriptContext context();
}
