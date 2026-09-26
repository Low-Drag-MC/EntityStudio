package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

/**
 * <b>A custom script event, as something to bind</b> — Unreal's {@code FScriptDelegate}: whoever runs it and
 * the name of the event. What a {@code Custom Script Event}'s red pin and {@code Create Event} hand to
 * {@code Bind Event}; from Java, {@link #of} or {@link #on}.
 *
 * <p>Two delegates are the same binding when they name the same event on the same host — what
 * {@code Unbind Event} takes off, as Unreal compares object and function name.
 *
 * @param host  what runs it: a script component, an ability's run; null for {@link #NONE}
 * @param event the {@code Custom Script Event}'s name
 */
public record ScriptDelegate(@Nullable LatentHost host, String event) {

    /** Bound to nothing — Unreal's unbound delegate. Running it does nothing. */
    public static final ScriptDelegate NONE = new ScriptDelegate(null, "");

    public ScriptDelegate {
        event = event == null ? "" : event;
    }

    /** The event named {@code event} on {@code host}. */
    public static ScriptDelegate of(LatentHost host, String event) {
        return host == null || event == null || event.isEmpty() ? NONE : new ScriptDelegate(host, event);
    }

    /**
     * The event named {@code event} on a target: that exact script, or — an object — the first of its scripts
     * that declares it. {@link #NONE} when none does.
     */
    public static ScriptDelegate on(@Nullable ESTarget target, String event) {
        if (target == null || event == null || event.isEmpty()) {
            return NONE;
        }
        if (target instanceof ScriptComponent script) {
            return new ScriptDelegate(script, event);
        }
        ESObject object = target.targetObject();
        if (object != null) {
            for (ESComponent component : object.components()) {
                if (component instanceof ScriptComponent script && script.declaresCustomScriptEvent(event)) {
                    return new ScriptDelegate(script, event);
                }
            }
        }
        return NONE;
    }

    /** Unreal's {@code IsBound}. */
    public boolean isBound() {
        return host != null && !event.isEmpty();
    }

    /**
     * Runs the event with {@code args} by parameter name — Unreal's {@code ExecuteIfBound}.
     *
     * @return whether the host declares the event; false for {@link #NONE}
     */
    public boolean execute(@Nullable Map<String, Object> args) {
        return isBound() && host.callCustomScriptEvent(event, args == null ? Map.of() : args);
    }

    @Override
    public String toString() {
        return isBound() ? "ScriptDelegate(" + event + " on " + host + ")" : "ScriptDelegate(none)";
    }
}
