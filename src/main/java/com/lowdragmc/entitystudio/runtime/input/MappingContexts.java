package com.lowdragmc.entitystudio.runtime.input;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * <b>Input contexts asked for at run time</b> — Unreal's {@code UEnhancedInputLocalPlayerSubsystem::AddMappingContext}
 * and {@code RemoveMappingContext}, which a Blueprint calls to change what the keys mean for a while: an ability
 * that aims adds a context in which the mouse buttons confirm and cancel, and removes it when it ends.
 *
 * <p>Beside {@link InputContextComponent}, which asks for one for as long as a prefab runs; the client adds both to
 * the same stack ({@code ESClientInput}). Counted as that stack is: a context added twice is removed twice.
 *
 * <p>⚠️ The local player's alone, on the machine with the keyboard — a request made anywhere else is not one, and
 * the node says as much by doing nothing there. Cleared when the client leaves its world, as the stack is.
 */
public final class MappingContexts {

    private static final Map<String, Integer> REQUESTED = new LinkedHashMap<>();

    private MappingContexts() {
    }

    /** Unreal's {@code AddMappingContext}. */
    public static synchronized void add(String contextRef) {
        if (contextRef != null && !contextRef.isEmpty()) {
            REQUESTED.merge(contextRef, 1, Integer::sum);
        }
    }

    /** Unreal's {@code RemoveMappingContext}: one of the times it was added; removing one never added does nothing. */
    public static synchronized void remove(String contextRef) {
        Integer count = contextRef == null ? null : REQUESTED.get(contextRef);
        if (count == null) {
            return;
        }
        if (count <= 1) {
            REQUESTED.remove(contextRef);
        } else {
            REQUESTED.put(contextRef, count - 1);
        }
    }

    /** Each context asked for, with how many times. */
    public static synchronized void forEach(BiConsumer<String, Integer> action) {
        REQUESTED.forEach(action);
    }

    public static synchronized boolean isAdded(String contextRef) {
        return REQUESTED.containsKey(contextRef);
    }

    public static synchronized void clear() {
        REQUESTED.clear();
    }
}
