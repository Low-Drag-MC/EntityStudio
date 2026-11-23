package com.lowdragmc.entitystudio.core.util;

import org.jetbrains.annotations.Nullable;

/**
 * How the resource browser spells something registered from Java, and back: a picker or a drag from the panel stores
 * {@code built-in(registered:es:damage)} — {@code IResourcePath.getPathWithType}'s {@code "%s(%s)"} around
 * {@code BuiltinResourceProvider}'s {@code "<provider>:<name>"} — and every registry is keyed by the bare id.
 *
 * <p>Spelled out here because the browser's classes are the editor's, and the registries are asked on a dedicated
 * server too. Every registry's own lookup takes both spellings, so neither the picker nor a caller has to know which
 * one it holds.
 */
public final class RegistryRefs {

    private static final String BUILTIN_PREFIX = "built-in(";

    /** The folder the registries are listed in, and the name of the editor's built-in provider that lists it. */
    public static final String FOLDER = "registered";

    public static final String PROVIDER_NAME = FOLDER;

    public static final String REGISTRY_PROVIDER = FOLDER + ":";

    private RegistryRefs() {}

    /** What a pick from the panel stores for something registered under {@code id}: {@link #bareId}'s other side. */
    public static String panelRef(String id) {
        return BUILTIN_PREFIX + REGISTRY_PROVIDER + id + ")";
    }

    /** Whether {@code ref} is {@link #panelRef}'s spelling: something registered, as the panel names it. */
    public static boolean isPanelRef(@Nullable String ref) {
        return ref != null && ref.startsWith(BUILTIN_PREFIX + REGISTRY_PROVIDER) && ref.endsWith(")");
    }

    /** The registry's spelling of a reference — the bare id; anything else as it is. */
    public static String bareId(String ref) {
        if (ref != null && ref.startsWith(BUILTIN_PREFIX) && ref.endsWith(")")) {
            String path = ref.substring(BUILTIN_PREFIX.length(), ref.length() - 1);
            // the provider's name comes first; left on, nothing picked from the panel resolved
            return path.startsWith(REGISTRY_PROVIDER) ? path.substring(REGISTRY_PROVIDER.length()) : path;
        }
        return ref;
    }

    /** {@code id} as a picker stores it. */
    public static String pickerRef(String id) {
        return BUILTIN_PREFIX + REGISTRY_PROVIDER + id + ")";
    }
}
