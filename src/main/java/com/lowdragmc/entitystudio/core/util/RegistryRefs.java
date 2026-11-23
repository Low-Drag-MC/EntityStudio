package com.lowdragmc.entitystudio.core.util;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.Nullable;

/**
 * How the resource browser spells something registered from Java, and back: a picker or a drag from the panel stores
 * {@code built-in(registered:es:damage)} — {@code IResourcePath.getPathWithType}'s {@code "%s(%s)"} around
 * {@code BuiltinResourceProvider}'s {@code "<provider>:<name>"} — and every registry is keyed by the bare id.
 *
 * <p>Spelled out here because the browser's classes are the editor's, and the registries are asked on a dedicated
 * server too. Every registry's own lookup takes both spellings.
 */
public final class RegistryRefs {

    private static final String BUILTIN_PREFIX = "built-in(";

    /** The folder the registries are listed in, and the name of the editor's built-in provider that lists it. */
    public static final String FOLDER = "registered";

    public static final String PROVIDER_NAME = FOLDER;

    public static final String REGISTRY_PROVIDER = FOLDER + ":";

    private static final String PANEL_PREFIX = BUILTIN_PREFIX + REGISTRY_PROVIDER;

    private static final int MEMO_LIMIT = 4096;
    private static final Map<String, String> BARE = new ConcurrentHashMap<>();

    private RegistryRefs() {}

    /** What a pick from the panel stores for {@code id}. */
    public static String panelRef(String id) {
        return PANEL_PREFIX + id + ")";
    }

    public static boolean isPanelRef(@Nullable String ref) {
        return ref != null
                && ref.length() > PANEL_PREFIX.length() + 1
                && ref.startsWith(PANEL_PREFIX)
                && ref.endsWith(")");
    }

    /** The registry's spelling of a reference — the bare id; anything else as it is. */
    public static String bareId(String ref) {
        if (ref == null || !ref.startsWith(BUILTIN_PREFIX) || !ref.endsWith(")")) {
            return ref;
        }
        // asked every frame with the same few references (an input node's action, a rig node's rig)
        String bare = BARE.get(ref);
        if (bare == null) {
            // the provider's name comes first; left on, nothing picked from the panel resolved
            int from = ref.startsWith(PANEL_PREFIX) ? PANEL_PREFIX.length() : BUILTIN_PREFIX.length();
            bare = ref.substring(from, ref.length() - 1);
            if (BARE.size() < MEMO_LIMIT) {
                BARE.put(ref, bare);
            }
        }
        return bare;
    }

    /** {@code id} as a picker stores it. */
    public static String pickerRef(String id) {
        return panelRef(id);
    }
}
