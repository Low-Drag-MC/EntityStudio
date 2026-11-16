package com.lowdragmc.entitystudio.runtime.script.member;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * The enums a graph can carry a value of: every enum a script member takes, gives back or exposes. What an Enum
 * Constant node offers, so a graph can write the value a member's answer is compared with.
 */
public final class ScriptEnums {

    private ScriptEnums() {}

    @Nullable
    private static volatile Map<String, Class<?>> byName;

    /** Every one, by simple name. */
    public static List<Class<?>> all() {
        return List.copyOf(catalogue().values());
    }

    /** The enum of this fully-qualified name, if a member uses it. */
    @Nullable
    public static Class<?> byName(String name) {
        return catalogue().get(name);
    }

    /** {@code type}'s constant called {@code name}, or null when it has none of that name. */
    @Nullable
    public static Object constant(@Nullable Class<?> type, String name) {
        if (type == null || !type.isEnum()) {
            return null;
        }
        for (Object constant : type.getEnumConstants()) {
            if (((Enum<?>) constant).name().equals(name)) {
                return constant;
            }
        }
        return null;
    }

    private static Map<String, Class<?>> catalogue() {
        Map<String, Class<?>> known = byName;
        if (known == null) {
            List<Class<?>> found = new ArrayList<>();
            for (ScriptMembers.ClassMembers members : ScriptMembers.all()) {
                for (MemberFunction function : members.functions()) {
                    function.params().forEach(param -> collect(found, param.type()));
                    if (function.result() != null) {
                        collect(found, function.result().type());
                    }
                }
                members.properties().forEach(property -> collect(found, property.type()));
            }
            found.sort(Comparator.comparing(Class::getSimpleName));
            known = new LinkedHashMap<>();
            for (Class<?> type : found) {
                known.put(type.getName(), type);
            }
            byName = known;
        }
        return known;
    }

    private static void collect(List<Class<?>> found, Class<?> type) {
        if (type.isEnum() && !found.contains(type)) {
            found.add(type);
        }
    }
}
