package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * <b>What a graph bound with {@code Bind Event}</b> — Unreal's dynamic delegate bindings, which go with
 * the object that made them. Held by the graph's latent host: a script's are let go when its graph is,
 * an ability's when the run ends.
 *
 * <p>A binding is one node listening to one event on one source: a firing runs that node again, at its
 * {@code On Fired} pin.
 */
public final class BoundEvents {

    /**
     * What one run of a {@code Bind Event} bound — the event, on which sources, for which node — as
     * {@code Unbind Event} takes it back: a handle, as a timer's is. {@link #NONE} bound nothing.
     */
    public record Handle(@Nullable ESEvent<?, ?> event, List<Object> sources, @Nullable Object owner) {

        public static final Handle NONE = new Handle(null, List.of(), null);

        public Handle {
            sources = List.copyOf(sources);
        }

        public boolean isSet() {
            return event != null && owner != null && !sources.isEmpty();
        }
    }

    private record Binding(ESEvent<?, ?> event, Object source, Object owner, Subscription subscription) {
    }

    private final List<Binding> bindings = new ArrayList<>(0);

    /**
     * Binds {@code owner} to the event on the source — or leaves the binding it already has: Unreal's
     * {@code Bind Event} adds a function to a delegate once, however often it runs ({@code AddUnique}).
     *
     * @param subscribe asked only for a binding that is new
     * @return whether it was new
     */
    public boolean bind(ESEvent<?, ?> event, Object source, Object owner, Supplier<Subscription> subscribe) {
        if (isBound(event, source, owner)) {
            return false;
        }
        bindings.add(new Binding(event, source, owner, subscribe.get()));
        return true;
    }

    /** Unreal's {@code Unbind Event}: what one {@code Bind Event} run bound, off again. */
    public int unbind(Handle handle) {
        if (handle == null || !handle.isSet()) {
            return 0;
        }
        int removed = 0;
        for (Object source : handle.sources()) {
            for (int i = bindings.size() - 1; i >= 0; i--) {
                Binding binding = bindings.get(i);
                if (binding.event() == handle.event() && binding.source() == source && binding.owner() == handle.owner()) {
                    bindings.remove(i).subscription().close();
                    removed++;
                }
            }
        }
        return removed;
    }

    /** Unreal's {@code Unbind All Events}: every binding this graph made to that event on that source. */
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

    /** Whether {@code owner} listens to the event on the source — Unreal's {@code IsAlreadyBound}. */
    public boolean isBound(ESEvent<?, ?> event, Object source, Object owner) {
        for (Binding binding : bindings) {
            if (binding.event() == event && binding.source() == source && binding.owner() == owner) {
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
