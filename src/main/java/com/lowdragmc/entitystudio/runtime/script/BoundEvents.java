package com.lowdragmc.entitystudio.runtime.script;

import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptPin;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.core.util.Thrown;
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
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * <b>What a graph bound with {@code Bind Event}</b> — Unreal's dynamic delegate bindings, which go with
 * the object that made them. Held by the graph's latent host: a script's are let go when its graph is,
 * an ability's when the run ends.
 *
 * <p>⚠️ An ability's go with its <b>run</b>, which is stricter than Unreal for a Per Actor ability: there the object is
 * the instance, which outlives End Ability — only a Per Execution one becomes garbage as it ends
 * ({@code AbilitySystemComponent_Abilities.cpp:1264-1283}), and a delegate calls only what is not garbage
 * ({@code ScriptDelegates.h:1443}) — so its bindings go on firing in its later runs and between them. Whether to follow
 * that waits on the user's word (doc 33 §35.26).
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

    private record Binding(ESEvent<?, ?> event, Object source, Object owner, Subscription subscription, Held held) {
    }

    /**
     * Whether a binding's listener may still run the node, as far as the binding goes — off once an unsubscribe of it
     * threw ({@link #release}), or its subscribe threw; a binding unsubscribed cleanly keeps it, for a broadcast already
     * under way. The graph going ends them all ({@link Life}).
     */
    private static final class Held {
        boolean on = true;
    }

    /**
     * Whether the graph that made a binding still holds what it bound — off for good once it goes ({@link #close}), for
     * every binding it ever made: still listed, or let go of cleanly before, which a broadcast under way may still call.
     * What is bound after a reopening is a new life's.
     */
    private static final class Life {
        boolean on = true;
    }

    private final List<Binding> bindings = new ArrayList<>(0);
    private boolean open = true;
    private Life life = new Life();
    /** Which machine the graph runs on — "server" or "client" — for what is said of it. */
    private final Supplier<String> side;

    /** @param side which machine the graph holding these runs on, for what is said of them */
    public BoundEvents(Supplier<String> side) {
        this.side = side;
    }

    /**
     * Binds {@code owner} to the event on the source — or leaves the binding it already has: Unreal's
     * {@code Bind Event} adds a function to a delegate once, however often it runs ({@code AddUnique}).
     * Nothing while {@link #close closed}.
     *
     * <p>⚠️ The listener asks the check it is handed before it runs anything ({@link Held}): a binding of a graph that
     * went, or whose unsubscribe or subscribe threw, may still be on its source, and one that went on running the node,
     * into a graph that is gone or the next run of an instance, is what letting it go is for.
     *
     * @param subscribe asked only for a binding that is new, with whether its listener may still run the node
     * @return whether it was new
     */
    public boolean bind(ESEvent<?, ?> event, Object source, Object owner,
                        Function<BooleanSupplier, Subscription> subscribe) {
        if (!open || isBound(event, source, owner)) {
            return false;
        }
        pruneGone();
        Held held = new Held();
        Life at = life;
        Subscription subscription;
        try {
            subscription = subscribe.apply(() -> held.on && at.on);
        } catch (Throwable e) {
            // what it put on the source before it threw — a checked one thrown sneakily too — runs nothing: no binding is
            // left to let it go
            held.on = false;
            throw e;
        }
        bindings.add(new Binding(event, source, owner, subscription, held));
        return true;
    }

    /**
     * Drops the bindings whose source is gone — an entity removed, a component whose tree was destroyed or that
     * was taken off its object. In Unreal the binding lives in the source's delegate and goes with it; here the
     * list would keep pinning it. A source that is neither is never dropped.
     *
     * <p>⚠️ Each whatever another's unsubscribe throws — a gone source is just where a mod's is likely to — said once:
     * nobody asked for this, and the binding being made goes ahead. One that threw used to stop that Bind Event there.
     */
    private void pruneGone() {
        for (int i = bindings.size() - 1; i >= 0; i--) {
            if (gone(bindings.get(i).source())) {
                Binding binding = bindings.remove(i);
                try {
                    release(binding);
                } catch (Exception | LinkageError e) {
                    said(binding, e);
                }
            }
        }
    }

    /**
     * One binding off — unsubscribed, and if that threw, no longer held: a listener its unsubscribe left on the source
     * runs nothing. One unsubscribed cleanly stays held, so a broadcast already under way still tells it — as Unreal's
     * dynamic delegate calls every handle it copied that is still bound to a live object
     * ({@code ScriptDelegates.h:1436-1447}), and as a {@code MulticastDelegate} tells the broadcast in progress (the
     * ability system's own lists skip one taken out, as Unreal's native delegates do; which our delegates should do
     * waits on the user's word).
     */
    private static void release(Binding binding) {
        boolean done = false;
        try {
            binding.subscription().close();
            done = true;
        } finally {
            if (!done) {
                binding.held().on = false;
            }
        }
    }

    /** An unsubscribe that threw, said once for this side, the event and where it threw. */
    private void said(Binding binding, Throwable e) {
        StackTraceElement[] at = e.getStackTrace();
        String event = binding.event().id();
        WarnOnce.warn("bound-event-close-threw-" + side.get() + "-" + event + "#" + e.getClass().getName() + "@"
                        + (at.length == 0 ? "?" : at[0].toString()), e,
                "unbinding '{}' threw; the rest are let go all the same", event);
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
     * <p>⚠️ Every one, whatever another's unsubscribe throws — the first throw goes to the caller once all are let go
     * (from a graph: said once, and the count reads 0, though the others did end).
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
        Throwable thrown = null;
        for (Object source : binding.sources()) {
            for (int i = bindings.size() - 1; i >= 0; i--) {
                Binding bound = bindings.get(i);
                if (bound.event() == binding.event() && bound.source() == source && bound.owner() == binding.owner()) {
                    bindings.remove(i);
                    removed++;
                    try {
                        release(bound);
                    } catch (Exception | LinkageError e) {
                        thrown = Thrown.first(thrown, e);
                    }
                }
            }
        }
        Thrown.handOn(thrown);
        return removed;
    }

    /**
     * Every binding this graph made to an event, off again — Unreal's {@code Unbind all Events from}. The event is a
     * pin, where Unreal's node is made for one dispatcher: nothing here depends on which it is before it runs.
     *
     * <p>⚠️ On every source, whatever another's unsubscribe throws — the first throw goes to the caller once all are let
     * go (from a graph: said once, and the count reads 0, though the others did end).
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
        Throwable thrown = null;
        for (Object each : sourcesOf(found, source, entity)) {
            try {
                removed += unbindAll(found, each);
            } catch (Exception | LinkageError e) {
                thrown = Thrown.first(thrown, e);
            }
        }
        Thrown.handOn(thrown);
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

    /**
     * Unreal's {@code Unbind All Events}: every binding this graph made to that event on that source — every one,
     * whatever another's unsubscribe throws, the first throw going to the caller once all are let go.
     */
    public int unbindAll(ESEvent<?, ?> event, Object source) {
        int removed = 0;
        Throwable thrown = null;
        for (int i = bindings.size() - 1; i >= 0; i--) {
            Binding binding = bindings.get(i);
            if (binding.event() == event && binding.source() == source) {
                bindings.remove(i);
                removed++;
                try {
                    release(binding);
                } catch (Exception | LinkageError e) {
                    thrown = Thrown.first(thrown, e);
                }
            }
        }
        Thrown.handOn(thrown);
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
     *
     * <p>⚠️ Every one, whatever another's unsubscribe throws — that is its event's code, another mod's too. Said once,
     * for this side and with where it threw: one that threw used to leave the rest bound, and stop whatever was letting
     * the graph go half-way (an ability's end: its grant counted active for good). Nothing the graph ever bound runs
     * after ({@link Life}) — still listed or let go of cleanly before, whatever its unsubscribe did — so a listener
     * still on its source, or one a broadcast under way still has, runs nothing from then on. (A firing a script's
     * graph queued behind its own run before that still runs, as its queue does with everything in it; an ability's
     * ended run drops it.)
     */
    public void close() {
        open = false;
        // ⚠️ the graph going is not an Unbind Event: nothing it ever bound runs again, a broadcast under way included —
        // a run's end, then the instance's next run, inside one broadcast — whether still listed or let go of cleanly
        // before; as Unreal's ended task is garbage (GameplayTask.cpp:220). (Unreal's own Bind Event goes with the
        // object, which for a Per Actor ability outlives its run — see the class)
        life.on = false;
        life = new Life();
        // the list emptied first: whatever gets past the catch below (an Error) leaves none of them listed
        List<Binding> going = List.copyOf(bindings);
        bindings.clear();
        for (Binding binding : going) {
            try {
                release(binding);
            } catch (Exception | LinkageError e) {
                said(binding, e);
            }
        }
    }

    /** Taking bindings again — a graph starting to run. */
    public void open() {
        open = true;
    }
}
