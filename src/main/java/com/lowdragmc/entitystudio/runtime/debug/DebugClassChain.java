package com.lowdragmc.entitystudio.runtime.debug;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * <b>The order a component's debuggers are shown in</b> — base class first, the way Unity's Inspector
 * shows a component whose editor extends another's.
 *
 * <p>Both registries resolve through this — what the server reads off a component
 * ({@link ComponentReadings}) and what a client draws for it — so the two can never disagree about
 * whether something registered for {@code MovementComponent} applies to a
 * {@code CharacterMovementComponent}.
 *
 * <p>The rule: from the top of the class's superclass chain down to the class itself; at each level
 * first the interfaces that level adds (a super-interface before the interfaces extending it), then
 * the class. An interface met again further down is not repeated — it belongs where it first came in.
 */
public final class DebugClassChain {

    private DebugClassChain() {
    }

    /** {@code type}, its superclasses and every interface any of them implements, base first. */
    public static List<Class<?>> of(Class<?> type) {
        List<Class<?>> classes = new ArrayList<>();
        for (Class<?> at = type; at != null && at != Object.class; at = at.getSuperclass()) {
            classes.add(at);
        }
        Set<Class<?>> chain = new LinkedHashSet<>();
        for (int i = classes.size() - 1; i >= 0; i--) {
            Class<?> level = classes.get(i);
            for (Class<?> declared : level.getInterfaces()) {
                addInterface(declared, chain);
            }
            chain.add(level);
        }
        return List.copyOf(chain);
    }

    private static void addInterface(Class<?> type, Set<Class<?>> into) {
        if (into.contains(type)) {
            return;
        }
        for (Class<?> parent : type.getInterfaces()) {
            addInterface(parent, into);
        }
        into.add(type);
    }
}
