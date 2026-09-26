package com.lowdragmc.entitystudio.runtime.event;

import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.kilagraph.graph.type.KGTypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * <b>An event a class declares</b> — Unreal's {@code BlueprintAssignable} multicast delegate property, and
 * the reflection that lets a Blueprint find it: what it is called, what it hands over, and how a listener is
 * added to one object that has it.
 *
 * <p>Declared once, as a {@code static final} on the class that raises it, and registered in {@link ESEvents}.
 * From then on it needs no code anywhere else: a script's {@code Event} node lists it, its values become
 * the node's pins, and {@code Bind Event} can hear it on any object — Unreal's component-bound event
 * ({@code UK2Node_ComponentBoundEvent}) and {@code Bind Event to} ({@code UK2Node_AddDelegate}) over one
 * declaration.
 *
 * <p>The payload is one object per firing — usually a record — and the pins are read off it by the
 * {@link Param params}; a Java listener takes the object itself.
 *
 * @param <S> what raises it: a component, an entity, a montage player
 * @param <P> what one firing hands over
 */
public final class ESEvent<S, P> {

    /**
     * How a listener is added to one source — most wrap the source's own delegate. {@code options} are the
     * values a script's node gave the event's {@link Filter#narrowsSubscription() narrowing} filters, for a
     * source that can answer them itself (an input component asked for one action).
     */
    @FunctionalInterface
    public interface Subscriber<S, P> {
        Subscription subscribe(S source, Map<String, String> options, Consumer<? super P> listener);
    }

    /**
     * <b>Which sources a script on {@code listener} hears</b> — Unreal's "the component this event is bound
     * to", for a script that is a component itself: its own object's, the tree's, the entity its tree rides.
     */
    public interface Locator<S> {
        /**
         * The sources, narrowed to objects named {@code objectName} when the locator takes a name and it is
         * not blank.
         */
        void locate(ESObject listener, String objectName, List<S> into);

        /**
         * Something that changes whenever {@link #locate} may answer differently — compared with
         * {@code equals} before the sources are looked for again.
         */
        Object memo(ESObject listener);

        /** Whether a node's object name means anything to it. */
        default boolean takesObjectName() {
            return false;
        }
    }

    /** One value a firing hands over — one output pin, of {@code type}. */
    public record Param<P>(String name, TypeHandle type, String label, Function<? super P, ?> value) {
    }

    /**
     * An option on the node that narrows which firings run it — an overlap's volume, a hit's window, a tag.
     * Blank accepts everything.
     *
     * @param narrowsSubscription whether the {@link Subscriber} takes the value itself, so the source only
     *                            raises what was asked for; the check is still made afterwards
     */
    public record Filter<P>(String name, String label, FilterKind kind, BiPredicate<String, ? super P> accepts,
                            boolean narrowsSubscription) {

        public boolean test(@Nullable String option, P payload) {
            return option == null || option.isEmpty() || accepts.test(option, payload);
        }
    }

    /**
     * A payload that carries the time it covers — a frame's input, a tick's root motion. A script run
     * started by it reports that time as its delta; any other run's is zero, as an event has no duration.
     */
    public interface Timed {
        float deltaSeconds();
    }

    /** What editor a filter's option gets. */
    public enum FilterKind {
        TEXT,
        GAMEPLAY_TAG,
        MONTAGE,
        INPUT_ACTION
    }

    /**
     * What was already happening when a listener arrived, owed to it once it has begun — Unreal's
     * {@code UpdateInitialOverlaps}, which tells a freshly spawned actor what it already overlaps after its
     * {@code BeginPlay}.
     *
     * @param open      what is under way on a source now
     * @param stillOpen whether one of those is, when it is finally told
     */
    public record Replay<S, P>(Function<S, List<P>> open, BiPredicate<S, P> stillOpen) {
    }

    private final String id;
    private final String label;
    private final Class<S> sourceType;
    private final Class<P> payloadType;
    private final Subscriber<S, P> subscriber;
    private final Locator<S> locator;
    private final List<Param<P>> params;
    private final List<Filter<P>> filters;
    @Nullable
    private final Replay<S, P> replay;
    @Nullable
    private final ESEvent<?, ?> closes;
    private final String docs;

    private ESEvent(Builder<S, P> builder) {
        this.id = builder.id;
        this.label = builder.label;
        this.docs = builder.docs;
        this.sourceType = builder.sourceType;
        this.payloadType = builder.payloadType;
        this.subscriber = builder.subscriber;
        this.locator = builder.locator;
        this.params = List.copyOf(builder.params);
        this.filters = List.copyOf(builder.filters);
        this.replay = builder.replay;
        this.closes = builder.closes;
    }

    /**
     * Starts a declaration.
     *
     * @param id    namespaced and stable — what a saved node names; {@code entitystudio:collider/begin_overlap}
     * @param label the translation key of its name — ⚠️ a literal at the call site, so the lang check sees it
     */
    public static <S, P> Builder<S, P> builder(String id, String label, Class<S> sourceType, Class<P> payloadType) {
        return new Builder<>(id, label, sourceType, payloadType);
    }

    public String id() {
        return id;
    }

    public String label() {
        return label;
    }

    /**
     * Where its documentation lives: {@code <docs>.tooltip}, {@code <docs>.desc.N} and {@code <docs>.out.<param>},
     * as a node's panel reads them. Empty for an event with none.
     */
    public String docs() {
        return docs;
    }

    public Class<S> sourceType() {
        return sourceType;
    }

    public Class<P> payloadType() {
        return payloadType;
    }

    public Locator<S> locator() {
        return locator;
    }

    public List<Param<P>> params() {
        return params;
    }

    public List<Filter<P>> filters() {
        return filters;
    }

    @Nullable
    public Replay<S, P> replay() {
        return replay;
    }

    /** The event whose firings this one ends — an end overlap closes a begin overlap. */
    @Nullable
    public ESEvent<?, ?> closes() {
        return closes;
    }

    /** Hears every firing on {@code source}. */
    public Subscription listen(S source, Consumer<? super P> listener) {
        return subscriber.subscribe(source, Map.of(), listener);
    }

    /** Hears the firings on {@code source} the given filter options ask for. */
    public Subscription listen(S source, Map<String, String> options, Consumer<? super P> listener) {
        return subscriber.subscribe(source, options, filtered(options, listener));
    }

    /** Whether every filter lets {@code payload} through, with the options a node gave them. */
    public boolean accepts(Map<String, String> options, Object payload) {
        if (!payloadType.isInstance(payload)) {
            return false;
        }
        P typed = payloadType.cast(payload);
        for (Filter<P> filter : filters) {
            if (!filter.test(options.get(filter.name()), typed)) {
                return false;
            }
        }
        return true;
    }

    /** Typed for a caller that holds the source as an {@code Object}. */
    @SuppressWarnings("unchecked")
    public Subscription listenUnchecked(Object source, Map<String, String> options, Consumer<Object> listener) {
        return listen((S) source, options, (Consumer<? super P>) listener);
    }

    /** The sources a script on {@code listener} hears, as objects. */
    @SuppressWarnings("unchecked")
    public List<Object> locateUnchecked(ESObject listener, String objectName) {
        List<S> found = new ArrayList<>(2);
        locator.locate(listener, objectName, found);
        return (List<Object>) (List<?>) found;
    }

    private Consumer<? super P> filtered(Map<String, String> options, Consumer<? super P> listener) {
        if (filters.isEmpty() || options.isEmpty()) {
            return listener;
        }
        return payload -> {
            if (accepts(options, payload)) {
                listener.accept(payload);
            }
        };
    }

    @Nullable
    public Param<P> param(String name) {
        for (Param<P> param : params) {
            if (param.name().equals(name)) {
                return param;
            }
        }
        return null;
    }

    @Override
    public String toString() {
        return "ESEvent(" + id + ")";
    }

    public static final class Builder<S, P> {
        private final String id;
        private final String label;
        private final Class<S> sourceType;
        private final Class<P> payloadType;
        private Subscriber<S, P> subscriber;
        private Locator<S> locator;
        private final List<Param<P>> params = new ArrayList<>();
        private final List<Filter<P>> filters = new ArrayList<>();
        @Nullable
        private Replay<S, P> replay;
        @Nullable
        private ESEvent<?, ?> closes;
        private String docs = "";

        private Builder(String id, String label, Class<S> sourceType, Class<P> payloadType) {
            this.id = id;
            this.label = label;
            this.sourceType = sourceType;
            this.payloadType = payloadType;
        }

        /** How a listener is added — see {@link Subscriber}. */
        public Builder<S, P> subscriber(Subscriber<S, P> subscriber) {
            this.subscriber = subscriber;
            return this;
        }

        /** The common case: the source holds a delegate for it. */
        public Builder<S, P> delegate(Function<? super S, com.lowdragmc.entitystudio.core.util.MulticastDelegate<P>> delegate) {
            this.subscriber = (source, options, listener) -> delegate.apply(source).add(listener);
            return this;
        }

        public Builder<S, P> locator(Locator<S> locator) {
            this.locator = locator;
            return this;
        }

        /**
         * One value a firing hands over, as a pin of the value's own type.
         *
         * @param label ⚠️ a literal translation key, for the lang check
         */
        public Builder<S, P> param(String name, Class<?> type, String label, Function<? super P, ?> value) {
            // the handle an annotated pin of that type gets, so a pin reads the same on every node
            return param(name, KGTypeHandles.handleFor(type), label, value);
        }

        /** The same, as a pin of a named type — a gameplay tag is a string to Java and a tag to a graph. */
        public Builder<S, P> param(String name, TypeHandle type, String label, Function<? super P, ?> value) {
            params.add(new Param<>(name, type, label, value));
            return this;
        }

        /** An option that narrows which firings a node hears — see {@link Filter}. */
        public Builder<S, P> filter(String name, String label, FilterKind kind, BiPredicate<String, ? super P> accepts) {
            filters.add(new Filter<>(name, label, kind, accepts, false));
            return this;
        }

        /** The same, handed to the {@link Subscriber} too, for a source that raises only what was asked for. */
        public Builder<S, P> narrowingFilter(String name, String label, FilterKind kind,
                                             BiPredicate<String, ? super P> accepts) {
            filters.add(new Filter<>(name, label, kind, accepts, true));
            return this;
        }

        public Builder<S, P> replay(Function<S, List<P>> open, BiPredicate<S, P> stillOpen) {
            this.replay = new Replay<>(open, stillOpen);
            return this;
        }

        /** This event ends firings of {@code begin} — one still owed by its {@link Replay} is dropped unheard. */
        public Builder<S, P> closes(ESEvent<?, ?> begin) {
            this.closes = begin;
            return this;
        }

        /** Where its documentation lives — see {@link ESEvent#docs()}. */
        public Builder<S, P> docs(String prefix) {
            this.docs = prefix;
            return this;
        }

        public ESEvent<S, P> build() {
            if (subscriber == null || locator == null) {
                throw new IllegalStateException(id + " needs a subscriber and a locator");
            }
            return new ESEvent<>(this);
        }
    }
}
