package com.lowdragmc.entitystudio.core.util;

/**
 * How the resource browser spells something registered from Java, and back: a picker or a drag from the panel stores
 * {@code built-in(registered:es:damage)} — {@code IResourcePath.getPathWithType}'s {@code "%s(%s)"} around
 * {@code BuiltinResourceProvider}'s {@code "<provider>:<name>"} — and every registry is keyed by the bare id.
 *
 * <p>Spelled out here because the browser's classes are the editor's, and the registries are asked on a dedicated
 * server too.
 */
public final class RegistryRefs {

    private static final String BUILTIN_PREFIX = "built-in(";

    /** The name the editor's registry providers go by ({@code RegistryBuiltinProvider("registered", …)}). */
    public static final String REGISTRY_PROVIDER = "registered:";

    private RegistryRefs() {}

    /** The registry's spelling of a reference — the bare id; anything else as it is. */
    public static String bareId(String ref) {
        if (ref != null && ref.startsWith(BUILTIN_PREFIX) && ref.endsWith(")")) {
            String path = ref.substring(BUILTIN_PREFIX.length(), ref.length() - 1);
            // the provider's name comes first; left on, nothing picked from the panel resolved
            return path.startsWith(REGISTRY_PROVIDER) ? path.substring(REGISTRY_PROVIDER.length()) : path;
        }
        return ref;
    }
}
