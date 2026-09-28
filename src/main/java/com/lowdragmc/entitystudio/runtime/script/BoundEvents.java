package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.event.ESEvent;
import com.lowdragmc.entitystudio.runtime.event.ESEvents;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTarget;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.world.entity.Entity;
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
 *
 * <p>From a script (doc 47) these are the run's own — the graph's bindings, which its host holds — with no target pin
 * ({@code BuiltInMemberTargets}).
 */
@ScriptClass(category = "es_event")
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
    private boolean open = true;

    /**
     * Binds {@code owner} to the event on the source — or leaves the binding it already has: Unreal's
     * {@code Bind Event} adds a function to a delegate once, however often it runs ({@code AddUnique}).
     * Nothing while {@link #close closed}.
     *
     * @param subscribe asked only for a binding that is new
     * @return whether it was new
     */
    public boolean bind(ESEvent<?, ?> event, Object source, Object owner, Supplier<Subscription> subscribe) {
        if (!open || isBound(event, source, owner)) {
            return false;
        }
        pruneGone();
        bindings.add(new Binding(event, source, owner, subscribe.get()));
        return true;
    }

    /**
     * Drops the bindings whose source is gone — an entity removed, a component whose tree was destroyed or that
     * was taken off its object. In Unreal the binding lives in the source's delegate and goes with it; here the
     * list would keep pinning it. A source that is neither is never dropped.
     */
    private void pruneGone() {
        for (int i = bindings.size() - 1; i >= 0; i--) {
            if (gone(bindings.get(i).source())) {
                bindings.remove(i).subscription().close();
            }
        }
    }

    private static boolean gone(Object source) {
        if (source instanceof Entity entity) {
            return entity.isRemoved();
        }
        if (source instanceof ESComponent component) {
            ESObject owner = component.owner();
            PrefabInstance tree = owner == null ? null : owner.tree();
            return tree == null || tree.isDestroyed();
        }
        return false;
    }

    /**
     * What one Bind Event bound, off again, by the Binding it handed back — Unreal's {@code Unbind Event from}, which
     * names the event and the dispatcher where this takes the handle, as Clear Timer by Handle does. Nothing for a
     * binding already let go.
     *
     * @param binding what Bind Event handed back
     * @return how many listenings ended
     */
    @ScriptCallable(name = "unbindEvent")
    public int unbind(Handle binding) {
        if (binding == null || !binding.isSet()) {
            return 0;
        }
        int removed = 0;
        for (Object source : binding.sources()) {
            for (int i = bindings.size() - 1; i >= 0; i--) {
                Binding bound = bindings.get(i);
                if (bound.event() == binding.event() && bound.source() == source && bound.owner() == binding.owner()) {
                    bindings.remove(i).subscription().close();
                    removed++;
                }
            }
        }
        return removed;
    }

    /**
     * Every binding this graph made to an event, off again — Unreal's {@code Unbind all Events from}. The event is a
     * pin, where Unreal's node is made for one dispatcher: nothing here depends on which it is before it runs.
     *
     * @param event  the event
     * @param source the object, or component, the event is on; unwired, this script's object
     * @param entity for an event on an entity, the entity; unwired, the one the source rides
     * @return how many listenings ended
     */
    @ScriptCallable
    public int unbindAllEvents(@ScriptPin(kind = "event") String event, @ScriptPin(defaultToSelf = true) ESTarget source,
                               Entity entity) {
        ESEvent<?, ?> found = ESEvents.byId(event);
        if (found == null) {
            WarnOnce.warn("event-node-none:Unbind All Events:" + event,
                    "Unbind All Events names no registered event ('{}')", event);
            return 0;
        }
        int removed = 0;
        for (Object each : sourcesOf(found, source, entity)) {
            removed += unbindAll(found, each);
        }
        return removed;
    }

    /**
     * What an event is listened to on — the Event nodes' and Unbind All Events' one rule. For an event on an entity,
     * {@code entity}, else the entity {@code target}'s tree rides; otherwise {@code target} itself when it is the kind
     * the event is on, else every source of it the event finds on {@code target}'s object.
     *
     * @param target what the target pin names, as {@code ScriptTargets.aimedAt} reads it: unwired, the script's object
     */
    public static List<Object> sourcesOf(ESEvent<?, ?> event, @Nullable ESTarget target, @Nullable Entity entity) {
        if (event.sourceType() == Entity.class || Entity.class.isAssignableFrom(event.sourceType())) {
            if (entity == null) {
                ESObject object = target == null ? null : target.targetObject();
                PrefabInstance tree = object == null ? null : object.tree();
                entity = tree == null ? null : tree.host();
            }
            return entity == null ? List.of() : List.of(entity);
        }
        if (target != null && event.sourceType().isInstance(target)) {
            return List.of(target);
        }
        ESObject object = target == null ? null : target.targetObject();
        return object == null ? List.of() : event.locateUnchecked(object, "");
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

    /** How many bindings are held — one per node and source. */
    public int size() {
        return bindings.size();
    }

    /** Whether it takes bindings — false from {@link #close} until {@link #open}. */
    public boolean isOpen() {
        return open;
    }

    /**
     * Everything off, and nothing more taken until {@link #open}: the graph is going, and what its teardown —
     * {@code End Play}, {@code On End Ability} — binds would outlive it, firing into a graph that is not there.
     */
    public void close() {
        open = false;
        for (Binding binding : bindings) {
            binding.subscription().close();
        }
        bindings.clear();
    }

    /** Taking bindings again — a graph starting to run. */
    public void open() {
        open = true;
    }
}
