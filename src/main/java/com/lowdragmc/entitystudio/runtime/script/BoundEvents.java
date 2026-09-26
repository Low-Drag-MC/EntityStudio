package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>What a graph bound with {@code Bind Event}</b> — Unreal's dynamic delegate bindings, which go with
 * the object that made them. Held by the graph's latent host: a script's are let go when its graph is,
 * an ability's when the run ends.
 */
public final class BoundEvents {

    private record Binding(ESEvent<?, ?> event, Object source, ScriptDelegate handler, Subscription subscription) {
    }

    private final List<Binding> bindings = new ArrayList<>(0);

    /**
     * Keeps a binding — or, when the same delegate is already bound to the same event on the same source,
     * lets the new one go: Unreal's {@code Bind Event} adds a function to a delegate once, however often it
     * runs ({@code AddUnique}).
     *
     * @return whether it was new
     */
    public boolean bind(ESEvent<?, ?> event, Object source, ScriptDelegate handler, Subscription subscription) {
        for (Binding binding : bindings) {
            if (binding.event() == event && binding.source() == source && binding.handler().equals(handler)) {
                subscription.close();
                return false;
            }
        }
        bindings.add(new Binding(event, source, handler, subscription));
        return true;
    }

    /** Unreal's {@code Unbind Event}: that delegate off that event on that source. */
    public boolean unbind(ESEvent<?, ?> event, Object source, ScriptDelegate handler) {
        for (int i = 0; i < bindings.size(); i++) {
            Binding binding = bindings.get(i);
            if (binding.event() == event && binding.source() == source && binding.handler().equals(handler)) {
                bindings.remove(i).subscription().close();
                return true;
            }
        }
        return false;
    }

    /** Unreal's {@code Unbind All Events}: every delegate this graph bound to that event on that source. */
    public int unbindAll(ESEvent<?, ?> event, Object source) {
        int removed = 0;
        for (int i = bindings.size() - 1; i >= 0; i--) {
            Binding binding = bindings.get(i);
            if (binding.event() == event && binding.source() == source) {
                bindings.remove(i).subscription().close();
                removed++;
            }
        }
        return removed;
    }

    /** Whether {@code handler} is bound to the event on the source — Unreal's {@code IsAlreadyBound}. */
    public boolean isBound(ESEvent<?, ?> event, Object source, ScriptDelegate handler) {
        for (Binding binding : bindings) {
            if (binding.event() == event && binding.source() == source && binding.handler().equals(handler)) {
                return true;
            }
        }
        return false;
    }

    public boolean isEmpty() {
        return bindings.isEmpty();
    }

    /** Everything off — the graph is going. */
    public void clear() {
        for (Binding binding : bindings) {
            binding.subscription().close();
        }
        bindings.clear();
    }
}
