package com.lowdragmc.entitystudio.runtime.event;

import com.lowdragmc.entitystudio.core.util.MulticastDelegate;
import com.lowdragmc.entitystudio.core.util.Subscription;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.kilagraph.graph.type.KGTypeHandles;
import com.lowdragmc.kilagraph.graph.util.NodeDescriptionUI;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * <b>An event a class declares</b> — Unreal's {@code BlueprintAssignable} multicast delegate property, and
 * the reflection that lets a Blueprint find it: what it is called, what it hands over, how a listener is
 * added to one object that has it, and what an author reads to know what it is for.
 *
 * <p>Declared once, as a {@code static final} on the class that raises it, and registered in {@link ESEvents}.
 * From then on it needs no code anywhere else: a script's {@code Event} node lists it, its values become
 * the node's pins, its filters the node's filter pins, and {@code Bind Event} can hear it on any object —
 * Unreal's component-bound event ({@code UK2Node_ComponentBoundEvent}) and a run-time binding over one
 * declaration. Java hears it with {@link #listen}.
 *
 * <p>The payload is one object per firing — usually a record — and the pins are read off it by the
 * {@link Param params}; a Java listener takes the object itself.
 *
 * <pre>{@code
 * // a component of another mod, raising an event of its own
 * public class ChargeComponent extends ESComponent {
 *     public record Charged(float level) {}
 *
 *     private final transient MulticastDelegate<Charged> charged = new MulticastDelegate<>();
 *
 *     public static final ESEvent<ChargeComponent, Charged> ON_CHARGED = ESEvent
 *             .builder("mymod:charge/charged", "mymod.event.charged", ChargeComponent.class, Charged.class)
 *             .docs("mymod.event.charged")           // .tooltip, .desc.N, .out.level
 *             .category("mymod.event.category.charge")
 *             .providedBy("mymod.event.provider.charge")
 *             .side(ESEvent.Side.SERVER)
 *             .delegate(charge -> charge.charged)
 *             .locator(ESEventLocators.onObject(ChargeComponent.class))
 *             .param("level", Float.class, "mymod.event.param.level", Charged::level)
 *             .description(ui -> ui.note(Component.translatable("mymod.event.charged.note")))
 *             .build();
 *
 *     void charge(float level) {
 *         charged.broadcast(new Charged(level));   // every Event node and Bind Event on it hears this
 *     }
 * }
 *
 * // from the mod's setup
 * ESEvents.register(ChargeComponent.ON_CHARGED);
 *
 * // and heard from Java, where a script on the object would hear it
 * ESEventBinding<Charged> binding = ChargeComponent.ON_CHARGED.bind(object, charged -> ...);
 * }</pre>
 *
 * @param <S> what raises it: a component, an entity, a montage player
 * @param <P> what one firing hands over
 */
public final class ESEvent<S, P> {

    /** How a listener is added to one source — most wrap the source's own delegate ({@link Builder#delegate}). */
    @FunctionalInterface
    public interface Subscriber<S, P> {
        Subscription subscribe(S source, Consumer<? super P> listener);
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

        /** Where it looks, for the event's documentation — "on this script's own object". */
        default Component describe() {
            return Component.translatable("es.event.locator.custom");
        }
    }

    /** One value a firing hands over — one output pin, of {@code type}. */
    public record Param<P>(String name, TypeHandle type, String label, Function<? super P, ?> value) {}

    /**
     * A pin on the node that narrows which firings run it — an overlap's volume, a hit's window, a tag. Read
     * when the firing arrives, so it can be wired like any other input; blank accepts everything.
     *
     * @param type the pin's type — any whose value is a string: text, a gameplay tag, an asset reference, a
     *             montage filter; it says which editor the unwired pin gets
     */
    public record Filter<P>(String name, String label, TypeHandle type, BiPredicate<String, ? super P> accepts) {

        public boolean test(@Nullable String value, P payload) {
            return value == null || value.isEmpty() || accepts.test(value, payload);
        }
    }

    /**
     * A payload that carries the time it covers — a frame's input, a tick's root motion. A script run
     * started by it reports that time as its delta; any other run's is zero, as an event has no duration.
     */
    public interface Timed {
        float deltaSeconds();
    }

    /** Which machines raise it — what an author has to know before counting on it in a script. */
    public enum Side {
        /** Every copy of the entity raises it — the server's and every client's. */
        BOTH("es.event.side.both"),
        /** Only the server does — damage, the ability system's decisions. */
        SERVER("es.event.side.server"),
        /** The machines that simulate the body — the server, and the client of the player steering it. */
        SIMULATING("es.event.side.simulating"),
        /** Only clients do — what is drawn. */
        CLIENT("es.event.side.client"),
        /** Only the client of the player who controls the entity — input, a reticle. */
        LOCAL("es.event.side.local");

        private final String key;

        Side(String key) {
            this.key = key;
        }

        public String translationKey() {
            return key;
        }
    }

    /**
     * What was already happening when a listener arrived, owed to it once it has begun — Unreal's
     * {@code UpdateInitialOverlaps}, which tells a freshly spawned actor what it already overlaps after its
     * {@code BeginPlay}.
     *
     * @param open      what is under way on a source now
     * @param stillOpen whether one of those is, when it is finally told
     */
    public record Replay<S, P>(Function<S, List<P>> open, BiPredicate<S, P> stillOpen) {}

    /** The outputs the {@code Event} and {@code Bind Event} nodes have beside the event's values. */
    private static final Set<String> NODE_OUTPUTS = Set.of("next", "onFired", "binding", "bound");

    private final String id;
    private final String label;
    private final String docs;
    private final String category;

    @Nullable
    private final String providedBy;

    private final Side side;

    @Nullable
    private final Consumer<NodeDescriptionUI> description;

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

    private ESEvent(Builder<S, P> builder) {
        this.id = builder.id;
        this.label = builder.label;
        this.docs = builder.docs;
        this.category = builder.category;
        this.providedBy = builder.providedBy;
        this.side = builder.side;
        this.description = builder.description;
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
     * Where its documentation lives: {@code <docs>.tooltip}, {@code <docs>.desc.N}, {@code <docs>.out.<param>}
     * and {@code <docs>.filter.<filter>}, as a node's panel reads them. Empty for an event with none.
     */
    public String docs() {
        return docs;
    }

    /** The translation key of the group the event list files it under — "Collision", "Montage". */
    public String category() {
        return category;
    }

    /** The translation key naming what raises it — "A Collider component"; null to say the source type. */
    @Nullable
    public String providedBy() {
        return providedBy;
    }

    public Side side() {
        return side;
    }

    /** The long description its declaration writes into the panel, after the generated parts; null for none. */
    @Nullable
    public Consumer<NodeDescriptionUI> description() {
        return description;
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

    // ---- listening, from Java ----

    /** Hears every firing on {@code source}. Close the subscription to stop. */
    public Subscription listen(S source, Consumer<? super P> listener) {
        return subscriber.subscribe(source, listener);
    }

    /**
     * Hears the firings on {@code source} the filters let through, with {@code filterValues} by filter name
     * — what a node's filter pins say. A filter with no value lets everything through.
     */
    public Subscription listen(S source, Map<String, String> filterValues, Consumer<? super P> listener) {
        return subscriber.subscribe(source, filtered(filterValues, listener));
    }

    /**
     * Hears the event on whatever a script on {@code listener} would — the object's own component, the named
     * object's, the tree's, the entity it rides — and keeps hearing it as the tree changes: what an
     * {@code Event} node on that object is subscribed to, for Java. Close the binding to stop.
     *
     * @param objectName the object to hear it on, by name, for an event whose locator takes one; blank for the
     *                   listener's own
     */
    public ESEventBinding<P> bind(
            ESObject listener, String objectName, Map<String, String> filterValues, Consumer<? super P> handler) {
        return new ESEventBinding<>(this, listener, objectName, filterValues, handler);
    }

    /** The same, on the listener's own sources, every firing. */
    public ESEventBinding<P> bind(ESObject listener, Consumer<? super P> handler) {
        return bind(listener, "", Map.of(), handler);
    }

    /** Whether every filter lets {@code payload} through, with the values a node gave them. */
    public boolean accepts(Map<String, String> filterValues, Object payload) {
        if (!payloadType.isInstance(payload)) {
            return false;
        }
        P typed = payloadType.cast(payload);
        for (Filter<P> filter : filters) {
            if (!filter.test(filterValues.get(filter.name()), typed)) {
                return false;
            }
        }
        return true;
    }

    /** Typed for a caller that holds the source as an {@code Object}. */
    @SuppressWarnings("unchecked")
    public Subscription listenUnchecked(Object source, Map<String, String> filterValues, Consumer<Object> listener) {
        return listen((S) source, filterValues, (Consumer<? super P>) listener);
    }

    /** The sources a script on {@code listener} hears. */
    public List<S> locate(ESObject listener, String objectName) {
        List<S> found = new ArrayList<>(2);
        locator.locate(listener, objectName, found);
        return found;
    }

    /** The same, as objects. */
    @SuppressWarnings("unchecked")
    public List<Object> locateUnchecked(ESObject listener, String objectName) {
        return (List<Object>) (List<?>) locate(listener, objectName);
    }

    /**
     * What a firing hands over, by parameter name — the values its pins read. A payload that is not
     * this event's reads every parameter's default.
     */
    public Map<String, Object> arguments(@Nullable Object payload) {
        Map<String, Object> args = new LinkedHashMap<>();
        boolean ours = payload != null && payloadType.isInstance(payload);
        for (Param<P> param : params) {
            args.put(
                    param.name(),
                    ours
                            ? param.value().apply(payloadType.cast(payload))
                            : param.type().getDefaultValue());
        }
        return args;
    }

    private Consumer<? super P> filtered(Map<String, String> filterValues, Consumer<? super P> listener) {
        if (filters.isEmpty() || filterValues.isEmpty()) {
            return listener;
        }
        return payload -> {
            if (accepts(filterValues, payload)) {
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

    @Nullable
    public Filter<P> filter(String name) {
        for (Filter<P> filter : filters) {
            if (filter.name().equals(name)) {
                return filter;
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
        private String category = "es.event.category.other";

        @Nullable
        private String providedBy;

        private Side side = Side.BOTH;

        @Nullable
        private Consumer<NodeDescriptionUI> description;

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
        public Builder<S, P> delegate(Function<? super S, MulticastDelegate<P>> delegate) {
            this.subscriber = (source, listener) -> delegate.apply(source).add(listener);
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
            // a second pin of the same id is not refused by the node — it corrupts it
            if (NODE_OUTPUTS.contains(name)) {
                throw new IllegalArgumentException(id + ": a param cannot be called '" + name
                        + "', the Event and Bind Event nodes have an output of that name");
            }
            params.add(new Param<>(name, type, label, value));
            return this;
        }

        /**
         * A pin that narrows which firings a node hears — see {@link Filter}.
         *
         * @param type what the pin is edited as: {@code TypeHandles.STRING}, a tag, an asset handle
         */
        public Builder<S, P> filter(
                String name, String label, TypeHandle type, BiPredicate<String, ? super P> accepts) {
            filters.add(new Filter<>(name, label, type, accepts));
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

        /** The group the event list files it under — a translation key. */
        public Builder<S, P> category(String key) {
            this.category = key;
            return this;
        }

        /** What raises it, for an author — a translation key: "A Collider component". */
        public Builder<S, P> providedBy(String key) {
            this.providedBy = key;
            return this;
        }

        /** Which machines raise it; every copy of the entity when not said. */
        public Builder<S, P> side(Side side) {
            this.side = side;
            return this;
        }

        /**
         * The long description — anything a node's description panel can hold, written into the event's
         * panel after what is generated from the declaration (who raises it, where, its pins and filters).
         */
        public Builder<S, P> description(Consumer<NodeDescriptionUI> writer) {
            this.description = writer;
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
