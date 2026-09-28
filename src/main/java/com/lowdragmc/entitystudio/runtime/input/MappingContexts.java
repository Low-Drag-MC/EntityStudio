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
    /** Whether every change since the stack last took them wanted held keys left alone — see {@link #add}. */
    private static boolean ignoreHeldKeys = true;

    private MappingContexts() {
    }

    /** Unreal's {@code AddMappingContext}. */
    public static void add(String contextRef) {
        add(contextRef, true);
    }

    /**
     * Unreal's {@code AddMappingContext}, with its {@code FModifyContextOptions::bIgnoreAllPressedKeysUntilRelease}:
     * on, a key already down as the context takes effect means nothing to an on/off action it binds until it has
     * been let go.
     */
    public static synchronized void add(String contextRef, boolean ignoreHeldKeys) {
        if (contextRef != null && !contextRef.isEmpty()) {
            REQUESTED.merge(contextRef, 1, Integer::sum);
            MappingContexts.ignoreHeldKeys &= ignoreHeldKeys;
        }
    }

    /** Unreal's {@code RemoveMappingContext}: one of the times it was added; removing one never added does nothing. */
    public static void remove(String contextRef) {
        remove(contextRef, true);
    }

    /**
     * The same, with {@code bIgnoreAllPressedKeysUntilRelease}: on, a key already down as the context goes means
     * nothing to what it binds underneath until it has been let go — the click that put an aim down is not also
     * a swing.
     */
    public static synchronized void remove(String contextRef, boolean ignoreHeldKeys) {
        Integer count = contextRef == null ? null : REQUESTED.get(contextRef);
        if (count == null) {
            return;
        }
        MappingContexts.ignoreHeldKeys &= ignoreHeldKeys;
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

    /** Whether the changes since the last call all wanted held keys left alone; on again after. */
    public static synchronized boolean takeIgnoreHeldKeys() {
        boolean ignore = ignoreHeldKeys;
        ignoreHeldKeys = true;
        return ignore;
    }

    public static synchronized void clear() {
        REQUESTED.clear();
        ignoreHeldKeys = true;
    }
}
