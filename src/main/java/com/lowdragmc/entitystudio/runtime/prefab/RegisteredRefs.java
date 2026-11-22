package com.lowdragmc.entitystudio.runtime.prefab;

/**
 * How the asset library's {@value #FOLDER} folder names what Java registered — an effect, an ability, an attribute
 * set, a sequence: {@code built-in(registered:<id>)}. LDLib2 names a built-in by its provider then its name
 * ({@code BuiltinResourceProvider.createSubPath}) and wraps that in {@code built-in(…)}
 * ({@code IResourcePath.getPathWithType}); a picker stores that. Spelled out here because those are editor classes and
 * a reference is read on a dedicated server too.
 */
public final class RegisteredRefs {

    /** The folder, and the name of the built-in provider that lists it. */
    public static final String FOLDER = "registered";

    private static final String BUILTIN = "built-in(";
    private static final String IN_FOLDER = FOLDER + ":";

    private RegisteredRefs() {}

    /** {@code id} as the asset library's picker names it. */
    public static String pickerRef(String id) {
        return BUILTIN + IN_FOLDER + id + ")";
    }

    /**
     * The registry id a reference names: the picker's spelling unwrapped, and a bare id as it is. A built-in without
     * the folder ({@code built-in(es:damage)}) is unwrapped too, the spelling written by hand and in older files.
     */
    public static String idOf(String ref) {
        if (!ref.startsWith(BUILTIN) || !ref.endsWith(")")) {
            return ref;
        }
        String inner = ref.substring(BUILTIN.length(), ref.length() - 1);
        return inner.startsWith(IN_FOLDER) ? inner.substring(IN_FOLDER.length()) : inner;
    }
}
