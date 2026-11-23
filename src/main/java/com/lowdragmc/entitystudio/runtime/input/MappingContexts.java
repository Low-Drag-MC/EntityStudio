package com.lowdragmc.entitystudio.runtime.input;

import com.lowdragmc.entitystudio.core.util.RegistryRefs;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * Input contexts asked for at run time — Unreal's {@code UEnhancedInputLocalPlayerSubsystem::AddMappingContext} and
 * {@code RemoveMappingContext}: an ability that aims adds a context in which the mouse buttons confirm and cancel,
 * and removes it when it ends.
 *
 * <p>Beside {@link InputContextComponent}, which asks for one while a prefab runs; the client adds both to the same
 * stack ({@code ESClientInput}). Counted like that stack: a context added twice is removed twice.
 *
 * <p>The local player's alone, on the machine with the keyboard; the node does nothing anywhere else. Cleared when the
 * client leaves its world, as the stack is.
 */
public final class MappingContexts {

    private static final Map<String, Integer> REQUESTED = new LinkedHashMap<>();
    /** Whether every change since the stack last took them wanted held keys left alone — see {@link #add}. */
    private static boolean ignoreHeldKeys = true;

    private MappingContexts() {}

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
            // one key however it was picked, so a remove by the other spelling finds it
            REQUESTED.merge(RegistryRefs.bareId(contextRef), 1, Integer::sum);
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
        String key = RegistryRefs.bareId(contextRef);
        Integer count = key == null ? null : REQUESTED.get(key);
        if (count == null) {
            return;
        }
        MappingContexts.ignoreHeldKeys &= ignoreHeldKeys;
        if (count <= 1) {
            REQUESTED.remove(key);
        } else {
            REQUESTED.put(key, count - 1);
        }
    }

    /** Each context asked for, with how many times. */
    public static synchronized void forEach(BiConsumer<String, Integer> action) {
        REQUESTED.forEach(action);
    }

    public static synchronized boolean isAdded(String contextRef) {
        return REQUESTED.containsKey(RegistryRefs.bareId(contextRef));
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
