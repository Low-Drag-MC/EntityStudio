package com.lowdragmc.entitystudio.runtime.event;

import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.jetbrains.annotations.Nullable;

/**
 * <b>An event heard, from Java, on whatever a script on an object would hear it on</b> — what
 * {@link ESEvent#bind} hands back: the {@code Event} node's subscription without the graph. The sources are the
 * event's locator's answer for the listener — its own object's component, the named object's, the tree's, the
 * entity the tree rides.
 *
 * <pre>{@code
 * // in a component of your own
 * private ESEventBinding<Overlap> overlaps;
 *
 * public void onEnable() {
 *     // the volume on the object named Blade — the overlap event's "volume" filter
 *     overlaps = ColliderComponent.ON_COMPONENT_BEGIN_OVERLAP.bind(owner, "", Map.of("volume", "Blade"),
 *             this::onBladeOverlap);
 * }
 *
 * public void updateTick(float dt) {
 *     overlaps.refresh();   // a collider added or removed since is found — nothing happens when nothing moved
 * }
 *
 * public void onDisable() {
 *     overlaps.close();
 * }
 * }</pre>
 *
 * <p>A source found is told at once what is already under way on it, where the event says what that is
 * ({@link ESEvent.Replay}) — a script is told after its {@code Begin Play}; Java is ready when it binds.
 */
public final class ESEventBinding<P> implements Subscription {

    private record Bound(Object source, Subscription subscription) {}

    private final ESEvent<?, P> event;
    private final ESObject listener;
    private final String objectName;
    private final Map<String, String> filterValues;
    private final Consumer<? super P> handler;
    private final List<Bound> bound = new ArrayList<>(1);

    @Nullable
    private Object memo;

    private boolean closed;

    ESEventBinding(
            ESEvent<?, P> event,
            ESObject listener,
            String objectName,
            Map<String, String> filterValues,
            Consumer<? super P> handler) {
        this.event = event;
        this.listener = listener;
        this.objectName = objectName == null ? "" : objectName;
        this.filterValues = Map.copyOf(filterValues);
        this.handler = handler;
        refresh();
    }

    public ESEvent<?, P> event() {
        return event;
    }

    /** What it is listening on right now. */
    public List<Object> sources() {
        List<Object> sources = new ArrayList<>(bound.size());
        for (Bound one : bound) {
            sources.add(one.source());
        }
        return sources;
    }

    public boolean isClosed() {
        return closed;
    }

    /**
     * Looks for the sources again when what they are found from has moved — the tree changed shape, the entity
     * got another mount — keeping those still there, so nothing is told twice. Call it where the listener
     * ticks; it costs one comparison when nothing moved.
     */
    public void refresh() {
        if (closed) {
            return;
        }
        Object now = event.locator().memo(listener);
        if (now.equals(memo)) {
            return;
        }
        memo = now;
        List<Bound> kept = new ArrayList<>(bound.size());
        for (Object source : event.locateUnchecked(listener, objectName)) {
            Bound had = take(source);
            if (had != null) {
                kept.add(had);
                continue;
            }
            kept.add(new Bound(source, event.listenUnchecked(source, filterValues, this::deliver)));
            replay(source);
        }
        for (Bound gone : bound) {
            gone.subscription().close();
        }
        bound.clear();
        bound.addAll(kept);
    }

    @Nullable
    private Bound take(Object source) {
        for (int i = 0; i < bound.size(); i++) {
            if (bound.get(i).source() == source) {
                return bound.remove(i);
            }
        }
        return null;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void replay(Object source) {
        ESEvent.Replay replay = event.replay();
        if (replay == null) {
            return;
        }
        for (Object payload : (List<Object>) replay.open().apply(source)) {
            if (event.accepts(filterValues, payload)) {
                deliver(payload);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private void deliver(Object payload) {
        if (!closed) {
            handler.accept((P) payload);
        }
    }

    /** Stops hearing it anywhere. Closing twice is harmless. */
    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        for (Bound one : bound) {
            one.subscription().close();
        }
        bound.clear();
    }
}
