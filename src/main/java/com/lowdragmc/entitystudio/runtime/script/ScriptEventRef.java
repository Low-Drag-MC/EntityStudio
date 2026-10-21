package com.lowdragmc.entitystudio.runtime.script;

import org.jetbrains.annotations.Nullable;

import java.util.Map;

/**
 * <b>One of a script's own events, to be run later</b> — Unreal's delegate as {@code Create Event} makes one and
 * {@code Set Timer by Event} takes one ({@code K2Node_CreateDelegate}, {@code FTimerDynamicDelegate}): the event by
 * name and the script run that declares it, the way a delegate is a function and the object it is bound to.
 *
 * <p>Ours: the values its parameters are given, read when it was made — what Unreal's C++ binds as a payload and its
 * blueprints cannot. An event without parameters takes none.
 *
 * @param host  the run whose event it is — a script component, an ability's run; null for none
 * @param event the {@code Custom Script Event}'s name
 * @param args  what its parameters are given, by name
 */
public record ScriptEventRef(@Nullable LatentHost host, String event, Map<String, Object> args) {

    /** Bound to nothing — what an unwired Event pin hands over. */
    public static final ScriptEventRef NONE = new ScriptEventRef(null, "", Map.of());

    /** Whether it names an event of a run — Unreal's {@code IsBound}. */
    public boolean isBound() {
        return host != null && !event.isEmpty();
    }

    /**
     * Runs it there and then — inside a run of the same script under way too, as Unreal's call.
     *
     * @return false when it is bound to nothing, or the run declares no such event
     */
    public boolean call() {
        return isBound() && host.callCustomScriptEvent(event, args);
    }
}
