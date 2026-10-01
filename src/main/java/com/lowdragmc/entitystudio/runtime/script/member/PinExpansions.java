package com.lowdragmc.entitystudio.runtime.script.member;

import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * <b>Which parameter types are drawn as more than one pin</b> — by Java type, as {@link PinTypes} keeps which pin a type
 * rides on. A mod registers its own types here and nowhere else.
 */
public final class PinExpansions {

    private static final Map<Class<?>, PinExpansion<?>> EXPANSIONS = new ConcurrentHashMap<>();

    private PinExpansions() {
    }

    /** {@code type}'s parameters are drawn as {@code expansion} says, from now on. */
    public static <T> void register(Class<T> type, PinExpansion<T> expansion) {
        EXPANSIONS.put(type, expansion);
    }

    /** How a parameter of {@code type} is drawn, or null for one pin. */
    @Nullable
    public static PinExpansion<?> of(Class<?> type) {
        return EXPANSIONS.get(type);
    }

    /**
     * Whether {@code type} is, or extends, a type drawn as more than one pin — a kind of modifier, of instant effect.
     * Its properties are the pins of the node that takes it; nothing hands a value of it to a wire, so it has no Get,
     * Set or Break of its own ({@link ScriptMembers#byCategory}).
     */
    public static boolean expands(Class<?> type) {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            if (EXPANSIONS.containsKey(c)) {
                return true;
            }
        }
        return false;
    }

    /**
     * What one of {@code param}'s pins is saved under — so two expanded parameters never share a pin. ⚠️ Not a dot:
     * LDLib2 names a sub-port {@code parent.child}.
     */
    public static String pinId(String param, String pin) {
        return param + "/" + pin;
    }
}
