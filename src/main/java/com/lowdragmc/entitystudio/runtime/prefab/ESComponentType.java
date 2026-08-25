package com.lowdragmc.entitystudio.runtime.prefab;

import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;

/**
 * <b>What a kind of component is</b> — Unreal's Class Default Object, Unity's type plus its
 * attributes, in the one place both of them keep it.
 *
 * <p>A component type used to be a {@code String} and a {@code Supplier}, and everything else anyone
 * wanted to know about a kind of component had to live somewhere else and be keyed by that string
 * again: how it is drawn in one map, how it is advanced per frame in another, whether two of them
 * may sit on one object hard-coded into {@link ESObject}, what to call it in the Add Component menu
 * nowhere at all. Three registries and a hard-coded policy, all agreeing by convention.
 *
 * <p>They agree by construction now. A type is an object, it is registered once, and the things that
 * are true of every component of that kind are its fields.
 *
 * <p>That is also where <b>whether it ticks at all</b> belongs ({@link #neverTicks()},
 * {@link #tickOrder(int)}) — Unreal declares the same two things on the Class Default Object, and for
 * the same reason: "does this kind of thing need a tick" is a fact about the kind, decided once, not a
 * question to ask each instance every tick. See {@link ESTickList}.
 *
 * <h2>⚠️ {@link #localIndex()} is local and must stay local</h2>
 *
 * <p>The index exists so a client can find a drawer with an array subscript instead of hashing a
 * string once per component per frame. It is assigned by <b>registration order</b>, which is the same
 * on both sides today only because {@code ESCommonComponents} is one fixed sequence — an add-on
 * registering on one side and not the other would shift it.
 *
 * <p>So it may never be written down or sent. The two places that identify a component across that
 * boundary both use {@link #id()} and must keep doing so: {@code ESEntityRuntime.rebuildSlots}
 * (whose shape hash has to mean the same thing on both ends) and {@code ESStateSync} (which writes
 * the id beside every saved slot). Both say so in their own javadoc.
 */
public final class ESComponentType {

    /** Categories the Add Component menu groups by. Lang keys, not an enum — add-ons need their own. */
    public static final String STRUCTURE = "es.category.structure";
    public static final String RENDERING = "es.category.rendering";
    public static final String ANIMATION = "es.category.animation";
    public static final String MOVEMENT = "es.category.movement";
    public static final String CONTROL = "es.category.control";

    /**
     * Where a kind of component sits in a tick, lower first — Unreal's {@code ETickingGroup} with the
     * dependency graph left out.
     *
     * <p>Unreal has four named groups <i>and</i> {@code AddPrerequisite} for arbitrary edges between
     * individual tick functions. We have one integer, on purpose: the only real ordering constraint
     * this project has is "whatever reads the movement runs after it decided", and an integer says
     * that without a graph to build, cycle-check and explain.
     *
     * <p>The gaps are for add-ons. Numbers rather than an enum for the same reason the categories are
     * lang keys: somebody else's component has to be able to sit between two of ours.
     */
    public static final class TickOrder {
        /** Anything that changes the shape of the tree — nested prefabs expanding. */
        public static final int STRUCTURE = -200;
        /** Movement, which almost everything else is downstream of. */
        public static final int MOVEMENT = -100;
        /** Where a kind that says nothing lands. */
        public static final int DEFAULT = 0;
        /** Anything that reads the result: blueprints, and whatever a pose feeds. */
        public static final int ANIMATION = 100;

        private TickOrder() {
        }
    }

    private final String id;
    @Nullable
    private final Supplier<ESComponent> factory;
    private String displayName;
    private String category = STRUCTURE;
    private boolean allowsMultiple;
    private boolean ticks;
    private int tickOrder = TickOrder.DEFAULT;
    private int index = -1;

    private ESComponentType(String id, @Nullable Supplier<ESComponent> factory, boolean ticks) {
        this.id = id;
        this.factory = factory;
        this.ticks = ticks;
        this.displayName = id;   // the ids are already lang keys for the types that have one
    }

    /**
     * Declares a type. Chain the setters, then hand it to {@link ESComponents#register}.
     *
     * <p>Defaults are today's behaviour exactly: unique per object, category "structure", and the id
     * as the label — so a type that declares nothing behaves as it always did.
     */
    public static ESComponentType of(String id, Supplier<? extends ESComponent> factory) {
        @SuppressWarnings("unchecked")
        Supplier<ESComponent> widened = (Supplier<ESComponent>) factory;
        return new ESComponentType(id, widened, true);
    }

    /**
     * A type nothing registered — what {@link ESComponents#of} answers for an id it does not know.
     *
     * <p>An ordinary case rather than an error: every test that builds a component class inline has
     * one, and so does {@link UnknownComponent}, which stands in for a type this installation has no
     * class for. It answers the defaults and has no index, so nothing draws it and nothing advances
     * it per frame — which is what "we do not know what this is" should mean.
     *
     * <p>It <b>does</b> tick, for the same reason every other undeclared type does: the default is
     * opt-out (see {@link #neverTicks()}), and making the unknown case the one exception would mean a
     * component built in Java and not registered — which is what every test does — silently never ran.
     * The cost is one call into an empty method for each {@link UnknownComponent} in a tree, and there
     * are only ever any of those when an add-on that declares the type is missing.
     */
    static ESComponentType unregistered(String id) {
        return new ESComponentType(id, null, true);
    }

    // ---- declaration ----

    /** The label in the Add Component menu — a lang key. Defaults to the id. */
    public ESComponentType displayName(String key) {
        this.displayName = key;
        return this;
    }

    public ESComponentType category(String key) {
        this.category = key;
        return this;
    }

    /**
     * Lets one object carry several of these — Unity's default, which we invert.
     *
     * <p>Ours defaults to unique because that is what {@link ESObject#addComponent} has always
     * enforced for everybody. The difference is that it is now a property of the kind of component
     * rather than a rule written into the tree, so a type that genuinely wants several can say so
     * instead of the framework deciding for it.
     */
    public ESComponentType allowMultiple() {
        this.allowsMultiple = true;
        return this;
    }

    /**
     * <b>This kind of component has no simulation tick</b> — Unreal's {@code bCanEverTick = false},
     * which is why a {@code UStaticMeshComponent} costs a world nothing.
     *
     * <p>It is not an optimisation hint: a type that says this is never put in an
     * {@link ESTickList} at all, so {@link ESComponent#updateTick} on it is unreachable. Five of the
     * eight types that ship here are this — the two renderers, the clip player and both input
     * producers — and every one of them was being virtual-called into an empty method once per
     * instance per tick.
     *
     * <p>⚠️ <b>Opt-out, where Unreal is opt-in, and the asymmetry is deliberate.</b> Unreal can afford
     * {@code bCanEverTick = false} as the default because forgetting to set it true is loud —
     * {@code TickComponent} is an override with a signature, and an actor that does not move is
     * noticed. Here the base {@code updateTick} is an empty method, so a type that meant to tick and
     * forgot to say so would compile, run, and do nothing, for ever, silently. Defaulting the other
     * way makes the worst mistake "we called an empty method", which costs nanoseconds and is caught
     * by the declaration guard in {@code ESCommonComponentsTest} rather than by a bug report.
     */
    public ESComponentType neverTicks() {
        this.ticks = false;
        return this;
    }

    /**
     * Where this kind sits in the tick, lower first — see {@link TickOrder}.
     *
     * <p>The order spans <b>every mount on an entity</b>, not one tree. That is the whole reason the
     * ticking list is flat: a boss and its wings are two prefabs, the wings' blueprint reads the
     * boss's mover, and no traversal of either tree can put those two in the right order — whichever
     * prefab was attached first would win.
     */
    public ESComponentType tickOrder(int order) {
        this.tickOrder = order;
        return this;
    }

    // ---- what it is ----

    /** The stable identity: the NBT key, the wire key, and the lang key. */
    public String id() {
        return id;
    }

    /**
     * Registration order, or -1 for a type nothing registered.
     *
     * <p>⚠️ <b>Named for the trap.</b> It is a slot in a local side table and nothing else — put it
     * on the wire or in a save and two installations that registered in different orders will decode
     * one component's bytes into another's. It is called {@code localIndex} rather than {@code index}
     * so that a line like {@code hash = hash * 31 + type.localIndex()} reads wrong where it is
     * written, because <b>nothing else will tell you</b>: the multi-client suite was run against
     * exactly that mutation on 2026-08-25 and <b>passed</b> — both sides register through one fixed
     * sequence, so today the indices happen to agree. The protection here is the name and the
     * discipline, not a test, and pretending otherwise would be worse than having neither.
     */
    public int localIndex() {
        return index;
    }

    public String displayName() {
        return displayName;
    }

    public String category() {
        return category;
    }

    public boolean allowsMultiple() {
        return allowsMultiple;
    }

    /** Whether components of this kind take part in the simulation tick — see {@link #neverTicks()}. */
    public boolean ticks() {
        return ticks;
    }

    /** Lower runs first, across every mount on an entity — see {@link #tickOrder(int)}. */
    public int tickOrder() {
        return tickOrder;
    }

    /**
     * Whether {@code other} says the same things about a kind of component as this does.
     *
     * <p>Only the <b>declarations</b> — not the factory, which is a fresh lambda every time somebody
     * writes {@code Foo::new} and would make every re-registration look like a conflict.
     *
     * <p>⚠️ Every declaration has to be in here. What this guards is the second registration of an id
     * being <i>ignored</i> ({@link ESComponents#register}); a field left out is a setting somebody can
     * add, watch do nothing, and get no warning about.
     */
    boolean declaresTheSameAs(ESComponentType other) {
        return allowsMultiple == other.allowsMultiple
                && ticks == other.ticks
                && tickOrder == other.tickOrder
                && displayName.equals(other.displayName)
                && category.equals(other.category);
    }

    /** Whether anything registered this type — false for {@link #unregistered}. */
    public boolean isRegistered() {
        return index >= 0;
    }

    @Nullable
    ESComponent create() {
        return factory == null ? null : factory.get();
    }

    /** Called once, by {@link ESComponents#register}. */
    void assignIndex(int index) {
        this.index = index;
    }

    @Override
    public String toString() {
        return "ESComponentType(" + id + (index < 0 ? ", unregistered)" : ", #" + index + ")");
    }
}
